package com.example.ui

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.Piano88Theory
import com.example.model.TranscribedNote
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import com.example.ui.theme.RollStageBottom
import com.example.ui.theme.RollStageTop
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Piano Roll interactivo de 88 teclas completas (La0 / A0 .. Do8 / C8) con tiempo horizontal.
 * - En Modo En Vivo: se desplaza automáticamente hacia el frente y resalta las notas que suenan.
 * - En Modo Edición: permite tocar para seleccionar y arrastrar notas en tiempo y altura,
 *   más barra táctil de precisión para ajustar semitonos, inicio, duración o eliminar.
 */
@Composable
fun TranscriptionPianoRoll(
    notes: List<TranscribedNote>,
    totalDurationSec: Float,
    activeMidiNotes: Set<Int>,
    isListening: Boolean,
    isPlayingBack: Boolean,
    playheadSec: Float,
    isEditable: Boolean,
    selectedNoteId: String?,
    onSelectNote: (String?) -> Unit,
    onMoveNote: (noteId: String, newStartSec: Float, newMidi: Int, audition: Boolean) -> Unit,
    onDeleteNote: (String) -> Unit,
    onNudgeSelectedNote: (deltaMidi: Int, deltaStartSec: Float, deltaDurationSec: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val rowHeightDp = 16.dp
    val rowHeightPx = with(density) { rowHeightDp.toPx() }
    val pxPerSecDp = 96.dp
    val pxPerSec = with(density) { pxPerSecDp.toPx() }
    val keyStripWidthDp = 46.dp

    val totalHeightDp = rowHeightDp * Piano88Theory.KEY_COUNT
    val safeDuration = max(totalDurationSec, 6f)
    val contentWidthDp = (pxPerSecDp * safeDuration).coerceAtLeast(360.dp)

    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()

    // Centrar inicialmente en la octava central (Do4 = MIDI 60)
    LaunchedEffect(Unit) {
        val middleCRow = Piano88Theory.MAX_MIDI - 64
        val targetY = (middleCRow * rowHeightPx - rowHeightPx * 6f).roundToInt().coerceAtLeast(0)
        vScroll.scrollTo(targetY)
    }

    // Auto-desplazamiento horizontal al escuchar en vivo o reproducir
    LaunchedEffect(isListening, totalDurationSec) {
        if (isListening) {
            val targetX = ((totalDurationSec - 2.6f) * pxPerSec).roundToInt().coerceAtLeast(0)
            hScroll.animateScrollTo(targetX)
        }
    }
    LaunchedEffect(isPlayingBack, playheadSec) {
        if (isPlayingBack) {
            val targetX = ((playheadSec - 1.2f) * pxPerSec).roundToInt().coerceAtLeast(0)
            hScroll.scrollTo(targetX)
        }
    }

    var recenterTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(recenterTrigger) {
        if (recenterTrigger > 0) {
            val focusMidi = if (notes.isNotEmpty()) {
                notes.map { it.midi }.average().roundToInt()
            } else {
                60
            }
            val row = (Piano88Theory.MAX_MIDI - focusMidi).coerceIn(0, Piano88Theory.KEY_COUNT - 1)
            val targetY = (row * rowHeightPx - rowHeightPx * 7f).roundToInt().coerceAtLeast(0)
            vScroll.animateScrollTo(targetY)
        }
    }

    val latestNotes by rememberUpdatedState(notes)
    val latestEditable by rememberUpdatedState(isEditable)
    val latestSelectedId by rememberUpdatedState(selectedNoteId)

    var draggingNoteId by remember { mutableStateOf<String?>(null) }
    var dragOriginStartSec by remember { mutableFloatStateOf(0f) }
    var dragOriginMidi by remember { mutableIntStateOf(60) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    val labelPaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = with(density) { 9.5.dp.toPx() }
            isFakeBoldText = true
        }
    }
    val keyPaintDark = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#1E293B")
            textSize = with(density) { 8.5.dp.toPx() }
            isFakeBoldText = true
        }
    }
    val keyPaintLight = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#E2E8F0")
            textSize = with(density) { 8.dp.toPx() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("transcription_piano_roll"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Contenedor principal estilo estudio oscuro (88 teclas verticales x tiempo horizontal)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(276.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(listOf(RollStageTop, RollStageBottom)))
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                // Columna izquierda fija con las 88 teclas sincronizadas verticalmente
                Box(
                    modifier = Modifier
                        .width(keyStripWidthDp)
                        .fillMaxHeight()
                        .verticalScroll(vScroll)
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(keyStripWidthDp)
                            .height(totalHeightDp)
                    ) {
                        for (row in 0 until Piano88Theory.KEY_COUNT) {
                            val midi = Piano88Theory.MAX_MIDI - row
                            val y = row * rowHeightPx
                            val isBlack = Piano88Theory.isBlackKey(midi)
                            val isActive = midi in activeMidiNotes

                            val bg = when {
                                isActive -> DuoEmerald
                                isBlack -> Color(0xFF141E2E)
                                else -> Color(0xFFF1F5F9)
                            }
                            drawRect(
                                color = bg,
                                topLeft = Offset(0f, y),
                                size = Size(size.width, rowHeightPx - 0.8f)
                            )
                            drawLine(
                                color = Color(0xFF334155),
                                start = Offset(0f, y + rowHeightPx),
                                end = Offset(size.width, y + rowHeightPx),
                                strokeWidth = 0.8f
                            )

                            // Etiquetar cada Do (Do1..Do8) y La0 para orientación inmediata
                            if (midi % 12 == 0 || midi == Piano88Theory.MIN_MIDI) {
                                val text = Piano88Theory.toSpanishName(midi)
                                drawContext.canvas.nativeCanvas.drawText(
                                    text,
                                    4f,
                                    y + rowHeightPx * 0.76f,
                                    if (isBlack || isActive) keyPaintLight else keyPaintDark
                                )
                            }
                        }
                    }
                }

                // Lienzo desplazable del Piano Roll (horizontal tiempo + vertical 88 teclas)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(vScroll)
                        .horizontalScroll(hScroll)
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(contentWidthDp)
                            .height(totalHeightDp)
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    if (!latestEditable) return@detectTapGestures
                                    val hit = findNoteAt(offset, latestNotes, pxPerSec, rowHeightPx)
                                    onSelectNote(hit?.id)
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        if (!latestEditable) return@detectDragGestures
                                        val hit = findNoteAt(startOffset, latestNotes, pxPerSec, rowHeightPx)
                                            ?: latestNotes.firstOrNull { it.id == latestSelectedId }
                                        if (hit != null) {
                                            draggingNoteId = hit.id
                                            dragOriginStartSec = hit.startSec
                                            dragOriginMidi = hit.midi
                                            dragAccumX = 0f
                                            dragAccumY = 0f
                                            onSelectNote(hit.id)
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        val id = draggingNoteId ?: return@detectDragGestures
                                        change.consume()
                                        dragAccumX += dragAmount.x
                                        dragAccumY += dragAmount.y
                                        val newStart = (dragOriginStartSec + dragAccumX / pxPerSec).coerceAtLeast(0f)
                                        val deltaSemitones = -(dragAccumY / rowHeightPx).roundToInt()
                                        val newMidi = (dragOriginMidi + deltaSemitones)
                                            .coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI)
                                        onMoveNote(id, newStart, newMidi, true)
                                    },
                                    onDragEnd = { draggingNoteId = null },
                                    onDragCancel = { draggingNoteId = null }
                                )
                            }
                    ) {
                        // Filas de fondo (88 teclas)
                        for (row in 0 until Piano88Theory.KEY_COUNT) {
                            val midi = Piano88Theory.MAX_MIDI - row
                            val y = row * rowHeightPx
                            val isBlack = Piano88Theory.isBlackKey(midi)
                            val isMiddleC = midi == 60
                            drawRect(
                                color = when {
                                    isMiddleC -> Color(0x281CB0F6)
                                    isBlack -> Color(0x32091220)
                                    else -> Color(0x10FFFFFF)
                                },
                                topLeft = Offset(0f, y),
                                size = Size(size.width, rowHeightPx)
                            )
                            drawLine(
                                color = if (midi % 12 == 0) Color(0x4594A3B8) else Color(0x1A94A3B8),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = if (midi % 12 == 0) 1.2f else 0.6f
                            )
                        }

                        // Rejilla vertical cada 0.5 s y marcas cada 1.0 s
                        var sec = 0f
                        while (sec <= safeDuration) {
                            val x = sec * pxPerSec
                            val isWholeSec = (sec * 2f).roundToInt() % 2 == 0
                            drawLine(
                                color = if (isWholeSec) Color(0x4294A3B8) else Color(0x1E94A3B8),
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = if (isWholeSec) 1.2f else 0.7f
                            )
                            sec += 0.5f
                        }

                        // Bloques de notas coloreados por intensidad
                        for (note in notes) {
                            val row = Piano88Theory.MAX_MIDI - note.midi
                            val left = note.startSec * pxPerSec
                            val width = max(note.durationSec * pxPerSec, 14f)
                            val top = row * rowHeightPx + 1.5f
                            val height = rowHeightPx - 3f
                            val isSelected = note.id == selectedNoteId
                            val isLiveActive = note.midi in activeMidiNotes &&
                                (isListening || (isPlayingBack && playheadSec in note.startSec..note.endSec))

                            val fillColor = when {
                                isLiveActive -> DuoEmerald
                                note.velocity >= 0.75f -> DuoGold
                                note.velocity >= 0.48f -> DuoEmerald
                                else -> DuoSky
                            }

                            drawRoundRect(
                                color = fillColor,
                                topLeft = Offset(left, top),
                                size = Size(width, height),
                                cornerRadius = CornerRadius(5f, 5f)
                            )

                            if (isSelected || isLiveActive) {
                                drawRoundRect(
                                    color = if (isSelected) Color.White else Color(0xFFD7FFB8),
                                    topLeft = Offset(left - 1f, top - 1f),
                                    size = Size(width + 2f, height + 2f),
                                    cornerRadius = CornerRadius(6f, 6f),
                                    style = Stroke(width = if (isSelected) 3f else 2f)
                                )
                            }

                            if (width >= 34f) {
                                drawContext.canvas.nativeCanvas.drawText(
                                    note.spanishName,
                                    left + 5f,
                                    top + height * 0.78f,
                                    labelPaint
                                )
                            }
                        }

                        // Línea de cursor (reproducción o cabeza de grabación)
                        val cursorSec = when {
                            isPlayingBack -> playheadSec
                            isListening -> totalDurationSec
                            else -> -1f
                        }
                        if (cursorSec >= 0f) {
                            val cx = cursorSec * pxPerSec
                            drawLine(
                                color = if (isListening) DuoCoral else DuoSky,
                                start = Offset(cx, 0f),
                                end = Offset(cx, size.height),
                                strokeWidth = 3f
                            )
                        }
                    }
                }
            }

            // Botón flotante para centrar verticalmente en las notas detectadas
            Surface(
                onClick = { recenterTrigger++ },
                color = Color(0xCC0F172A),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0x5594A3B8)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .testTag("piano_roll_center_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CenterFocusStrong,
                        contentDescription = "Centrar notas",
                        tint = DuoSky,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Centrar",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }

            if (notes.isEmpty()) {
                Text(
                    text = if (isListening) {
                        "Escuchando el piano... las notas aparecerán aquí"
                    } else {
                        "Piano Roll de 88 teclas (La0 – Do8)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xCCCBD5E1),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0x990F172A), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Inspector de edición táctil rápida cuando hay una nota seleccionada y está detenido
        val selected = notes.firstOrNull { it.id == selectedNoteId }
        if (isEditable && selected != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, DuoSky),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("selected_note_editor_bar")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Editando ${selected.spanishName} (${selected.americanName}) · " +
                                "${String.format(Locale.US, "%.2f", selected.startSec)}s · " +
                                "${(selected.durationSec * 1000).roundToInt()} ms · ${selected.suggestedHand.shortLabel}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onDeleteNote(selected.id) },
                            modifier = Modifier.testTag("delete_selected_note_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Borrar nota seleccionada",
                                tint = DuoCoral,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NudgeControl(
                            label = "Tono",
                            onMinus = { onNudgeSelectedNote(-1, 0f, 0f) },
                            onPlus = { onNudgeSelectedNote(1, 0f, 0f) }
                        )
                        NudgeControl(
                            label = "Inicio",
                            onMinus = { onNudgeSelectedNote(0, -0.05f, 0f) },
                            onPlus = { onNudgeSelectedNote(0, 0.05f, 0f) }
                        )
                        NudgeControl(
                            label = "Duración",
                            onMinus = { onNudgeSelectedNote(0, 0f, -0.05f) },
                            onPlus = { onNudgeSelectedNote(0, 0f, 0.05f) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NudgeControl(
    label: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IconButton(onClick = onMinus) {
            Icon(
                imageVector = Icons.Default.Remove,
                contentDescription = "Reducir $label",
                tint = colors.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
        IconButton(onClick = onPlus) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Aumentar $label",
                tint = colors.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun findNoteAt(
    offset: Offset,
    notes: List<TranscribedNote>,
    pxPerSec: Float,
    rowHeightPx: Float
): TranscribedNote? {
    val pad = 10f
    return notes.lastOrNull { note ->
        val row = Piano88Theory.MAX_MIDI - note.midi
        val left = note.startSec * pxPerSec - pad
        val right = left + max(note.durationSec * pxPerSec, 14f) + pad * 2f
        val top = row * rowHeightPx - pad * 0.6f
        val bottom = top + rowHeightPx + pad * 1.2f
        offset.x in left..right && offset.y in top..bottom
    }
}
