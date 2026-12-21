package com.example

import com.example.audio.GrandPianoEngine
import com.example.audio.YinPitchDetector
import com.example.model.MusicalNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class GrandPianoEngineTest {

    @Test
    fun synthesizesCleanBoundedGrandPianoNotesAcrossFullRange() {
        val sampleRate = GrandPianoEngine.DEFAULT_SAMPLE_RATE
        val testNotes = listOf("C2", "G2", "C3", "C4", "A4", "C5", "C6")
        for (name in testNotes) {
            val note = MusicalNote.fromName(name)
            val samples = GrandPianoEngine.getOrSynthesizeNote(note.midiNumber, sampleRate)
            assertTrue("Muestra demasiado corta para $name", samples.size >= sampleRate)

            var peak = 0f
            for (s in samples) {
                assertTrue("Sample inválido (NaN/Inf) en $name", s.isFinite())
                assertTrue("Sample fuera de rango [-1,1] en $name: $s", s in -1.0f..1.0f)
                val a = abs(s)
                if (a > peak) peak = a
            }
            assertTrue("Nivel pico demasiado bajo en $name: $peak", peak > 0.45f)
        }
    }

    @Test
    fun bassNotesSustainLongerThanTrebleAndHaveSingingAftersound() {
        val sr = GrandPianoEngine.DEFAULT_SAMPLE_RATE
        val c2 = GrandPianoEngine.getOrSynthesizeNote(MusicalNote.fromName("C2").midiNumber, sr)
        val c4 = GrandPianoEngine.getOrSynthesizeNote(MusicalNote.fromName("C4").midiNumber, sr)
        val c6 = GrandPianoEngine.getOrSynthesizeNote(MusicalNote.fromName("C6").midiNumber, sr)

        assertTrue("El bajo C2 debe sostener más tiempo que C6", c2.size > c4.size && c4.size > c6.size)

        // Verificar que C4 aún tiene energía cantable clara a los 0.8 segundos (aftersound de piano de cola)
        val startIdx = (sr * 0.80).toInt()
        val window = 2048
        var sumSq = 0.0
        for (i in startIdx until (startIdx + window)) {
            val v = c4[i].toDouble()
            sumSq += v * v
        }
        val rmsAt800ms = sqrt(sumSq / window)
        assertTrue("C4 debe mantener resonancia cantable a 0.8s (RMS=$rmsAt800ms)", rmsAt800ms > 0.035)
    }

    @Test
    fun synthesizedGrandPianoNotesAreAccuratelyInTuneWithYinDetector() {
        val sr = GrandPianoEngine.DEFAULT_SAMPLE_RATE
        val detector = YinPitchDetector(sampleRate = sr, bufferSize = 2048)
        val checkNotes = listOf("C3", "C4", "E4", "G4", "A4", "C5")
        val steadyOffset = (sr * 0.12).toInt()

        for (name in checkNotes) {
            val expected = MusicalNote.fromName(name)
            val samples = GrandPianoEngine.getOrSynthesizeNote(expected.midiNumber, sr)
            val slice = samples.copyOfRange(steadyOffset, steadyOffset + 2048)
            val detected = detector.detectPitch(slice, noiseGateRms = 0.01f)
            assertNotNull("YIN debió detectar la afinación del Grand Piano en $name", detected)
            assertEquals("Afinación de Grand Piano incorrecta en $name", expected.label, detected!!.note.label)
        }
    }

    @Test
    fun concertHallWarmthProducesStableFiniteAudio() {
        val hall = GrandPianoEngine.ConcertHallWarmth()
        var maxOut = 0f
        for (i in 0 until 4096) {
            val input = if (i < 50) 0.5f else 0f
            val out = hall.process(input)
            assertTrue("Reverb produjo valor no finito", out.isFinite())
            if (abs(out) > maxOut) maxOut = abs(out)
        }
        assertTrue("Reverb debe mantener señal audible y estable", maxOut in 0.1f..2.0f)
    }
}
