package com.example.audio

import com.example.model.MusicalNote
import kotlin.math.sqrt

data class YinPitchResult(
    val frequencyHz: Float,
    val confidence: Float,
    val rmsAmplitude: Float,
    val note: MusicalNote,
    val centsOffset: Float
)

/**
 * Implementación en Kotlin puro del algoritmo YIN (de Cheveigné & Kawahara, 2002)
 * para detección monofónica de frecuencia fundamental en tiempo real sin dependencias NDK/C++.
 *
 * Optimizado con búferes pre-asignados para evitar pausas de GC durante el bucle de audio.
 */
class YinPitchDetector(
    private val sampleRate: Int = 44100,
    private val bufferSize: Int = 2048,
    private val yinThreshold: Float = 0.15f,
    private val minFrequencyHz: Float = 60f,    // Cubre holgadamente C2 (65.41 Hz)
    private val maxFrequencyHz: Float = 1150f   // Cubre holgadamente C6 (1046.50 Hz)
) {
    private val halfBufferSize: Int = bufferSize / 2
    private val minLag: Int = (sampleRate / maxFrequencyHz).toInt().coerceAtLeast(2)
    private val maxLag: Int = (sampleRate / minFrequencyHz).toInt().coerceAtMost(halfBufferSize - 1)

    // Búferes reutilizables para procesamiento libre de asignaciones en el hilo DSP
    private val difference = FloatArray(halfBufferSize)
    private val cmndf = FloatArray(halfBufferSize)

    /**
     * Calcula la amplitud RMS normalizada [0f..1f] de una ventana de audio PCM float [-1f..1f].
     */
    fun computeRms(samples: FloatArray, length: Int = samples.size): Float {
        if (length <= 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until length) {
            val s = samples[i].toDouble()
            sumSquares += s * s
        }
        return sqrt(sumSquares / length).toFloat()
    }

    /**
     * Ejecuta el pipeline YIN sobre [samples] (tamaño >= [bufferSize]).
     * Devuelve null si la señal no supera [noiseGateRms], no presenta periodicidad clara
     * o queda fuera del rango musical soportado C2..C6.
     */
    fun detectPitch(samples: FloatArray, noiseGateRms: Float): YinPitchResult? {
        if (samples.size < bufferSize) return null

        val rms = computeRms(samples, bufferSize)
        if (rms < noiseGateRms) return null

        // Paso 1: Remover offset DC para estabilizar la autocorrelación
        var mean = 0f
        for (i in 0 until bufferSize) {
            mean += samples[i]
        }
        mean /= bufferSize

        // Paso 2: Función de diferencia d(tau)
        difference[0] = 0f
        for (tau in 1..maxLag) {
            var sum = 0f
            for (i in 0 until halfBufferSize) {
                val delta = (samples[i] - mean) - (samples[i + tau] - mean)
                sum += delta * delta
            }
            difference[tau] = sum
        }

        // Paso 3: Función de diferencia normalizada acumulativa media d'(tau)
        cmndf[0] = 1f
        var runningSum = 0f
        for (tau in 1..maxLag) {
            runningSum += difference[tau]
            cmndf[tau] = if (runningSum == 0f) {
                1f
            } else {
                difference[tau] * tau / runningSum
            }
        }

        // Paso 4: Búsqueda por umbral absoluto (primer mínimo local bajo yinThreshold)
        var tauEstimate = -1
        var tau = minLag
        while (tau <= maxLag) {
            if (cmndf[tau] < yinThreshold) {
                while (tau + 1 <= maxLag && cmndf[tau + 1] < cmndf[tau]) {
                    tau++
                }
                tauEstimate = tau
                break
            }
            tau++
        }

        // Respaldo: si ningún mínimo cayó bajo yinThreshold, aceptar mínimo global solo con alta confianza
        if (tauEstimate == -1) {
            var bestTau = minLag
            var bestVal = cmndf[minLag]
            for (t in (minLag + 1)..maxLag) {
                if (cmndf[t] < bestVal) {
                    bestVal = cmndf[t]
                    bestTau = t
                }
            }
            if (bestVal < 0.24f) {
                tauEstimate = bestTau
            } else {
                return null
            }
        }

        val confidence = (1f - cmndf[tauEstimate]).coerceIn(0f, 1f)

        // Paso 5: Interpolación parabólica alrededor de tauEstimate para precisión sub-muestra
        val betterTau = parabolicInterpolation(tauEstimate)
        if (betterTau <= 0f) return null

        val frequencyHz = sampleRate / betterTau
        if (frequencyHz < minFrequencyHz || frequencyHz > maxFrequencyHz) return null

        val mapped = MusicalNote.fromFrequency(frequencyHz) ?: return null
        return YinPitchResult(
            frequencyHz = frequencyHz,
            confidence = confidence,
            rmsAmplitude = rms,
            note = mapped.first,
            centsOffset = mapped.second
        )
    }

    private fun parabolicInterpolation(tauEstimate: Int): Float {
        if (tauEstimate <= 1 || tauEstimate >= maxLag) return tauEstimate.toFloat()
        val s0 = cmndf[tauEstimate - 1]
        val s1 = cmndf[tauEstimate]
        val s2 = cmndf[tauEstimate + 1]
        val denominator = 2f * (2f * s1 - s2 - s0)
        if (denominator == 0f) return tauEstimate.toFloat()
        val adjustment = (s2 - s0) / denominator
        return tauEstimate + adjustment.coerceIn(-1f, 1f)
    }
}
