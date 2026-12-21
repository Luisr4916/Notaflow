package com.example.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.Piano88Theory
import com.example.model.TranscribedNote
import com.example.ui.theme.DuoEmerald
import com.example.ui.theme.DuoGold
import com.example.ui.theme.DuoSky
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pentagrama doble nativo en Compose Canvas (Clave de Sol + Clave de Fa) cuantizado en 4/4
 * según el tempo BPM configurado por el usuario.
 * - Notas >= Do4 (MIDI 60) se dibujan en Clave de Sol (mano derecha).
 * - Notas < Do4 (MIDI 60) se dibujan en Clave de Fa (mano izquierda).
 */
@Composable
fun GrandStaffCanvas(
    notes: List<TranscribedNote>,
    bpm: Int,
    isPlayingBack: Boolean,
    playheadSec: Float,
    selectedNoteId: String?,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val safeBpm = bpm.coerceIn(40, 220)
    val beatsPerSec = safeBpm / 60f

    val lastBeat = notes.maxOfOrNull { (it.startSec + it.durationSec) * beatsPerSec } ?: 8f
    val measureCount = max(2, ((lastBeat / 4f).toInt() + 1))

    val headerWidthDp = 76.dp
    val measureWidthDp = 176.dp
    val totalWidthDp = headerWidthDp + (measureWidthDp * measureCount) + 24.dp

    val hScroll = rememberScrollState()
    val headerWidthPx = with(density) { headerWidthDp.toPx() }
    val measureWidthPx = with(density) { measureWidthDp.toPx() }
    val beatWidthPx = measureWidthPx / 4f

    LaunchedEffect(isPlayingBack, playheadSec) {
        if (isPlayingBack) {
            val beatX = headerWidthPx + (playheadSec * beatsPerSec) * beatWidthPx
            hScroll.scrollTo((beatX - 180f).roundToInt().coerceAtLeast(0))
        }
    }

    val clefPaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#E2E8F0")
            textSize = with(density) { 26.dp.toPx() }
            isFakeBoldText = true
        }
    }
    val metaPaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#94A3B8")
            textSize = with(density) { 11.dp.toPx() }
            isFakeBoldText = true
        }
    }
    val sharpPaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#FFC800")
            textSize = with(density) { 12.dp.toPx() }
            isFakeBoldText = true
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(276.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF101B2D))
            .testTag("transcription_grand_staff")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(hScroll)
        ) {
            Canvas(
                modifier = Modifier
                    .width(totalWidthDp)
                    .height(276.dp)
            ) {
                val stepGap = size.height / 32f // 1 paso diatónico = medio espacio de pentagrama
                val lineSpacing = stepGap * 2f

                // Posiciones de referencia diatónica:
                // Clave de Sol: línea inferior E4 (diatónica 30), línea superior F5 (diatónica 38)
                // Clave de Fa: línea inferior G2 (diatónica 18), línea superior A3 (diatónica 26)
                val trebleBottomY = size.height * 0.40f
                val bassTopY = size.height * 0.62f
                val bassBottomY = bassTopY + lineSpacing * 4f

                val trebleTopY = trebleBottomY - lineSpacing * 4f
                val staffLineColor = Color(0x70CBD5E1)
                val barLineColor = Color(0x99CBD5E1)

                // Llave izquierda uniendo ambos pentagramas
                drawLine(
                    color = Color(0xFFE2E8F0),
                    start = Offset(16f, trebleTopY),
                    end = Offset(16f, bassBottomY),
                    strokeWidth = 3.2f
                )

                // Dibujar 5 líneas de Clave de Sol y 5 líneas de Clave de Fa
                for (i in 0..4) {
                    val ty = trebleBottomY - i * lineSpacing
                    drawLine(staffLineColor, Offset(16f, ty), Offset(size.width - 16f, ty), 1.4f)
                    val by = bassBottomY - i * lineSpacing
                    drawLine(staffLineColor, Offset(16f, by), Offset(size.width - 16f, by), 1.4f)
                }

                // Etiquetas de claves y compás 4/4
                val nc = drawContext.canvas.nativeCanvas
                nc.drawText("𝄞", 22f, trebleBottomY - lineSpacing * 0.6f, clefPaint)
                nc.drawText("𝄢", 22f, bassTopY + lineSpacing * 2.5f, clefPaint)
                nc.drawText("4", 52f, trebleTopY + lineSpacing * 1.9f, metaPaint)
                nc.drawText("4", 52f, trebleTopY + lineSpacing * 3.7f, metaPaint)
                nc.drawText("4", 52f, bassTopY + lineSpacing * 1.9f, metaPaint)
                nc.drawText("4", 52f, bassTopY + lineSpacing * 3.7f, metaPaint)
                nc.drawText("♩ = $safeBpm BPM", 22f, trebleTopY - 14f, metaPaint)

                // Barras de compás y numeración
                for (m in 0..measureCount) {
                    val mx = headerWidthPx + m * measureWidthPx
                    drawLine(
                        color = barLineColor,
                        start = Offset(mx, trebleTopY),
                        end = Offset(mx, bassBottomY),
                        strokeWidth = if (m == measureCount) 3f else 1.5f
                    )
                    if (m < measureCount) {
                        nc.drawText("${m + 1}", mx + 6f, trebleTopY - 10f, metaPaint)
                    }
                }

                // Dibujar notas cuantizadas a semicorchea (0.25 tiempos)
                val noteRadiusX = stepGap * 1.18f
                val noteRadiusY = stepGap * 0.88f

                for (note in notes) {
                    val quantBeat = ((note.startSec * beatsPerSec) * 4f).roundToInt() / 4f
                    val quantDurBeats = ((note.durationSec * beatsPerSec) * 4f).roundToInt().coerceAtLeast(1) / 4f
                    val x = headerWidthPx + quantBeat * beatWidthPx + 14f

                    val isTreble = note.midi >= 60
                    val diatonic = Piano88Theory.diatonicPosition(note.midi)
                    val y = if (isTreble) {
                        // E4 = 30 está en trebleBottomY
                        trebleBottomY - (diatonic - 30) * stepGap
                    } else {
                        // G2 = 18 está en bassBottomY
                        bassBottomY - (diatonic - 18) * stepGap
                    }

                    // Líneas adicionales (ledger lines), incluyendo Do4 central (diatónica 28)
                    val minStaffDiatonic = if (isTreble) 30 else 18
                    val maxStaffDiatonic = if (isTreble) 38 else 26
                    if (diatonic < minStaffDiatonic) {
                        var d = minStaffDiatonic - 2
                        while (d >= diatonic) {
                            val ly = if (isTreble) trebleBottomY - (d - 30) * stepGap else bassBottomY - (d - 18) * stepGap
                            drawLine(Color(0xBBE2E8F0), Offset(x - noteRadiusX * 1.6f, ly), Offset(x + noteRadiusX * 1.6f, ly), 1.5f)
                            d -= 2
                        }
                    } else if (diatonic > maxStaffDiatonic) {
                        var d = maxStaffDiatonic + 2
                        while (d <= diatonic) {
                            val ly = if (isTreble) trebleBottomY - (d - 30) * stepGap else bassBottomY - (d - 18) * stepGap
                            drawLine(Color(0xBBE2E8F0), Offset(x - noteRadiusX * 1.6f, ly), Offset(x + noteRadiusX * 1.6f, ly), 1.5f)
                            d += 2
                        }
                    }

                    val isSelected = note.id == selectedNoteId
                    val isPlayingNow = isPlayingBack && playheadSec in note.startSec..note.endSec
                    val noteColor = when {
                        isSelected -> Color.White
                        isPlayingNow -> DuoGold
                        isTreble -> DuoEmerald
                        else -> DuoSky
                    }

                    // Sostenido (#) si es tecla negra
                    if (note.isBlackKey) {
                        nc.drawText("#", x - noteRadiusX * 2.25f, y + stepGap * 0.55f, sharpPaint)
                    }

                    // Cabeza de nota: abierta para blanca/redonda (>= 2 tiempos), rellena para negra/corchea/semi
                    val isOpenHead = quantDurBeats >= 1.75f
                    if (isOpenHead) {
                        drawOval(
                            color = noteColor,
                            topLeft = Offset(x - noteRadiusX, y - noteRadiusY),
                            size = Size(noteRadiusX * 2f, noteRadiusY * 2f),
                            style = Stroke(width = 2.4f)
                        )
                    } else {
                        drawOval(
                            color = noteColor,
                            topLeft = Offset(x - noteRadiusX, y - noteRadiusY),
                            size = Size(noteRadiusX * 2f, noteRadiusY * 2f)
                        )
                    }

                    // Plica (stem) salvo redonda (>= 3.5 tiempos)
                    if (quantDurBeats < 3.5f) {
                        val middleLineDiatonic = if (isTreble) 34 else 22
                        val stemUp = diatonic < middleLineDiatonic
                        val stemHeight = lineSpacing * 3.1f
                        val stemX = if (stemUp) x + noteRadiusX - 1f else x - noteRadiusX + 1f
                        val stemEndY = if (stemUp) y - stemHeight else y + stemHeight

                        drawLine(
                            color = noteColor,
                            start = Offset(stemX, y),
                            end = Offset(stemX, stemEndY),
                            strokeWidth = 2f
                        )

                        // Corchete para corchea (0.5) o semicorchea (0.25)
                        if (quantDurBeats <= 0.62f) {
                            val flagDir = if (stemUp) 1f else -1f
                            drawLine(
                                color = noteColor,
                                start = Offset(stemX, stemEndY),
                                end = Offset(stemX + 9f, stemEndY + flagDir * 8f),
                                strokeWidth = 2.2f
                            )
                            if (quantDurBeats <= 0.35f) {
                                drawLine(
                                    color = noteColor,
                                    start = Offset(stemX, stemEndY + flagDir * 6f),
                                    end = Offset(stemX + 9f, stemEndY + flagDir * 14f),
                                    strokeWidth = 2.2f
                                )
                            }
                        }
                    }
                }

                // Cursor de reproducción sobre el pentagrama
                if (isPlayingBack) {
                    val px = headerWidthPx + (playheadSec * beatsPerSec) * beatWidthPx + 14f
                    drawLine(
                        color = DuoSky,
                        start = Offset(px, trebleTopY - 8f),
                        end = Offset(px, bassBottomY + 8f),
                        strokeWidth = 3f
                    )
                }
            }
        }

        if (notes.isEmpty()) {
            Text(
                text = "Pentagrama doble (Sol y Fa · 4/4 a $safeBpm BPM)",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xCCCBD5E1),
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xAA0F172A), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}
