package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import com.example.ui.theme.DuoCoral
import com.example.ui.theme.DuoCoralDark
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoEmeraldDark
import com.example.ui.theme.DuoEmeraldSoft
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import com.example.ui.theme.DuoSkySoft
import com.example.ui.theme.FredokaFontFamily
import com.example.ui.theme.KeyBlackBorder
import com.example.ui.theme.KeyBlackBottom
import com.example.ui.theme.KeyBlackTop
import com.example.ui.theme.KeyWhiteBorder
import com.example.ui.theme.KeyWhiteBottom
import com.example.ui.theme.KeyWhiteTop
import com.example.ui.theme.StudioTextPrimary
import com.example.viewmodel.PianoPracticeUiState
import com.example.viewmodel.PracticePhase

/**
 * Teclado de piano interactivo dibujado en Compose Canvas (zona inferior 35%).
 * - Etiqueta claramente todas las teclas blancas y negras en notación científica (C2..C6).
 * - Sincronizado milimétricamente con [PianoRollCanvas] vía [PianoLayoutMath.computeColumns].
 * - Responde al tacto (priorizando teclas negras en el eje Z) para disparar el sintetizador
 *   y evaluar el Modo Espera.
 * - Sombrea en VERDE la tecla acertada y en ROJO la tecla equivocada exactamente 1000 ms.
 */
@Composable
fun PianoKeyboardView(
    uiState: PianoPracticeUiState,
    onKeyPressed: (MusicalNote) -> Unit,
    modifier: Modifier = Modifier
) {
    val columns = remember(uiState.visibleStartMidi, uiState.visibleEndMidi) {
        PianoLayoutMath.computeColumns(uiState.visibleStartMidi, uiState.visibleEndMidi)
    }
    val whiteColumns = remember(columns) { columns.filter { !it.note.isBlackKey } }
    val blackColumns = remember(columns) { columns.filter { it.note.isBlackKey } }

    val currentOnKeyPressed by rememberUpdatedState(onKeyPressed)
    val currentWhiteColumns by rememberUpdatedState(whiteColumns)
    val currentBlackColumns by rememberUpdatedState(blackColumns)

    val textMeasurer = rememberTextMeasurer()

    val whiteLabelStyle = remember {
        TextStyle(
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = StudioTextPrimary
        )
    }
    val blackLabelStyle = remember {
        TextStyle(
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            color = Color.White
        )
    }
    val fingerStyle = remember {
        TextStyle(
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = Color.White
        )
    }

    val targetNote = uiState.targetNote
    val isWaiting = uiState.phase == PracticePhase.WAITING_FOR_NOTE
    val liveMidi = uiState.liveDetectedNote?.note?.midiNumber

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("piano_keyboard_view")
            .pointerInput(uiState.visibleStartMidi, uiState.visibleEndMidi) {
                detectTapGestures(
                    onPress = { offset ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val height = size.height.toFloat().coerceAtLeast(1f)
                        val blackKeyHeight = height * 0.60f

                        // 1. Verificar primero teclas negras (capa superior)
                        val hitBlack = if (offset.y <= blackKeyHeight) {
                            currentBlackColumns.firstOrNull { col ->
                                val left = col.leftFraction * width
                                val right = (col.leftFraction + col.widthFraction) * width
                                offset.x in left..right
                            }
                        } else {
                            null
                        }

                        if (hitBlack != null) {
                            currentOnKeyPressed(hitBlack.note)
                        } else {
                            // 2. Verificar teclas blancas
                            val hitWhite = currentWhiteColumns.firstOrNull { col ->
                                val left = col.leftFraction * width
                                val right = (col.leftFraction + col.widthFraction) * width
                                offset.x in left..right
                            }
                            if (hitWhite != null) {
                                currentOnKeyPressed(hitWhite.note)
                            }
                        }
                        tryAwaitRelease()
                    }
                )
            }
    ) {
        val width = size.width
        val height = size.height
        val whiteCorner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        val blackHeight = height * 0.60f
        val blackCorner = CornerRadius(5.dp.toPx(), 5.dp.toPx())

        // 1. Dibujar teclas blancas
        whiteColumns.forEach { col ->
            val midi = col.note.midiNumber
            val x = col.leftFraction * width
            val w = col.widthFraction * width
            val pad = 1.dp.toPx()

            val isWrong = uiState.wrongNoteMidi == midi
            val isCorrect = uiState.correctFlashMidi == midi
            val isTargetWaiting = isWaiting && targetNote?.midiNote == midi
            val isLive = liveMidi == midi

            val topColor: Color
            val bottomColor: Color
            val labelColor: Color
            when {
                isWrong -> {
                    topColor = DuoCoral
                    bottomColor = DuoCoralDark
                    labelColor = Color.White
                }
                isCorrect -> {
                    topColor = DuoEmerald
                    bottomColor = DuoEmeraldDark
                    labelColor = Color.White
                }
                isTargetWaiting -> {
                    topColor = DuoEmeraldSoft
                    bottomColor = Color(0xFFB6F58C)
                    labelColor = DuoEmeraldDark
                }
                isLive -> {
                    topColor = DuoSkySoft
                    bottomColor = Color(0xFFB3E5FC)
                    labelColor = StudioTextPrimary
                }
                else -> {
                    topColor = KeyWhiteTop
                    bottomColor = KeyWhiteBottom
                    labelColor = StudioTextPrimary
                }
            }

            drawRoundRect(
                brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
                topLeft = Offset(x + pad, 0f),
                size = Size((w - pad * 2f).coerceAtLeast(4f), height - 2.dp.toPx()),
                cornerRadius = whiteCorner
            )
            drawRoundRect(
                color = if (isWrong) DuoCoralDark else if (isTargetWaiting || isCorrect) DuoEmeraldDark else KeyWhiteBorder,
                topLeft = Offset(x + pad, 0f),
                size = Size((w - pad * 2f).coerceAtLeast(4f), height - 2.dp.toPx()),
                cornerRadius = whiteCorner,
                style = Stroke(width = if (isTargetWaiting || isWrong || isCorrect) 2.dp.toPx() else 1.dp.toPx())
            )

            // Etiqueta científica (C4, D4, E4...) en la parte inferior de la tecla blanca
            val labelLayout = textMeasurer.measure(
                text = col.note.label,
                style = whiteLabelStyle.copy(
                    color = labelColor,
                    fontSize = if (w < 34.dp.toPx()) 10.sp else 12.sp
                )
            )
            drawText(
                textLayoutResult = labelLayout,
                topLeft = Offset(
                    x + (w - labelLayout.size.width) / 2f,
                    height - labelLayout.size.height - 7.dp.toPx()
                )
            )

            // Insignia de dedo sugerido cuando la tecla blanca está esperando al usuario
            if (isTargetWaiting && targetNote != null) {
                val badgeRadius = 9.dp.toPx()
                val badgeCenter = Offset(
                    x + w / 2f,
                    height - labelLayout.size.height - 22.dp.toPx()
                )
                drawCircle(
                    color = DuoEmerald,
                    radius = badgeRadius,
                    center = badgeCenter
                )
                val fLayout = textMeasurer.measure(
                    text = targetNote.finger.toString(),
                    style = fingerStyle
                )
                drawText(
                    textLayoutResult = fLayout,
                    topLeft = Offset(
                        badgeCenter.x - fLayout.size.width / 2f,
                        badgeCenter.y - fLayout.size.height / 2f
                    )
                )
            }
        }

        // 2. Dibujar teclas negras encima
        blackColumns.forEach { col ->
            val midi = col.note.midiNumber
            val x = col.leftFraction * width
            val w = col.widthFraction * width

            val isWrong = uiState.wrongNoteMidi == midi
            val isCorrect = uiState.correctFlashMidi == midi
            val isTargetWaiting = isWaiting && targetNote?.midiNote == midi
            val isLive = liveMidi == midi

            val topColor: Color
            val bottomColor: Color
            when {
                isWrong -> {
                    topColor = DuoCoral
                    bottomColor = DuoCoralDark
                }
                isCorrect -> {
                    topColor = DuoEmerald
                    bottomColor = DuoEmeraldDark
                }
                isTargetWaiting -> {
                    topColor = DuoGold
                    bottomColor = Color(0xFFD99A00)
                }
                isLive -> {
                    topColor = DuoSky
                    bottomColor = Color(0xFF1485BD)
                }
                else -> {
                    topColor = KeyBlackTop
                    bottomColor = KeyBlackBottom
                }
            }

            // Sombra sutil debajo de la tecla negra
            drawRoundRect(
                color = Color(0x44000000),
                topLeft = Offset(x + 1.dp.toPx(), 2.dp.toPx()),
                size = Size(w, blackHeight + 2.dp.toPx()),
                cornerRadius = blackCorner
            )
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
                topLeft = Offset(x, 0f),
                size = Size(w, blackHeight),
                cornerRadius = blackCorner
            )
            drawRoundRect(
                color = if (isWrong) Color.White else KeyBlackBorder,
                topLeft = Offset(x, 0f),
                size = Size(w, blackHeight),
                cornerRadius = blackCorner,
                style = Stroke(width = 1.2.dp.toPx())
            )

            // Etiqueta clara en cada tecla negra (C#4, F#4...)
            val blackText = if (w < 24.dp.toPx()) col.note.pitchClass else col.note.label
            val labelLayout = textMeasurer.measure(
                text = blackText,
                style = blackLabelStyle.copy(
                    color = if (isTargetWaiting) StudioTextPrimary else Color.White,
                    fontSize = if (w < 28.dp.toPx()) 8.sp else 9.sp
                )
            )
            drawText(
                textLayoutResult = labelLayout,
                topLeft = Offset(
                    x + (w - labelLayout.size.width) / 2f,
                    blackHeight - labelLayout.size.height - 6.dp.toPx()
                )
            )
        }
    }
}
