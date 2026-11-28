package com.privatefix.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.Bitmap.CompressFormat
import androidx.compose.ui.graphics.Color
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/** One series rendered from persisted chart points. */
data class BatteryChartPngSeries(
    val label: String,
    val points: List<ChartPoint>,
    val color: Int,
)

/** Render chart series to a bounded-size PNG without allocating in proportion to point count. */
fun writeBatteryChartPng(
    output: OutputStream,
    title: String,
    series: List<BatteryChartPngSeries>,
    minValue: Double,
    maxValue: Double,
    width: Int = 1200,
    height: Int = 700,
    expectedIntervalMillis: Long? = null,
    shadedBands: List<LongRange> = emptyList(),
    domainStartMillis: Long? = null,
    domainEndMillis: Long? = null,
): Boolean {
    val boundedWidth = width.coerceIn(320, 1600)
    val boundedHeight = height.coerceIn(240, 1200)
    val bitmap = Bitmap.createBitmap(boundedWidth, boundedHeight, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.DKGRAY
            textSize = boundedWidth * 0.022f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(title.take(120), 40f, 48f, textPaint)
        val plot = RectF(90f, 88f, boundedWidth - 36f, boundedHeight - 76f)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE0E0E0.toInt()
            strokeWidth = 1f
        }
        repeat(5) { index ->
            val y = plot.top + plot.height() * index / 4f
            canvas.drawLine(plot.left, y, plot.right, y, gridPaint)
        }
        val populatedSeries = series.filter { it.points.isNotEmpty() }
        val derivedStart = populatedSeries.minOfOrNull { it.points.first().timestampMillis }
        val derivedEnd = populatedSeries.maxOfOrNull { it.points.last().timestampMillis }
        val chartDomainStart = domainStartMillis ?: derivedStart ?: 0L
        val chartDomainEnd = (domainEndMillis ?: derivedEnd ?: (chartDomainStart + 1L))
            .coerceAtLeast(chartDomainStart + 1L)
        val domainSpan = positiveTimestampDifference(chartDomainEnd, chartDomainStart).coerceAtLeast(1L)
        if (shadedBands.isNotEmpty()) {
            val bandPaint = Paint().apply {
                color = android.graphics.Color.argb(38, 76, 175, 80)
            }
            shadedBands.forEach { band ->
                val start = maxOf(minOf(band.first, band.last), chartDomainStart)
                val end = minOf(maxOf(band.first, band.last), chartDomainEnd)
                if (end > start) {
                    val left = plot.left +
                        (positiveTimestampDifference(start, chartDomainStart).toDouble() / domainSpan * plot.width()).toFloat()
                    val right = plot.left +
                        (positiveTimestampDifference(end, chartDomainStart).toDouble() / domainSpan * plot.width()).toFloat()
                    if (right > left) {
                        canvas.drawRect(left, plot.top, right, plot.bottom, bandPaint)
                    }
                }
            }
        }
        val valueSpan = (maxValue - minValue).takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        series.forEachIndexed { seriesIndex, item ->
            if (item.points.isEmpty()) return@forEachIndexed
            val gapLimit = chartGapLimit(item.points, expectedIntervalMillis)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.color
                style = Paint.Style.STROKE
                strokeWidth = 3f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            val path = Path()
            var previousTime = chartDomainStart
            var markerX = 0f
            var markerY = 0f
            var index = 0
            while (index < item.points.size) {
                val point = item.points[index]
                val fraction = ((point.timestampMillis - chartDomainStart).toDouble() / domainSpan)
                    .coerceIn(0.0, 1.0)
                val x = plot.left + (fraction * plot.width()).toFloat()
                val y = plot.bottom - ((point.value - minValue) / valueSpan).coerceIn(0.0, 1.0).toFloat() * plot.height()
                if (index == 0 || positiveTimestampDifference(point.timestampMillis, previousTime) > gapLimit) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
                if (item.points.size == 1) {
                    markerX = x
                    markerY = y
                }
                previousTime = point.timestampMillis
                index++
            }
            canvas.drawPath(path, paint)
            if (item.points.size == 1) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(markerX, markerY, 4.5f, paint)
            }
            val legendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.color
                style = Paint.Style.STROKE
                strokeWidth = 4f
            }
            val legendY = boundedHeight - 38f - seriesIndex * 24f
            canvas.drawLine(plot.left, legendY, plot.left + 24f, legendY, legendPaint)
            textPaint.textSize = boundedWidth * 0.018f
            textPaint.typeface = Typeface.DEFAULT
            canvas.drawText(item.label.take(64), plot.left + 34f, legendY + 6f, textPaint)
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.DKGRAY
            textSize = boundedWidth * 0.016f
            typeface = Typeface.DEFAULT
        }
        axisPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("${maxValue}", plot.left - 8f, plot.top + 5f, axisPaint)
        canvas.drawText("${minValue}", plot.left - 8f, plot.bottom, axisPaint)
        return bitmap.compress(CompressFormat.PNG, 100, output)
    } finally {
        bitmap.recycle()
    }
}

// Evenly sample a bounded number of gaps to derive a typical interval without per-point allocations.
private const val MAX_GAP_SAMPLES = 31

private fun chartGapLimit(points: List<ChartPoint>, expectedIntervalMillis: Long?): Long {
    val expected = expectedIntervalMillis?.takeIf { it > 0L }
    if (expected != null) return expected.saturatingMultiply(3L)
    if (points.size < 2) return Long.MAX_VALUE

    val gapCount = points.size - 1
    val sampleCount = min(gapCount, MAX_GAP_SAMPLES)
    val sampledGaps = LongArray(sampleCount)
    var positiveGapCount = 0
    var sampleIndex = 0
    while (sampleIndex < sampleCount) {
        val gapIndex = if (sampleCount == 1) 0 else {
            (sampleIndex.toLong() * (gapCount - 1) / (sampleCount - 1)).toInt()
        }
        val gap = positiveTimestampDifference(
            points[gapIndex + 1].timestampMillis,
            points[gapIndex].timestampMillis,
        )
        if (gap > 0L) sampledGaps[positiveGapCount++] = gap
        sampleIndex++
    }
    if (positiveGapCount == 0) return 4_000L
    sampledGaps.sort(0, positiveGapCount)
    return sampledGaps[positiveGapCount / 2].saturatingMultiply(4L)
}

private fun Long.saturatingMultiply(factor: Long): Long =
    if (this > Long.MAX_VALUE / factor) Long.MAX_VALUE else this * factor

private fun positiveTimestampDifference(end: Long, start: Long): Long {
    if (end <= start) return 0L
    if (start < 0L && end > Long.MAX_VALUE + start) return Long.MAX_VALUE
    return end - start
}
