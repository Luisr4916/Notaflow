package com.example.model

import java.util.UUID
import kotlin.math.roundToInt

enum class TranscriptionMode {
    LIVE,
    FILE
}

enum class TranscriptionVisualTab {
    PIANO_ROLL,
    GRAND_STAFF
}

enum class InputLevelStatus {
    IDLE,
    TOO_QUIET,
    GOOD,
    CLIPPING
}

data class InputLevelMeter(
    val rmsDb: Float = -60f,
    val peakDb: Float = -60f,
    val normalizedLevel: Float = 0f,
    val status: InputLevelStatus = InputLevelStatus.IDLE
)

enum class SuggestedHand(val shortLabel: String, val fullLabel: String) {
    LEFT("Izq", "Mano izquierda"),
    RIGHT("Der", "Mano derecha")
}

/**
 * Nota musical transcrita sobre el rango completo de un piano de 88 teclas: A0 (MIDI 21) a C8 (MIDI 108).
 */
data class TranscribedNote(
    val id: String = UUID.randomUUID().toString(),
    val midi: Int,
    val startSec: Float,
    val durationSec: Float,
    val velocity: Float
) {
    val endSec: Float get() = startSec + durationSec
    val spanishName: String get() = Piano88Theory.toSpanishName(midi)
    val americanName: String get() = Piano88Theory.toAmericanName(midi)
    val isBlackKey: Boolean get() = Piano88Theory.isBlackKey(midi)
    val suggestedHand: SuggestedHand
        get() = if (midi < 60) SuggestedHand.LEFT else SuggestedHand.RIGHT
}

enum class TranscriptionEngineType(
    val displayName: String,
    val badgeLabel: String
) {
    BASIC_PITCH(
        displayName = "Basic Pitch (recomendado)",
        badgeLabel = "Basic Pitch · ONNX"
    ),
    DSP_EXPERIMENTAL(
        displayName = "DSP experimental (menor precisión)",
        badgeLabel = "DSP experimental · menor precisión"
    )
}

data class TranscriptionSettings(
    /** Motor de transcripción seleccionado. Predeterminado: Basic Pitch oficial. */
    val engineType: TranscriptionEngineType = TranscriptionEngineType.BASIC_PITCH,
    /** Sensibilidad de detección: 0.15 (estricta) a 0.90 (alta). */
    val sensitivity: Float = 0.55f,
    /** Duración mínima para evitar notas fantasma (por defecto 120 ms). */
    val minDurationMs: Int = 120,
    /** Suprime armónicos fantasma una octava arriba (+12 st) de una nota fuerte simultánea. */
    val suppressOctaveHarmonics: Boolean = true,
    /** Tempo de referencia para cuantizar partitura en 4/4 y exportar MIDI/MusicXML. */
    val bpm: Int = 100,
    /** URL opcional de servidor Demucs propio para separación de voces en modo archivo. */
    val demucsServerUrl: String = ""
)

data class TranscriptionSession(
    val title: String = "Transcripción en vivo",
    val sourceLabel: String = "Micrófono",
    val notes: List<TranscribedNote> = emptyList(),
    val totalDurationSec: Float = 0f,
    val settings: TranscriptionSettings = TranscriptionSettings(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class AudioFileMetadata(
    val uriString: String,
    val displayName: String,
    val durationSec: Float,
    val sampleRate: Int,
    val channelCount: Int,
    val mimeType: String
)

/**
 * Teoría y utilidades de notación para las 88 teclas completas del piano (MIDI 21 = La0 .. MIDI 108 = Do8).
 */
object Piano88Theory {
    const val MIN_MIDI = 21   // A0 / La0
    const val MAX_MIDI = 108  // C8 / Do8
    const val KEY_COUNT = 88

    private val SPANISH_PITCH_CLASSES = arrayOf(
        "Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"
    )
    private val AMERICAN_PITCH_CLASSES = arrayOf(
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    )
    private val BLACK_SEMITONES = setOf(1, 3, 6, 8, 10)

    // Posición diatónica (0=Do, 1=Re, 2=Mi, 3=Fa, 4=Sol, 5=La, 6=Si) para pentagrama y MusicXML
    private val DIATONIC_STEP_INDEX = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
    private val XML_STEP_NAMES = arrayOf("C", "C", "D", "D", "E", "F", "F", "G", "G", "A", "A", "B")
    private val XML_ALTERS = intArrayOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0)

    fun isBlackKey(midi: Int): Boolean {
        val semitone = ((midi % 12) + 12) % 12
        return semitone in BLACK_SEMITONES
    }

    fun toSpanishName(midi: Int): String {
        val clamped = midi.coerceIn(MIN_MIDI, MAX_MIDI)
        val semitone = ((clamped % 12) + 12) % 12
        val octave = (clamped / 12) - 1
        return "${SPANISH_PITCH_CLASSES[semitone]}$octave"
    }

    fun toAmericanName(midi: Int): String {
        val clamped = midi.coerceIn(MIN_MIDI, MAX_MIDI)
        val semitone = ((clamped % 12) + 12) % 12
        val octave = (clamped / 12) - 1
        return "${AMERICAN_PITCH_CLASSES[semitone]}$octave"
    }

    /**
     * Índice diatónico absoluto (C0 = 0, D0 = 1, ..., C4 = 28, E4 = 30, G4 = 32, etc.).
     * Útil para posicionar cabezas de nota exactamente en líneas y espacios del pentagrama.
     */
    fun diatonicPosition(midi: Int): Int {
        val clamped = midi.coerceIn(MIN_MIDI, MAX_MIDI)
        val semitone = ((clamped % 12) + 12) % 12
        val octave = (clamped / 12) - 1
        return octave * 7 + DIATONIC_STEP_INDEX[semitone]
    }

    fun xmlStep(midi: Int): String {
        val semitone = ((midi.coerceIn(MIN_MIDI, MAX_MIDI) % 12) + 12) % 12
        return XML_STEP_NAMES[semitone]
    }

    fun xmlAlter(midi: Int): Int {
        val semitone = ((midi.coerceIn(MIN_MIDI, MAX_MIDI) % 12) + 12) % 12
        return XML_ALTERS[semitone]
    }

    fun octaveOf(midi: Int): Int = (midi.coerceIn(MIN_MIDI, MAX_MIDI) / 12) - 1

    /**
     * Convierte una sesión transcrita en una [PianoLesson] jugable en el Modo Espera de NotaFlow.
     * Si alguna nota está fuera de C2..C6, se octava suavemente para que sea tocable en pantalla.
     */
    fun toPlayableLesson(session: TranscriptionSession): PianoLesson? {
        val sorted = session.notes.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
        if (sorted.isEmpty()) return null

        val bpm = session.settings.bpm.coerceIn(40, 220)
        val beatsPerSec = bpm / 60f
        val baseStart = sorted.first().startSec

        // Para Modo Espera monofónico/secuencial agrupamos ataques muy cercanos en orden melódico
        val lessonNotes = mutableListOf<LessonNote>()
        var lastMidi = 60
        for (note in sorted) {
            var playableMidi = note.midi
            while (playableMidi < MusicalNote.MIN_MIDI) playableMidi += 12
            while (playableMidi > MusicalNote.MAX_MIDI) playableMidi -= 12

            val startBeat = (((note.startSec - baseStart) * beatsPerSec) * 4f).roundToInt() / 4f
            val durBeats = ((note.durationSec * beatsPerSec).coerceIn(0.25f, 4f) * 4f).roundToInt() / 4f
            val finger = suggestFinger(playableMidi, lastMidi)
            lastMidi = playableMidi

            lessonNotes.add(
                LessonNote(
                    midiNote = playableMidi,
                    startBeat = startBeat.coerceAtLeast(0f),
                    durationBeats = durBeats.coerceAtLeast(0.25f),
                    finger = finger
                )
            )
        }

        val minMidi = lessonNotes.minOf { it.midiNote }
        val maxMidi = lessonNotes.maxOf { it.midiNote }
        val visStart = PianoLayoutMath.snapToWhiteKeyFloor((minMidi - 2).coerceIn(MusicalNote.MIN_MIDI, 72))
        val visEnd = PianoLayoutMath.snapToWhiteKeyCeil((maxMidi + 2).coerceIn(visStart + 12, MusicalNote.MAX_MIDI))

        val safeTitle = session.title.trim().ifBlank { "Transcripción de Piano" }
        return PianoLesson(
            id = "transcribed_${System.currentTimeMillis()}",
            title = safeTitle,
            subtitle = "${lessonNotes.size} notas · Transcrita (${session.sourceLabel})",
            category = LessonCategory.CATALOG,
            difficulty = when {
                lessonNotes.size > 80 -> 3
                lessonNotes.size > 30 -> 2
                else -> 1
            },
            bpm = bpm,
            visibleStartMidi = visStart,
            visibleEndMidi = visEnd,
            notes = lessonNotes,
            artist = "Transcriptor NotaFlow",
            catalogGenre = CatalogGenre.IMPORTED,
            levelNumber = 0,
            lessonTip = "Creada con el Transcriptor de NotaFlow. Practica primero a un tempo cómodo.",
            isFullArrangement = lessonNotes.size >= 40,
            isImported = true,
            sourceFormat = "Transcriptor"
        )
    }

    private fun suggestFinger(midi: Int, prevMidi: Int): Int {
        val diff = midi - prevMidi
        return when {
            midi < 60 -> when {
                diff <= -5 -> 5
                diff <= -2 -> 4
                diff == 0 -> 3
                diff <= 3 -> 2
                else -> 1
            }
            else -> when {
                diff <= -4 -> 1
                diff <= -1 -> 2
                diff == 0 -> 3
                diff <= 3 -> 4
                else -> 5
            }
        }
    }
}
