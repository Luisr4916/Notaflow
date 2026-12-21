package com.example.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ParsedScoreResult
import com.example.data.SheetMusicParser
import com.example.model.PianoLesson
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoSky

/**
 * Diálogo para importar partituras en formatos estándar:
 * MusicXML (.musicxml, .xml, .mxl), MEI (.mei), MIDI (.mid, .midi) y JSON musical (.json).
 * Usa el selector nativo SAF (ActivityResultContracts.OpenDocument) sin requerir permisos de almacenamiento,
 * y también permite pegar código MusicXML / MEI / JSON directamente.
 */
@Composable
fun ImportScoreDialog(
    onImported: (PianoLesson) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme

    var pastedCode by remember { mutableStateOf("") }
    var parsedResult by remember { mutableStateOf<ParsedScoreResult?>(null) }
    var editableTitle by remember { mutableStateOf("") }
    var editableArtist by remember { mutableStateOf("") }
    var editableBpm by remember { mutableStateOf("100") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun applyParsed(result: Result<ParsedScoreResult>) {
        result.fold(
            onSuccess = { parsed ->
                parsedResult = parsed
                editableTitle = parsed.title
                editableArtist = parsed.artist
                editableBpm = parsed.bpm.toString()
                errorMessage = null
            },
            onFailure = { err ->
                parsedResult = null
                errorMessage = err.message ?: "No se pudo interpretar la partitura."
            }
        )
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val displayName = queryDisplayName(context, uri) ?: "partitura"
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null || bytes.isEmpty()) {
                errorMessage = "No se pudo leer el archivo seleccionado."
            } else {
                applyParsed(SheetMusicParser.parseBytes(bytes, displayName))
            }
        } catch (e: Exception) {
            errorMessage = "Error leyendo el archivo: ${e.localizedMessage ?: e.message}"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.dp, colors.outline),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 580.dp)
                .testTag("import_score_dialog")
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.import_dialog_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.onSurface
                        )
                        Text(
                            text = stringResource(R.string.import_dialog_formats),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("import_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = colors.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Opción 1: Elegir archivo del dispositivo (SAF sin permisos)
                Button(
                    onClick = { openDocumentLauncher.launch(arrayOf("*/*")) },
                    colors = ButtonDefaults.buttonColors(containerColor = DuoSky, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("import_pick_file_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.import_pick_file),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                // Opción 2: Pegar código MusicXML, MEI o JSON directamente
                Text(
                    text = stringResource(R.string.import_paste_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )

                OutlinedTextField(
                    value = pastedCode,
                    onValueChange = { pastedCode = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.import_paste_hint),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_paste_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            applyParsed(SheetMusicParser.parseText(pastedCode, "partitura.xml"))
                        },
                        enabled = pastedCode.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("import_parse_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.import_parse_button))
                    }

                    TextButton(
                        onClick = {
                            pastedCode = SheetMusicParser.SAMPLE_MUSICXML
                            applyParsed(SheetMusicParser.parseText(pastedCode, "ejemplo.musicxml"))
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Ej. MusicXML", style = MaterialTheme.typography.labelMedium)
                    }

                    TextButton(
                        onClick = {
                            pastedCode = SheetMusicParser.SAMPLE_MEI
                            applyParsed(SheetMusicParser.parseText(pastedCode, "ejemplo.mei"))
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Ej. MEI", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (errorMessage != null) {
                    Surface(
                        color = colors.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = DuoCoral,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = errorMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onErrorContainer
                            )
                        }
                    }
                }

                val ready = parsedResult
                if (ready != null) {
                    Surface(
                        color = colors.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = DuoEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.import_parsed_summary,
                                    ready.sourceFormat,
                                    ready.notes.size
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onPrimaryContainer
                            )
                        }
                    }

                    OutlinedTextField(
                        value = editableTitle,
                        onValueChange = { editableTitle = it },
                        label = { Text(stringResource(R.string.import_field_title)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = editableArtist,
                            onValueChange = { editableArtist = it },
                            label = { Text(stringResource(R.string.import_field_artist)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = editableBpm,
                            onValueChange = { value -> editableBpm = value.filter { it.isDigit() }.take(3) },
                            label = { Text("BPM") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(0.6f)
                        )
                    }

                    Button(
                        onClick = {
                            val bpmInt = editableBpm.toIntOrNull()?.coerceIn(40, 240) ?: ready.bpm
                            val lesson = SheetMusicParser.buildPianoLesson(
                                parsed = ready,
                                customTitle = editableTitle,
                                customArtist = editableArtist,
                                customBpm = bpmInt
                            )
                            onImported(lesson)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DuoEmerald, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("import_save_song_button")
                    ) {
                        Text(
                            text = stringResource(R.string.import_save_cta),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment
}
