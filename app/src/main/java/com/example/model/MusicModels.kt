package com.example.model

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Representa una nota musical en notación científica americana dentro del rango C2 (MIDI 36) a C6 (MIDI 84).
 */
data class MusicalNote(
    val midiNumber: Int,
    val pitchClass: String,
    val octave: Int,
    val frequencyHz: Float,
    val isBlackKey: Boolean
) {
    val label: String get() = "$pitchClass$octave"

    companion object {
        const val MIN_MIDI = 36 // C2 (65.41 Hz)
        const val MAX_MIDI = 84 // C6 (1046.50 Hz)

        private val NOTE_NAMES = arrayOf(
            "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
        )

        private val BLACK_KEY_INDICES = setOf(1, 3, 6, 8, 10)

        val ALL_SUPPORTED_NOTES: List<MusicalNote> = (MIN_MIDI..MAX_MIDI).map { midi ->
            fromMidi(midi)
        }

        fun frequencyForMidi(midiNumber: Int): Float {
            return (440.0 * 2.0.pow((midiNumber - 69) / 12.0)).toFloat()
        }

        fun fromMidi(midiNumber: Int): MusicalNote {
            val clamped = midiNumber.coerceIn(MIN_MIDI, MAX_MIDI)
            val semitone = ((clamped % 12) + 12) % 12
            val octave = (clamped / 12) - 1
            return MusicalNote(
                midiNumber = clamped,
                pitchClass = NOTE_NAMES[semitone],
                octave = octave,
                frequencyHz = frequencyForMidi(clamped),
                isBlackKey = semitone in BLACK_KEY_INDICES
            )
        }

        fun fromName(scientificName: String): MusicalNote {
            val trimmed = scientificName.trim().uppercase()
            val octaveChar = trimmed.last()
            val octave = octaveChar.digitToInt()
            val pitchClassRaw = trimmed.dropLast(1)
            val pitchClass = when (pitchClassRaw) {
                "DB" -> "C#"
                "EB" -> "D#"
                "GB" -> "F#"
                "AB" -> "G#"
                "BB" -> "A#"
                else -> pitchClassRaw
            }
            val semitone = NOTE_NAMES.indexOf(pitchClass)
            require(semitone >= 0) { "Nota musical desconocida: $scientificName" }
            val midi = (octave + 1) * 12 + semitone
            return fromMidi(midi)
        }

        /**
         * Convierte una frecuencia en Hz a la nota musical más cercana en el rango C2..C6,
         * devolviendo la nota y el desvío en cents (entre -50 y +50).
         */
        fun fromFrequency(frequencyHz: Float): Pair<MusicalNote, Float>? {
            if (frequencyHz <= 0f || frequencyHz.isNaN() || frequencyHz.isInfinite()) return null
            val exactMidi = 69.0 + 12.0 * (ln(frequencyHz / 440.0) / ln(2.0))
            val nearestMidi = exactMidi.roundToInt()
            if (nearestMidi !in MIN_MIDI..MAX_MIDI) return null
            val centsOffset = ((exactMidi - nearestMidi) * 100.0).toFloat()
            if (abs(centsOffset) > 50f) return null
            return fromMidi(nearestMidi) to centsOffset
        }
    }
}

enum class NoteInputOrigin {
    MICROPHONE,
    TOUCH,
    MIDI
}

/**
 * Evento de nota detectada por cualquier fuente que implemente [com.example.audio.NoteInputSource].
 * [eventId] garantiza que dos pulsaciones consecutivas de la misma nota (ej. E4 -> E4)
 * se distingan como ataques independientes.
 */
data class DetectedNote(
    val note: MusicalNote,
    val frequencyHz: Float,
    val centsOffset: Float = 0f,
    val rmsAmplitude: Float = 0f,
    val confidence: Float = 1f,
    val origin: NoteInputOrigin = NoteInputOrigin.MICROPHONE,
    val timestampMs: Long = System.currentTimeMillis(),
    val eventId: Long = 0L
)

enum class LessonCategory {
    EXERCISE,
    CLASSIC,
    CATALOG
}

enum class CatalogGenre(val labelEs: String) {
    IMPORTED("Mis Partituras"),
    MAGO_DE_OZ("Mägo de Oz"),
    CLASSICAL_VIRTUOSO("Clásica y Virtuosos"),
    JAZZ("Jazz Piano"),
    ELTON_JOHN("Elton John"),
    ABBA("ABBA"),
    QUEEN("Queen"),
    POPULAR_KEYS("Éxitos de Teclado")
}

data class CurriculumLevel(
    val number: Int,
    val title: String,
    val objective: String
)

data class LessonNote(
    val midiNote: Int,
    val startBeat: Float,
    val durationBeats: Float,
    val finger: Int
) {
    val note: MusicalNote get() = MusicalNote.fromMidi(midiNote)
}

data class PianoLesson(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: LessonCategory,
    val difficulty: Int,
    val bpm: Int,
    val visibleStartMidi: Int,
    val visibleEndMidi: Int,
    val notes: List<LessonNote>,
    val artist: String = "",
    val catalogGenre: CatalogGenre? = null,
    val levelNumber: Int = 1,
    val lessonTip: String = "",
    val isFullArrangement: Boolean = false,
    val isImported: Boolean = false,
    val sourceFormat: String? = null
) {
    val totalBeats: Float
        get() = notes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 0f
}

/**
 * Geometría compartida normalizada [0f..1f] para sincronizar con precisión exacta de píxeles
 * las columnas de notas que caen (PianoRollCanvas) con las teclas del teclado inferior (PianoKeyboardView).
 */
data class KeyColumnGeometry(
    val note: MusicalNote,
    val leftFraction: Float,
    val widthFraction: Float
)

object PianoLayoutMath {

    /**
     * Calcula la posición horizontal normalizada (0f..1f) de cada tecla blanca y negra
     * dentro de la ventana visible [startMidi..endMidi].
     * Garantiza que el inicio y fin sean teclas blancas para bordes limpios.
     */
    fun computeColumns(startMidi: Int, endMidi: Int): List<KeyColumnGeometry> {
        val safeStart = snapToWhiteKeyFloor(startMidi.coerceIn(MusicalNote.MIN_MIDI, MusicalNote.MAX_MIDI))
        val safeEnd = snapToWhiteKeyCeil(endMidi.coerceIn(safeStart, MusicalNote.MAX_MIDI))
        val rangeNotes = (safeStart..safeEnd).map { MusicalNote.fromMidi(it) }
        val whiteNotes = rangeNotes.filter { !it.isBlackKey }
        if (whiteNotes.isEmpty()) return emptyList()

        val whiteWidth = 1f / whiteNotes.size.toFloat()
        val blackWidth = whiteWidth * 0.62f

        val whiteIndexByMidi = mutableMapOf<Int, Int>()
        whiteNotes.forEachIndexed { index, note ->
            whiteIndexByMidi[note.midiNumber] = index
        }

        return rangeNotes.map { note ->
            if (!note.isBlackKey) {
                val idx = whiteIndexByMidi.getValue(note.midiNumber)
                KeyColumnGeometry(
                    note = note,
                    leftFraction = idx * whiteWidth,
                    widthFraction = whiteWidth
                )
            } else {
                val prevWhiteIdx = whiteIndexByMidi[note.midiNumber - 1] ?: 0
                val boundaryX = (prevWhiteIdx + 1) * whiteWidth
                val offsetBias = when (note.pitchClass) {
                    "C#", "F#" -> -0.04f * whiteWidth
                    "D#", "A#" -> 0.04f * whiteWidth
                    else -> 0f
                }
                val left = (boundaryX - (blackWidth / 2f) + offsetBias).coerceIn(0f, 1f - blackWidth)
                KeyColumnGeometry(
                    note = note,
                    leftFraction = left,
                    widthFraction = blackWidth
                )
            }
        }
    }

    fun snapToWhiteKeyFloor(midi: Int): Int {
        var current = midi.coerceIn(MusicalNote.MIN_MIDI, MusicalNote.MAX_MIDI)
        while (current > MusicalNote.MIN_MIDI && MusicalNote.fromMidi(current).isBlackKey) {
            current--
        }
        return current
    }

    fun snapToWhiteKeyCeil(midi: Int): Int {
        var current = midi.coerceIn(MusicalNote.MIN_MIDI, MusicalNote.MAX_MIDI)
        while (current < MusicalNote.MAX_MIDI && MusicalNote.fromMidi(current).isBlackKey) {
            current++
        }
        return current
    }
}
