package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.LessonProgressRecord
import com.example.model.PianoLesson
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import com.example.ui.theme.DuoViolet
import com.example.viewmodel.LessonCompletionSummary
import com.example.viewmodel.PianoPracticeUiState

@Composable
fun LessonPickerDialog(
    lessons: List<PianoLesson>,
    currentLessonId: String,
    progressByLessonId: Map<String, LessonProgressRecord>,
    previewPlayingSongId: String?,
    onTogglePreview: (PianoLesson) -> Unit,
    onSelectLesson: (PianoLesson) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.dp, colors.outline),
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .widthIn(max = 600.dp)
                .fillMaxHeight(0.88f)
                .testTag("lesson_picker_dialog")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.lessons_dialog_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("lesson_picker_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = colors.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(lessons, key = { it.id }) { lesson ->
                        val record = progressByLessonId[lesson.id]
                        val selected = lesson.id == currentLessonId
                        val isPreviewing = previewPlayingSongId == lesson.id
                        val levelColor = when (lesson.levelNumber) {
                            1 -> DuoEmerald
                            2 -> DuoSky
                            3 -> DuoViolet
                            4 -> DuoGold
                            else -> DuoCoral
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) colors.primaryContainer else colors.surfaceVariant,
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) DuoEmerald else colors.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelectLesson(lesson) }
                                .testTag("lesson_card_${lesson.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(levelColor.copy(alpha = 0.2f))
                                    ) {
                                        Text(
                                            text = "N${lesson.levelNumber}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = if (lesson.levelNumber == 4) colors.onTertiaryContainer else levelColor
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = lesson.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.onSurface
                                        )
                                        Text(
                                            text = lesson.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconButton(
                                        onClick = { onTogglePreview(lesson) }
                                    ) {
                                        Icon(
                                            imageVector = if (isPreviewing) Icons.Default.Stop else Icons.Default.VolumeUp,
                                            contentDescription = stringResource(
                                                if (isPreviewing) R.string.preview_stop_cd else R.string.preview_play_cd
                                            ),
                                            tint = if (isPreviewing) DuoCoral else DuoSky,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            val earnedStars = record?.stars ?: 0
                                            for (s in 1..3) {
                                                Icon(
                                                    imageVector = if (s <= earnedStars) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                                    contentDescription = null,
                                                    tint = if (s <= earnedStars) DuoGold else colors.outline,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (record != null) {
                                                stringResource(R.string.lessons_best_accuracy, record.bestAccuracy)
                                            } else {
                                                stringResource(R.string.lessons_not_played)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (record != null) DuoEmerald else colors.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CalibrationDialog(
    uiState: PianoPracticeUiState,
    onUpdateLive: (Float, Int, Boolean, Boolean) -> Unit,
    onSaveAndClose: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.dp, colors.outline),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 560.dp)
                .testTag("calibration_dialog")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = DuoSky,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = stringResource(R.string.calibration_dialog_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.onSurface
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("calibration_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = colors.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Medidor RMS en vivo con marca del umbral Noise Gate
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.calibration_rms_live),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onSurface
                        )
                        Text(
                            text = "RMS: ${"%.3f".format(uiState.liveRms)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (uiState.liveRms >= uiState.noiseGateRms) DuoEmerald else colors.onSurfaceVariant
                        )
                    }

                    val normalizedRms = (uiState.liveRms / 0.25f).coerceIn(0f, 1f)
                    val normalizedGate = (uiState.noiseGateRms / 0.25f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(18.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(normalizedRms)
                                .fillMaxHeight()
                                .background(
                                    if (uiState.liveRms >= uiState.noiseGateRms) DuoEmerald else DuoSky
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(normalizedGate)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(DuoCoral)
                            )
                        }
                    }
                }

                // Deslizador de Noise Gate RMS
                Column {
                    Text(
                        text = stringResource(R.string.calibration_noise_gate, uiState.noiseGateRms),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                    Slider(
                        value = uiState.noiseGateRms,
                        onValueChange = { newGate ->
                            onUpdateLive(
                                newGate,
                                uiState.stabilityFrames,
                                uiState.touchSynthEnabled,
                                uiState.microphoneEnabled
                            )
                        },
                        valueRange = 0.005f..0.18f,
                        colors = SliderDefaults.colors(
                            thumbColor = DuoEmerald,
                            activeTrackColor = DuoEmerald
                        ),
                        modifier = Modifier.testTag("noise_gate_slider")
                    )
                    Text(
                        text = stringResource(R.string.calibration_noise_gate_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }

                // Selector de ventanas consecutivas (estabilidad)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.calibration_stability_label, uiState.stabilityFrames),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4).forEach { frames ->
                            FilterChip(
                                selected = uiState.stabilityFrames == frames,
                                onClick = {
                                    onUpdateLive(
                                        uiState.noiseGateRms,
                                        frames,
                                        uiState.touchSynthEnabled,
                                        uiState.microphoneEnabled
                                    )
                                },
                                label = { Text("${frames}x") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.primaryContainer,
                                    selectedLabelColor = colors.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("stability_chip_$frames")
                            )
                        }
                    }
                }

                // Toggles de micrófono y sintetizador táctil
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.calibration_mic_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.microphoneEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateLive(
                                    uiState.noiseGateRms,
                                    uiState.stabilityFrames,
                                    uiState.touchSynthEnabled,
                                    enabled
                                )
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = DuoEmerald),
                            modifier = Modifier.testTag("calibration_mic_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.calibration_synth_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.touchSynthEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateLive(
                                    uiState.noiseGateRms,
                                    uiState.stabilityFrames,
                                    enabled,
                                    uiState.microphoneEnabled
                                )
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = DuoSky),
                            modifier = Modifier.testTag("calibration_synth_switch")
                        )
                    }
                }

                Button(
                    onClick = onSaveAndClose,
                    colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("calibration_save_button")
                ) {
                    Text(
                        text = stringResource(R.string.calibration_save),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
fun LessonCompletionDialog(
    summary: LessonCompletionSummary,
    isGuestMode: Boolean,
    onRepeat: () -> Unit,
    onNextLesson: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.dp, DuoEmerald),
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .widthIn(max = 560.dp)
                .testTag("completion_dialog")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_notaflow_mascot_1797746771615),
                    contentDescription = stringResource(R.string.completion_title),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(20.dp))
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.completion_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = DuoEmerald
                    )
                    Text(
                        text = summary.lessonTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (s in 1..3) {
                            Icon(
                                imageVector = if (s <= summary.stars) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = if (s <= summary.stars) DuoGold else colors.outline,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatBadge(
                            label = stringResource(R.string.completion_accuracy_label),
                            value = "${summary.accuracyPercent}%",
                            tint = colors.primaryContainer,
                            textColor = colors.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        StatBadge(
                            label = stringResource(R.string.completion_streak_label),
                            value = "${summary.bestStreak}",
                            tint = colors.secondaryContainer,
                            textColor = colors.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        StatBadge(
                            label = stringResource(R.string.completion_xp_label),
                            value = "+${summary.xpEarned}",
                            tint = colors.tertiaryContainer,
                            textColor = colors.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (summary.syncedToCloud || isGuestMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = if (isGuestMode) DuoSky else DuoEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    if (isGuestMode) R.string.completion_guest_local
                                    else R.string.completion_synced
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isGuestMode) DuoSky else DuoEmerald
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRepeat,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("completion_repeat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.completion_repeat))
                        }

                        Button(
                            onClick = onNextLesson,
                            colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("completion_next_button")
                        ) {
                            Text(text = stringResource(R.string.completion_next))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBadge(
    label: String,
    value: String,
    tint: Color,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = tint,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AccountDialog(
    displayName: String,
    email: String?,
    isGuestMode: Boolean,
    isDarkTheme: Boolean,
    totalXp: Int,
    completedLessonsCount: Int,
    onToggleTheme: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.dp, colors.outline),
            modifier = Modifier
                .widthIn(max = 440.dp)
                .testTag("account_dialog")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.account_dialog_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = colors.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface
                    )
                    if (isGuestMode) {
                        Surface(
                            color = colors.secondaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.guest_mode_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                if (isGuestMode) {
                    Text(
                        text = stringResource(R.string.guest_account_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                } else if (!email.isNullOrBlank()) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = colors.tertiaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = DuoGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.account_xp_total, totalXp),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onTertiaryContainer
                            )
                        }
                    }

                    Surface(color = colors.primaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = DuoEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.account_completed_count, completedLessonsCount),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onPrimaryContainer
                            )
                        }
                    }
                }

                // Selector de Modo Oscuro / Modo Claro
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                                contentDescription = null,
                                tint = if (isDarkTheme) DuoGold else DuoSky,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.theme_mode_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = stringResource(
                                        if (isDarkTheme) R.string.theme_mode_dark else R.string.theme_mode_light
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = isDarkTheme,
                            onCheckedChange = { onToggleTheme() },
                            colors = SwitchDefaults.colors(checkedTrackColor = DuoSky),
                            modifier = Modifier.testTag("account_dark_mode_switch")
                        )
                    }
                }

                if (isGuestMode) {
                    Button(
                        onClick = onSignInWithGoogle,
                        colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("guest_upgrade_google_button")
                    ) {
                        Text(
                            text = stringResource(R.string.guest_sign_in_cta),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.5.dp, DuoCoral),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        tint = DuoCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.account_sign_out),
                        color = DuoCoral
                    )
                }
            }
        }
    }
}
