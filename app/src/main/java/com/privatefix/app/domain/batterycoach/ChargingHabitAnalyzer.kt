package com.privatefix.app.domain.batterycoach

import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.domain.EstimateConfidence
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Default analysis window for the coach. Cycles are normalised per week inside it. */
const val COACH_DEFAULT_WINDOW_DAYS = 14

private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
private const val WEEK_MILLIS = 7L * DAY_MILLIS
private const val MINUTE_MILLIS = 60L * 1000L

/**
 * Every number the coach reports is derived with these explicit rules. Changing a
 * threshold changes both the copy and the calculation; nothing is tuned per device.
 *
 * - Level exposure is interpolated between consecutive saved samples.
 * - Two samples further apart than [maxSampleGapMillis] contribute no time at all,
 *   so an unmonitored stretch is missing data, not zero time.
 * - A level change larger than [maxLevelJumpPercent] between two samples is treated
 *   as implausible (reboot, sensor jump) and skipped.
 * - Overnight means the local-clock window [overnightStartHour, overnightEndHour).
 * - `hotChargingCelsius` is a battery-sensor reading, never a CPU temperature.
 */
data class CoachThresholds(
    val highPercent: Int = 80,
    val veryHighPercent: Int = 90,
    val fullPercent: Int = 100,
    val hotChargingCelsius: Double = 40.0,
    val deepDischargePercent: Int = 20,
    val overnightStartHour: Int = 22,
    val overnightEndHour: Int = 6,
    val maxSampleGapMillis: Long = 30L * MINUTE_MILLIS,
    val maxLevelJumpPercent: Int = 40,
)

/** Time spent at or above one level threshold, with the observed basis it came from. */
data class LevelExposure(
    val thresholdPercent: Int,
    val aboveMillis: Long,
    val coveredMillis: Long,
    val confidence: EstimateConfidence,
) {
    val share: Double
        get() = if (coveredMillis <= 0L) 0.0 else aboveMillis.toDouble() / coveredMillis
}

data class OvernightSummary(
    val observedNights: Int,
    val nightsWithCharging: Int,
    val chargingMillisInOvernightWindow: Long,
    val coveredMillisInOvernightWindow: Long,
    val confidence: EstimateConfidence,
)

data class HotChargingSummary(
    val thresholdCelsius: Double,
    val aboveMillis: Long,
    val samplesAbove: Int,
    val chargingTemperatureSamples: Int,
    val confidence: EstimateConfidence,
)

data class CycleSummary(
    val equivalentCycles: Double,
    val weeks: Double,
    val cyclesPerWeek: Double,
    val sessionsUsed: Int,
    val confidence: EstimateConfidence,
)

data class DeepDischargeSummary(
    val thresholdPercent: Int,
    val events: Int,
    val lowestObservedPercent: Int,
    val confidence: EstimateConfidence,
)

/** One user-facing line. [basis] is always safe to show next to the value. */
data class CoachObservation(
    val label: String,
    val value: String,
    val confidence: EstimateConfidence,
    val basis: String,
)

/**
 * Result of [analyzeChargingHabits]. A null metric means the saved data cannot
 * support it; the UI must render [missing] instead of a zero or a guess.
 */
data class BatteryHabitReport(
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val windowDays: Int,
    val sampleCount: Int,
    val sessionCount: Int,
    val coverage: Double,
    val levelExposures: List<LevelExposure>,
    val overnight: OvernightSummary?,
    val hotCharging: HotChargingSummary?,
    val cycles: CycleSummary?,
    val deepDischarges: DeepDischargeSummary?,
    val observations: List<CoachObservation>,
    val missing: List<String>,
    val thresholds: CoachThresholds,
) {
    val atFullPercent: LevelExposure?
        get() = levelExposures.firstOrNull { it.thresholdPercent >= thresholds.fullPercent }
}

/**
 * Pure analysis of already-saved battery samples and charging sessions. It never
 * reads live device state, never claims a charge limit, and never claims to repair
 * or improve battery health. Missing data stays missing.
 */
fun analyzeChargingHabits(
    samples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
    nowMillis: Long,
    thresholds: CoachThresholds = CoachThresholds(),
    windowDays: Int = COACH_DEFAULT_WINDOW_DAYS,
    zoneId: ZoneId = ZoneId.systemDefault(),
): BatteryHabitReport {
    val days = windowDays.coerceIn(1, 30)
    val endMillis = nowMillis.coerceAtLeast(0L)
    val startMillis = if (endMillis <= 0L) 0L else (endMillis - days * DAY_MILLIS).coerceAtLeast(0L)
    val windowMillis = (endMillis - startMillis).coerceAtLeast(0L)
    if (windowMillis <= 0L) {
        return emptyReport(startMillis, endMillis, days, thresholds, zoneId)
    }

    val samplesInWindow = samples.filter { it.timestampMillis in startMillis..endMillis }
    val sessionsInWindow = sessions.filter { it.overlaps(startMillis, endMillis) && it.isUsable() }

    val levelPoints = samplesInWindow
        .mapNotNull { sample ->
            val level = sample.percentage
            if (level == null || level !in 0..100) null else sample.timestampMillis to level
        }
        .sortedBy { it.first }
        .distinctBy { it.first }
    val levelIntervals = levelIntervals(levelPoints, thresholds)
    val coveredMillis = levelIntervals.sumOf { it.endMillis - it.startMillis }
    val coverage = coveredMillis.toDouble() / windowMillis

    val exposureThresholds = listOf(
        thresholds.highPercent,
        thresholds.veryHighPercent,
        thresholds.fullPercent,
    ).distinct()
    val confidence = exposureConfidence(coveredMillis, windowMillis, levelPoints.size)
    val levelExposures = if (levelIntervals.isEmpty()) {
        emptyList()
    } else {
        exposureThresholds.map { threshold ->
            LevelExposure(
                thresholdPercent = threshold,
                aboveMillis = timeAbove(levelIntervals, threshold.toDouble()),
                coveredMillis = coveredMillis,
                confidence = confidence,
            )
        }
    }

    val overnight = overnightSummary(
        samplesInWindow = samplesInWindow,
        sessionsInWindow = sessionsInWindow,
        levelIntervals = levelIntervals,
        startMillis = startMillis,
        endMillis = endMillis,
        thresholds = thresholds,
        zoneId = zoneId,
    )
    val hotCharging = hotChargingSummary(
        samplesInWindow = samplesInWindow,
        sessionsInWindow = sessionsInWindow,
        thresholds = thresholds,
    )
    val cycles = cycleSummary(sessionsInWindow, startMillis, endMillis, days)
    val deepDischarges = deepDischargeSummary(
        levelPoints = levelPoints,
        thresholds = thresholds,
        coveredMillis = coveredMillis,
        windowMillis = windowMillis,
    )

    val gapMinutes = thresholds.maxSampleGapMillis / MINUTE_MILLIS
    val observations = buildList<CoachObservation> {
        levelExposures.forEach { exposure ->
            add(
                CoachObservation(
                    label = if (exposure.thresholdPercent >= thresholds.fullPercent) {
                        "At ${exposure.thresholdPercent}%"
                    } else {
                        "Above ${exposure.thresholdPercent}%"
                    },
                    value = "${formatSpan(exposure.aboveMillis)} · " +
                        "${(exposure.share * 100).roundToInt()}% of observed time",
                    confidence = exposure.confidence,
                    basis = "Interpolated between saved samples; gaps over $gapMinutes min are excluded.",
                ),
            )
        }
        overnight?.let {
            add(
                CoachObservation(
                    label = "Overnight charging",
                    value = "${it.nightsWithCharging} of ${it.observedNights} observed nights",
                    confidence = it.confidence,
                    basis = "Local ${thresholds.overnightStartHour}:00–${thresholds.overnightEndHour}:00 " +
                        "window; ${formatSpan(it.chargingMillisInOvernightWindow)} of recorded " +
                        "sessions overlapped it.",
                ),
            )
        }
        hotCharging?.let {
            add(
                CoachObservation(
                    label = "Hot charging",
                    value = "${formatSpan(it.aboveMillis)} at or above " +
                        "${formatCelsius(it.thresholdCelsius)}",
                    confidence = it.confidence,
                    basis = "${it.samplesAbove} of ${it.chargingTemperatureSamples} temperature " +
                        "samples taken while a charge was known to be active.",
                ),
            )
        }
        cycles?.let {
            add(
                CoachObservation(
                    label = "Equivalent full cycles",
                    value = "${formatDecimal(it.cyclesPerWeek)} per week",
                    confidence = it.confidence,
                    basis = "${formatDecimal(it.equivalentCycles)} cycles from ${it.sessionsUsed} " +
                        "completed session(s) over ${formatDecimal(it.weeks)} week(s).",
                ),
            )
        }
        deepDischarges?.let {
            add(
                CoachObservation(
                    label = "Deep discharges",
                    value = "${it.events} event(s) at or below ${it.thresholdPercent}%",
                    confidence = it.confidence,
                    basis = "Lowest saved level ${it.lowestObservedPercent}%. One event per continuous " +
                        "stay below the threshold.",
                ),
            )
        }
    }

    val missing = buildList<String> {
        if (levelExposures.isEmpty()) {
            add(
                "Level exposure needs at least two saved percentage samples inside the " +
                    "$days-day window, no more than $gapMinutes min apart.",
            )
        }
        if (overnight == null) {
            add("Overnight charging needs saved samples inside the overnight window.")
        }
        if (hotCharging == null) {
            add(
                "Hot charging needs saved battery-temperature samples with a known charging " +
                    "state (a recorded session or positive observed power).",
            )
        }
        if (cycles == null) {
            add(
                "Cycles per week needs completed charging sessions with both start and end " +
                    "percentages.",
            )
        }
        if (deepDischarges == null) {
            add("Deep-discharge count needs saved percentage samples inside the window.")
        }
    }

    return BatteryHabitReport(
        windowStartMillis = startMillis,
        windowEndMillis = endMillis,
        windowDays = days,
        sampleCount = levelPoints.size,
        sessionCount = sessionsInWindow.size,
        coverage = coverage,
        levelExposures = levelExposures,
        overnight = overnight,
        hotCharging = hotCharging,
        cycles = cycles,
        deepDischarges = deepDischarges,
        observations = observations,
        missing = missing,
        thresholds = thresholds,
    )
}

private fun emptyReport(
    startMillis: Long,
    endMillis: Long,
    days: Int,
    thresholds: CoachThresholds,
    zoneId: ZoneId,
): BatteryHabitReport {
    // Keep the same missing-data contract as a non-empty window.
    val empty = analyzeChargingHabits(
        samples = emptyList(),
        sessions = emptyList(),
        nowMillis = endMillis.coerceAtLeast(DAY_MILLIS),
        thresholds = thresholds,
        windowDays = days,
        zoneId = zoneId,
    )
    return empty.copy(windowStartMillis = startMillis, windowEndMillis = endMillis)
}

/** A consecutive pair of samples, valid only when both endpoints are usable. */
private data class ValueInterval(
    val startMillis: Long,
    val endMillis: Long,
    val startValue: Double,
    val endValue: Double,
) {
    val durationMillis: Long
        get() = endMillis - startMillis
}

private fun levelIntervals(
    points: List<Pair<Long, Int>>,
    thresholds: CoachThresholds,
): List<ValueInterval> {
    if (points.size < 2) return emptyList()
    val intervals = ArrayList<ValueInterval>(points.size - 1)
    for (index in 1 until points.size) {
        val previous = points[index - 1]
        val current = points[index]
        val delta = current.first - previous.first
        if (delta <= 0L || delta > thresholds.maxSampleGapMillis) continue
        if (abs(current.second - previous.second) > thresholds.maxLevelJumpPercent) continue
        intervals += ValueInterval(
            startMillis = previous.first,
            endMillis = current.first,
            startValue = previous.second.toDouble(),
            endValue = current.second.toDouble(),
        )
    }
    return intervals
}

/**
 * Time at or above [threshold], interpolating where a pair crosses it. A value
 * exactly on the threshold counts as "at" it.
 */
private fun timeAbove(intervals: List<ValueInterval>, threshold: Double): Long {
    var above = 0.0
    intervals.forEach { interval ->
        val start = interval.startValue
        val end = interval.endValue
        val duration = interval.durationMillis.toDouble()
        when {
            start >= threshold && end >= threshold -> above += duration
            start < threshold && end < threshold -> Unit
            start == end -> Unit
            else -> {
                val crossing = (threshold - start) / (end - start)
                val fraction = crossing.coerceIn(0.0, 1.0)
                above += if (end > start) duration * (1.0 - fraction) else duration * fraction
            }
        }
    }
    return above.roundToLong()
}

/**
 * Confidence from covered time, not from sample count alone: a dense minute of
 * samples cannot support a week-long claim.
 */
private fun exposureConfidence(
    coveredMillis: Long,
    totalMillis: Long,
    sampleCount: Int,
): EstimateConfidence {
    if (totalMillis <= 0L || coveredMillis <= 0L) return EstimateConfidence.LOW
    val coverage = coveredMillis.toDouble() / totalMillis
    return when {
        coverage >= 0.5 && coveredMillis >= 6L * 60L * MINUTE_MILLIS && sampleCount >= 60 ->
            EstimateConfidence.HIGH
        coverage >= 0.15 && coveredMillis >= MINUTE_MILLIS && sampleCount >= 12 ->
            EstimateConfidence.MEDIUM
        else -> EstimateConfidence.LOW
    }
}

/**
 * Charging state is intermittent, so the whole-window ratio above would report
 * LOW for every device. This variant asks only how much known charging time the
 * temperature samples cover.
 */
private fun chargingExposureConfidence(
    coveredMillis: Long,
    sampleCount: Int,
): EstimateConfidence = when {
    coveredMillis >= 6L * 60L * MINUTE_MILLIS && sampleCount >= 120 -> EstimateConfidence.HIGH
    coveredMillis >= 30L * MINUTE_MILLIS && sampleCount >= 10 -> EstimateConfidence.MEDIUM
    else -> EstimateConfidence.LOW
}

private fun overnightSummary(
    samplesInWindow: List<BatterySampleEntity>,
    sessionsInWindow: List<ChargingSessionEntity>,
    levelIntervals: List<ValueInterval>,
    startMillis: Long,
    endMillis: Long,
    thresholds: CoachThresholds,
    zoneId: ZoneId,
): OvernightSummary? {
    val windows = overnightWindows(startMillis, endMillis, thresholds, zoneId)
    if (windows.isEmpty()) return null
    val sampleTimes = samplesInWindow.map { it.timestampMillis }
    var observedNights = 0
    var nightsWithCharging = 0
    var chargingMillis = 0L
    windows.forEach { (windowStart, windowEnd) ->
        val observed = sampleTimes.any { it >= windowStart && it < windowEnd }
        val nightCharging = sessionsInWindow.sumOf { it.overlapMillis(windowStart, windowEnd) }
        if (observed) {
            observedNights++
            if (nightCharging > 0L) nightsWithCharging++
        }
        chargingMillis += nightCharging
    }
    if (observedNights == 0) return null
    val totalNightMillis = windows.sumOf { it.second - it.first }
    val nightSampleCount = sampleTimes.count { timestamp ->
        windows.any { window -> timestamp >= window.first && timestamp < window.second }
    }
    val coveredNightMillis = windows.sumOf { (windowStart, windowEnd) ->
        levelIntervals.sumOf { interval ->
            overlapMillis(interval.startMillis, interval.endMillis, windowStart, windowEnd)
        }
    }
    val confidence = if (observedNights < 2) {
        EstimateConfidence.LOW
    } else {
        exposureConfidence(coveredNightMillis, totalNightMillis, nightSampleCount)
    }
    return OvernightSummary(
        observedNights = observedNights,
        nightsWithCharging = nightsWithCharging,
        chargingMillisInOvernightWindow = chargingMillis,
        coveredMillisInOvernightWindow = coveredNightMillis,
        confidence = confidence,
    )
}

/** Enumerates local overnight windows intersecting the analysis window. */
private fun overnightWindows(
    startMillis: Long,
    endMillis: Long,
    thresholds: CoachThresholds,
    zoneId: ZoneId,
): List<Pair<Long, Long>> {
    val startHour = thresholds.overnightStartHour
    val endHour = thresholds.overnightEndHour
    if (startHour == endHour) return emptyList()
    val firstDate = Instant.ofEpochMilli(startMillis).atZone(zoneId).toLocalDate().minusDays(2)
    val lastDate = Instant.ofEpochMilli(endMillis).atZone(zoneId).toLocalDate()
    val windows = ArrayList<Pair<Long, Long>>()
    var date: LocalDate = firstDate
    while (!date.isAfter(lastDate)) {
        val windowStart: Long
        val windowEnd: Long
        if (startHour > endHour) {
            windowStart = date.plusDays(1).atStartOfDay(zoneId).plusHours(startHour.toLong())
                .toInstant().toEpochMilli()
            windowEnd = date.plusDays(2).atStartOfDay(zoneId).plusHours(endHour.toLong())
                .toInstant().toEpochMilli()
        } else {
            windowStart = date.atStartOfDay(zoneId).plusHours(startHour.toLong())
                .toInstant().toEpochMilli()
            windowEnd = date.atStartOfDay(zoneId).plusHours(endHour.toLong())
                .toInstant().toEpochMilli()
        }
        val clippedStart = maxOf(windowStart, startMillis)
        val clippedEnd = minOf(windowEnd, endMillis)
        if (clippedEnd > clippedStart) windows += clippedStart to clippedEnd
        date = date.plusDays(1)
    }
    return windows
}

private fun hotChargingSummary(
    samplesInWindow: List<BatterySampleEntity>,
    sessionsInWindow: List<ChargingSessionEntity>,
    thresholds: CoachThresholds,
): HotChargingSummary? {
    // Sessions are non-overlapping by construction; the binary search relies on it.
    val sessionWindows = sessionsInWindow
        .filter { it.isUsable() }
        .sortedBy { it.startedAtMillis }
    val chargingTemperatures = samplesInWindow
        .mapNotNull { sample ->
            val temperature = sample.temperatureCelsius
            if (temperature == null || temperature !in -30f..80f) return@mapNotNull null
            if (!sampleLooksCharging(sample, sessionWindows)) return@mapNotNull null
            sample.timestampMillis to temperature.toDouble()
        }
        .sortedBy { it.first }
        .distinctBy { it.first }
    if (chargingTemperatures.isEmpty()) return null

    val intervals = ArrayList<ValueInterval>(chargingTemperatures.size - 1)
    for (index in 1 until chargingTemperatures.size) {
        val previous = chargingTemperatures[index - 1]
        val current = chargingTemperatures[index]
        val delta = current.first - previous.first
        if (delta <= 0L || delta > thresholds.maxSampleGapMillis) continue
        if (abs(current.second - previous.second) > MAX_TEMPERATURE_JUMP_CELSIUS) continue
        intervals += ValueInterval(
            startMillis = previous.first,
            endMillis = current.first,
            startValue = previous.second,
            endValue = current.second,
        )
    }
    val coveredMillis = intervals.sumOf { it.durationMillis }
    val threshold = thresholds.hotChargingCelsius
    return HotChargingSummary(
        thresholdCelsius = threshold,
        aboveMillis = timeAbove(intervals, threshold),
        samplesAbove = chargingTemperatures.count { it.second >= threshold },
        chargingTemperatureSamples = chargingTemperatures.size,
        confidence = chargingExposureConfidence(
            coveredMillis = coveredMillis,
            sampleCount = chargingTemperatures.size,
        ),
    )
}

private fun sampleLooksCharging(
    sample: BatterySampleEntity,
    sortedSessions: List<ChargingSessionEntity>,
): Boolean {
    if (isInsideSession(sample.timestampMillis, sortedSessions)) return true
    val power = sample.powerWatts ?: return false
    return power > 0.0
}

/**
 * Binary search over sessions sorted by start time. The charging tracker never
 * keeps two overlapping sessions, so the last session that started at or before
 * the timestamp is the only possible match.
 */
private fun isInsideSession(
    timestamp: Long,
    sortedSessions: List<ChargingSessionEntity>,
): Boolean {
    var low = 0
    var high = sortedSessions.lastIndex
    var candidate: ChargingSessionEntity? = null
    while (low <= high) {
        val middle = (low + high) ushr 1
        val session = sortedSessions[middle]
        if (session.startedAtMillis <= timestamp) {
            candidate = session
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    return candidate != null && timestamp <= candidate.endedAtMillis
}

private fun cycleSummary(
    sessionsInWindow: List<ChargingSessionEntity>,
    startMillis: Long,
    endMillis: Long,
    windowDays: Int,
): CycleSummary? {
    val qualifying = sessionsInWindow.filter {
        it.startPercentage != null && it.endPercentage != null
    }
    val cycles = qualifying.mapNotNull { session ->
        val start = session.startPercentage ?: return@mapNotNull null
        val end = session.endPercentage ?: return@mapNotNull null
        if (start !in 0..100 || end !in 0..100) return@mapNotNull null
        val delta = end - start
        if (delta <= 0) null else delta / 100.0
    }
    if (cycles.isEmpty()) return null
    val total = cycles.sum()
    val weeks = ((endMillis - startMillis).toDouble() / WEEK_MILLIS)
        .coerceAtLeast(1.0 / 7.0)
    val confidence = when {
        cycles.size >= 14 && windowDays >= 7 -> EstimateConfidence.HIGH
        cycles.size >= 4 -> EstimateConfidence.MEDIUM
        else -> EstimateConfidence.LOW
    }
    return CycleSummary(
        equivalentCycles = total,
        weeks = weeks,
        cyclesPerWeek = total / weeks,
        sessionsUsed = cycles.size,
        confidence = confidence,
    )
}

private fun deepDischargeSummary(
    levelPoints: List<Pair<Long, Int>>,
    thresholds: CoachThresholds,
    coveredMillis: Long,
    windowMillis: Long,
): DeepDischargeSummary? {
    if (levelPoints.isEmpty()) return null
    val threshold = thresholds.deepDischargePercent
    var events = 0
    var insideRun = false
    var previousTimestamp = 0L
    levelPoints.forEach { (timestamp, level) ->
        if (level > threshold) {
            insideRun = false
        } else {
            val gapSincePrevious = timestamp - previousTimestamp
            val startsNewRun = !insideRun ||
                gapSincePrevious <= 0L ||
                gapSincePrevious > thresholds.maxSampleGapMillis
            if (startsNewRun) events++
            insideRun = true
        }
        previousTimestamp = timestamp
    }
    val confidence = exposureConfidence(coveredMillis, windowMillis, levelPoints.size)
    return DeepDischargeSummary(
        thresholdPercent = threshold,
        events = events,
        lowestObservedPercent = levelPoints.minOf { it.second },
        confidence = confidence,
    )
}

private fun ChargingSessionEntity.isUsable(): Boolean =
    startedAtMillis > 0L && endedAtMillis > startedAtMillis

private fun ChargingSessionEntity.overlaps(startMillis: Long, endMillis: Long): Boolean =
    startedAtMillis <= endMillis && endedAtMillis >= startMillis

private fun ChargingSessionEntity.overlapMillis(windowStart: Long, windowEnd: Long): Long =
    overlapMillis(startedAtMillis, endedAtMillis, windowStart, windowEnd)

private fun overlapMillis(
    startA: Long,
    endA: Long,
    startB: Long,
    endB: Long,
): Long {
    val start = maxOf(startA, startB)
    val end = minOf(endA, endB)
    return (end - start).coerceAtLeast(0L)
}

private fun formatSpan(millis: Long): String {
    val minutes = (millis / MINUTE_MILLIS).coerceAtLeast(0L)
    return when {
        hours(minutes) > 0 -> "${hours(minutes)}h ${minutes % 60}m"
        minutes > 0 -> "${minutes}m"
        else -> "<1m"
    }
}

private fun hours(minutes: Long): Long = minutes / 60

private fun formatCelsius(value: Double): String =
    String.format(Locale.getDefault(), "%.1f °C", value)

private fun formatDecimal(value: Double): String =
    String.format(Locale.getDefault(), "%.1f", value)

private const val MAX_TEMPERATURE_JUMP_CELSIUS = 10.0
