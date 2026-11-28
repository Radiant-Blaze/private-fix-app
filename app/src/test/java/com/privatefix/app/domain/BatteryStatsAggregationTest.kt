package com.privatefix.app.domain

import com.privatefix.app.data.local.BatterySampleEntity
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryStatsAggregationTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun bucketStartsAlignToCalendarBoundaries() {
        val instant = Instant.parse("2026-11-24T10:34:00Z").toEpochMilli()
        assertEquals(
            Instant.parse("2026-11-24T10:00:00Z").toEpochMilli(),
            batteryBucketStartMillis(BatteryStatsGranularity.HOUR, instant, zone),
        )
        assertEquals(
            Instant.parse("2026-11-24T00:00:00Z").toEpochMilli(),
            batteryBucketStartMillis(BatteryStatsGranularity.DAY, instant, zone),
        )
        assertEquals(
            Instant.parse("2026-11-23T00:00:00Z").toEpochMilli(),
            batteryBucketStartMillis(BatteryStatsGranularity.WEEK, instant, zone),
        )
        assertEquals(
            Instant.parse("2026-11-01T00:00:00Z").toEpochMilli(),
            batteryBucketStartMillis(BatteryStatsGranularity.MONTH, instant, zone),
        )
    }

    @Test
    fun mergeUsesCountsForWeightedAveragesAndExtrema() {
        val start = Instant.parse("2026-11-24T10:00:00Z").toEpochMilli()
        val first = mergeBatteryStatsBucket(
            existing = null,
            sample = sample(start, percentage = 80, current = -500_000, voltage = 4_000, temp = 30f, power = 2.0),
            granularity = BatteryStatsGranularity.HOUR,
            bucketStartMillis = start,
        )
        val second = mergeBatteryStatsBucket(
            existing = first,
            sample = sample(start + 60_000, percentage = 60, current = -100_000, voltage = 4_100, temp = 40f, power = 0.41),
            granularity = BatteryStatsGranularity.HOUR,
            bucketStartMillis = start,
        )

        assertEquals(2, second.sampleCount)
        assertEquals(70.0, second.avgPercentage!!, 0.0001)
        assertEquals(60, second.minPercentage)
        assertEquals(80, second.maxPercentage)
        assertEquals(2, second.currentCount)
        assertEquals(-300_000.0, second.avgCurrentMicroAmps!!, 0.0001)
        assertEquals(35.0, second.avgTemperatureCelsius!!, 0.0001)
        assertEquals(40.0, second.maxTemperatureCelsius!!, 0.0001)
        assertEquals(2.0, second.maxPowerWatts!!, 0.0001)
    }

    @Test
    fun missingValuesDoNotChangeTheirAverages() {
        val start = Instant.parse("2026-11-24T10:00:00Z").toEpochMilli()
        val first = mergeBatteryStatsBucket(
            existing = null,
            sample = sample(start, percentage = 50, current = -200_000, voltage = 4_000, temp = 35f, power = 1.0),
            granularity = BatteryStatsGranularity.DAY,
            bucketStartMillis = start,
        )
        val second = mergeBatteryStatsBucket(
            existing = first,
            sample = sample(start + 60_000, percentage = null, current = null, voltage = null, temp = null, power = null),
            granularity = BatteryStatsGranularity.DAY,
            bucketStartMillis = start,
        )

        assertEquals(2, second.sampleCount)
        assertEquals(1, second.percentageCount)
        assertEquals(50.0, second.avgPercentage!!, 0.0001)
        assertEquals(1, second.currentCount)
        assertEquals(4_000, second.minVoltageMillivolts)
        assertEquals(35.0, second.avgTemperatureCelsius!!, 0.0001)
    }

    private fun sample(
        timestamp: Long,
        percentage: Int?,
        current: Int?,
        voltage: Int?,
        temp: Float?,
        power: Double?,
    ) = BatterySampleEntity(
        timestampMillis = timestamp,
        percentage = percentage,
        currentMicroAmps = current,
        voltageMillivolts = voltage,
        temperatureCelsius = temp,
        powerWatts = power,
    )
}
