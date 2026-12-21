package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.model.TranscribedNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.tanh

/**
 * Reproductor polifónico de transcripciones basado en [GrandPianoEngine] (88 teclas A0..C8).
 * Permite escuchar la transcripción completa con cursor sincronizado y previsualizar notas individuales al editar.
 */
class TranscriptionPlayer {

    companion object {
        private const val SAMPLE_RATE = GrandPianoEngine.DEFAULT_SAMPLE_RATE
        private const val CHUNK_SAMPLES = 1024
        private const val DAMPER_RELEASE_SEC = 0.48f
    }

    private var playJob: Job? = null
    private var auditionJob: Job? = null

    fun play(
        notes: List<TranscribedNote>,
        scope: CoroutineScope,
        startFromSec: Float = 0f,
        onPlayheadSec: (Float) -> Unit,
        onFinished: () -> Unit
    ) {
        stop()
        if (notes.isEmpty()) {
            onFinished()
            return
        }

        playJob = scope.launch(Dispatchers.Default) {
            var track: AudioTrack? = null
            try {
                val sorted = notes.sortedBy { it.startSec }
                val totalEndSec = (sorted.maxOfOrNull { it.endSec } ?: 0f) + 1.4f
                val safeStart = startFromSec.coerceIn(0f, (totalEndSec - 0.1f).coerceAtLeast(0f))

                // Precalentar únicamente las notas MIDI presentes en esta transcripción
                val uniqueMidis = sorted.map { it.midi }.distinct()
                val noteSamplesByMidi = HashMap<Int, FloatArray>(uniqueMidis.size)
                for (midi in uniqueMidis) {
                    if (!isActive) return@launch
                    noteSamplesByMidi[midi] = GrandPianoEngine.getOrSynthesizeNote(midi, SAMPLE_RATE)
                }

                data class ScheduledVoice(
                    val samples: FloatArray,
                    val startSample: Int,
                    val releaseStartSample: Int,
                    val releaseEndSample: Int,
                    val gain: Float
                )

                val damperSamples = (DAMPER_RELEASE_SEC * SAMPLE_RATE).toInt().coerceAtLeast(1)
                val voices = sorted.mapNotNull { note ->
                    val bank = noteSamplesByMidi[note.midi] ?: return@mapNotNull null
                    val sStart = ((note.startSec - safeStart) * SAMPLE_RATE).toInt()
                    val durSamples = (note.durationSec.coerceAtLeast(0.08f) * SAMPLE_RATE).toInt()
                    val relStart = sStart + durSamples
                    val relEnd = min(sStart + bank.size, relStart + damperSamples)
                    if (relEnd <= 0) return@mapNotNull null
                    ScheduledVoice(
                        samples = bank,
                        startSample = sStart,
                        releaseStartSample = relStart,
                        releaseEndSample = relEnd,
                        gain = (0.32f + note.velocity.coerceIn(0.15f, 1f) * 0.42f)
                    )
                }

                val totalSamples = ((totalEndSec - safeStart) * SAMPLE_RATE).toInt().coerceAtLeast(CHUNK_SAMPLES)
                val minBufBytes = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufferBytes = maxOf(minBufBytes * 2, CHUNK_SAMPLES * 4)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                val reverb = GrandPianoEngine.ConcertHallWarmth(SAMPLE_RATE)
                val mix = FloatArray(CHUNK_SAMPLES)
                val pcmOut = ShortArray(CHUNK_SAMPLES)
                var cursor = 0

                while (isActive && cursor < totalSamples) {
                    val count = min(CHUNK_SAMPLES, totalSamples - cursor)
                    mix.fill(0f, 0, count)

                    for (v in voices) {
                        val vStart = v.startSample
                        val vEnd = v.releaseEndSample
                        if (vEnd <= cursor || vStart >= cursor + count) continue

                        val from = maxOf(cursor, vStart)
                        val to = minOf(cursor + count, vEnd)
                        for (pos in from until to) {
                            val idx = pos - vStart
                            if (idx !in v.samples.indices) continue
                            var s = v.samples[idx] * v.gain
                            if (pos >= v.releaseStartSample) {
                                val relFrac = (pos - v.releaseStartSample).toFloat() /
                                    maxOf(1, v.releaseEndSample - v.releaseStartSample).toFloat()
                                val env = 0.5f * (1f + cos(PI * relFrac.coerceIn(0f, 1f)).toFloat())
                                s *= env
                            }
                            mix[pos - cursor] += s
                        }
                    }

                    for (i in 0 until count) {
                        val wet = reverb.process(mix[i])
                        val limited = tanh((wet * 0.92).toDouble()).toFloat()
                        pcmOut[i] = (limited.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                    }

                    track.write(pcmOut, 0, count)
                    cursor += count
                    onPlayheadSec(safeStart + (cursor.toFloat() / SAMPLE_RATE.toFloat()))
                }
            } catch (_: Throwable) {
                // Cancelación o cierre limpio
            } finally {
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
                onFinished()
            }
        }
    }

    /**
     * Previsualiza una sola tecla en Grand Piano al seleccionar o arrastrar una nota en el editor.
     */
    fun auditionSingleNote(midi: Int, velocity: Float, scope: CoroutineScope) {
        auditionJob?.cancel()
        auditionJob = scope.launch(Dispatchers.Default) {
            var track: AudioTrack? = null
            try {
                val samples = GrandPianoEngine.getOrSynthesizeNote(midi, SAMPLE_RATE)
                val previewLen = min(samples.size, (SAMPLE_RATE * 0.55f).toInt())
                val pcm = ShortArray(previewLen)
                val gain = (0.38f + velocity.coerceIn(0.2f, 1f) * 0.40f)
                val fadeSamples = (SAMPLE_RATE * 0.14f).toInt().coerceAtLeast(1)
                for (i in 0 until previewLen) {
                    var s = samples[i] * gain
                    val remain = previewLen - i
                    if (remain < fadeSamples) {
                        s *= remain.toFloat() / fadeSamples.toFloat()
                    }
                    pcm[i] = (tanh(s.toDouble()) * Short.MAX_VALUE).toInt().toShort()
                }

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                kotlinx.coroutines.delay(580L)
            } catch (_: Throwable) {
                // Ignorar cancelación rápida al arrastrar
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        auditionJob?.cancel()
        auditionJob = null
    }
}
