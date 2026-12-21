package com.example.audio

import com.example.model.TranscribedNote
import com.example.model.TranscriptionEngineType
import com.example.model.TranscriptionSettings

/**
 * Interfaz común para los motores de transcripción polifónica de piano (mono 22,050 Hz, 88 teclas A0..C8).
 *
 * Implementaciones:
 * - [BasicPitchEngine]: modelo neuronal oficial de Spotify Basic Pitch (ICASSP 2022, `basic_pitch_nmp.onnx`)
 *   sobre ONNX Runtime con post-proceso oficial (onsets, frames, contours, melodia trick).
 * - [DspFallbackEngine]: motor DSP FFT/armónico en Kotlin puro, etiquetado explícitamente como
 *   "DSP experimental (menor precisión)".
 */
interface TranscriptionEngine {
    val engineType: TranscriptionEngineType
    val displayName: String
    val isLoaded: Boolean
    val loadError: String?

    /** Inicializa el modelo/motor si aún no está listo. Nunca realiza cambios silenciosos a otro motor. */
    fun ensureLoaded(): Result<Unit>

    /** Transcribe una ventana de audio mono a 22,050 Hz ubicada en [windowOffsetSec]. */
    fun transcribeWindow(
        pcm22kMono: FloatArray,
        windowOffsetSec: Float,
        settings: TranscriptionSettings,
        validLength: Int = pcm22kMono.size
    ): List<TranscribedNote>

    /** Transcribe un buffer completo de audio mono a 22,050 Hz (Modo Archivo). */
    fun transcribeFullBuffer(
        pcm22kMono: FloatArray,
        settings: TranscriptionSettings,
        onProgress: (Float) -> Unit = {}
    ): List<TranscribedNote>

    /** Deduplica y fusiona notas provenientes de ventanas traslapadas en Modo En Vivo. */
    fun mergeAndDeduplicate(
        existing: List<TranscribedNote>,
        incoming: List<TranscribedNote>,
        settings: TranscriptionSettings
    ): List<TranscribedNote>

    /** Post-proceso de cierre al detener una grabación en vivo (limita al tiempo final y limpia fantasmas). */
    fun finalizeLiveSession(
        notes: List<TranscribedNote>,
        totalElapsedSec: Float,
        settings: TranscriptionSettings
    ): List<TranscribedNote>

    fun close()
}

/**
 * Implementación de respaldo basada en DSP FFT armónico puro en Kotlin.
 * Se etiqueta explícitamente en la interfaz como "DSP experimental (menor precisión)".
 */
class DspFallbackEngine(
    private val delegate: PolyphonicPianoTranscriber = PolyphonicPianoTranscriber()
) : TranscriptionEngine {

    override val engineType: TranscriptionEngineType = TranscriptionEngineType.DSP_EXPERIMENTAL
    override val displayName: String = TranscriptionEngineType.DSP_EXPERIMENTAL.displayName
    override val isLoaded: Boolean = true
    override val loadError: String? = null

    override fun ensureLoaded(): Result<Unit> = Result.success(Unit)

    override fun transcribeWindow(
        pcm22kMono: FloatArray,
        windowOffsetSec: Float,
        settings: TranscriptionSettings,
        validLength: Int
    ): List<TranscribedNote> = delegate.transcribeWindow(
        pcm22kMono = pcm22kMono,
        windowOffsetSec = windowOffsetSec,
        settings = settings,
        validLength = validLength
    )

    override fun transcribeFullBuffer(
        pcm22kMono: FloatArray,
        settings: TranscriptionSettings,
        onProgress: (Float) -> Unit
    ): List<TranscribedNote> = delegate.transcribeFullBuffer(
        pcm22kMono = pcm22kMono,
        settings = settings,
        onProgress = onProgress
    )

    override fun mergeAndDeduplicate(
        existing: List<TranscribedNote>,
        incoming: List<TranscribedNote>,
        settings: TranscriptionSettings
    ): List<TranscribedNote> = delegate.mergeAndDeduplicate(
        existing = existing,
        incoming = incoming,
        settings = settings
    )

    override fun finalizeLiveSession(
        notes: List<TranscribedNote>,
        totalElapsedSec: Float,
        settings: TranscriptionSettings
    ): List<TranscribedNote> {
        val minDurSec = (settings.minDurationMs.coerceIn(50, 500)) / 1000f
        val clamped = notes.mapNotNull { n ->
            val end = n.endSec.coerceAtMost(totalElapsedSec.coerceAtLeast(n.startSec + minDurSec))
            val dur = end - n.startSec
            if (dur >= minDurSec) n.copy(durationSec = dur) else null
        }
        return delegate.mergeAndDeduplicate(clamped, emptyList(), settings)
    }

    override fun close() {
        // Sin recursos nativos por liberar
    }
}
