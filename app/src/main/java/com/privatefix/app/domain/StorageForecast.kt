package com.privatefix.app.domain

import com.privatefix.app.data.models.StorageSpaceSample

/** Estimates days to full from an observed linear free-space slope; not a filesystem guarantee. */
data class StorageForecast(
    val daysToFull: Double?,
    val dailyGrowthBytes: Double,
    val confidence: Confidence,
) {
    enum class Confidence { LOW, MEDIUM, HIGH }
}

fun forecastStorage(samples: List<StorageSpaceSample>): StorageForecast? {
    val ordered = samples.filter { it.timestampMillis > 0L && it.availableBytes >= 0L }
        .distinctBy { it.timestampMillis }
        .sortedBy { it.timestampMillis }
    if (ordered.size < 2) return null

    val origin = ordered.first().timestampMillis.toDouble()
    val x = ordered.map { (it.timestampMillis - origin) / MILLIS_PER_DAY }
    val y = ordered.map { it.availableBytes.toDouble() }
    val meanX = x.average()
    val meanY = y.average()
    val denominator = x.sumOf { (it - meanX) * (it - meanX) }
    if (denominator <= 0.0) return null
    val slope = x.indices.sumOf { (x[it] - meanX) * (y[it] - meanY) } / denominator
    val dailyUsage = -slope
    if (!dailyUsage.isFinite() || dailyUsage <= 0.0) {
        return StorageForecast(null, dailyUsage.takeIf { it.isFinite() } ?: 0.0, StorageForecast.Confidence.LOW)
    }
    val span = x.last() - x.first()
    if (span < 1.0) return null
    val confidence = when {
        ordered.size >= 7 && span >= 6.0 -> StorageForecast.Confidence.HIGH
        ordered.size >= 3 -> StorageForecast.Confidence.MEDIUM
        else -> StorageForecast.Confidence.LOW
    }
    return StorageForecast((ordered.last().availableBytes / dailyUsage).coerceAtLeast(0.0), dailyUsage, confidence)
}

private const val MILLIS_PER_DAY = 86_400_000.0
