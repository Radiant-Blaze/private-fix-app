package com.privatefix.app.domain

import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.BatterySample
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToLong

enum class EstimateConfidence { LOW, MEDIUM, HIGH }

/**
 * Confidence floor for showing a battery estimate. LOW fits stay internal: the UI
 * shows a collecting note instead of a number that the sample window cannot support.
 */
val EstimateConfidence.isReportable: Boolean
    get() = ordinal >= EstimateConfidence.MEDIUM.ordinal

/** Minimum observed charge span (percentage points) for a session to count as health evidence. */
const val HEALTH_SESSION_MIN_CHARGE_SPAN = 60

/** Recorded sessions at or above [HEALTH_SESSION_MIN_CHARGE_SPAN] required before health is shown. */
const val HEALTH_REQUIRED_QUALIFYING_SESSIONS = 2

/** Plausible capacity samples at which the capacity estimator reaches MEDIUM confidence. */
const val CAPACITY_MEDIUM_CONFIDENCE_SAMPLES = 10

data class BatteryEstimate<T>(
    val value: T,
    val confidence: EstimateConfidence,
    val basis: String,
)

data class SourceStats(
    val sessions: Int,
    val averageDurationMillis: Long,
    val averagePowerWatts: Double?,
    val stalledSessions: Int,
)

/**
 * Estimates remaining charging time from a linear fit of observed charge-level samples.
 * This is unavailable until the observed level changes over a sufficiently long window.
 */
fun estimateTimeToFull(
    samples: List<BatterySample>,
    nowMillis: Long,
    status: BatteryStatus?,
    windowMillis: Long = 15L * 60L * 1000L,
): BatteryEstimate<Long>? {
    if (status != BatteryStatus.CHARGING) return null
    return estimateRemainingTime(samples, nowMillis, windowMillis, increasing = true)
}

/** Estimates remaining discharge time; this is a level-trend estimate, not a runtime promise. */
fun estimateTimeToEmpty(
    samples: List<BatterySample>,
    nowMillis: Long,
    status: BatteryStatus?,
    windowMillis: Long = 30L * 60L * 1000L,
): BatteryEstimate<Long>? {
    if (status != BatteryStatus.DISCHARGING) return null
    return estimateRemainingTime(samples, nowMillis, windowMillis, increasing = false)
}

/**
 * Time-to-full that may be shown. Withheld below MEDIUM confidence so the UI never
 * presents a LOW-confidence projection as a remaining time.
 */
fun reportableTimeToFull(
    samples: List<BatterySample>,
    nowMillis: Long,
    status: BatteryStatus?,
    windowMillis: Long = 15L * 60L * 1000L,
): BatteryEstimate<Long>? =
    estimateTimeToFull(samples, nowMillis, status, windowMillis)
        ?.takeIf { it.confidence.isReportable }

/** Time-to-empty that may be shown; same MEDIUM-confidence floor as [reportableTimeToFull]. */
fun reportableTimeToEmpty(
    samples: List<BatterySample>,
    nowMillis: Long,
    status: BatteryStatus?,
    windowMillis: Long = 30L * 60L * 1000L,
): BatteryEstimate<Long>? =
    estimateTimeToEmpty(samples, nowMillis, status, windowMillis)
        ?.takeIf { it.confidence.isReportable }

private fun estimateRemainingTime(
    samples: List<BatterySample>,
    nowMillis: Long,
    windowMillis: Long,
    increasing: Boolean,
): BatteryEstimate<Long>? {
    if (windowMillis <= 0L) return null
    val windowStart = nowMillis - windowMillis
    val readings = samples.asSequence()
        .filter {
            it.timestampMillis in windowStart..nowMillis &&
                it.percentage != null && it.percentage in 0..100
        }
        .sortedBy { it.timestampMillis }
        .distinctBy { it.timestampMillis }
        .toList()
    if (readings.size < 6) return null
    val first = readings.first()
    val last = readings.last()
    val elapsed = last.timestampMillis - first.timestampMillis
    if (elapsed < 2L * 60L * 1000L) return null
    val firstLevel = first.percentage ?: return null
    val lastLevel = last.percentage ?: return null
    val observedChange = lastLevel - firstLevel
    if ((increasing && observedChange < 2) || (!increasing && observedChange > -2)) return null

    val meanX = readings.sumOf { (it.timestampMillis - first.timestampMillis).toDouble() } / readings.size
    val meanY = readings.mapNotNull { it.percentage?.toDouble() }.average()
    var covariance = 0.0
    var varianceX = 0.0
    var varianceY = 0.0
    readings.forEach { reading ->
        val x = (reading.timestampMillis - first.timestampMillis).toDouble() - meanX
        val y = (reading.percentage ?: return@forEach).toDouble() - meanY
        covariance += x * y
        varianceX += x * x
        varianceY += y * y
    }
    if (varianceX == 0.0 || varianceY == 0.0) return null
    val slopePerMillis = covariance / varianceX
    if ((increasing && slopePerMillis <= 0.0) || (!increasing && slopePerMillis >= 0.0)) return null
    val intercept = meanY - slopePerMillis * meanX
    var residualSquares = 0.0
    readings.forEach { reading ->
        val observed = reading.percentage?.toDouble() ?: return@forEach
        val predicted = intercept + slopePerMillis * (reading.timestampMillis - first.timestampMillis)
        residualSquares += (observed - predicted) * (observed - predicted)
    }
    val rSquared = (1.0 - residualSquares / varianceY).coerceIn(0.0, 1.0)
    val slopePerHour = slopePerMillis * 3_600_000.0
    val remainingPercentage = if (increasing) 100 - lastLevel else lastLevel
    val remainingMillis = (remainingPercentage / abs(slopePerHour) * 3_600_000.0).roundToLong()
    if (remainingMillis !in 60_000L..(24L * 60L * 60L * 1000L)) return null

    val confidence = when {
        readings.size >= 30 && elapsed >= 3L * 60L * 1000L && rSquared >= 0.8 -> EstimateConfidence.HIGH
        readings.size >= 12 && elapsed >= 2L * 60L * 1000L && rSquared >= 0.5 -> EstimateConfidence.MEDIUM
        else -> EstimateConfidence.LOW
    }
    return BatteryEstimate(
        value = remainingMillis,
        confidence = confidence,
        basis = "${readings.size} samples over ${elapsed / 60_000} min; " +
            "${abs(observedChange)} percentage-point change; linear trend (R² ${"%.2f".format(rSquared)})",
    )
}

/**
 * Observed full-charge capacity only. Android publishes no design capacity, and the
 * vendor-supplied cycle-count extra (API 34+) may be absent, so this must not be
 * labelled official battery health.
 */
fun observedCapacity(samples: List<BatteryCapacitySampleEntity>): BatteryEstimate<Float>? {
    val values = samples.map { it.estimatedFullCapacityMah }.filter { it in 500f..30_000f }
    if (values.size < 3) return null
    val sorted = values.sorted()
    val middle = sorted.size / 2
    val median = if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2f else sorted[middle]
    return BatteryEstimate(
        value = median,
        confidence = if (values.size >= CAPACITY_MEDIUM_CONFIDENCE_SAMPLES) {
            EstimateConfidence.MEDIUM
        } else {
            EstimateConfidence.LOW
        },
        basis = "${values.size} coulomb-counter estimates; design capacity is unavailable",
    )
}

/**
 * Progress towards a battery-health estimate. While [qualifyingSessions] is below
 * [requiredSessions] the UI shows [progressLabel] instead of any health-like number.
 */
data class BatteryEvidenceGate(
    val qualifyingSessions: Int,
    val requiredSessions: Int,
    val minimumChargeSpanPoints: Int,
) {
    val isSatisfied: Boolean
        get() = qualifyingSessions >= requiredSessions

    val progressLabel: String
        get() = "Collecting data: " +
            "${qualifyingSessions.coerceAtMost(requiredSessions)} of $requiredSessions sessions"
}

/**
 * Counts recorded sessions whose observed charge span is long enough to be health
 * evidence. Missing, out-of-range, or falling levels never qualify; a short top-up is
 * not a full-charge observation.
 */
fun qualifyingHealthSessionCount(
    sessions: List<ChargingSessionEntity>,
    minimumChargeSpanPoints: Int = HEALTH_SESSION_MIN_CHARGE_SPAN,
): Int = sessions.count { session ->
    val start = session.startPercentage
    val end = session.endPercentage
    start != null && end != null &&
        start in 0..100 && end in 0..100 &&
        end - start >= minimumChargeSpanPoints
}

fun batteryEvidenceGate(
    sessions: List<ChargingSessionEntity>,
    minimumChargeSpanPoints: Int = HEALTH_SESSION_MIN_CHARGE_SPAN,
    requiredSessions: Int = HEALTH_REQUIRED_QUALIFYING_SESSIONS,
): BatteryEvidenceGate = BatteryEvidenceGate(
    qualifyingSessions = qualifyingHealthSessionCount(sessions, minimumChargeSpanPoints),
    requiredSessions = requiredSessions,
    minimumChargeSpanPoints = minimumChargeSpanPoints,
)

/**
 * Capacity number that may be shown to the user. Both the session gate and MEDIUM
 * confidence from the existing estimator are required, so early LOW-confidence medians
 * are never presented as battery health.
 */
fun reportableObservedCapacity(
    capacitySamples: List<BatteryCapacitySampleEntity>,
    sessions: List<ChargingSessionEntity>,
): BatteryEstimate<Float>? {
    if (!batteryEvidenceGate(sessions).isSatisfied) return null
    return observedCapacity(capacitySamples)?.takeIf { it.confidence.isReportable }
}

/**
 * Progress copy for the capacity slot while [reportableObservedCapacity] is null.
 * It reports collection progress only, never an estimated capacity.
 */
fun capacityCollectingLabel(
    capacitySamples: List<BatteryCapacitySampleEntity>,
    sessions: List<ChargingSessionEntity>,
): String {
    val gate = batteryEvidenceGate(sessions)
    if (!gate.isSatisfied) return gate.progressLabel
    val plausible = capacitySamples.count { it.estimatedFullCapacityMah in 500f..30_000f }
    return "Collecting data: " +
        "${plausible.coerceAtMost(CAPACITY_MEDIUM_CONFIDENCE_SAMPLES)} of " +
        "$CAPACITY_MEDIUM_CONFIDENCE_SAMPLES capacity samples"
}

data class BatteryAnomaly(val label: String, val detail: String)

fun detectBatteryAnomalies(
    samples: List<BatterySample>,
    nowMillis: Long,
    status: BatteryStatus? = null,
    windowMillis: Long = 60L * 60L * 1000L,
    highTemperatureCelsius: Double = 45.0,
    dropPercentagePoints: Int = 5,
): List<BatteryAnomaly> {
    val recent = samples
        .filter { it.timestampMillis in (nowMillis - windowMillis)..nowMillis }
        .sortedBy { it.timestampMillis }
    if (recent.isEmpty()) return emptyList()
    val anomalies = mutableListOf<BatteryAnomaly>()
    recent.filter { (it.temperatureCelsius ?: 0f) >= highTemperatureCelsius }
        .maxByOrNull { it.temperatureCelsius ?: 0f }
        ?.let { hot ->
            anomalies += BatteryAnomaly(
                "High temperature",
                "${(hot.temperatureCelsius ?: 0f).toDouble().formatOne()} °C observed; threshold ${highTemperatureCelsius.formatOne()} °C.",
            )
        }
    val withLevel = recent.filter { it.percentage != null && it.percentage in 0..100 }
    withLevel.zipWithNext().firstOrNull { (a, b) ->
        val gap = b.timestampMillis - a.timestampMillis
        gap in 1..(5L * 60L * 1000L) &&
            (a.percentage ?: 0) - (b.percentage ?: 0) >= dropPercentagePoints
    }?.let { (a, b) ->
        anomalies += BatteryAnomaly(
            "Sharp level drop",
            "${a.percentage}% to ${b.percentage}% between samples ${((b.timestampMillis - a.timestampMillis) / 1000)} s apart.",
        )
    }
    val charging = withLevel.filter { it.timestampMillis >= nowMillis - 20L * 60L * 1000L }
    val chargingSpan = charging.lastOrNull()?.timestampMillis?.minus(charging.firstOrNull()?.timestampMillis ?: 0L) ?: 0L
    if (status == BatteryStatus.CHARGING && charging.size >= 12 &&
        chargingSpan >= 15L * 60L * 1000L
    ) {
        val gain = (charging.last().percentage ?: 0) - (charging.first().percentage ?: 0)
        if (gain <= 0 && (charging.last().currentMicroAmps ?: 0) != 0) {
            anomalies += BatteryAnomaly(
                "Charging may be stalled",
                "No percentage gain across ${charging.size} recent samples over ${chargingSpan / 60_000} min while charging current was reported.",
            )
        }
    }
    return anomalies
}

fun compareChargingSources(sessions: List<ChargingSessionEntity>): Map<ChargingSource, SourceStats> =
    sessions.groupBy { session ->
        ChargingSource.entries.firstOrNull { it.name == session.source } ?: ChargingSource.UNKNOWN
    }.mapValues { (_, group) ->
        SourceStats(
            sessions = group.size,
            averageDurationMillis = group.sumOf { it.durationMillis.coerceAtLeast(0L) } / group.size,
            averagePowerWatts = group.mapNotNull { session ->
                session.averagePowerWatts?.toDouble()?.takeIf { it >= 0.0 }
            }.average().takeIf { !it.isNaN() },
            stalledSessions = group.count { session ->
                val start = session.startPercentage
                val end = session.endPercentage
                start != null && end != null && end <= start
            },
        )
    }

private fun Double.formatOne(): String = "%.1f".format(this)

/**
 * A recorded charging interval clipped to a visible chart window. Only intervals
 * saved by [com.privatefix.app.core.session.ChargingSessionTracker] are returned;
 * discharge shading is not inferred because saved samples carry no charge status.
 */
data class ChargingBand(
    val startMillis: Long,
    val endMillis: Long,
    val source: ChargingSource,
    val sessionId: Long,
)

fun chargingBands(
    sessions: List<ChargingSessionEntity>,
    windowStartMillis: Long,
    windowEndMillis: Long,
): List<ChargingBand> {
    if (windowEndMillis <= windowStartMillis) return emptyList()
    val bands = ArrayList<ChargingBand>(sessions.size)
    sessions.forEach { session ->
        val start = maxOf(session.startedAtMillis, windowStartMillis)
        val end = minOf(session.endedAtMillis, windowEndMillis)
        if (end > start) {
            bands += ChargingBand(
                startMillis = start,
                endMillis = end,
                source = ChargingSource.entries.firstOrNull { it.name == session.source }
                    ?: ChargingSource.UNKNOWN,
                sessionId = session.id,
            )
        }
    }
    bands.sortBy { it.startMillis }
    return bands
}

/** One local-day median of observed coulomb-counter capacity estimates. */
data class CapacityTrendPoint(
    val bucketStartMillis: Long,
    val capacityMah: Double,
    val sampleCount: Int,
    val confidence: EstimateConfidence,
)

/**
 * Daily medians of observed full-charge capacity. These are coulomb-counter
 * observations, not official battery health or design capacity.
 */
fun observedCapacityTrend(samples: List<BatteryCapacitySampleEntity>): List<CapacityTrendPoint> {
    val valid = samples
        .asSequence()
        .filter { it.timestampMillis > 0L && it.estimatedFullCapacityMah in 500f..30_000f }
        .sortedBy { it.timestampMillis }
        .toList()
    if (valid.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    return valid.groupBy { sample ->
        Instant.ofEpochMilli(sample.timestampMillis)
            .atZone(zone)
            .toLocalDate()
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    }.toSortedMap().map { (bucketStart, daySamples) ->
        val values = daySamples.map { it.estimatedFullCapacityMah.toDouble() }.sorted()
        val middle = values.size / 2
        val median = if (values.size % 2 == 0) {
            (values[middle - 1] + values[middle]) / 2.0
        } else {
            values[middle]
        }
        CapacityTrendPoint(
            bucketStartMillis = bucketStart,
            capacityMah = median,
            sampleCount = daySamples.size,
            confidence = if (daySamples.size >= 10) EstimateConfidence.MEDIUM else EstimateConfidence.LOW,
        )
    }
}

/** How a saved sample related to recorded charging sessions at sample time. */
enum class TemperatureSampleState(val label: String) {
    CHARGING_SESSION("Recorded charging session"),
    OUTSIDE_SESSIONS("Outside recorded sessions"),
}

data class TemperatureHeatmapCell(
    val hourOfDay: Int,
    val state: TemperatureSampleState,
    val sampleCount: Int,
    val averageCelsius: Double,
    val minimumCelsius: Double,
    val maximumCelsius: Double,
)

data class TemperatureHeatmap(
    val cells: List<TemperatureHeatmapCell>,
    val sampleCount: Int,
    val minCelsius: Double,
    val maxCelsius: Double,
    val startMillis: Long,
    val endMillis: Long,
    val sessionsUsed: Int,
)

/**
 * Groups saved temperature readings by local hour of day and by whether the
 * reading fell inside a recorded charging session. "Outside" is not a claim
 * that the device was discharging or that the screen was off.
 */
fun temperatureHeatmap(
    samples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
): TemperatureHeatmap? {
    val readings = samples
        .asSequence()
        .filter { sample ->
            val temperature = sample.temperatureCelsius
            temperature != null && temperature in -30f..80f
        }
        .sortedBy { it.timestampMillis }
        .toList()
    if (readings.isEmpty()) return null
    val orderedSessions = sessions
        .filter { it.endedAtMillis > it.startedAtMillis }
        .sortedBy { it.startedAtMillis }
    val zone = ZoneId.systemDefault()
    val groups = LinkedHashMap<Pair<Int, TemperatureSampleState>, MutableList<Double>>()
    readings.forEach { sample ->
        val timestamp = sample.timestampMillis
        val inSession = orderedSessions.any { timestamp in it.startedAtMillis..it.endedAtMillis }
        val hour = Instant.ofEpochMilli(timestamp).atZone(zone).hour
        val state = if (inSession) {
            TemperatureSampleState.CHARGING_SESSION
        } else {
            TemperatureSampleState.OUTSIDE_SESSIONS
        }
        groups.getOrPut(hour to state) { mutableListOf() } += sample.temperatureCelsius!!.toDouble()
    }
    val cells = groups.map { (key, values) ->
        TemperatureHeatmapCell(
            hourOfDay = key.first,
            state = key.second,
            sampleCount = values.size,
            averageCelsius = values.average(),
            minimumCelsius = values.min(),
            maximumCelsius = values.max(),
        )
    }.sortedWith(compareBy({ it.state.ordinal }, { it.hourOfDay }))
    val firstMillis = readings.first().timestampMillis
    val lastMillis = readings.last().timestampMillis
    return TemperatureHeatmap(
        cells = cells,
        sampleCount = readings.size,
        minCelsius = readings.minOf { it.temperatureCelsius!!.toDouble() },
        maxCelsius = readings.maxOf { it.temperatureCelsius!!.toDouble() },
        startMillis = firstMillis,
        endMillis = lastMillis,
        sessionsUsed = orderedSessions.count {
            it.startedAtMillis <= lastMillis && it.endedAtMillis >= firstMillis
        },
    )
}

/** One sampled charging transition. Contributing samples are timestamps only. */
data class ChargingInterruption(
    val timestampMillis: Long,
    val label: String,
    val detail: String,
    val contributingSamples: List<Long>,
)

/**
 * Logs charging transitions visible in saved data: a close restart between two
 * recorded sessions, or charging current collapsing near zero inside one
 * session. Current magnitude is used because the platform current sign is not
 * reliable across OEMs.
 */
fun detectChargingInterruptions(
    sessions: List<ChargingSessionEntity>,
    samples: List<BatterySampleEntity>,
    maxRestartGapMillis: Long = 15L * 60L * 1000L,
    nearZeroCurrentMicroAmps: Int = 50_000,
    maxSampleGapMillis: Long = 5L * 60L * 1000L,
): List<ChargingInterruption> {
    val orderedSessions = sessions
        .filter { it.startedAtMillis > 0L && it.endedAtMillis >= it.startedAtMillis }
        .sortedBy { it.startedAtMillis }
    val orderedSamples = samples
        .asSequence()
        .filter { it.timestampMillis > 0L }
        .sortedBy { it.timestampMillis }
        .toList()
    val events = mutableListOf<ChargingInterruption>()

    orderedSessions.zipWithNext().forEach { (previous, next) ->
        val gap = next.startedAtMillis - previous.endedAtMillis
        if (gap in 0..maxRestartGapMillis) {
            val sourceChanged = previous.source != next.source
            val contributing = orderedSamples
                .filter { it.timestampMillis in previous.endedAtMillis..next.startedAtMillis }
                .map { it.timestampMillis }
            events += ChargingInterruption(
                timestampMillis = previous.endedAtMillis,
                label = if (sourceChanged) "Charging source changed" else "Charging restarted",
                detail = buildString {
                    append("Previous session ended with ")
                    append(previous.source)
                    append(", next session started with ")
                    append(next.source)
                    append(" after ")
                    append(gap.coerceAtLeast(0L) / 60_000L)
                    append(" min.")
                },
                contributingSamples = contributing,
            )
        }
    }

    orderedSessions.forEach { session ->
        val sessionSamples = orderedSamples.filter {
            it.timestampMillis in session.startedAtMillis..session.endedAtMillis &&
                it.currentMicroAmps != null
        }
        var index = 1
        while (index < sessionSamples.size) {
            val previous = sessionSamples[index - 1]
            val current = sessionSamples[index]
            val previousMagnitude = abs(previous.currentMicroAmps ?: 0)
            val currentMagnitude = abs(current.currentMicroAmps ?: 0)
            val sampleGap = current.timestampMillis - previous.timestampMillis
            if (sampleGap in 1..maxSampleGapMillis &&
                previousMagnitude > nearZeroCurrentMicroAmps &&
                currentMagnitude <= nearZeroCurrentMicroAmps
            ) {
                val run = ArrayList<Long>()
                run += previous.timestampMillis
                var cursor = index
                while (cursor < sessionSamples.size &&
                    abs(sessionSamples[cursor].currentMicroAmps ?: 0) <= nearZeroCurrentMicroAmps
                ) {
                    run += sessionSamples[cursor].timestampMillis
                    cursor++
                }
                // Require at least two low readings so one noisy sample is not logged.
                if (run.size >= 3) {
                    events += ChargingInterruption(
                        timestampMillis = current.timestampMillis,
                        label = "Charging current dropped near zero",
                        detail = "Current magnitude changed from " +
                            "${(previousMagnitude / 1000.0).formatOne()} mA to " +
                            "${(currentMagnitude / 1000.0).formatOne()} mA across " +
                            "${run.size - 1} low-current samples inside a recorded " +
                            "${session.source} session. Observed transition only.",
                        contributingSamples = run.take(8),
                    )
                    index = cursor
                    continue
                }
            }
            index++
        }
    }

    return events.sortedBy { it.timestampMillis }
}

/** One observed voltage drop across consecutive samples inside a charging session. */
data class VoltageSag(
    val timestampMillis: Long,
    val startMillivolts: Int,
    val endMillivolts: Int,
    val dropMillivolts: Int,
    val elapsedMillis: Long,
    val currentMicroAmps: Int?,
    val contributingSamples: List<Long>,
)

/**
 * Detects voltage drops between consecutive saved samples that both fall inside
 * a recorded charging session. This is an observation, not a cable or charger
 * diagnosis, and overlapping drops are skipped so one sag is listed once.
 */
fun detectVoltageSags(
    samples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
    minimumDropMillivolts: Int = 100,
    maxGapMillis: Long = 5L * 60L * 1000L,
    minimumCurrentMicroAmps: Int = 0,
): List<VoltageSag> {
    if (minimumDropMillivolts <= 0 || maxGapMillis <= 0L) return emptyList()
    val chargingWindows = sessions
        .filter { it.endedAtMillis > it.startedAtMillis }
        .sortedBy { it.startedAtMillis }
    if (chargingWindows.isEmpty()) return emptyList()
    val ordered = samples
        .asSequence()
        .filter { sample ->
            val voltage = sample.voltageMillivolts
            voltage != null && voltage in 1..10_000
        }
        .sortedBy { it.timestampMillis }
        .toList()
    val sags = mutableListOf<VoltageSag>()
    var index = 0
    while (index < ordered.size - 1) {
        val first = ordered[index]
        val second = ordered[index + 1]
        val elapsed = second.timestampMillis - first.timestampMillis
        val startMillivolts = first.voltageMillivolts ?: 0
        val endMillivolts = second.voltageMillivolts ?: 0
        val drop = startMillivolts - endMillivolts
        val reportedCurrent = second.currentMicroAmps ?: first.currentMicroAmps
        val currentPassesFloor = minimumCurrentMicroAmps <= 0 ||
            (reportedCurrent != null && abs(reportedCurrent) >= minimumCurrentMicroAmps)
        val insideCharging = chargingWindows.any {
            first.timestampMillis in it.startedAtMillis..it.endedAtMillis &&
                second.timestampMillis in it.startedAtMillis..it.endedAtMillis
        }
        if (elapsed in 1..maxGapMillis && drop >= minimumDropMillivolts &&
            currentPassesFloor && insideCharging
        ) {
            sags += VoltageSag(
                timestampMillis = second.timestampMillis,
                startMillivolts = startMillivolts,
                endMillivolts = endMillivolts,
                dropMillivolts = drop,
                elapsedMillis = elapsed,
                currentMicroAmps = reportedCurrent,
                contributingSamples = listOf(first.timestampMillis, second.timestampMillis),
            )
            index += 2
        } else {
            index++
        }
    }
    return sags.sortedByDescending { it.timestampMillis }
}
