package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LessonProgressRecord
import com.example.data.LessonRepository
import com.example.model.CurriculumLevel
import com.example.model.LessonCategory
import com.example.model.PianoLesson
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoCoralDark
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoEmeraldDark
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoGoldDark
import com.example.ui.theme.DuoSky
import com.example.ui.theme.DuoSkyDark
import com.example.ui.theme.DuoViolet
import com.example.ui.theme.DuoVioletDark
import com.example.viewmodel.PianoPracticeUiState
import com.example.viewmodel.TranscriptionUiState
import com.example.viewmodel.TranscriptionViewModel

/**
 * Pantalla principal en orientación VERTICAL (Portrait) estilo Duolingo.
 * - Pestaña 1 ("Ruta Pro"): Plan de aprendizaje de teclado "De Dummy a Pro" en 5 Niveles.
 * - Pestaña 2 ("Práctica"): Catálogo de 100+ canciones con botón de escucha (preview) e importador MusicXML/MEI/MIDI.
 * - Pestaña 3 ("Transcribir"): Estudio nativo de transcripción en vivo por micrófono y modo archivo.
 */
@Composable
fun HomeHubScreen(
    uiState: PianoPracticeUiState,
    transcriptionUiState: TranscriptionUiState,
    transcriptionViewModel: TranscriptionViewModel,
    displayName: String,
    isGuestMode: Boolean,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onStartLesson: (PianoLesson) -> Unit,
    onPracticeTranscribedLesson: (PianoLesson) -> Unit,
    onTogglePreview: (PianoLesson) -> Unit,
    onOpenImportScore: () -> Unit,
    onDeleteImportedSong: (String) -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenAccount: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                color = colors.surface,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = DuoEmerald,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier
                                    .padding(6.dp)
                                    .size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = if (isGuestMode) stringResource(R.string.guest_mode_badge) else displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isGuestMode) DuoSky else colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Surface(
                            color = colors.tertiaryContainer,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = DuoGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${uiState.totalXp} XP",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onTertiaryContainer
                                )
                            }
                        }

                        // Botón rápido Modo Claro / Oscuro
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("home_theme_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = stringResource(
                                    if (isDarkTheme) R.string.theme_toggle_to_light_cd
                                    else R.string.theme_toggle_to_dark_cd
                                ),
                                tint = if (isDarkTheme) DuoGold else DuoSky,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = onOpenCalibration,
                            modifier = Modifier.testTag("home_calibrate_button")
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
                            modifier = Modifier.testTag("home_account_button")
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
        },
        bottomBar = {
            NavigationBar(
                containerColor = colors.surface,
                tonalElevation = 4.dp,
                windowInsets = WindowInsets.navigationBars
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = {
                        if (selectedTab == 2) transcriptionViewModel.stopAllAudio()
                        selectedTab = 0
                    },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == 0) Icons.Filled.School else Icons.Outlined.School,
                            contentDescription = stringResource(R.string.nav_tab_lessons)
                        )
                    },
                    label = { Text(stringResource(R.string.nav_tab_lessons)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.onPrimaryContainer,
                        selectedTextColor = colors.onPrimaryContainer,
                        indicatorColor = colors.primaryContainer,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("nav_tab_lessons")
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = {
                        if (selectedTab == 2) transcriptionViewModel.stopAllAudio()
                        selectedTab = 1
                    },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == 1) Icons.Filled.LibraryMusic else Icons.Outlined.LibraryMusic,
                            contentDescription = stringResource(R.string.nav_tab_practice)
                        )
                    },
                    label = { Text("${stringResource(R.string.nav_tab_practice)} (${uiState.catalogSongs.size})") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.onSecondaryContainer,
                        selectedTextColor = colors.onSecondaryContainer,
                        indicatorColor = colors.secondaryContainer,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("nav_tab_practice")
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == 2) Icons.Filled.GraphicEq else Icons.Outlined.GraphicEq,
                            contentDescription = stringResource(R.string.nav_tab_transcribe)
                        )
                    },
                    label = { Text(stringResource(R.string.nav_tab_transcribe)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.onTertiaryContainer,
                        selectedTextColor = colors.onTertiaryContainer,
                        indicatorColor = colors.tertiaryContainer,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("nav_tab_transcribe")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("home_hub_screen")
        ) {
            when (selectedTab) {
                0 -> DuolingoCurriculumPathTab(
                    uiState = uiState,
                    isDarkTheme = isDarkTheme,
                    onStartLesson = onStartLesson,
                    onTogglePreview = onTogglePreview
                )
                1 -> PracticeCatalogContent(
                    songs = uiState.catalogSongs,
                    currentLessonId = uiState.currentLesson.id,
                    progressByLessonId = uiState.progressByLessonId,
                    previewPlayingSongId = uiState.previewPlayingSongId,
                    previewProgress = uiState.previewProgress,
                    onSelectSong = onStartLesson,
                    onTogglePreview = onTogglePreview,
                    onOpenImportScore = onOpenImportScore,
                    onDeleteImportedSong = onDeleteImportedSong,
                    showStandaloneTopBar = false
                )
                else -> TranscriptionStudioScreen(
                    uiState = transcriptionUiState,
                    viewModel = transcriptionViewModel,
                    onPracticeLesson = onPracticeTranscribedLesson
                )
            }
        }
    }
}

private fun levelPalette(levelNumber: Int): Pair<Color, Color> {
    return when (levelNumber) {
        1 -> DuoEmerald to DuoEmeraldDark
        2 -> DuoSky to DuoSkyDark
        3 -> DuoViolet to DuoVioletDark
        4 -> DuoGold to DuoGoldDark
        else -> DuoCoral to DuoCoralDark
    }
}

@Composable
private fun DuolingoCurriculumPathTab(
    uiState: PianoPracticeUiState,
    isDarkTheme: Boolean,
    onStartLesson: (PianoLesson) -> Unit,
    onTogglePreview: (PianoLesson) -> Unit
) {
    val colors = MaterialTheme.colorScheme

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("duolingo_curriculum_path")
    ) {
        // Tarjeta Hero de bienvenida al plan Dummy -> Pro
        item(key = "hero_banner") {
            val heroGradient = if (isDarkTheme) {
                Brush.linearGradient(listOf(Color(0xFF1D3620), Color(0xFF163244)))
            } else {
                Brush.linearGradient(listOf(Color(0xFFEBFFDB), Color(0xFFE0F7FF)))
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(2.dp, DuoEmerald),
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroGradient)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_notaflow_mascot_1797746771615),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(86.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.home_path_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface
                        )
                        Text(
                            text = stringResource(R.string.home_path_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ScreenRotation,
                                contentDescription = null,
                                tint = DuoEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.home_landscape_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryContainer
                            )
                        }
                        Button(
                            onClick = { onStartLesson(uiState.currentLesson) },
                            colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("home_continue_practice_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${stringResource(R.string.home_continue_cta)}: ${uiState.currentLesson.title}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        // Los 5 Niveles estilo unidades Duolingo (Nivel 1 -> Nivel 5)
        LessonRepository.curriculumLevels.forEach { level ->
            val levelLessons = uiState.allLessons.filter { it.levelNumber == level.number }
            val completedInLevel = levelLessons.count { uiState.progressByLessonId.containsKey(it.id) }
            val (accent, accentDark) = levelPalette(level.number)

            item(key = "unit_header_${level.number}") {
                Spacer(modifier = Modifier.height(4.dp))
                DuolingoUnitBanner(
                    level = level,
                    completedCount = completedInLevel,
                    totalCount = levelLessons.size,
                    accent = accent,
                    accentDark = accentDark
                )
            }

            itemsIndexed(levelLessons, key = { _, lesson -> lesson.id }) { idx, lesson ->
                val record = uiState.progressByLessonId[lesson.id]
                val isPreviewing = uiState.previewPlayingSongId == lesson.id
                // Desplazamiento zigzag sutil estilo camino Duolingo
                val startIndent = when (idx % 3) {
                    1 -> 14.dp
                    2 -> 6.dp
                    else -> 0.dp
                }
                val endIndent = when (idx % 3) {
                    1 -> 0.dp
                    2 -> 14.dp
                    else -> 8.dp
                }
                DuolingoLessonNodeCard(
                    stepNumber = idx + 1,
                    lesson = lesson,
                    record = record,
                    isCurrent = lesson.id == uiState.currentLesson.id,
                    isPreviewing = isPreviewing,
                    previewProgress = if (isPreviewing) uiState.previewProgress else 0f,
                    accent = accent,
                    accentDark = accentDark,
                    onStart = { onStartLesson(lesson) },
                    onTogglePreview = { onTogglePreview(lesson) },
                    modifier = Modifier.padding(start = startIndent, end = endIndent)
                )
            }
        }
    }
}

@Composable
private fun DuolingoUnitBanner(
    level: CurriculumLevel,
    completedCount: Int,
    totalCount: Int,
    accent: Color,
    accentDark: Color
) {
    val contentColor = if (level.number == 4) Color(0xFF2B1F00) else Color.White
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(accentDark)
            .padding(bottom = 4.dp)
            .testTag("curriculum_unit_${level.number}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(accent)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = contentColor.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "NIVEL ${level.number}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    color = contentColor.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lesson_level_progress, completedCount, totalCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = level.title.substringAfter(": "),
                style = MaterialTheme.typography.titleLarge,
                color = contentColor
            )
            Text(
                text = level.objective,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.90f)
            )
        }
    }
}

@Composable
private fun DuolingoLessonNodeCard(
    stepNumber: Int,
    lesson: PianoLesson,
    record: LessonProgressRecord?,
    isCurrent: Boolean,
    isPreviewing: Boolean,
    previewProgress: Float,
    accent: Color,
    accentDark: Color,
    onStart: () -> Unit,
    onTogglePreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isCompleted = record != null
    val isClassic = lesson.category == LessonCategory.CLASSIC
    val nodeBg = if (isClassic) DuoGold else accent
    val nodeLip = if (isClassic) DuoGoldDark else accentDark
    val nodeText = if (isClassic || lesson.levelNumber == 4) Color(0xFF2B1F00) else Color.White

    Surface(
        color = if (isCurrent) colors.primaryContainer else colors.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = if (isCurrent) 2.dp else 1.4.dp,
            color = if (isCurrent) accent else colors.outline
        ),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onStart)
            .testTag("home_lesson_card_${lesson.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Medallón circular 3D estilo Duolingo
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(nodeLip)
                    .padding(bottom = 4.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(nodeBg)
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = nodeText,
                            modifier = Modifier.size(24.dp)
                        )
                    } else {
                        Text(
                            text = stepNumber.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            color = nodeText
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = lesson.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isClassic) {
                        Surface(
                            color = colors.tertiaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.lessons_category_classic),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = lesson.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (lesson.lessonTip.isNotBlank()) {
                    Text(
                        text = lesson.lessonTip,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isCurrent) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        val stars = record?.stars ?: 0
                        for (s in 1..3) {
                            Icon(
                                imageVector = if (s <= stars) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = if (s <= stars) DuoGold else colors.outline,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Text(
                        text = if (record != null) {
                            stringResource(R.string.lessons_best_accuracy, record.bestAccuracy)
                        } else {
                            "${lesson.bpm} BPM • ${lesson.notes.size} notas"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (record != null) DuoEmerald else colors.onSurfaceVariant
                    )
                }
            }

            // Botón de escucha rápida (48.dp) para oír cómo suena la lección
            Box(contentAlignment = Alignment.Center) {
                if (isPreviewing) {
                    CircularProgressIndicator(
                        progress = { previewProgress },
                        color = DuoSky,
                        trackColor = colors.outline.copy(alpha = 0.35f),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(44.dp)
                    )
                }
                IconButton(
                    onClick = onTogglePreview,
                    modifier = Modifier.testTag("lesson_preview_button_${lesson.id}")
                ) {
                    Icon(
                        imageVector = if (isPreviewing) Icons.Default.Stop else Icons.Default.VolumeUp,
                        contentDescription = stringResource(
                            if (isPreviewing) R.string.preview_stop_cd else R.string.preview_play_cd
                        ),
                        tint = if (isPreviewing) DuoCoral else DuoSky,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
