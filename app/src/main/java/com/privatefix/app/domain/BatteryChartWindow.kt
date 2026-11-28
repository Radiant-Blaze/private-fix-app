package com.privatefix.app.domain

/** Half-open visible interval for a battery history chart. */
data class BatteryChartWindow(val startMillis: Long, val endMillis: Long) {
    val durationMillis: Long get() = positiveTimestampDifference(endMillis, startMillis)
}

/** Clamp a requested window while preserving visible boundaries and shifting disjoint windows. */
fun clampChartWindow(
    window: BatteryChartWindow,
    availableStartMillis: Long,
    availableEndMillis: Long,
): BatteryChartWindow {
    val start = minOf(availableStartMillis, availableEndMillis)
    val end = maxOf(availableStartMillis, availableEndMillis)
    val requestedDuration = window.durationMillis
    if (requestedDuration <= 0L || start == end) return BatteryChartWindow(start, start)

    val availableDuration = positiveTimestampDifference(end, start)
    val duration = requestedDuration.coerceAtMost(availableDuration)
    return when {
        window.endMillis < start -> BatteryChartWindow(start, start + duration)
        window.startMillis > end -> BatteryChartWindow(end - duration, end)
        window.startMillis < start -> BatteryChartWindow(start, window.endMillis.coerceAtMost(end))
        window.endMillis > end -> BatteryChartWindow(window.startMillis.coerceAtLeast(start), end)
        else -> window
    }
}

/** Select the interval between two timestamps and clamp it to the available timeline. */
fun selectChartWindow(
    firstTimestampMillis: Long,
    secondTimestampMillis: Long,
    availableStartMillis: Long,
    availableEndMillis: Long,
): BatteryChartWindow {
    val low = minOf(firstTimestampMillis, secondTimestampMillis)
    val high = maxOf(firstTimestampMillis, secondTimestampMillis)
    return clampChartWindow(
        BatteryChartWindow(low, high),
        availableStartMillis,
        availableEndMillis,
    )
}

/** Return the immediately preceding interval of identical duration. */
fun previousComparableChartWindow(window: BatteryChartWindow): BatteryChartWindow? {
    val duration = window.durationMillis
    if (duration <= 0L || window.startMillis < Long.MIN_VALUE + duration) return null
    return BatteryChartWindow(window.startMillis - duration, window.startMillis)
}

private fun positiveTimestampDifference(end: Long, start: Long): Long {
    if (end <= start) return 0L
    if (start < 0L && end > Long.MAX_VALUE + start) return Long.MAX_VALUE
    return end - start
}
