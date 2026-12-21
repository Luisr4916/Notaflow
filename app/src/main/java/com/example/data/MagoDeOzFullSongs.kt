package com.example.data

import com.example.model.CatalogGenre
import com.example.model.LessonCategory
import com.example.model.LessonNote
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import com.example.model.PianoLesson

/**
 * Arreglos completos de piano/teclado para las 12 canciones de Mägo de Oz del catálogo:
 * cada obra incluye Intro, Estrofa 1, Pre-Coro, Estribillo, Puente/Solo Celta de Teclado,
 * Estribillo Final y Outro (90–130+ notas reales jugables y reproducibles).
 */
object MagoDeOzFullSongs {

    private fun fullSong(
        index: Int,
        slug: String,
        title: String,
        difficulty: Int,
        bpm: Int,
        sections: List<String>
    ): PianoLesson {
        val tokens = sections
            .joinToString(" ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val parsedNotes = mutableListOf<LessonNote>()
        var cursorBeat = 1.0f
        for (token in tokens) {
            val parts = token.split(":")
            val musicalNote = MusicalNote.fromName(parts[0])
            val duration = parts.getOrNull(1)?.toFloatOrNull() ?: 0.7f
            val finger = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 5) ?: inferFinger(musicalNote.midiNumber)
            parsedNotes += LessonNote(
                midiNote = musicalNote.midiNumber,
                startBeat = cursorBeat,
                durationBeats = duration,
                finger = finger
            )
            cursorBeat += (duration + 0.10f)
        }

        val minMidi = parsedNotes.minOf { it.midiNote }
        val maxMidi = parsedNotes.maxOf { it.midiNote }
        val startMidi = PianoLayoutMath.snapToWhiteKeyFloor((minMidi - 2).coerceAtLeast(MusicalNote.MIN_MIDI))
        val endMidi = PianoLayoutMath.snapToWhiteKeyCeil(
            maxOf(maxMidi + 2, startMidi + 14).coerceAtMost(MusicalNote.MAX_MIDI)
        )

        val num = index.toString().padStart(3, '0')
        return PianoLesson(
            id = "cat_${num}_$slug",
            title = title,
            subtitle = "Mägo de Oz • Canción completa (${parsedNotes.size} notas)",
            category = LessonCategory.CATALOG,
            difficulty = difficulty.coerceIn(1, 3),
            bpm = bpm,
            visibleStartMidi = startMidi,
            visibleEndMidi = endMidi,
            notes = parsedNotes,
            artist = "Mägo de Oz",
            catalogGenre = CatalogGenre.MAGO_DE_OZ,
            isFullArrangement = true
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
        // 72. El Peso del Alma (Re menor • Épica sinfónica completa)
        fullSong(
            index = 72,
            slug = "mago_peso_del_alma",
            title = "El Peso del Alma",
            difficulty = 2,
            bpm = 108,
            sections = listOf(
                // Intro piano sombrío en Dm
                "D4:0.8:1 F4:0.6:2 A4:0.9:4 G4:0.6:3 F4:0.6:2 E4:0.8:1 F4:0.7:2 G4:0.7:3 A4:1.1:4",
                "A#4:0.7:5 A4:0.7:4 G4:0.7:3 F4:0.8:2 E4:0.8:1 D4:1.2:1 C#4:0.6:1 D4:1.0:2",
                // Estrofa 1
                "D4:0.6:1 D4:0.6:1 F4:0.7:2 G4:0.7:3 A4:1.0:4 A4:0.6:4 G4:0.6:3 F4:0.8:2 E4:1.0:1",
                "E4:0.6:1 F4:0.6:2 G4:0.7:3 A4:0.7:4 A#4:1.0:5 A4:0.7:4 G4:0.7:3 F4:0.9:2",
                "D4:0.6:1 F4:0.6:2 A4:0.8:4 C5:0.9:5 A#4:0.6:4 A4:0.6:3 G4:0.8:2 F4:0.8:1 E4:1.1:1",
                // Pre-Coro ascendente
                "A#4:0.7:3 A#4:0.6:3 C5:0.7:4 D5:0.9:5 C5:0.7:4 A#4:0.7:3 A4:1.0:2",
                "G4:0.7:2 A4:0.7:3 A#4:0.8:4 C5:0.9:5 A4:1.2:3",
                // Estribillo 1 (Clímax)
                "D5:0.8:4 D5:0.6:4 F5:0.9:5 E5:0.6:4 D5:0.7:3 C5:0.9:2 A#4:0.7:1 C5:0.7:2 D5:1.1:4",
                "A4:0.7:1 A#4:0.7:2 C5:0.8:3 D5:0.9:4 C5:0.6:3 A#4:0.6:2 A4:0.8:1 G4:0.8:1 A4:1.1:2",
                "D5:0.8:4 F5:0.8:5 E5:0.7:4 D5:0.7:3 C5:0.8:2 D5:0.7:3 A4:0.9:1 A#4:0.7:2 A4:0.7:1 G4:0.8:1 F4:0.8:1 E4:1.1:1",
                // Puente instrumental / Solo de teclado y violín
                "D4:0.45:1 F4:0.45:2 A4:0.45:3 D5:0.5:5 C5:0.45:4 A#4:0.45:3 A4:0.45:2 G4:0.45:1",
                "F4:0.45:1 A4:0.45:2 C5:0.45:4 F5:0.5:5 E5:0.45:4 D5:0.45:3 C#5:0.5:2 A4:0.7:1",
                "D5:0.45:4 E5:0.45:5 F5:0.45:5 E5:0.45:4 D5:0.45:3 C5:0.45:2 A#4:0.45:1 A4:0.8:1",
                // Estribillo Final y Outro
                "D5:0.8:4 D5:0.6:4 F5:0.9:5 E5:0.6:4 D5:0.7:3 C5:0.9:2 A#4:0.7:1 C5:0.7:2 D5:1.1:4",
                "A#4:0.7:3 A4:0.7:2 G4:0.7:1 F4:0.8:2 E4:0.8:1 D4:0.8:1 A4:0.8:4 F4:0.8:2 D4:1.6:1"
            )
        ),

        // 73. Adiós Dulcinea (La menor • Balada de piano completa)
        fullSong(
            index = 73,
            slug = "mago_adios_dulcinea",
            title = "Adiós Dulcinea",
            difficulty = 1,
            bpm = 84,
            sections = listOf(
                // Intro de piano emotiva en Am
                "A4:0.9:3 B4:0.7:4 C5:1.0:5 B4:0.7:4 A4:0.8:3 G4:0.9:2 E4:1.1:1",
                "F4:0.7:2 G4:0.7:3 A4:1.0:4 G4:0.7:3 F4:0.7:2 E4:1.1:1",
                // Estrofa 1
                "E4:0.7:1 A4:0.8:3 A4:0.7:3 B4:0.7:4 C5:1.0:5 B4:0.7:4 A4:0.8:3 G4:1.0:2",
                "G4:0.7:2 A4:0.7:3 B4:0.8:4 C5:0.9:5 B4:0.7:4 A4:0.7:3 G4:0.9:2 E4:1.1:1",
                "F4:0.7:1 F4:0.7:1 G4:0.7:2 A4:0.9:3 C5:1.0:5 B4:0.7:4 A4:0.7:3 G#4:1.1:2",
                // Pre-Coro
                "A4:0.7:2 B4:0.7:3 C5:0.9:4 D5:0.9:5 C5:0.7:4 B4:0.8:3 A4:1.0:2",
                "F4:0.7:1 G4:0.7:2 A4:0.8:3 B4:1.1:4 E4:0.9:1",
                // Estribillo 1
                "C5:0.9:3 C5:0.7:3 D5:0.8:4 E5:1.1:5 D5:0.7:4 C5:0.7:3 B4:1.0:2",
                "A4:0.8:1 B4:0.7:2 C5:0.9:3 D5:0.9:4 C5:0.7:3 B4:0.7:2 A4:1.0:1",
                "F4:0.8:1 A4:0.8:2 C5:1.0:4 B4:0.7:3 A4:0.7:2 G4:0.9:1 E4:1.1:1",
                // Puente lírico de piano y flauta
                "E5:0.9:5 D5:0.7:4 C5:0.8:3 B4:0.7:2 C5:0.9:3 A4:0.9:1",
                "F4:0.7:1 A4:0.7:2 D5:0.9:4 C5:0.7:3 B4:0.8:2 G#4:0.9:1 B4:0.9:3 E5:1.2:5",
                // Estribillo Final + Outro arpegiado
                "C5:0.9:3 D5:0.8:4 E5:1.1:5 D5:0.7:4 C5:0.7:3 B4:0.9:2 A4:0.9:1",
                "A4:0.7:2 B4:0.7:3 C5:0.9:4 B4:0.7:3 A4:0.8:2 G4:0.8:1 E4:0.9:1 A4:1.6:3"
            )
        ),

        // 74. Hechizos, Pócimas y Brujería (Mi menor • Folk metal completo)
        fullSong(
            index = 74,
            slug = "mago_hechizos_pocimas",
            title = "Hechizos, Pócimas y Brujería",
            difficulty = 2,
            bpm = 122,
            sections = listOf(
                // Intro celta en Em
                "E4:0.5:1 G4:0.5:2 A4:0.6:3 B4:0.8:4 A4:0.5:3 G4:0.5:2 F#4:0.7:1",
                "G4:0.5:2 A4:0.5:3 B4:0.7:4 D5:0.9:5 C5:0.5:4 B4:0.5:3 A4:0.7:2 G4:0.7:1 E4:1.0:1",
                // Estrofa 1
                "E4:0.5:1 E4:0.5:1 G4:0.6:2 A4:0.6:3 B4:0.8:4 B4:0.5:4 A4:0.5:3 G4:0.7:2 F#4:0.8:1",
                "D4:0.5:1 F#4:0.5:2 A4:0.6:3 B4:0.8:4 A4:0.5:3 G4:0.5:2 F#4:0.7:1 E4:0.9:1",
                "E4:0.5:1 G4:0.5:2 B4:0.7:4 D5:0.8:5 C5:0.5:4 B4:0.5:3 A4:0.7:2 B4:0.9:4",
                // Pre-Coro
                "C5:0.6:3 C5:0.6:3 D5:0.7:4 E5:0.9:5 D5:0.6:4 C5:0.6:3 B4:0.9:2",
                "A4:0.6:2 B4:0.6:3 C5:0.7:4 D5:0.8:5 B4:1.0:3",
                // Estribillo 1
                "E5:0.7:5 E5:0.5:5 D5:0.6:4 B4:0.7:2 C5:0.7:3 D5:0.7:4 E5:0.9:5",
                "D5:0.6:4 C5:0.6:3 B4:0.7:2 A4:0.7:1 G4:0.6:1 A4:0.6:2 B4:0.9:4",
                "E5:0.7:5 G5:0.8:5 F#5:0.6:4 E5:0.6:3 D5:0.7:2 C5:0.6:1 B4:0.7:2 A4:0.7:1 G4:0.7:1 E4:1.0:1",
                // Solo Celta de Teclado y Gaita
                "B4:0.4:2 E5:0.4:5 D5:0.4:4 B4:0.4:2 A4:0.4:1 G4:0.4:1 A4:0.4:2 B4:0.5:3",
                "C5:0.4:3 D5:0.4:4 E5:0.4:5 F#5:0.5:5 E5:0.4:4 D5:0.4:3 B4:0.5:2 A4:0.5:1",
                "G4:0.4:1 A4:0.4:2 B4:0.4:3 D5:0.4:4 E5:0.5:5 D5:0.4:4 B4:0.4:2 G4:0.5:1 F#4:0.7:1",
                // Estribillo Final + Cierre
                "E5:0.7:5 E5:0.5:5 D5:0.6:4 B4:0.7:2 C5:0.7:3 D5:0.7:4 E5:0.9:5",
                "D5:0.6:4 B4:0.6:2 A4:0.6:1 G4:0.6:1 F#4:0.7:1 G4:0.6:2 B4:0.8:4 E5:1.4:5"
            )
        ),

        // 75. Desde Mi Cielo (Do mayor / La menor • Balada clásica de piano completa)
        fullSong(
            index = 75,
            slug = "mago_desde_mi_cielo",
            title = "Desde Mi Cielo",
            difficulty = 1,
            bpm = 78,
            sections = listOf(
                // Intro de piano inolvidable
                "C5:1.0:4 B4:0.7:3 A4:0.9:2 G4:0.9:1 A4:0.7:2 B4:0.7:3 C5:1.1:4",
                "D5:0.8:5 C5:0.7:4 B4:0.8:3 A4:0.9:2 G4:0.9:1 E4:1.2:1",
                // Estrofa 1
                "E4:0.7:1 G4:0.7:2 A4:0.8:3 C5:1.0:5 B4:0.7:4 A4:0.8:3 G4:1.0:2",
                "F4:0.7:1 G4:0.7:2 A4:0.9:3 G4:0.7:2 F4:0.7:1 E4:1.0:1 D4:0.9:1",
                "E4:0.7:1 G4:0.7:2 C5:0.9:4 B4:0.7:3 A4:0.8:2 G4:0.8:1 A4:0.9:2 B4:1.1:3",
                // Pre-Coro
                "A4:0.7:2 B4:0.7:3 C5:0.9:4 D5:0.9:5 C5:0.7:4 B4:0.8:3 G4:1.0:1",
                "F4:0.7:1 A4:0.8:2 C5:0.9:4 D5:1.1:5",
                // Estribillo 1
                "E5:1.0:5 D5:0.7:4 C5:0.9:3 B4:0.7:2 C5:0.9:3 G4:1.0:1",
                "A4:0.8:2 B4:0.7:3 C5:0.9:4 D5:0.9:5 C5:0.7:4 B4:0.8:3 A4:1.0:2",
                "F4:0.8:1 A4:0.8:2 C5:0.9:4 B4:0.7:3 A4:0.7:2 G4:0.9:1 C5:1.2:4",
                // Interludio de piano solo
                "C5:0.6:3 E5:0.6:5 D5:0.6:4 C5:0.6:3 B4:0.7:2 A4:0.7:1 G4:0.8:1",
                "F4:0.6:1 A4:0.6:2 D5:0.8:5 C5:0.6:4 B4:0.6:3 A4:0.7:2 G4:0.9:1 B4:0.9:3",
                // Estribillo Final + Outro suave
                "E5:1.0:5 D5:0.7:4 C5:0.9:3 B4:0.7:2 C5:0.9:3 G4:1.0:1",
                "A4:0.8:2 C5:0.8:4 B4:0.8:3 G4:0.9:1 F4:0.8:1 E4:0.9:1 C4:1.6:1"
            )
        ),

        // 76. Van a Rodar Cabezas (La menor • Energía rock/folk completa)
        fullSong(
            index = 76,
            slug = "mago_van_a_rodar_cabezas",
            title = "Van a Rodar Cabezas",
            difficulty = 2,
            bpm = 124,
            sections = listOf(
                // Intro riff en Am
                "A4:0.5:3 A4:0.5:3 C5:0.6:4 B4:0.5:3 A4:0.5:2 G4:0.7:1",
                "A4:0.5:2 B4:0.5:3 C5:0.7:4 D5:0.7:5 C5:0.5:4 B4:0.5:3 A4:0.7:2 G4:0.7:1 A4:1.0:2",
                // Estrofa 1
                "A4:0.5:2 A4:0.5:2 G4:0.5:1 A4:0.6:2 C5:0.8:4 B4:0.5:3 A4:0.6:2 G4:0.8:1",
                "F4:0.5:1 G4:0.5:2 A4:0.6:3 C5:0.7:4 B4:0.5:3 G4:0.6:1 A4:0.9:2",
                "A4:0.5:2 C5:0.6:4 D5:0.7:5 C5:0.5:4 B4:0.5:3 A4:0.6:2 G4:0.6:1 E4:0.9:1",
                // Pre-Coro
                "F4:0.6:1 A4:0.6:2 C5:0.7:4 D5:0.8:5 C5:0.6:4 B4:0.6:3 G4:0.8:1",
                "G4:0.6:1 B4:0.6:3 D5:0.8:5 E5:1.0:5",
                // Estribillo 1
                "A5:0.6:5 G5:0.5:4 E5:0.6:3 D5:0.6:2 C5:0.7:1 D5:0.6:2 E5:0.9:4",
                "F5:0.6:5 E5:0.5:4 D5:0.6:3 C5:0.6:2 B4:0.7:1 C5:0.6:2 D5:0.9:4",
                "E5:0.6:4 D5:0.5:3 C5:0.6:2 B4:0.6:1 A4:0.7:1 G4:0.6:1 A4:1.0:2",
                // Puente / Solo de teclado
                "A4:0.4:1 C5:0.4:2 E5:0.4:4 A5:0.5:5 G5:0.4:4 E5:0.4:3 D5:0.4:2 C5:0.4:1",
                "F4:0.4:1 A4:0.4:2 C5:0.4:3 F5:0.5:5 E5:0.4:4 D5:0.4:3 B4:0.4:2 G#4:0.6:1",
                "A4:0.4:1 B4:0.4:2 C5:0.4:3 D5:0.4:4 E5:0.5:5 D5:0.4:4 C5:0.4:3 B4:0.6:2",
                // Estribillo Final + Remate
                "A5:0.6:5 G5:0.5:4 E5:0.6:3 D5:0.6:2 C5:0.7:1 D5:0.6:2 E5:0.9:4",
                "D5:0.5:3 C5:0.5:2 B4:0.5:1 A4:0.6:1 G4:0.6:1 A4:0.6:2 E5:0.7:5 A4:1.4:2"
            )
        ),

        // 77. Te Guardo un Beso (Por Si Lo Quieres) (Sol mayor • Balada cálida completa)
        fullSong(
            index = 77,
            slug = "mago_te_guardo_un_beso",
            title = "Te Guardo un Beso (Por Si Lo Quieres)",
            difficulty = 1,
            bpm = 86,
            sections = listOf(
                // Intro dulce en G
                "G4:0.8:2 A4:0.7:3 B4:0.9:4 D5:1.0:5 C5:0.7:4 B4:0.7:3 A4:0.9:2 G4:0.9:1",
                "A4:0.7:2 B4:0.8:3 C5:0.9:4 B4:0.8:3 A4:0.8:2 G4:1.2:1",
                // Estrofa 1
                "D4:0.7:1 G4:0.8:2 G4:0.7:2 A4:0.7:3 B4:1.0:4 A4:0.7:3 G4:0.8:2 E4:1.0:1",
                "E4:0.7:1 G4:0.7:2 A4:0.8:3 B4:0.9:4 A4:0.7:3 G4:0.7:2 F#4:1.0:1",
                "G4:0.7:2 A4:0.7:3 B4:0.8:4 D5:1.0:5 C5:0.7:4 B4:0.7:3 A4:1.0:2",
                // Pre-Coro
                "C5:0.8:3 B4:0.7:2 A4:0.8:1 B4:0.8:2 D5:1.0:5 C5:0.8:4 B4:0.8:3 A4:1.0:2",
                // Estribillo 1
                "D5:0.9:4 D5:0.7:4 E5:0.9:5 D5:0.7:4 B4:0.9:2 A4:0.7:1 B4:0.8:2 G4:1.0:1",
                "C5:0.8:3 C5:0.7:3 D5:0.8:4 C5:0.7:3 B4:0.8:2 A4:0.8:1 G4:0.9:1 F#4:1.0:1",
                "G4:0.8:1 B4:0.8:2 D5:1.0:4 C5:0.7:3 B4:0.7:2 A4:0.9:1 G4:1.2:1",
                // Interludio de piano expresivo
                "B4:0.7:2 D5:0.7:4 G5:1.0:5 F#5:0.7:4 E5:0.8:3 D5:0.8:2 B4:0.9:1",
                "C5:0.7:2 E5:0.8:4 D5:0.7:3 C5:0.7:2 B4:0.8:1 A4:0.9:1 D5:1.1:4",
                // Estribillo Final + Outro
                "D5:0.9:4 E5:0.9:5 D5:0.7:4 B4:0.9:2 A4:0.7:1 B4:0.8:2 G4:1.0:1",
                "C5:0.8:3 B4:0.8:2 A4:0.8:1 G4:0.9:1 F#4:0.8:1 G4:1.6:2"
            )
        ),

        // 78. Fiesta Pagana (Re menor • Clásico festivo completo)
        fullSong(
            index = 78,
            slug = "mago_fiesta_pagana",
            title = "Fiesta Pagana",
            difficulty = 2,
            bpm = 128,
            sections = listOf(
                // Intro icónica de flauta/violín/teclado
                "D5:0.45:4 C5:0.45:3 A#4:0.45:2 A4:0.45:1 A#4:0.45:2 C5:0.45:3 D5:0.7:4",
                "F5:0.6:5 E5:0.45:4 D5:0.45:3 C5:0.5:2 A#4:0.5:1 A4:0.7:1 D5:0.9:4",
                "D5:0.45:4 C5:0.45:3 A#4:0.45:2 A4:0.45:1 G4:0.45:1 A4:0.45:2 A#4:0.5:3 C5:0.7:4 A4:0.9:1",
                // Estrofa 1
                "D4:0.5:1 F4:0.5:2 A4:0.6:4 A4:0.5:4 G4:0.5:3 F4:0.6:2 E4:0.7:1",
                "F4:0.5:2 G4:0.5:3 A4:0.6:4 A#4:0.7:5 A4:0.5:4 G4:0.5:3 F4:0.7:2 E4:0.8:1",
                "D4:0.5:1 F4:0.5:2 A4:0.6:4 C5:0.7:5 A#4:0.5:4 A4:0.5:3 G4:0.6:2 A4:0.9:4",
                // Estribillo 1
                "D5:0.6:4 D5:0.5:4 F5:0.7:5 E5:0.5:4 D5:0.6:3 C5:0.7:2 A#4:0.6:1 C5:0.6:2 D5:0.9:4",
                "A#4:0.6:2 A#4:0.5:2 C5:0.6:3 D5:0.7:4 C5:0.5:3 A#4:0.5:2 A4:0.8:1",
                "G4:0.5:1 A4:0.5:2 A#4:0.6:3 C5:0.6:4 D5:0.7:5 C5:0.5:4 A4:0.6:2 D5:1.0:4",
                // Solo Celta Rápido
                "D5:0.4:4 E5:0.4:5 F5:0.4:5 E5:0.4:4 D5:0.4:3 C5:0.4:2 A#4:0.4:1 A4:0.5:1",
                "A#4:0.4:2 C5:0.4:3 D5:0.4:4 F5:0.4:5 E5:0.4:4 D5:0.4:3 C5:0.4:2 A4:0.6:1",
                "D5:0.4:4 C5:0.4:3 A#4:0.4:2 A4:0.4:1 G4:0.4:1 F4:0.4:1 E4:0.5:1 A4:0.7:4",
                // Estribillo Final + Gran Final
                "D5:0.6:4 F5:0.7:5 E5:0.5:4 D5:0.6:3 C5:0.7:2 A#4:0.6:1 C5:0.6:2 D5:0.9:4",
                "F5:0.6:5 E5:0.5:4 D5:0.5:3 C5:0.5:2 A#4:0.5:1 A4:0.6:1 D5:1.4:4"
            )
        ),

        // 79. Molinos de Viento (Mi menor • Himno completo)
        fullSong(
            index = 79,
            slug = "mago_molinos_de_viento",
            title = "Molinos de Viento",
            difficulty = 2,
            bpm = 120,
            sections = listOf(
                // Intro de violín y teclado
                "E4:0.5:1 G4:0.5:2 A4:0.6:3 B4:0.8:4 C5:0.8:5 B4:0.5:4 A4:0.5:3 G4:0.7:2 F#4:0.7:1",
                "G4:0.5:2 A4:0.6:3 B4:0.8:4 A4:0.6:3 G4:0.6:2 F#4:0.6:1 E4:1.0:1",
                // Estrofa 1
                "B4:0.6:4 B4:0.5:4 A4:0.5:3 G4:0.6:2 A4:0.7:3 B4:0.9:4 G4:0.8:2",
                "G4:0.5:2 A4:0.5:3 B4:0.6:4 C5:0.8:5 B4:0.6:4 A4:0.6:3 G4:0.7:2 F#4:0.9:1",
                "E4:0.5:1 G4:0.5:2 B4:0.7:4 A4:0.6:3 G4:0.6:2 F#4:0.7:1 G4:0.9:2",
                // Pre-Coro
                "C5:0.6:3 C5:0.6:3 D5:0.7:4 E5:0.9:5 D5:0.6:4 C5:0.6:3 B4:0.9:2",
                // Estribillo 1
                "E5:0.7:5 D5:0.6:4 B4:0.7:2 C5:0.7:3 D5:0.8:4 B4:0.9:2",
                "C5:0.6:3 B4:0.6:2 A4:0.7:1 G4:0.7:1 A4:0.7:2 B4:0.9:4",
                "E5:0.7:5 F#5:0.7:5 G5:0.8:5 F#5:0.6:4 E5:0.6:3 D5:0.7:2 B4:0.8:1 A4:0.7:1 G4:0.9:1",
                // Interludio Celta
                "E4:0.45:1 F#4:0.45:2 G4:0.45:3 A4:0.45:4 B4:0.5:5 A4:0.45:4 G4:0.45:3 F#4:0.45:2",
                "G4:0.45:1 B4:0.45:3 D5:0.45:4 E5:0.5:5 D5:0.45:4 B4:0.45:3 A4:0.5:2 G4:0.7:1",
                // Estribillo Final + Outro
                "E5:0.7:5 D5:0.6:4 B4:0.7:2 C5:0.7:3 D5:0.8:4 B4:0.9:2",
                "C5:0.6:3 B4:0.6:2 A4:0.6:1 G4:0.6:1 F#4:0.7:1 E4:1.4:1"
            )
        ),

        // 80. Hasta Que el Cuerpo Aguante (Sol mayor • Fiesta rock celta completa)
        fullSong(
            index = 80,
            slug = "mago_hasta_que_el_cuerpo",
            title = "Hasta Que el Cuerpo Aguante",
            difficulty = 2,
            bpm = 126,
            sections = listOf(
                // Intro alegre en G
                "G4:0.5:1 B4:0.5:2 D5:0.7:4 C5:0.5:3 B4:0.5:2 A4:0.6:1 G4:0.6:1",
                "A4:0.5:2 B4:0.5:3 D5:0.7:4 E5:0.8:5 D5:0.5:4 B4:0.5:2 G4:0.9:1",
                // Estrofa 1
                "G4:0.5:1 G4:0.5:1 A4:0.5:2 B4:0.6:3 D5:0.8:5 C5:0.5:4 B4:0.5:3 A4:0.8:2",
                "A4:0.5:2 B4:0.5:3 C5:0.6:4 D5:0.7:5 C5:0.5:4 B4:0.5:3 A4:0.7:2 G4:0.9:1",
                "G4:0.5:1 B4:0.5:2 D5:0.6:4 E5:0.8:5 D5:0.5:4 C5:0.5:3 B4:0.7:2 A4:0.9:1",
                // Estribillo 1
                "D5:0.6:3 D5:0.5:3 E5:0.7:4 G5:0.8:5 F#5:0.5:4 E5:0.5:3 D5:0.8:2",
                "C5:0.6:2 C5:0.5:2 D5:0.6:3 E5:0.7:4 D5:0.5:3 C5:0.5:2 B4:0.8:1",
                "G4:0.5:1 A4:0.5:2 B4:0.6:3 D5:0.7:5 C5:0.5:4 B4:0.5:3 A4:0.6:2 G4:1.0:1",
                // Solo Festivo
                "G4:0.4:1 A4:0.4:2 B4:0.4:3 C5:0.4:4 D5:0.5:5 E5:0.4:5 D5:0.4:4 B4:0.4:2",
                "C5:0.4:3 D5:0.4:4 E5:0.4:5 G5:0.5:5 F#5:0.4:4 E5:0.4:3 D5:0.5:2 A4:0.6:1",
                "B4:0.4:2 C5:0.4:3 D5:0.4:4 E5:0.4:5 D5:0.4:4 B4:0.4:2 A4:0.5:1 G4:0.8:1",
                // Estribillo Final + Outro
                "D5:0.6:3 E5:0.7:4 G5:0.8:5 F#5:0.5:4 E5:0.5:3 D5:0.8:2",
                "C5:0.5:2 B4:0.5:1 A4:0.5:1 B4:0.5:2 D5:0.7:4 G5:1.4:5"
            )
        ),

        // 81. La Costa del Silencio (La menor • Tema completo)
        fullSong(
            index = 81,
            slug = "mago_costa_del_silencio",
            title = "La Costa del Silencio",
            difficulty = 2,
            bpm = 114,
            sections = listOf(
                // Intro piano/flauta en Am
                "A4:0.6:2 C5:0.6:3 D5:0.8:4 E5:0.9:5 D5:0.5:4 C5:0.5:3 B4:0.7:2 A4:0.8:1",
                "G4:0.6:1 A4:0.6:2 C5:0.7:3 D5:0.8:4 C5:0.6:3 B4:0.6:2 A4:1.0:1",
                // Estrofa 1
                "A4:0.6:2 A4:0.5:2 B4:0.6:3 C5:0.8:4 B4:0.5:3 A4:0.6:2 G4:0.8:1 E4:0.8:1",
                "F4:0.6:1 G4:0.6:2 A4:0.7:3 C5:0.8:5 B4:0.6:4 A4:0.6:3 G4:0.9:2",
                "A4:0.6:2 C5:0.6:3 D5:0.7:4 E5:0.9:5 D5:0.6:4 C5:0.6:3 B4:0.9:2",
                // Pre-Coro
                "F4:0.6:1 A4:0.6:2 C5:0.7:4 D5:0.8:5 C5:0.6:4 B4:0.7:3 G4:0.9:1",
                // Estribillo 1
                "E5:0.8:5 E5:0.6:5 F5:0.7:5 E5:0.6:4 D5:0.7:3 C5:0.8:2 B4:0.7:1 C5:0.9:2",
                "A4:0.6:1 B4:0.6:2 C5:0.7:3 D5:0.8:4 C5:0.6:3 B4:0.6:2 A4:0.9:1",
                "F4:0.6:1 A4:0.6:2 C5:0.8:4 B4:0.6:3 G4:0.7:1 A4:1.0:2",
                // Puente Instrumental
                "A4:0.45:1 C5:0.45:2 E5:0.45:4 D5:0.45:3 C5:0.45:2 B4:0.45:1 A4:0.5:1 G4:0.6:1",
                "F4:0.45:1 G4:0.45:2 A4:0.45:3 C5:0.45:4 D5:0.5:5 C5:0.45:4 B4:0.5:3 G#4:0.7:1",
                // Estribillo Final + Cierre
                "E5:0.8:5 F5:0.7:5 E5:0.6:4 D5:0.7:3 C5:0.8:2 B4:0.7:1 C5:0.9:2",
                "D5:0.6:4 C5:0.6:3 B4:0.6:2 A4:0.7:1 G4:0.7:1 A4:1.5:2"
            )
        ),

        // 82. Gaia (Re menor • Obra sinfónica completa)
        fullSong(
            index = 82,
            slug = "mago_gaia",
            title = "Gaia (Preludio, Tema y Final)",
            difficulty = 2,
            bpm = 98,
            sections = listOf(
                // Preludio dramático
                "D4:0.8:1 A4:0.8:4 G4:0.7:3 F4:0.7:2 E4:0.8:1 F4:0.7:2 G4:0.8:3 A4:1.1:4",
                "C5:0.9:5 A#4:0.7:4 A4:0.8:3 G4:0.8:2 F4:0.8:1 D4:1.2:1",
                // Estrofa 1
                "D4:0.7:1 F4:0.7:2 G4:0.7:3 A4:1.0:4 A4:0.6:4 G4:0.6:3 F4:0.8:2 E4:1.0:1",
                "A#4:0.7:4 A4:0.6:3 G4:0.7:2 F4:0.7:1 G4:0.8:2 A4:1.0:3",
                "D4:0.7:1 F4:0.7:2 A4:0.8:4 C5:0.9:5 A#4:0.7:4 A4:0.7:3 G4:0.9:2 E4:1.1:1",
                // Estribillo Sinfónico
                "D5:0.9:4 C5:0.7:3 A#4:0.8:2 A4:0.8:1 A#4:0.7:2 C5:0.8:3 D5:1.1:4",
                "F5:0.9:5 E5:0.7:4 D5:0.8:3 C5:0.8:2 A#4:0.8:1 A4:1.1:1",
                "G4:0.7:1 A4:0.7:2 A#4:0.8:3 C5:0.8:4 A4:0.9:2 G4:0.8:1 F4:0.9:1 E4:1.1:1",
                // Clímax Orquestal / Solo
                "D4:0.5:1 F4:0.5:2 A4:0.5:3 D5:0.6:5 E5:0.5:5 F5:0.7:5 E5:0.5:4 D5:0.6:3 C5:0.7:2",
                "A#4:0.5:2 C5:0.5:3 D5:0.6:4 C5:0.5:3 A#4:0.5:2 A4:0.6:1 G4:0.6:1 A4:0.9:2",
                // Estribillo Final + Outro solemne
                "D5:0.9:4 F5:0.9:5 E5:0.7:4 D5:0.8:3 C5:0.8:2 A#4:0.8:1 A4:1.0:1",
                "G4:0.8:2 F4:0.8:1 E4:0.8:1 D4:0.8:1 A4:0.9:4 D4:1.6:1"
            )
        ),

        // 83. Pensando en Ti (Do mayor • Balada completa)
        fullSong(
            index = 83,
            slug = "mago_pensando_en_ti",
            title = "Pensando en Ti",
            difficulty = 1,
            bpm = 82,
            sections = listOf(
                // Intro piano melódica
                "E4:0.8:1 G4:0.8:2 C5:1.0:5 B4:0.7:4 A4:0.8:3 G4:0.9:2 F4:0.8:1",
                "G4:0.7:2 A4:0.8:3 G4:0.8:2 F4:0.8:1 E4:1.2:1",
                // Estrofa 1
                "C4:0.7:1 E4:0.7:2 G4:0.8:3 G4:0.7:3 A4:0.8:4 G4:0.7:3 E4:0.9:2 D4:1.0:1",
                "D4:0.7:1 F4:0.7:2 A4:0.8:4 G4:0.7:3 F4:0.7:2 E4:0.9:1 C4:1.0:1",
                "E4:0.7:1 G4:0.7:2 C5:0.9:5 B4:0.7:4 A4:0.8:3 G4:1.0:2",
                // Pre-Coro
                "F4:0.7:1 A4:0.8:2 C5:0.9:4 D5:0.9:5 C5:0.7:4 B4:0.8:3 G4:1.0:1",
                // Estribillo 1
                "C5:0.9:3 D5:0.8:4 E5:1.1:5 D5:0.7:4 C5:0.8:3 B4:0.9:2 A4:1.0:1",
                "F4:0.8:1 G4:0.7:2 A4:0.9:3 C5:0.9:5 B4:0.7:4 A4:0.7:3 G4:1.1:2",
                "E4:0.7:1 G4:0.7:2 C5:0.9:4 B4:0.7:3 A4:0.7:2 G4:0.9:1 C5:1.2:4",
                // Puente de piano solo
                "E5:0.8:5 D5:0.7:4 C5:0.8:3 A4:0.8:1 G4:0.7:1 A4:0.8:2 C5:0.9:4 B4:1.0:3",
                "A4:0.7:2 G4:0.7:1 F4:0.8:1 A4:0.8:3 G4:0.9:2 D5:1.1:5",
                // Estribillo Final + Outro
                "C5:0.9:3 D5:0.8:4 E5:1.1:5 D5:0.7:4 C5:0.8:3 B4:0.9:2 A4:1.0:1",
                "G4:0.8:2 F4:0.8:1 E4:0.8:1 D4:0.8:1 C4:1.6:1"
            )
        )
    )
}
