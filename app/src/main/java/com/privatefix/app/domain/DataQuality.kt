package com.privatefix.app.domain

import com.privatefix.app.data.local.BatterySampleEntity

/**
 * Honest quality signals for the saved sample series. A score is a UI summary;
 * individual counts remain visible so it cannot hide a specific defect.
 */
data class DataQualityReport(
    val samples: Int,
    val gaps: Int,
    val duplicateTimestamps: Int,
    val stale: Boolean,
) {
    val score: Int
        get() {
            if (samples == 0) return 0
            val gapPenalty = (gaps * 5).coerceAtMost(30)
            val duplicatePenalty = (duplicateTimestamps * 2).coerceAtMost(20)
            val stalePenalty = if (stale) 25 else 0
            return (100 - gapPenalty - duplicatePenalty - stalePenalty).coerceIn(0, 100)
        }

    val label: String
        get() = when {
            samples == 0 -> "No data"
            score >= 90 -> "Good"
            score >= 70 -> "Fair"
            else -> "Poor"
        }
}

fun assessDataQuality(
    samples: List<BatterySampleEntity>,
    nowMillis: Long,
    gapMillis: Long = 3L * 60L * 60L * 1000L,
    staleMillis: Long = 24L * 60L * 60L * 1000L,
): DataQualityReport {
    if (samples.isEmpty()) return DataQualityReport(0, 0, 0, true)
    val ordered = samples.sortedBy { it.timestampMillis }
    val gaps = ordered.zipWithNext().count { (a, b) ->
        b.timestampMillis - a.timestampMillis > gapMillis
    }
    val duplicates = ordered.map { it.timestampMillis }
        .groupingBy { it }
        .eachCount()
        .values
        .sumOf { (it - 1).coerceAtLeast(0) }
    val stale = nowMillis - ordered.last().timestampMillis > staleMillis
    return DataQualityReport(ordered.size, gaps, duplicates, stale)
}
