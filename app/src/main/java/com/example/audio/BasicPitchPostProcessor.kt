package com.example.audio

import com.example.model.Piano88Theory
import com.example.model.TranscribedNote
import com.example.model.TranscriptionSettings
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Post-proceso oficial de Spotify Basic Pitch (`basic_pitch/note_creation.py`) portado a Kotlin puro.
 *
 * Implementa fielmente:
 * 1. [getInferredOnsets]: refuerza `onsets` con diferencias positivas de `frames` (`n_diff = 2`).
 * 2. Detección de máximos locales temporales (`argrelmax`) en `onsets >= onsetThreshold`, recorridos
 *    en orden inverso de tiempo con seguimiento hacia adelante (`energyTol = 11` fotogramas).
 * 3. `melodia_trick`: rescate iterativo de picos residuales de `frames > frameThreshold` hacia adelante y atrás.
 * 4. Integración de `contours` (264 bins = 3 bins/semitono) para afinar la amplitud/confianza de cada nota.
 * 5. Conversión oficial de fotogramas a segundos (`FFT_HOP = 256`, `AUDIO_SAMPLE_RATE = 22050`, `ANNOT_N_FRAMES = 172`),
 *    filtro de duración mínima y supresión opcional de armónicos de octava.
 */
object BasicPitchPostProcessor {

    const val SAMPLE_RATE = 22050
    const val FFT_HOP = 256
    const val AUDIO_N_SAMPLES = 43844 // 22050 * 2 - 256
    const val ANNOTATIONS_FPS = SAMPLE_RATE / FFT_HOP // 86
    const val ANNOT_N_FRAMES = 172 // 86 * 2
    const val N_FREQ_BINS_NOTES = 88
    const val N_FREQ_BINS_CONTOURS = 264 // 88 * 3
    const val MIDI_OFFSET = Piano88Theory.MIN_MIDI // 21 (A0)
    const val OVERLAPPING_FRAMES = 30 // 30 * 256 = 7680 muestras de traslape oficial en modo archivo
    const val OVERLAP_SAMPLES = OVERLAPPING_FRAMES * FFT_HOP
    const val FILE_HOP_SAMPLES = AUDIO_N_SAMPLES - OVERLAP_SAMPLES // 36,164 muestras (~1.64 s)

    private const val ENERGY_TOL_FRAMES = 11
    private const val MAGIC_ALIGNMENT_OFFSET = 0.0018f

    /**
     * Mapea el control de sensibilidad de la UI (0.15..0.90, defecto 0.55) a los umbrales
     * oficiales de Basic Pitch (defecto ~0.50 onset / ~0.30 frame).
     */
    fun thresholdsForSensitivity(sensitivity: Float): Pair<Float, Float> {
        val s = sensitivity.coerceIn(0.15f, 0.90f)
        // En s = 0.55 -> onset ≈ 0.52, frame ≈ 0.36 (equilibrio óptimo contra cola de pedal/reverb)
        val onsetThresh = (0.78f - s * 0.47f).coerceIn(0.28f, 0.75f)
        val frameThresh = (0.58f - s * 0.40f).coerceIn(0.18f, 0.54f)
        return onsetThresh to frameThresh
    }

    /**
     * Convierte un tensor plano `[frames, 88]` de activaciones de notas, onsets y contours `[frames, 264]`
     * en una lista de [TranscribedNote] reales con tiempos absolutos a partir de [windowOffsetSec].
     */
    fun outputToNotesPolyphonic(
        frames: Array<FloatArray>,
        onsets: Array<FloatArray>,
        contours: Array<FloatArray>?,
        windowOffsetSec: Float,
        validAudioSamples: Int,
        settings: TranscriptionSettings,
        inferOnsets: Boolean = true,
        melodiaTrick: Boolean = true
    ): List<TranscribedNote> {
        val nFrames = min(frames.size, onsets.size)
        if (nFrames < 3) return emptyList()

        val maxValidFrames = min(
            nFrames,
            ((validAudioSamples.toFloat() / FFT_HOP.toFloat()).roundToInt() + 2).coerceAtLeast(3)
        )
        val (onsetThresh, frameThresh) = thresholdsForSensitivity(settings.sensitivity)
        val minNoteLenFrames = max(
            2,
            ((settings.minDurationMs.coerceIn(50, 500) / 1000f) * (SAMPLE_RATE.toFloat() / FFT_HOP.toFloat())).roundToInt()
        )

        val effectiveOnsets = if (inferOnsets) {
            getInferredOnsets(onsets, frames, maxValidFrames, nDiff = 2)
        } else {
            Array(maxValidFrames) { t -> onsets[t].copyOf() }
        }

        // Copia mutable de energía restante (frames)
        val remainingEnergy = Array(maxValidFrames) { t -> frames[t].copyOf() }

        // 1. Encontrar máximos locales temporales en effectiveOnsets >= onsetThresh
        val onsetPeaks = mutableListOf<Pair<Int, Int>>() // (timeIdx, freqIdx)
        val heldRetriggerThresh = (onsetThresh * 1.28f).coerceAtMost(0.84f)
        for (t in 1 until maxValidFrames - 1) {
            val prev = effectiveOnsets[t - 1]
            val cur = effectiveOnsets[t]
            val next = effectiveOnsets[t + 1]
            for (f in 0 until N_FREQ_BINS_NOTES) {
                val v = cur[f]
                if (v >= onsetThresh && v > prev[f] && v > next[f]) {
                    // Si esta misma tecla ya llevaba varios fotogramas sostenida (pedal/acorde),
                    // exigir un ataque realmente marcado para partirla (evita falsos re-ataques simpáticos)
                    val alreadySustaining = t >= 3 &&
                        frames[t - 1][f] >= frameThresh &&
                        frames[t - 2][f] >= frameThresh &&
                        frames[t - 3][f] >= frameThresh
                    if (!alreadySustaining || onsets[t][f] >= heldRetriggerThresh) {
                        onsetPeaks.add(t to f)
                    }
                }
            }
        }
        // Recorrer de atrás hacia adelante en tiempo (igual que basic_pitch/note_creation.py)
        onsetPeaks.reverse()

        data class RawNoteEvent(
            val startFrame: Int,
            val endFrame: Int,
            val midi: Int,
            val amplitude: Float
        )

        val rawEvents = mutableListOf<RawNoteEvent>()

        for ((noteStartIdx, freqIdx) in onsetPeaks) {
            if (noteStartIdx >= maxValidFrames - 1) continue

            var i = noteStartIdx + 1
            var k = 0
            while (i < maxValidFrames - 1 && k < ENERGY_TOL_FRAMES) {
                if (remainingEnergy[i][freqIdx] < frameThresh) {
                    k++
                } else {
                    k = 0
                }
                i++
            }
            val noteEndIdx = (i - k).coerceAtLeast(noteStartIdx + 1)
            if (noteEndIdx - noteStartIdx <= minNoteLenFrames) continue

            zeroEnergyBand(remainingEnergy, noteStartIdx, noteEndIdx, freqIdx)

            val amp = computeNoteAmplitude(frames, contours, noteStartIdx, noteEndIdx, freqIdx)
            rawEvents.add(
                RawNoteEvent(
                    startFrame = noteStartIdx,
                    endFrame = noteEndIdx,
                    midi = freqIdx + MIDI_OFFSET,
                    amplitude = amp
                )
            )
        }

        // 2. Melodia trick: rescata notas sostenidas con ataque suave en la energía restante
        if (melodiaTrick) {
            var guard = 0
            while (guard < 512) {
                guard++
                var maxVal = frameThresh
                var bestT = -1
                var bestF = -1
                for (t in 0 until maxValidFrames) {
                    val row = remainingEnergy[t]
                    for (f in 0 until N_FREQ_BINS_NOTES) {
                        if (row[f] > maxVal) {
                            maxVal = row[f]
                            bestT = t
                            bestF = f
                        }
                    }
                }
                if (bestT < 0 || bestF < 0) break

                remainingEnergy[bestT][bestF] = 0f

                // Pase hacia adelante
                var i = bestT + 1
                var k = 0
                while (i < maxValidFrames - 1 && k < ENERGY_TOL_FRAMES) {
                    if (remainingEnergy[i][bestF] < frameThresh) {
                        k++
                    } else {
                        k = 0
                    }
                    zeroSingleFrameBand(remainingEnergy, i, bestF)
                    i++
                }
                val iEnd = (i - 1 - k).coerceIn(bestT, maxValidFrames - 1)

                // Pase hacia atrás
                i = bestT - 1
                k = 0
                while (i > 0 && k < ENERGY_TOL_FRAMES) {
                    if (remainingEnergy[i][bestF] < frameThresh) {
                        k++
                    } else {
                        k = 0
                    }
                    zeroSingleFrameBand(remainingEnergy, i, bestF)
                    i--
                }
                val iStart = (i + 1 + k).coerceIn(0, bestT)

                if (iEnd - iStart <= minNoteLenFrames) continue

                val amp = computeNoteAmplitude(frames, contours, iStart, iEnd, bestF)
                rawEvents.add(
                    RawNoteEvent(
                        startFrame = iStart,
                        endFrame = iEnd,
                        midi = bestF + MIDI_OFFSET,
                        amplitude = amp
                    )
                )
            }
        }

        val minDurSec = (settings.minDurationMs.coerceIn(50, 500)) / 1000f
        val converted = rawEvents.mapNotNull { ev ->
            val startSec = windowOffsetSec + modelFrameToTime(ev.startFrame)
            val endSec = windowOffsetSec + modelFrameToTime(ev.endFrame)
            val durSec = endSec - startSec
            if (durSec < minDurSec) return@mapNotNull null
            TranscribedNote(
                midi = ev.midi.coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI),
                startSec = startSec.coerceAtLeast(0f),
                durationSec = durSec,
                velocity = ev.amplitude.coerceIn(0.18f, 1.0f)
            )
        }

        val cleaned = if (settings.suppressOctaveHarmonics) {
            suppressOctaveGhosts(converted)
        } else {
            converted
        }
        return cleaned.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
    }

    /**
     * Equivalente a `unwrap_output` en Spotify Basic Pitch: recorta la mitad del traslape
     * (15 fotogramas a cada lado en ventanas intermedias) para coser ventanas consecutivas
     * de 2 segundos en una sola matriz continua de frames/onsets/contours sin cortes artificiales.
     */
    fun unwrapWindowedOutputs(
        windowOutputs: List<Array<FloatArray>>,
        audioOriginalLength: Int,
        nOverlappingFrames: Int = OVERLAPPING_FRAMES
    ): Array<FloatArray> {
        if (windowOutputs.isEmpty()) return emptyArray()
        val nCols = windowOutputs.first().firstOrNull()?.size ?: return emptyArray()
        val halfOverlap = nOverlappingFrames / 2
        val stitched = ArrayList<FloatArray>(windowOutputs.size * (ANNOT_N_FRAMES - nOverlappingFrames))

        for (mat in windowOutputs) {
            val startRow = halfOverlap.coerceIn(0, mat.size)
            val endRow = (mat.size - halfOverlap).coerceIn(startRow, mat.size)
            for (r in startRow until endRow) {
                stitched.add(mat[r])
            }
        }

        if (stitched.isEmpty()) return emptyArray()
        val hopSize = AUDIO_N_SAMPLES - (nOverlappingFrames * FFT_HOP)
        val framesPerWindow = ANNOT_N_FRAMES - nOverlappingFrames
        val expectedFrames = ((audioOriginalLength.toDouble() / hopSize.toDouble()) * framesPerWindow.toDouble())
            .toInt()
            .coerceIn(1, stitched.size)
        return Array(expectedFrames) { i ->
            stitched[i].takeIf { it.size == nCols } ?: FloatArray(nCols)
        }
    }

    /**
     * Infiere onsets adicionales a partir de saltos abruptos de energía en `frames` (fórmula oficial).
     */
    fun getInferredOnsets(
        onsets: Array<FloatArray>,
        frames: Array<FloatArray>,
        nFrames: Int,
        nDiff: Int = 2
    ): Array<FloatArray> {
        val frameDiff = Array(nFrames) { FloatArray(N_FREQ_BINS_NOTES) }
        var maxOnset = 0f
        var maxDiff = 0f

        for (t in 0 until nFrames) {
            for (f in 0 until N_FREQ_BINS_NOTES) {
                val o = onsets[t][f]
                if (o > maxOnset) maxOnset = o
            }
        }

        for (t in nDiff until nFrames) {
            for (f in 0 until N_FREQ_BINS_NOTES) {
                var minDelta = Float.MAX_VALUE
                for (n in 1..nDiff) {
                    val delta = frames[t][f] - frames[t - n][f]
                    if (delta < minDelta) minDelta = delta
                }
                val positive = if (minDelta > 0f) minDelta else 0f
                frameDiff[t][f] = positive
                if (positive > maxDiff) maxDiff = positive
            }
        }

        val scale = if (maxDiff > 1e-6f && maxOnset > 0f) maxOnset / maxDiff else 0f
        return Array(nFrames) { t ->
            FloatArray(N_FREQ_BINS_NOTES) { f ->
                max(onsets[t][f], frameDiff[t][f] * scale)
            }
        }
    }

    /**
     * Conversión oficial de índice de fotograma de Basic Pitch a segundos.
     */
    fun modelFrameToTime(frameIndex: Int): Float {
        val originalTime = (frameIndex.toDouble() * FFT_HOP.toDouble()) / SAMPLE_RATE.toDouble()
        val windowNumber = floor(frameIndex.toDouble() / ANNOT_N_FRAMES.toDouble())
        val windowOffset = (FFT_HOP.toDouble() / SAMPLE_RATE.toDouble()) *
            (ANNOT_N_FRAMES.toDouble() - (AUDIO_N_SAMPLES.toDouble() / FFT_HOP.toDouble())) +
            MAGIC_ALIGNMENT_OFFSET.toDouble()
        return (originalTime - windowOffset * windowNumber).toFloat().coerceAtLeast(0f)
    }

    fun suppressOctaveGhosts(notes: List<TranscribedNote>): List<TranscribedNote> {
        if (notes.size <= 1) return notes
        return notes.filter { candidate ->
            val isGhost = notes.any { base ->
                if (base === candidate) return@any false
                if (candidate.midi - base.midi != 12) return@any false
                val alignedStart = abs(candidate.startSec - base.startSec) <= 0.11f
                val insideBase =
                    candidate.startSec >= base.startSec - 0.06f &&
                        candidate.endSec <= base.endSec + 0.14f
                (alignedStart || insideBase) && candidate.velocity < base.velocity * 0.42f
            }
            !isGhost
        }
    }

    private fun zeroEnergyBand(energy: Array<FloatArray>, startFrame: Int, endFrame: Int, freqIdx: Int) {
        val safeEnd = min(endFrame, energy.size)
        for (t in startFrame.coerceAtLeast(0) until safeEnd) {
            zeroSingleFrameBand(energy, t, freqIdx)
        }
    }

    private fun zeroSingleFrameBand(energy: Array<FloatArray>, t: Int, freqIdx: Int) {
        energy[t][freqIdx] = 0f
        if (freqIdx + 1 < N_FREQ_BINS_NOTES) energy[t][freqIdx + 1] = 0f
        if (freqIdx - 1 >= 0) energy[t][freqIdx - 1] = 0f
    }

    private fun computeNoteAmplitude(
        frames: Array<FloatArray>,
        contours: Array<FloatArray>?,
        startFrame: Int,
        endFrame: Int,
        freqIdx: Int
    ): Float {
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtMost(frames.size)
        if (safeEnd <= safeStart) return 0.5f

        var frameSum = 0f
        var contourSum = 0f
        var count = 0
        val contourCenter = freqIdx * 3 + 1

        for (t in safeStart until safeEnd) {
            frameSum += frames[t][freqIdx]
            if (contours != null && t < contours.size && contourCenter + 1 < contours[t].size) {
                val cPeak = max(
                    contours[t][contourCenter],
                    max(contours[t][contourCenter - 1], contours[t][contourCenter + 1])
                )
                contourSum += cPeak
            }
            count++
        }
        val meanFrame = frameSum / max(1, count).toFloat()
        return if (contours != null && contourSum > 0f) {
            val meanContour = contourSum / max(1, count).toFloat()
            (meanFrame * 0.80f + meanContour * 0.20f).coerceIn(0.15f, 1.0f)
        } else {
            meanFrame.coerceIn(0.15f, 1.0f)
        }
    }
}
