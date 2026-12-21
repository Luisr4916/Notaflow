package com.example.data

import com.example.model.CatalogGenre
import com.example.model.LessonCategory
import com.example.model.LessonNote
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import com.example.model.PianoLesson

/**
 * Catálogo completo de 100 canciones populares y clásicas de teclado/piano para el apartado de Práctica.
 * Incluye obras y repertorio emblemático de:
 * - Ludwig van Beethoven, Wolfgang Amadeus Mozart, Frédéric Chopin, Franz Liszt, Serguéi Rajmáninov
 * - Vladimir Horowitz, Glenn Gould, Arthur Rubinstein, Martha Argerich
 * - Art Tatum, Oscar Peterson
 * - Elton John, Mägo de Oz, ABBA, Queen y éxitos populares de teclado.
 */
object PracticeCatalogRepository {

    /**
     * Parsea una secuencia compacta de notas con ritmo y digitación opcional:
     * Formato por token separado por espacio: "NOTA[:DURACION[:DEDO]]"
     * Ej: "E5:0.5:5 D#5:0.5:4 E5:0.5:5 B4:0.5:2"
     */
    private fun song(
        index: Int,
        slug: String,
        title: String,
        artist: String,
        genre: CatalogGenre,
        difficulty: Int,
        bpm: Int,
        melodySpec: String
    ): PianoLesson {
        val tokens = melodySpec.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val parsedNotes = mutableListOf<LessonNote>()
        var cursorBeat = 1.0f

        for (token in tokens) {
            val parts = token.split(":")
            val noteName = parts[0]
            val duration = parts.getOrNull(1)?.toFloatOrNull() ?: 0.8f
            val musicalNote = MusicalNote.fromName(noteName)
            val finger = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 5)
                ?: inferFinger(musicalNote.midiNumber)
            parsedNotes += LessonNote(
                midiNote = musicalNote.midiNumber,
                startBeat = cursorBeat,
                durationBeats = duration,
                finger = finger
            )
            cursorBeat += (duration + 0.12f)
        }

        val minMidi = parsedNotes.minOf { it.midiNote }
        val maxMidi = parsedNotes.maxOf { it.midiNote }
        val paddedStart = PianoLayoutMath.snapToWhiteKeyFloor((minMidi - 2).coerceAtLeast(MusicalNote.MIN_MIDI))
        val paddedEnd = PianoLayoutMath.snapToWhiteKeyCeil(
            maxOf(maxMidi + 2, paddedStart + 12).coerceAtMost(MusicalNote.MAX_MIDI)
        )

        val num = index.toString().padStart(3, '0')
        return PianoLesson(
            id = "cat_${num}_$slug",
            title = title,
            subtitle = "$artist • ${genre.labelEs}",
            category = LessonCategory.CATALOG,
            difficulty = difficulty.coerceIn(1, 3),
            bpm = bpm,
            visibleStartMidi = paddedStart,
            visibleEndMidi = paddedEnd,
            notes = parsedNotes,
            artist = artist,
            catalogGenre = genre
        )
    }

    private fun inferFinger(midi: Int): Int {
        return when (((midi % 12) + 12) % 12) {
            0, 1 -> 1
            2, 3 -> 2
            4, 5, 6 -> 3
            7, 8, 9 -> 4
            else -> 5
        }
    }

    val songs: List<PianoLesson> = listOf(
        // ===================== 1-7: LUDWIG VAN BEETHOVEN =====================
        song(1, "fur_elise", "Para Elisa (Für Elise)", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 108,
            "E5:0.5:5 D#5:0.5:4 E5:0.5:5 D#5:0.5:4 E5:0.5:5 B4:0.5:2 D5:0.5:4 C5:0.5:3 A4:1.2:1 C4:0.5:1 E4:0.5:2 A4:0.5:4 B4:1.2:5 E4:0.5:1 G#4:0.5:3 B4:0.5:4 C5:1.2:5"),
        song(2, "moonlight_sonata", "Sonata Claro de Luna (Mov. 1)", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 66,
            "G#4:0.7:1 C#5:0.7:3 E5:0.7:5 G#4:0.7:1 C#5:0.7:3 E5:0.7:5 G#4:0.7:1 C#5:0.7:3 E5:0.7:5 G#4:1.0:4 G#4:0.5:4 G#4:1.4:4 A4:1.2:5 G#4:1.0:4 F#4:1.0:3 E4:1.4:2"),
        song(3, "fifth_symphony", "Quinta Sinfonía (Motivo)", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 108,
            "G4:0.5:4 G4:0.5:4 G4:0.5:4 D#4:1.5:2 F4:0.5:3 F4:0.5:3 F4:0.5:3 D4:1.6:1 G4:0.5:4 G4:0.5:4 G4:0.5:4 D#4:0.7:2 G#4:0.5:5 G#4:0.5:5 G#4:0.5:5 G4:1.4:4"),
        song(4, "pathetique_adagio", "Sonata Patética (Adagio)", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 72,
            "C5:1.2:3 B4:0.6:2 D5:1.0:4 G4:1.2:1 A4:1.0:2 C5:1.0:3 F4:1.2:1 G4:0.8:2 A4:0.8:3 B4:0.8:4 C5:1.4:5 D5:0.8:5 C5:1.4:4"),
        song(5, "turkish_march_beethoven", "Marcha Turca (Ruinas de Atenas)", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 114,
            "C#5:0.5:3 B4:0.5:2 A#4:0.5:2 B4:0.5:2 D5:0.9:4 B4:0.9:2 C#5:0.5:3 B4:0.5:2 A#4:0.5:2 B4:0.5:2 E5:0.9:5 B4:0.9:2 D5:0.7:4 C#5:0.7:3 B4:0.7:2 A4:1.2:1"),
        song(6, "minuet_in_g_beethoven", "Minueto en Sol Mayor", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 92,
            "D4:0.6:1 B4:1.0:5 A4:0.5:4 G4:0.5:3 F#4:0.5:2 G4:0.5:3 A4:1.0:4 D4:0.6:1 C5:1.0:5 B4:0.5:4 A4:0.5:3 G4:0.5:2 A4:0.5:3 B4:1.2:4 G4:1.2:2"),
        song(7, "ode_to_joy_concert", "Oda a la Alegría (Concierto)", "Ludwig van Beethoven", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 102,
            "E4:0.8:3 E4:0.8:3 F4:0.8:4 G4:0.8:5 G4:0.8:5 F4:0.8:4 E4:0.8:3 D4:0.8:2 C4:0.8:1 C4:0.8:1 D4:0.8:2 E4:0.8:3 D4:1.2:2 C4:1.4:1"),

        // ===================== 8-13: WOLFGANG AMADEUS MOZART =====================
        song(8, "rondo_alla_turca", "Marcha Turca (Rondo Alla Turca)", "Wolfgang Amadeus Mozart", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 122,
            "B4:0.4:3 A4:0.4:2 G#4:0.4:1 A4:0.4:2 C5:1.0:4 D5:0.4:4 C5:0.4:3 B4:0.4:2 C5:0.4:3 E5:1.0:5 F5:0.4:5 E5:0.4:4 D#5:0.4:3 E5:0.4:4 B5:0.5:5 A5:0.5:4 G#5:0.5:3 A5:1.0:4"),
        song(9, "sonata_k545", "Sonata Fácil en Do Mayor K.545", "Wolfgang Amadeus Mozart", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 112,
            "C5:1.1:1 E5:0.7:3 G5:0.7:5 B4:0.9:2 C5:0.4:3 D5:0.4:4 C5:1.0:3 A5:1.0:5 G5:0.6:4 C6:0.7:5 G5:0.6:4 F5:0.5:3 E5:0.5:2 D5:0.5:1 C5:1.2:1"),
        song(10, "eine_kleine", "Pequeña Serenata Nocturna", "Wolfgang Amadeus Mozart", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 120,
            "G4:0.9:3 D4:0.5:1 G4:0.9:3 D4:0.5:1 G4:0.5:3 D4:0.5:1 G4:0.5:3 B4:0.5:4 D5:1.2:5 C5:0.9:4 A4:0.5:2 C5:0.9:4 A4:0.5:2 C5:0.5:4 A4:0.5:2 F#4:0.5:1 A4:0.5:2 D4:1.1:1"),
        song(11, "lacrimosa_requiem", "Lacrimosa (Réquiem)", "Wolfgang Amadeus Mozart", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 68,
            "D4:1.2:1 F4:0.6:2 A4:1.2:4 G4:0.6:3 F4:0.9:2 E4:0.9:1 D4:1.1:1 A4:1.0:4 A#4:0.7:5 A4:0.7:4 G4:0.7:3 F4:0.8:2 E4:0.8:1 D4:1.4:1"),
        song(12, "twinkle_variations", "Variaciones K.265 (Tema)", "Wolfgang Amadeus Mozart", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 98,
            "C4:0.7:1 C4:0.7:1 G4:0.7:5 G4:0.7:5 A4:0.7:5 A4:0.7:5 G4:1.3:4 F4:0.7:3 F4:0.7:3 E4:0.7:2 E4:0.7:2 D4:0.7:2 D4:0.7:2 C4:1.4:1"),
        song(13, "fantasia_d_minor", "Fantasía en Re Menor K.397", "Wolfgang Amadeus Mozart", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 76,
            "D4:0.6:1 F4:0.6:2 A4:0.6:3 D5:0.6:5 A4:0.6:3 F4:0.6:2 A4:1.0:4 A#4:0.6:5 A4:0.6:4 G4:0.8:3 F4:0.8:2 E4:1.0:1 D4:1.3:1"),

        // ===================== 14-20: FRÉDÉRIC CHOPIN =====================
        song(14, "nocturne_op9_2", "Nocturno Op. 9 No. 2", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 74,
            "A#4:0.6:1 G5:1.3:5 F5:0.6:4 G5:0.6:5 F5:0.6:4 D#5:1.1:3 A#4:0.6:1 G5:1.1:5 C5:0.7:2 C6:1.0:5 G5:0.7:3 A#5:0.7:4 G#5:0.8:3 G5:1.0:2 F5:1.2:1"),
        song(15, "prelude_op28_4", "Preludio en Mi Menor Op. 28 No. 4", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 64,
            "B4:0.6:2 G5:1.5:5 F#5:1.1:4 F#5:1.1:4 E5:1.1:3 E5:1.0:3 D#5:1.0:2 D#5:0.9:2 D5:1.1:2 C5:1.0:1 B4:1.2:1 A4:1.3:1"),
        song(16, "minute_waltz", "Vals del Minuto Op. 64 No. 1", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 132,
            "G#4:0.4:2 A4:0.4:3 G#4:0.4:2 G4:0.4:1 G#4:0.4:2 C5:0.5:4 A#4:0.5:3 G#4:0.5:2 G4:0.5:1 G#4:0.5:2 C#5:0.6:4 D#5:0.6:5 F5:0.6:5 D#5:0.8:4 C#5:1.0:3"),
        song(17, "funeral_march_chopin", "Marcha Fúnebre (Sonata No. 2)", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 66,
            "A#4:1.0:2 A#4:0.8:2 A#4:0.4:2 A#4:1.0:2 C#5:0.8:4 C5:0.4:3 C5:0.8:3 A#4:0.4:2 A#4:0.8:2 A4:0.4:1 A#4:1.4:2"),
        song(18, "heroic_polonaise", "Polonesa Heroica Op. 53 (Tema)", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 106,
            "G#4:0.9:2 A#4:0.5:3 C5:0.8:4 C#5:0.8:5 D#5:1.0:5 C#5:0.5:4 C5:0.5:3 A#4:0.8:2 G#4:0.8:1 C5:0.9:3 D#5:0.9:5 G#5:1.3:5"),
        song(19, "revolutionary_etude", "Estudio Revolucionario (Motivo)", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 118,
            "G5:1.1:5 G5:0.4:5 G5:0.8:5 G#5:1.0:5 G5:0.6:4 F5:0.6:3 D#5:0.8:2 D5:0.8:1 C5:1.0:1 D5:0.7:2 D#5:0.7:3 F5:0.9:4 G5:1.3:5"),
        song(20, "fantaisie_impromptu", "Fantaisie-Impromptu (Tema Lírico)", "Frédéric Chopin", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 82,
            "F4:0.8:1 A#4:0.8:3 C5:0.8:4 C#5:1.1:5 D#5:0.8:5 C#5:0.8:4 C5:0.8:3 A#4:0.8:2 G#4:1.0:1 A#4:0.8:2 C5:0.8:3 C#5:1.3:4"),

        // ===================== 21-25: FRANZ LISZT =====================
        song(21, "liebestraum_3", "Liebestraum No. 3 (Sueño de Amor)", "Franz Liszt", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 76,
            "C5:1.2:3 C5:1.0:3 C5:1.0:3 B4:0.8:2 C5:0.8:3 D#5:1.1:5 C#5:0.8:4 C5:1.0:3 G#4:1.0:1 A#4:0.9:2 C5:1.2:3 D#5:1.3:5"),
        song(22, "la_campanella", "La Campanella (Motivo)", "Franz Liszt", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 124,
            "D#4:0.4:1 D#5:0.4:5 D#4:0.4:1 C#5:0.4:4 B4:0.4:3 D#4:0.4:1 B4:0.4:3 A#4:0.4:2 G#4:0.4:1 A#4:0.4:2 B4:0.4:3 G#4:0.8:1 D#4:0.4:1 D#5:0.8:5"),
        song(23, "hungarian_rhapsody_2", "Rapsodia Húngara No. 2 (Friska)", "Franz Liszt", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 126,
            "F#4:0.5:2 G#4:0.5:3 A4:0.5:4 G#4:0.5:3 F#4:0.7:2 C#4:0.7:1 F#4:0.5:2 A4:0.5:4 C#5:0.7:5 B4:0.5:4 A4:0.5:3 G#4:0.7:2 F#4:1.1:1"),
        song(24, "consolation_3", "Consolación No. 3", "Franz Liszt", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 72,
            "F5:1.3:4 D#5:0.7:3 F5:0.7:4 G#5:1.2:5 F#5:0.7:4 F5:0.8:3 D#5:0.9:2 C#5:1.2:1 D#5:0.8:2 F5:1.0:3 C#5:1.4:1"),
        song(25, "un_sospiro", "Un Sospiro (Melodía)", "Franz Liszt", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 84,
            "F5:1.1:4 D#5:0.8:3 C#5:0.9:2 C5:0.9:1 A#4:1.0:2 C5:0.8:3 C#5:0.9:4 F5:1.2:5 D#5:0.9:4 C#5:1.3:3"),

        // ===================== 26-30: SERGUÉI RAJMÁNINOV =====================
        song(26, "prelude_csharp_minor", "Preludio en Do# Menor Op. 3 No. 2", "Serguéi Rajmáninov", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 68,
            "A3:1.2:5 G#3:1.2:4 C#3:1.6:1 E4:0.8:3 D#4:0.8:2 C#4:1.1:1 E4:0.8:3 D#4:0.8:2 C#4:1.1:1 A4:1.1:5 G#4:1.1:4 C#4:1.5:1"),
        song(27, "rach_concerto_2", "Concierto para Piano No. 2 (Tema 1)", "Serguéi Rajmáninov", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 78,
            "G4:1.2:3 F4:0.8:2 G4:0.8:3 G#4:1.2:4 G4:0.8:3 F4:0.8:2 D#4:1.0:1 D4:0.9:1 C4:1.2:1 D4:0.8:2 D#4:0.8:3 F4:0.9:4 G4:1.4:5"),
        song(28, "paganini_var18", "Rapsodia Paganini (Variación 18)", "Serguéi Rajmáninov", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 74,
            "C5:1.1:3 C#5:0.7:4 C5:0.7:3 A#4:0.9:2 C5:0.9:3 F4:1.1:1 G#4:0.8:2 C5:0.8:3 D#5:1.2:5 C#5:0.8:4 C5:0.9:3 A#4:1.0:2 G#4:1.3:1"),
        song(29, "vocalise_rach", "Vocalise Op. 34 No. 14", "Serguéi Rajmáninov", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 70,
            "C#5:1.1:3 D#5:0.7:4 E5:1.0:5 D#5:0.7:4 C#5:0.8:3 B4:0.8:2 A4:1.0:1 B4:0.8:2 C#5:1.0:3 A4:0.8:1 G#4:1.3:1"),
        song(30, "prelude_g_minor", "Preludio en Sol Menor Op. 23 No. 5", "Serguéi Rajmáninov", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 114,
            "G4:0.7:2 A#4:0.5:3 D5:0.8:5 C5:0.5:4 A#4:0.5:3 A4:0.7:2 G4:0.8:1 D4:0.6:1 G4:0.6:2 A4:0.6:3 A#4:0.8:4 D5:1.0:5 G4:1.2:2"),

        // ===================== 31-35: VLADIMIR HOROWITZ (REPERTORIO) =====================
        song(31, "horowitz_scarlatti_k380", "Scarlatti Sonata K.380 (Ed. Horowitz)", "Vladimir Horowitz", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 108,
            "E5:0.7:3 B4:0.5:1 E5:0.7:3 G#5:0.7:5 F#5:0.5:4 E5:0.5:3 D#5:0.7:2 E5:0.8:3 B4:0.5:1 C#5:0.5:2 D#5:0.5:3 E5:0.7:4 F#5:0.7:5 E5:1.1:4"),
        song(32, "horowitz_traumerei", "Träumerei • Ensueño (Schumann)", "Vladimir Horowitz", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 68,
            "C4:0.8:1 F4:1.3:2 E4:0.6:1 F4:0.6:2 A4:0.7:3 C5:0.7:4 F5:1.4:5 E5:0.7:4 D5:0.7:3 C5:0.8:2 A4:0.8:1 G4:1.0:1 A4:1.3:2"),
        song(33, "horowitz_scriabin_etude", "Scriabin Estudio Op. 8 No. 12", "Vladimir Horowitz", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 102,
            "A#4:1.1:2 C#5:0.7:4 B4:0.7:3 A#4:0.8:2 G#4:0.8:1 F#4:0.9:1 A#4:0.8:2 D#5:1.1:5 C#5:0.8:4 B4:0.8:3 A#4:1.3:2"),
        song(34, "horowitz_carmen_habanera", "Variaciones Carmen (Habanera)", "Vladimir Horowitz", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 106,
            "D5:0.7:5 C#5:0.7:4 C5:0.7:3 B4:0.7:2 A#4:0.7:2 A4:0.7:1 G#4:0.7:1 A4:0.9:2 A#4:0.6:3 A4:0.6:2 G4:0.6:1 F4:0.8:1 E4:0.8:1 D4:1.2:1"),
        song(35, "horowitz_moszkowski_etude", "Moszkowski Estudio Op. 72 No. 6", "Vladimir Horowitz", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 126,
            "F4:0.4:1 A4:0.4:2 C5:0.4:3 F5:0.4:5 E5:0.4:4 D5:0.4:3 C5:0.4:2 A#4:0.4:1 A4:0.5:2 C5:0.5:3 F5:0.5:5 G5:0.6:5 F5:1.0:4"),

        // ===================== 36-41: GLENN GOULD (REPERTORIO BACH) =====================
        song(36, "gould_goldberg_aria", "Variaciones Goldberg (Aria)", "Glenn Gould", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 72,
            "G5:1.1:5 G5:0.8:5 A5:0.8:5 F#5:0.6:4 G5:0.6:5 A5:0.8:5 D5:1.0:2 E5:0.7:3 F#5:0.7:4 G5:0.9:5 B4:0.8:1 C5:0.8:2 D5:1.2:3"),
        song(37, "gould_invention_1", "Invención No. 1 en Do Mayor (Bach)", "Glenn Gould", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 100,
            "C4:0.5:1 D4:0.5:2 E4:0.5:3 F4:0.5:4 D4:0.5:2 E4:0.5:3 C4:0.5:1 G4:0.7:5 C5:0.7:5 B4:0.5:4 C5:0.5:5 D5:0.5:5 G4:0.5:2 A4:0.5:3 B4:0.5:4 C5:1.0:5"),
        song(38, "gould_prelude_c_major", "Preludio en Do Mayor BWV 846", "Glenn Gould", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 88,
            "C4:0.5:1 E4:0.5:2 G4:0.5:3 C5:0.5:4 E5:0.5:5 G4:0.5:3 C5:0.5:4 E5:0.5:5 C4:0.5:1 D4:0.5:2 A4:0.5:3 D5:0.5:4 F5:0.5:5 A4:0.5:3 D5:0.5:4 F5:0.8:5"),
        song(39, "gould_invention_8", "Invención No. 8 en Fa Mayor (Bach)", "Glenn Gould", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 114,
            "F4:0.5:1 A4:0.5:2 F4:0.5:1 C5:0.5:4 F4:0.5:1 F5:0.7:5 E5:0.5:4 D5:0.5:3 C5:0.5:2 A#4:0.5:1 A4:0.5:2 G4:0.5:1 F4:1.0:1"),
        song(40, "gould_minuet_bach", "Minueto en Sol Mayor BWV Anh.114", "Glenn Gould", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 102,
            "D5:0.8:5 G4:0.5:1 A4:0.5:2 B4:0.5:3 C5:0.5:4 D5:0.8:5 G4:0.8:1 G4:0.8:1 E5:0.8:5 C5:0.5:3 D5:0.5:4 E5:0.5:5 F#5:0.5:5 G5:1.1:5"),
        song(41, "gould_air_on_g", "Aria en Re (Suite Orquestal Bach)", "Glenn Gould", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 68,
            "F#5:1.4:5 G5:0.6:5 E5:0.7:4 F#5:0.7:5 D5:1.1:3 B4:0.8:1 C#5:0.8:2 D5:0.9:3 E5:0.9:4 C#5:0.9:2 A4:1.2:1"),

        // ===================== 42-46: ARTHUR RUBINSTEIN (REPERTORIO) =====================
        song(42, "rubinstein_clair_de_lune", "Claro de Luna • Clair de Lune (Debussy)", "Arthur Rubinstein", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 72,
            "F5:1.1:5 D#5:0.7:4 C#5:1.1:3 D#5:0.7:4 C#5:0.7:3 C5:1.0:2 C#5:0.7:3 C5:0.7:2 A#4:1.0:1 C5:0.7:2 A#4:0.7:1 G#4:1.3:1"),
        song(43, "rubinstein_waltz_op64_2", "Vals en Do# Menor Op. 64 No. 2", "Arthur Rubinstein", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 104,
            "G#4:0.9:2 C#5:0.8:4 B4:0.8:3 A4:0.8:2 G#4:0.8:1 G4:0.8:1 G#4:0.8:2 A4:0.8:3 C#5:1.0:5 B4:0.8:4 A4:0.8:3 G#4:1.2:2"),
        song(44, "rubinstein_fire_dance", "Danza Ritual del Fuego (M. de Falla)", "Arthur Rubinstein", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 126,
            "E4:0.5:1 F4:0.5:2 G#4:0.5:3 A4:0.7:4 G#4:0.5:3 F4:0.5:2 E4:0.8:1 F4:0.5:2 G#4:0.5:3 B4:0.7:5 A4:0.5:4 G#4:0.5:3 E4:1.1:1"),
        song(45, "rubinstein_intermezzo", "Intermezzo Op. 118 No. 2 (Brahms)", "Arthur Rubinstein", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 76,
            "C#5:0.8:3 B4:0.8:2 D5:1.1:4 C#5:0.8:3 A4:0.8:1 B4:0.8:2 G#4:1.0:1 A4:0.8:2 B4:0.8:3 C#5:1.0:4 E5:1.2:5 D5:1.0:4 C#5:1.2:3"),
        song(46, "rubinstein_polichinelo", "Polichinelo (Villa-Lobos Motivo)", "Arthur Rubinstein", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 128,
            "C5:0.4:1 E5:0.4:2 G5:0.4:4 A5:0.4:5 G5:0.4:4 E5:0.4:2 D5:0.4:2 F5:0.4:3 A5:0.4:5 G5:0.5:4 E5:0.5:3 C5:0.9:1"),

        // ===================== 47-51: MARTHA ARGERICH (REPERTORIO) =====================
        song(47, "argerich_tchaikovsky_1", "Concierto No. 1 (Intro Tchaikovsky)", "Martha Argerich", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 92,
            "A#4:1.1:5 G4:0.7:3 F4:0.7:2 D#4:1.0:1 D#4:0.7:1 F4:0.7:2 G4:0.9:3 G#4:1.0:4 G4:0.7:3 F4:0.7:2 D#4:1.2:1 A#4:1.2:5"),
        song(48, "argerich_ravel_pavane", "Pavana para una Infanta Difunta (Ravel)", "Martha Argerich", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 72,
            "B4:0.8:2 D5:0.8:4 E5:1.0:5 D5:0.7:4 C5:0.7:3 B4:0.8:2 A4:0.8:1 B4:0.8:2 G4:1.0:1 A4:0.8:2 B4:0.8:3 D5:1.0:5 B4:1.2:3"),
        song(49, "argerich_prokofiev_toccata", "Toccata Op. 11 (Motivo Prokofiev)", "Martha Argerich", CatalogGenre.CLASSICAL_VIRTUOSO, 3, 132,
            "D5:0.4:3 D5:0.4:3 D5:0.4:3 C#5:0.4:2 D5:0.4:3 F5:0.5:5 E5:0.4:4 D5:0.4:3 A4:0.5:1 A#4:0.5:2 A4:0.5:1 G4:0.5:1 F4:0.5:1 D4:0.9:1"),
        song(50, "argerich_partita_2", "Partita No. 2 en Do Menor (Bach)", "Martha Argerich", CatalogGenre.CLASSICAL_VIRTUOSO, 2, 86,
            "C5:1.0:4 D5:0.6:5 D#5:0.9:5 D5:0.6:4 C5:0.6:3 B4:0.8:2 C5:0.9:3 G4:0.8:1 G#4:0.7:2 G4:0.7:1 F4:0.7:1 D#4:0.8:1 D4:0.8:1 C4:1.2:1"),
        song(51, "argerich_kinderszenen", "Escenas Infantiles • De Países Extraños", "Martha Argerich", CatalogGenre.CLASSICAL_VIRTUOSO, 1, 78,
            "B4:0.9:2 G5:1.1:5 F#5:0.8:4 E5:0.9:3 D5:1.0:2 B4:0.8:1 C5:0.8:2 D5:0.8:3 E5:1.0:4 D5:0.8:3 B4:1.2:2"),

        // ===================== 52-56: ART TATUM (JAZZ PIANO) =====================
        song(52, "tatum_tea_for_two", "Tea for Two (Jazz Stride)", "Art Tatum", CatalogGenre.JAZZ, 2, 114,
            "C5:0.8:3 A4:0.6:2 G4:0.6:1 C5:0.8:3 A4:0.6:2 G4:0.6:1 C5:0.7:3 D5:0.7:4 E5:0.9:5 D5:0.6:4 C5:0.7:3 A4:0.8:2 G4:1.1:1"),
        song(53, "tatum_tiger_rag", "Tiger Rag (Swing Break)", "Art Tatum", CatalogGenre.JAZZ, 3, 132,
            "A#4:0.5:3 C5:0.5:4 D5:0.5:5 C5:0.5:4 A#4:0.5:3 G4:0.5:2 F4:0.5:1 G4:0.5:2 A4:0.5:3 A#4:0.7:4 D5:0.7:5 F5:1.0:5"),
        song(54, "tatum_sweet_lorraine", "Sweet Lorraine (Ballad)", "Art Tatum", CatalogGenre.JAZZ, 2, 84,
            "G4:0.8:2 A4:0.6:3 C5:0.8:4 D5:0.8:5 E5:1.0:5 D5:0.7:4 C5:0.7:3 A4:0.8:2 G4:0.9:1 A4:0.8:2 C5:1.2:4"),
        song(55, "tatum_humoresque", "Humoresque (Jazz Paraphrase)", "Art Tatum", CatalogGenre.JAZZ, 2, 102,
            "G4:0.7:2 A4:0.5:3 G4:0.7:2 A4:0.5:3 B4:0.7:4 D5:0.7:5 E5:1.0:5 D5:0.7:4 B4:0.7:3 A4:0.7:2 G4:1.1:1"),
        song(56, "tatum_elegie_jazz", "Elegie (Jazz Voicing)", "Art Tatum", CatalogGenre.JAZZ, 2, 82,
            "E4:0.9:1 G4:0.7:2 B4:0.9:4 A4:0.7:3 G4:0.7:2 F#4:0.9:1 G4:0.7:2 A4:0.7:3 B4:1.0:4 D5:0.9:5 B4:1.2:3"),

        // ===================== 57-61: OSCAR PETERSON (JAZZ PIANO) =====================
        song(57, "peterson_hymn_to_freedom", "Hymn to Freedom", "Oscar Peterson", CatalogGenre.JAZZ, 1, 78,
            "C4:0.7:1 E4:0.7:2 G4:0.9:4 A4:0.8:5 G4:0.8:4 E4:0.9:2 C4:1.0:1 D4:0.7:2 E4:0.7:3 G4:0.9:4 A4:0.9:5 G4:1.3:4"),
        song(58, "peterson_c_jam_blues", "C Jam Blues (Swing Riff)", "Oscar Peterson", CatalogGenre.JAZZ, 1, 116,
            "G4:0.5:3 C5:1.1:5 G4:0.5:3 C5:1.1:5 G4:0.5:3 C5:0.7:5 A#4:0.6:4 G4:0.6:3 F4:0.6:2 D#4:0.6:1 C4:1.2:1"),
        song(59, "peterson_night_train", "Night Train (Blues Groove)", "Oscar Peterson", CatalogGenre.JAZZ, 2, 110,
            "C4:0.6:1 D#4:0.6:2 F4:0.6:3 F#4:0.6:3 G4:0.9:4 A#4:0.8:5 G4:0.6:4 F4:0.6:3 D#4:0.6:2 C4:1.2:1"),
        song(60, "peterson_autumn_leaves", "Autumn Leaves (Jazz Standard)", "Oscar Peterson", CatalogGenre.JAZZ, 2, 100,
            "E4:0.6:1 F#4:0.6:2 G4:0.6:3 C5:1.4:5 D4:0.6:1 E4:0.6:2 F#4:0.6:3 B4:1.4:5 C4:0.6:1 D4:0.6:2 E4:0.6:3 A4:1.2:4 G4:1.1:3"),
        song(61, "peterson_fly_me_moon", "Fly Me to the Moon (Swing)", "Oscar Peterson", CatalogGenre.JAZZ, 1, 108,
            "C5:0.8:5 B4:0.6:4 A4:0.6:3 G4:0.6:2 F4:1.0:1 G4:0.6:2 A4:0.6:3 C5:0.8:5 B4:0.8:4 A4:0.6:3 G4:0.6:2 F4:0.6:1 E4:1.2:1"),

        // ===================== 62-71: ELTON JOHN =====================
        song(62, "elton_your_song", "Your Song", "Elton John", CatalogGenre.ELTON_JOHN, 1, 86,
            "D#4:0.7:1 G4:0.7:2 G#4:0.7:3 A#4:1.0:4 C5:0.8:5 A#4:0.7:4 G#4:0.7:3 G4:0.8:2 F4:0.8:1 D#4:1.0:1 G4:0.8:2 A#4:0.8:4 G#4:1.2:3"),
        song(63, "elton_rocket_man", "Rocket Man", "Elton John", CatalogGenre.ELTON_JOHN, 1, 84,
            "G4:0.8:3 A#4:0.8:4 C5:1.0:5 A#4:0.7:4 G4:0.8:3 F4:0.9:2 D#4:0.9:1 F4:0.8:2 G4:0.9:3 A#4:1.0:4 G4:1.2:3"),
        song(64, "elton_tiny_dancer", "Tiny Dancer", "Elton John", CatalogGenre.ELTON_JOHN, 2, 92,
            "C4:0.7:1 E4:0.7:2 G4:0.8:3 C5:0.9:5 B4:0.7:4 A4:0.7:3 G4:0.9:2 F4:0.7:1 A4:0.7:3 C5:0.9:5 B4:0.8:4 G4:1.2:2"),
        song(65, "elton_bennie_jets", "Bennie and the Jets", "Elton John", CatalogGenre.ELTON_JOHN, 2, 96,
            "G4:0.9:3 A4:0.7:4 G4:0.7:3 E4:0.8:2 G4:0.9:3 A4:0.7:4 C5:1.0:5 A4:0.7:4 G4:0.8:3 E4:0.8:2 D4:0.8:1 C4:1.2:1"),
        song(66, "elton_yellow_brick", "Goodbye Yellow Brick Road", "Elton John", CatalogGenre.ELTON_JOHN, 2, 92,
            "A4:0.7:3 B4:0.7:4 C5:0.9:5 A4:0.7:3 G4:0.8:2 F4:0.8:1 G4:0.7:2 A4:0.7:3 C5:0.9:5 D5:0.9:5 C5:1.2:4"),
        song(67, "elton_candle_wind", "Candle in the Wind", "Elton John", CatalogGenre.ELTON_JOHN, 1, 84,
            "G#4:0.7:2 A#4:0.7:3 C5:0.9:4 G#4:0.7:2 F4:0.9:1 G#4:0.7:2 A#4:0.7:3 C5:0.9:4 C#5:0.8:5 C5:0.8:4 A#4:1.0:3 G#4:1.2:2"),
        song(68, "elton_crocodile_rock", "Crocodile Rock", "Elton John", CatalogGenre.ELTON_JOHN, 1, 122,
            "G4:0.5:3 G4:0.5:3 G4:0.5:3 A4:0.5:4 B4:0.8:5 A4:0.5:4 G4:0.7:3 E4:0.7:2 G4:0.5:3 A4:0.5:4 B4:0.7:5 A4:0.6:4 G4:1.1:3"),
        song(69, "elton_still_standing", "I'm Still Standing", "Elton John", CatalogGenre.ELTON_JOHN, 2, 126,
            "A4:0.5:3 A4:0.5:3 C5:0.6:4 D5:0.7:5 C5:0.5:4 A4:0.7:3 G4:0.7:2 A4:0.5:3 C5:0.6:4 D5:0.7:5 E5:0.9:5 D5:0.7:4 C5:1.0:3"),
        song(70, "elton_love_tonight", "Can You Feel the Love Tonight", "Elton John", CatalogGenre.ELTON_JOHN, 1, 82,
            "G4:0.8:3 A4:0.7:4 A#4:1.0:5 A4:0.7:4 G4:0.7:3 F4:0.9:2 D4:0.8:1 F4:0.7:2 G4:0.8:3 A4:0.9:4 G4:0.8:3 F4:1.2:2"),
        song(71, "elton_sun_go_down", "Don't Let the Sun Go Down on Me", "Elton John", CatalogGenre.ELTON_JOHN, 2, 80,
            "C4:0.7:1 E4:0.7:2 G4:0.8:3 A4:0.9:4 G4:0.7:3 E4:0.8:2 D4:0.9:1 C4:0.8:1 D4:0.7:2 E4:0.8:3 G4:1.0:4 C5:1.3:5"),

        // ===================== 72-83: MÄGO DE OZ (ARREGLOS COMPLETOS) =====================
        *MagoDeOzFullSongs.songs.toTypedArray(),

        // ===================== 84-90: ABBA =====================
        song(84, "abba_dancing_queen", "Dancing Queen", "ABBA", CatalogGenre.ABBA, 1, 100,
            "C#5:0.7:3 B4:0.7:2 A4:0.9:1 B4:0.7:2 C#5:0.9:3 E5:1.0:5 D5:0.7:4 C#5:0.7:3 B4:0.8:2 A4:0.9:1 B4:0.8:2 C#5:1.2:3"),
        song(85, "abba_mamma_mia", "Mamma Mia", "ABBA", CatalogGenre.ABBA, 1, 122,
            "D5:0.5:3 F#5:0.5:5 D5:0.5:3 F#5:0.5:5 D5:0.5:3 G5:0.7:5 F#5:0.6:4 E5:0.6:3 D5:0.7:2 B4:0.6:1 D5:0.6:2 E5:0.7:3 F#5:0.8:4 D5:1.1:2"),
        song(86, "abba_winner_takes_all", "The Winner Takes It All", "ABBA", CatalogGenre.ABBA, 2, 108,
            "F#5:0.7:5 E5:0.6:4 D5:0.7:3 B4:0.9:1 D5:0.7:3 E5:0.7:4 F#5:0.9:5 E5:0.7:4 D5:0.7:3 C#5:0.8:2 B4:0.9:1 A4:1.2:1"),
        song(87, "abba_gimme_gimme", "Gimme! Gimme! Gimme!", "ABBA", CatalogGenre.ABBA, 2, 120,
            "A4:0.5:1 D5:0.5:3 F5:0.5:4 A5:0.7:5 G5:0.5:4 F5:0.5:3 E5:0.6:2 D5:0.6:1 F5:0.5:3 E5:0.5:2 D5:0.6:1 C5:0.6:1 D5:1.1:2"),
        song(88, "abba_chiquitita", "Chiquitita", "ABBA", CatalogGenre.ABBA, 1, 88,
            "A4:0.7:2 B4:0.7:3 C#5:0.9:4 D5:0.8:5 C#5:0.7:4 B4:0.7:3 A4:0.9:2 E4:0.8:1 A4:0.7:2 B4:0.7:3 C#5:0.9:4 B4:0.8:3 A4:1.2:2"),
        song(89, "abba_fernando", "Fernando", "ABBA", CatalogGenre.ABBA, 1, 96,
            "C#5:0.8:3 D5:0.7:4 E5:1.0:5 D5:0.7:4 C#5:0.7:3 B4:0.8:2 A4:0.9:1 B4:0.7:2 C#5:0.8:3 D5:0.9:4 C#5:0.8:3 A4:1.2:1"),
        song(90, "abba_sos", "S.O.S.", "ABBA", CatalogGenre.ABBA, 2, 118,
            "D5:0.5:3 A4:0.5:1 D5:0.5:3 F5:0.7:5 E5:0.6:4 D5:0.6:3 C5:0.7:2 A#4:0.7:1 C5:0.6:2 D5:0.7:3 E5:0.8:4 D5:1.1:3"),

        // ===================== 91-96: QUEEN =====================
        song(91, "queen_bohemian_rhapsody", "Bohemian Rhapsody (Piano Intro)", "Queen", CatalogGenre.QUEEN, 2, 74,
            "A#4:0.7:4 F4:0.6:2 A#4:0.7:4 D5:0.9:5 C5:0.7:4 A#4:0.7:3 G4:0.9:1 A#4:0.7:3 C5:0.7:4 D5:0.9:5 D#5:0.9:5 D5:0.7:4 C5:0.8:3 A#4:1.3:2"),
        song(92, "queen_dont_stop_me_now", "Don't Stop Me Now", "Queen", CatalogGenre.QUEEN, 2, 130,
            "A4:0.6:3 C5:0.6:4 D5:0.7:5 C5:0.6:4 A4:0.6:3 G4:0.7:2 F4:0.8:1 G4:0.6:2 A4:0.6:3 C5:0.8:4 D5:0.8:5 F5:1.0:5 D5:0.7:4 C5:1.0:3"),
        song(93, "queen_we_are_champions", "We Are the Champions", "Queen", CatalogGenre.QUEEN, 1, 76,
            "F5:1.0:5 E5:0.6:4 F5:0.7:5 E5:0.7:4 C5:1.0:2 A4:0.7:1 D5:0.9:3 A4:1.1:1 C5:0.7:2 F5:0.9:5 G5:0.8:5 A5:1.0:5 F5:1.2:3"),
        song(94, "queen_somebody_to_love", "Somebody to Love", "Queen", CatalogGenre.QUEEN, 2, 88,
            "G#4:0.7:2 C5:0.8:4 D#5:0.9:5 C#5:0.7:4 C5:0.7:3 A#4:0.8:2 G#4:0.9:1 A#4:0.7:2 C5:0.8:3 D#5:1.0:5 C5:1.2:3"),
        song(95, "queen_love_of_my_life", "Love of My Life", "Queen", CatalogGenre.QUEEN, 2, 78,
            "E5:0.9:5 D5:0.7:4 C5:0.9:3 B4:0.7:2 A4:0.9:1 G4:0.9:1 A4:0.7:2 B4:0.7:3 C5:0.9:4 D5:0.8:5 C5:0.8:4 B4:0.8:3 A4:1.2:2"),
        song(96, "queen_killer_queen", "Killer Queen", "Queen", CatalogGenre.QUEEN, 2, 114,
            "D#5:0.6:4 D5:0.6:3 C5:0.6:2 A#4:0.8:1 G4:0.7:1 A#4:0.6:2 C5:0.6:3 D5:0.7:4 D#5:0.8:5 D5:0.6:4 C5:0.7:3 A#4:1.1:2"),

        // ===================== 97-100: ÉXITOS POPULARES DE TECLADO =====================
        song(97, "lennon_imagine", "Imagine", "John Lennon", CatalogGenre.POPULAR_KEYS, 1, 76,
            "E4:0.6:2 G4:0.6:3 C5:0.8:5 B4:0.6:4 A4:0.8:3 G4:0.7:2 E4:0.6:1 G4:0.6:2 A4:0.7:3 B4:0.8:4 C5:1.2:5"),
        song(98, "coldplay_clocks", "Clocks (Riff de Piano)", "Coldplay", CatalogGenre.POPULAR_KEYS, 2, 126,
            "D#5:0.5:5 A#4:0.5:2 G4:0.5:1 D#5:0.5:5 A#4:0.5:2 G4:0.5:1 C#5:0.5:4 A#4:0.5:2 F4:0.5:1 C#5:0.5:4 A#4:0.5:2 F4:0.5:1 C5:0.5:4 G#4:0.5:2 F4:0.8:1"),
        song(99, "yiruma_river_flows", "River Flows in You", "Yiruma", CatalogGenre.POPULAR_KEYS, 2, 86,
            "A5:0.5:5 G#5:0.5:4 A5:0.5:5 G#5:0.5:4 A5:0.5:5 E5:0.5:2 A5:0.5:5 D5:1.0:1 A4:0.5:1 C#5:0.5:2 E5:0.5:3 A5:0.7:5 B5:0.7:5 A5:1.1:4"),
        song(100, "einaudi_nuvole_bianche", "Nuvole Bianche", "Ludovico Einaudi", CatalogGenre.POPULAR_KEYS, 2, 88,
            "C5:0.7:3 C#5:0.7:4 D#5:0.9:5 F5:0.9:5 D#5:0.7:4 C#5:0.7:3 C5:0.8:2 A#4:0.8:1 G#4:0.9:1 A#4:0.7:2 C5:0.8:3 D#5:1.1:5 C5:1.2:3")
    )

    fun findById(id: String): PianoLesson? = songs.firstOrNull { it.id == id }
}
