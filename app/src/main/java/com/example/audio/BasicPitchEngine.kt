package com.example.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.example.model.TranscribedNote
import com.example.model.TranscriptionEngineType
import com.example.model.TranscriptionSettings
import java.io.File
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Motor principal de transcripción basado en el modelo oficial **Basic Pitch** de Spotify
 * (`icassp_2022/nmp.onnx`, 230,444 bytes, empaquetado en `assets/basic_pitch_nmp.onnx`)
 * ejecutándose de forma nativa sobre **ONNX Runtime** en hilo de fondo.
 *
 * - Verifica la integridad SHA-256 del modelo antes de cargar la sesión.
 * - Entrada exacta: `[1, 43844, 1]` `float32` mono a 22,050 Hz (~1.988 s).
 * - Salidas oficiales:
 *   - `StatefulPartitionedCall:1` -> `frames` `[1, 172, 88]`
 *   - `StatefulPartitionedCall:2` -> `onsets` `[1, 172, 88]`
 *   - `StatefulPartitionedCall:0` -> `contours` `[1, 172, 264]`
 * - Post-proceso oficial vía [BasicPitchPostProcessor].
 */
class BasicPitchEngine private constructor(
    private val modelBytesProvider: () -> ByteArray
) : TranscriptionEngine {

    constructor(context: Context) : this(
        modelBytesProvider = {
            context.applicationContext.assets.open(ASSET_MODEL_NAME).use { it.readBytes() }
        }
    )

    /** Constructor auxiliar para pruebas unitarias JVM con el archivo de modelo local. */
    constructor(modelFile: File) : this(
        modelBytesProvider = { modelFile.readBytes() }
    )

    companion object {
        const val ASSET_MODEL_NAME = "basic_pitch_nmp.onnx"
        const val EXPECTED_MODEL_BYTES = 230_444
        const val EXPECTED_SHA256 = "2c3c1d144bfa61ad236e92e169c13535c880469a12a047d4e73451f2c059a0ec"

        const val INPUT_TENSOR_NAME = "serving_default_input_2:0"
        const val OUTPUT_CONTOUR_NAME = "StatefulPartitionedCall:0"
        const val OUTPUT_NOTE_NAME = "StatefulPartitionedCall:1"
        const val OUTPUT_ONSET_NAME = "StatefulPartitionedCall:2"

        private val INPUT_SHAPE = longArrayOf(1L, BasicPitchPostProcessor.AUDIO_N_SAMPLES.toLong(), 1L)
    }

    private val loadLock = Any()
    private val inferenceLock = Any()

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    @Volatile
    override var isLoaded: Boolean = false
        private set

    @Volatile
    override var loadError: String? = null
        private set

    override val engineType: TranscriptionEngineType = TranscriptionEngineType.BASIC_PITCH
    override val displayName: String = TranscriptionEngineType.BASIC_PITCH.displayName

    override fun ensureLoaded(): Result<Unit> {
        if (isLoaded && ortSession != null) return Result.success(Unit)
        synchronized(loadLock) {
            if (isLoaded && ortSession != null) return Result.success(Unit)
            return try {
                val modelBytes = modelBytesProvider()
                if (modelBytes.isEmpty()) {
                    throw IllegalStateException("El archivo del modelo Basic Pitch está vacío.")
                }
                val actualHash = sha256Hex(modelBytes)
                if (!actualHash.equals(EXPECTED_SHA256, ignoreCase = true)) {
                    throw IllegalStateException(
                        "Error de integridad SHA-256 en $ASSET_MODEL_NAME (esperado ${EXPECTED_SHA256.take(12)}..., recibido ${actualHash.take(12)}...)."
                    )
                }

                val env = OrtEnvironment.getEnvironment()
                val options = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                val session = env.createSession(modelBytes, options)

                ortEnv = env
                ortSession = session
                isLoaded = true
                loadError = null
                Result.success(Unit)
            } catch (e: Throwable) {
                val msg = "No se pudo cargar el modelo oficial Basic Pitch (ONNX): ${e.localizedMessage ?: e::class.java.simpleName}"
                isLoaded = false
                loadError = msg
                Result.failure(IllegalStateException(msg, e))
            }
        }
    }

    /**
     * Ejecuta una inferencia directa de Basic Pitch sobre exactamente [BasicPitchPostProcessor.AUDIO_N_SAMPLES]
     * muestras (rellenando con ceros al final si la ventana parcial es más corta).
     */
    internal fun runRawInference(pcm22kWindow: FloatArray, validLength: Int = pcm22kWindow.size): RawBasicPitchOutput {
        val ready = ensureLoaded()
        if (ready.isFailure) {
            throw ready.exceptionOrNull()
                ?: IllegalStateException("Basic Pitch no está inicializado.")
        }
        val env = ortEnv ?: throw IllegalStateException("OrtEnvironment no disponible.")
        val session = ortSession ?: throw IllegalStateException("OrtSession de Basic Pitch no disponible.")

        val padded = FloatArray(BasicPitchPostProcessor.AUDIO_N_SAMPLES)
        val copyLen = min(validLength.coerceAtMost(pcm22kWindow.size), padded.size)
        if (copyLen > 0) {
            System.arraycopy(pcm22kWindow, 0, padded, 0, copyLen)
        }

        synchronized(inferenceLock) {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(padded), INPUT_SHAPE).use { inputTensor ->
                val requestedOutputs = setOf(OUTPUT_NOTE_NAME, OUTPUT_ONSET_NAME, OUTPUT_CONTOUR_NAME)
                session.run(mapOf(INPUT_TENSOR_NAME to inputTensor), requestedOutputs).use { results ->
                    val noteTensor = results.get(OUTPUT_NOTE_NAME).orElseThrow {
                        IllegalStateException("Falta tensor de salida '$OUTPUT_NOTE_NAME' en Basic Pitch.")
                    } as OnnxTensor
                    val onsetTensor = results.get(OUTPUT_ONSET_NAME).orElseThrow {
                        IllegalStateException("Falta tensor de salida '$OUTPUT_ONSET_NAME' en Basic Pitch.")
                    } as OnnxTensor
                    val contourTensor = results.get(OUTPUT_CONTOUR_NAME).orElseThrow {
                        IllegalStateException("Falta tensor de salida '$OUTPUT_CONTOUR_NAME' en Basic Pitch.")
                    } as OnnxTensor

                    return RawBasicPitchOutput(
                        frames = extractMatrix(noteTensor, BasicPitchPostProcessor.ANNOT_N_FRAMES, BasicPitchPostProcessor.N_FREQ_BINS_NOTES),
                        onsets = extractMatrix(onsetTensor, BasicPitchPostProcessor.ANNOT_N_FRAMES, BasicPitchPostProcessor.N_FREQ_BINS_NOTES),
                        contours = extractMatrix(contourTensor, BasicPitchPostProcessor.ANNOT_N_FRAMES, BasicPitchPostProcessor.N_FREQ_BINS_CONTOURS)
                    )
                }
            }
        }
    }

    override fun transcribeWindow(
        pcm22kMono: FloatArray,
        windowOffsetSec: Float,
        settings: TranscriptionSettings,
        validLength: Int
    ): List<TranscribedNote> {
        val safeLen = validLength.coerceIn(0, pcm22kMono.size)
        if (safeLen < BasicPitchPostProcessor.FFT_HOP * 4) return emptyList()

        // Evitar gastar inferencia en silencio absoluto (< -66 dBFS)
        var maxAbs = 0f
        for (i in 0 until safeLen) {
            val a = abs(pcm22kMono[i])
            if (a > maxAbs) maxAbs = a
        }
        if (maxAbs < 0.0005f) return emptyList()

        val raw = runRawInference(pcm22kMono, safeLen)
        return BasicPitchPostProcessor.outputToNotesPolyphonic(
            frames = raw.frames,
            onsets = raw.onsets,
            contours = raw.contours,
            windowOffsetSec = windowOffsetSec,
            validAudioSamples = safeLen,
            settings = settings,
            inferOnsets = true,
            melodiaTrick = true
        )
    }

    /**
     * Transcripción oficial en Modo Archivo:
     * 1. Aplica pasa-altos suave a 20 Hz.
     * 2. Recorre el audio con traslape oficial de 30 fotogramas (`7,680` muestras, salto `36,164` muestras).
     * 3. Cose todas las salidas `frames`, `onsets` y `contours` con [BasicPitchPostProcessor.unwrapWindowedOutputs].
     * 4. Ejecuta [BasicPitchPostProcessor.outputToNotesPolyphonic] una sola vez sobre la matriz continua
     *    para preservar notas largas sostenidas entre ventanas.
     */
    override fun transcribeFullBuffer(
        pcm22kMono: FloatArray,
        settings: TranscriptionSettings,
        onProgress: (Float) -> Unit
    ): List<TranscribedNote> {
        val ready = ensureLoaded()
        if (ready.isFailure) {
            throw ready.exceptionOrNull() ?: IllegalStateException("Basic Pitch no está disponible.")
        }
        if (pcm22kMono.isEmpty()) return emptyList()

        val filtered = pcm22kMono.copyOf()
        HighPassFilter20Hz(BasicPitchPostProcessor.SAMPLE_RATE).processInPlace(filtered)

        // Relleno inicial y final oficial de Basic Pitch (halfOverlapSamples = 3840 muestras a cada lado)
        val halfOverlapSamples = BasicPitchPostProcessor.OVERLAP_SAMPLES / 2
        val paddedAudio = FloatArray(filtered.size + halfOverlapSamples * 2)
        System.arraycopy(filtered, 0, paddedAudio, halfOverlapSamples, filtered.size)

        val hopSamples = BasicPitchPostProcessor.FILE_HOP_SAMPLES
        val windowSamples = BasicPitchPostProcessor.AUDIO_N_SAMPLES
        val totalWindows = max(1, ((filtered.size + hopSamples - 1) / hopSamples))

        val allFrames = ArrayList<Array<FloatArray>>(totalWindows)
        val allOnsets = ArrayList<Array<FloatArray>>(totalWindows)
        val allContours = ArrayList<Array<FloatArray>>(totalWindows)

        var start = 0
        var idx = 0
        while (idx < totalWindows) {
            val end = min(paddedAudio.size, start + windowSamples)
            val slice = if (start < paddedAudio.size) paddedAudio.copyOfRange(start, end) else FloatArray(0)
            val out = runRawInference(slice, slice.size)
            allFrames.add(out.frames)
            allOnsets.add(out.onsets)
            allContours.add(out.contours)

            idx++
            onProgress((idx.toFloat() / totalWindows.toFloat()).coerceIn(0f, 0.92f))
            start += hopSamples
        }

        val unwrappedFrames = BasicPitchPostProcessor.unwrapWindowedOutputs(allFrames, filtered.size)
        val unwrappedOnsets = BasicPitchPostProcessor.unwrapWindowedOutputs(allOnsets, filtered.size)
        val unwrappedContours = BasicPitchPostProcessor.unwrapWindowedOutputs(allContours, filtered.size)

        val notes = BasicPitchPostProcessor.outputToNotesPolyphonic(
            frames = unwrappedFrames,
            onsets = unwrappedOnsets,
            contours = unwrappedContours,
            windowOffsetSec = 0f,
            validAudioSamples = filtered.size,
            settings = settings,
            inferOnsets = true,
            melodiaTrick = true
        )
        onProgress(1f)
        return notes
    }

    override fun mergeAndDeduplicate(
        existing: List<TranscribedNote>,
        incoming: List<TranscribedNote>,
        settings: TranscriptionSettings
    ): List<TranscribedNote> {
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return postClean(incoming, settings)

        val merged = existing.toMutableList()
        val onsetToleranceSec = 0.13f
        val bridgeToleranceSec = 0.08f

        for (candidate in incoming) {
            var matchedIndex = -1
            for (i in merged.indices) {
                val cur = merged[i]
                if (cur.midi != candidate.midi) continue
                val closeOnset = abs(cur.startSec - candidate.startSec) <= onsetToleranceSec
                val overlapsOrTouches =
                    candidate.startSec <= cur.endSec + bridgeToleranceSec &&
                        cur.startSec <= candidate.endSec + bridgeToleranceSec
                if (closeOnset || overlapsOrTouches) {
                    matchedIndex = i
                    break
                }
            }
            if (matchedIndex >= 0) {
                val cur = merged[matchedIndex]
                val newStart = min(cur.startSec, candidate.startSec)
                val newEnd = max(cur.endSec, candidate.endSec)
                merged[matchedIndex] = cur.copy(
                    startSec = newStart,
                    durationSec = (newEnd - newStart).coerceAtLeast(0.05f),
                    velocity = max(cur.velocity, candidate.velocity)
                )
            } else {
                merged.add(candidate)
            }
        }
        return postClean(merged, settings)
    }

    override fun finalizeLiveSession(
        notes: List<TranscribedNote>,
        totalElapsedSec: Float,
        settings: TranscriptionSettings
    ): List<TranscribedNote> {
        val minDurSec = (settings.minDurationMs.coerceIn(50, 500)) / 1000f
        val clamped = notes.mapNotNull { n ->
            val maxEnd = totalElapsedSec.coerceAtLeast(n.startSec + minDurSec)
            val end = n.endSec.coerceAtMost(maxEnd)
            val dur = end - n.startSec
            if (dur >= minDurSec) n.copy(durationSec = dur) else null
        }
        return postClean(clamped, settings)
    }

    override fun close() {
        synchronized(loadLock) {
            runCatching { ortSession?.close() }
            ortSession = null
            isLoaded = false
        }
    }

    private fun postClean(notes: List<TranscribedNote>, settings: TranscriptionSettings): List<TranscribedNote> {
        val minDurSec = (settings.minDurationMs.coerceIn(50, 500)) / 1000f
        val sorted = notes.sortedWith(compareBy<TranscribedNote> { it.midi }.thenBy { it.startSec })
        val consolidated = mutableListOf<TranscribedNote>()
        for (n in sorted) {
            val prev = consolidated.lastOrNull()
            if (prev != null && prev.midi == n.midi && n.startSec <= prev.endSec + 0.06f) {
                val newEnd = max(prev.endSec, n.endSec)
                consolidated[consolidated.lastIndex] = prev.copy(
                    durationSec = newEnd - prev.startSec,
                    velocity = max(prev.velocity, n.velocity)
                )
            } else {
                consolidated.add(n)
            }
        }
        val filtered = consolidated.filter { it.durationSec >= minDurSec }
        val finalNotes = if (settings.suppressOctaveHarmonics) {
            BasicPitchPostProcessor.suppressOctaveGhosts(filtered)
        } else {
            filtered
        }
        return finalNotes.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
    }

    private fun extractMatrix(tensor: OnnxTensor, expectedRows: Int, expectedCols: Int): Array<FloatArray> {
        val fb = tensor.floatBuffer
        val total = fb.remaining()
        val rows = min(expectedRows, total / expectedCols)
        return Array(rows) {
            FloatArray(expectedCols).also { row -> fb.get(row) }
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }
}

internal data class RawBasicPitchOutput(
    val frames: Array<FloatArray>,
    val onsets: Array<FloatArray>,
    val contours: Array<FloatArray>
)
