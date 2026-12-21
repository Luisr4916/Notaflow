package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioFileTranscriber
import com.example.audio.BasicPitchEngine
import com.example.audio.BasicPitchPostProcessor
import com.example.audio.DspFallbackEngine
import com.example.audio.LiveAudioWindow
import com.example.audio.LiveTranscriptionRecorder
import com.example.audio.TranscriptionEngine
import com.example.audio.TranscriptionPlayer
import com.example.data.TranscriptionExporter
import com.example.data.TranscriptionStore
import com.example.model.AudioFileMetadata
import com.example.model.InputLevelMeter
import com.example.model.InputLevelStatus
import com.example.model.Piano88Theory
import com.example.model.PianoLesson
import com.example.model.TranscribedNote
import com.example.model.TranscriptionEngineType
import com.example.model.TranscriptionMode
import com.example.model.TranscriptionSession
import com.example.model.TranscriptionSettings
import com.example.model.TranscriptionVisualTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

enum class ExportFormat(val mimeType: String, val extension: String) {
    MIDI("audio/midi", "mid"),
    MUSIC_XML("application/vnd.recordare.musicxml+xml", "musicxml"),
    DO_RE_MI_TXT("text/plain", "txt")
}

enum class ModelLoadStatus {
    LOADING,
    READY,
    FAILED
}

data class TranscriptionUiState(
    val mode: TranscriptionMode = TranscriptionMode.LIVE,
    val visualTab: TranscriptionVisualTab = TranscriptionVisualTab.PIANO_ROLL,
    val session: TranscriptionSession = TranscriptionSession(),
    // Estado del motor Basic Pitch (nunca hace cambio silencioso a DSP)
    val basicPitchStatus: ModelLoadStatus = ModelLoadStatus.LOADING,
    val basicPitchError: String? = null,
    // Estado en vivo + telemetría real de retraso y ventanas descartadas
    val isListening: Boolean = false,
    val isFinalizingLive: Boolean = false,
    val liveElapsedSec: Float = 0f,
    val estimatedLatencySec: Float = 1.5f,
    val lastInferenceMs: Long = 0L,
    val droppedWindowsCount: Int = 0,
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
    // Retroalimentación clara al usuario
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val notes: List<TranscribedNote> get() = session.notes
    val settings: TranscriptionSettings get() = session.settings
    val activeEngineType: TranscriptionEngineType get() = settings.engineType
    val isEditable: Boolean get() = !isListening && !isFinalizingLive && !isProcessingFile
    val selectedNote: TranscribedNote? get() = notes.firstOrNull { it.id == selectedNoteId }
    val timelineDurationSec: Float
        get() = max(
            max(session.totalDurationSec, liveElapsedSec),
            (notes.maxOfOrNull { it.endSec } ?: 0f) + 1.0f
        ).coerceAtLeast(4f)
}

/**
 * ViewModel del estudio de Transcripción de Piano en Vivo y Modo Archivo.
 *
 * - Motor principal: [BasicPitchEngine] (modelo oficial Basic Pitch ONNX).
 * - Motor de respaldo manual: [DspFallbackEngine] ("DSP experimental, menor precisión").
 *   Si Basic Pitch no carga, muestra error claro y botón manual para cambiar a DSP — NUNCA cambia en silencio.
 * - En vivo usa ranura conflated de última ventana (descarta ventanas atrasadas sin acumular cola infinita),
 *   mide el retraso real estimado por ventana y al pulsar Detener procesa la ventana final parcial.
 */
class TranscriptionViewModel(
    private val appContext: Context,
    private val basicPitchEngine: TranscriptionEngine = BasicPitchEngine(appContext),
    private val dspFallbackEngine: TranscriptionEngine = DspFallbackEngine()
) : ViewModel() {

    private val store = TranscriptionStore(appContext)
    private val recorder = LiveTranscriptionRecorder()
    private val player = TranscriptionPlayer()

    private var fileJob: Job? = null
    private var liveWorkerJob: Job? = null
    private var finalizeJob: Job? = null

    // Ranura conflated sin cola infinita: siempre conserva solo la ventana más reciente
    private var liveSignalChannel: Channel<Unit>? = null
    private val latestPendingWindow = AtomicReference<LiveAudioWindow?>(null)
    private val workerBusy = AtomicBoolean(false)
    private val droppedCounter = AtomicInteger(0)

    private val _uiState = MutableStateFlow(
        TranscriptionUiState(session = store.loadLastSession())
    )
    val uiState: StateFlow<TranscriptionUiState> = _uiState.asStateFlow()

    init {
        preloadBasicPitchModel()
    }

    fun preloadBasicPitchModel() {
        _uiState.update { it.copy(basicPitchStatus = ModelLoadStatus.LOADING, basicPitchError = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = basicPitchEngine.ensureLoaded()
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            basicPitchStatus = ModelLoadStatus.READY,
                            basicPitchError = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            basicPitchStatus = ModelLoadStatus.FAILED,
                            basicPitchError = err.message
                                ?: "No se pudo cargar el modelo oficial Basic Pitch (ONNX)."
                        )
                    }
                }
            )
        }
    }

    fun selectEngine(engineType: TranscriptionEngineType) {
        if (_uiState.value.isListening || _uiState.value.isProcessingFile) return
        _uiState.update { state ->
            state.copy(
                errorMessage = null,
                statusMessage = "Motor seleccionado: ${engineType.displayName}.",
                session = state.session.copy(
                    settings = state.session.settings.copy(engineType = engineType)
                )
            )
        }
        persistCurrentSession()
        if (engineType == TranscriptionEngineType.BASIC_PITCH && _uiState.value.basicPitchStatus != ModelLoadStatus.READY) {
            preloadBasicPitchModel()
        }
    }

    private fun resolveActiveEngineOrReportError(): TranscriptionEngine? {
        return when (_uiState.value.activeEngineType) {
            TranscriptionEngineType.BASIC_PITCH -> {
                if (basicPitchEngine.isLoaded) {
                    basicPitchEngine
                } else {
                    val res = basicPitchEngine.ensureLoaded()
                    if (res.isSuccess) {
                        _uiState.update {
                            it.copy(basicPitchStatus = ModelLoadStatus.READY, basicPitchError = null)
                        }
                        basicPitchEngine
                    } else {
                        val msg = res.exceptionOrNull()?.message
                            ?: "No se pudo cargar Basic Pitch (ONNX)."
                        _uiState.update {
                            it.copy(
                                basicPitchStatus = ModelLoadStatus.FAILED,
                                basicPitchError = msg,
                                errorMessage = "$msg Puedes reintentar o activar manualmente el «DSP experimental» en Ajustes."
                            )
                        }
                        null
                    }
                }
            }
            TranscriptionEngineType.DSP_EXPERIMENTAL -> dspFallbackEngine
        }
    }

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
        finalizeJob?.cancel()

        viewModelScope.launch(Dispatchers.IO) {
            val engine = resolveActiveEngineOrReportError() ?: return@launch

            val currentSettings = _uiState.value.settings
            val freshSession = TranscriptionSession(
                title = "Transcripción en vivo",
                sourceLabel = "Micrófono · ${engine.engineType.badgeLabel}",
                notes = emptyList(),
                totalDurationSec = 0f,
                settings = currentSettings,
                updatedAtMs = System.currentTimeMillis()
            )

            droppedCounter.set(0)
            latestPendingWindow.set(null)
            workerBusy.set(false)
            liveSignalChannel?.close()
            val signalChannel = Channel<Unit>(capacity = Channel.CONFLATED)
            liveSignalChannel = signalChannel

            _uiState.update {
                it.copy(
                    mode = TranscriptionMode.LIVE,
                    session = freshSession,
                    isListening = true,
                    isFinalizingLive = false,
                    liveElapsedSec = 0f,
                    estimatedLatencySec = 1.5f,
                    lastInferenceMs = 0L,
                    droppedWindowsCount = 0,
                    selectedNoteId = null,
                    playheadSec = 0f,
                    activeMidiNotes = emptySet(),
                    errorMessage = null,
                    statusMessage = null
                )
            }

            // Un solo trabajador en Dispatchers.Default: siempre analiza la ventana más reciente y descarta las viejas
            liveWorkerJob?.cancel()
            liveWorkerJob = viewModelScope.launch(Dispatchers.Default) {
                var smoothedInferenceMs = 0f
                for (unit in signalChannel) {
                    val window = latestPendingWindow.getAndSet(null) ?: continue
                    if (!_uiState.value.isListening) break
                    workerBusy.set(true)
                    try {
                        val t0 = System.nanoTime()
                        val settings = _uiState.value.settings
                        val windowNotes = engine.transcribeWindow(
                            pcm22kMono = window.pcm22kMono,
                            windowOffsetSec = window.windowOffsetSec,
                            settings = settings,
                            validLength = window.pcm22kMono.size
                        )
                        val t1 = System.nanoTime()
                        val inferenceMs = (t1 - t0) / 1_000_000L
                        val queueWaitMs = ((t0 - window.capturedAtNanos) / 1_000_000L).coerceAtLeast(0L)
                        smoothedInferenceMs = if (smoothedInferenceMs <= 0f) {
                            inferenceMs.toFloat()
                        } else {
                            smoothedInferenceMs * 0.70f + inferenceMs * 0.30f
                        }

                        // Retraso real estimado = ~mitad de salto (0.25s) + ventana de estabilización (~0.85s) + cola + inferencia
                        val realLatencySec = (1.10f + (queueWaitMs + smoothedInferenceMs) / 1000f)
                            .coerceIn(0.6f, 6.0f)

                        val windowEndSec = window.windowOffsetSec +
                            (window.pcm22kMono.size.toFloat() / BasicPitchPostProcessor.SAMPLE_RATE.toFloat())
                        val currentlySounding = windowNotes
                            .filter { it.endSec >= windowEndSec - 0.35f }
                            .map { it.midi }
                            .toSet()

                        _uiState.update { state ->
                            if (!state.isListening) state
                            else {
                                val merged = engine.mergeAndDeduplicate(
                                    existing = state.session.notes,
                                    incoming = windowNotes,
                                    settings = settings
                                )
                                state.copy(
                                    activeMidiNotes = currentlySounding,
                                    lastInferenceMs = inferenceMs,
                                    estimatedLatencySec = realLatencySec,
                                    droppedWindowsCount = droppedCounter.get(),
                                    session = state.session.copy(
                                        notes = merged,
                                        totalDurationSec = max(state.session.totalDurationSec, window.elapsedSec),
                                        updatedAtMs = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    } catch (e: Throwable) {
                        _uiState.update {
                            it.copy(
                                errorMessage = "Error durante el análisis en vivo: ${e.localizedMessage ?: "error de inferencia"}"
                            )
                        }
                    } finally {
                        workerBusy.set(false)
                    }
                }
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
                onWindowReady = { window ->
                    // Si ya había una ventana pendiente sin procesar, la reemplazamos y contamos el descarte (sin cola infinita)
                    val overwritten = latestPendingWindow.getAndSet(window)
                    if (overwritten != null) {
                        val drops = droppedCounter.incrementAndGet()
                        _uiState.update { state ->
                            if (!state.isListening) state else state.copy(droppedWindowsCount = drops)
                        }
                    }
                    signalChannel.trySend(Unit)
                },
                onError = { err ->
                    signalChannel.close()
                    liveWorkerJob?.cancel()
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
    }

    /**
     * Al detener la escucha en vivo:
     * 1. Extrae la ventana final parcial del micrófono ([LiveTranscriptionRecorder.stopAndFlush]).
     * 2. Cierra la cola de ventanas en vivo y procesa la ventana final parcial.
     * 3. Ejecuta el post-proceso de cierre ([TranscriptionEngine.finalizeLiveSession]) para no perder el último segundo.
     */
    fun stopLiveListening() {
        val finalPartialWindow = recorder.stopAndFlush()
        liveSignalChannel?.close()
        liveSignalChannel = null
        latestPendingWindow.set(null)
        val prevWorker = liveWorkerJob
        liveWorkerJob = null

        val engine = if (_uiState.value.activeEngineType == TranscriptionEngineType.BASIC_PITCH && basicPitchEngine.isLoaded) {
            basicPitchEngine
        } else {
            dspFallbackEngine
        }

        _uiState.update {
            it.copy(
                isListening = false,
                isFinalizingLive = true,
                inputLevel = InputLevelMeter(status = InputLevelStatus.IDLE),
                activeMidiNotes = emptySet()
            )
        }

        finalizeJob?.cancel()
        finalizeJob = viewModelScope.launch(Dispatchers.Default) {
            // Esperar a que termine la ventana que estaba en curso (si la había) antes de procesar la ventana final
            runCatching { prevWorker?.join() }

            val currentState = _uiState.value
            val settings = currentState.settings
            var notes = currentState.session.notes
            var totalElapsed = max(currentState.liveElapsedSec, currentState.session.totalDurationSec)

            if (finalPartialWindow != null && finalPartialWindow.pcm22kMono.isNotEmpty()) {
                totalElapsed = max(totalElapsed, finalPartialWindow.elapsedSec)
                runCatching {
                    val tailNotes = engine.transcribeWindow(
                        pcm22kMono = finalPartialWindow.pcm22kMono,
                        windowOffsetSec = finalPartialWindow.windowOffsetSec,
                        settings = settings,
                        validLength = finalPartialWindow.pcm22kMono.size
                    )
                    notes = engine.mergeAndDeduplicate(notes, tailNotes, settings)
                }
            }

            val closedNotes = engine.finalizeLiveSession(
                notes = notes,
                totalElapsedSec = totalElapsed,
                settings = settings
            )

            val finalSession = _uiState.value.session.copy(
                notes = closedNotes,
                totalDurationSec = totalElapsed,
                updatedAtMs = System.currentTimeMillis()
            )

            _uiState.update {
                it.copy(
                    isFinalizingLive = false,
                    session = finalSession,
                    statusMessage = if (closedNotes.isNotEmpty()) {
                        "Transcripción finalizada (${engine.engineType.badgeLabel}): ${closedNotes.size} notas listas para editar, escuchar o exportar."
                    } else {
                        "Escucha detenida. No se detectaron notas por encima del umbral de sensibilidad."
                    }
                )
            }
            persistCurrentSession()
        }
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
            val engine = resolveActiveEngineOrReportError() ?: return@launch

            var tempSegmentWav: File? = null
            var tempDemucsStem: File? = null
            try {
                val sourceUri = Uri.parse(meta.uriString)
                var sourceLabel = "Archivo (${engine.engineType.badgeLabel}): ${meta.displayName}"

                // 1. Decodificar ÚNICAMENTE el fragmento elegido (respetando KEY_PCM_ENCODING 16-bit / float / 8-bit)
                _uiState.update {
                    it.copy(
                        isProcessingFile = true,
                        processingStageLabel = "Decodificando fragmento (${formatSec(stateSnapshot.fileRangeStartSec)} – ${formatSec(stateSnapshot.fileRangeEndSec)})...",
                        processingProgress = 0.08f,
                        errorMessage = null,
                        statusMessage = null
                    )
                }

                var pcm22k = AudioFileTranscriber.decodeSegmentTo22kMono(
                    context = appContext,
                    uri = sourceUri,
                    startSec = stateSnapshot.fileRangeStartSec,
                    endSec = stateSnapshot.fileRangeEndSec,
                    onProgress = { p ->
                        _uiState.update {
                            it.copy(processingProgress = 0.08f + p * (if (stateSnapshot.removeVocalsRequested) 0.22f else 0.38f))
                        }
                    }
                )

                // 2. Si "Quitar voces" está activo, enviamos SOLO el fragmento WAV elegido al servidor Demucs
                if (stateSnapshot.removeVocalsRequested) {
                    _uiState.update {
                        it.copy(
                            processingStageLabel = "Empaquetando fragmento WAV y enviando a servidor Demucs...",
                            processingProgress = 0.34f
                        )
                    }
                    val segFile = File(appContext.cacheDir, "demucs_fragment_${System.currentTimeMillis()}.wav")
                    tempSegmentWav = segFile
                    AudioFileTranscriber.writeMonoWavFile(
                        pcmMono = pcm22k,
                        sampleRate = BasicPitchPostProcessor.SAMPLE_RATE,
                        outFile = segFile
                    )

                    val baseName = meta.displayName.substringBeforeLast('.').ifBlank { "fragmento" }
                    tempDemucsStem = AudioFileTranscriber.separateVocalsViaDemucsServer(
                        context = appContext,
                        localFile = segFile,
                        uploadFileName = "${baseName}_fragmento.wav",
                        serverUrl = demucsUrl
                    )

                    _uiState.update {
                        it.copy(
                            processingStageLabel = "Decodificando stem devuelto por Demucs...",
                            processingProgress = 0.48f
                        )
                    }
                    pcm22k = AudioFileTranscriber.decodeSegmentTo22kMono(
                        context = appContext,
                        uri = Uri.fromFile(tempDemucsStem),
                        startSec = 0f,
                        endSec = (stateSnapshot.fileRangeEndSec - stateSnapshot.fileRangeStartSec).coerceAtLeast(1f) + 2f,
                        onProgress = { p ->
                            _uiState.update { it.copy(processingProgress = 0.48f + p * 0.10f) }
                        }
                    )
                    sourceLabel = "Demucs (${engine.engineType.badgeLabel}): ${meta.displayName}"
                }

                _uiState.update {
                    it.copy(
                        processingStageLabel = "Transcribiendo con ${engine.displayName}...",
                        processingProgress = 0.58f
                    )
                }

                val notes = withContext(Dispatchers.Default) {
                    engine.transcribeFullBuffer(
                        pcm22kMono = pcm22k,
                        settings = stateSnapshot.settings,
                        onProgress = { p ->
                            _uiState.update {
                                it.copy(processingProgress = 0.58f + p * 0.42f)
                            }
                        }
                    )
                }

                val durationSec = pcm22k.size.toFloat() / BasicPitchPostProcessor.SAMPLE_RATE.toFloat()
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
                            "Completado con ${engine.engineType.badgeLabel}: ${notes.size} notas en ${formatSec(durationSec)}."
                        } else {
                            "No se detectaron notas de piano en este fragmento. Prueba subir la sensibilidad o elegir un tramo más claro."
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
                runCatching { tempSegmentWav?.delete() }
                runCatching { tempDemucsStem?.delete() }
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
                droppedWindowsCount = 0,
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
        liveSignalChannel?.close()
        liveSignalChannel = null
        liveWorkerJob?.cancel()
        finalizeJob?.cancel()
        player.stop()
        fileJob?.cancel()
        _uiState.update {
            it.copy(
                isListening = false,
                isFinalizingLive = false,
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
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }

    override fun onCleared() {
        super.onCleared()
        recorder.stop()
        liveSignalChannel?.close()
        liveWorkerJob?.cancel()
        finalizeJob?.cancel()
        player.stop()
        fileJob?.cancel()
        basicPitchEngine.close()
        dspFallbackEngine.close()
    }
}
