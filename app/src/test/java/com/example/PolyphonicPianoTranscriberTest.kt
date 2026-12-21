package com.example

import com.example.audio.GrandPianoEngine
import com.example.audio.HighPassFilter20Hz
import com.example.audio.PolyphonicPianoTranscriber
import com.example.data.TranscriptionExporter
import com.example.model.Piano88Theory
import com.example.model.SuggestedHand
import com.example.model.TranscribedNote
import com.example.model.TranscriptionSession
import com.example.model.TranscriptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PolyphonicPianoTranscriberTest {

    @Test
    fun highPassFilter20HzRemovesDcOffsetAndPassesPianoFrequency() {
        val sr = PolyphonicPianoTranscriber.TARGET_SAMPLE_RATE
        val filter = HighPassFilter20Hz(sr)

        // Offset DC constante debe decaer cerca de 0
        var lastDc = 1f
        for (i in 0 until sr) {
            lastDc = filter.processSample(0.8f)
        }
        assertTrue("El filtro pasa-altos 20Hz debe eliminar DC, actual=$lastDc", abs(lastDc) < 0.01f)

        // Tono de piano A4 (440 Hz) debe pasar con amplitud prácticamente intacta
        filter.reset()
        var peak440 = 0f
        for (i in 0 until sr / 4) {
            val s = sin(2.0 * PI * 440.0 * i / sr).toFloat()
            val y = filter.processSample(s)
            if (i > sr / 10 && abs(y) > peak440) peak440 = abs(y)
        }
        assertTrue("440 Hz debe pasar casi sin atenuación, pico=$peak440", peak440 > 0.95f)
    }

    @Test
    fun transcriberProducesZeroNotesOnSilence() {
        val transcriber = PolyphonicPianoTranscriber()
        val silence = FloatArray(PolyphonicPianoTranscriber.WINDOW_SAMPLES)
        val notes = transcriber.transcribeWindow(
            pcm22kMono = silence,
            windowOffsetSec = 0f,
            settings = TranscriptionSettings(sensitivity = 0.75f, minDurationMs = 120)
        )
        assertTrue("El silencio no debe inventar notas, detectadas=${notes.size}", notes.isEmpty())
    }

    @Test
    fun transcriberDetectsRealGrandPianoChordPolyphonically() {
        val transcriber = PolyphonicPianoTranscriber()
        val sr = PolyphonicPianoTranscriber.TARGET_SAMPLE_RATE
        val totalSamples = (sr * 1.6f).toInt()
        val mix = FloatArray(totalSamples)

        // Mezcla real de un acorde Do mayor (C4=60, E4=64, G4=67) sintetizado por GrandPianoEngine
        val chordMidis = intArrayOf(60, 64, 67)
        val startOffset = (sr * 0.15f).toInt()
        for (midi in chordMidis) {
            val notePcm = GrandPianoEngine.getOrSynthesizeNote(midi, sr)
            val copyLen = minOf(notePcm.size, totalSamples - startOffset)
            for (i in 0 until copyLen) {
                mix[startOffset + i] += notePcm[i] * 0.42f
            }
        }

        val detected = transcriber.transcribeFullBuffer(
            pcm22kMono = mix,
            settings = TranscriptionSettings(
                sensitivity = 0.62f,
                minDurationMs = 120,
                suppressOctaveHarmonics = true
            )
        )
        val detectedMidis = detected.map { it.midi }.toSet()
        assertTrue("Debe detectar C4 (60), detectadas=$detectedMidis", 60 in detectedMidis)
        assertTrue("Debe detectar E4 (64), detectadas=$detectedMidis", 64 in detectedMidis)
        assertTrue("Debe detectar G4 (67), detectadas=$detectedMidis", 67 in detectedMidis)
    }

    @Test
    fun deduplicatorMergesOverlappingWindowNotesAndSuppressesOctaveGhost() {
        val transcriber = PolyphonicPianoTranscriber()
        val settings = TranscriptionSettings(minDurationMs = 120, suppressOctaveHarmonics = true)

        val window1 = listOf(
            TranscribedNote(id = "a", midi = 60, startSec = 1.00f, durationSec = 0.60f, velocity = 0.90f),
            TranscribedNote(id = "ghost", midi = 72, startSec = 1.02f, durationSec = 0.30f, velocity = 0.35f)
        )
        val window2 = listOf(
            TranscribedNote(id = "b", midi = 60, startSec = 1.04f, durationSec = 0.85f, velocity = 0.88f)
        )

        val merged = transcriber.mergeAndDeduplicate(window1, window2, settings)
        assertEquals("Las dos ventanas de Do4 deben deduplicarse en 1 sola nota y suprimir la octava fantasma", 1, merged.size)
        assertEquals(60, merged.first().midi)
        assertTrue("La duración combinada debe cubrir el sostenido completo", merged.first().durationSec >= 0.85f)
    }

    @Test
    fun exportersAndPlayableLessonBridgeGenerateValidOutputs() {
        val notes = listOf(
            TranscribedNote(midi = 53, startSec = 0.0f, durationSec = 0.5f, velocity = 0.72f), // Fa3 (Izq)
            TranscribedNote(midi = 60, startSec = 0.5f, durationSec = 0.5f, velocity = 0.84f), // Do4 (Der)
            TranscribedNote(midi = 65, startSec = 1.0f, durationSec = 0.6f, velocity = 0.80f)  // Fa4 (Der)
        )

        // Notación española y regla de mano (< Do4 = Izq, >= Do4 = Der)
        assertEquals("Fa3", notes[0].spanishName)
        assertEquals(SuggestedHand.LEFT, notes[0].suggestedHand)
        assertEquals("Do4", notes[1].spanishName)
        assertEquals(SuggestedHand.RIGHT, notes[1].suggestedHand)
        assertEquals("Fa4", notes[2].spanishName)

        // MIDI estándar binario
        val midiBytes = TranscriptionExporter.exportMidiBytes(notes, bpm = 120, title = "Prueba")
        assertTrue(midiBytes.size > 40)
        assertEquals("MThd", String(midiBytes.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("MTrk", String(midiBytes.copyOfRange(14, 18), Charsets.US_ASCII))

        // MusicXML 4/4 doble pentagrama
        val xml = TranscriptionExporter.exportMusicXml(notes, bpm = 120, title = "Prueba")
        assertTrue(xml.contains("<score-partwise"))
        assertTrue(xml.contains("<staves>2</staves>"))
        assertTrue(xml.contains("<sign>G</sign>"))
        assertTrue(xml.contains("<sign>F</sign>"))

        // Texto Do-Re-Mi
        val txt = TranscriptionExporter.exportDoReMiText(notes, bpm = 120, title = "Prueba")
        assertTrue(txt.contains("Fa3"))
        assertTrue(txt.contains("Do4"))
        assertTrue(txt.contains("Izquierda"))
        assertTrue(txt.contains("Derecha"))

        // Puente directo a lección jugable en NotaFlow
        val lesson = Piano88Theory.toPlayableLesson(
            TranscriptionSession(title = "Intro Prueba", notes = notes, settings = TranscriptionSettings(bpm = 120))
        )
        assertNotNull(lesson)
        assertEquals(3, lesson!!.notes.size)
        assertFalse(lesson.title.isBlank())
    }
}
