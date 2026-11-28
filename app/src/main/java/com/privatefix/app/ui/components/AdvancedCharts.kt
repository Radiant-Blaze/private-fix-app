package com.privatefix.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privatefix.app.core.utils.formatClockTime
import com.privatefix.app.core.utils.formatDayMonthTime
import com.privatefix.app.ui.theme.ChartTokens
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

enum class ScrubActivation {
    /** Selection follows the first touch immediately (default). */
    Immediate,

    /** Requires a long-press before scrubbing, so parent scroll containers keep priority. */
    LongPress,
}

@Composable
fun DetailedLineChart(
    points: List<ChartPoint>,
    title: String,
    valueFormatter: (Double) -> String,
    lineColor: Color,
    modifier: Modifier = Modifier,
    minValue: Double? = null,
    maxValue: Double? = null,
    minValueSpan: Double? = null,
    expectedIntervalMillis: Long? = null,
    emptyMessage: String = "Collecting live samples. Keep this screen open.",
    axisUnit: String? = null,
    allowSinglePoint: Boolean = false,
    endTimestampMillis: Long? = null,
    chartHeight: Dp = 148.dp,
    axisWidth: Dp = 46.dp,
    scrubActivation: ScrubActivation = ScrubActivation.Immediate,
    highlightZero: Boolean = false,
    connectPoints: Boolean = true,
    panEnabled: Boolean = false,
    brushEnabled: Boolean = false,
    brushRangeMillis: LongRange? = null,
    onPanByMillis: (Long) -> Unit = {},
    onBrushSelected: (Long, Long) -> Unit = { _, _ -> },
    shadedRanges: List<LongRange> = emptyList(),
    shadedColor: Color? = null,
    shadedCaption: String? = null,
) {
    val context = LocalContext.current
    val textMeasurer = rememberTextMeasurer()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // No upper cap: 2.0x font/display scaling must keep axis text legible.
    // The plot grows with the text so the three stacked Y labels never collide.
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val effectiveChartHeight = chartHeight * fontScale
    val (axisMin, axisMax) = remember(points, minValue, maxValue, minValueSpan) {
        val actualMin = points.minOfOrNull { it.value } ?: 0.0
        val actualMax = points.maxOfOrNull { it.value } ?: 1.0
        val spread = (actualMax - actualMin).coerceAtLeast(1.0)
        var rawMin = minValue ?: (actualMin - spread * 0.08)
        var rawMax = maxValue ?: (actualMax + spread * 0.08)
        if (rawMax <= rawMin) {
            rawMin -= 0.5
            rawMax = rawMin + 1.0
        }
        if (minValueSpan != null && rawMax - rawMin < minValueSpan) {
            val center = (rawMin + rawMax) / 2.0
            rawMin = center - minValueSpan / 2.0
            rawMax = center + minValueSpan / 2.0
        }
        rawMin to rawMax
    }
    val axisLabelStyle = MaterialTheme.typography.labelSmall
    val axisMaxLabel = valueFormatter(axisMax)
    val axisMidLabel = valueFormatter((axisMax + axisMin) / 2.0)
    val axisMinLabel = valueFormatter(axisMin)
    val measuredAxisLabelWidthPx = remember(
        axisMaxLabel,
        axisMidLabel,
        axisMinLabel,
        axisLabelStyle,
        density,
    ) {
        maxOf(
            textMeasurer.measure(axisMaxLabel, style = axisLabelStyle, maxLines = 1).size.width,
            textMeasurer.measure(axisMidLabel, style = axisLabelStyle, maxLines = 1).size.width,
            textMeasurer.measure(axisMinLabel, style = axisLabelStyle, maxLines = 1).size.width,
        )
    }
    val effectiveAxisWidth = maxOf(
        axisWidth * fontScale,
        with(density) { measuredAxisLabelWidthPx.toDp() + 8.dp },
    )
    val domainEndMillis = maxOf(
        points.lastOrNull()?.timestampMillis ?: 0L,
        endTimestampMillis ?: 0L,
    )
    val spanMillis = if (points.isNotEmpty()) {
        (domainEndMillis - points.first().timestampMillis).coerceAtLeast(0L)
    } else {
        0L
    }
    val axisFormatter: (Long) -> String = remember(spanMillis, context) {
        val dayFormat = SimpleDateFormat("d MMM", Locale.getDefault())
        val monthFormat = SimpleDateFormat("MMM", Locale.getDefault())
        val formatter: (Long) -> String = { millis ->
            when {
                spanMillis <= DAY_MILLIS -> formatClockTime(context, millis)
                spanMillis <= 45L * DAY_MILLIS -> dayFormat.format(Date(millis))
                else -> monthFormat.format(Date(millis))
            }
        }
        formatter
    }
    val detailFormatter: (Long) -> String = remember(spanMillis, context) {
        val monthFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())
        val formatter: (Long) -> String = { millis ->
            when {
                spanMillis <= DAY_MILLIS -> formatClockTime(context, millis)
                spanMillis <= 45L * DAY_MILLIS -> formatDayMonthTime(context, millis)
                else -> monthFormat.format(Date(millis))
            }
        }
        formatter
    }

    val gapLimit = remember(points, expectedIntervalMillis) {
        if (expectedIntervalMillis != null) {
            expectedIntervalMillis * 3L
        } else {
            val gaps = points.zipWithNext { a, b -> b.timestampMillis - a.timestampMillis }
                .filter { it > 0L }
            (gaps.sorted().getOrNull(gaps.size / 2) ?: 1_000L) * 4L
        }
    }
    val hasGap = remember(points, domainEndMillis, gapLimit) {
        points.zipWithNext().any { (a, b) ->
            b.timestampMillis - a.timestampMillis > gapLimit
        } || (points.isNotEmpty() && domainEndMillis - points.last().timestampMillis > gapLimit)
    }

    var selectedAtMillis by remember { mutableStateOf<Long?>(null) }
    val selectedPoint = selectedAtMillis?.let { selected ->
        points.firstOrNull { it.timestampMillis == selected }
    }
    val pointsState = rememberUpdatedState(points)
    val domainEndState = rememberUpdatedState(domainEndMillis)
    val latest = selectedPoint ?: points.lastOrNull()
    val latestLabel = latest?.let { valueFormatter(it.value) } ?: "—"

    // Accessibility stepping: TalkBack custom actions move the selection one
    // sample at a time; the updated state description reports the new point.
    fun selectPointStep(delta: Int): Boolean {
        val samples = pointsState.value
        if (samples.isEmpty()) return false
        val currentIndex = selectedAtMillis?.let { selected ->
            samples.indexOfFirst { it.timestampMillis == selected }
        }?.takeIf { it >= 0 } ?: samples.lastIndex
        val targetIndex = (currentIndex + delta).coerceIn(0, samples.lastIndex)
        selectedAtMillis = samples[targetIndex].timestampMillis
        return true
    }

    val chartTitle: @Composable () -> Unit = {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = when {
                points.isEmpty() -> "No samples"
                selectedPoint != null -> detailFormatter(selectedPoint.timestampMillis)
                else -> "${points.size} samples · latest ${detailFormatter(points.last().timestampMillis)}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val chartValue: @Composable (Alignment.Horizontal) -> Unit = { horizontal ->
        Column(horizontalAlignment = horizontal) {
            Text(
                text = latestLabel,
                style = MaterialTheme.typography.headlineSmall,
                color = lineColor,
            )
            axisUnit?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        // At 2.0x the value would squeeze the title into a vertical strip; stack
        // the headline value under the title instead. 1.0x keeps the row layout.
        if (fontScale >= 1.5f) {
            Column(Modifier.fillMaxWidth()) {
                chartTitle()
                chartValue(Alignment.Start)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    chartTitle()
                }
                chartValue(Alignment.End)
            }
        }
        Spacer(Modifier.height(Spacing.sm))

        if (points.isEmpty() || (points.size < 2 && !allowSinglePoint)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = chartHeight)
                    .padding(vertical = Spacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Spacing.xl),
                )
            }
        } else {
            var chartWidth by remember { mutableStateOf(0f) }
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .width(effectiveAxisWidth)
                        .height(effectiveChartHeight)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = axisMaxLabel,
                        style = axisLabelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = axisMidLabel,
                        style = axisLabelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = axisMinLabel,
                        style = axisLabelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val gridColor = MaterialTheme.colorScheme.outlineVariant
                val selectedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                val bubbleColor = MaterialTheme.colorScheme.inverseSurface
                val bubbleTextColor = MaterialTheme.colorScheme.inverseOnSurface
                val leftInsetPx = with(density) { 2.dp.toPx() }
                val rightInsetPx = leftInsetPx
                val brushState = rememberUpdatedState(brushRangeMillis)
                val panCallback = rememberUpdatedState(onPanByMillis)
                val brushCallback = rememberUpdatedState(onBrushSelected)
                fun timestampAtX(x: Float): Long {
                    val pts = pointsState.value
                    if (pts.isEmpty()) return 0L
                    val usable = (chartWidth - leftInsetPx - rightInsetPx).coerceAtLeast(1f)
                    val first = pts.first().timestampMillis
                    val span = (domainEndState.value - first).coerceAtLeast(1L)
                    val fraction = ((x - leftInsetPx) / usable).coerceIn(0f, 1f)
                    return first + (fraction * span).toLong()
                }
                fun nearestPointTo(target: Long): ChartPoint? {
                    val pts = pointsState.value
                    if (pts.isEmpty()) return null
                    var low = 0
                    var high = pts.lastIndex
                    while (low < high) {
                        val mid = (low + high) / 2
                        if (pts[mid].timestampMillis < target) low = mid + 1 else high = mid
                    }
                    val nearest = if (low > 0 &&
                        kotlin.math.abs(pts[low - 1].timestampMillis - target) <=
                        kotlin.math.abs(pts[low].timestampMillis - target)
                    ) {
                        low - 1
                    } else {
                        low
                    }
                    return pts[nearest]
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(effectiveChartHeight)
                        .onSizeChanged { chartWidth = it.width.toFloat() }
                        .pointerInput(scrubActivation, panEnabled, brushEnabled, chartWidth) {
                            var lastTickAt: Long? = null
                            fun selectAt(offset: Offset) {
                                if (chartWidth <= 0f) return
                                val point = nearestPointTo(timestampAtX(offset.x)) ?: return
                                if (point.timestampMillis != lastTickAt) {
                                    if (lastTickAt != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastTickAt = point.timestampMillis
                                }
                                selectedAtMillis = point.timestampMillis
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var anchor = down.position
                                var horizontal = false
                                var lastPosition = down.position
                                val gestureMode = when { brushEnabled -> 2; panEnabled -> 1; else -> 0 }
                                val brushStart = if (gestureMode == 2) timestampAtX(down.position.x) else null
                                if (gestureMode == 0 && scrubActivation == ScrubActivation.LongPress) {
                                    val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    anchor = longPress.position
                                    horizontal = true
                                    selectAt(anchor)
                                } else if (gestureMode == 0) selectAt(down.position)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (gestureMode == 2 && brushStart != null) brushCallback.value(brushStart, timestampAtX(change.position.x))
                                        break
                                    }
                                    val dx = change.position.x - anchor.x
                                    val dy = change.position.y - anchor.y
                                    if (!horizontal) {
                                        val slop = viewConfiguration.touchSlop
                                        if (kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) break
                                        if (kotlin.math.abs(dx) > slop) horizontal = true
                                    }
                                    if (horizontal) {
                                        when (gestureMode) {
                                            1 -> {
                                                val pts = pointsState.value
                                                val span = (domainEndState.value - (pts.firstOrNull()?.timestampMillis ?: 0L)).coerceAtLeast(1L)
                                                val usable = (chartWidth - leftInsetPx - rightInsetPx).coerceAtLeast(1f)
                                                panCallback.value((-(change.position.x - lastPosition.x) / usable * span).toLong())
                                                lastPosition = change.position
                                            }
                                            2 -> Unit
                                            else -> selectAt(change.position)
                                        }
                                        change.consume()
                                    }
                                }
                            }
                        }
                        // A tap selects the nearest sample for every activation
                        // mode, including LongPress, where the scrub gesture waits
                        // for a long press. This recognizer never consumes events,
                        // so vertical scroll containers keep their drag.
                        //
                        // It must NOT be attached while brush/pan owns the chart:
                        // awaitEachGesture blocks that return without waiting for
                        // a pointer let awaitAllPointersUp() finish immediately,
                        // which spins the pointer coroutine on the main thread and
                        // makes Compose's idling resource never settle.
                        .then(
                            if (brushEnabled || panEnabled) {
                                Modifier
                            } else {
                                Modifier.pointerInput(points, chartWidth) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        var moved = false
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (change.isConsumed) break
                                            if (!change.pressed) {
                                                if (!moved) {
                                                    nearestPointTo(timestampAtX(down.position.x))?.let { point ->
                                                        selectedAtMillis = point.timestampMillis
                                                    }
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
                            },
                        )
                        .semantics {
                            contentDescription = "$title chart with ${points.size} samples; " +
                                "minimum ${valueFormatter(axisMin)}, maximum ${valueFormatter(axisMax)}, " +
                                "latest $latestLabel" +
                                (if (shadedRanges.isNotEmpty()) {
                                    "; ${shadedRanges.size} hatched charging intervals"
                                } else {
                                    ""
                                }) +
                                (if (!connectPoints) "; discrete points, not connected" else "") +
                                "; tap a sample to inspect it; use the point actions to step through samples"
                            stateDescription = selectedPoint?.let { point ->
                                val index = points.indexOfFirst {
                                    it.timestampMillis == point.timestampMillis
                                }
                                "Point ${index + 1} of ${points.size}: " +
                                    "${valueFormatter(point.value)} at " +
                                    detailFormatter(point.timestampMillis)
                            } ?: points.lastOrNull()?.let { point ->
                                "Latest point ${points.size} of ${points.size}: " +
                                    "${valueFormatter(point.value)} at " +
                                    detailFormatter(point.timestampMillis)
                            } ?: "No samples"
                            customActions = listOf(
                                CustomAccessibilityAction("Previous point") {
                                    selectPointStep(-1)
                                },
                                CustomAccessibilityAction("Next point") {
                                    selectPointStep(1)
                                },
                                CustomAccessibilityAction("Select point") {
                                    val newest = pointsState.value.lastOrNull()
                                    if (newest == null) {
                                        false
                                    } else {
                                        selectedAtMillis = newest.timestampMillis
                                        true
                                    }
                                },
                                CustomAccessibilityAction("Clear point selection") {
                                    if (selectedAtMillis == null) {
                                        false
                                    } else {
                                        selectedAtMillis = null
                                        true
                                    }
                                },
                            )
                        },
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(effectiveChartHeight),
                    ) {
                        val leftInset = 2.dp.toPx()
                        val rightInset = 8.dp.toPx()
                        val topInset = 5.dp.toPx()
                        val bottomInset = 5.dp.toPx()
                        val usableWidth = (size.width - leftInset - rightInset).coerceAtLeast(1f)
                        val usableHeight = (size.height - topInset - bottomInset).coerceAtLeast(1f)
                        val valueRange = (axisMax - axisMin).coerceAtLeast(0.0001)

                        fun xFor(point: ChartPoint): Float {
                            val first = points.first().timestampMillis
                            val span = (domainEndMillis - first).coerceAtLeast(1L)
                            return leftInset + (point.timestampMillis - first).toFloat() / span * usableWidth
                        }

                        fun yFor(value: Double): Float {
                            val normalized = ((value - axisMin) / valueRange).coerceIn(0.0, 1.0)
                            return topInset + (1.0 - normalized).toFloat() * usableHeight
                        }

                        repeat(4) { index ->
                            val y = topInset + usableHeight * index / 3f
                            drawLine(
                                color = gridColor.copy(alpha = ChartTokens.gridAlpha),
                                start = Offset(leftInset, y),
                                end = Offset(size.width - rightInset, y),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        repeat(3) { index ->
                            val x = leftInset + usableWidth * index / 2f
                            drawLine(
                                color = gridColor.copy(alpha = ChartTokens.gridAlpha * 0.55f),
                                start = Offset(x, topInset),
                                end = Offset(x, size.height - bottomInset),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        if (highlightZero && axisMin < 0.0 && axisMax > 0.0) {
                            drawLine(
                                color = gridColor.copy(alpha = 0.9f),
                                start = Offset(leftInset, yFor(0.0)),
                                end = Offset(size.width - rightInset, yFor(0.0)),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        if (shadedRanges.isNotEmpty() && shadedColor != null) {
                            val firstTimestamp = points.first().timestampMillis
                            val shadedSpanMillis = (domainEndMillis - firstTimestamp).coerceAtLeast(1L)
                            shadedRanges.forEach { range ->
                                val rangeStart = minOf(range.first, range.last)
                                val rangeEnd = maxOf(range.first, range.last)
                                val left = (leftInset +
                                    (rangeStart - firstTimestamp).toFloat() / shadedSpanMillis * usableWidth)
                                    .coerceIn(leftInset, size.width - rightInset)
                                val right = (leftInset +
                                    (rangeEnd - firstTimestamp).toFloat() / shadedSpanMillis * usableWidth)
                                    .coerceIn(leftInset, size.width - rightInset)
                                if (right > left) {
                                    val bandBottom = topInset + usableHeight
                                    drawRect(
                                        color = shadedColor.copy(alpha = 0.14f),
                                        topLeft = Offset(left, topInset),
                                        size = Size(right - left, usableHeight),
                                    )
                                    // A wash alone is ~1.1:1 and color-only. Hatch
                                    // plus a strong top edge keeps the band legible
                                    // in grayscale and under low contrast settings.
                                    clipRect(left, topInset, right, bandBottom) {
                                        val hatchStep = 8.dp.toPx()
                                        var hatchX = left - usableHeight
                                        while (hatchX < right) {
                                            drawLine(
                                                color = shadedColor.copy(alpha = 0.38f),
                                                start = Offset(hatchX, bandBottom),
                                                end = Offset(hatchX + usableHeight, topInset),
                                                strokeWidth = 1.dp.toPx(),
                                            )
                                            hatchX += hatchStep
                                        }
                                    }
                                    drawLine(
                                        color = shadedColor.copy(alpha = 0.9f),
                                        start = Offset(left, topInset),
                                        end = Offset(right, topInset),
                                        strokeWidth = 3.dp.toPx(),
                                    )
                                    drawLine(
                                        color = shadedColor.copy(alpha = 0.7f),
                                        start = Offset(left, topInset),
                                        end = Offset(left, bandBottom),
                                        strokeWidth = 1.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(
                                            floatArrayOf(3.dp.toPx(), 3.dp.toPx()),
                                        ),
                                    )
                                    drawLine(
                                        color = shadedColor.copy(alpha = 0.7f),
                                        start = Offset(right, topInset),
                                        end = Offset(right, bandBottom),
                                        strokeWidth = 1.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(
                                            floatArrayOf(3.dp.toPx(), 3.dp.toPx()),
                                        ),
                                    )
                                }
                            }
                        }
                        brushState.value?.let { range ->
                            fun xForTime(timestamp: Long): Float {
                                val first = points.first().timestampMillis
                                val span = (domainEndMillis - first).coerceAtLeast(1L)
                                return leftInset + (timestamp - first).toFloat() / span * usableWidth
                            }
                            val left = xForTime(minOf(range.first, range.last)).coerceIn(leftInset, size.width - rightInset)
                            val right = xForTime(maxOf(range.first, range.last)).coerceIn(leftInset, size.width - rightInset)
                            drawRect(color = lineColor.copy(alpha = 0.16f), topLeft = Offset(left, topInset), size = Size((right - left).coerceAtLeast(0f), usableHeight))
                        }

                        if (connectPoints) {
                            val path = Path()
                            val gapPath = Path()
                            var pathStarted = false
                            points.forEachIndexed { index, point ->
                                val x = xFor(point)
                                val y = yFor(point.value)
                                val previous = points.getOrNull(index - 1)
                                val continuous = previous != null &&
                                    point.timestampMillis - previous.timestampMillis <= gapLimit
                                if (!pathStarted || !continuous) {
                                    if (previous != null && !continuous) {
                                        gapPath.moveTo(xFor(previous), yFor(previous.value))
                                        gapPath.lineTo(x, y)
                                    }
                                    path.moveTo(x, y)
                                    pathStarted = true
                                } else {
                                    path.lineTo(x, y)
                                }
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
                            drawPath(
                                path = gapPath,
                                color = lineColor.copy(alpha = 0.55f),
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(
                                        floatArrayOf(2.dp.toPx(), 4.dp.toPx()),
                                        0f,
                                    ),
                                ),
                            )
                        } else {
                            // Discrete events (for example completed charging
                            // sessions) must not imply values between points.
                            points.forEach { point ->
                                drawCircle(
                                    color = lineColor,
                                    radius = ChartTokens.pointRadius.toPx(),
                                    center = Offset(xFor(point), yFor(point.value)),
                                )
                            }
                        }

                        if (selectedPoint != null) {
                            val x = xFor(selectedPoint)
                            val y = yFor(selectedPoint.value)
                            drawLine(
                                color = selectedColor,
                                start = Offset(x, topInset),
                                end = Offset(x, size.height - bottomInset),
                                strokeWidth = 1.dp.toPx(),
                            )
                            drawCircle(
                                color = lineColor,
                                radius = ChartTokens.pointRadius.toPx() + 1.dp.toPx(),
                                center = Offset(x, y),
                            )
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
                                .coerceIn(leftInset, (size.width - rightInset - bubbleWidth).coerceAtLeast(leftInset))
                            val bubbleY = (y - bubbleHeight - 6.dp.toPx()).coerceAtLeast(topInset)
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
                        } else {
                            val last = points.last()
                            drawCircle(
                                color = lineColor,
                                radius = ChartTokens.pointRadius.toPx(),
                                center = Offset(xFor(last), yFor(last.value)),
                            )
                        }
                    }
                }
            }
            val midMillis = (points.first().timestampMillis + domainEndMillis) / 2
            val startAxisLabel = axisFormatter(points.first().timestampMillis)
            val midAxisLabel = axisFormatter(midMillis)
            val endAxisLabel = axisFormatter(domainEndMillis)
            val widestAxisLabelPx = remember(
                startAxisLabel,
                midAxisLabel,
                endAxisLabel,
                axisLabelStyle,
                density,
            ) {
                maxOf(
                    textMeasurer.measure(startAxisLabel, style = axisLabelStyle, maxLines = 1).size.width,
                    textMeasurer.measure(midAxisLabel, style = axisLabelStyle, maxLines = 1).size.width,
                    textMeasurer.measure(endAxisLabel, style = axisLabelStyle, maxLines = 1).size.width,
                )
            }
            val axisLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = effectiveAxisWidth, top = 4.dp),
            ) {
                // Three labels need a third of the plot width each. At large font
                // scales the midpoint moves to its own line instead of ellipsizing
                // axis values; at 1.0x the single-row layout is unchanged.
                val singleLineWidth = with(density) { widestAxisLabelPx.toDp() }
                if (singleLineWidth * 3 > maxWidth) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                text = startAxisLabel,
                                style = axisLabelStyle,
                                color = axisLabelColor,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = endAxisLabel,
                                style = axisLabelStyle,
                                color = axisLabelColor,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.End,
                            )
                        }
                        Text(
                            text = midAxisLabel,
                            style = axisLabelStyle,
                            color = axisLabelColor,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            text = startAxisLabel,
                            style = axisLabelStyle,
                            color = axisLabelColor,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = midAxisLabel,
                            style = axisLabelStyle,
                            color = axisLabelColor,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = endAxisLabel,
                            style = axisLabelStyle,
                            color = axisLabelColor,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (hasGap && connectPoints) {
                Text(
                    text = "Dotted = no samples (app asleep or out of range)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = effectiveAxisWidth, top = 2.dp),
                )
            }
            if (shadedCaption != null) {
                Text(
                    text = shadedCaption,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = effectiveAxisWidth, top = 2.dp),
                )
            }
            if (points.size >= 2) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = effectiveAxisWidth, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectedPoint != null) {
                            "Selected ${valueFormatter(selectedPoint.value)} at ${detailFormatter(selectedPoint.timestampMillis)}"
                        } else if (scrubActivation == ScrubActivation.LongPress) {
                            "Tap a sample, or long-press and drag to inspect"
                        } else {
                            "Tap or drag the plot to inspect a sample"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                // Announce the new point after a custom action or
                                // scrub, but never announce the idle instruction.
                                if (selectedPoint != null) {
                                    liveRegion = LiveRegionMode.Polite
                                }
                            },
                    )
                    if (selectedPoint != null) {
                        Text(
                            text = "Latest",
                            style = MaterialTheme.typography.labelSmall,
                            color = lineColor,
                            modifier = Modifier
                                .clickable { selectedAtMillis = null }
                                .padding(start = Spacing.sm, top = 2.dp, bottom = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ChartStats(
    points: List<ChartPoint>,
    valueFormatter: (Double) -> String,
    modifier: Modifier = Modifier,
    includeAverage: Boolean = true,
    averageLabel: String = "AVG",
) {
    if (points.isEmpty()) return
    val (min, max, average) = remember(points) {
        Triple(
            points.minOf { it.value },
            points.maxOf { it.value },
            points.sumOf { it.value } / points.size,
        )
    }
    val stats = buildList {
        add("MIN" to valueFormatter(min))
        add("MAX" to valueFormatter(max))
        if (includeAverage) add(averageLabel to valueFormatter(average))
        add("N" to points.size.toString())
    }
    val statWeights = stats.indices.map { index -> if (index == stats.lastIndex) 0.6f else 1f }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall
    val valueStyle = MaterialTheme.typography.bodyMedium
    val widestStatPx = remember(stats, labelStyle, valueStyle, density, textMeasurer) {
        stats.maxOf { (label, value) ->
            maxOf(
                textMeasurer.measure(label, style = labelStyle, maxLines = 1).size.width,
                textMeasurer.measure(value, style = valueStyle, maxLines = 1).size.width,
            )
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widestStat = with(density) { widestStatPx.toDp() }
        val requiredWidth = widestStat * stats.size.toFloat() +
            Spacing.sm * (stats.size - 1).toFloat()
        if (requiredWidth <= maxWidth) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                stats.forEachIndexed { index, (label, value) ->
                    ChartStat(label, value, Modifier.weight(statWeights[index]))
                }
            }
        } else {
            // At 2.0x four stat columns cannot hold their values; split into rows.
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                stats.chunked(2).forEach { rowStats ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        rowStats.forEach { (label, value) ->
                            ChartStat(label, value, Modifier.weight(1f))
                        }
                        if (rowStats.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChartStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** How a series is drawn, so a legend line is not distinguished by colour alone. */
enum class LegendPattern(val spokenLabel: String) {
    Solid("solid line"),
    Dashed("dashed line"),
    Dotted("dotted line"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLegend(
    items: List<Pair<String, Color>>,
    modifier: Modifier = Modifier,
    patterns: List<LegendPattern> = emptyList(),
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        items.forEachIndexed { index, (label, color) ->
            val pattern = patterns.getOrElse(index) { LegendPattern.Solid }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    // Colour alone cannot identify a series; announce the line
                    // style that the plot actually uses.
                    contentDescription = "$label, ${pattern.spokenLabel}"
                },
            ) {
                Canvas(Modifier.width(16.dp).height(8.dp)) {
                    drawLine(
                        color = color,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = when (pattern) {
                            LegendPattern.Solid -> null
                            LegendPattern.Dashed -> PathEffect.dashPathEffect(
                                floatArrayOf(4.dp.toPx(), 3.dp.toPx()),
                            )
                            LegendPattern.Dotted -> PathEffect.dashPathEffect(
                                floatArrayOf(1.5.dp.toPx(), 3.dp.toPx()),
                            )
                        },
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One normalized sample: [fraction] is 0..1 of the parent session duration. */
data class NormalizedPoint(val fraction: Double, val value: Double)

data class NormalizedSeriesSpec(
    val label: String,
    val points: List<NormalizedPoint>,
    val color: Color,
)

/**
 * Overlays two or more series on a shared normalized X axis (0..100% of a
 * session). The chart exposes its Y range, X range, and sample counts in text
 * and in its accessibility description; callers provide a table alternative.
 */
@Composable
fun NormalizedComparisonChart(
    series: List<NormalizedSeriesSpec>,
    title: String,
    valueFormatter: (Double) -> String,
    minValue: Double,
    maxValue: Double,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 148.dp,
    emptyMessage: String = "No comparable samples were saved.",
) {
    val populated = series.filter { it.points.isNotEmpty() }
    if (populated.isEmpty()) {
        Column(modifier.fillMaxWidth()) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val dataMin = populated.minOf { item -> item.points.minOf { it.value } }
    val dataMax = populated.maxOf { item -> item.points.maxOf { it.value } }
    val axisMin = minOf(minValue, dataMin)
    val rawAxisMax = maxOf(maxValue, dataMax)
    val axisMax = if (rawAxisMax <= axisMin) axisMin + 1.0 else rawAxisMax
    val valueRange = axisMax - axisMin
    val sampleCount = populated.sumOf { it.points.size }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val effectiveChartHeight = chartHeight * fontScale
    val axisLabelStyle = MaterialTheme.typography.labelSmall
    val maxLabel = valueFormatter(axisMax)
    val midLabel = valueFormatter((axisMax + axisMin) / 2.0)
    val minLabel = valueFormatter(axisMin)
    val measuredAxisLabelWidthPx = remember(maxLabel, midLabel, minLabel, axisLabelStyle, density) {
        maxOf(
            textMeasurer.measure(maxLabel, style = axisLabelStyle, maxLines = 1).size.width,
            textMeasurer.measure(midLabel, style = axisLabelStyle, maxLines = 1).size.width,
            textMeasurer.measure(minLabel, style = axisLabelStyle, maxLines = 1).size.width,
        )
    }
    val effectiveAxisWidth = maxOf(
        52.dp * fontScale,
        with(density) { measuredAxisLabelWidthPx.toDp() + 8.dp },
    )
    val summary = buildString {
        append(title)
        append(". X axis 0 to 100 percent of session. Y axis ")
        append(valueFormatter(axisMin))
        append(" to ")
        append(valueFormatter(axisMax))
        append(". ")
        append(sampleCount)
        append(" samples across ")
        append(populated.size)
        append(" series: ")
        append(populated.joinToString { item ->
            "${item.label}, ${item.points.size} samples"
        })
    }
    var selectedStep by remember { mutableStateOf<Int?>(null) }
    fun valueAtStep(item: NormalizedSeriesSpec, step: Int): Double? =
        item.points.lastOrNull { it.fraction <= step / 10.0 + 1e-9 }?.value
    val selectedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    Column(modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = "X: 0–100% of session · Y: ${valueFormatter(axisMin)} – ${valueFormatter(axisMax)} · $sampleCount samples",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .width(effectiveAxisWidth)
                    .height(effectiveChartHeight)
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(maxLabel, style = axisLabelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(midLabel, style = axisLabelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(minLabel, style = axisLabelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            val gridColor = MaterialTheme.colorScheme.outlineVariant
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(effectiveChartHeight)
                    .pointerInput(populated) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                if (!change.pressed) {
                                    if (!moved && size.width > 0) {
                                        val fraction = (down.position.x / size.width)
                                            .coerceIn(0f, 1f)
                                        selectedStep = ((fraction * 10f) + 0.5f)
                                            .toInt()
                                            .coerceIn(0, 10)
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
                        contentDescription = summary
                        stateDescription = selectedStep?.let { step ->
                            "At ${step * 10}% of session: " + populated.joinToString { item ->
                                val value = valueAtStep(item, step)
                                "${item.label} ${value?.let(valueFormatter) ?: "no sample"}"
                            }
                        } ?: "No point selected"
                        customActions = listOf(
                            CustomAccessibilityAction("Previous 10 percent") {
                                selectedStep = ((selectedStep ?: 10) - 1).coerceIn(0, 10)
                                true
                            },
                            CustomAccessibilityAction("Next 10 percent") {
                                selectedStep = ((selectedStep ?: -1) + 1).coerceIn(0, 10)
                                true
                            },
                            CustomAccessibilityAction("Clear point selection") {
                                selectedStep = null
                                true
                            },
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxWidth().height(effectiveChartHeight)) {
                    val leftInset = 2.dp.toPx()
                    val rightInset = 8.dp.toPx()
                    val topInset = 5.dp.toPx()
                    val bottomInset = 5.dp.toPx()
                    val usableWidth = (size.width - leftInset - rightInset).coerceAtLeast(1f)
                    val usableHeight = (size.height - topInset - bottomInset).coerceAtLeast(1f)
                    repeat(4) { index ->
                        val y = topInset + usableHeight * index / 3f
                        drawLine(
                            color = gridColor.copy(alpha = ChartTokens.gridAlpha),
                            start = Offset(leftInset, y),
                            end = Offset(size.width - rightInset, y),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                    repeat(3) { index ->
                        val x = leftInset + usableWidth * index / 2f
                        drawLine(
                            color = gridColor.copy(alpha = ChartTokens.gridAlpha * 0.55f),
                            start = Offset(x, topInset),
                            end = Offset(x, size.height - bottomInset),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                    populated.forEachIndexed { seriesIndex, item ->
                        val path = Path()
                        var lastX = leftInset
                        var lastY = topInset
                        item.points.forEachIndexed { index, point ->
                            val x = leftInset + point.fraction.coerceIn(0.0, 1.0).toFloat() * usableWidth
                            val normalized = ((point.value - axisMin) / valueRange).coerceIn(0.0, 1.0)
                            val y = topInset + (1.0 - normalized).toFloat() * usableHeight
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            lastX = x
                            lastY = y
                        }
                        drawPath(
                            path = path,
                            color = item.color,
                            style = Stroke(
                                width = ChartTokens.lineWidth.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                                pathEffect = when (seriesIndex) {
                                    1 -> PathEffect.dashPathEffect(
                                        floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                                    )
                                    2 -> PathEffect.dashPathEffect(
                                        floatArrayOf(2.dp.toPx(), 4.dp.toPx()),
                                    )
                                    else -> null
                                },
                            ),
                        )
                        drawCircle(color = item.color, radius = ChartTokens.pointRadius.toPx(), center = Offset(lastX, lastY))
                    }
                    selectedStep?.let { step ->
                        val x = leftInset + (step / 10.0).toFloat() * usableWidth
                        drawLine(
                            color = selectedColor,
                            start = Offset(x, topInset),
                            end = Offset(x, size.height - bottomInset),
                            strokeWidth = 1.dp.toPx(),
                        )
                        populated.forEach { item ->
                            val value = valueAtStep(item, step) ?: return@forEach
                            val normalized = ((value - axisMin) / valueRange).coerceIn(0.0, 1.0)
                            val y = topInset + (1.0 - normalized).toFloat() * usableHeight
                            drawCircle(
                                color = item.color,
                                radius = ChartTokens.pointRadius.toPx() + 1.dp.toPx(),
                                center = Offset(x, y),
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = effectiveAxisWidth, top = 4.dp),
        ) {
            Text("0%", style = axisLabelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(
                "50%",
                style = axisLabelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )
            Text(
                "100%",
                style = axisLabelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        ChartLegend(
            items = populated.map { it.label to it.color },
            patterns = populated.mapIndexed { index, _ ->
                when (index) {
                    1 -> LegendPattern.Dashed
                    2 -> LegendPattern.Dotted
                    else -> LegendPattern.Solid
                }
            },
        )
        selectedStep?.let { step ->
            Text(
                text = "At ${step * 10}% of session: " + populated.joinToString { item ->
                    val value = valueAtStep(item, step)
                    "${item.label} ${value?.let(valueFormatter) ?: "no sample"}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = Spacing.xxs)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** One populated heatmap cell, keyed by row and hour of day. */
data class HeatmapCellSpec(
    val rowIndex: Int,
    val hourOfDay: Int,
    val value: Double,
    val sampleCount: Int,
)

/**
 * Hour-of-day by state heatmap. Missing cells render as an empty slot; the
 * caller is responsible for the table alternative and unavailable state.
 */
@Composable
fun HourlyHeatmap(
    rowLabels: List<String>,
    cells: List<HeatmapCellSpec>,
    minValue: Double,
    maxValue: Double,
    valueFormatter: (Double) -> String,
    modifier: Modifier = Modifier,
    emptyMessage: String = "No samples",
) {
    if (cells.isEmpty()) {
        Text(
            text = emptyMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val cool = MaterialTheme.colorScheme.primary
    val mid = MaterialTheme.colorScheme.tertiary
    val warm = LocalStatusColors.current.warning
    val hot = LocalStatusColors.current.critical
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    // A fixed 96dp label column clips "Outside recorded sessions" at 2.0x, so
    // the row label moves above its 24-hour strip once the text no longer fits.
    val stackedLabels = fontScale >= 1.5f
    val labelWidth = 96.dp
    val cellHeight = 18.dp * fontScale.coerceAtMost(2f)
    val emptyCellColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    val scaleSpan = (maxValue - minValue).coerceAtLeast(0.0001)
    val totalSamples = cells.sumOf { it.sampleCount }
    val byKey = remember(cells) { cells.associateBy { it.rowIndex to it.hourOfDay } }
    val hottest = cells.maxByOrNull { it.value }
    val coldest = cells.minByOrNull { it.value }
    fun rowLabel(rowIndex: Int): String = rowLabels.getOrElse(rowIndex) { "Row ${rowIndex + 1}" }
    fun hourSummary(hour: Int): String {
        val entries = rowLabels.indices.mapNotNull { rowIndex ->
            byKey[rowIndex to hour]?.let { cell -> "${rowLabel(rowIndex)} ${valueFormatter(cell.value)}" }
        }
        return entries.ifEmpty { listOf("no samples") }.joinToString(", ")
    }
    val summary = "Temperature heatmap. ${rowLabels.size} rows by 24 hours. " +
        "$totalSamples samples. Range ${valueFormatter(minValue)} to ${valueFormatter(maxValue)}. " +
        "Rows: ${rowLabels.joinToString()}. " +
        (hottest?.let { "Warmest ${valueFormatter(it.value)} at ${it.hourOfDay}:00, ${rowLabel(it.rowIndex)}. " } ?: "") +
        (coldest?.let { "Coolest ${valueFormatter(it.value)} at ${it.hourOfDay}:00, ${rowLabel(it.rowIndex)}. " } ?: "") +
        "Use the hour actions to read each hour without relying on colour."
    var selectedHour by remember(cells) { mutableStateOf<Int?>(null) }
    val hourState = selectedHour?.let { hour ->
        "Hour $hour of 23: ${hourSummary(hour)}"
    } ?: "No hour selected. Use the hour actions to inspect values."
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.semantics {
                contentDescription = summary
                stateDescription = hourState
                customActions = listOf(
                    CustomAccessibilityAction("Previous hour") {
                        selectedHour = ((selectedHour ?: 1) - 1).coerceIn(0, 23)
                        true
                    },
                    CustomAccessibilityAction("Next hour") {
                        selectedHour = ((selectedHour ?: -1) + 1).coerceIn(0, 23)
                        true
                    },
                    CustomAccessibilityAction("Clear hour selection") {
                        selectedHour = null
                        true
                    },
                )
            },
        ) {
            rowLabels.forEachIndexed { rowIndex, label ->
                val rowColors = (0 until 24).map { hour ->
                    val cell = byKey[rowIndex to hour]
                    if (cell == null) {
                        emptyCellColor
                    } else {
                        heatmapColor(
                            fraction = ((cell.value - minValue) / scaleSpan).toFloat(),
                            cool = cool,
                            mid = mid,
                            warm = warm,
                            hot = hot,
                        )
                    }
                }
                if (stackedLabels) {
                    Column {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                        )
                        HeatmapStrip(
                            colors = rowColors,
                            cellHeight = cellHeight,
                            selectedHour = selectedHour,
                            onHourSelected = { hour -> selectedHour = hour },
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(labelWidth),
                            maxLines = 2,
                        )
                        HeatmapStrip(
                            colors = rowColors,
                            cellHeight = cellHeight,
                            modifier = Modifier.weight(1f),
                            selectedHour = selectedHour,
                            onHourSelected = { hour -> selectedHour = hour },
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (stackedLabels) 0.dp else labelWidth),
            ) {
                Text("0h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("12h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("23h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Cold",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .padding(horizontal = Spacing.xs),
            ) {
                repeat(12) { step ->
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(
                                heatmapColor(
                                    fraction = step / 11f,
                                    cool = cool,
                                    mid = mid,
                                    warm = warm,
                                    hot = hot,
                                ),
                            ),
                    )
                }
            }
            Text(
                "Hot",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = "X axis: hour of day 0–23 · ${valueFormatter(minValue)} – ${valueFormatter(maxValue)} · $totalSamples samples",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        selectedHour?.let { hour ->
            Text(
                text = "${hour}:00 · ${hourSummary(hour)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(top = Spacing.xxs)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun HeatmapStrip(
    colors: List<Color>,
    cellHeight: Dp,
    modifier: Modifier = Modifier,
    selectedHour: Int? = null,
    onHourSelected: (Int) -> Unit = {},
) {
    val selectionColor = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier.pointerInput(colors.size) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var moved = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        if (!moved && colors.isNotEmpty() && size.width > 0) {
                            val hour = (down.position.x / size.width * colors.size)
                                .toInt()
                                .coerceIn(0, colors.lastIndex)
                            onHourSelected(hour)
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
        },
    ) {
        colors.forEachIndexed { hour, color ->
            val cell = Modifier
                .weight(1f)
                .height(cellHeight)
                .padding(1.dp)
                .background(color)
            Box(
                if (hour == selectedHour) {
                    cell.border(2.dp, selectionColor)
                } else {
                    cell
                },
            )
        }
    }
}

private fun heatmapColor(
    fraction: Float,
    cool: Color,
    mid: Color,
    warm: Color,
    hot: Color,
): Color {
    val clamped = fraction.coerceIn(0f, 1f)
    return when {
        clamped < 0.34f -> lerp(cool, mid, clamped / 0.34f)
        clamped < 0.67f -> lerp(mid, warm, (clamped - 0.34f) / 0.33f)
        else -> lerp(warm, hot, (clamped - 0.67f) / 0.33f)
    }
}
