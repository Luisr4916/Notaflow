package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioFileTranscriber
import com.example.audio.LiveTranscriptionRecorder
import com.example.audio.PolyphonicPianoTranscriber
import com.example.audio.TranscriptionPlayer
import com.example.data.TranscriptionExporter
import com.example.data.TranscriptionStore
import com.example.model.AudioFileMetadata
import com.example.model.InputLevelMeter
import com.example.model.InputLevelStatus
import com.example.model.Piano88Theory
import com.example.model.PianoLesson
import com.example.model.TranscribedNote
import com.example.model.TranscriptionMode
import com.example.model.TranscriptionSession
import com.example.model.TranscriptionSettings
import com.example.model.TranscriptionVisualTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

enum class ExportFormat(val mimeType: String, val extension: String) {
    MIDI("audio/midi", "mid"),
    MUSIC_XML("application/vnd.recordare.musicxml+xml", "musicxml"),
    DO_RE_MI_TXT("text/plain", "txt")
}

data class TranscriptionUiState(
    val mode: TranscriptionMode = TranscriptionMode.LIVE,
    val visualTab: TranscriptionVisualTab = TranscriptionVisualTab.PIANO_ROLL,
    val session: TranscriptionSession = TranscriptionSession(),
    // Estado en vivo
    val isListening: Boolean = false,
    val liveElapsedSec: Float = 0f,
    val inputLevel: InputLevelMeter = InputLevelMeter(),
    val activeMidiNotes: Set<Int> = emptySet(),
    // Estado modo archivo
    val selectedFile: AudioFileMetadata? = null,
    val fileRangeStartSec: Float = 0f,
    val fileRangeEndSec: Float = 0f,
    val removeVocalsRequested: Boolean = false,
    val isProcessingFile: Boolean = false,
    val processingStageLabel: String = "",
    val processingProgress: Float = 0f,
    // Edición y reproducción
    val selectedNoteId: String? = null,
    val isPlayingBack: Boolean = false,
    val playheadSec: Float = 0f,
    // Retroalimentación clara al usuario (nunca simula ni oculta errores)
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val notes: List<TranscribedNote> get() = session.notes
    val settings: TranscriptionSettings get() = session.settings
    val isEditable: Boolean get() = !isListening && !isProcessingFile
    val selectedNote: TranscribedNote? get() = notes.firstOrNull { it.id == selectedNoteId }
    val timelineDurationSec: Float
        get() = max(
            max(session.totalDurationSec, liveElapsedSec),
            (notes.maxOfOrNull { it.endSec } ?: 0f) + 1.0f
        ).coerceAtLeast(4f)
}

/**
 * ViewModel del estudio de Transcripción de Piano en Vivo y Modo Archivo.
 * - Ejecuta todo el DSP y decodificación en hilos de fondo ([Dispatchers.Default] / [Dispatchers.IO]).
 * - Nunca inventa notas ni consulta a Gemini; si hay error de micrófono, archivo o servidor Demucs,
 *   lo expone claramente en español.
 */
class TranscriptionViewModel(
    private val appContext: Context
) : ViewModel() {

    private val store = TranscriptionStore(appContext)
    private val transcriber = PolyphonicPianoTranscriber()
    private val recorder = LiveTranscriptionRecorder()
    private val player = TranscriptionPlayer()

    private val analysisMutex = Mutex()
    private var fileJob: Job? = null

    private val _uiState = MutableStateFlow(
        TranscriptionUiState(session = store.loadLastSession())
    )
    val uiState: StateFlow<TranscriptionUiState> = _uiState.asStateFlow()

    fun setMode(mode: TranscriptionMode) {
        if (_uiState.value.isListening) stopLiveListening()
        if (_uiState.value.isPlayingBack) stopPlayback()
        _uiState.update { it.copy(mode = mode, errorMessage = null, statusMessage = null) }
    }

    fun setVisualTab(tab: TranscriptionVisualTab) {
        _uiState.update { it.copy(visualTab = tab) }
    }

    fun dismissMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun onMicPermissionDenied() {
        _uiState.update {
            it.copy(
                isListening = false,
                errorMessage = "Permiso de micrófono denegado. Actívalo en los ajustes del sistema para transcribir piano en vivo."
            )
        }
    }

    fun startLiveListening() {
        stopPlayback()
        fileJob?.cancel()

        val currentSettings = _uiState.value.settings
        val freshSession = TranscriptionSession(
            title = "Transcripción en vivo",
            sourceLabel = "Micrófono (en vivo)",
            notes = emptyList(),
            totalDurationSec = 0f,
            settings = currentSettings,
            updatedAtMs = System.currentTimeMillis()
        )

        _uiState.update {
            it.copy(
                mode = TranscriptionMode.LIVE,
                session = freshSession,
                isListening = true,
                liveElapsedSec = 0f,
                selectedNoteId = null,
                playheadSec = 0f,
                activeMidiNotes = emptySet(),
                errorMessage = null,
                statusMessage = null
            )
        }

        recorder.start(
            scope = viewModelScope,
            onLevelUpdate = { meter, elapsedSec ->
                _uiState.update { state ->
                    if (!state.isListening) state
                    else state.copy(
                        inputLevel = meter,
                        liveElapsedSec = elapsedSec,
                        session = state.session.copy(
                            totalDurationSec = max(state.session.totalDurationSec, elapsedSec)
                        )
                    )
                }
            },
            onWindowReady = { pcmWindow, windowOffsetSec, elapsedSec ->
                viewModelScope.launch(Dispatchers.Default) {
                    analysisMutex.withLock {
                        val settings = _uiState.value.settings
                        val windowNotes = transcriber.transcribeWindow(
                            pcm22kMono = pcmWindow,
                            windowOffsetSec = windowOffsetSec,
                            settings = settings
                        )
                        val activeWindowEnd = windowOffsetSec +
                            (pcmWindow.size.toFloat() / PolyphonicPianoTranscriber.TARGET_SAMPLE_RATE.toFloat())
                        val currentlySounding = windowNotes
                            .filter { it.endSec >= activeWindowEnd - 0.35f }
                            .map { it.midi }
                            .toSet()

                        _uiState.update { state ->
                            if (!state.isListening) state
                            else {
                                val merged = transcriber.mergeAndDeduplicate(
                                    existing = state.session.notes,
                                    incoming = windowNotes,
                                    settings = settings
                                )
                                state.copy(
                                    activeMidiNotes = currentlySounding,
                                    session = state.session.copy(
                                        notes = merged,
                                        totalDurationSec = max(state.session.totalDurationSec, elapsedSec),
                                        updatedAtMs = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                }
            },
            onError = { err ->
                _uiState.update {
                    it.copy(
                        isListening = false,
                        inputLevel = InputLevelMeter(status = InputLevelStatus.IDLE),
                        activeMidiNotes = emptySet(),
                        errorMessage = err
                    )
                }
            }
        )
    }

    fun stopLiveListening() {
        recorder.stop()
        val finalSession = _uiState.value.session.copy(updatedAtMs = System.currentTimeMillis())
        _uiState.update {
            it.copy(
                isListening = false,
                inputLevel = InputLevelMeter(status = InputLevelStatus.IDLE),
                activeMidiNotes = emptySet(),
                session = finalSession,
                statusMessage = if (finalSession.notes.isNotEmpty()) {
                    "Transcripción detenida: ${finalSession.notes.size} notas listas para editar, escuchar o exportar."
                } else {
                    "Escucha detenida. No se detectaron notas por encima del umbral de sensibilidad."
                }
            )
        }
        persistCurrentSession()
    }

    fun selectAudioFile(uri: Uri) {
        stopPlayback()
        if (_uiState.value.isListening) stopLiveListening()

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val meta = AudioFileTranscriber.inspectMetadata(appContext, uri)
                val safeEnd = if (meta.durationSec > 0f) meta.durationSec else 30f
                _uiState.update {
                    it.copy(
                        selectedFile = meta,
                        fileRangeStartSec = 0f,
                        fileRangeEndSec = safeEnd,
                        errorMessage = null,
                        statusMessage = "Archivo cargado: ${meta.displayName} (${formatSec(safeEnd)})."
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        selectedFile = null,
                        errorMessage = e.message ?: "No se pudo abrir el archivo de audio seleccionado."
                    )
                }
            }
        }
    }

    fun updateFileRange(startSec: Float, endSec: Float) {
        val maxDur = _uiState.value.selectedFile?.durationSec?.coerceAtLeast(1f) ?: return
        val s = startSec.coerceIn(0f, maxDur - 0.5f)
        val e = endSec.coerceIn(s + 0.5f, maxDur)
        _uiState.update { it.copy(fileRangeStartSec = s, fileRangeEndSec = e) }
    }

    fun setRemoveVocalsRequested(enabled: Boolean) {
        _uiState.update { it.copy(removeVocalsRequested = enabled, errorMessage = null) }
    }

    fun transcribeSelectedFile() {
        val meta = _uiState.value.selectedFile ?: run {
            _uiState.update { it.copy(errorMessage = "Primero selecciona un archivo de audio (MP3, WAV, OGG, FLAC o M4A).") }
            return
        }

        val stateSnapshot = _uiState.value
        val demucsUrl = stateSnapshot.settings.demucsServerUrl.trim()
        if (stateSnapshot.removeVocalsRequested && demucsUrl.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "No se ha configurado ninguna URL de servidor Demucs. Configura tu servidor en Ajustes o desactiva la opción y sube un stem ya separado ('other' o 'piano')."
                )
            }
            return
        }

        stopPlayback()
        fileJob?.cancel()
        fileJob = viewModelScope.launch(Dispatchers.IO) {
            var tempDemucsFile: File? = null
            try {
                val sourceUri = Uri.parse(meta.uriString)
                var decodeUri = sourceUri
                var sourceLabel = "Archivo: ${meta.displayName}"

                if (stateSnapshot.removeVocalsRequested) {
                    _uiState.update {
                        it.copy(
                            isProcessingFile = true,
                            processingStageLabel = "Enviando audio a tu servidor Demucs...",
                            processingProgress = 0.08f,
                            errorMessage = null,
                            statusMessage = null
                        )
                    }
                    tempDemucsFile = AudioFileTranscriber.separateVocalsViaDemucsServer(
                        context = appContext,
                        uri = sourceUri,
                        fileName = meta.displayName,
                        serverUrl = demucsUrl
                    )
                    decodeUri = Uri.fromFile(tempDemucsFile)
                    sourceLabel = "Demucs + ${meta.displayName}"
                }

                _uiState.update {
                    it.copy(
                        isProcessingFile = true,
                        processingStageLabel = "Decodificando fragmento (${formatSec(stateSnapshot.fileRangeStartSec)} – ${formatSec(stateSnapshot.fileRangeEndSec)})...",
                        processingProgress = 0.15f,
                        errorMessage = null
                    )
                }

                val pcm22k = AudioFileTranscriber.decodeSegmentTo22kMono(
                    context = appContext,
                    uri = decodeUri,
                    startSec = stateSnapshot.fileRangeStartSec,
                    endSec = stateSnapshot.fileRangeEndSec,
                    onProgress = { p ->
                        _uiState.update {
                            it.copy(processingProgress = 0.15f + p * 0.40f)
                        }
                    }
                )

                _uiState.update {
                    it.copy(
                        processingStageLabel = "Analizando notas polifónicas en 88 teclas...",
                        processingProgress = 0.56f
                    )
                }

                val notes = withContext(Dispatchers.Default) {
                    transcriber.transcribeFullBuffer(
                        pcm22kMono = pcm22k,
                        settings = stateSnapshot.settings,
                        onProgress = { p ->
                            _uiState.update {
                                it.copy(processingProgress = 0.56f + p * 0.44f)
                            }
                        }
                    )
                }

                val durationSec = pcm22k.size.toFloat() / PolyphonicPianoTranscriber.TARGET_SAMPLE_RATE.toFloat()
                val cleanTitle = meta.displayName.substringBeforeLast('.').ifBlank { "Transcripción de archivo" }
                val newSession = TranscriptionSession(
                    title = cleanTitle,
                    sourceLabel = sourceLabel,
                    notes = notes,
                    totalDurationSec = durationSec,
                    settings = stateSnapshot.settings,
                    updatedAtMs = System.currentTimeMillis()
                )

                _uiState.update {
                    it.copy(
                        isProcessingFile = false,
                        processingStageLabel = "",
                        processingProgress = 0f,
                        selectedNoteId = null,
                        playheadSec = 0f,
                        session = newSession,
                        statusMessage = if (notes.isNotEmpty()) {
                            "Transcripción completada: ${notes.size} notas detectadas en ${formatSec(durationSec)}."
                        } else {
                            "No se detectaron notas de piano en este fragmento. Prueba subir la sensibilidad o elegir un tramo con piano más claro."
                        }
                    )
                }
                persistCurrentSession()
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        isProcessingFile = false,
                        processingStageLabel = "",
                        processingProgress = 0f,
                        errorMessage = e.message ?: "Error al transcribir el archivo de audio."
                    )
                }
            } finally {
                runCatching { tempDemucsFile?.delete() }
            }
        }
    }

    fun selectNote(noteId: String?) {
        if (!_uiState.value.isEditable) return
        _uiState.update { it.copy(selectedNoteId = noteId) }
        val note = _uiState.value.notes.firstOrNull { it.id == noteId }
        if (note != null) {
            player.auditionSingleNote(note.midi, note.velocity, viewModelScope)
        }
    }

    fun deleteNote(noteId: String) {
        if (!_uiState.value.isEditable) return
        _uiState.update { state ->
            val updated = state.session.notes.filterNot { it.id == noteId }
            state.copy(
                selectedNoteId = if (state.selectedNoteId == noteId) null else state.selectedNoteId,
                session = state.session.copy(notes = updated, updatedAtMs = System.currentTimeMillis())
            )
        }
        persistCurrentSession()
    }

    fun moveNote(noteId: String, newStartSec: Float, newMidi: Int, audition: Boolean = false) {
        if (!_uiState.value.isEditable) return
        val clampedMidi = newMidi.coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI)
        val clampedStart = newStartSec.coerceAtLeast(0f)

        var previousMidi: Int? = null
        var velocity = 0.7f

        _uiState.update { state ->
            val updated = state.session.notes.map { n ->
                if (n.id == noteId) {
                    previousMidi = n.midi
                    velocity = n.velocity
                    n.copy(startSec = clampedStart, midi = clampedMidi)
                } else {
                    n
                }
            }.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })

            val maxEnd = updated.maxOfOrNull { it.endSec } ?: state.session.totalDurationSec
            state.copy(
                session = state.session.copy(
                    notes = updated,
                    totalDurationSec = max(state.session.totalDurationSec, maxEnd),
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
        if (audition && previousMidi != clampedMidi) {
            player.auditionSingleNote(clampedMidi, velocity, viewModelScope)
        }
        persistCurrentSession()
    }

    fun nudgeSelectedNote(deltaMidi: Int = 0, deltaStartSec: Float = 0f, deltaDurationSec: Float = 0f) {
        val sel = _uiState.value.selectedNote ?: return
        if (!_uiState.value.isEditable) return
        val nextMidi = (sel.midi + deltaMidi).coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI)
        val nextStart = (sel.startSec + deltaStartSec).coerceAtLeast(0f)
        val nextDur = (sel.durationSec + deltaDurationSec).coerceIn(0.06f, 8.0f)

        _uiState.update { state ->
            val updated = state.session.notes.map { n ->
                if (n.id == sel.id) n.copy(midi = nextMidi, startSec = nextStart, durationSec = nextDur)
                else n
            }.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
            state.copy(session = state.session.copy(notes = updated, updatedAtMs = System.currentTimeMillis()))
        }
        if (deltaMidi != 0) {
            player.auditionSingleNote(nextMidi, sel.velocity, viewModelScope)
        }
        persistCurrentSession()
    }

    fun togglePlayback() {
        if (_uiState.value.isPlayingBack) {
            stopPlayback()
            return
        }
        val notes = _uiState.value.notes
        if (notes.isEmpty()) return

        _uiState.update { it.copy(isPlayingBack = true, playheadSec = 0f, errorMessage = null) }
        player.play(
            notes = notes,
            scope = viewModelScope,
            startFromSec = 0f,
            onPlayheadSec = { sec ->
                _uiState.update { state ->
                    if (!state.isPlayingBack) state
                    else {
                        val active = state.notes
                            .filter { sec >= it.startSec && sec <= it.endSec }
                            .map { it.midi }
                            .toSet()
                        state.copy(playheadSec = sec, activeMidiNotes = active)
                    }
                }
            },
            onFinished = {
                _uiState.update {
                    it.copy(isPlayingBack = false, playheadSec = 0f, activeMidiNotes = emptySet())
                }
            }
        )
    }

    fun stopPlayback() {
        player.stop()
        _uiState.update {
            it.copy(isPlayingBack = false, playheadSec = 0f, activeMidiNotes = emptySet())
        }
    }

    fun clearTranscription() {
        stopPlayback()
        if (_uiState.value.isListening) stopLiveListening()
        _uiState.update { state ->
            state.copy(
                selectedNoteId = null,
                liveElapsedSec = 0f,
                playheadSec = 0f,
                session = state.session.copy(
                    notes = emptyList(),
                    totalDurationSec = 0f,
                    updatedAtMs = System.currentTimeMillis()
                ),
                statusMessage = "Transcripción limpiada."
            )
        }
        persistCurrentSession()
    }

    fun updateSettings(transform: (TranscriptionSettings) -> TranscriptionSettings) {
        _uiState.update { state ->
            val updated = transform(state.session.settings)
            state.copy(session = state.session.copy(settings = updated))
        }
        persistCurrentSession()
    }

    fun updateTitle(title: String) {
        _uiState.update { state ->
            state.copy(session = state.session.copy(title = title.take(60)))
        }
        persistCurrentSession()
    }

    fun exportToUri(uri: Uri, format: ExportFormat) {
        val session = _uiState.value.session
        if (session.notes.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "No hay notas para exportar todavía.") }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bytes: ByteArray = when (format) {
                    ExportFormat.MIDI -> TranscriptionExporter.exportMidiBytes(
                        notes = session.notes,
                        bpm = session.settings.bpm,
                        title = session.title
                    )
                    ExportFormat.MUSIC_XML -> TranscriptionExporter.exportMusicXml(
                        notes = session.notes,
                        bpm = session.settings.bpm,
                        title = session.title
                    ).toByteArray(Charsets.UTF_8)
                    ExportFormat.DO_RE_MI_TXT -> TranscriptionExporter.exportDoReMiText(
                        notes = session.notes,
                        bpm = session.settings.bpm,
                        title = session.title
                    ).toByteArray(Charsets.UTF_8)
                }

                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: throw IllegalStateException("No se pudo abrir el archivo de destino.")

                val label = when (format) {
                    ExportFormat.MIDI -> "MIDI (.mid)"
                    ExportFormat.MUSIC_XML -> "MusicXML (.musicxml)"
                    ExportFormat.DO_RE_MI_TXT -> "texto Do-Re-Mi (.txt)"
                }
                _uiState.update {
                    it.copy(
                        errorMessage = null,
                        statusMessage = "Exportación guardada correctamente en formato $label."
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(errorMessage = "No se pudo guardar la exportación: ${e.localizedMessage ?: "error de escritura"}")
                }
            }
        }
    }

    fun buildPlayableLesson(): PianoLesson? {
        stopPlayback()
        if (_uiState.value.isListening) stopLiveListening()
        return Piano88Theory.toPlayableLesson(_uiState.value.session)
    }

    fun stopAllAudio() {
        recorder.stop()
        player.stop()
        fileJob?.cancel()
        _uiState.update {
            it.copy(
                isListening = false,
                isPlayingBack = false,
                activeMidiNotes = emptySet(),
                inputLevel = InputLevelMeter(status = InputLevelStatus.IDLE)
            )
        }
    }

    private fun persistCurrentSession() {
        val snapshot = _uiState.value.session
        viewModelScope.launch(Dispatchers.IO) {
            store.saveSession(snapshot)
        }
    }

    private fun formatSec(sec: Float): String {
        val total = sec.toInt().coerceAtLeast(0)
        val mins = total / 60
        val secs = total % 60
        return String.format("%d:%02d", mins, secs)
    }

    override fun onCleared() {
        super.onCleared()
        recorder.stop()
        player.stop()
        fileJob?.cancel()
    }
}
