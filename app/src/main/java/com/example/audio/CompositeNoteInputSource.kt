package com.example.audio

import com.example.model.DetectedNote
import com.example.model.MusicalNote
import com.example.model.NoteInputOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Fuente compuesta que implementa [NoteInputSource] unificando el micrófono real
 * ([MicrophonePitchDetector]) y el teclado táctil en pantalla (con [PianoSynthesizer]).
 * Mantiene completamente desacoplado el ViewModel para futuras fuentes USB-MIDI.
 */
class CompositeNoteInputSource(
    private val microphoneSource: MicrophonePitchDetector = MicrophonePitchDetector(),
    private val synthesizer: PianoSynthesizer = PianoSynthesizer()
) : NoteInputSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val touchEventCounter = AtomicLong(1_000_000L)

    private val _detectedNote = MutableStateFlow<DetectedNote?>(null)
    override val detectedNote: StateFlow<DetectedNote?> = _detectedNote.asStateFlow()

    override val currentRms: StateFlow<Float> = microphoneSource.currentRms
    override val isListening: StateFlow<Boolean> = microphoneSource.isListening

    @Volatile
    private var microphoneEnabled: Boolean = true

    init {
        scope.launch {
            microphoneSource.detectedNote.collect { micNote ->
                if (microphoneEnabled && micNote != null) {
                    _detectedNote.value = micNote
                } else if (microphoneEnabled && micNote == null &&
                    _detectedNote.value?.origin == NoteInputOrigin.MICROPHONE
                ) {
                    _detectedNote.value = null
                }
            }
        }
    }

    fun setMicrophoneEnabled(enabled: Boolean) {
        microphoneEnabled = enabled
        if (enabled) {
            microphoneSource.start()
        } else {
            microphoneSource.stop()
        }
    }

    fun setSynthesizerEnabled(enabled: Boolean) {
        synthesizer.enabled = enabled
    }

    fun updateNoiseGateRms(rmsThreshold: Float) {
        microphoneSource.updateNoiseGateRms(rmsThreshold)
    }

    fun updateStabilityFrames(frames: Int) {
        microphoneSource.updateStabilityFrames(frames)
    }

    /**
     * Emite una nota pulsada desde el teclado táctil en pantalla, reproduce su tono
     * en el sintetizador y aplica una breve supresión de eco al micrófono.
     */
    fun triggerTouchNote(note: MusicalNote) {
        if (synthesizer.enabled) {
            microphoneSource.suppressEchoFor(380L)
            synthesizer.playNote(note)
        }
        val eventId = touchEventCounter.getAndIncrement()
        _detectedNote.value = DetectedNote(
            note = note,
            frequencyHz = note.frequencyHz,
            centsOffset = 0f,
            rmsAmplitude = 0.5f,
            confidence = 1f,
            origin = NoteInputOrigin.TOUCH,
            timestampMs = System.currentTimeMillis(),
            eventId = eventId
        )
        scope.launch {
            delay(450L)
            if (_detectedNote.value?.eventId == eventId) {
                _detectedNote.value = null
            }
        }
    }

    override fun start() {
        if (microphoneEnabled) {
            microphoneSource.start()
        }
    }

    override fun stop() {
        microphoneSource.stop()
    }

    override fun release() {
        microphoneSource.release()
        synthesizer.release()
        scope.cancel()
    }
}
