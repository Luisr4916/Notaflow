package com.example

import com.example.audio.YinPitchDetector
import com.example.data.LessonRepository
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class YinPitchDetectorTest {

    private val sampleRate = 44100
    private val bufferSize = 2048
    private val detector = YinPitchDetector(sampleRate = sampleRate, bufferSize = bufferSize)

    private fun generateSineWave(freqHz: Float, amplitude: Float = 0.5f): FloatArray {
        return FloatArray(bufferSize) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat()
        }
    }

    @Test
    fun detectsStandardPianoNotesAcrossC2ToC6() {
        val testNotes = listOf("C2", "A2", "C4", "E4", "F#4", "A4", "C5", "C6")
        for (name in testNotes) {
            val expected = MusicalNote.fromName(name)
            val wave = generateSineWave(expected.frequencyHz)
            val result = detector.detectPitch(wave, noiseGateRms = 0.02f)
            assertNotNull("Debió detectar la nota $name (${expected.frequencyHz} Hz)", result)
            assertEquals("Nota detectada incorrecta para $name", expected.label, result!!.note.label)
            assertTrue("Confianza YIN baja para $name: ${result.confidence}", result.confidence > 0.85f)
        }
    }

    @Test
    fun noiseGateRejectsQuietSignal() {
        val quietWave = generateSineWave(440f, amplitude = 0.005f)
        val result = detector.detectPitch(quietWave, noiseGateRms = 0.03f)
        assertNull("El Noise Gate debió filtrar la señal por debajo del umbral RMS", result)
    }

    @Test
    fun allCurriculumLessonsContainValidNotesAndFingers() {
        assertTrue(LessonRepository.lessons.size >= 22)
        LessonRepository.lessons.forEach { lesson ->
            assertTrue("Lección ${lesson.id} no tiene notas", lesson.notes.isNotEmpty())
            lesson.notes.forEach { note ->
                assertTrue(note.midiNote in MusicalNote.MIN_MIDI..MusicalNote.MAX_MIDI)
                assertTrue(note.finger in 1..5)
            }
        }
    }

    @Test
    fun pianoLayoutMathAlignsWhiteAndBlackKeysWithinUnitRange() {
        val columns = PianoLayoutMath.computeColumns(60, 72) // C4..C5
        assertEquals(13, columns.size)
        val whiteCols = columns.filter { !it.note.isBlackKey }
        assertEquals(8, whiteCols.size)
        assertEquals(0f, whiteCols.first().leftFraction, 0.0001f)
        assertEquals(1f, whiteCols.last().leftFraction + whiteCols.last().widthFraction, 0.0001f)
    }

    @Test
    fun practiceCatalogHasExactly100ValidPlayableSongsAndRequestedArtists() {
        val songs = com.example.data.PracticeCatalogRepository.songs
        assertEquals("El catálogo debe tener exactamente 100 canciones", 100, songs.size)
        assertEquals("Los IDs deben ser únicos", 100, songs.map { it.id }.toSet().size)

        val validIdRegex = Regex("^[a-zA-Z0-9_\\-]+$")
        songs.forEach { song ->
            assertTrue("ID inválido para Firestore: ${song.id}", validIdRegex.matches(song.id))
            assertTrue("Canción sin notas: ${song.title}", song.notes.size >= 10)
            song.notes.forEach { note ->
                assertTrue(note.midiNote in MusicalNote.MIN_MIDI..MusicalNote.MAX_MIDI)
                assertTrue(note.finger in 1..5)
            }
        }

        val artists = songs.map { it.artist }.toSet()
        listOf(
            "Ludwig van Beethoven",
            "Wolfgang Amadeus Mozart",
            "Frédéric Chopin",
            "Franz Liszt",
            "Serguéi Rajmáninov",
            "Vladimir Horowitz",
            "Glenn Gould",
            "Arthur Rubinstein",
            "Martha Argerich",
            "Art Tatum",
            "Oscar Peterson",
            "Elton John",
            "Mägo de Oz",
            "ABBA",
            "Queen"
        ).forEach { expectedArtist ->
            assertTrue("Falta el artista solicitado: $expectedArtist", expectedArtist in artists)
        }

        val titles = songs.map { it.title }
        listOf(
            "El Peso del Alma",
            "Adiós Dulcinea",
            "Hechizos, Pócimas y Brujería",
            "Desde Mi Cielo",
            "Van a Rodar Cabezas",
            "Te Guardo un Beso (Por Si Lo Quieres)"
        ).forEach { expectedTitle ->
            assertTrue("Falta la canción de Mägo de Oz: $expectedTitle", expectedTitle in titles)
        }
    }
}
