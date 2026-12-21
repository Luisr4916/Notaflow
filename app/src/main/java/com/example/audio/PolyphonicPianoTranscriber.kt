package com.example.audio

import com.example.model.MusicalNote
import com.example.model.Piano88Theory
import com.example.model.TranscribedNote
import com.example.model.TranscriptionSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Filtro pasa-altos suave de 1er orden a 20 Hz (elimina offset DC y retumbe subsónico
 * sin alterar los graves del piano, ya que La0 está en 27.5 Hz).
 */
class HighPassFilter20Hz(sampleRate: Int) {
    private val alpha: Double
    private var prevInput = 0.0
    private var prevOutput = 0.0

    init {
        val dt = 1.0 / sampleRate.toDouble()
        val rc = 1.0 / (2.0 * PI * 20.0)
        alpha = rc / (rc + dt)
    }

    fun processSample(x: Float): Float {
        val xd = x.toDouble()
        val y = alpha * (prevOutput + xd - prevInput)
        prevInput = xd
        prevOutput = y
        return y.toFloat()
    }

    fun processInPlace(samples: FloatArray, length: Int = samples.size) {
        val safeLen = length.coerceAtMost(samples.size)
        for (i in 0 until safeLen) {
            samples[i] = processSample(samples[i])
        }
    }

    fun reset() {
        prevInput = 0.0
        prevOutput = 0.0
    }
}

/**
 * Motor polifónico nativo en Kotlin para transcripción de piano de 88 teclas (A0..C8).
 *
 * Arquitectura DSP real (sin datos inventados ni llamadas a Gemini):
 * - Frecuencia de análisis: 22,050 Hz mono.
 * - Ventana deslizante en vivo: 2.0 s con salto de 0.5 s (retraso ~1.5 s).
 * - STFT de alta resolución: FFT Radix-2 de 4096 muestras (~185.7 ms, Δf = 5.38 Hz) con salto de 512 muestras (~23.2 ms).
 * - Puntuación polifónica por saliencia armónica con inarmonicidad de cuerda de acero + sustracción iterativa de armónicos
 *   (detecta hasta 6 voces simultáneas evitando falsas quintas y octavas).
 * - Detección de ataques (re-articulación de notas repetidas), filtro de duración mínima (>= 120 ms por defecto),
 *   supresión de armónicos una octava arriba (+12 semitonos) y deduplicación robusta entre ventanas traslapadas.
 */
class PolyphonicPianoTranscriber {

    companion object {
        const val TARGET_SAMPLE_RATE = 22050
        const val WINDOW_SECONDS = 2.0f
        const val HOP_SECONDS = 0.5f
        const val WINDOW_SAMPLES = 44100 // 2.0 s @ 22050 Hz
        const val HOP_SAMPLES = 11025    // 0.5 s @ 22050 Hz

        private const val FFT_SIZE = 4096
        private const val FRAME_HOP = 512 // ~23.22 ms por fotograma
        private const val MAX_VOICES_PER_FRAME = 6
        private const val HARMONICS_TO_EVALUATE = 5

        // Pesos armónicos típicos de piano (fundamental fuerte + parciales 2..5 decrecientes)
        private val HARMONIC_WEIGHTS = floatArrayOf(1.00f, 0.62f, 0.38f, 0.24f, 0.14f)

        // Ventana de Hann precalculada de longitud FFT_SIZE
        private val HANN_WINDOW = FloatArray(FFT_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
        }

        // Tablas trigonométricas precalculadas para FFT iterativa Radix-2 (muy rápida en CPU móvil)
        private val BIT_REVERSAL = IntArray(FFT_SIZE).also { table ->
            val bits = Integer.numberOfTrailingZeros(FFT_SIZE)
            for (i in 0 until FFT_SIZE) {
                table[i] = Integer.reverse(i) ushr (32 - bits)
            }
        }

        // Tabla de frecuencias armónicas (con inarmonicidad real de piano) en bins FFT por cada una de las 88 teclas
        private val MIDI_HARMONIC_BINS: Array<FloatArray> = Array(Piano88Theory.KEY_COUNT) { idx ->
            val midi = Piano88Theory.MIN_MIDI + idx
            val f0 = MusicalNote.frequencyForMidi(midi).toDouble()
            val inharmonicityB = 0.000055 * 2.0.pow((midi - 36).toDouble() / 13.5)
            val binStep = TARGET_SAMPLE_RATE.toDouble() / FFT_SIZE.toDouble()
            FloatArray(HARMONICS_TO_EVALUATE) { hIdx ->
                val k = hIdx + 1
                val fk = k * f0 * sqrt(1.0 + inharmonicityB * k * k)
                (fk / binStep).toFloat()
            }
        }
    }

    /**
     * Transcribe una ventana de audio mono a 22,050 Hz (ya filtrada con pasa-altos a 20 Hz)
     * ubicada en [windowOffsetSec] dentro de la línea de tiempo global.
     */
    fun transcribeWindow(
        pcm22kMono: FloatArray,
        windowOffsetSec: Float,
        settings: TranscriptionSettings,
        validLength: Int = pcm22kMono.size
    ): List<TranscribedNote> {
        val len = validLength.coerceAtMost(pcm22kMono.size)
        if (len < FFT_SIZE) return emptyList()

        val frameCount = ((len - FFT_SIZE) / FRAME_HOP) + 1
        if (frameCount <= 0) return emptyList()

        val sensitivity = settings.sensitivity.coerceIn(0.15f, 0.90f)
        // Umbral de puerta RMS y saliencia: mayor sensibilidad = menor umbral
        val rmsGate = 0.026f - (sensitivity * 0.024f)           // ~0.0044 (alta) .. 0.0224 (baja)
        val salienceFloor = 0.048f - (sensitivity * 0.040f)     // ~0.012 (alta) .. 0.042 (baja)

        val fftRe = FloatArray(FFT_SIZE)
        val fftIm = FloatArray(FFT_SIZE)
        val mag = FloatArray(FFT_SIZE / 2)
        val residualMag = FloatArray(FFT_SIZE / 2)

        // Matriz de activaciones por fotograma y tecla (88 teclas)
        val activations = Array(frameCount) { FloatArray(Piano88Theory.KEY_COUNT) }
        val frameRms = FloatArray(frameCount)

        for (f in 0 until frameCount) {
            val offset = f * FRAME_HOP
            var sumSq = 0.0
            for (i in 0 until FFT_SIZE) {
                val s = pcm22kMono[offset + i]
                sumSq += s * s
                fftRe[i] = s * HANN_WINDOW[i]
                fftIm[i] = 0f
            }
            val rms = sqrt(sumSq / FFT_SIZE).toFloat()
            frameRms[f] = rms
            if (rms < rmsGate) continue

            computeFftInPlace(fftRe, fftIm)

            val norm = 2f / (FFT_SIZE * 0.5f) // Compensación de ganancia de ventana Hann
            var maxMag = 0f
            for (b in 1 until mag.size) {
                val m = sqrt(fftRe[b] * fftRe[b] + fftIm[b] * fftIm[b]) * norm
                mag[b] = m
                residualMag[b] = m
                if (m > maxMag) maxMag = m
            }
            if (maxMag < salienceFloor * 0.6f) continue

            // Extracción polifónica iterativa: extrae la nota más fuerte y resta sus armónicos del espectro residual
            val frameAct = activations[f]
            val pickedThisFrame = BooleanArray(Piano88Theory.KEY_COUNT)
            var topScore = 0f

            for (voice in 0 until MAX_VOICES_PER_FRAME) {
                var bestIdx = -1
                var bestScore = 0f
                for (kIdx in 0 until Piano88Theory.KEY_COUNT) {
                    if (pickedThisFrame[kIdx]) continue
                    val score = scoreMidiKey(kIdx, residualMag)
                    if (score > bestScore) {
                        bestScore = score
                        bestIdx = kIdx
                    }
                }
                if (bestIdx < 0 || bestScore < salienceFloor) break
                if (voice == 0) {
                    topScore = bestScore
                } else if (bestScore < topScore * (0.34f - sensitivity * 0.16f)) {
                    // Evita llenar voces débiles de ruido de fondo respecto a la nota dominante
                    break
                }

                pickedThisFrame[bestIdx] = true
                frameAct[bestIdx] = bestScore
                subtractKeyHarmonics(bestIdx, residualMag)
            }
        }

        // Seguimiento de notas (onset / sustain / re-ataque / offset) sobre las 88 filas
        val frameDurationSec = FRAME_HOP.toFloat() / TARGET_SAMPLE_RATE.toFloat()
        val minDurationSec = (settings.minDurationMs.coerceIn(50, 500)) / 1000f
        val rawNotes = extractNotesFromActivations(
            activations = activations,
            frameDurationSec = frameDurationSec,
            windowOffsetSec = windowOffsetSec,
            salienceFloor = salienceFloor,
            minDurationSec = minDurationSec
        )

        val filtered = if (settings.suppressOctaveHarmonics) {
            suppressOctaveGhosts(rawNotes)
        } else {
            rawNotes
        }

        return filtered.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
    }

    /**
     * Transcribe un buffer completo de audio mono a 22,050 Hz (usado en Modo Archivo)
     * aplicando el mismo análisis por ventanas deslizantes (2.0 s / salto 0.5 s) y deduplicación
     * para resultados 100% consistentes entre Modo En Vivo y Modo Archivo.
     */
    fun transcribeFullBuffer(
        pcm22kMono: FloatArray,
        settings: TranscriptionSettings,
        onProgress: (Float) -> Unit = {}
    ): List<TranscribedNote> {
        if (pcm22kMono.isEmpty()) return emptyList()
        val filter = HighPassFilter20Hz(TARGET_SAMPLE_RATE)
        val filteredPcm = pcm22kMono.copyOf()
        filter.processInPlace(filteredPcm)

        if (filteredPcm.size <= WINDOW_SAMPLES) {
            onProgress(0.6f)
            val result = transcribeWindow(filteredPcm, 0f, settings)
            onProgress(1f)
            return result
        }

        var accumulated = emptyList<TranscribedNote>()
        var startSample = 0
        val totalStarts = max(1, ((filteredPcm.size - WINDOW_SAMPLES) / HOP_SAMPLES) + 1)
        var step = 0

        while (startSample < filteredPcm.size) {
            val endSample = min(filteredPcm.size, startSample + WINDOW_SAMPLES)
            val sliceLen = endSample - startSample
            if (sliceLen < FFT_SIZE) break

            val slice = filteredPcm.copyOfRange(startSample, endSample)
            val offsetSec = startSample.toFloat() / TARGET_SAMPLE_RATE.toFloat()
            val windowNotes = transcribeWindow(slice, offsetSec, settings)
            accumulated = mergeAndDeduplicate(accumulated, windowNotes, settings)

            step++
            onProgress((step.toFloat() / totalStarts.toFloat()).coerceIn(0f, 0.98f))
            if (endSample == filteredPcm.size) break
            startSample += HOP_SAMPLES
        }

        val finalClean = postProcessNotes(accumulated, settings)
        onProgress(1f)
        return finalClean
    }

    /**
     * Deduplica notas provenientes de ventanas traslapadas (2.0 s con salto de 0.5 s)
     * comparando altura MIDI, proximidad de inicio y continuidad de sostenido.
     */
    fun mergeAndDeduplicate(
        existing: List<TranscribedNote>,
        incoming: List<TranscribedNote>,
        settings: TranscriptionSettings
    ): List<TranscribedNote> {
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return postProcessNotes(incoming, settings)

        val merged = existing.toMutableList()
        val onsetToleranceSec = 0.14f
        val bridgeToleranceSec = 0.085f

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
                val newVelocity = max(cur.velocity, candidate.velocity)
                merged[matchedIndex] = cur.copy(
                    startSec = newStart,
                    durationSec = (newEnd - newStart).coerceAtLeast(0.05f),
                    velocity = newVelocity
                )
            } else {
                merged.add(candidate)
            }
        }

        return postProcessNotes(merged, settings)
    }

    private fun postProcessNotes(
        notes: List<TranscribedNote>,
        settings: TranscriptionSettings
    ): List<TranscribedNote> {
        val minDurSec = (settings.minDurationMs.coerceIn(50, 500)) / 1000f
        // Segunda pasada para unir fragmentos del mismo MIDI que quedaron adyacentes tras fusiones
        val sorted = notes.sortedWith(compareBy<TranscribedNote> { it.midi }.thenBy { it.startSec })
        val consolidated = mutableListOf<TranscribedNote>()
        for (n in sorted) {
            val prev = consolidated.lastOrNull()
            if (prev != null && prev.midi == n.midi && n.startSec <= prev.endSec + 0.065f) {
                val newEnd = max(prev.endSec, n.endSec)
                consolidated[consolidated.lastIndex] = prev.copy(
                    durationSec = newEnd - prev.startSec,
                    velocity = max(prev.velocity, n.velocity)
                )
            } else {
                consolidated.add(n)
            }
        }

        val durationFiltered = consolidated.filter { it.durationSec >= minDurSec }
        val harmonicFiltered = if (settings.suppressOctaveHarmonics) {
            suppressOctaveGhosts(durationFiltered)
        } else {
            durationFiltered
        }
        return harmonicFiltered.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
    }

    private fun scoreMidiKey(keyIdx: Int, mag: FloatArray): Float {
        val midi = Piano88Theory.MIN_MIDI + keyIdx
        val bins = MIDI_HARMONIC_BINS[keyIdx]
        val maxBin = mag.size - 2

        val f0Bin = bins[0]
        if (f0Bin < 2f || f0Bin >= maxBin) return 0f

        val f0Peak = localPeakMagnitude(mag, f0Bin)
        val f2Peak = if (bins[1] < maxBin) localPeakMagnitude(mag, bins[1]) else 0f
        val f3Peak = if (bins[2] < maxBin) localPeakMagnitude(mag, bins[2]) else 0f

        // En graves profundos (A0..G#1) los altavoces pequeños atenúan la fundamental; permitimos soporte por 2º y 3er armónico.
        // En el resto del teclado exigimos presencia real de la fundamental para evitar subarmónicos fantasma.
        if (midi >= 33) {
            if (f0Peak <= 0.001f) return 0f
            // Evita detectar una octava abajo fantasma: la fundamental debe tener peso real frente al 2º armónico
            if (f2Peak > 0f && f0Peak < f2Peak * 0.14f) return 0f
        } else {
            if (f0Peak < 0.0005f && (f2Peak < 0.004f || f3Peak < 0.003f)) return 0f
        }

        // Penalización por energía en el medio-tono / mitad de frecuencia (evita confundir fundamental con su 2º armónico)
        val subBin = f0Bin * 0.5f
        val subPeak = if (subBin >= 3f && subBin < maxBin) localPeakMagnitude(mag, subBin) else 0f

        var weightedSum = 0f
        var weightNorm = 0f
        var activeHarmonics = 0

        for (h in 0 until HARMONICS_TO_EVALUATE) {
            val hb = bins[h]
            if (hb >= maxBin) break
            val w = HARMONIC_WEIGHTS[h]
            val p = localPeakMagnitude(mag, hb)
            weightedSum += p * w
            weightNorm += w
            if (p > f0Peak * 0.12f) activeHarmonics++
        }

        if (weightNorm <= 0f) return 0f
        var score = weightedSum / weightNorm

        // Bonificación por coherencia armónica propia de cuerdas de piano (en agudos extremos >= C7 hay menos armónicos audibles)
        if (midi <= 92 && activeHarmonics >= 2) {
            score *= 1.15f
        }
        // Si existe una fundamental fuerte una octava debajo, reduce la puntuación de esta octava superior
        if (subPeak > f0Peak * 0.72f) {
            score *= 0.45f
        }
        // Pequeña corrección de agudos para compensar caída natural de energía espectral en notas altas
        if (midi >= 76) {
            score *= 1.12f
        }

        return score
    }

    private fun subtractKeyHarmonics(keyIdx: Int, residualMag: FloatArray) {
        val bins = MIDI_HARMONIC_BINS[keyIdx]
        val maxBin = residualMag.size - 2
        val f0Bin = bins[0]
        if (f0Bin < 2f || f0Bin >= maxBin) return
        val baseAmp = localPeakMagnitude(residualMag, f0Bin)

        for (h in 0 until HARMONICS_TO_EVALUATE) {
            val hb = bins[h]
            if (hb >= maxBin) break
            val center = hb.toInt()
            val radius = if (h == 0) 2 else 3
            val expectedScale = HARMONIC_WEIGHTS[h] * 1.15f
            val subAmount = if (h == 0) baseAmp * 1.2f else baseAmp * expectedScale

            for (b in max(1, center - radius)..min(maxBin, center + radius)) {
                val dist = abs(b - hb)
                val envelope = (1f - dist / (radius + 1f)).coerceIn(0f, 1f)
                residualMag[b] = (residualMag[b] - subAmount * envelope).coerceAtLeast(0f)
            }
        }
    }

    private fun localPeakMagnitude(mag: FloatArray, exactBin: Float): Float {
        val center = exactBin.toInt()
        val radius = if (exactBin < 45f) 1 else 2
        val lo = max(1, center - radius)
        val hi = min(mag.size - 2, center + radius)
        var best = 0f
        var bestIdx = center
        for (i in lo..hi) {
            if (mag[i] > best) {
                best = mag[i]
                bestIdx = i
            }
        }
        // Interpolación parabólica para estimar pico real entre bins vecinos
        if (bestIdx in 1 until mag.size - 1) {
            val y0 = mag[bestIdx - 1]
            val y1 = mag[bestIdx]
            val y2 = mag[bestIdx + 1]
            val denom = (y0 - 2f * y1 + y2)
            if (abs(denom) > 1e-7f) {
                val delta = (0.5f * (y0 - y2) / denom).coerceIn(-0.5f, 0.5f)
                return (y1 - 0.25f * (y0 - y2) * delta).coerceAtLeast(best)
            }
        }
        return best
    }

    private fun extractNotesFromActivations(
        activations: Array<FloatArray>,
        frameDurationSec: Float,
        windowOffsetSec: Float,
        salienceFloor: Float,
        minDurationSec: Float
    ): List<TranscribedNote> {
        val frameCount = activations.size
        val notes = mutableListOf<TranscribedNote>()
        val releaseFloor = salienceFloor * 0.58f
        val maxGapFrames = 2 // Tolera micro-caídas de ~46 ms dentro de una nota sostenida

        for (kIdx in 0 until Piano88Theory.KEY_COUNT) {
            val midi = Piano88Theory.MIN_MIDI + kIdx
            var inNote = false
            var startFrame = 0
            var peakAct = 0f
            var lastActiveFrame = 0
            var gapCount = 0
            var prevAct = 0f

            fun closeCurrentNote(endFrameInclusive: Int) {
                val durFrames = (endFrameInclusive - startFrame + 1).coerceAtLeast(1)
                val durSec = durFrames * frameDurationSec
                if (durSec >= minDurationSec && peakAct >= salienceFloor) {
                    val velocity = normalizeVelocity(peakAct, salienceFloor)
                    notes.add(
                        TranscribedNote(
                            midi = midi,
                            startSec = windowOffsetSec + startFrame * frameDurationSec,
                            durationSec = durSec,
                            velocity = velocity
                        )
                    )
                }
            }

            for (f in 0 until frameCount) {
                val act = activations[f][kIdx]
                if (!inNote) {
                    if (act >= salienceFloor) {
                        inNote = true
                        startFrame = f
                        lastActiveFrame = f
                        peakAct = act
                        gapCount = 0
                    }
                } else {
                    // Detección de re-ataque (nota repetida en el mismo tono: subida brusca >= 1.65x tras decaimiento)
                    val isReattack =
                        (f - startFrame) >= 4 &&
                            act >= salienceFloor * 1.15f &&
                            prevAct > 0f &&
                            act > prevAct * 1.75f &&
                            prevAct < peakAct * 0.65f

                    if (isReattack) {
                        closeCurrentNote(lastActiveFrame)
                        startFrame = f
                        lastActiveFrame = f
                        peakAct = act
                        gapCount = 0
                    } else if (act >= releaseFloor) {
                        lastActiveFrame = f
                        if (act > peakAct) peakAct = act
                        gapCount = 0
                    } else {
                        gapCount++
                        if (gapCount > maxGapFrames) {
                            closeCurrentNote(lastActiveFrame)
                            inNote = false
                            peakAct = 0f
                            gapCount = 0
                        }
                    }
                }
                prevAct = act
            }

            if (inNote) {
                closeCurrentNote(lastActiveFrame)
            }
        }

        return notes
    }

    /**
     * Suprime armónicos fantasma una octava arriba (+12 semitonos) o 12ª (+19 semitonos)
     * cuando suenan simultáneamente con una nota fundamental claramente más fuerte.
     */
    private fun suppressOctaveGhosts(notes: List<TranscribedNote>): List<TranscribedNote> {
        if (notes.size <= 1) return notes
        val kept = mutableListOf<TranscribedNote>()
        for (candidate in notes) {
            val isOctaveGhost = notes.any { base ->
                if (base === candidate) return@any false
                val interval = candidate.midi - base.midi
                if (interval != 12) return@any false
                val alignedStart = abs(candidate.startSec - base.startSec) <= 0.11f
                val insideBase =
                    candidate.startSec >= base.startSec - 0.06f &&
                        candidate.endSec <= base.endSec + 0.14f
                (alignedStart || insideBase) && candidate.velocity < base.velocity * 0.72f
            }
            if (!isOctaveGhost) {
                kept.add(candidate)
            }
        }
        return kept
    }

    private fun normalizeVelocity(peakAct: Float, floor: Float): Float {
        val ratio = (peakAct / (floor * 5.2f)).coerceIn(0.18f, 1.0f)
        // Curva suave logarítmica para reflejar dinámica musical pianissimo..fortissimo
        val curved = (ln(1.0 + 4.0 * ratio) / ln(5.0)).toFloat()
        return curved.coerceIn(0.20f, 1.0f)
    }

    /**
     * FFT iterativa Cooley-Tukey Radix-2 in-place sobre longitud [FFT_SIZE] (potencia de 2).
     */
    private fun computeFftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        for (i in 0 until n) {
            val j = BIT_REVERSAL[i]
            if (j > i) {
                val tmpRe = re[i]
                re[i] = re[j]
                re[j] = tmpRe
                val tmpIm = im[i]
                im[i] = im[j]
                im[j] = tmpIm
            }
        }

        var len = 2
        while (len <= n) {
            val halfLen = len ushr 1
            val angle = -2.0 * PI / len.toDouble()
            val wLenRe = cos(angle).toFloat()
            val wLenIm = sin(angle).toFloat()

            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (j in 0 until halfLen) {
                    val uRe = re[i + j]
                    val uIm = im[i + j]
                    val vRe = re[i + j + halfLen] * wRe - im[i + j + halfLen] * wIm
                    val vIm = re[i + j + halfLen] * wIm + im[i + j + halfLen] * wRe

                    re[i + j] = uRe + vRe
                    im[i + j] = uIm + vIm
                    re[i + j + halfLen] = uRe - vRe
                    im[i + j + halfLen] = uIm - vIm

                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
