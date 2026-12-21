package com.example.audio

import com.example.model.MusicalNote
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Motor acústico de Piano de Cola de Concierto (Concert Grand Piano) en Kotlin puro.
 *
 * Modela las características físicas reales que distinguen a un Grand Piano acústico de
 * un instrumento de cuerda pulsada (guitarra) o un sintetizador básico:
 * 1. **Inarmonicidad de cuerda de acero**: $f_k = k \cdot f_0 \cdot \sqrt{1 + B \cdot k^2}$
 *    (la rigidez de las cuerdas tensadas estira sutilmente los armónicos superiores).
 * 2. **Coro de cuerdas unísono (bi-corda / tri-corda)**: 2 a 3 cuerdas por tecla ligeramente
 *    desafinadas (±0.8 a ±1.6 cents) que generan el batimiento cálido y envolvente del piano de cola.
 * 3. **Espectro dependiente del registro + punto de golpeo del macillo (~1/7 de cuerda)**:
 *    graves profundos con 2º–5º armónico robustos, medios cantables y agudos cristalinos,
 *    con atenuación natural del 7º parcial (ley acústica del martillo de piano).
 * 4. **Decaimiento en dos etapas (Prompt Sound + Singing Aftersound)**: ataque con brillo inicial
 *    que florece en una cola larga y cálida de resonancia (1.4s en agudos hasta 3.4s en graves).
 * 5. **Golpe de macillo de fieltro (Felt Hammer Thump)**: transitorio breve y amaderado filtrado
 *    en bajas/medias frecuencias, sin el chasquido metálico de púa de guitarra.
 * 6. **Resonancia de caja armónica de abeto (Soundboard Body)**: reflexiones tempranas suaves
 *    y filtro cálido de tabla armónica.
 */
object GrandPianoEngine {

    const val DEFAULT_SAMPLE_RATE = 44100

    const val MIN_GRAND_MIDI = 21  // A0
    const val MAX_GRAND_MIDI = 108 // C8

    private val sampleBank = ConcurrentHashMap<Long, FloatArray>()

    /**
     * Obtiene del caché o sintetiza la muestra de Concert Grand Piano para una nota MIDI (A0..C8).
     * Devuelve muestras normalizadas en el rango [-1f, 1f].
     */
    fun getOrSynthesizeNote(
        midiNumber: Int,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): FloatArray {
        val clampedMidi = midiNumber.coerceIn(MIN_GRAND_MIDI, MAX_GRAND_MIDI)
        val cacheKey = (sampleRate.toLong() shl 16) or clampedMidi.toLong()
        return sampleBank.getOrPut(cacheKey) {
            synthesizeGrandPianoNote(clampedMidi, sampleRate)
        }
    }

    /**
     * Precalienta un rango de notas (por ejemplo C4..C5) para respuesta instantánea en la primera pulsación.
     */
    fun prewarmRange(
        startMidi: Int = 48,
        endMidi: Int = 72,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ) {
        val safeStart = startMidi.coerceIn(MIN_GRAND_MIDI, MAX_GRAND_MIDI)
        val safeEnd = endMidi.coerceIn(safeStart, MAX_GRAND_MIDI)
        for (midi in safeStart..safeEnd) {
            getOrSynthesizeNote(midi, sampleRate)
        }
    }

    fun clearCache() {
        sampleBank.clear()
    }

    fun noteDurationSeconds(midiNumber: Int): Double {
        // Graves del piano de cola sostienen >3s; medios ~2.3s; agudos ~1.35s
        val normalizedPitch = ((midiNumber - MusicalNote.MIN_MIDI).toDouble() /
            (MusicalNote.MAX_MIDI - MusicalNote.MIN_MIDI).toDouble()).coerceIn(0.0, 1.0)
        return 3.35 - (normalizedPitch * 1.95)
    }

    private fun synthesizeGrandPianoNote(midi: Int, sampleRate: Int): FloatArray {
        val f0 = MusicalNote.frequencyForMidi(midi).toDouble()
        val durationSec = noteDurationSeconds(midi)
        val totalSamples = (sampleRate * durationSec).toInt().coerceAtLeast(sampleRate / 2)
        val output = FloatArray(totalSamples)

        // Posición normalizada de registro: 0.0 = C2 (grave), 0.5 = C4 (central), 1.0 = C6 (agudo)
        val reg = ((midi - MusicalNote.MIN_MIDI).toDouble() /
            (MusicalNote.MAX_MIDI - MusicalNote.MIN_MIDI).toDouble()).coerceIn(0.0, 1.0)

        // Coeficiente de inarmonicidad real B de piano de cola de concierto (9-foot grand)
        val inharmonicityB = 0.000055 * 2.0.pow((midi - 36).toDouble() / 13.5)

        // Número de cuerdas por tecla (unísono): 1 en graves profundos, 2 en grave-medio, 3 en medio/agudo
        val unisonCount = when {
            midi < 41 -> 1
            midi < 48 -> 2
            else -> 3
        }
        // Desafinación sutil en cents entre cuerdas unísono (da el brillo vivo del Grand Piano)
        val detuneCents = when (unisonCount) {
            1 -> doubleArrayOf(0.0)
            2 -> doubleArrayOf(-0.85, 0.90)
            else -> doubleArrayOf(-1.15, 0.0, 1.25)
        }
        val detuneRatios = DoubleArray(detuneCents.size) { idx ->
            2.0.pow(detuneCents[idx] / 1200.0)
        }

        // Cantidad de armónicos según registro (más ricos en graves, más puros en agudos)
        val maxPartials = when {
            midi < 48 -> 11
            midi < 64 -> 8
            midi < 76 -> 6
            else -> 4
        }

        // Tasas de decaimiento base (dos etapas: prompt rápido + aftersound cantable de piano de cola 9')
        val slowBaseDecay = 0.38 + (reg * 0.92)      // Graves: 0.38/s, C4: 0.84/s, Agudos: 1.30/s
        val fastBaseDecay = 2.65 + (reg * 4.20)      // Brillo inicial del ataque del martillo
        val nyquistSafe = sampleRate * 0.42

        // Precalcular parámetros de cada parcial para un bucle DSP ultrarrápido (recurrencia trigonométrica)
        val partialWeights = DoubleArray(maxPartials)
        val partialFastDecay = DoubleArray(maxPartials)
        val partialSlowDecay = DoubleArray(maxPartials)
        val partialBaseFreq = DoubleArray(maxPartials)

        // Posición de golpeo del martillo (~1/7.2 de la cuerda: suprime naturalmente el 7º parcial)
        val strikeRatio = 1.0 / 7.2
        var weightSum = 0.0

        for (kIdx in 0 until maxPartials) {
            val k = kIdx + 1
            val stretchedFreq = k * f0 * sqrt(1.0 + inharmonicityB * k * k)
            if (stretchedFreq >= nyquistSafe) {
                partialWeights[kIdx] = 0.0
                continue
            }
            partialBaseFreq[kIdx] = stretchedFreq

            // Espectro acústico de piano de cola (graves con fundamental más suave y armónicos 2-4 llenos)
            val strikeFactor = abs(sin(PI * k * strikeRatio)).coerceAtLeast(0.14)
            val rolloffExp = 1.15 + (reg * 1.10) // Agudos caen más rápido en armónicos altos
            var amp = (1.0 / k.toDouble().pow(rolloffExp)) * (0.55 + 0.45 * strikeFactor)

            if (k == 1) {
                // En graves (C2-B2), la fundamental es más moderada frente al 2º y 3º parcial
                amp *= (0.76 + 0.34 * reg)
            } else if (k == 2) {
                // 2º armónico cálido característico del piano de cola
                amp *= (1.28 - 0.36 * reg)
            } else if (k == 3) {
                amp *= (1.05 - 0.35 * reg)
            }

            // Atenuación natural del fieltro del macillo por encima de ~2.6 kHz
            val feltCutoff = 1.0 / (1.0 + (stretchedFreq / (2400.0 + reg * 2200.0)).pow(2.4))
            amp *= feltCutoff

            partialWeights[kIdx] = amp
            weightSum += amp

            // Los parciales agudos se apagan mucho antes que la fundamental (evolución tímbrica real de piano)
            val harmonicDamp = k.toDouble().pow(1.25)
            partialFastDecay[kIdx] = fastBaseDecay * (0.75 + 0.35 * harmonicDamp)
            partialSlowDecay[kIdx] = slowBaseDecay * (0.60 + 0.40 * k.toDouble().pow(1.12))
        }

        val normFactor = if (weightSum > 0.0) 1.0 / weightSum else 1.0

        // 1. Síntesis aditiva de cuerdas con inarmonicidad y coro unísono (oscilador de recurrencia estable)
        val twoPiOverSr = (2.0 * PI) / sampleRate.toDouble()
        for (kIdx in 0 until maxPartials) {
            val weight = partialWeights[kIdx] * normFactor
            if (weight <= 0.0004) continue

            val baseFreq = partialBaseFreq[kIdx]
            val fastD = partialFastDecay[kIdx]
            val slowD = partialSlowDecay[kIdx]
            val fastStep = exp(-fastD / sampleRate.toDouble())
            val slowStep = exp(-slowD / sampleRate.toDouble())

            // Aplicar coro de cuerdas unísono en los primeros 5 parciales (donde es audible el batimiento)
            val stringsForPartial = if (kIdx < 5) detuneRatios.size else 1
            val stringScale = weight / stringsForPartial.toDouble()
            // Proporción de prompt-sound vs aftersound (fundamental y 2º cantan largo, armónicos altos son más prompt)
            val promptShare = (0.26 + 0.08 * kIdx).coerceAtMost(0.78)
            val afterShare = 1.0 - promptShare

            for (sIdx in 0 until stringsForPartial) {
                val freq = baseFreq * detuneRatios[sIdx]
                val omega = freq * twoPiOverSr
                val cosW = cos(omega)
                val sinW = sin(omega)

                // Fase inicial ligeramente distinta entre cuerdas unísono para evitar cancelación artificial
                val initPhase = sIdx * 0.65 + kIdx * 0.21
                var curSin = sin(initPhase)
                var curCos = cos(initPhase)

                var envFast = 1.0
                var envSlow = 1.0

                for (i in 0 until totalSamples) {
                    val env = (promptShare * envFast) + (afterShare * envSlow)
                    output[i] += (curSin * env * stringScale).toFloat()

                    val nextSin = curSin * cosW + curCos * sinW
                    val nextCos = curCos * cosW - curSin * sinW
                    curSin = nextSin
                    curCos = nextCos

                    envFast *= fastStep
                    envSlow *= slowStep
                }
            }
        }

        // 2. Transitorio cálido de macillo de fieltro sobre cuerda y tabla armónica (16 ms)
        addFeltHammerThump(output, midi, reg, sampleRate)

        // 3. Envolvente de ataque suave de macillo de fieltro (3.5ms–6ms) + cierre final sin clics
        val attackSamples = ((0.0055 - reg * 0.0020) * sampleRate).toInt().coerceAtLeast(32)
        val releaseSamples = (0.14 * sampleRate).toInt().coerceAtMost(totalSamples / 4)
        val releaseStart = totalSamples - releaseSamples

        for (i in 0 until totalSamples) {
            var gain = 1.0
            if (i < attackSamples) {
                // Curva S suave (sin clic metálico)
                val x = i.toDouble() / attackSamples.toDouble()
                gain *= (x * x * (3.0 - 2.0 * x))
            }
            if (i > releaseStart) {
                val r = (totalSamples - i).toDouble() / releaseSamples.toDouble()
                gain *= r * r
            }
            output[i] = (output[i] * gain).toFloat()
        }

        // 4. Resonancia de tabla armónica de abeto (reflexiones tempranas cálidas a 9.5ms y 21ms)
        applySoundboardResonance(output, sampleRate)

        // 5. Normalización de sonoridad equilibrada entre graves, medios y agudos
        var peak = 0f
        for (i in 0 until totalSamples) {
            val a = abs(output[i])
            if (a > peak) peak = a
        }
        val targetPeak = (0.86f - (reg.toFloat() * 0.14f)).coerceIn(0.68f, 0.88f)
        if (peak > 0.0001f) {
            val scale = targetPeak / peak
            for (i in 0 until totalSamples) {
                output[i] = tanh((output[i] * scale).toDouble()).toFloat() * 0.92f
            }
        }

        return output
    }

    /**
     * Genera el golpe sordo y amaderado del macillo de fieltro al golpear las cuerdas del piano.
     * Filtrado en pasa-bajos suave para sonar a fieltro+madera (nunca a uña/púa de guitarra).
     */
    private fun addFeltHammerThump(
        buffer: FloatArray,
        midi: Int,
        reg: Double,
        sampleRate: Int
    ) {
        val thumpSamples = (sampleRate * 0.022).toInt().coerceAtMost(buffer.size)
        val cutoffHz = 340.0 + (reg * 620.0) // 340 Hz en graves, ~960 Hz en agudos
        val rc = 1.0 / (2.0 * PI * cutoffHz)
        val dt = 1.0 / sampleRate.toDouble()
        val alpha = dt / (rc + dt)

        // PRNG determinista LCG para reproducibilidad exacta y cero asignaciones
        var seed = (midi * 1103515245L + 12345L) and 0x7FFFFFFFL
        var lp1 = 0.0
        var lp2 = 0.0
        val thumpLevel = 0.095 + (reg * 0.055)

        for (i in 0 until thumpSamples) {
            seed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
            val white = (seed.toDouble() / 0x3FFFFFFF.toDouble()) - 1.0

            // Doble paso low-pass (12 dB/oct) para carácter de fieltro blando
            lp1 += alpha * (white - lp1)
            lp2 += alpha * (lp1 - lp2)

            val t = i.toDouble() / sampleRate.toDouble()
            val env = (1.0 - exp(-t / 0.0018)) * exp(-t / 0.0055)
            buffer[i] += (lp2 * env * thumpLevel).toFloat()
        }
    }

    /**
     * Simula la caja acústica y tabla armónica de un piano de cola mediante reflexiones
     * tempranas filtradas en graves/medios (sin eco artificial).
     */
    private fun applySoundboardResonance(buffer: FloatArray, sampleRate: Int) {
        val d1 = (sampleRate * 0.0093).toInt() // ~9.3 ms (reflexión puente / tapa)
        val d2 = (sampleRate * 0.0207).toInt() // ~20.7 ms (reflexión caja de cola)
        val d3 = (sampleRate * 0.0341).toInt() // ~34.1 ms (cola cálida temprana)
        if (buffer.size <= d3 + 4) return

        val dry = buffer.copyOf()
        var damp1 = 0.0
        var damp2 = 0.0
        val lpAlpha = 0.24 // Filtra agudos en las reflexiones para calidez de madera de abeto

        for (i in 0 until buffer.size) {
            val r1 = if (i >= d1) dry[i - d1].toDouble() else 0.0
            val r2 = if (i >= d2) dry[i - d2].toDouble() else 0.0
            val r3 = if (i >= d3) dry[i - d3].toDouble() else 0.0

            val reflectionSum = (0.14 * r1) + (0.10 * r2) + (0.06 * r3)
            damp1 += lpAlpha * (reflectionSum - damp1)
            damp2 += lpAlpha * (damp1 - damp2)

            buffer[i] = (dry[i] + damp2).toFloat()
        }
    }

    /**
     * Reverb ligera de sala de conciertos (Schroeder 2-comb + lowpass) para mezclar voces en vivo.
     */
    class ConcertHallWarmth(sampleRate: Int = DEFAULT_SAMPLE_RATE) {
        private val comb1 = FloatArray((sampleRate * 0.037).toInt())
        private val comb2 = FloatArray((sampleRate * 0.053).toInt())
        private val comb3 = FloatArray((sampleRate * 0.067).toInt())
        private var idx1 = 0
        private var idx2 = 0
        private var idx3 = 0
        private var lp1 = 0f
        private var lp2 = 0f
        private var lp3 = 0f

        fun process(input: Float, wetMix: Float = 0.14f): Float {
            val y1 = comb1[idx1]
            lp1 = 0.45f * y1 + 0.55f * lp1
            comb1[idx1] = input + lp1 * 0.54f
            idx1 = (idx1 + 1) % comb1.size

            val y2 = comb2[idx2]
            lp2 = 0.45f * y2 + 0.55f * lp2
            comb2[idx2] = input + lp2 * 0.50f
            idx2 = (idx2 + 1) % comb2.size

            val y3 = comb3[idx3]
            lp3 = 0.42f * y3 + 0.58f * lp3
            comb3[idx3] = input + lp3 * 0.46f
            idx3 = (idx3 + 1) % comb3.size

            val wet = (y1 + y2 + y3) * 0.33f
            return input * (1f - wetMix * 0.35f) + wet * wetMix
        }

        fun reset() {
            comb1.fill(0f)
            comb2.fill(0f)
            comb3.fill(0f)
            idx1 = 0
            idx2 = 0
            idx3 = 0
            lp1 = 0f
            lp2 = 0f
            lp3 = 0f
        }
    }
}
