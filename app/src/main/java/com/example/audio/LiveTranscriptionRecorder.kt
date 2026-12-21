package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import com.example.model.InputLevelMeter
import com.example.model.InputLevelStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class LiveAudioWindow(
    val pcm22kMono: FloatArray,
    val windowOffsetSec: Float,
    val elapsedSec: Float,
    val capturedAtNanos: Long,
    val isFinalPartial: Boolean = false
)

/**
 * Captura de micrófono en tiempo real orientada a piano acústico / bocina.
 *
 * - Usa [MediaRecorder.AudioSource.UNPROCESSED] (API 24+) o [MediaRecorder.AudioSource.VOICE_RECOGNITION]
 *   y desactiva explícitamente AEC, NS y AGC para no destruir el timbre ni el sostenido del piano.
 * - Aplica filtro pasa-altos suave a 20 Hz y convierte a mono 22,050 Hz con antialiasing.
 * - Emite ventanas de longitud exacta compatible con Basic Pitch (`43,844` muestras = ~1.988 s) cada 0.5 s.
 * - Al detenerse con [stopAndFlush], entrega la ventana parcial final acumulada para no perder el último segundo.
 */
class LiveTranscriptionRecorder {

    companion object {
        const val TARGET_SAMPLE_RATE = BasicPitchPostProcessor.SAMPLE_RATE // 22050 Hz
        const val WINDOW_SAMPLES = BasicPitchPostProcessor.AUDIO_N_SAMPLES // 43844 (~1.988 s)
        const val HOP_SAMPLES = 11025                                      // 0.5 s @ 22050 Hz
    }

    private var recordJob: Job? = null
    @Volatile
    private var isRunning = false

    private val ringLock = Any()
    private val ringBuffer = FloatArray(WINDOW_SAMPLES)
    private var ringWritePos = 0
    private var total22kSamples: Long = 0L
    private var lastDispatchedSampleTotal: Long = 0L

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onLevelUpdate: (InputLevelMeter, Float) -> Unit,
        onWindowReady: (LiveAudioWindow) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        synchronized(ringLock) {
            ringBuffer.fill(0f)
            ringWritePos = 0
            total22kSamples = 0L
            lastDispatchedSampleTotal = 0L
        }
        isRunning = true

        recordJob = scope.launch(Dispatchers.IO) {
            var audioRecord: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            var agc: AutomaticGainControl? = null

            try {
                val (recorder, captureRate) = createRawAudioRecord()
                    ?: run {
                        onError("No se pudo inicializar el micrófono en este dispositivo. Verifica los permisos e intenta de nuevo.")
                        isRunning = false
                        return@launch
                    }

                audioRecord = recorder

                // Desactivar explícitamente cualquier procesamiento de voz si la sesión lo expone
                val sessionId = recorder.audioSessionId
                runCatching {
                    if (AcousticEchoCanceler.isAvailable()) {
                        aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = false }
                    }
                }
                runCatching {
                    if (NoiseSuppressor.isAvailable()) {
                        ns = NoiseSuppressor.create(sessionId)?.apply { enabled = false }
                    }
                }
                runCatching {
                    if (AutomaticGainControl.isAvailable()) {
                        agc = AutomaticGainControl.create(sessionId)?.apply { enabled = false }
                    }
                }

                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    onError("El micrófono no pudo comenzar a grabar. Cierra otras apps que usen audio e intenta otra vez.")
                    return@launch
                }

                val hpFilter = HighPassFilter20Hz(TARGET_SAMPLE_RATE)
                val decimationRatio = captureRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
                val readChunkSamples = max(512, captureRate / 20) // ~50 ms por lectura para medidor VU fluido
                val pcmShort = ShortArray(readChunkSamples)

                var samplesSinceLastHop = 0
                var resamplePhase = 0.0
                var prevSample = 0f

                while (isActive && isRunning) {
                    val readCount = recorder.read(pcmShort, 0, pcmShort.size)
                    if (readCount <= 0) continue

                    var sumSq = 0.0
                    var peak = 0f

                    synchronized(ringLock) {
                        if (captureRate == TARGET_SAMPLE_RATE) {
                            for (i in 0 until readCount) {
                                val raw = pcmShort[i] / 32768f
                                val filtered = hpFilter.processSample(raw)
                                val a = abs(filtered)
                                if (a > peak) peak = a
                                sumSq += filtered * filtered

                                ringBuffer[ringWritePos] = filtered
                                ringWritePos = (ringWritePos + 1) % WINDOW_SAMPLES
                                total22kSamples++
                                samplesSinceLastHop++
                            }
                        } else if (captureRate == TARGET_SAMPLE_RATE * 2) {
                            // 44,100 Hz -> 22,050 Hz con promedio antialiasing de 2 muestras
                            var i = 0
                            while (i + 1 < readCount) {
                                val s0 = pcmShort[i] / 32768f
                                val s1 = pcmShort[i + 1] / 32768f
                                val avg = (s0 + s1) * 0.5f
                                val filtered = hpFilter.processSample(avg)
                                val a = max(abs(s0), abs(s1))
                                if (a > peak) peak = a
                                sumSq += filtered * filtered

                                ringBuffer[ringWritePos] = filtered
                                ringWritePos = (ringWritePos + 1) % WINDOW_SAMPLES
                                total22kSamples++
                                samplesSinceLastHop++
                                i += 2
                            }
                        } else {
                            // Remuestreo lineal general (ej. 48,000 Hz -> 22,050 Hz)
                            for (i in 0 until readCount) {
                                val cur = pcmShort[i] / 32768f
                                val a = abs(cur)
                                if (a > peak) peak = a
                                sumSq += cur * cur

                                resamplePhase += 1.0
                                while (resamplePhase >= decimationRatio) {
                                    resamplePhase -= decimationRatio
                                    val frac = (1.0 - (resamplePhase / decimationRatio)).toFloat().coerceIn(0f, 1f)
                                    val interp = prevSample + (cur - prevSample) * frac
                                    val filtered = hpFilter.processSample(interp)
                                    ringBuffer[ringWritePos] = filtered
                                    ringWritePos = (ringWritePos + 1) % WINDOW_SAMPLES
                                    total22kSamples++
                                    samplesSinceLastHop++
                                }
                                prevSample = cur
                            }
                        }
                    }

                    val rmsDenom = if (captureRate == TARGET_SAMPLE_RATE * 2) max(1, readCount / 2) else readCount
                    val rms = sqrt(sumSq / rmsDenom.toDouble()).toFloat()
                    val meter = buildLevelMeter(rms, peak)
                    val elapsedSec = synchronized(ringLock) {
                        total22kSamples.toFloat() / TARGET_SAMPLE_RATE.toFloat()
                    }
                    onLevelUpdate(meter, elapsedSec)

                    // Disparar ventana deslizante cada 0.5 s cuando haya al menos 0.75 s acumulado
                    val windowToEmit: LiveAudioWindow? = synchronized(ringLock) {
                        if (samplesSinceLastHop >= HOP_SAMPLES && total22kSamples >= (TARGET_SAMPLE_RATE * 3L) / 4L) {
                            samplesSinceLastHop %= HOP_SAMPLES
                            lastDispatchedSampleTotal = total22kSamples
                            snapshotRingLocked(isFinalPartial = false)
                        } else {
                            null
                        }
                    }
                    if (windowToEmit != null) {
                        onWindowReady(windowToEmit)
                    }
                }
            } catch (e: SecurityException) {
                onError("Permiso de micrófono denegado. Actívalo para escuchar el piano en vivo.")
            } catch (e: Throwable) {
                if (isRunning) {
                    onError("Error al capturar audio del micrófono: ${e.localizedMessage ?: "desconocido"}")
                }
            } finally {
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { agc?.release() }
                runCatching {
                    audioRecord?.let { rec ->
                        if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            rec.stop()
                        }
                        rec.release()
                    }
                }
                isRunning = false
            }
        }
    }

    /**
     * Detiene la grabación y devuelve la ventana final (completa o parcial) si contiene
     * audio aún no procesado desde el último salto, evitando perder el último segundo.
     */
    fun stopAndFlush(): LiveAudioWindow? {
        isRunning = false
        recordJob?.cancel()
        recordJob = null

        return synchronized(ringLock) {
            val unprocessedSamples = total22kSamples - lastDispatchedSampleTotal
            // Emitir si hay al menos ~100 ms nuevos o si nunca se llegó a disparar ninguna ventana
            val minFinalSamples = (TARGET_SAMPLE_RATE / 10).toLong() // ~100 ms
            if (total22kSamples >= minFinalSamples && (unprocessedSamples >= minFinalSamples || lastDispatchedSampleTotal == 0L)) {
                lastDispatchedSampleTotal = total22kSamples
                snapshotRingLocked(isFinalPartial = true)
            } else {
                null
            }
        }
    }

    fun stop() {
        isRunning = false
        recordJob?.cancel()
        recordJob = null
    }

    private fun snapshotRingLocked(isFinalPartial: Boolean): LiveAudioWindow {
        val validCount = min(total22kSamples.toInt(), WINDOW_SAMPLES)
        val orderedWindow = FloatArray(validCount)
        val startIdx = (ringWritePos - validCount + WINDOW_SAMPLES) % WINDOW_SAMPLES
        for (k in 0 until validCount) {
            orderedWindow[k] = ringBuffer[(startIdx + k) % WINDOW_SAMPLES]
        }
        val windowOffsetSec = ((total22kSamples - validCount).coerceAtLeast(0L)).toFloat() /
            TARGET_SAMPLE_RATE.toFloat()
        val elapsedSec = total22kSamples.toFloat() / TARGET_SAMPLE_RATE.toFloat()
        return LiveAudioWindow(
            pcm22kMono = orderedWindow,
            windowOffsetSec = windowOffsetSec,
            elapsedSec = elapsedSec,
            capturedAtNanos = System.nanoTime(),
            isFinalPartial = isFinalPartial
        )
    }

    @SuppressLint("MissingPermission")
    private fun createRawAudioRecord(): Pair<AudioRecord, Int>? {
        val preferredSources = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add(MediaRecorder.AudioSource.UNPROCESSED)
            }
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
        }
        val preferredRates = intArrayOf(44100, 22050, 48000)

        for (source in preferredSources) {
            for (rate in preferredRates) {
                val minBuf = AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) continue
                val bufferSize = max(minBuf * 3, rate / 2)
                val candidate = runCatching {
                    AudioRecord(
                        source,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate to rate
                }
                runCatching { candidate?.release() }
            }
        }
        return null
    }

    private fun buildLevelMeter(rms: Float, peak: Float): InputLevelMeter {
        val safeRms = rms.coerceAtLeast(1e-5f)
        val safePeak = peak.coerceAtLeast(1e-5f)
        val rmsDb = (20.0 * log10(safeRms.toDouble())).toFloat().coerceIn(-60f, 0f)
        val peakDb = (20.0 * log10(safePeak.toDouble())).toFloat().coerceIn(-60f, 0f)
        val normalized = ((rmsDb + 54f) / 54f).coerceIn(0f, 1f)

        val status = when {
            peak >= 0.92f || peakDb >= -1.2f -> InputLevelStatus.CLIPPING
            rmsDb < -43f -> InputLevelStatus.TOO_QUIET
            else -> InputLevelStatus.GOOD
        }
        return InputLevelMeter(
            rmsDb = rmsDb,
            peakDb = peakDb,
            normalizedLevel = normalized,
            status = status
        )
    }
}
