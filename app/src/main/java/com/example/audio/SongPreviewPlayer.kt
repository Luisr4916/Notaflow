package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.example.model.PianoLesson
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
import kotlin.math.tanh

data class SongPreviewState(
    val playingSongId: String? = null,
    val progress: Float = 0f
)

/**
 * Reproductor de vista previa polifónico con sonido de Piano de Cola de Concierto
 * ([GrandPianoEngine]) mediante [AudioTrack] en modo streaming.
 *
 * Reproduce cualquier canción del catálogo, lección o partitura importada con timbre real
 * de Grand Piano, apagador (damper) realista al finalizar cada nota y calidez de sala de conciertos.
 */
class SongPreviewPlayer(
    private val sampleRate: Int = GrandPianoEngine.DEFAULT_SAMPLE_RATE
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playbackJob: Job? = null

    private val _state = MutableStateFlow(SongPreviewState())
    val state: StateFlow<SongPreviewState> = _state.asStateFlow()

    private data class ScheduledPianoNote(
        val startSample: Long,
        val releaseStartSample: Long,
        val endSample: Long,
        val samples: FloatArray,
        val velocity: Float
    )

    fun togglePreview(lesson: PianoLesson) {
        if (_state.value.playingSongId == lesson.id) {
            stop()
            return
        }
        play(lesson)
    }

    fun play(lesson: PianoLesson) {
        stop()
        if (lesson.notes.isEmpty()) return

        _state.value = SongPreviewState(playingSongId = lesson.id, progress = 0f)

        playbackJob = scope.launch {
            val bpm = lesson.bpm.coerceIn(40, 240)
            val secondsPerBeat = 60.0 / bpm.toDouble()
            val firstBeat = lesson.notes.minOf { it.startBeat }

            // Pre-obtener del banco acústico todas las notas únicas de esta canción
            val uniqueMidis = lesson.notes.map { it.midiNote }.distinct()
            val sampleMap = HashMap<Int, FloatArray>(uniqueMidis.size)
            for (midi in uniqueMidis) {
                if (!isActive) return@launch
                sampleMap[midi] = GrandPianoEngine.getOrSynthesizeNote(midi, sampleRate)
            }

            // Cola natural de apagador / pedal suave de piano de cola (0.55s tras soltar la tecla)
            val damperReleaseSamples = (sampleRate * 0.55).toLong()

            val scheduled = lesson.notes
                .sortedBy { it.startBeat }
                .mapIndexed { idx, note ->
                    val noteSamples = sampleMap.getValue(note.midiNote)
                    val startSec = ((note.startBeat - firstBeat).coerceAtLeast(0f)) * secondsPerBeat
                    val holdSec = (note.durationBeats * secondsPerBeat).coerceAtLeast(0.24)
                    val startSample = (startSec * sampleRate).toLong()
                    val releaseStart = startSample + (holdSec * sampleRate).toLong()
                    val naturalEnd = startSample + noteSamples.size.toLong()
                    val endSample = minOf(naturalEnd, releaseStart + damperReleaseSamples)

                    // Dinámica sutil musical (ligero acento en tiempos fuertes)
                    val beatFrac = (note.startBeat - firstBeat) % 4f
                    val velocity = if (idx == 0 || beatFrac < 0.25f) 0.92f else 0.80f

                    ScheduledPianoNote(
                        startSample = startSample,
                        releaseStartSample = releaseStart,
                        endSample = endSample,
                        samples = noteSamples,
                        velocity = velocity
                    )
                }

            val maxPreviewSamples = sampleRate.toLong() * MAX_PREVIEW_SECONDS
            val tailReverbSamples = (sampleRate * 0.55).toLong()
            val totalSamples = ((scheduled.maxOfOrNull { it.endSample } ?: 0L) + tailReverbSamples)
                .coerceAtMost(maxPreviewSamples)
                .coerceAtLeast(sampleRate / 4L)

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
                Log.w(TAG, "Error inicializando AudioTrack de preview Grand Piano: ${e.message}")
                _state.value = SongPreviewState()
                return@launch
            }

            try {
                track.play()
                val pcmChunk = ShortArray(CHUNK_SAMPLES)
                val hall = GrandPianoEngine.ConcertHallWarmth(sampleRate)
                var cursor = 0L
                var nextNoteIdx = 0
                val activeNotes = ArrayList<ScheduledPianoNote>(16)

                while (isActive && cursor < totalSamples) {
                    val chunkEnd = (cursor + CHUNK_SAMPLES).coerceAtMost(totalSamples)
                    val count = (chunkEnd - cursor).toInt()

                    while (nextNoteIdx < scheduled.size && scheduled[nextNoteIdx].startSample < chunkEnd) {
                        activeNotes.add(scheduled[nextNoteIdx])
                        nextNoteIdx++
                    }
                    activeNotes.removeAll { it.endSample <= cursor }

                    for (i in 0 until count) {
                        val samplePos = cursor + i
                        var mix = 0f

                        for (nIdx in 0 until activeNotes.size) {
                            val note = activeNotes[nIdx]
                            if (samplePos < note.startSample || samplePos >= note.endSample) continue
                            val offset = (samplePos - note.startSample).toInt()
                            if (offset < 0 || offset >= note.samples.size) continue

                            // Envolvente de apagador suave cuando termina la duración de la nota
                            val damperEnv = if (samplePos > note.releaseStartSample) {
                                val rem = (note.endSample - samplePos).toFloat() /
                                    (note.endSample - note.releaseStartSample).coerceAtLeast(1L).toFloat()
                                rem * rem
                            } else {
                                1f
                            }

                            mix += note.samples[offset] * note.velocity * damperEnv
                        }

                        val warm = hall.process(mix * 0.72f, wetMix = 0.18f)
                        val shaped = tanh(warm.toDouble()).toFloat() * 0.90f
                        pcmChunk[i] = (shaped * Short.MAX_VALUE)
                            .toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            .toShort()
                    }

                    if (!isActive) break
                    track.write(pcmChunk, 0, count)
                    cursor = chunkEnd

                    val fraction = (cursor.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f)
                    if (_state.value.playingSongId == lesson.id) {
                        _state.value = SongPreviewState(playingSongId = lesson.id, progress = fraction)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error durante reproducción preview Grand Piano: ${e.message}")
            } finally {
                try {
                    track.pause()
                    track.flush()
                    track.stop()
                } catch (_: Exception) {
                }
                track.release()
                if (_state.value.playingSongId == lesson.id) {
                    _state.value = SongPreviewState()
                }
            }
        }
    }

    fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        _state.value = SongPreviewState()
    }

    fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val TAG = "SongPreviewPlayer"
        private const val CHUNK_SAMPLES = 2048
        private const val MAX_PREVIEW_SECONDS = 240L
    }
}
