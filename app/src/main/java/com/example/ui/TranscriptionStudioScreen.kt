package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.InputLevelStatus
import com.example.model.Piano88Theory
import com.example.model.PianoLesson
import com.example.model.SuggestedHand
import com.example.model.TranscribedNote
import com.example.model.TranscriptionEngineType
import com.example.model.TranscriptionMode
import com.example.model.TranscriptionVisualTab
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import com.example.ui.theme.DuoViolet
import com.example.viewmodel.ExportFormat
import com.example.viewmodel.ModelLoadStatus
import com.example.viewmodel.TranscriptionUiState
import com.example.viewmodel.TranscriptionViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pestaña "Transcribir" integrada en NotaFlow:
 * - Modo En Vivo: micrófono crudo sin AEC/NS/AGC + pasa-altos 20 Hz + medidor VU + retraso ~1.5 s.
 * - Modo Archivo: MP3/WAV/OGG/FLAC/M4A + rango inicio/fin + guía honesta y servidor Demucs opcional.
 * - Piano Roll de 88 teclas editable (arrastrar/borrar), Pentagrama doble Sol/Fa (4/4), lista Do-Re-Mi,
 *   reproducción Grand Piano, exportación MIDI/MusicXML/TXT y botón "Practicar en NotaFlow".
 */
@Composable
fun TranscriptionStudioScreen(
    uiState: TranscriptionUiState,
    viewModel: TranscriptionViewModel,
    onPracticeLesson: (PianoLesson) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var settingsExpanded by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startLiveListening()
        } else {
            viewModel.onMicPermissionDenied()
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.selectAudioFile(uri)
        }
    }

    var pendingExportFormat by remember { mutableStateOf(ExportFormat.MIDI) }
    val exportMidiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/midi")
    ) { uri ->
        if (uri != null) viewModel.exportToUri(uri, ExportFormat.MIDI)
    }
    val exportXmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.recordare.musicxml+xml")
    ) { uri ->
        if (uri != null) viewModel.exportToUri(uri, ExportFormat.MUSIC_XML)
    }
    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) viewModel.exportToUri(uri, ExportFormat.DO_RE_MI_TXT)
    }

    fun launchExport(format: ExportFormat) {
        pendingExportFormat = format
        val slug = uiState.session.title
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "notaflow_transcripcion" }
        val filename = "$slug.${format.extension}"
        when (format) {
            ExportFormat.MIDI -> exportMidiLauncher.launch(filename)
            ExportFormat.MUSIC_XML -> exportXmlLauncher.launch(filename)
            ExportFormat.DO_RE_MI_TXT -> exportTxtLauncher.launch(filename)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("transcription_studio_screen"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Aviso honesto en una línea sobre mezclas y condiciones ideales
        item {
            Surface(
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = DuoSky,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Con voces y otros instrumentos encima la transcripción mezcla notas de todos; funciona mejor con piano solo, bocina cerca, cuarto silencioso y volumen medio sin saturar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }

        // 1b. Insignia honesta del motor activo (nunca disfraza DSP como Basic Pitch)
        item {
            val isBp = uiState.activeEngineType == TranscriptionEngineType.BASIC_PITCH
            val badgeAccent = when {
                isBp && uiState.basicPitchStatus == ModelLoadStatus.READY -> DuoEmerald
                isBp && uiState.basicPitchStatus == ModelLoadStatus.FAILED -> DuoCoral
                isBp -> DuoSky
                else -> DuoGold
            }
            val badgeStatusText = when {
                isBp && uiState.basicPitchStatus == ModelLoadStatus.LOADING -> "Cargando Basic Pitch (ONNX)..."
                isBp && uiState.basicPitchStatus == ModelLoadStatus.READY -> "Motor activo: Basic Pitch (recomendado · ONNX)"
                isBp -> "Basic Pitch no disponible (sin cambio automático)"
                else -> "Motor activo: modo DSP experimental (menor precisión)"
            }
            Surface(
                color = colors.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, badgeAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_engine_badge")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = badgeStatusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeAccent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { settingsExpanded = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Cambiar", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // 1c. Si Basic Pitch falló al cargar y sigue seleccionado: error claro + opción manual a DSP (cero cambio silencioso)
        if (uiState.activeEngineType == TranscriptionEngineType.BASIC_PITCH &&
            uiState.basicPitchStatus == ModelLoadStatus.FAILED
        ) {
            item {
                Surface(
                    color = colors.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.5.dp, DuoCoral),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("basic_pitch_load_error_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = uiState.basicPitchError
                                ?: "No se pudo cargar el modelo oficial Basic Pitch (ONNX).",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onErrorContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.preloadBasicPitchModel() },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text("Reintentar Basic Pitch", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = { viewModel.selectEngine(TranscriptionEngineType.DSP_EXPERIMENTAL) },
                                colors = ButtonDefaults.buttonColors(containerColor = DuoGold, contentColor = Color(0xFF1E293B)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("manual_fallback_dsp_button")
                            ) {
                                Text("Usar DSP experimental", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        // 2. Selector de modo principal: En Vivo vs Archivo
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModePillButton(
                    label = "En Vivo (Micrófono)",
                    icon = Icons.Default.Mic,
                    selected = uiState.mode == TranscriptionMode.LIVE,
                    accent = DuoEmerald,
                    onClick = { viewModel.setMode(TranscriptionMode.LIVE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("transcribe_mode_live_tab")
                )
                ModePillButton(
                    label = "Modo Archivo",
                    icon = Icons.Default.AudioFile,
                    selected = uiState.mode == TranscriptionMode.FILE,
                    accent = DuoSky,
                    onClick = { viewModel.setMode(TranscriptionMode.FILE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("transcribe_mode_file_tab")
                )
            }
        }

        // 3. Mensajes de error o estado reales (nunca ocultos ni simulados)
        if (uiState.errorMessage != null) {
            item {
                Surface(
                    color = colors.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.5.dp, DuoCoral),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transcribe_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Error",
                            tint = DuoCoral,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        } else if (uiState.statusMessage != null) {
            item {
                Surface(
                    color = colors.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DuoEmerald),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // 4. Panel de captura (Modo En Vivo o Modo Archivo)
        item {
            if (uiState.mode == TranscriptionMode.LIVE) {
                LiveCaptureCard(
                    uiState = uiState,
                    onToggleListen = {
                        if (uiState.isListening) {
                            viewModel.stopLiveListening()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                viewModel.startLiveListening()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }
                )
            } else {
                FileTranscriptionCard(
                    uiState = uiState,
                    onPickAudio = {
                        audioPickerLauncher.launch(
                            arrayOf(
                                "audio/*",
                                "audio/mpeg",
                                "audio/wav",
                                "audio/x-wav",
                                "audio/ogg",
                                "audio/flac",
                                "audio/mp4",
                                "audio/aac"
                            )
                        )
                    },
                    onRangeChanged = { s, e -> viewModel.updateFileRange(s, e) },
                    onToggleRemoveVocals = { viewModel.setRemoveVocalsRequested(it) },
                    onOpenSettings = { settingsExpanded = true },
                    onTranscribe = { viewModel.transcribeSelectedFile() }
                )
            }
        }

        // 5. Escenario visual: Piano Roll de 88 teclas / Pentagrama doble Sol y Fa (4/4)
        item {
            Surface(
                color = colors.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, colors.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VisualTabChip(
                                label = "Piano Roll (88)",
                                selected = uiState.visualTab == TranscriptionVisualTab.PIANO_ROLL,
                                onClick = { viewModel.setVisualTab(TranscriptionVisualTab.PIANO_ROLL) },
                                testTag = "visual_tab_piano_roll"
                            )
                            VisualTabChip(
                                label = "Pentagrama Sol/Fa",
                                selected = uiState.visualTab == TranscriptionVisualTab.GRAND_STAFF,
                                onClick = { viewModel.setVisualTab(TranscriptionVisualTab.GRAND_STAFF) },
                                testTag = "visual_tab_grand_staff"
                            )
                        }
                        Text(
                            text = "${uiState.notes.size} notas",
                            style = MaterialTheme.typography.labelMedium,
                            color = DuoEmerald,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (uiState.visualTab == TranscriptionVisualTab.PIANO_ROLL) {
                        TranscriptionPianoRoll(
                            notes = uiState.notes,
                            totalDurationSec = uiState.timelineDurationSec,
                            activeMidiNotes = uiState.activeMidiNotes,
                            isListening = uiState.isListening,
                            isPlayingBack = uiState.isPlayingBack,
                            playheadSec = uiState.playheadSec,
                            isEditable = uiState.isEditable,
                            selectedNoteId = uiState.selectedNoteId,
                            onSelectNote = { viewModel.selectNote(it) },
                            onMoveNote = { id, start, midi, aud ->
                                viewModel.moveNote(id, start, midi, aud)
                            },
                            onDeleteNote = { viewModel.deleteNote(it) },
                            onNudgeSelectedNote = { dm, ds, dd ->
                                viewModel.nudgeSelectedNote(dm, ds, dd)
                            }
                        )
                        if (uiState.isEditable && uiState.notes.isNotEmpty()) {
                            Text(
                                text = "Toca una nota para seleccionarla o arrástrala para mover tono y tiempo.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    } else {
                        GrandStaffCanvas(
                            notes = uiState.notes,
                            bpm = uiState.settings.bpm,
                            isPlayingBack = uiState.isPlayingBack,
                            playheadSec = uiState.playheadSec,
                            selectedNoteId = uiState.selectedNoteId
                        )
                    }
                }
            }
        }

        // 6. Acciones post-transcripción: Reproducir Grand Piano, Practicar en NotaFlow y Exportar
        if (uiState.notes.isNotEmpty() && uiState.isEditable) {
            item {
                Surface(
                    color = colors.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, colors.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.togglePlayback() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (uiState.isPlayingBack) DuoCoral else DuoSky,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("transcribe_playback_button")
                            ) {
                                Icon(
                                    imageVector = if (uiState.isPlayingBack) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (uiState.isPlayingBack) "Detener" else "Escuchar Piano",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    viewModel.buildPlayableLesson()?.let(onPracticeLesson)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DuoEmerald,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("transcribe_practice_notaflow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Piano,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Practicar",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Exportadores reales: MIDI (.mid), MusicXML (.musicxml), Texto Do-Re-Mi (.txt) + Limpiar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ExportActionButton(
                                label = ".mid",
                                onClick = { launchExport(ExportFormat.MIDI) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_midi_button")
                            )
                            ExportActionButton(
                                label = ".musicxml",
                                onClick = { launchExport(ExportFormat.MUSIC_XML) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_musicxml_button")
                            )
                            ExportActionButton(
                                label = "Do-Re-Mi",
                                onClick = { launchExport(ExportFormat.DO_RE_MI_TXT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_txt_button")
                            )
                            IconButton(
                                onClick = { viewModel.clearTranscription() },
                                modifier = Modifier.testTag("clear_transcription_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Limpiar transcripción",
                                    tint = DuoCoral,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. Ajustes visibles del motor (Sensibilidad, Duración mínima, Octavas, BPM, URL Demucs)
        item {
            TranscriptionSettingsCard(
                uiState = uiState,
                expanded = settingsExpanded,
                onToggleExpanded = { settingsExpanded = !settingsExpanded },
                viewModel = viewModel
            )
        }

        // 8. Encabezado de la lista Do-Re-Mi en español con mano sugerida
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Lista de notas (Do-Re-Mi)",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onBackground
                )
                Text(
                    text = "Izq < Do4 · Der ≥ Do4",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        if (uiState.notes.isEmpty()) {
            item {
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Aún no hay notas transcritas. Pulsa «Escuchar» con el piano sonando o sube un archivo de audio en Modo Archivo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(
                items = uiState.notes,
                key = { it.id }
            ) { note ->
                DoReMiNoteRow(
                    note = note,
                    isSelected = note.id == uiState.selectedNoteId,
                    isEditable = uiState.isEditable,
                    onClick = { viewModel.selectNote(note.id) },
                    onDelete = { viewModel.deleteNote(note.id) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun LiveCaptureCard(
    uiState: TranscriptionUiState,
    onToggleListen: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val level = uiState.inputLevel

    val (meterColor, meterAdvice) = when (level.status) {
        InputLevelStatus.CLIPPING -> DuoCoral to "Baja el volumen, está saturando"
        InputLevelStatus.TOO_QUIET -> DuoGold to "Acércate a la bocina"
        InputLevelStatus.GOOD -> DuoEmerald to "Nivel bueno"
        InputLevelStatus.IDLE -> colors.onSurfaceVariant to "Micrófono listo (sin filtros de voz · pasa-altos 20 Hz)"
    }

    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.5.dp, if (uiState.isListening) DuoEmerald else colors.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Botón principal grande para usar con una sola mano
            Button(
                onClick = onToggleListen,
                enabled = !uiState.isFinalizingLive,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.isListening) DuoCoral else DuoEmerald,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("transcribe_listen_button")
            ) {
                Icon(
                    imageVector = if (uiState.isListening) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        uiState.isFinalizingLive -> "Cerrando último segundo..."
                        uiState.isListening -> "Detener y editar"
                        else -> "Escuchar"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            // Medidor de nivel de entrada en vivo + diagnóstico claro en español
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(meterColor)
                        )
                        Text(
                            text = meterAdvice,
                            style = MaterialTheme.typography.labelLarge,
                            color = meterColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (uiState.isListening) {
                        Text(
                            text = "${level.rmsDb.roundToInt()} dBFS",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { if (uiState.isListening) level.normalizedLevel else 0f },
                    color = meterColor,
                    trackColor = colors.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .testTag("transcribe_vu_meter")
                )
            }

            // Transparencia de latencia real medida + ventanas descartadas + notas activas
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val latencyLabel = if (uiState.isListening && uiState.lastInferenceMs > 0L) {
                    val dropsSuffix = if (uiState.droppedWindowsCount > 0) {
                        " · ${uiState.droppedWindowsCount} saltadas"
                    } else {
                        ""
                    }
                    "Retraso real est.: ${String.format(Locale.US, "%.1f", uiState.estimatedLatencySec)} s (${uiState.lastInferenceMs} ms)$dropsSuffix"
                } else {
                    "Retraso aproximado: 1.5 s"
                }
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = latencyLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (uiState.isListening) {
                    val activeText = if (uiState.activeMidiNotes.isEmpty()) {
                        formatSeconds(uiState.liveElapsedSec)
                    } else {
                        uiState.activeMidiNotes.sorted().take(4).joinToString(" · ") {
                            Piano88Theory.toSpanishName(it)
                        }
                    }
                    Surface(
                        color = colors.primaryContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = DuoEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = activeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileTranscriptionCard(
    uiState: TranscriptionUiState,
    onPickAudio: () -> Unit,
    onRangeChanged: (Float, Float) -> Unit,
    onToggleRemoveVocals: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onTranscribe: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val file = uiState.selectedFile

    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onPickAudio,
                enabled = !uiState.isProcessingFile,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("pick_audio_file_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AudioFile,
                    contentDescription = null,
                    tint = DuoSky,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = file?.displayName ?: "Elegir audio (MP3, WAV, OGG, FLAC, M4A)",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Selector de fragmento inicio -> fin
            if (file != null && file.durationSec > 1f) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Fragmento a transcribir",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface
                        )
                        Text(
                            text = "${formatSeconds(uiState.fileRangeStartSec)} – ${formatSeconds(uiState.fileRangeEndSec)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = DuoSky,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    RangeSlider(
                        value = uiState.fileRangeStartSec..uiState.fileRangeEndSec,
                        valueRange = 0f..file.durationSec.coerceAtLeast(1f),
                        enabled = !uiState.isProcessingFile,
                        onValueChange = { range -> onRangeChanged(range.start, range.endInclusive) },
                        colors = SliderDefaults.colors(
                            thumbColor = DuoSky,
                            activeTrackColor = DuoSky
                        ),
                        modifier = Modifier.testTag("file_fragment_range_slider")
                    )
                }
            }

            // Opción honesta: "Quitar voces antes de transcribir" (Demucs)
            Surface(
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Quitar voces antes de transcribir",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.removeVocalsRequested,
                            onCheckedChange = onToggleRemoveVocals,
                            enabled = !uiState.isProcessingFile,
                            modifier = Modifier.testTag("remove_vocals_switch")
                        )
                    }

                    AnimatedVisibility(visible = uiState.removeVocalsRequested) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = DuoGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "La separación de voces de calidad (Demucs) no corre bien en tiempo real dentro del celular. Nunca simulamos quitar voces; elige un camino real:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface
                                )
                            }
                            Text(
                                text = "• Opción A: Separa la canción en tu computadora con Demucs (htdemucs_6s → stem 'other' o 'piano') o Ultimate Vocal Remover y sube ese archivo aquí con esta casilla desactivada.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Text(
                                text = "• Opción B: Conecta tu propio servidor Demucs en Ajustes. Solo se enviará el fragmento elegido (máx. 25 MB, se recomienda https://).",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Text(
                                text = "Contrato del servidor: POST multipart/form-data con campo \"file\" (WAV) → respuesta HTTP 200 con audio binario (WAV/MP3/OGG/FLAC).",
                                style = MaterialTheme.typography.labelSmall,
                                color = DuoSky
                            )

                            val trimmedUrl = uiState.settings.demucsServerUrl.trim()
                            val urlConfigured = trimmedUrl.isNotBlank()
                            if (trimmedUrl.startsWith("http://")) {
                                Text(
                                    text = "Aviso: estás usando http:// sin cifrar. Se recomienda https:// para mayor seguridad y compatibilidad en Android.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DuoGold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (urlConfigured) {
                                        "Servidor: $trimmedUrl"
                                    } else {
                                        "Sin URL de servidor Demucs configurada"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (urlConfigured) DuoEmerald else DuoCoral,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = onOpenSettings,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Configurar URL", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.isProcessingFile) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = uiState.processingStageLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = DuoSky
                    )
                    LinearProgressIndicator(
                        progress = { uiState.processingProgress },
                        color = DuoSky,
                        trackColor = colors.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }

            Button(
                onClick = onTranscribe,
                enabled = file != null && !uiState.isProcessingFile,
                colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("transcribe_file_start_button")
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (uiState.isProcessingFile) "Transcribiendo..." else "Transcribir archivo",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun TranscriptionSettingsCard(
    uiState: TranscriptionUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    viewModel: TranscriptionViewModel
) {
    val colors = MaterialTheme.colorScheme
    val settings = uiState.settings

    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("transcribe_settings_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = DuoSky,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Ajustes de transcripción y partitura",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onSurface
                        )
                        Text(
                            text = "${settings.engineType.badgeLabel} · ${(settings.sensitivity * 100).roundToInt()}% · Mín ${settings.minDurationMs} ms · ${settings.bpm} BPM",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Ocultar ajustes" else "Mostrar ajustes",
                    tint = colors.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = colors.outline)

                    // Selector explícito de motor: Basic Pitch (recomendado) vs DSP experimental
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Motor de transcripción",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VisualTabChip(
                                label = "Basic Pitch (recomendado)",
                                selected = settings.engineType == TranscriptionEngineType.BASIC_PITCH,
                                onClick = { viewModel.selectEngine(TranscriptionEngineType.BASIC_PITCH) },
                                testTag = "engine_option_basic_pitch"
                            )
                            VisualTabChip(
                                label = "DSP experimental",
                                selected = settings.engineType == TranscriptionEngineType.DSP_EXPERIMENTAL,
                                onClick = { viewModel.selectEngine(TranscriptionEngineType.DSP_EXPERIMENTAL) },
                                testTag = "engine_option_dsp_experimental"
                            )
                        }
                        if (settings.engineType == TranscriptionEngineType.DSP_EXPERIMENTAL) {
                            Text(
                                text = "Modo DSP experimental (FFT armónico): menor precisión que Basic Pitch; pensado solo como respaldo manual.",
                                style = MaterialTheme.typography.labelSmall,
                                color = DuoGold
                            )
                        }
                    }

                    OutlinedTextField(
                        value = uiState.session.title,
                        onValueChange = { viewModel.updateTitle(it) },
                        label = { Text("Título de la transcripción") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Sensibilidad de detección
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Sensibilidad de detección", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${(settings.sensitivity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = DuoEmerald
                            )
                        }
                        Slider(
                            value = settings.sensitivity,
                            onValueChange = { v -> viewModel.updateSettings { it.copy(sensitivity = v) } },
                            valueRange = 0.15f..0.90f,
                            modifier = Modifier.testTag("settings_sensitivity_slider")
                        )
                    }

                    // Duración mínima de nota (defecto 120 ms)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Duración mínima de nota", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${settings.minDurationMs} ms",
                                style = MaterialTheme.typography.labelLarge,
                                color = DuoSky
                            )
                        }
                        Slider(
                            value = settings.minDurationMs.toFloat(),
                            onValueChange = { v ->
                                viewModel.updateSettings { it.copy(minDurationMs = (v / 10f).roundToInt() * 10) }
                            },
                            valueRange = 60f..350f,
                            modifier = Modifier.testTag("settings_min_duration_slider")
                        )
                    }

                    // Tempo BPM para cuantizar partitura en 4/4
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Tempo para partitura 4/4 (BPM)", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${settings.bpm} BPM",
                                style = MaterialTheme.typography.labelLarge,
                                color = DuoGold
                            )
                        }
                        Slider(
                            value = settings.bpm.toFloat(),
                            onValueChange = { v -> viewModel.updateSettings { it.copy(bpm = v.roundToInt()) } },
                            valueRange = 40f..220f,
                            modifier = Modifier.testTag("settings_bpm_slider")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Suprimir armónicos una octava arriba",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.suppressOctaveHarmonics,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(suppressOctaveHarmonics = checked) }
                            }
                        )
                    }

                    OutlinedTextField(
                        value = settings.demucsServerUrl,
                        onValueChange = { url -> viewModel.updateSettings { it.copy(demucsServerUrl = url) } },
                        label = { Text("URL servidor Demucs propio (opcional)") },
                        placeholder = { Text("https://mi-servidor-demucs/separate") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_demucs_url_input")
                    )
                }
            }
        }
    }
}

@Composable
private fun DoReMiNoteRow(
    note: TranscribedNote,
    isSelected: Boolean,
    isEditable: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isLeft = note.suggestedHand == SuggestedHand.LEFT
    val handColor = if (isLeft) DuoSky else DuoEmerald

    Surface(
        onClick = onClick,
        enabled = isEditable,
        color = if (isSelected) colors.secondaryContainer else colors.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) DuoSky else colors.outline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = handColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, handColor)
            ) {
                Text(
                    text = note.spanishName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = handColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${String.format(Locale.US, "%.2f", note.startSec)} s · ${(note.durationSec * 1000).roundToInt()} ms",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface
                )
                Text(
                    text = "${note.americanName} · Intensidad ${(note.velocity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }

            Surface(
                color = if (isLeft) colors.secondaryContainer else colors.primaryContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = if (isLeft) "Izquierda" else "Derecha",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isLeft) colors.onSecondaryContainer else colors.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (isEditable) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Borrar nota ${note.spanishName}",
                        tint = DuoCoral,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModePillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        color = if (selected) accent else colors.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, if (selected) accent else colors.outline),
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Color.White else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VisualTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        color = if (selected) DuoViolet.copy(alpha = 0.22f) else colors.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) DuoViolet else colors.outline),
        modifier = Modifier
            .height(48.dp)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) DuoViolet else colors.onSurfaceVariant,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ExportActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        modifier = modifier.height(48.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Download,
            contentDescription = null,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatSeconds(sec: Float): String {
    val total = sec.toInt().coerceAtLeast(0)
    val mins = total / 60
    val secs = total % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
