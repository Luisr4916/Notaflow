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
import kotlin.math.sqrt

/**
 * Captura de micrófono en tiempo real orientada a piano acústico / bocina.
 *
 * - Usa [MediaRecorder.AudioSource.UNPROCESSED] (API 24+) o [MediaRecorder.AudioSource.VOICE_RECOGNITION]
 *   y desactiva explícitamente AEC, NS y AGC para no destruir el timbre ni el sostenido del piano.
 * - Aplica filtro pasa-altos suave a 20 Hz.
 * - Convierte la señal a mono 22,050 Hz con filtro antialiasing y entrega ventanas deslizantes
 *   de 2.0 s cada 0.5 s al motor polifónico sin bloquear el hilo de interfaz.
 */
class LiveTranscriptionRecorder {

    private var recordJob: Job? = null
    @Volatile
    private var isRunning = false

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onLevelUpdate: (InputLevelMeter, Float) -> Unit,
        onWindowReady: (pcm22kWindow: FloatArray, windowOffsetSec: Float, elapsedSec: Float) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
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

                val targetRate = PolyphonicPianoTranscriber.TARGET_SAMPLE_RATE
                val hpFilter = HighPassFilter20Hz(targetRate)
                val decimationRatio = captureRate.toDouble() / targetRate.toDouble()

                val readChunkSamples = max(512, captureRate / 20) // ~50 ms por lectura para medidor VU fluido
                val pcmShort = ShortArray(readChunkSamples)

                val windowSize = PolyphonicPianoTranscriber.WINDOW_SAMPLES // 2.0 s @ 22050 Hz
                val hopSize = PolyphonicPianoTranscriber.HOP_SAMPLES       // 0.5 s @ 22050 Hz
                val ringBuffer = FloatArray(windowSize)
                var ringWritePos = 0
                var total22kSamples: Long = 0L
                var samplesSinceLastHop = 0

                // Acumulador de fase para remuestreo exacto cuando captureRate != 22050
                var resamplePhase = 0.0
                var prevSample = 0f

                while (isActive && isRunning) {
                    val readCount = recorder.read(pcmShort, 0, pcmShort.size)
                    if (readCount <= 0) continue

                    var sumSq = 0.0
                    var peak = 0f

                    // Remuestreo a 22,050 Hz + filtro pasa-altos 20 Hz + medición RMS/Peak real
                    if (captureRate == targetRate) {
                        for (i in 0 until readCount) {
                            val raw = pcmShort[i] / 32768f
                            val filtered = hpFilter.processSample(raw)
                            val a = abs(filtered)
                            if (a > peak) peak = a
                            sumSq += filtered * filtered

                            ringBuffer[ringWritePos] = filtered
                            ringWritePos = (ringWritePos + 1) % windowSize
                            total22kSamples++
                            samplesSinceLastHop++
                        }
                    } else if (captureRate == targetRate * 2) {
                        // Caso más común: 44,100 Hz -> 22,050 Hz con promedio antialiasing de 2 muestras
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
                            ringWritePos = (ringWritePos + 1) % windowSize
                            total22kSamples++
                            samplesSinceLastHop++
                            i += 2
                        }
                    } else {
                        // Remuestreo lineal general (p. ej. 48,000 Hz -> 22,050 Hz)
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
                                ringWritePos = (ringWritePos + 1) % windowSize
                                total22kSamples++
                                samplesSinceLastHop++
                            }
                            prevSample = cur
                        }
                    }

                    val rmsDenom = if (captureRate == targetRate * 2) max(1, readCount / 2) else readCount
                    val rms = sqrt(sumSq / rmsDenom.toDouble()).toFloat()
                    val meter = buildLevelMeter(rms, peak)
                    val elapsedSec = total22kSamples.toFloat() / targetRate.toFloat()
                    onLevelUpdate(meter, elapsedSec)

                    // Disparar ventana deslizante cada 0.5 s una vez que hay al menos 1.0 s capturado
                    if (samplesSinceLastHop >= hopSize && total22kSamples >= hopSize * 2L) {
                        samplesSinceLastHop %= hopSize
                        val validCount = minOf(total22kSamples.toInt(), windowSize)
                        val orderedWindow = FloatArray(validCount)
                        val startIdx = (ringWritePos - validCount + windowSize) % windowSize
                        for (k in 0 until validCount) {
                            orderedWindow[k] = ringBuffer[(startIdx + k) % windowSize]
                        }
                        val windowOffsetSec = ((total22kSamples - validCount).coerceAtLeast(0L)).toFloat() /
                            targetRate.toFloat()
                        onWindowReady(orderedWindow, windowOffsetSec, elapsedSec)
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

    fun stop() {
        isRunning = false
        recordJob?.cancel()
        recordJob = null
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
