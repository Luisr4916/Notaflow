package com.example

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.audio.CompositeNoteInputSource
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutUser
import com.example.data.CloudProgressRepository
import com.example.data.CustomSongStore
import com.example.data.ThemePreferences
import com.example.model.NoteInputOrigin
import com.example.ui.AccountDialog
import com.example.ui.AuthScreen
import com.example.ui.CalibrationDialog
import com.example.ui.HomeHubScreen
import com.example.ui.ImportScoreDialog
import com.example.ui.LessonCompletionDialog
import com.example.ui.LessonPickerDialog
import com.example.ui.PianoKeyboardView
import com.example.ui.PianoRollCanvas
import com.example.ui.PracticeCatalogScreen
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import com.example.ui.theme.NotaFlowTheme
import com.example.viewmodel.PianoPracticeUiState
import com.example.viewmodel.PianoPracticeViewModel
import com.example.viewmodel.TranscriptionViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {

    private var isPianoLandscapeMode: Boolean = false
    private var isDarkThemeActive: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val themePrefs = ThemePreferences(this)
        isDarkThemeActive = themePrefs.isDarkTheme(defaultDark = false)

        enableEdgeToEdge()
        applyScreenMode(pianoLandscape = false)

        setContent {
            var isDarkTheme by remember { mutableStateOf(isDarkThemeActive) }

            LaunchedEffect(isDarkTheme) {
                isDarkThemeActive = isDarkTheme
                themePrefs.setDarkTheme(isDarkTheme)
                applySystemBars(immersive = isPianoLandscapeMode, darkTheme = isDarkTheme)
            }

            NotaFlowTheme(darkTheme = isDarkTheme) {
                NotaFlowRoot(
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = { isDarkTheme = !isDarkTheme },
                    onPianoLandscapeModeChanged = { inPianoMode ->
                        applyScreenMode(pianoLandscape = inPianoMode)
                    }
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applySystemBars(immersive = isPianoLandscapeMode, darkTheme = isDarkThemeActive)
        }
    }

    /**
     * Alterna dinámicamente la orientación y el modo inmersivo:
     * - Menús / Inicio / Catálogo: vertical (PORTRAIT) con barras del sistema visibles.
     * - Práctica con piano/teclado: horizontal (SENSOR_LANDSCAPE), fullscreen inmersivo y pantalla siempre encendida.
     */
    private fun applyScreenMode(pianoLandscape: Boolean) {
        isPianoLandscapeMode = pianoLandscape
        if (pianoLandscape) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        applySystemBars(immersive = pianoLandscape, darkTheme = isDarkThemeActive)
    }

    private fun applySystemBars(immersive: Boolean, darkTheme: Boolean) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        val lightBars = !immersive && !darkTheme
        controller.isAppearanceLightStatusBars = lightBars
        controller.isAppearanceLightNavigationBars = lightBars
        if (immersive) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun NotaFlowRoot(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onPianoLandscapeModeChanged: (Boolean) -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isGuestSession by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                isGuestSession = false
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    if (currentUser == null && !isGuestSession) {
        LaunchedEffect(Unit) {
            onPianoLandscapeModeChanged(false)
        }
        AuthScreen(
            isDarkTheme = isDarkTheme,
            onToggleTheme = onToggleTheme,
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
                isGuestSession = false
            },
            onContinueAsGuest = {
                isGuestSession = true
            }
        )
    } else if (currentUser != null) {
        val user = currentUser!!
        val uid = user.uid
        key(uid) {
            PracticeStudioHost(
                userId = uid,
                displayName = user.displayName ?: "Pianista",
                email = user.email,
                isGuestMode = false,
                isDarkTheme = isDarkTheme,
                onToggleTheme = onToggleTheme,
                onExitGuestMode = {},
                onPianoLandscapeModeChanged = onPianoLandscapeModeChanged
            )
        }
    } else {
        // Sesión de invitado puramente local (sin llamadas a Firestore ni autenticación en la nube)
        key("guest_session") {
            PracticeStudioHost(
                userId = null,
                displayName = stringResource(R.string.guest_display_name),
                email = null,
                isGuestMode = true,
                isDarkTheme = isDarkTheme,
                onToggleTheme = onToggleTheme,
                onExitGuestMode = { isGuestSession = false },
                onPianoLandscapeModeChanged = onPianoLandscapeModeChanged
            )
        }
    }
}

@Composable
private fun PracticeStudioHost(
    userId: String?,
    displayName: String,
    email: String?,
    isGuestMode: Boolean,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onExitGuestMode: () -> Unit,
    onPianoLandscapeModeChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val sessionKey = userId ?: "guest_session"
    val viewModel: PianoPracticeViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                PianoPracticeViewModel(
                    userId = userId,
                    userDisplayName = displayName,
                    noteInputSource = CompositeNoteInputSource(),
                    cloudRepository = if (!isGuestMode && !userId.isNullOrBlank()) {
                        CloudProgressRepository(context.applicationContext)
                    } else {
                        null
                    },
                    customSongStore = CustomSongStore(context.applicationContext)
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val transcriptionViewModel: TranscriptionViewModel = viewModel(
        key = "${sessionKey}_transcriber",
        factory = viewModelFactory {
            initializer {
                TranscriptionViewModel(context.applicationContext)
            }
        }
    )
    val transcriptionUiState by transcriptionViewModel.uiState.collectAsStateWithLifecycle()

    // false = Inicio vertical (Ruta Pro + Catálogo + Transcribir); true = Estudio de piano en horizontal
    var isInPianoPractice by rememberSaveable { mutableStateOf(false) }
    var showLessonPicker by remember { mutableStateOf(false) }
    var showPracticeCatalogOverlay by remember { mutableStateOf(false) }
    var showImportScoreDialog by remember { mutableStateOf(false) }
    var showCalibrationDialog by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }

    // Cambiar a horizontal automáticamente solo cuando se usa el piano/teclado
    val shouldUseLandscape = isInPianoPractice && !showPracticeCatalogOverlay
    LaunchedEffect(shouldUseLandscape) {
        if (shouldUseLandscape) {
            transcriptionViewModel.stopAllAudio()
        }
        onPianoLandscapeModeChanged(shouldUseLandscape)
    }

    var micPermissionRequested by remember { mutableStateOf(false) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onMicPermissionChanged(granted)
    }

    val needsLiveAudio = shouldUseLandscape || showCalibrationDialog
    LaunchedEffect(needsLiveAudio) {
        val alreadyGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (needsLiveAudio) {
            transcriptionViewModel.stopAllAudio()
            if (alreadyGranted) {
                viewModel.onMicPermissionChanged(true)
            } else if (!micPermissionRequested) {
                micPermissionRequested = true
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            viewModel.onAppPaused()
        }
    }

    DisposableEffect(lifecycleOwner, needsLiveAudio) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (needsLiveAudio) viewModel.onAppResumed()
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.onAppPaused()
                    transcriptionViewModel.stopAllAudio()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Bucle de animación de 60fps activo únicamente mientras se practica en el piano
    LaunchedEffect(viewModel, shouldUseLandscape) {
        if (!shouldUseLandscape) return@LaunchedEffect
        var lastFrameNanos = withFrameNanos { it }
        while (true) {
            val frameNanos = withFrameNanos { it }
            val deltaSeconds = (frameNanos - lastFrameNanos) / 1_000_000_000f
            lastFrameNanos = frameNanos
            viewModel.onFrameTick(deltaSeconds)
        }
    }

    val colors = MaterialTheme.colorScheme

    if (!isInPianoPractice) {
        HomeHubScreen(
            uiState = uiState,
            transcriptionUiState = transcriptionUiState,
            transcriptionViewModel = transcriptionViewModel,
            displayName = displayName,
            isGuestMode = isGuestMode,
            isDarkTheme = isDarkTheme,
            onToggleTheme = onToggleTheme,
            onStartLesson = { lesson ->
                transcriptionViewModel.stopAllAudio()
                viewModel.selectLesson(lesson)
                showPracticeCatalogOverlay = false
                isInPianoPractice = true
            },
            onPracticeTranscribedLesson = { lesson ->
                transcriptionViewModel.stopAllAudio()
                viewModel.addImportedSong(lesson)
                viewModel.selectLesson(lesson)
                showPracticeCatalogOverlay = false
                isInPianoPractice = true
            },
            onTogglePreview = { lesson -> viewModel.toggleSongPreview(lesson) },
            onOpenImportScore = {
                viewModel.stopSongPreview()
                showImportScoreDialog = true
            },
            onDeleteImportedSong = { id -> viewModel.deleteImportedSong(id) },
            onOpenCalibration = {
                transcriptionViewModel.stopAllAudio()
                showCalibrationDialog = true
            },
            onOpenAccount = { showAccountDialog = true }
        )
    } else if (showPracticeCatalogOverlay) {
        PracticeCatalogScreen(
            songs = uiState.catalogSongs,
            currentLessonId = uiState.currentLesson.id,
            progressByLessonId = uiState.progressByLessonId,
            previewPlayingSongId = uiState.previewPlayingSongId,
            previewProgress = uiState.previewProgress,
            onSelectSong = { song ->
                viewModel.selectLesson(song)
                showPracticeCatalogOverlay = false
            },
            onTogglePreview = { song -> viewModel.toggleSongPreview(song) },
            onOpenImportScore = {
                viewModel.stopSongPreview()
                showImportScoreDialog = true
            },
            onDeleteImportedSong = { id -> viewModel.deleteImportedSong(id) },
            onClose = {
                viewModel.stopSongPreview()
                showPracticeCatalogOverlay = false
            }
        )
    } else {
        // Estudio de práctica con piano/teclado en HORIZONTAL inmersivo
        BackHandler {
            viewModel.onAppPaused()
            isInPianoPractice = false
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("practice_studio_screen")
        ) {
            TopPracticeBar(
                uiState = uiState,
                onBackToHome = {
                    viewModel.onAppPaused()
                    isInPianoPractice = false
                },
                onOpenLessonPicker = { showLessonPicker = true },
                onOpenPracticeCatalog = {
                    viewModel.stopSongPreview()
                    showPracticeCatalogOverlay = true
                },
                onTogglePreviewCurrent = { viewModel.toggleSongPreview(uiState.currentLesson) },
                onOpenCalibration = { showCalibrationDialog = true },
                onToggleMicrophone = {
                    if (!uiState.hasMicPermission) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        viewModel.toggleMicrophoneQuick()
                    }
                },
                onRestartLesson = { viewModel.restartCurrentLesson() },
                onOpenAccount = { showAccountDialog = true }
            )

            if (!uiState.hasMicPermission) {
                Surface(
                    color = colors.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.mic_permission_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onTertiaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("request_mic_permission_button")
                        ) {
                            Text(
                                text = stringResource(R.string.mic_permission_allow),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            // División vertical 65% Lluvia de Notas / 35% Teclado de Piano
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                PianoRollCanvas(
                    uiState = uiState,
                    onShiftOctaveDown = { viewModel.shiftVisibleOctave(-12) },
                    onShiftOctaveUp = { viewModel.shiftVisibleOctave(12) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.65f)
                )

                PianoKeyboardView(
                    uiState = uiState,
                    onKeyPressed = { note -> viewModel.onTouchKeyPressed(note) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.35f)
                )
            }
        }
    }

    if (showLessonPicker) {
        LessonPickerDialog(
            lessons = uiState.allLessons,
            currentLessonId = uiState.currentLesson.id,
            progressByLessonId = uiState.progressByLessonId,
            previewPlayingSongId = uiState.previewPlayingSongId,
            onTogglePreview = { lesson -> viewModel.toggleSongPreview(lesson) },
            onSelectLesson = { lesson ->
                viewModel.selectLesson(lesson)
                showLessonPicker = false
            },
            onDismiss = {
                viewModel.stopSongPreview()
                showLessonPicker = false
            }
        )
    }

    if (showImportScoreDialog) {
        ImportScoreDialog(
            onImported = { importedLesson ->
                viewModel.addImportedSong(importedLesson)
                showImportScoreDialog = false
            },
            onDismiss = { showImportScoreDialog = false }
        )
    }

    if (showCalibrationDialog) {
        CalibrationDialog(
            uiState = uiState,
            onUpdateLive = { gate, frames, synth, mic ->
                viewModel.updateCalibrationLive(gate, frames, synth, mic)
            },
            onSaveAndClose = {
                viewModel.persistCalibrationSettings()
                showCalibrationDialog = false
            },
            onDismiss = { showCalibrationDialog = false }
        )
    }

    val completionSummary = uiState.completionSummary
    if (completionSummary != null && isInPianoPractice) {
        LessonCompletionDialog(
            summary = completionSummary,
            isGuestMode = isGuestMode,
            onRepeat = { viewModel.restartCurrentLesson() },
            onNextLesson = { viewModel.advanceToNextLesson() },
            onDismiss = { viewModel.dismissCompletionModal() }
        )
    }

    if (showAccountDialog) {
        AccountDialog(
            displayName = displayName,
            email = email,
            isGuestMode = isGuestMode,
            isDarkTheme = isDarkTheme,
            totalXp = uiState.totalXp,
            completedLessonsCount = uiState.progressByLessonId.size,
            onToggleTheme = onToggleTheme,
            onSignInWithGoogle = {
                showAccountDialog = false
                onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = { },
                    onAuthError = { },
                    scope = scope
                )
            },
            onSignOut = {
                showAccountDialog = false
                isInPianoPractice = false
                transcriptionViewModel.stopAllAudio()
                if (isGuestMode) {
                    viewModel.stopAudioForSignOut()
                    onExitGuestMode()
                } else {
                    signOutUser(
                        credentialManager = credentialManager,
                        scope = scope,
                        onBeforeSignOut = { viewModel.stopAudioForSignOut() }
                    )
                }
            },
            onDismiss = { showAccountDialog = false }
        )
    }
}

@Composable
private fun TopPracticeBar(
    uiState: PianoPracticeUiState,
    onBackToHome: () -> Unit,
    onOpenLessonPicker: () -> Unit,
    onOpenPracticeCatalog: () -> Unit,
    onTogglePreviewCurrent: () -> Unit,
    onOpenCalibration: () -> Unit,
    onToggleMicrophone: () -> Unit,
    onRestartLesson: () -> Unit,
    onOpenAccount: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isPreviewingCurrent = uiState.previewPlayingSongId == uiState.currentLesson.id

    Surface(
        color = colors.surface,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("top_practice_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            IconButton(
                onClick = onBackToHome,
                modifier = Modifier.testTag("piano_back_home_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back_to_home_cd),
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Selector de lección / canción actual
            Surface(
                onClick = onOpenLessonPicker,
                color = colors.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, DuoSky),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("lesson_selector_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = uiState.currentLesson.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = stringResource(R.string.top_lessons_cd),
                        tint = DuoSky,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Botón directo al catálogo de práctica
            Surface(
                onClick = onOpenPracticeCatalog,
                color = colors.tertiaryContainer,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, DuoGold),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("practice_catalog_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 9.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LibraryMusic,
                        contentDescription = stringResource(R.string.top_practice_catalog_cd),
                        tint = colors.onTertiaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.top_practice_catalog),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onTertiaryContainer,
                        maxLines = 1
                    )
                }
            }

            // Indicador en vivo de la nota escuchada
            val liveNote = uiState.liveDetectedNote
            val listeningBg = when {
                uiState.wrongNoteMidi != null -> colors.errorContainer
                liveNote != null -> colors.primaryContainer
                else -> colors.surfaceVariant
            }
            val listeningBorder = when {
                uiState.wrongNoteMidi != null -> DuoCoral
                liveNote != null -> DuoEmerald
                else -> colors.outline
            }
            Surface(
                color = listeningBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, listeningBorder),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("live_note_indicator")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    uiState.wrongNoteMidi != null -> DuoCoral
                                    liveNote != null -> DuoEmerald
                                    uiState.isMicrophoneListening -> DuoSky
                                    else -> colors.onSurfaceVariant
                                }
                            )
                    )
                    val listeningText = if (liveNote != null) {
                        "${stringResource(R.string.top_listening_prefix)} ${liveNote.note.label}"
                    } else if (!uiState.isMicrophoneListening) {
                        stringResource(R.string.top_touch_mode)
                    } else {
                        stringResource(R.string.top_listening_idle)
                    }
                    Text(
                        text = listeningText,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (uiState.wrongNoteMidi != null) DuoCoral else colors.onSurface
                    )
                    if (liveNote?.origin == NoteInputOrigin.MICROPHONE) {
                        Text(
                            text = "${liveNote.frequencyHz.toInt()}Hz",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }

            // Barra de progreso y precisión estilo Duolingo
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.top_accuracy_label, uiState.accuracyPercent),
                        style = MaterialTheme.typography.labelMedium,
                        color = DuoEmerald
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalFireDepartment,
                            contentDescription = null,
                            tint = DuoGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${uiState.currentStreak}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { uiState.progressFraction },
                    color = DuoEmerald,
                    trackColor = colors.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .testTag("lesson_progress_bar")
                )
            }

            // Escuchar cómo suena la canción actual directamente en el estudio
            IconButton(
                onClick = onTogglePreviewCurrent,
                modifier = Modifier.testTag("studio_preview_button")
            ) {
                Icon(
                    imageVector = if (isPreviewingCurrent) Icons.Default.Stop else Icons.Default.VolumeUp,
                    contentDescription = stringResource(
                        if (isPreviewingCurrent) R.string.preview_stop_cd else R.string.preview_play_cd
                    ),
                    tint = if (isPreviewingCurrent) DuoCoral else DuoSky,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onRestartLesson,
                modifier = Modifier.testTag("restart_lesson_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Replay,
                    contentDescription = stringResource(R.string.top_restart_cd),
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onToggleMicrophone,
                modifier = Modifier.testTag("toggle_mic_button")
            ) {
                Icon(
                    imageVector = if (uiState.isMicrophoneListening) Icons.Default.Mic else Icons.Default.MicOff,
                    contentDescription = stringResource(R.string.top_mic_toggle_cd),
                    tint = if (uiState.isMicrophoneListening) DuoEmerald else colors.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onOpenCalibration,
                modifier = Modifier.testTag("calibrate_mic_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = stringResource(R.string.top_calibrate_cd),
                    tint = DuoSky,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onOpenAccount,
                modifier = Modifier.testTag("account_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = stringResource(R.string.top_account_cd),
                    tint = colors.onSurface,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
