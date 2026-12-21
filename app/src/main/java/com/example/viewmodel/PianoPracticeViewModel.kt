package com.example.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.CompositeNoteInputSource
import com.example.audio.NoteInputSource
import com.example.audio.SongPreviewPlayer
import com.example.data.CloudProgressRepository
import com.example.data.CustomSongStore
import com.example.data.LessonProgressRecord
import com.example.data.LessonRepository
import com.example.data.PracticeCatalogRepository
import com.example.model.DetectedNote
import com.example.model.LessonNote
import com.example.model.MusicalNote
import com.example.model.PianoLesson
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class PracticePhase {
    SCROLLING,
    WAITING_FOR_NOTE,
    COMPLETED
}

data class LessonCompletionSummary(
    val lessonTitle: String,
    val accuracyPercent: Int,
    val stars: Int,
    val bestStreak: Int,
    val xpEarned: Int,
    val syncedToCloud: Boolean
)

data class PianoPracticeUiState(
    val isGuestMode: Boolean = false,
    val currentLesson: PianoLesson = LessonRepository.lessons.first(),
    val allLessons: List<PianoLesson> = LessonRepository.lessons,
    val importedSongs: List<PianoLesson> = emptyList(),
    val catalogSongs: List<PianoLesson> = PracticeCatalogRepository.songs,
    // Reproductor de vista previa de audio (para escuchar cómo suena cualquier canción/lección)
    val previewPlayingSongId: String? = null,
    val previewProgress: Float = 0f,
    val currentBeat: Float = 0f,
    val activeNoteIndex: Int = 0,
    val completedNoteIndices: Set<Int> = emptySet(),
    val phase: PracticePhase = PracticePhase.SCROLLING,
    // Teclas iluminadas en el piano inferior y en la lluvia
    val correctFlashMidi: Int? = null,
    val wrongNoteMidi: Int? = null,
    val wrongNoteLabel: String? = null,
    // Entrada en vivo (micrófono / táctil)
    val liveDetectedNote: DetectedNote? = null,
    val liveRms: Float = 0f,
    val isMicrophoneListening: Boolean = false,
    val hasMicPermission: Boolean = false,
    // Calibración y controles de audio
    val noiseGateRms: Float = 0.025f,
    val stabilityFrames: Int = 3,
    val microphoneEnabled: Boolean = true,
    val touchSynthEnabled: Boolean = true,
    // Rango visible del teclado (ajustable dentro de C2..C6)
    val visibleStartMidi: Int = LessonRepository.lessons.first().visibleStartMidi,
    val visibleEndMidi: Int = LessonRepository.lessons.first().visibleEndMidi,
    // Métricas de sesión
    val correctCount: Int = 0,
    val errorCount: Int = 0,
    val currentStreak: Int = 0,
    val bestRunStreak: Int = 0,
    // Progreso sincronizado en Firestore
    val totalXp: Int = 0,
    val cloudBestStreak: Int = 0,
    val progressByLessonId: Map<String, LessonProgressRecord> = emptyMap(),
    val cloudSyncError: String? = null,
    val completionSummary: LessonCompletionSummary? = null
) {
    val targetNote: LessonNote?
        get() = currentLesson.notes.getOrNull(activeNoteIndex)

    val progressFraction: Float
        get() {
            val total = currentLesson.notes.size
            if (total == 0) return 0f
            return (completedNoteIndices.size.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    val accuracyPercent: Int
        get() {
            val attempts = correctCount + errorCount
            if (attempts == 0) return 100
            return ((correctCount.toFloat() / attempts.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        }
}

/**
 * ViewModel principal de NotaFlow.
 * Gestiona el motor de 60fps del Modo Espera (Wait Mode), el temporizador exacto de 1000 ms
 * para la sombra roja de notas erróneas, el reproductor de vista previa polifónico,
 * la gestión de partituras importadas (MusicXML/MEI/MIDI/JSON) y la sincronización con Cloud Firestore.
 */
class PianoPracticeViewModel(
    private val userId: String?,
    private val userDisplayName: String?,
    private val noteInputSource: NoteInputSource,
    private val cloudRepository: CloudProgressRepository?,
    private val customSongStore: CustomSongStore? = null,
    private val songPreviewPlayer: SongPreviewPlayer = SongPreviewPlayer()
) : ViewModel() {

    private val isGuest: Boolean = userId.isNullOrBlank() || cloudRepository == null

    private val compositeSource: CompositeNoteInputSource?
        get() = noteInputSource as? CompositeNoteInputSource

    private val initialImported = customSongStore?.loadSongs().orEmpty()

    private val _uiState = MutableStateFlow(
        PianoPracticeUiState(
            isGuestMode = isGuest,
            importedSongs = initialImported,
            catalogSongs = initialImported + PracticeCatalogRepository.songs
        )
    )
    val uiState: StateFlow<PianoPracticeUiState> = _uiState.asStateFlow()

    private var wrongHighlightJob: Job? = null
    private var correctFlashJob: Job? = null
    private var lastProcessedEventId: Long = -1L
    private var lastWrongMidi: Int? = null
    private var lastWrongTimestampMs: Long = 0L

    init {
        observeInputSource()
        observePreviewPlayer()
        if (!isGuest && cloudRepository != null) {
            observeCloudData(cloudRepository)
            viewModelScope.launch {
                cloudRepository.ensureUserProfileExists(userDisplayName)
            }
        }
    }

    private fun observePreviewPlayer() {
        viewModelScope.launch {
            songPreviewPlayer.state.collect { previewState ->
                _uiState.update {
                    it.copy(
                        previewPlayingSongId = previewState.playingSongId,
                        previewProgress = previewState.progress
                    )
                }
            }
        }
    }

    private fun observeInputSource() {
        viewModelScope.launch {
            noteInputSource.detectedNote.collect { detected ->
                _uiState.update { it.copy(liveDetectedNote = detected) }
                if (detected != null && detected.eventId != lastProcessedEventId) {
                    lastProcessedEventId = detected.eventId
                    evaluateDetectedNote(detected)
                }
            }
        }
        viewModelScope.launch {
            noteInputSource.currentRms.collect { rms ->
                _uiState.update { it.copy(liveRms = rms) }
            }
        }
        viewModelScope.launch {
            noteInputSource.isListening.collect { listening ->
                _uiState.update { it.copy(isMicrophoneListening = listening) }
            }
        }
    }

    private fun observeCloudData(repo: CloudProgressRepository) {
        if (userId.isNullOrBlank()) return

        viewModelScope.launch {
            repo.observeUserProfile()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _uiState.update {
                        it.copy(cloudSyncError = firestoreError?.message ?: error.message)
                    }
                }
                .collect { profile ->
                    if (profile != null) {
                        val rms = profile.noiseGateRms.toFloat().coerceIn(0.004f, 0.25f)
                        val frames = profile.stabilityFrames.coerceIn(2, 5)
                        compositeSource?.updateNoiseGateRms(rms)
                        compositeSource?.updateStabilityFrames(frames)
                        compositeSource?.setSynthesizerEnabled(profile.touchSynthEnabled)
                        _uiState.update { state ->
                            val shouldRunMic = profile.microphoneEnabled && state.hasMicPermission
                            compositeSource?.setMicrophoneEnabled(shouldRunMic)
                            state.copy(
                                noiseGateRms = rms,
                                stabilityFrames = frames,
                                touchSynthEnabled = profile.touchSynthEnabled,
                                microphoneEnabled = profile.microphoneEnabled,
                                totalXp = profile.totalXp,
                                cloudBestStreak = profile.bestStreak,
                                cloudSyncError = null
                            )
                        }
                    }
                }
        }

        viewModelScope.launch {
            repo.observeLessonProgress()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _uiState.update {
                        it.copy(cloudSyncError = firestoreError?.message ?: error.message)
                    }
                }
                .collect { progressMap ->
                    _uiState.update { it.copy(progressByLessonId = progressMap, cloudSyncError = null) }
                }
        }
    }

    fun toggleSongPreview(lesson: PianoLesson) {
        songPreviewPlayer.togglePreview(lesson)
    }

    fun stopSongPreview() {
        songPreviewPlayer.stop()
    }

    fun addImportedSong(lesson: PianoLesson) {
        val updatedImported = listOf(lesson) + _uiState.value.importedSongs.filterNot { it.id == lesson.id }
        customSongStore?.saveSongs(updatedImported)
        _uiState.update {
            it.copy(
                importedSongs = updatedImported,
                catalogSongs = updatedImported + PracticeCatalogRepository.songs
            )
        }
    }

    fun deleteImportedSong(lessonId: String) {
        if (_uiState.value.previewPlayingSongId == lessonId) {
            songPreviewPlayer.stop()
        }
        val updatedImported = _uiState.value.importedSongs.filterNot { it.id == lessonId }
        customSongStore?.saveSongs(updatedImported)
        _uiState.update {
            it.copy(
                importedSongs = updatedImported,
                catalogSongs = updatedImported + PracticeCatalogRepository.songs
            )
        }
    }

    fun onMicPermissionChanged(granted: Boolean) {
        _uiState.update { it.copy(hasMicPermission = granted) }
        val shouldStart = granted && _uiState.value.microphoneEnabled
        compositeSource?.setMicrophoneEnabled(shouldStart)
        if (shouldStart) {
            noteInputSource.start()
        } else {
            noteInputSource.stop()
        }
    }

    fun onAppPaused() {
        noteInputSource.stop()
        songPreviewPlayer.stop()
    }

    fun onAppResumed() {
        val state = _uiState.value
        if (state.hasMicPermission && state.microphoneEnabled) {
            noteInputSource.start()
        }
    }

    fun onTouchKeyPressed(note: MusicalNote) {
        if (_uiState.value.previewPlayingSongId != null) {
            songPreviewPlayer.stop()
        }
        compositeSource?.triggerTouchNote(note)
    }

    /**
     * Avanza el reloj del Piano Roll a 60fps.
     * Al alcanzar el beat de la nota objetivo, la lluvia se pausa automáticamente en [PracticePhase.WAITING_FOR_NOTE].
     */
    fun onFrameTick(deltaSeconds: Float) {
        val state = _uiState.value
        if (state.phase != PracticePhase.SCROLLING) return
        val target = state.targetNote ?: return

        val clampedDelta = deltaSeconds.coerceIn(0f, 0.06f)
        val beatsPerSecond = state.currentLesson.bpm / 60f
        val nextBeat = state.currentBeat + (clampedDelta * beatsPerSecond)

        if (nextBeat >= target.startBeat) {
            _uiState.update {
                it.copy(
                    currentBeat = target.startBeat,
                    phase = PracticePhase.WAITING_FOR_NOTE
                )
            }
        } else {
            _uiState.update { it.copy(currentBeat = nextBeat) }
        }
    }

    private fun evaluateDetectedNote(detected: DetectedNote) {
        val state = _uiState.value
        if (state.phase == PracticePhase.COMPLETED) return
        val target = state.targetNote ?: return

        val isWithinHitWindow = state.phase == PracticePhase.WAITING_FOR_NOTE ||
            (target.startBeat - state.currentBeat) <= 0.45f

        if (!isWithinHitWindow) return

        val playedMidi = detected.note.midiNumber
        if (playedMidi == target.midiNote) {
            handleCorrectNote(target.midiNote)
        } else {
            handleWrongNote(detected.note)
        }
    }

    private fun handleCorrectNote(targetMidi: Int) {
        wrongHighlightJob?.cancel()
        lastWrongMidi = null

        val state = _uiState.value
        val newCompleted = state.completedNoteIndices + state.activeNoteIndex
        val nextIndex = state.activeNoteIndex + 1
        val newCorrect = state.correctCount + 1
        val newStreak = state.currentStreak + 1
        val newBestStreak = maxOf(state.bestRunStreak, newStreak)
        val isLessonFinished = nextIndex >= state.currentLesson.notes.size

        correctFlashJob?.cancel()
        _uiState.update {
            it.copy(
                completedNoteIndices = newCompleted,
                activeNoteIndex = if (isLessonFinished) state.activeNoteIndex else nextIndex,
                phase = if (isLessonFinished) PracticePhase.COMPLETED else PracticePhase.SCROLLING,
                correctFlashMidi = targetMidi,
                wrongNoteMidi = null,
                wrongNoteLabel = null,
                correctCount = newCorrect,
                currentStreak = newStreak,
                bestRunStreak = newBestStreak
            )
        }

        correctFlashJob = viewModelScope.launch {
            delay(360L)
            _uiState.update { current ->
                if (current.correctFlashMidi == targetMidi) {
                    current.copy(correctFlashMidi = null)
                } else {
                    current
                }
            }
        }

        if (isLessonFinished) {
            finalizeLesson(
                lesson = state.currentLesson,
                correctCount = newCorrect,
                errorCount = state.errorCount,
                bestRunStreak = newBestStreak
            )
        }
    }

    private fun handleWrongNote(playedNote: MusicalNote) {
        val now = SystemClock.elapsedRealtime()
        val isSameErrorCooldown = (lastWrongMidi == playedNote.midiNumber) &&
            (now - lastWrongTimestampMs < WRONG_NOTE_COOLDOWN_MS)

        if (isSameErrorCooldown) return

        lastWrongMidi = playedNote.midiNumber
        lastWrongTimestampMs = now

        _uiState.update {
            it.copy(
                wrongNoteMidi = playedNote.midiNumber,
                wrongNoteLabel = playedNote.label,
                errorCount = it.errorCount + 1,
                currentStreak = 0
            )
        }

        wrongHighlightJob?.cancel()
        wrongHighlightJob = viewModelScope.launch {
            delay(WRONG_NOTE_HIGHLIGHT_DURATION_MS)
            _uiState.update { current ->
                if (current.wrongNoteMidi == playedNote.midiNumber) {
                    current.copy(wrongNoteMidi = null, wrongNoteLabel = null)
                } else {
                    current
                }
            }
        }
    }

    private fun finalizeLesson(
        lesson: PianoLesson,
        correctCount: Int,
        errorCount: Int,
        bestRunStreak: Int
    ) {
        val attempts = (correctCount + errorCount).coerceAtLeast(1)
        val accuracy = ((correctCount.toFloat() / attempts.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val stars = when {
            accuracy >= 92 -> 3
            accuracy >= 75 -> 2
            else -> 1
        }
        val xpEarned = 25 + (stars * 15) + (bestRunStreak * 2)

        _uiState.update {
            it.copy(
                completionSummary = LessonCompletionSummary(
                    lessonTitle = lesson.title,
                    accuracyPercent = accuracy,
                    stars = stars,
                    bestStreak = bestRunStreak,
                    xpEarned = xpEarned,
                    syncedToCloud = false
                )
            )
        }

        if (isGuest || cloudRepository == null) {
            _uiState.update { current ->
                val prev = current.progressByLessonId[lesson.id]
                val updatedRecord = LessonProgressRecord(
                    id = lesson.id,
                    userId = "guest",
                    lessonId = lesson.id,
                    bestAccuracy = maxOf(prev?.bestAccuracy ?: 0, accuracy),
                    stars = maxOf(prev?.stars ?: 0, stars),
                    completions = (prev?.completions ?: 0) + 1,
                    bestStreak = maxOf(prev?.bestStreak ?: 0, bestRunStreak)
                )
                current.copy(
                    totalXp = current.totalXp + xpEarned,
                    cloudBestStreak = maxOf(current.cloudBestStreak, bestRunStreak),
                    progressByLessonId = current.progressByLessonId + (lesson.id to updatedRecord)
                )
            }
            return
        }

        viewModelScope.launch {
            val result = cloudRepository.recordLessonCompletion(
                lessonId = lesson.id,
                accuracyPercent = accuracy,
                starsEarned = stars,
                bestRunStreak = bestRunStreak,
                xpEarned = xpEarned,
                fallbackDisplayName = userDisplayName
            )
            _uiState.update { current ->
                val summary = current.completionSummary
                if (summary != null) {
                    current.copy(
                        completionSummary = summary.copy(syncedToCloud = result.isSuccess),
                        cloudSyncError = result.exceptionOrNull()?.localizedMessage
                    )
                } else {
                    current
                }
            }
        }
    }

    fun selectLesson(lesson: PianoLesson) {
        songPreviewPlayer.stop()
        wrongHighlightJob?.cancel()
        correctFlashJob?.cancel()
        lastWrongMidi = null
        _uiState.update {
            it.copy(
                currentLesson = lesson,
                currentBeat = 0f,
                activeNoteIndex = 0,
                completedNoteIndices = emptySet(),
                phase = PracticePhase.SCROLLING,
                correctFlashMidi = null,
                wrongNoteMidi = null,
                wrongNoteLabel = null,
                visibleStartMidi = lesson.visibleStartMidi,
                visibleEndMidi = lesson.visibleEndMidi,
                correctCount = 0,
                errorCount = 0,
                currentStreak = 0,
                bestRunStreak = 0,
                completionSummary = null
            )
        }
    }

    fun restartCurrentLesson() {
        selectLesson(_uiState.value.currentLesson)
    }

    fun advanceToNextLesson() {
        val next = LessonRepository.getNextLesson(
            currentLessonId = _uiState.value.currentLesson.id,
            extraImported = _uiState.value.importedSongs
        )
        selectLesson(next)
    }

    fun dismissCompletionModal() {
        _uiState.update { it.copy(completionSummary = null) }
    }

    fun shiftVisibleOctave(deltaSemitones: Int) {
        _uiState.update { state ->
            val span = (state.visibleEndMidi - state.visibleStartMidi).coerceAtLeast(12)
            val newStart = (state.visibleStartMidi + deltaSemitones)
                .coerceIn(MusicalNote.MIN_MIDI, MusicalNote.MAX_MIDI - span)
            val newEnd = (newStart + span).coerceAtMost(MusicalNote.MAX_MIDI)
            state.copy(visibleStartMidi = newStart, visibleEndMidi = newEnd)
        }
    }

    fun updateCalibrationLive(
        noiseGateRms: Float,
        stabilityFrames: Int,
        touchSynthEnabled: Boolean,
        microphoneEnabled: Boolean
    ) {
        val clampedRms = noiseGateRms.coerceIn(0.004f, 0.25f)
        val clampedFrames = stabilityFrames.coerceIn(2, 5)
        compositeSource?.updateNoiseGateRms(clampedRms)
        compositeSource?.updateStabilityFrames(clampedFrames)
        compositeSource?.setSynthesizerEnabled(touchSynthEnabled)
        val shouldRunMic = microphoneEnabled && _uiState.value.hasMicPermission
        compositeSource?.setMicrophoneEnabled(shouldRunMic)

        _uiState.update {
            it.copy(
                noiseGateRms = clampedRms,
                stabilityFrames = clampedFrames,
                touchSynthEnabled = touchSynthEnabled,
                microphoneEnabled = microphoneEnabled
            )
        }
    }

    fun persistCalibrationSettings() {
        val repo = cloudRepository ?: return
        if (isGuest) return
        val state = _uiState.value
        viewModelScope.launch {
            val result = repo.saveCalibrationSettings(
                noiseGateRms = state.noiseGateRms,
                stabilityFrames = state.stabilityFrames,
                touchSynthEnabled = state.touchSynthEnabled,
                microphoneEnabled = state.microphoneEnabled,
                fallbackDisplayName = userDisplayName
            )
            if (result.isFailure) {
                _uiState.update {
                    it.copy(cloudSyncError = result.exceptionOrNull()?.localizedMessage)
                }
            }
        }
    }

    fun toggleMicrophoneQuick() {
        val state = _uiState.value
        val nextMic = !state.microphoneEnabled
        updateCalibrationLive(
            noiseGateRms = state.noiseGateRms,
            stabilityFrames = state.stabilityFrames,
            touchSynthEnabled = state.touchSynthEnabled,
            microphoneEnabled = nextMic
        )
        persistCalibrationSettings()
    }

    fun stopAudioForSignOut() {
        noteInputSource.stop()
        songPreviewPlayer.stop()
    }

    override fun onCleared() {
        super.onCleared()
        songPreviewPlayer.release()
        noteInputSource.release()
    }

    companion object {
        const val WRONG_NOTE_HIGHLIGHT_DURATION_MS = 1000L
        const val WRONG_NOTE_COOLDOWN_MS = 650L
    }
}
