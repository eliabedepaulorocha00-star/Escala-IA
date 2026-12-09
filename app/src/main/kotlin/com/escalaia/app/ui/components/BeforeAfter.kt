package com.escalaia.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Esquerda: original ampliado só com filtro bilinear. Direita: resultado do pipeline.
 * Em 1x o arraste horizontal move o divisor; com zoom, arrastar longe dele move a imagem.
 */
@Composable
fun BeforeAfter(original: ImageBitmap, processed: ImageBitmap, zoom: Int, modifier: Modifier = Modifier) {
    var split by remember { mutableFloatStateOf(0.5f) }
    var pan by remember(zoom) { mutableStateOf(Offset.Zero) }
    val line = MaterialTheme.colorScheme.primary

    Canvas(
        modifier
            .semantics {
                contentDescription = "Comparador antes e depois"
                progressBarRangeInfo = ProgressBarRangeInfo(split, 0f..1f)
                setProgress { split = it.coerceIn(0f, 1f); true }
            }
            .pointerInput(zoom) {
                if (zoom == 1) {
                    // Deixa o arraste vertical livre para rolar a tela.
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        split = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                } else {
                    var onDivider = false
                    detectDragGestures(
                        onDragStart = { onDivider = abs(it.x - split * size.width) < 32.dp.toPx() },
                    ) { change, drag ->
                        change.consume()
                        if (onDivider) {
                            split = (change.position.x / size.width).coerceIn(0f, 1f)
                        } else {
                            val limitX = size.width * (zoom - 1) / 2f
                            val limitY = size.height * (zoom - 1) / 2f
                            pan = Offset(
                                (pan.x + drag.x).coerceIn(-limitX, limitX),
                                (pan.y + drag.y).coerceIn(-limitY, limitY),
                            )
                        }
                    }
                }
            },
    ) {
        val fit = min(size.width / processed.width, size.height / processed.height) * zoom
        val dst = IntSize((processed.width * fit).roundToInt(), (processed.height * fit).roundToInt())
        val offset = IntOffset(
            ((size.width - dst.width) / 2 + pan.x).roundToInt(),
            ((size.height - dst.height) / 2 + pan.y).roundToInt(),
        )
        val x = split * size.width
        // Com zoom, pixels sem suavização na saída permitem inspeção fiel.
        val outputQuality = if (zoom > 1) FilterQuality.None else FilterQuality.Low

        clipRect {
            clipRect(right = x) {
                drawImage(original, dstOffset = offset, dstSize = dst, filterQuality = FilterQuality.Low)
            }
            clipRect(left = x) {
                drawImage(processed, dstOffset = offset, dstSize = dst, filterQuality = outputQuality)
            }
        }
        drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        drawCircle(line, radius = 10.dp.toPx(), center = Offset(x, size.height / 2))
    }
}
