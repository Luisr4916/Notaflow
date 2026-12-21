package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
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
import com.example.ui.theme.FredokaFontFamily
import com.example.ui.theme.RollGridLine
import com.example.ui.theme.RollLaneBlack
import com.example.ui.theme.RollLaneWhite
import com.example.ui.theme.RollStageBottom
import com.example.ui.theme.RollStageTop
import com.example.viewmodel.PianoPracticeUiState
import com.example.viewmodel.PracticePhase
import kotlin.math.floor

/**
 * Lienzo Compose a 60fps para la lluvia de notas ("falling notes") en la zona superior (65%).
 * Cada carril se calcula con [PianoLayoutMath.computeColumns] para alinearse exactamente
 * con las teclas blancas y negras del teclado inferior [PianoKeyboardView].
 */
@Composable
fun PianoRollCanvas(
    uiState: PianoPracticeUiState,
    onShiftOctaveDown: () -> Unit,
    onShiftOctaveUp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val columns = remember(uiState.visibleStartMidi, uiState.visibleEndMidi) {
        PianoLayoutMath.computeColumns(uiState.visibleStartMidi, uiState.visibleEndMidi)
    }
    val columnByMidi = remember(columns) {
        columns.associateBy { it.note.midiNumber }
    }
    val textMeasurer = rememberTextMeasurer()

    val noteLabelStyle = remember {
        TextStyle(
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = Color.White
        )
    }
    val fingerLabelStyle = remember {
        TextStyle(
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = Color(0xFF1E293B)
        )
    }

    val visibleBeatsAhead = 4.2f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(RollStageTop, RollStageBottom)
                )
            )
            .testTag("piano_roll_canvas")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height
            val hitLineY = canvasHeight - 10.dp.toPx()
            val pixelsPerBeat = hitLineY / visibleBeatsAhead

            // 1. Dibujar carriles alineados exactamente con las teclas blancas
            columns.filter { !it.note.isBlackKey }.forEach { col ->
                val x = col.leftFraction * canvasWidth
                val w = col.widthFraction * canvasWidth
                drawRect(
                    color = RollLaneWhite,
                    topLeft = Offset(x, 0f),
                    size = Size(w, hitLineY)
                )
                drawLine(
                    color = RollGridLine,
                    start = Offset(x, 0f),
                    end = Offset(x, hitLineY),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // 2. Dibujar carriles sutiles para teclas negras
            columns.filter { it.note.isBlackKey }.forEach { col ->
                val x = col.leftFraction * canvasWidth
                val w = col.widthFraction * canvasWidth
                drawRect(
                    color = RollLaneBlack,
                    topLeft = Offset(x, 0f),
                    size = Size(w, hitLineY)
                )
            }

            // 3. Líneas horizontales de pulso (beats) descendiendo a 60fps
            val firstBeatLine = floor(uiState.currentBeat).toInt()
            val lastBeatLine = firstBeatLine + visibleBeatsAhead.toInt() + 2
            for (beat in firstBeatLine..lastBeatLine) {
                val beatsRemaining = beat - uiState.currentBeat
                val y = hitLineY - (beatsRemaining * pixelsPerBeat)
                if (y in 0f..hitLineY) {
                    drawLine(
                        color = RollGridLine,
                        start = Offset(0f, y),
                        end = Offset(canvasWidth, y),
                        strokeWidth = if (beat % 4 == 0) 1.5.dp.toPx() else 0.8.dp.toPx()
                    )
                }
            }

            // 4. Dibujar barras de notas que caen con nombre científico y dedo sugerido (1-5)
            val cornerRadiusPx = 10.dp.toPx()
            val lipHeightPx = 4.dp.toPx()
            val horizontalInsetPx = 3.dp.toPx()

            uiState.currentLesson.notes.forEachIndexed { index, lessonNote ->
                val col = columnByMidi[lessonNote.midiNote] ?: return@forEachIndexed

                val beatsUntilStart = lessonNote.startBeat - uiState.currentBeat
                val bottomY = hitLineY - (beatsUntilStart * pixelsPerBeat)
                val barHeight = (lessonNote.durationBeats * pixelsPerBeat).coerceAtLeast(38.dp.toPx())
                val topY = bottomY - barHeight

                // Recortar notas completamente fuera de la ventana visible
                if (bottomY < -20f || topY > canvasHeight + 20f) return@forEachIndexed

                val isCompleted = index in uiState.completedNoteIndices
                val isTarget = index == uiState.activeNoteIndex && uiState.phase != PracticePhase.COMPLETED
                val isWaitingTarget = isTarget && uiState.phase == PracticePhase.WAITING_FOR_NOTE
                val isFlashingCorrect = isCompleted &&
                    uiState.correctFlashMidi == lessonNote.midiNote &&
                    index == uiState.activeNoteIndex - 1

                val barLeft = (col.leftFraction * canvasWidth) + horizontalInsetPx
                val barWidth = (col.widthFraction * canvasWidth - horizontalInsetPx * 2f).coerceAtLeast(18.dp.toPx())

                val (fillColor, lipColor) = when {
                    isFlashingCorrect || isCompleted -> DuoEmerald to DuoEmeraldDark
                    isWaitingTarget -> DuoEmerald to DuoEmeraldDark
                    isTarget -> DuoGold to DuoGoldDark
                    col.note.isBlackKey -> DuoViolet to DuoVioletDark
                    else -> DuoSky to DuoSkyDark
                }

                val alpha = if (isCompleted && !isFlashingCorrect) 0.42f else 1f

                // Halo brillante en la nota objetivo en Modo Espera
                if (isWaitingTarget) {
                    drawRoundRect(
                        color = DuoEmerald.copy(alpha = 0.36f),
                        topLeft = Offset(barLeft - 4.dp.toPx(), topY - 4.dp.toPx()),
                        size = Size(barWidth + 8.dp.toPx(), barHeight + 8.dp.toPx()),
                        cornerRadius = CornerRadius(cornerRadiusPx + 4.dp.toPx())
                    )
                }

                // Base 3D (estilo botón táctil Duolingo)
                drawRoundRect(
                    color = lipColor.copy(alpha = alpha),
                    topLeft = Offset(barLeft, topY),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx)
                )

                // Cuerpo principal luminoso
                drawRoundRect(
                    color = fillColor.copy(alpha = alpha),
                    topLeft = Offset(barLeft, topY),
                    size = Size(barWidth, (barHeight - lipHeightPx).coerceAtLeast(14.dp.toPx())),
                    cornerRadius = CornerRadius(cornerRadiusPx)
                )

                // Borde nítido cuando es la nota activa
                if (isTarget) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.9f),
                        topLeft = Offset(barLeft, topY),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(cornerRadiusPx),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                // Etiqueta de nota (ej. "E4") y círculo con número de dedo (1-5)
                val noteLayout = textMeasurer.measure(
                    text = col.note.label,
                    style = noteLabelStyle
                )
                val fingerLayout = textMeasurer.measure(
                    text = lessonNote.finger.toString(),
                    style = fingerLabelStyle
                )

                val centerX = barLeft + barWidth / 2f
                val badgeRadius = 9.5.dp.toPx()

                if (barHeight >= 54.dp.toPx() && barWidth >= 26.dp.toPx()) {
                    // Arriba: nombre de la nota; abajo cerca de la línea de impacto: círculo del dedo
                    val noteY = (topY + 6.dp.toPx()).coerceAtMost(bottomY - badgeRadius * 2f - noteLayout.size.height - 6.dp.toPx())
                    drawText(
                        textLayoutResult = noteLayout,
                        topLeft = Offset(centerX - noteLayout.size.width / 2f, noteY)
                    )

                    val badgeCenterY = bottomY - lipHeightPx - badgeRadius - 5.dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = badgeRadius,
                        center = Offset(centerX, badgeCenterY)
                    )
                    drawText(
                        textLayoutResult = fingerLayout,
                        topLeft = Offset(
                            centerX - fingerLayout.size.width / 2f,
                            badgeCenterY - fingerLayout.size.height / 2f
                        )
                    )
                } else if (barWidth >= 24.dp.toPx()) {
                    // Compacto: "E4·3"
                    val compactLayout = textMeasurer.measure(
                        text = "${col.note.label}·${lessonNote.finger}",
                        style = noteLabelStyle.copy(fontSize = 11.sp)
                    )
                    drawText(
                        textLayoutResult = compactLayout,
                        topLeft = Offset(
                            centerX - compactLayout.size.width / 2f,
                            topY + (barHeight - lipHeightPx - compactLayout.size.height) / 2f
                        )
                    )
                }
            }

            // 5. Línea de impacto luminosa sobre el teclado
            val impactColor = when {
                uiState.wrongNoteMidi != null -> DuoCoral
                uiState.correctFlashMidi != null -> DuoEmerald
                uiState.phase == PracticePhase.WAITING_FOR_NOTE -> DuoGold
                else -> DuoSky
            }
            drawLine(
                color = impactColor.copy(alpha = 0.35f),
                start = Offset(0f, hitLineY),
                end = Offset(canvasWidth, hitLineY),
                strokeWidth = 8.dp.toPx()
            )
            drawLine(
                color = impactColor,
                start = Offset(0f, hitLineY),
                end = Offset(canvasWidth, hitLineY),
                strokeWidth = 3.dp.toPx()
            )
        }

        // Indicador flotante de Modo Espera / Error en la esquina superior izquierda del Piano Roll
        val targetNote = uiState.targetNote
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = uiState.wrongNoteLabel != null && targetNote != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                if (uiState.wrongNoteLabel != null && targetNote != null) {
                    Surface(
                        color = DuoCoral,
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier.testTag("wrong_note_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.wrong_note_feedback,
                                    uiState.wrongNoteLabel,
                                    targetNote.note.label
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = uiState.wrongNoteLabel == null &&
                    uiState.phase == PracticePhase.WAITING_FOR_NOTE &&
                    targetNote != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                if (targetNote != null) {
                    Surface(
                        color = DuoEmerald,
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier.testTag("wait_mode_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.wait_mode_prompt,
                                    targetNote.note.label,
                                    targetNote.finger
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Control compacto de rango de octavas (C2..C6) en la esquina superior derecha
        val startLabel = MusicalNote.fromMidi(uiState.visibleStartMidi).label
        val endLabel = MusicalNote.fromMidi(uiState.visibleEndMidi).label
        Surface(
            color = Color(0xCC0F172A),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onShiftOctaveDown,
                    enabled = uiState.visibleStartMidi > MusicalNote.MIN_MIDI,
                    modifier = Modifier.testTag("octave_down_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.octave_shift_down_cd),
                        tint = if (uiState.visibleStartMidi > MusicalNote.MIN_MIDI) Color.White else Color.Gray,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "$startLabel–$endLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
                IconButton(
                    onClick = onShiftOctaveUp,
                    enabled = uiState.visibleEndMidi < MusicalNote.MAX_MIDI,
                    modifier = Modifier.testTag("octave_up_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.octave_shift_up_cd),
                        tint = if (uiState.visibleEndMidi < MusicalNote.MAX_MIDI) Color.White else Color.Gray,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
