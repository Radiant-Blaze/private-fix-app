package com.privatefix.app.domain.batterycoach

import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.domain.EstimateConfidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class ChargingHabitAnalyzerTest {

    private val now = Instant.parse("2024-01-10T12:00:00Z").toEpochMilli()

    private fun sample(
        timestamp: Long,
        percentage: Int?,
        temperature: Float? = null,
        powerWatts: Double? = null,
    ) = BatterySampleEntity(
        timestampMillis = timestamp,
        percentage = percentage,
        currentMicroAmps = null,
        voltageMillivolts = null,
        temperatureCelsius = temperature,
        powerWatts = powerWatts,
    )

    private fun session(
        startedAtMillis: Long,
        endedAtMillis: Long,
        startPercentage: Int? = null,
        endPercentage: Int? = null,
    ) = ChargingSessionEntity(
        startedAtMillis = startedAtMillis,
        endedAtMillis = endedAtMillis,
        startPercentage = startPercentage,
        endPercentage = endPercentage,
        durationMillis = endedAtMillis - startedAtMillis,
        source = "AC",
        averageCurrentMicroAmps = null,
        minVoltageMillivolts = null,
        maxVoltageMillivolts = null,
        averageVoltageMillivolts = null,
        minTemperatureCelsius = null,
        maxTemperatureCelsius = null,
        averagePowerWatts = null,
        peakPowerWatts = null,
        observedOnly = false,
    )

    private fun level(
        report: BatteryHabitReport,
        threshold: Int,
    ) = report.levelExposures.first { it.thresholdPercent == threshold }

    @Test
    fun crossingIsInterpolatedBetweenSamples() {
        val samples = listOf(
            sample(now - 10 * MINUTE, 70),
            sample(now, 90),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        val above80 = level(report, 80)
        assertEquals(5 * MINUTE, above80.aboveMillis)
        assertEquals(10 * MINUTE, above80.coveredMillis)
        assertEquals(0L, level(report, 90).aboveMillis)
        assertEquals(0L, report.atFullPercent?.aboveMillis ?: -1L)
    }

    @Test
    fun sampleExactlyOnThresholdCountsAsAbove() {
        val samples = listOf(
            sample(now - 10 * MINUTE, 80),
            sample(now, 80),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(10 * MINUTE, level(report, 80).aboveMillis)
        assertEquals(0L, level(report, 90).aboveMillis)
    }

    @Test
    fun timeAtFullIsCountedOnlyAtOneHundred() {
        val samples = listOf(
            sample(now - 20 * MINUTE, 100),
            sample(now - 10 * MINUTE, 100),
            sample(now, 100),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(20 * MINUTE, report.atFullPercent?.aboveMillis ?: -1L)
        assertEquals(20 * MINUTE, level(report, 90).aboveMillis)
    }

    @Test
    fun gapsAreExcludedInsteadOfCountedAsTime() {
        val samples = listOf(
            sample(now - 100 * MINUTE, 50),
            sample(now - 90 * MINUTE, 50),
            sample(now - 80 * MINUTE, 50),
            sample(now - 70 * MINUTE, 50),
            sample(now - 60 * MINUTE, 50),
            sample(now - 10 * MINUTE, 50),
            sample(now, 50),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(50 * MINUTE, level(report, 80).coveredMillis)
        assertTrue(report.coverage < 0.05)
        assertEquals(EstimateConfidence.LOW, level(report, 80).confidence)
    }

    @Test
    fun gapEqualToOneLimitIsStillCounted() {
        val samples = listOf(
            sample(now - 30 * MINUTE, 85),
            sample(now, 85),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(30 * MINUTE, level(report, 80).coveredMillis)

        val overLimit = analyzeChargingHabits(
            samples = listOf(
                sample(now - 30 * MINUTE - 1, 85),
                sample(now, 85),
            ),
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(overLimit.levelExposures.isEmpty())
    }

    @Test
    fun implausibleLevelJumpIsTreatedAsGap() {
        val samples = listOf(
            sample(now - 10 * MINUTE, 20),
            sample(now, 80),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertTrue(report.levelExposures.isEmpty())
        assertTrue(report.missing.any { it.startsWith("Level exposure") })
    }

    @Test
    fun overnightUsesLocalWindowAndRecordedSessions() {
        val nightSessionStart = Instant.parse("2024-01-08T22:30:00Z").toEpochMilli()
        val nightSessionEnd = Instant.parse("2024-01-09T01:00:00Z").toEpochMilli()
        val samples = listOf(
            sample(Instant.parse("2024-01-08T23:00:00Z").toEpochMilli(), 60),
            sample(Instant.parse("2024-01-09T00:30:00Z").toEpochMilli(), 70),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = listOf(session(nightSessionStart, nightSessionEnd)),
            nowMillis = now,
            windowDays = 2,
            zoneId = ZoneOffset.UTC,
        )

        val overnight = report.overnight
        requireNotNull(overnight)
        assertEquals(1, overnight.observedNights)
        assertEquals(1, overnight.nightsWithCharging)
        assertEquals(150 * MINUTE, overnight.chargingMillisInOvernightWindow)
        assertEquals(
            EstimateConfidence.LOW,
            overnight.confidence,
        )
    }

    @Test
    fun overnightIsMissingWhenWindowIsDisabled() {
        val samples = listOf(sample(now - MINUTE, 50))

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            thresholds = CoachThresholds(overnightStartHour = 6, overnightEndHour = 6),
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertNull(report.overnight)
        assertTrue(report.missing.any { it.startsWith("Overnight") })
    }

    @Test
    fun cyclesPerWeekComesFromRecordedSessionSpans() {
        val sessions = listOf(
            session(now - 2 * DAY, now - 2 * DAY + HOUR, startPercentage = 40, endPercentage = 90),
            session(now - DAY, now - DAY + HOUR, startPercentage = 30, endPercentage = 80),
            session(now - 3 * HOUR, now - 2 * HOUR, startPercentage = 90, endPercentage = 60),
        )

        val report = analyzeChargingHabits(
            samples = emptyList(),
            sessions = sessions,
            nowMillis = now,
            windowDays = 7,
            zoneId = ZoneOffset.UTC,
        )

        val cycles = requireNotNull(report.cycles)
        assertEquals(2, cycles.sessionsUsed)
        assertEquals(1.0, cycles.equivalentCycles, 0.0001)
        assertEquals(1.0, cycles.weeks, 0.0001)
        assertEquals(1.0, cycles.cyclesPerWeek, 0.0001)
        assertEquals(EstimateConfidence.LOW, cycles.confidence)
    }

    @Test
    fun deepDischargeCountsContiguousRuns() {
        val samples = listOf(
            sample(now - 25 * MINUTE, 30),
            sample(now - 20 * MINUTE, 15),
            sample(now - 15 * MINUTE, 10),
            sample(now - 10 * MINUTE, 25),
            sample(now - 5 * MINUTE, 12),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        val deepDischarges = requireNotNull(report.deepDischarges)
        assertEquals(2, deepDischarges.events)
        assertEquals(10, deepDischarges.lowestObservedPercent)
        assertEquals(20, deepDischarges.thresholdPercent)
    }

    @Test
    fun hotChargingUsesOnlySamplesWithKnownChargingState() {
        val sessionStart = now - 30 * MINUTE
        val samples = listOf(
            sample(now - 20 * MINUTE, 60, temperature = 38f),
            sample(now - 10 * MINUTE, 70, temperature = 42f),
            sample(now, 80, temperature = 45f),
            // Not inside a session and no positive power: state unknown, ignored.
            sample(now - 40 * MINUTE, 80, temperature = 50f),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = listOf(session(sessionStart, now, startPercentage = 60, endPercentage = 80)),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        val hotCharging = requireNotNull(report.hotCharging)
        assertEquals(15 * MINUTE, hotCharging.aboveMillis)
        assertEquals(2, hotCharging.samplesAbove)
        assertEquals(3, hotCharging.chargingTemperatureSamples)
        assertEquals(40.0, hotCharging.thresholdCelsius, 0.0001)
    }

    @Test
    fun hotChargingAcceptsPositiveObservedPowerOutsideSessions() {
        val samples = listOf(
            sample(now - 10 * MINUTE, 70, temperature = 41f, powerWatts = 6.0),
            sample(now, 72, temperature = 44f, powerWatts = 6.0),
        )

        val report = analyzeChargingHabits(
            samples = samples,
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(10 * MINUTE, requireNotNull(report.hotCharging).aboveMillis)
    }

    @Test
    fun emptyDataStaysMissingRatherThanZero() {
        val report = analyzeChargingHabits(
            samples = emptyList(),
            sessions = emptyList(),
            nowMillis = now,
            windowDays = 1,
            zoneId = ZoneOffset.UTC,
        )

        assertTrue(report.levelExposures.isEmpty())
        assertNull(report.overnight)
        assertNull(report.hotCharging)
        assertNull(report.cycles)
        assertNull(report.deepDischarges)
        assertTrue(report.observations.isEmpty())
        assertEquals(5, report.missing.size)
        assertEquals(0.0, report.coverage, 0.0)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
