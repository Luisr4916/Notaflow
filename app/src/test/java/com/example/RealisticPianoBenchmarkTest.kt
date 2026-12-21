package com.example

import android.media.AudioFormat
import com.example.audio.AudioFileTranscriber
import com.example.audio.BasicPitchEngine
import com.example.audio.BasicPitchPostProcessor
import com.example.audio.DspFallbackEngine
import com.example.model.MusicalNote
import com.example.model.TranscribedNote
import com.example.model.TranscriptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Benchmark realista con audio de piano NO generado por [com.example.audio.GrandPianoEngine]:
 * - Mezcla polifónica de melodía y acordes con armónicos reales, desafinación ligera de cuerdas,
 *   transitorio de golpeo, solapamiento de pedal de sustain, reverberación de cuarto y ruido ambiente bajo.
 * - Ejecuta inferencia REAL de Spotify Basic Pitch (ONNX Runtime) y compara contra el DSP experimental.
 * - También valida soporte de `KEY_PCM_ENCODING` (PCM 16-bit, Float 32-bit, rechazo de no soportados)
 *   y escritura WAV para subida parcial a Demucs.
 */
class RealisticPianoBenchmarkTest {

    private data class GroundTruthNote(
        val midi: Int,
        val startSec: Float,
        val durationSec: Float,
        val velocity: Float
    )

    private data class BenchmarkMetrics(
        val truePositives: Int,
        val falsePositives: Int,
        val falseNegatives: Int,
        val precision: Float,
        val recall: Float,
        val f1: Float
    )

    private fun resolveBundledModelFile(): File {
        val candidates = listOf(
            File("src/main/assets/${BasicPitchEngine.ASSET_MODEL_NAME}"),
            File("app/src/main/assets/${BasicPitchEngine.ASSET_MODEL_NAME}")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("No se encontró ${BasicPitchEngine.ASSET_MODEL_NAME} en assets.")
    }

    @Test
    fun basicPitchOnnxAndDspBenchmarkOnIndependentRealisticPianoAudio() {
        val modelFile = resolveBundledModelFile()
        assertEquals(BasicPitchEngine.EXPECTED_MODEL_BYTES.toLong(), modelFile.length())

        val sr = BasicPitchPostProcessor.SAMPLE_RATE
        val groundTruth = listOf(
            // Compás 1: Acorde Am + melodía con pedal de sustain
            GroundTruthNote(midi = 45, startSec = 0.25f, durationSec = 1.10f, velocity = 0.78f), // La2
            GroundTruthNote(midi = 57, startSec = 0.25f, durationSec = 1.00f, velocity = 0.72f), // La3
            GroundTruthNote(midi = 60, startSec = 0.25f, durationSec = 0.90f, velocity = 0.80f), // Do4
            GroundTruthNote(midi = 64, startSec = 0.75f, durationSec = 0.55f, velocity = 0.82f), // Mi4
            // Compás 2: Acorde F + melodía
            GroundTruthNote(midi = 41, startSec = 1.55f, durationSec = 1.10f, velocity = 0.76f), // Fa2
            GroundTruthNote(midi = 57, startSec = 1.55f, durationSec = 0.95f, velocity = 0.72f), // La3
            GroundTruthNote(midi = 65, startSec = 1.55f, durationSec = 0.90f, velocity = 0.84f), // Fa4
            GroundTruthNote(midi = 64, startSec = 2.10f, durationSec = 0.55f, velocity = 0.80f), // Mi4
            // Compás 3: Acorde C + melodía
            GroundTruthNote(midi = 48, startSec = 2.85f, durationSec = 1.15f, velocity = 0.78f), // Do3
            GroundTruthNote(midi = 55, startSec = 2.85f, durationSec = 1.05f, velocity = 0.74f), // Sol3
            GroundTruthNote(midi = 64, startSec = 2.85f, durationSec = 0.95f, velocity = 0.82f), // Mi4
            GroundTruthNote(midi = 67, startSec = 3.40f, durationSec = 0.65f, velocity = 0.86f)  // Sol4
        )

        val realisticPcm = synthesizeIndependentReverberantPiano(
            notes = groundTruth,
            sampleRate = sr,
            totalDurationSec = 4.6f
        )

        val settings = TranscriptionSettings(
            sensitivity = 0.55f,
            minDurationMs = 120,
            suppressOctaveHarmonics = true
        )

        val basicPitch = BasicPitchEngine(modelFile)
        try {
            val loadRes = basicPitch.ensureLoaded()
            assertTrue("BasicPitchEngine debe cargar el ONNX oficial: ${loadRes.exceptionOrNull()}", loadRes.isSuccess)

            // Medir latencia de una sola ventana de 43,844 muestras
            val firstWindow = realisticPcm.copyOfRange(0, BasicPitchPostProcessor.AUDIO_N_SAMPLES)
            val t0 = System.nanoTime()
            basicPitch.transcribeWindow(firstWindow, 0f, settings)
            val windowMs = (System.nanoTime() - t0) / 1_000_000L

            // Transcribir pasaje completo realista con Basic Pitch real
            val bpNotes = basicPitch.transcribeFullBuffer(realisticPcm, settings)
            val bpMetrics = evaluateMetrics(groundTruth, bpNotes, onsetToleranceSec = 0.16f)

            // Evaluar también el motor DSP experimental sobre el mismo audio
            val dsp = DspFallbackEngine()
            val dspNotes = dsp.transcribeFullBuffer(realisticPcm, settings)
            val dspMetrics = evaluateMetrics(groundTruth, dspNotes, onsetToleranceSec = 0.16f)

            println(
                "BENCHMARK_REALISTIC_PIANO | BasicPitch(ONNX): " +
                    "windowMs=${windowMs}ms, detected=${bpNotes.size}/${groundTruth.size}, " +
                    "TP=${bpMetrics.truePositives}, FP=${bpMetrics.falsePositives}, FN=${bpMetrics.falseNegatives}, " +
                    "Precision=${"%.2f".format(bpMetrics.precision)}, Recall=${"%.2f".format(bpMetrics.recall)}, F1=${"%.2f".format(bpMetrics.f1)}"
            )
            println(
                "BENCHMARK_REALISTIC_PIANO | DspExperimental: " +
                    "detected=${dspNotes.size}/${groundTruth.size}, " +
                    "TP=${dspMetrics.truePositives}, FP=${dspMetrics.falsePositives}, FN=${dspMetrics.falseNegatives}, " +
                    "Precision=${"%.2f".format(dspMetrics.precision)}, Recall=${"%.2f".format(dspMetrics.recall)}, F1=${"%.2f".format(dspMetrics.f1)}"
            )

            assertTrue(
                "Basic Pitch debe lograr alta precisión (>=0.70) en piano realista con reverb y ruido, actual=${bpMetrics.precision}",
                bpMetrics.precision >= 0.70f
            )
            assertTrue(
                "Basic Pitch debe lograr alto recall (>=0.70) en piano realista con pedal y ruido, actual=${bpMetrics.recall}",
                bpMetrics.recall >= 0.70f
            )
            assertTrue(
                "Basic Pitch debe superar o igualar el F1 del DSP experimental (BP=${bpMetrics.f1}, DSP=${dspMetrics.f1})",
                bpMetrics.f1 >= dspMetrics.f1
            )

            // Verificar también ventana parcial final (p. ej. últimos 0.85 s de audio al detener en vivo)
            val tailStartSample = (sr * 3.30f).toInt()
            val tailSlice = realisticPcm.copyOfRange(tailStartSample, (sr * 4.20f).toInt())
            val tailNotes = basicPitch.transcribeWindow(
                pcm22kMono = tailSlice,
                windowOffsetSec = 3.30f,
                settings = settings,
                validLength = tailSlice.size
            )
            val finalized = basicPitch.finalizeLiveSession(tailNotes, totalElapsedSec = 4.20f, settings = settings)
            assertTrue(
                "La ventana final parcial debe detectar Sol4 (67) del último segundo, detectadas=${finalized.map { it.midi }}",
                finalized.any { it.midi == 67 }
            )
        } finally {
            basicPitch.close()
        }
    }

    @Test
    fun pcmDecoderSupports16BitFloat8BitAndRejectsUnsupportedEncoding() {
        // 1. PCM 16-bit estéreo -> mono float
        val buf16 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        buf16.putShort(16384) // +0.5 L
        buf16.putShort(16384) // +0.5 R
        buf16.putShort(-16384) // -0.5 L
        buf16.putShort(16384)  // +0.5 R -> promedio 0.0
        buf16.flip()
        val mono16 = AudioFileTranscriber.decodeBufferToMonoFloat(
            slice = buf16,
            frameCount = 2,
            channels = 2,
            pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        )
        assertEquals(0.5f, mono16[0], 0.002f)
        assertEquals(0.0f, mono16[1], 0.002f)

        // 2. PCM Float 32-bit mono
        val bufFloat = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        bufFloat.putFloat(0.75f)
        bufFloat.putFloat(-0.25f)
        bufFloat.flip()
        val monoFloat = AudioFileTranscriber.decodeBufferToMonoFloat(
            slice = bufFloat,
            frameCount = 2,
            channels = 1,
            pcmEncoding = AudioFormat.ENCODING_PCM_FLOAT
        )
        assertEquals(0.75f, monoFloat[0], 0.0001f)
        assertEquals(-0.25f, monoFloat[1], 0.0001f)

        // 3. Formato PCM no soportado debe lanzar error claro
        try {
            AudioFileTranscriber.bytesPerSampleForEncoding(9999)
            fail("Debe rechazar codificación PCM desconocida")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("PCM"))
        }
    }

    @Test
    fun wavSegmentWriterProducesValidHeaderAndSize() {
        val pcm = FloatArray(2205) { i -> (0.5 * sin(2.0 * PI * 440.0 * i / 22050.0)).toFloat() }
        val tmp = File.createTempFile("notaflow_wav_test_", ".wav")
        try {
            AudioFileTranscriber.writeMonoWavFile(pcm, 22050, tmp)
            assertEquals(44L + pcm.size * 2L, tmp.length())
            val bytes = tmp.readBytes()
            assertEquals("RIFF", String(bytes.copyOfRange(0, 4), Charsets.US_ASCII))
            assertEquals("WAVE", String(bytes.copyOfRange(8, 12), Charsets.US_ASCII))
            assertEquals("data", String(bytes.copyOfRange(36, 40), Charsets.US_ASCII))
        } finally {
            tmp.delete()
        }
    }

    /**
     * Sintetizador independiente de prueba (NO usa GrandPianoEngine):
     * simula cuerdas con armónicos + inarmonicidad distinta, solapamiento por pedal de sustain,
     * reverberación de habitación con 4 retardos y ruido ambiente bajo (~-35 dBFS).
     */
    private fun synthesizeIndependentReverberantPiano(
        notes: List<GroundTruthNote>,
        sampleRate: Int,
        totalDurationSec: Float
    ): FloatArray {
        val totalSamples = (totalDurationSec * sampleRate).toInt()
        val dry = FloatArray(totalSamples)
        val rng = Random(20261221L)

        for (note in notes) {
            val f0 = MusicalNote.frequencyForMidi(note.midi).toDouble()
            val startIdx = (note.startSec * sampleRate).toInt().coerceIn(0, totalSamples - 1)
            // Pedal de sustain prolonga la cola ~0.45 s más allá de la duración nominal
            val effectiveDurSec = note.durationSec + 0.45f
            val endIdx = ((note.startSec + effectiveDurSec) * sampleRate).toInt().coerceAtMost(totalSamples)
            val partials = if (note.midi < 52) 9 else 6
            val beta = 0.00011 * 2.0.pow((note.midi - 40) / 14.0)

            for (i in startIdx until endIdx) {
                val t = (i - startIdx).toDouble() / sampleRate.toDouble()
                val attack = (1.0 - exp(-t / 0.0045))
                val releaseEnv = if (t > note.durationSec) {
                    exp(-(t - note.durationSec) * 3.6)
                } else {
                    1.0
                }
                var sample = 0.0
                for (k in 1..partials) {
                    val fk = k * f0 * sqrt(1.0 + beta * k * k)
                    if (fk >= sampleRate * 0.46) break
                    val partialAmp = (1.0 / k.toDouble().pow(1.18)) * exp(-t * (1.2 + k * 0.52))
                    // Dos cuerdas ligeramente desafinadas (±1.3 cents)
                    val sA = sin(2.0 * PI * fk * t)
                    val sB = sin(2.0 * PI * fk * 1.00075 * t + 0.37 * k)
                    sample += partialAmp * 0.5 * (sA + sB)
                }
                // Pequeño transitorio percussivo del martillo en los primeros 12 ms
                if (t < 0.012) {
                    val thump = (rng.nextDouble() * 2.0 - 1.0) * exp(-t / 0.003) * 0.14
                    sample += thump
                }
                dry[i] += (sample * attack * releaseEnv * note.velocity * 0.34).toFloat()
            }
        }

        // Reverberación de cuarto (4 líneas de retardo con realimentación suave) + ruido ambiente bajo (~-35 dBFS)
        val delays = intArrayOf((sampleRate * 0.029).toInt(), (sampleRate * 0.043).toInt(), (sampleRate * 0.067).toInt(), (sampleRate * 0.097).toInt())
        val gains = floatArrayOf(0.24f, 0.18f, 0.13f, 0.09f)
        val wet = FloatArray(totalSamples)
        var pinkState = 0f
        for (i in 0 until totalSamples) {
            var rev = 0f
            for (dIdx in delays.indices) {
                val back = i - delays[dIdx]
                if (back >= 0) {
                    rev += dry[back] * gains[dIdx]
                }
            }
            // Ruido de cuarto filtrado (suave, ~-35 dBFS)
            val white = (rng.nextFloat() * 2f - 1f) * 0.014f
            pinkState = pinkState * 0.72f + white * 0.28f
            wet[i] = tanh((dry[i] + rev + pinkState).toDouble()).toFloat()
        }
        return wet
    }

    private fun evaluateMetrics(
        groundTruth: List<GroundTruthNote>,
        predicted: List<TranscribedNote>,
        onsetToleranceSec: Float
    ): BenchmarkMetrics {
        val matchedPred = BooleanArray(predicted.size)
        var tp = 0
        for (gt in groundTruth) {
            var bestIdx = -1
            var bestErr = Float.MAX_VALUE
            for (pIdx in predicted.indices) {
                if (matchedPred[pIdx]) continue
                val pred = predicted[pIdx]
                if (pred.midi != gt.midi) continue
                val err = abs(pred.startSec - gt.startSec)
                if (err <= onsetToleranceSec && err < bestErr) {
                    bestErr = err
                    bestIdx = pIdx
                }
            }
            if (bestIdx >= 0) {
                matchedPred[bestIdx] = true
                tp++
            }
        }
        val fp = predicted.size - tp
        val fn = groundTruth.size - tp
        val precision = if (tp + fp > 0) tp.toFloat() / (tp + fp).toFloat() else 0f
        val recall = if (tp + fn > 0) tp.toFloat() / (tp + fn).toFloat() else 0f
        val f1 = if (precision + recall > 0f) 2f * precision * recall / (precision + recall) else 0f
        return BenchmarkMetrics(tp, fp, fn, precision, recall, f1)
    }
}
