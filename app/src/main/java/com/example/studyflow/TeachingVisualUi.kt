package com.example.studyflow

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
internal fun TeachingFigure(visual: TeachingVisual?) {
    if (visual == null) return
    val scheme = MaterialTheme.colorScheme
    val paint = remember(scheme) { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scheme.onSurface.toArgb() } }
    val description = when (visual) {
        is TeachingVisual.Mapping -> visual.links.joinToString("，") { "${visual.left[it.first]} 对应 ${visual.right[it.second]}" }
        is TeachingVisual.Polynomial -> "多项式系数（从常数到最高次）${visual.coefficients}，横坐标 ${visual.xMin} 至 ${visual.xMax}" +
            (visual.tangentX?.let { "，在 x=$it 处的切线斜率 ${visual.slope(it)}" } ?: "")
        is TeachingVisual.CoordinatePlane -> "坐标范围 x=${visual.xMin} 至 ${visual.xMax}，y=${visual.yMin} 至 ${visual.yMax}，" +
            "${visual.curves.size} 条曲线、${visual.points.size} 个点、${visual.segments.size} 条线段和 ${visual.intervals.size} 个区间"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = MaterialTheme.shapes.medium, color = scheme.surfaceContainerLowest) {
            val height = if (visual is TeachingVisual.Mapping)
                max(248, 52 + max(visual.left.size, visual.right.size) * 58).dp else 240.dp
            Canvas(Modifier.fillMaxWidth().height(height)
                .semantics { contentDescription = "${visual.caption}。$description" }) {
                paint.textSize = 13.dp.toPx()
                when (visual) {
                    is TeachingVisual.Mapping -> {
                        val leftX = size.width * .20f
                        val rightX = size.width * .80f
                        fun y(index: Int, count: Int) = 40.dp.toPx() + (index + .5f) * (size.height - 58.dp.toPx()) / count
                        drawContext.canvas.nativeCanvas.drawText("X", leftX, 25.dp.toPx(), paint)
                        drawContext.canvas.nativeCanvas.drawText("Y", rightX, 25.dp.toPx(), paint)
                        visual.links.forEach { (from, to) ->
                            arrow(Offset(leftX + 25.dp.toPx(), y(from, visual.left.size)),
                                Offset(rightX - 25.dp.toPx(), y(to, visual.right.size)), scheme.secondary)
                        }
                        listOf(visual.left to leftX, visual.right to rightX).forEach { (labels, x) ->
                            labels.forEachIndexed { index, label ->
                                val center = Offset(x, y(index, labels.size))
                                drawCircle(scheme.surfaceContainerHighest, 22.dp.toPx(), center)
                                paint.textSize = min(13.dp.toPx(), 40.dp.toPx() / label.length.coerceAtLeast(1))
                                drawContext.canvas.nativeCanvas.drawText(label,
                                    x - paint.measureText(label) / 2, center.y - (paint.ascent() + paint.descent()) / 2, paint)
                            }
                        }
                    }
                    is TeachingVisual.Polynomial -> {
                        val margin = 36.dp.toPx()
                        val right = size.width - 18.dp.toPx()
                        val bottom = size.height - 28.dp.toPx()
                        val top = 18.dp.toPx()
                        fun px(x: Double) = margin + ((x - visual.xMin) / (visual.xMax - visual.xMin)).toFloat() * (right - margin)
                        fun py(y: Double) = bottom - ((y - visual.yMin) / (visual.yMax - visual.yMin)).coerceIn(-4.0, 5.0).toFloat() * (bottom - top)
                        repeat(5) { i ->
                            val x = visual.xMin + i * (visual.xMax - visual.xMin) / 4
                            val y = visual.yMin + i * (visual.yMax - visual.yMin) / 4
                            drawLine(scheme.outlineVariant, Offset(px(x), top), Offset(px(x), bottom))
                            drawLine(scheme.outlineVariant, Offset(margin, py(y)), Offset(right, py(y)))
                            paint.textSize = 10.dp.toPx()
                            drawContext.canvas.nativeCanvas.drawText(tick(x), px(x) - 8.dp.toPx(), size.height - 8.dp.toPx(), paint)
                            drawContext.canvas.nativeCanvas.drawText(tick(y), 2.dp.toPx(), py(y), paint)
                        }
                        clipRect(margin, top, right, bottom) {
                            if (0.0 in visual.yMin..visual.yMax) drawLine(scheme.onSurfaceVariant, Offset(margin, py(0.0)), Offset(right, py(0.0)), 1.5.dp.toPx())
                            if (0.0 in visual.xMin..visual.xMax) drawLine(scheme.onSurfaceVariant, Offset(px(0.0), top), Offset(px(0.0), bottom), 1.5.dp.toPx())
                            val path = Path()
                            repeat(241) { i ->
                                val x = visual.xMin + i * (visual.xMax - visual.xMin) / 240
                                val y = visual.value(x)
                                if (i == 0) path.moveTo(px(x), py(y)) else path.lineTo(px(x), py(y))
                            }
                            drawPath(path, scheme.primary, style = Stroke(2.5.dp.toPx()))
                            visual.tangentX?.let { x ->
                                val y = visual.value(x)
                                val slope = visual.slope(x)
                                drawLine(scheme.secondary,
                                    Offset(px(visual.xMin), py(y + slope * (visual.xMin - x))),
                                    Offset(px(visual.xMax), py(y + slope * (visual.xMax - x))), 2.dp.toPx())
                                drawCircle(scheme.secondary, 4.dp.toPx(), Offset(px(x), py(y)))
                            }
                        }
                    }
                    is TeachingVisual.CoordinatePlane -> {
                        val margin = 36.dp.toPx()
                        val right = size.width - 18.dp.toPx()
                        val bottom = size.height - 28.dp.toPx()
                        val top = 18.dp.toPx()
                        fun px(x: Double) = margin + ((x - visual.xMin) / (visual.xMax - visual.xMin)).toFloat() * (right - margin)
                        fun py(y: Double) = bottom - ((y - visual.yMin) / (visual.yMax - visual.yMin)).toFloat() * (bottom - top)
                        repeat(5) { i ->
                            val x = visual.xMin + i * (visual.xMax - visual.xMin) / 4
                            val y = visual.yMin + i * (visual.yMax - visual.yMin) / 4
                            drawLine(scheme.outlineVariant, Offset(px(x), top), Offset(px(x), bottom))
                            drawLine(scheme.outlineVariant, Offset(margin, py(y)), Offset(right, py(y)))
                            paint.textSize = 10.dp.toPx()
                            drawContext.canvas.nativeCanvas.drawText(tick(x), px(x) - 8.dp.toPx(), size.height - 8.dp.toPx(), paint)
                            drawContext.canvas.nativeCanvas.drawText(tick(y), 2.dp.toPx(), py(y), paint)
                        }
                        if (0.0 in visual.yMin..visual.yMax) drawLine(scheme.onSurfaceVariant, Offset(margin, py(0.0)), Offset(right, py(0.0)), 1.5.dp.toPx())
                        if (0.0 in visual.xMin..visual.xMax) drawLine(scheme.onSurfaceVariant, Offset(px(0.0), top), Offset(px(0.0), bottom), 1.5.dp.toPx())
                        visual.intervals.forEach { (from, to) ->
                            drawRect(scheme.tertiary.copy(alpha = .15f), Offset(px(from), top),
                                Size((px(to) - px(from)).coerceAtLeast(0f), bottom - top))
                        }
                        visual.curves.forEachIndexed { index, curve ->
                            val path = Path()
                            var connected = false
                            repeat(161) { sample ->
                                val x = visual.xMin + sample * (visual.xMax - visual.xMin) / 160
                                val y = curve.value(x)
                                val mapped = py(y)
                                if (!y.isFinite() || !mapped.isFinite()) connected = false
                                else {
                                    if (connected) path.lineTo(px(x), mapped) else path.moveTo(px(x), mapped)
                                    connected = true
                                }
                            }
                            clipRect(margin, top, right, bottom) {
                                drawPath(path, if (index % 2 == 0) scheme.primary else scheme.secondary,
                                    style = Stroke(2.5.dp.toPx()))
                            }
                        }
                        visual.segments.forEach { segment ->
                            drawLine(scheme.secondary, Offset(px(segment.x1), py(segment.y1)),
                                Offset(px(segment.x2), py(segment.y2)), 2.5.dp.toPx())
                        }
                        visual.points.forEach { point ->
                            val center = Offset(px(point.x), py(point.y))
                            drawCircle(scheme.tertiary, 5.dp.toPx(), center)
                            if (point.label.isNotBlank()) {
                                paint.textSize = 12.dp.toPx()
                                drawContext.canvas.nativeCanvas.drawText(point.label, center.x + 6.dp.toPx(), center.y - 6.dp.toPx(), paint)
                            }
                        }
                    }
                }
            }
        }
        Text(visual.caption, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
    }
}

private fun tick(number: Double): String = String.format(Locale.ROOT, "%.2f", number).trimEnd('0').trimEnd('.')

private fun DrawScope.arrow(from: Offset, to: Offset, color: Color) {
    drawLine(color, from, to, 2.dp.toPx())
    val angle = atan2(to.y - from.y, to.x - from.x)
    val length = 8.dp.toPx()
    for (delta in listOf(-.45f, .45f)) {
        drawLine(color, to, Offset(to.x - cos(angle + delta) * length, to.y - sin(angle + delta) * length), 2.dp.toPx())
    }
}
