package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.example.model.DetectedNote
import com.example.model.NoteInputOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * Detector de tono en tiempo real mediante micrófono usando [AudioRecord]
 * (44100 Hz, MONO, PCM_16BIT) + algoritmo YIN en Kotlin puro + Noise Gate RMS +
 * filtro de estabilidad por ventanas consecutivas.
 */
class MicrophonePitchDetector(
    private val sampleRate: Int = 44100,
    private val windowSize: Int = 2048,
    private val hopSize: Int = 1024,
    initialNoiseGateRms: Float = 0.025f,
    initialStabilityFrames: Int = 3
) : NoteInputSource {

    private val yinDetector = YinPitchDetector(
        sampleRate = sampleRate,
        bufferSize = windowSize
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var noiseGateRms: Float = initialNoiseGateRms.coerceIn(0.004f, 0.25f)

    @Volatile
    private var requiredStabilityFrames: Int = initialStabilityFrames.coerceIn(2, 5)

    @Volatile
    private var suppressUntilElapsedRealtimeMs: Long = 0L

    private val eventCounter = AtomicLong(1L)

    private val _detectedNote = MutableStateFlow<DetectedNote?>(null)
    override val detectedNote: StateFlow<DetectedNote?> = _detectedNote.asStateFlow()

    private val _currentRms = MutableStateFlow(0f)
    override val currentRms: StateFlow<Float> = _currentRms.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    fun updateNoiseGateRms(rmsThreshold: Float) {
        noiseGateRms = rmsThreshold.coerceIn(0.004f, 0.25f)
    }

    fun updateStabilityFrames(frames: Int) {
        requiredStabilityFrames = frames.coerceIn(2, 5)
    }

    /**
     * Silencia brevemente la detección del micrófono cuando el sintetizador táctil suena
     * por los altavoces del teléfono, evitando eco o doble disparo.
     */
    fun suppressEchoFor(durationMs: Long) {
        val target = SystemClock.elapsedRealtime() + durationMs
        if (target > suppressUntilElapsedRealtimeMs) {
            suppressUntilElapsedRealtimeMs = target
        }
    }

    @SuppressLint("MissingPermission")
    override fun start() {
        if (captureJob?.isActive == true) return

        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes == AudioRecord.ERROR || minBufBytes == AudioRecord.ERROR_BAD_VALUE) {
            Log.e(TAG, "AudioRecord no soportado con 44100Hz MONO PCM_16BIT")
            return
        }

        val bufferBytes = max(minBufBytes, windowSize * 4)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Permiso RECORD_AUDIO no concedido todavía", e)
            return
        } catch (e: Exception) {
            Log.e(TAG, "Error creando AudioRecord", e)
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord falló al inicializarse")
            recorder.release()
            return
        }

        audioRecord = recorder
        try {
            recorder.startRecording()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "No se pudo iniciar la grabación de audio", e)
            recorder.release()
            audioRecord = null
            return
        }

        _isListening.value = true

        captureJob = scope.launch {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val pcmChunk = ShortArray(hopSize)
            val analysisWindow = FloatArray(windowSize)
            var filledSamples = 0

            // Estado del filtro de estabilidad (requiere N ventanas consecutivas con la misma nota)
            var candidateMidi: Int? = null
            var consecutiveHits = 0
            var lastEmittedMidi: Int? = null
            var lastEmittedRms = 0f
            var silenceFrames = 0

            try {
                while (isActive) {
                    val readCount = recorder.read(pcmChunk, 0, hopSize)
                    if (readCount <= 0) continue

                    // Desplazar ventana deslizante con 50% de solapamiento
                    if (filledSamples < windowSize) {
                        val copyLen = minOf(readCount, windowSize - filledSamples)
                        for (i in 0 until copyLen) {
                            analysisWindow[filledSamples + i] = pcmChunk[i] / 32768f
                        }
                        filledSamples += copyLen
                        if (filledSamples < windowSize) continue
                    } else {
                        val shift = readCount.coerceAtMost(windowSize)
                        System.arraycopy(analysisWindow, shift, analysisWindow, 0, windowSize - shift)
                        val startPos = windowSize - shift
                        for (i in 0 until shift) {
                            analysisWindow[startPos + i] = pcmChunk[i] / 32768f
                        }
                    }

                    val rms = yinDetector.computeRms(analysisWindow, windowSize)
                    _currentRms.value = rms

                    // Ignorar brevemente mientras el sintetizador interno suena
                    if (SystemClock.elapsedRealtime() < suppressUntilElapsedRealtimeMs) {
                        candidateMidi = null
                        consecutiveHits = 0
                        continue
                    }

                    val gate = noiseGateRms
                    val result = yinDetector.detectPitch(analysisWindow, gate)

                    if (result == null) {
                        silenceFrames++
                        if (silenceFrames >= 2) {
                            candidateMidi = null
                            consecutiveHits = 0
                            lastEmittedMidi = null
                            lastEmittedRms = 0f
                            if (_detectedNote.value != null) {
                                _detectedNote.value = null
                            }
                        }
                        continue
                    }

                    silenceFrames = 0
                    val detectedMidi = result.note.midiNumber

                    if (detectedMidi == candidateMidi) {
                        consecutiveHits++
                    } else {
                        candidateMidi = detectedMidi
                        consecutiveHits = 1
                    }

                    val neededFrames = requiredStabilityFrames
                    if (consecutiveHits >= neededFrames) {
                        val isNewNote = lastEmittedMidi != detectedMidi
                        // Permitir re-disparo de la misma nota (ej. E4 -> E4 en Oda a la Alegría)
                        // si se detecta un nuevo ataque acústico (incremento de amplitud RMS >= 45%)
                        val isSameNoteReAttack = !isNewNote &&
                            result.rmsAmplitude > lastEmittedRms * 1.45f &&
                            result.rmsAmplitude > gate * 1.4f

                        if (isNewNote || isSameNoteReAttack) {
                            lastEmittedMidi = detectedMidi
                            lastEmittedRms = result.rmsAmplitude
                            _detectedNote.value = DetectedNote(
                                note = result.note,
                                frequencyHz = result.frequencyHz,
                                centsOffset = result.centsOffset,
                                rmsAmplitude = result.rmsAmplitude,
                                confidence = result.confidence,
                                origin = NoteInputOrigin.MICROPHONE,
                                timestampMs = System.currentTimeMillis(),
                                eventId = eventCounter.getAndIncrement()
                            )
                        } else {
                            // Seguir el decaimiento natural para detectar futuros re-ataques
                            lastEmittedRms = minOf(lastEmittedRms, result.rmsAmplitude)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Bucle de captura detenido: ${e.message}")
            } finally {
                _isListening.value = false
                _currentRms.value = 0f
            }
        }
    }

    override fun stop() {
        captureJob?.cancel()
        captureJob = null
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            try {
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            } catch (_: Exception) {
            }
            try {
                rec.release()
            } catch (_: Exception) {
            }
        }
        _isListening.value = false
        _currentRms.value = 0f
        _detectedNote.value = null
    }

    override fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val TAG = "MicPitchDetector"
    }
}
