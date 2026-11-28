package com.privatefix.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privatefix.app.core.utils.formatClockTime
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.ui.theme.ChartTokens
import com.privatefix.app.ui.theme.Spacing
import java.util.Locale

data class ChartPoint(
    val timestampMillis: Long,
    val value: Double,
)

@Composable
fun LineChart(
    points: List<ChartPoint>,
    minValue: Double,
    maxValue: Double,
    lineColor: Color,
    modifier: Modifier = Modifier,
    highlightZero: Boolean = false,
    valueFormatter: (Double) -> String = { String.format(Locale.US, "%.2f", it) },
) {
    val context = LocalContext.current
    val textMeasurer = rememberTextMeasurer()
    val tapInsetPx = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val zeroColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val selectedGuideColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val bubbleColor = MaterialTheme.colorScheme.inverseSurface
    val bubbleTextColor = MaterialTheme.colorScheme.inverseOnSurface
    val surfaceColor = MaterialTheme.colorScheme.surface
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val selectedPoint = selectedIndex?.let { points.getOrNull(it) }
    val timeSpanMillis = if (points.size >= 2) {
        (points.last().timestampMillis - points.first().timestampMillis).coerceAtLeast(0L)
    } else {
        0L
    }
    val timeText: (Long) -> String = { millis ->
        if (timeSpanMillis <= 24L * 60L * 60L * 1000L) {
            formatClockTime(context, millis)
        } else {
            formatDateTime(millis)
        }
    }
    val accessibilityLabel = remember(points, valueFormatter) {
        if (points.isEmpty()) {
            "Trend chart, no data"
        } else {
            "Trend chart, ${points.size} samples; latest ${valueFormatter(points.last().value)}, " +
                "minimum ${valueFormatter(points.minOf { it.value })}, " +
                "maximum ${valueFormatter(points.maxOf { it.value })}" +
                "; tap a sample to inspect it; use the point actions to step through samples"
        }
    }
    val accessibilityState = when {
        points.isEmpty() -> "No samples"
        selectedPoint != null -> "Point ${(selectedIndex ?: 0) + 1} of ${points.size}: " +
            "${valueFormatter(selectedPoint.value)} at ${timeText(selectedPoint.timestampMillis)}"
        else -> "Latest point ${points.size} of ${points.size}: " +
            "${valueFormatter(points.last().value)} at ${timeText(points.last().timestampMillis)}"
    }

    fun stepSelection(delta: Int): Boolean {
        if (points.isEmpty()) return false
        val current = selectedIndex ?: points.lastIndex
        selectedIndex = (current + delta).coerceIn(0, points.lastIndex)
        return true
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(ChartTokens.height)
            .padding(vertical = Spacing.xs)
            .pointerInput(points, tapInsetPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        if (!change.pressed) {
                            if (!moved && points.isNotEmpty() && size.width > 0) {
                                val usable = (size.width - tapInsetPx * 2).coerceAtLeast(1f)
                                val fraction = ((down.position.x - tapInsetPx) / usable).coerceIn(0f, 1f)
                                val first = points.first().timestampMillis
                                val span = (points.last().timestampMillis - first).coerceAtLeast(1L)
                                val target = first + (fraction * span).toLong()
                                var bestIndex = 0
                                var bestDistance = Long.MAX_VALUE
                                points.forEachIndexed { index, point ->
                                    val distance = kotlin.math.abs(point.timestampMillis - target)
                                    if (distance < bestDistance) {
                                        bestDistance = distance
                                        bestIndex = index
                                    }
                                }
                                selectedIndex = bestIndex
                            }
                            break
                        }
                        if ((change.position - down.position).getDistance() >
                            viewConfiguration.touchSlop
                        ) {
                            moved = true
                            break
                        }
                    }
                }
            }
            .semantics {
                contentDescription = accessibilityLabel
                stateDescription = accessibilityState
                liveRegion = LiveRegionMode.Polite
                customActions = listOf(
                    CustomAccessibilityAction("Previous point") { stepSelection(-1) },
                    CustomAccessibilityAction("Next point") { stepSelection(1) },
                    CustomAccessibilityAction("Select point") {
                        if (points.isEmpty()) false else {
                            selectedIndex = points.lastIndex
                            true
                        }
                    },
                    CustomAccessibilityAction("Clear point selection") {
                        if (selectedIndex == null) false else {
                            selectedIndex = null
                            true
                        }
                    },
                )
            },
    ) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f || points.isEmpty()) return@Canvas

        repeat(4) { index ->
            val y = height * index / 3f
            drawLine(
                color = gridColor.copy(alpha = ChartTokens.gridAlpha),
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val inset = 4.dp.toPx()
        val usableWidth = (width - inset * 2f).coerceAtLeast(1f)
        val usableHeight = (height - inset * 2f).coerceAtLeast(1f)
        val valueRange = (maxValue - minValue).coerceAtLeast(0.0001)

        fun yFor(value: Double): Float {
            val normalized = ((value - minValue) / valueRange).coerceIn(0.0, 1.0)
            return inset + (1.0 - normalized).toFloat() * usableHeight
        }

        if (highlightZero && minValue < 0.0 && maxValue > 0.0) {
            drawLine(
                color = zeroColor,
                start = Offset(inset, yFor(0.0)),
                end = Offset(width - inset, yFor(0.0)),
                strokeWidth = 1.dp.toPx(),
            )
        }

        if (points.size == 1) {
            drawCircle(
                color = lineColor,
                radius = ChartTokens.pointRadius.toPx() + 1.dp.toPx(),
                center = Offset(width / 2f, yFor(points.first().value)),
            )
            return@Canvas
        }

        val firstTime = points.first().timestampMillis
        val timeSpan = (points.last().timestampMillis - firstTime).coerceAtLeast(1L)

        fun xFor(point: ChartPoint): Float =
            inset + ((point.timestampMillis - firstTime).toFloat() / timeSpan) * usableWidth

        val path = Path()
        points.forEachIndexed { index, point ->
            val x = xFor(point)
            val y = yFor(point.value)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(
                width = ChartTokens.lineWidth.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        val last = points.last()
        drawCircle(
            color = lineColor,
            radius = ChartTokens.pointRadius.toPx(),
            center = Offset(xFor(last), yFor(last.value)),
        )

        if (selectedPoint != null) {
            val x = xFor(selectedPoint)
            val y = yFor(selectedPoint.value)
            // A guide line plus a ringed marker keeps the selection visible
            // without relying on the series colour alone.
            drawLine(
                color = selectedGuideColor,
                start = Offset(x, inset),
                end = Offset(x, height - inset),
                strokeWidth = 1.dp.toPx(),
            )
            drawCircle(
                color = surfaceColor,
                radius = ChartTokens.pointRadius.toPx() + 3.dp.toPx(),
                center = Offset(x, y),
            )
            drawCircle(color = lineColor, radius = ChartTokens.pointRadius.toPx(), center = Offset(x, y))
            val bubble = textMeasurer.measure(
                AnnotatedString(valueFormatter(selectedPoint.value)),
                style = TextStyle(
                    color = bubbleTextColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            val padH = 6.dp.toPx()
            val padV = 3.dp.toPx()
            val bubbleWidth = bubble.size.width + padH * 2
            val bubbleHeight = bubble.size.height + padV * 2
            val bubbleX = (x - bubbleWidth / 2)
                .coerceIn(inset, (width - inset - bubbleWidth).coerceAtLeast(inset))
            val bubbleY = (y - bubbleHeight - 6.dp.toPx()).coerceAtLeast(inset)
            drawRoundRect(
                color = bubbleColor,
                topLeft = Offset(bubbleX, bubbleY),
                size = Size(bubbleWidth, bubbleHeight),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            drawText(
                textLayoutResult = bubble,
                topLeft = Offset(bubbleX + padH, bubbleY + padV),
            )
        }
    }
}

@Composable
fun LabeledLineChart(
    points: List<ChartPoint>,
    minValue: Double,
    maxValue: Double,
    lineColor: Color,
    valueFormatter: (Double) -> String,
    modifier: Modifier = Modifier,
    highlightZero: Boolean = false,
) {
    val context = LocalContext.current
    val timeSpan = if (points.size >= 2) {
        (points.last().timestampMillis - points.first().timestampMillis).coerceAtLeast(0L)
    } else {
        0L
    }
    val timeLabel: (Long) -> String = { millis ->
        if (timeSpan <= 24L * 60L * 60L * 1000L) {
            formatClockTime(context, millis)
        } else {
            formatDateTime(millis)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(
                text = "${valueFormatter(minValue)} – ${valueFormatter(maxValue)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "range",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LineChart(
            points = points,
            minValue = minValue,
            maxValue = maxValue,
            lineColor = lineColor,
            highlightZero = highlightZero,
            valueFormatter = valueFormatter,
            modifier = Modifier.fillMaxWidth(),
        )
        if (points.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = timeLabel(points.first().timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = timeLabel(points.last().timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
fun Sparkline(
    points: List<ChartPoint>,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) return
    val minValue = points.minOf { it.value }
    val maxValue = points.maxOf { it.value }
    val padding = ((maxValue - minValue).coerceAtLeast(1.0) * 0.08).coerceAtLeast(0.35)
    LineChart(
        points = points,
        minValue = minValue - padding,
        maxValue = maxValue + padding,
        lineColor = lineColor,
        modifier = modifier.height(ChartTokens.sparklineHeight),
    )
}
