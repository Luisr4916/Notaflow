package com.example

import com.example.data.LessonRepository
import com.example.data.MagoDeOzFullSongs
import com.example.data.PracticeCatalogRepository
import com.example.data.SheetMusicParser
import com.example.model.CatalogGenre
import com.example.model.MusicalNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SheetMusicAndCurriculumTest {

    @Test
    fun curriculumHasAllFiveLevelsAndValidNotes() {
        assertEquals(5, LessonRepository.curriculumLevels.size)
        for (lvl in 1..5) {
            val lvlLessons = LessonRepository.lessonsForLevel(lvl)
            assertTrue("Nivel $lvl debe tener al menos 4 lecciones", lvlLessons.size >= 4)
            lvlLessons.forEach { lesson ->
                assertTrue("Lección ${lesson.id} debe tener notas", lesson.notes.size >= 10)
                lesson.notes.forEach { note ->
                    assertTrue(
                        "Nota MIDI ${note.midiNote} fuera de rango en ${lesson.id}",
                        note.midiNote in MusicalNote.MIN_MIDI..MusicalNote.MAX_MIDI
                    )
                }
            }
        }
    }

    @Test
    fun catalogHas100SongsAndAllMagoDeOzSongsAreFullArrangements() {
        assertEquals(100, PracticeCatalogRepository.songs.size)
        val magoSongs = PracticeCatalogRepository.songs.filter { it.catalogGenre == CatalogGenre.MAGO_DE_OZ }
        assertEquals(12, magoSongs.size)
        assertEquals(12, MagoDeOzFullSongs.songs.size)

        magoSongs.forEach { song ->
            assertTrue("${song.title} debe estar marcada como completa", song.isFullArrangement)
            assertTrue(
                "${song.title} debe tener al menos 75 notas (tiene ${song.notes.size})",
                song.notes.size >= 75
            )
        }

        PracticeCatalogRepository.songs.forEach { song ->
            assertTrue(song.notes.isNotEmpty())
            song.notes.forEach { n ->
                assertTrue(n.midiNote in MusicalNote.MIN_MIDI..MusicalNote.MAX_MIDI)
            }
        }
    }

    @Test
    fun parsesMusicXmlCorrectly() {
        val result = SheetMusicParser.parseText(SheetMusicParser.SAMPLE_MUSICXML, "demo.musicxml")
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("Estrella de Medianoche", parsed.title)
        assertEquals(104, parsed.bpm)
        assertEquals(8, parsed.notes.size)
        assertEquals(60, parsed.notes.first().midiNote) // C4
    }

    @Test
    fun parsesMeiCorrectly() {
        val result = SheetMusicParser.parseText(SheetMusicParser.SAMPLE_MEI, "preludio.mei")
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("Preludio Celta (MEI)", parsed.title)
        assertEquals("MEI", parsed.sourceFormat)
        assertEquals(7, parsed.notes.size)
        assertEquals(62, parsed.notes.first().midiNote) // D4
    }

    @Test
    fun parsesCompressedMxlContainer() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("score.musicxml"))
            zos.write(SheetMusicParser.SAMPLE_MUSICXML.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val result = SheetMusicParser.parseBytes(baos.toByteArray(), "estrella.mxl")
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("MusicXML (.mxl)", parsed.sourceFormat)
        assertEquals(8, parsed.notes.size)
    }

    @Test
    fun parsesStandardMidiBinary() {
        // Minimal valid SMF Format 0 with tempo 120 BPM (500000 us/beat) + C4, E4, G4
        val trackData = byteArrayOf(
            // Delta 0, Meta Tempo 120 BPM (0x07A120 = 500000)
            0x00, 0xFF.toByte(), 0x51, 0x03, 0x07, 0xA1.toByte(), 0x20,
            // Delta 0, Note On C4 (60) vel 100
            0x00, 0x90.toByte(), 60, 100,
            // Delta 120 (0x78), Note Off C4
            0x78, 0x80.toByte(), 60, 0,
            // Delta 0, Note On E4 (64) vel 100
            0x00, 0x90.toByte(), 64, 100,
            // Delta 120, Note Off E4
            0x78, 0x80.toByte(), 64, 0,
            // Delta 0, Note On G4 (67) vel 100
            0x00, 0x90.toByte(), 67, 100,
            // Delta 120, Note Off G4
            0x78, 0x80.toByte(), 67, 0,
            // End of Track
            0x00, 0xFF.toByte(), 0x2F, 0x00
        )
        val header = byteArrayOf(
            'M'.code.toByte(), 'T'.code.toByte(), 'h'.code.toByte(), 'd'.code.toByte(),
            0, 0, 0, 6,
            0, 0, // format 0
            0, 1, // 1 track
            0, 120 // 120 ticks per quarter note
        )
        val mtrkHeader = byteArrayOf(
            'M'.code.toByte(), 'T'.code.toByte(), 'r'.code.toByte(), 'k'.code.toByte(),
            0, 0, 0, trackData.size.toByte()
        )
        val midiBytes = header + mtrkHeader + trackData

        val result = SheetMusicParser.parseBytes(midiBytes, "triada_do.mid")
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("MIDI", parsed.sourceFormat)
        assertEquals(120, parsed.bpm)
        assertEquals(listOf(60, 64, 67), parsed.notes.map { it.midiNote })
    }

    @Test
    fun parsesMusicalJsonCorrectly() {
        val json = """
            {
              "title": "Arpegio Sol",
              "artist": "Test JSON",
              "bpm": 96,
              "notes": [
                {"note": "G4", "beat": 1.0, "duration": 0.8, "finger": 1},
                {"note": "B4", "beat": 2.0, "duration": 0.8, "finger": 3},
                {"note": "D5", "beat": 3.0, "duration": 1.2, "finger": 5}
              ]
            }
        """.trimIndent()
        val result = SheetMusicParser.parseText(json, "arpegio.json")
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("Arpegio Sol", parsed.title)
        assertEquals(96, parsed.bpm)
        assertEquals(listOf(67, 71, 74), parsed.notes.map { it.midiNote })
    }
}
