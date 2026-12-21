package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.example.model.MusicalNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.tanh

/**
 * Sintetizador de Piano de Cola (Concert Grand Piano) en tiempo real de baja latencia
 * mediante un mezclador polifónico continuo (hasta 16 voces simultáneas) sobre un único
 * [AudioTrack] en modo streaming (44.1 kHz, PCM 16-bit).
 *
 * Permite tocar acordes, arpegios rápidos y notas sostenidas con resonancia natural de
 * piano de cola y sala de conciertos sin cortes bruscos ni saturación de instancias AudioTrack.
 */
class PianoSynthesizer(
    private val sampleRate: Int = GrandPianoEngine.DEFAULT_SAMPLE_RATE
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class ActiveVoice(
        val midi: Int,
        val samples: FloatArray,
        var cursor: Int = 0,
        var gain: Float = 1.0f,
        @Volatile var damping: Boolean = false
    )

    private val activeVoices = CopyOnWriteArrayList<ActiveVoice>()
    private val mixerLock = Any()
    private var mixerJob: Job? = null

    @Volatile
    var enabled: Boolean = true

    init {
        // Precalentar octava central en segundo plano para latencia cero en la primera tecla pulsada
        scope.launch {
            GrandPianoEngine.prewarmRange(startMidi = 48, endMidi = 72, sampleRate = sampleRate)
        }
    }

    fun playNote(note: MusicalNote, velocity: Float = 0.92f) {
        if (!enabled) return
        scope.launch {
            try {
                val samples = GrandPianoEngine.getOrSynthesizeNote(note.midiNumber, sampleRate)
                enqueueVoice(note.midiNumber, samples, velocity.coerceIn(0.25f, 1.0f))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo reproducir nota Grand Piano ${note.label}: ${e.message}")
            }
        }
    }

    private fun enqueueVoice(midi: Int, samples: FloatArray, velocity: Float) {
        // Si la misma tecla ya está sonando, apagar suavemente la voz previa (comportamiento real de macillo/apagador)
        for (voice in activeVoices) {
            if (voice.midi == midi && !voice.damping) {
                voice.damping = true
            }
        }
        // Limitar polifonía máxima a 16 voces apagando suavemente la más antigua
        while (activeVoices.size >= MAX_POLYPHONY) {
            activeVoices.removeAt(0)
        }
        activeVoices.add(ActiveVoice(midi = midi, samples = samples, gain = velocity))
        ensureMixerRunning()
    }

    private fun ensureMixerRunning() {
        synchronized(mixerLock) {
            if (mixerJob?.isActive == true) return
            mixerJob = scope.launch {
                runStreamingMixerLoop()
            }
        }
    }

    private fun runStreamingMixerLoop() {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_SAMPLES * 4)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo inicializar AudioTrack del sintetizador Grand Piano: ${e.message}")
            return
        }

        val hall = GrandPianoEngine.ConcertHallWarmth(sampleRate)
        val pcmChunk = ShortArray(CHUNK_SAMPLES)
        var silentChunks = 0

        try {
            track.play()
            while (scope.isActive) {
                if (activeVoices.isEmpty()) {
                    // Dejar respirar la cola de sala (~350ms) antes de dormir el hilo de audio
                    silentChunks++
                    if (silentChunks > IDLE_SILENT_CHUNKS) break
                } else {
                    silentChunks = 0
                }

                for (i in 0 until CHUNK_SAMPLES) {
                    var mix = 0f
                    val iterator = activeVoices.iterator()
                    while (iterator.hasNext()) {
                        val v = iterator.next()
                        val idx = v.cursor
                        if (idx >= v.samples.size || v.gain < 0.0005f) {
                            activeVoices.remove(v)
                            continue
                        }
                        mix += v.samples[idx] * v.gain
                        v.cursor = idx + 1
                        if (v.damping) {
                            // Apagador suave (~35 ms) cuando se vuelve a pulsar la misma tecla
                            v.gain *= DAMPER_FADE_STEP
                        }
                    }

                    val resonant = hall.process(mix * 0.76f, wetMix = 0.16f)
                    val limited = tanh(resonant.toDouble()).toFloat() * 0.90f
                    pcmChunk[i] = (limited * Short.MAX_VALUE)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }

                track.write(pcmChunk, 0, CHUNK_SAMPLES)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error en el mezclador polifónico Grand Piano: ${e.message}")
        } finally {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Exception) {
            }
            track.release()
        }
    }

    fun release() {
        activeVoices.clear()
        mixerJob?.cancel()
        scope.cancel()
    }

    companion object {
        private const val TAG = "PianoSynthesizer"
        private const val CHUNK_SAMPLES = 512 // ~11.6 ms de latencia por bloque
        private const val MAX_POLYPHONY = 16
        private const val IDLE_SILENT_CHUNKS = 36 // ~420 ms de cola de sala antes de pausar AudioTrack
        private const val DAMPER_FADE_STEP = 0.9972f
    }
}
