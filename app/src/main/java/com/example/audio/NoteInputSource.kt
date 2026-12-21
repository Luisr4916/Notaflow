package com.example.audio

import com.example.model.DetectedNote
import kotlinx.coroutines.flow.StateFlow

/**
 * Contrato desacoplado de entrada de notas musicales.
 * Permite conectar micrófono DSP (YIN), teclado táctil en pantalla y en fases futuras
 * controladores USB-MIDI o detección polifónica sin modificar el ViewModel ni la UI.
 */
interface NoteInputSource {
    val detectedNote: StateFlow<DetectedNote?>
    val currentRms: StateFlow<Float>
    val isListening: StateFlow<Boolean>

    fun start()
    fun stop()
    fun release()
}
