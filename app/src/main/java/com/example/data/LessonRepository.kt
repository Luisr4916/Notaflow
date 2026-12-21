package com.example.data

import com.example.model.CurriculumLevel
import com.example.model.LessonCategory
import com.example.model.LessonNote
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import com.example.model.PianoLesson

/**
 * Plan de aprendizaje estructurado de teclado "De Dummy a Pro" en 5 Niveles estilo Duolingo.
 * Incluye las 20 lecciones técnicas/musicales progresivas + 2 piezas clásicas hito (22 lecciones guiadas).
 */
object LessonRepository {

    val curriculumLevels: List<CurriculumLevel> = listOf(
        CurriculumLevel(
            number = 1,
            title = "Nivel 1: Primer contacto y mecánica base",
            objective = "Elimina la tensión física y oriéntate visualmente en el teclado sin dudar."
        ),
        CurriculumLevel(
            number = 2,
            title = "Nivel 2: Construcción de acordes y acompañamiento",
            objective = "Deja de tocar notas sueltas para acompañar canciones reales con fluidez."
        ),
        CurriculumLevel(
            number = 3,
            title = "Nivel 3: Armonía funcional y lectura fluida",
            objective = "Entiende la lógica detrás de la música y gana autonomía para sacar cualquier tema."
        ),
        CurriculumLevel(
            number = 4,
            title = "Nivel 4: Lenguaje musical e improvisación",
            objective = "Desarrolla tu propio criterio para crear arreglos, voicings y solos en tiempo real."
        ),
        CurriculumLevel(
            number = 5,
            title = "Nivel 5: Maestría técnica, sonido y producción",
            objective = "Prepárate para desempeñarte como un tecladista versátil en escenarios, bandas y estudio."
        )
    )

    private fun buildLesson(
        id: String,
        level: Int,
        title: String,
        subtitle: String,
        tip: String,
        category: LessonCategory = LessonCategory.EXERCISE,
        difficulty: Int = 1,
        bpm: Int = 88,
        spec: String
    ): PianoLesson {
        val tokens = spec.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val notes = mutableListOf<LessonNote>()
        var cursorBeat = 1.0f
        for (token in tokens) {
            val parts = token.split(":")
            val note = MusicalNote.fromName(parts[0])
            val dur = parts.getOrNull(1)?.toFloatOrNull() ?: 0.85f
            val finger = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 5) ?: 1
            notes += LessonNote(
                midiNote = note.midiNumber,
                startBeat = cursorBeat,
                durationBeats = dur,
                finger = finger
            )
            cursorBeat += (dur + 0.14f)
        }
        val minMidi = notes.minOf { it.midiNote }
        val maxMidi = notes.maxOf { it.midiNote }
        val startMidi = PianoLayoutMath.snapToWhiteKeyFloor((minMidi - 1).coerceAtLeast(MusicalNote.MIN_MIDI))
        val endMidi = PianoLayoutMath.snapToWhiteKeyCeil(
            maxOf(maxMidi + 1, startMidi + 12).coerceAtMost(MusicalNote.MAX_MIDI)
        )
        return PianoLesson(
            id = id,
            title = title,
            subtitle = subtitle,
            category = category,
            difficulty = difficulty.coerceIn(1, 3),
            bpm = bpm,
            visibleStartMidi = startMidi,
            visibleEndMidi = endMidi,
            notes = notes,
            levelNumber = level,
            lessonTip = tip
        )
    }

    val lessons: List<PianoLesson> = listOf(
        // =========================================================================
        // NIVEL 1: PRIMER CONTACTO Y MECÁNICA BASE
        // =========================================================================
        buildLesson(
            id = "lesson_middle_c",
            level = 1,
            title = "Ergonomía y digitación",
            subtitle = "Posición de Do Central (C4–G4) con dedos curvos 1 al 5",
            tip = "Siéntate a la altura correcta, relaja las muñecas y asigna 1 (pulgar) a 5 (meñique).",
            difficulty = 1,
            bpm = 82,
            spec = "C4:0.9:1 D4:0.9:2 E4:0.9:3 F4:0.9:4 G4:1.2:5 F4:0.9:4 E4:0.9:3 D4:0.9:2 C4:1.2:1 " +
                "C4:0.8:1 E4:0.8:3 G4:1.0:5 E4:0.8:3 C4:1.3:1"
        ),
        buildLesson(
            id = "lvl1_mapa_teclado",
            level = 1,
            title = "Mapa del teclado",
            subtitle = "Ubica C y F al instante usando grupos de 2 y 3 teclas negras",
            tip = "Do (C) siempre está a la izquierda del grupo de 2 negras; Fa (F), a la izquierda del de 3.",
            difficulty = 1,
            bpm = 84,
            spec = "C3:0.9:1 F3:0.9:4 C4:0.9:1 F4:0.9:4 C5:1.1:5 G4:0.9:3 D4:0.9:2 A4:0.9:4 E4:0.9:2 B4:0.9:5 " +
                "C4:0.8:1 F4:0.8:3 C5:0.8:5 F4:0.8:3 C4:1.3:1"
        ),
        buildLesson(
            id = "lvl1_independencia",
            level = 1,
            title = "Independencia inicial (Hanon)",
            subtitle = "Patrones de 5 dedos en posición fija con volumen uniforme",
            tip = "Inspirado en Hanon y Czerny: haz que cada dedo (especialmente 4 y 5) suene igual de parejo.",
            difficulty = 1,
            bpm = 90,
            spec = "C4:0.6:1 E4:0.6:2 F4:0.6:3 G4:0.6:4 A4:0.6:5 G4:0.6:4 F4:0.6:3 E4:0.6:2 " +
                "D4:0.6:1 F4:0.6:2 G4:0.6:3 A4:0.6:4 B4:0.6:5 A4:0.6:4 G4:0.6:3 F4:0.6:2 " +
                "E4:0.6:1 G4:0.6:2 A4:0.6:3 B4:0.6:4 C5:0.9:5 G4:0.7:3 E4:0.7:2 C4:1.2:1"
        ),
        buildLesson(
            id = "lesson_c_major_scale",
            level = 1,
            title = "El paso del pulgar",
            subtitle = "Escala de Do Mayor completa (C4–C5) cruzando por debajo",
            tip = "Cruza el pulgar (1) suavemente bajo el dedo 3 al subir y cruza el dedo 3 al bajar sin cortar el sonido.",
            difficulty = 2,
            bpm = 88,
            spec = "C4:0.8:1 D4:0.8:2 E4:0.8:3 F4:0.8:1 G4:0.8:2 A4:0.8:3 B4:0.8:4 C5:1.2:5 " +
                "B4:0.8:4 A4:0.8:3 G4:0.8:2 F4:0.8:1 E4:0.8:3 D4:0.8:2 C4:1.4:1"
        ),
        buildLesson(
            id = "lesson_ode_to_joy",
            level = 1,
            title = "Reto Nivel 1: Oda a la Alegría",
            subtitle = "L. van Beethoven • Aplica postura y digitación en una melodía real",
            tip = "Mantén los 5 dedos descansando sobre C4–G4 y conecta cada nota sin saltos bruscos.",
            category = LessonCategory.CLASSIC,
            difficulty = 1,
            bpm = 96,
            spec = "E4:0.8:3 E4:0.8:3 F4:0.8:4 G4:0.8:5 G4:0.8:5 F4:0.8:4 E4:0.8:3 D4:0.8:2 " +
                "C4:0.8:1 C4:0.8:1 D4:0.8:2 E4:0.8:3 E4:1.1:3 D4:0.5:2 D4:1.4:2 " +
                "E4:0.8:3 E4:0.8:3 F4:0.8:4 G4:0.8:5 G4:0.8:5 F4:0.8:4 E4:0.8:3 D4:0.8:2 " +
                "C4:0.8:1 C4:0.8:1 D4:0.8:2 E4:0.8:3 D4:1.1:2 C4:0.5:1 C4:1.5:1"
        ),

        // =========================================================================
        // NIVEL 2: CONSTRUCCIÓN DE ACORDES Y ACOMPAÑAMIENTO
        // =========================================================================
        buildLesson(
            id = "lvl2_triadas",
            level = 2,
            title = "Tríadas fundamentales",
            subtitle = "Acordes mayores, menores, disminuidos y aumentados",
            tip = "Mayor (4+3 semitonos), Menor (3+4), Disminuido (3+3) y Aumentado (4+4). Escucha el color de cada uno.",
            difficulty = 2,
            bpm = 86,
            spec = "C4:0.7:1 E4:0.7:3 G4:1.0:5 " + // C Mayor
                "D4:0.7:1 F4:0.7:3 A4:1.0:5 " +    // D Menor
                "E4:0.7:1 G4:0.7:3 B4:1.0:5 " +    // E Menor
                "F4:0.7:1 A4:0.7:3 C5:1.0:5 " +    // F Mayor
                "G4:0.7:1 B4:0.7:3 D5:1.0:5 " +    // G Mayor
                "B4:0.7:1 D5:0.7:3 F5:1.0:5 " +    // B Disminuido
                "C4:0.7:1 E4:0.7:3 G#4:1.1:5 " +   // C Aumentado
                "C4:0.7:1 E4:0.7:3 G4:1.3:5"
        ),
        buildLesson(
            id = "lvl2_inversiones",
            level = 2,
            title = "Inversiones de tríadas",
            subtitle = "Fundamental, 1ª y 2ª inversión para enlaces mínimos",
            tip = "Usar inversiones evita saltar por todo el teclado: enlaza C -> F (2ª inv) -> G (1ª inv) -> C.",
            difficulty = 2,
            bpm = 88,
            spec = "C4:0.7:1 E4:0.7:3 G4:0.9:5 " +   // C fundamental
                "E4:0.7:1 G4:0.7:2 C5:0.9:5 " +      // C 1a inversión
                "G4:0.7:1 C5:0.7:3 E5:1.0:5 " +      // C 2a inversión
                "C4:0.7:1 E4:0.7:3 G4:0.9:5 " +      // Enlace económico: C
                "C4:0.7:1 F4:0.7:3 A4:0.9:5 " +      // F en 2a inversión
                "B3:0.7:1 D4:0.7:2 G4:0.9:5 " +      // G en 1a inversión
                "C4:0.7:1 E4:0.7:3 G4:1.3:5"         // Vuelve a C
        ),
        buildLesson(
            id = "lvl2_dos_manos",
            level = 2,
            title = "Acompañamiento a dos manos",
            subtitle = "Bajo fundamental (MI) + acorde arpegiado (MD) en I–V–vi–IV",
            tip = "Marca el bajo en octava 3 con la mano izquierda y responde con el acorde en octava 4.",
            difficulty = 2,
            bpm = 90,
            spec = "C3:0.8:5 C4:0.6:1 E4:0.6:3 G4:0.8:5 " +
                "G2:0.8:5 B3:0.6:1 D4:0.6:2 G4:0.8:5 " +
                "A2:0.8:5 C4:0.6:1 E4:0.6:3 A4:0.8:5 " +
                "F2:0.8:5 C4:0.6:1 F4:0.6:3 A4:0.8:5 " +
                "C3:0.8:5 E4:0.6:2 G4:0.6:3 C5:1.3:5"
        ),
        buildLesson(
            id = "lvl2_pedal_sustain",
            level = 2,
            title = "Uso del pedal de sustain",
            subtitle = "Arpegios ligados cambiando el pedal justo tras cada acorde",
            tip = "Pisa el pedal al caer el bajo y suéltalo/vuelve a pisarlo (pedal sincopado) en cada cambio armónico.",
            difficulty = 2,
            bpm = 80,
            spec = "C3:0.7:5 G3:0.7:2 C4:0.7:1 E4:0.9:3 G4:1.0:5 " +
                "F3:0.7:5 C4:0.7:2 F4:0.7:1 A4:0.9:3 C5:1.0:5 " +
                "G3:0.7:5 D4:0.7:2 G4:0.7:1 B4:0.9:3 D5:1.0:5 " +
                "C3:0.7:5 G3:0.7:2 E4:0.8:3 C5:1.5:5"
        ),
        buildLesson(
            id = "lesson_spring_vivaldi",
            level = 2,
            title = "Reto Nivel 2: La Primavera",
            subtitle = "A. Vivaldi • Aplica saltos, tríadas y fraseo brillante",
            tip = "Articula con ligereza el motivo repetido de E4 y apoya la llegada al G4 con el dedo 5.",
            category = LessonCategory.CLASSIC,
            difficulty = 2,
            bpm = 100,
            spec = "C4:0.7:1 E4:0.7:3 E4:0.7:3 E4:0.7:3 D4:0.5:2 C4:0.5:1 G4:1.3:5 G4:0.5:5 F4:0.5:4 " +
                "E4:0.7:3 E4:0.7:3 E4:0.7:3 D4:0.5:2 C4:0.5:1 G4:1.2:5 F4:0.6:4 E4:0.6:3 F4:0.6:4 G4:0.8:5 " +
                "E4:0.8:3 D4:0.8:2 C4:1.5:1"
        ),

        // =========================================================================
        // NIVEL 3: ARMONÍA FUNCIONAL Y LECTURA FLUIDA
        // =========================================================================
        buildLesson(
            id = "lvl3_septimas",
            level = 3,
            title = "Acordes con séptima",
            subtitle = "Color sofisticado: maj7, m7 y dominante 7 en acción",
            tip = "Añadir la 7ª transforma cualquier acompañamiento: Cmaj7 (B), Dm7 (C), G7 (F) y Am7 (G).",
            difficulty = 2,
            bpm = 86,
            spec = "C4:0.6:1 E4:0.6:2 G4:0.6:4 B4:1.0:5 " +   // Cmaj7
                "D4:0.6:1 F4:0.6:2 A4:0.6:4 C5:1.0:5 " +      // Dm7
                "G3:0.6:1 B3:0.6:2 D4:0.6:3 F4:1.0:5 " +      // G7
                "A3:0.6:1 C4:0.6:2 E4:0.6:3 G4:1.0:5 " +      // Am7
                "F3:0.6:1 A3:0.6:2 C4:0.6:3 E4:1.0:5 " +      // Fmaj7
                "G3:0.6:1 B3:0.6:2 D4:0.6:3 F4:0.9:5 " +      // G7
                "C4:0.6:1 E4:0.6:2 G4:0.6:4 B4:1.4:5"         // Cmaj7
        ),
        buildLesson(
            id = "lvl3_circulo_quintas",
            level = 3,
            title = "Círculo de quintas y grados",
            subtitle = "Progresiones I–vi–IV–V–I en Do Mayor y transporte a Sol Mayor",
            tip = "Piensa por grados (I-vi-IV-V) y podrás transportar cualquier canción a otra tonalidad al instante.",
            difficulty = 2,
            bpm = 92,
            spec = // Do Mayor: I (C) - vi (Am) - IV (F) - V (G)
                "C4:0.6:1 E4:0.6:3 G4:0.7:5 A4:0.6:5 E4:0.6:3 C4:0.7:1 F4:0.6:2 A4:0.6:4 C5:0.7:5 G4:0.6:2 B4:0.6:4 D5:0.9:5 " +
                // Sol Mayor: I (G) - vi (Em) - IV (C) - V (D) - I (G)
                "G4:0.6:1 B4:0.6:3 D5:0.7:5 E4:0.6:1 G4:0.6:2 B4:0.7:4 C4:0.6:1 E4:0.6:3 G4:0.7:5 D4:0.6:1 F#4:0.6:3 A4:0.8:5 G4:1.3:2"
        ),
        buildLesson(
            id = "lvl3_lectura_integral",
            level = 3,
            title = "Lectura integral y cifrado",
            subtitle = "Clave de Fa + Clave de Sol y cifrado americano (Cm9, F13)",
            tip = "Lee el bajo en clave de Fa (C3–F3) y enlázalo con las tensiones del cifrado moderno arriba.",
            difficulty = 2,
            bpm = 88,
            spec = "C3:0.7:5 G3:0.7:2 D#4:0.7:1 G4:0.7:2 A#4:0.7:4 D5:1.0:5 " + // Cm9
                "F3:0.7:5 C4:0.7:2 D#4:0.7:1 A4:0.7:3 D5:1.0:5 " +               // F13
                "A#2:0.7:5 F3:0.7:2 A4:0.7:3 C5:0.7:4 D5:1.1:5 " +               // Bbmaj9
                "G3:0.7:5 F4:0.7:2 B4:0.7:4 D5:0.8:5 C5:1.3:5"
        ),
        buildLesson(
            id = "lvl3_ritmica_independencia",
            level = 3,
            title = "Rítmica e independencia avanzada",
            subtitle = "Bajo sincopado en mano izquierda y acentos a contratiempo",
            tip = "Cuenta '1-y-2-y-3-y-4-y': deja respirar el bajo sincopado mientras la melodía responde a contratiempo.",
            difficulty = 3,
            bpm = 96,
            spec = "C3:0.8:5 G3:0.5:2 E4:0.5:3 G4:0.8:5 C3:0.5:5 G3:0.8:2 A4:0.5:5 G4:0.6:4 E4:0.8:2 " +
                "F3:0.8:5 C4:0.5:2 A4:0.5:4 C5:0.8:5 G3:0.5:5 D4:0.8:2 B4:0.5:4 A4:0.6:3 G4:0.8:2 C4:1.3:1"
        ),

        // =========================================================================
        // NIVEL 4: LENGUAJE MUSICAL E IMPROVISACIÓN
        // =========================================================================
        buildLesson(
            id = "lvl4_escalas_impro",
            level = 4,
            title = "Escalas de improvisación",
            subtitle = "Pentatónica menor, escala de Blues (blue note) y modo Dórico",
            tip = "La nota azul (D#4 en La blues) crea tensión instantánea; resuélvela hacia E4 o D4.",
            difficulty = 2,
            bpm = 102,
            spec = // Escala de Blues de La (A-C-D-D#-E-G-A)
                "A4:0.5:1 C5:0.5:2 D5:0.5:3 D#5:0.5:4 E5:0.7:5 G5:0.5:5 A5:0.9:5 " +
                "G5:0.5:4 E5:0.5:3 D#5:0.5:3 D5:0.5:2 C5:0.6:1 A4:0.8:1 " +
                // Fraseo Dórico de Re (D-E-F-G-A-B-C-D)
                "D4:0.5:1 F4:0.5:2 A4:0.5:3 B4:0.6:4 C5:0.6:5 A4:0.5:3 G4:0.5:2 F4:0.6:1 D4:1.2:1"
        ),
        buildLesson(
            id = "lvl4_voicings_modernos",
            level = 4,
            title = "Voicings modernos y tensiones",
            subtitle = "Rootless voicings (sin fundamental) con 9ª, 11ª y 13ª",
            tip = "Cuando tocas con bajista omite la raíz y construye sobre 3ª-5ª-7ª-9ª (Dm9 -> G13 -> Cmaj9).",
            difficulty = 3,
            bpm = 90,
            spec = "F4:0.6:1 A4:0.6:2 C5:0.6:4 E5:1.0:5 " +   // Dm9 rootless (3-5-7-9)
                "F4:0.6:1 A4:0.6:2 B4:0.6:3 E5:1.0:5 " +      // G13 rootless (7-9-3-13)
                "E4:0.6:1 G4:0.6:2 B4:0.6:4 D5:1.1:5 " +      // Cmaj9 rootless (3-5-7-9)
                "D4:0.6:1 G4:0.6:2 B4:0.6:4 E5:1.0:5 " +      // C6/9 color abierto
                "E4:0.6:1 A4:0.6:3 B4:0.6:4 D5:1.4:5"
        ),
        buildLesson(
            id = "lvl4_repertorio_estilistico",
            level = 4,
            title = "Repertorio estilístico",
            subtitle = "Tumbado latino, comping Jazz II–V–I y paso cromático Gospel",
            tip = "Siente el empuje rítmico del montuno latino y los enlaces cromáticos suaves del gospel.",
            difficulty = 3,
            bpm = 108,
            spec = // Tumbado / Montuno latino en Am - G - F - E7
                "A4:0.45:1 C5:0.45:2 E5:0.45:4 A5:0.6:5 E5:0.45:3 C5:0.45:2 " +
                "G4:0.45:1 B4:0.45:2 D5:0.45:4 G5:0.6:5 D5:0.45:3 B4:0.45:2 " +
                // Paso cromático Gospel hacia C
                "F4:0.5:1 F#4:0.5:2 G4:0.5:3 G#4:0.5:4 A4:0.7:5 G4:0.5:4 E4:0.5:2 D4:0.5:1 C4:1.3:1"
        ),
        buildLesson(
            id = "lvl4_control_dinamico",
            level = 4,
            title = "Control dinámico y articulación",
            subtitle = "De pianissimo a fortissimo alternando staccato y legato",
            tip = "Controla la velocidad con que bajas cada tecla: suave en el inicio, creciendo hacia el clímax C5–G5.",
            difficulty = 2,
            bpm = 86,
            spec = "C4:0.4:1 E4:0.4:2 G4:0.4:4 C5:0.9:5 B4:0.9:4 A4:0.9:3 G4:1.1:2 " +
                "F4:0.4:1 A4:0.4:2 C5:0.4:4 F5:0.9:5 E5:0.9:4 D5:0.9:3 C5:1.1:2 " +
                "G4:0.5:1 B4:0.5:2 D5:0.6:4 G5:1.2:5 F5:0.8:4 D5:0.8:2 C5:1.5:1"
        ),

        // =========================================================================
        // NIVEL 5: MAESTRÍA TÉCNICA, SONIDO Y PRODUCCIÓN
        // =========================================================================
        buildLesson(
            id = "lvl5_polirritmia_velocidad",
            level = 5,
            title = "Polirritmia y velocidad",
            subtitle = "Arpegios extendidos rápidos y fraseo de tresillos con relajación",
            tip = "Mantén el antebrazo suelto y rota la muñeca ligeramente para volar por el teclado sin fatiga.",
            difficulty = 3,
            bpm = 122,
            spec = "C4:0.38:1 E4:0.38:2 G4:0.38:3 C5:0.38:1 E5:0.38:2 G5:0.38:4 C6:0.7:5 " +
                "G5:0.38:4 E5:0.38:2 C5:0.38:1 G4:0.38:3 E4:0.38:2 C4:0.5:1 " +
                "D4:0.38:1 F4:0.38:2 A4:0.38:3 D5:0.38:1 F5:0.38:2 A5:0.5:4 G5:0.38:3 F5:0.38:2 D5:0.38:1 " +
                "G4:0.38:1 B4:0.38:2 D5:0.38:3 G5:0.6:5 C5:1.1:3"
        ),
        buildLesson(
            id = "lvl5_rearmonizacion",
            level = 5,
            title = "Rearmonización avanzada",
            subtitle = "Sustitución tritonal (Db7 -> Cmaj7) e intercambio modal (Fm6)",
            tip = "Reemplaza G7 por Db7 (comparten tritono B–F) y usa Fm6 prestado de Do menor para un cierre épico.",
            difficulty = 3,
            bpm = 88,
            spec = "D4:0.6:1 F4:0.6:2 A4:0.6:3 C5:0.9:5 " +    // Dm7
                "C#4:0.6:1 F4:0.6:2 G#4:0.6:3 B4:0.9:5 " +    // Db7 (Sustitución tritonal de G7)
                "C4:0.6:1 E4:0.6:2 G4:0.6:3 B4:1.0:5 " +      // Cmaj7
                "F4:0.6:1 G#4:0.6:2 C5:0.6:4 D5:1.0:5 " +     // Fm6 (Intercambio modal)
                "E4:0.6:1 G4:0.6:2 B4:0.6:4 D5:1.0:5 " +      // Em7 / Cmaj9
                "C4:0.7:1 G4:0.7:3 B4:0.7:4 E5:1.4:5"
        ),
        buildLesson(
            id = "lvl5_diseno_sonoro",
            level = 5,
            title = "Diseño sonoro y síntesis",
            subtitle = "Patrón de Split (bajo synth C2–G2 + lead melódico C5–G5)",
            tip = "En vivo divide tu teclado (Split): mano izquierda dispara el bajo analógico y derecha el lead.",
            difficulty = 3,
            bpm = 114,
            spec = "C3:0.5:5 G3:0.5:1 C5:0.5:1 D#5:0.5:2 F5:0.6:3 G5:0.8:5 " +
                "G#2:0.5:5 D#3:0.5:1 G5:0.5:5 F5:0.5:4 D#5:0.5:3 C5:0.8:1 " +
                "A#2:0.5:5 F3:0.5:1 D5:0.5:2 F5:0.5:4 A#5:0.8:5 G5:0.5:4 F5:0.5:3 " +
                "C3:0.6:5 G3:0.5:1 C5:0.5:1 G5:0.6:4 C6:1.3:5"
        ),
        buildLesson(
            id = "lvl5_midi_directo",
            level = 5,
            title = "Entorno MIDI y directo",
            subtitle = "Cambios de registro sin cortes y cierre escénico completo",
            tip = "Practica transiciones limpias entre piano, pad y lead manteniendo el pulso firme en vivo.",
            difficulty = 3,
            bpm = 116,
            spec = "C3:0.5:5 G3:0.5:2 C4:0.5:1 E4:0.5:2 G4:0.6:4 C5:0.7:5 " +
                "A2:0.5:5 E3:0.5:2 A3:0.5:1 C4:0.5:2 E4:0.6:3 A4:0.7:5 " +
                "F2:0.5:5 C3:0.5:2 F4:0.5:1 A4:0.5:2 C5:0.6:4 F5:0.7:5 " +
                "G2:0.5:5 D3:0.5:2 G4:0.5:1 B4:0.5:2 D5:0.6:4 G5:0.8:5 " +
                "C5:0.5:1 E5:0.5:2 G5:0.5:3 C6:1.5:5"
        )
    )

    fun lessonsForLevel(levelNumber: Int): List<PianoLesson> {
        return lessons.filter { it.levelNumber == levelNumber }
    }

    fun getLessonById(id: String, extraImported: List<PianoLesson> = emptyList()): PianoLesson {
        return lessons.firstOrNull { it.id == id }
            ?: extraImported.firstOrNull { it.id == id }
            ?: PracticeCatalogRepository.findById(id)
            ?: lessons.first()
    }

    fun getNextLesson(currentLessonId: String, extraImported: List<PianoLesson> = emptyList()): PianoLesson {
        val coreIndex = lessons.indexOfFirst { it.id == currentLessonId }
        if (coreIndex >= 0) {
            return if (coreIndex + 1 < lessons.size) lessons[coreIndex + 1] else lessons.first()
        }
        val combinedCatalog = extraImported + PracticeCatalogRepository.songs
        val catIndex = combinedCatalog.indexOfFirst { it.id == currentLessonId }
        if (catIndex >= 0) {
            return if (catIndex + 1 < combinedCatalog.size) combinedCatalog[catIndex + 1] else combinedCatalog.first()
        }
        return lessons.first()
    }
}
