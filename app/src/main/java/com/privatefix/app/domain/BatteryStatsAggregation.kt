package com.privatefix.app.domain

import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.BatteryStatsBucketEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class BatteryStatsGranularity {
    HOUR,
    DAY,
    WEEK,
    MONTH,
}

/**
 * Bucket starts are local-calendar aligned for day/week/month and UTC-hour aligned
 * for hourly data. Keeping this pure makes the rollup logic testable on the JVM.
 */
fun batteryBucketStartMillis(
    granularity: BatteryStatsGranularity,
    timestampMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): Long {
    if (granularity == BatteryStatsGranularity.HOUR) {
        return Math.floorDiv(timestampMillis, HOUR_MILLIS) * HOUR_MILLIS
    }
    val localDate = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
    val bucketDate = when (granularity) {
        BatteryStatsGranularity.DAY -> localDate
        BatteryStatsGranularity.WEEK -> localDate.with(
            TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY),
        )
        BatteryStatsGranularity.MONTH -> localDate.withDayOfMonth(1)
        BatteryStatsGranularity.HOUR -> error("handled above")
    }
    return bucketDate.atStartOfDay(zone).toInstant().toEpochMilli()
}

/**
 * Merges one raw sample into a bucket, preserving value counts so averages are
 * weighted correctly even when a metric is missing on some samples.
 */
fun mergeBatteryStatsBucket(
    existing: BatteryStatsBucketEntity?,
    sample: BatterySampleEntity,
    granularity: BatteryStatsGranularity,
    bucketStartMillis: Long,
): BatteryStatsBucketEntity {
    val percentage = sample.percentage
    val current = sample.currentMicroAmps
    val voltage = sample.voltageMillivolts
    val temperature = sample.temperatureCelsius?.toDouble()
    val power = sample.powerWatts

    if (existing == null) {
        return BatteryStatsBucketEntity(
            granularity = granularity.name,
            bucketStartMillis = bucketStartMillis,
            sampleCount = 1,
            percentageCount = if (percentage != null) 1 else 0,
            avgPercentage = percentage?.toDouble(),
            minPercentage = percentage,
            maxPercentage = percentage,
            currentCount = if (current != null) 1 else 0,
            avgCurrentMicroAmps = current?.toDouble(),
            minCurrentMicroAmps = current,
            maxCurrentMicroAmps = current,
            voltageCount = if (voltage != null) 1 else 0,
            avgVoltageMillivolts = voltage?.toDouble(),
            minVoltageMillivolts = voltage,
            maxVoltageMillivolts = voltage,
            temperatureCount = if (temperature != null) 1 else 0,
            avgTemperatureCelsius = temperature,
            minTemperatureCelsius = temperature,
            maxTemperatureCelsius = temperature,
            powerCount = if (power != null) 1 else 0,
            avgPowerWatts = power,
            maxPowerWatts = power,
        )
    }

    return existing.copy(
        sampleCount = existing.sampleCount + 1,
        percentageCount = existing.percentageCount + if (percentage != null) 1 else 0,
        avgPercentage = weightedAverage(
            existing.avgPercentage,
            existing.percentageCount,
            percentage?.toDouble(),
        ),
        minPercentage = minNullable(existing.minPercentage, percentage),
        maxPercentage = maxNullable(existing.maxPercentage, percentage),
        currentCount = existing.currentCount + if (current != null) 1 else 0,
        avgCurrentMicroAmps = weightedAverage(
            existing.avgCurrentMicroAmps,
            existing.currentCount,
            current?.toDouble(),
        ),
        minCurrentMicroAmps = minNullable(existing.minCurrentMicroAmps, current),
        maxCurrentMicroAmps = maxNullable(existing.maxCurrentMicroAmps, current),
        voltageCount = existing.voltageCount + if (voltage != null) 1 else 0,
        avgVoltageMillivolts = weightedAverage(
            existing.avgVoltageMillivolts,
            existing.voltageCount,
            voltage?.toDouble(),
        ),
        minVoltageMillivolts = minNullable(existing.minVoltageMillivolts, voltage),
        maxVoltageMillivolts = maxNullable(existing.maxVoltageMillivolts, voltage),
        temperatureCount = existing.temperatureCount + if (temperature != null) 1 else 0,
        avgTemperatureCelsius = weightedAverage(
            existing.avgTemperatureCelsius,
            existing.temperatureCount,
            temperature,
        ),
        minTemperatureCelsius = minNullable(existing.minTemperatureCelsius, temperature),
        maxTemperatureCelsius = maxNullable(existing.maxTemperatureCelsius, temperature),
        powerCount = existing.powerCount + if (power != null) 1 else 0,
        avgPowerWatts = weightedAverage(existing.avgPowerWatts, existing.powerCount, power),
        maxPowerWatts = maxNullable(existing.maxPowerWatts, power),
    )
}

private fun weightedAverage(oldAverage: Double?, oldCount: Int, value: Double?): Double? {
    if (value == null) return oldAverage
    if (oldAverage == null || oldCount <= 0) return value
    return (oldAverage * oldCount + value) / (oldCount + 1)
}

private fun <T : Comparable<T>> minNullable(a: T?, b: T?): T? = when {
    a == null -> b
    b == null -> a
    else -> minOf(a, b)
}

private fun <T : Comparable<T>> maxNullable(a: T?, b: T?): T? = when {
    a == null -> b
    b == null -> a
    else -> maxOf(a, b)
}

private const val HOUR_MILLIS = 60L * 60L * 1000L
