package com.privatefix.app.domain

import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.BatterySample
import com.privatefix.app.data.models.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryInsightsTest {

    private val now = 10_000_000L

    private fun sample(
        minutesAgo: Long,
        percentage: Int?,
        temperature: Float? = 30f,
        current: Int? = -500_000,
    ) = BatterySample(
        timestampMillis = now - minutesAgo * 60_000,
        percentage = percentage,
        currentMicroAmps = current,
        voltageMillivolts = 4_000,
        temperatureCelsius = temperature,
        powerWatts = 2.0,
    )

    private fun session(start: Int?, end: Int?) = ChargingSessionEntity(
        startedAtMillis = now,
        endedAtMillis = now + 3_600_000,
        startPercentage = start,
        endPercentage = end,
        durationMillis = 3_600_000,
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

    private fun capacitySample(mah: Float) = BatteryCapacitySampleEntity(
        timestampMillis = now,
        percentage = 50,
        chargeCounterMicroAmpHours = 2_000_000,
        estimatedFullCapacityMah = mah,
        method = "test",
    )

    @Test
    fun timeToFullUsesRecentSlopeAndConfidence() {
        val samples = (0..15).map { minute ->
            sample(minutesAgo = 15L - minute, percentage = 20 + minute)
        }
        val estimate = estimateTimeToFull(samples, now, BatteryStatus.CHARGING)
        assertNotNull(estimate)
        assertEquals(65, estimate!!.value / 60_000)
        assertTrue(estimate.confidence != EstimateConfidence.LOW)
    }

    @Test
    fun timeToFullIsUnavailableWhenDischargingOrFlat() {
        assertNull(
            estimateTimeToFull(
                (0..15).map { sample(15L - it, 20 + it) },
                now,
                BatteryStatus.DISCHARGING,
            ),
        )
        assertNull(
            estimateTimeToFull(
                (0..15).map { sample(15L - it, 50) },
                now,
                BatteryStatus.CHARGING,
            ),
        )
    }

    @Test
    fun observedCapacityRequiresEnoughSamples() {
        fun capacity(mah: Float) = BatteryCapacitySampleEntity(
            timestampMillis = now,
            percentage = 50,
            chargeCounterMicroAmpHours = 2_000_000,
            estimatedFullCapacityMah = mah,
            method = "test",
        )
        assertNull(observedCapacity(listOf(capacity(4_000f), capacity(4_100f))))
        val estimate = observedCapacity(listOf(capacity(4_000f), capacity(4_100f), capacity(4_200f)))
        assertEquals(4_100f, estimate!!.value, 0.01f)
        assertEquals(EstimateConfidence.LOW, estimate.confidence)
    }

    @Test
    fun anomaliesDetectTemperatureDropAndStall() {
        val samples = (0..20).map { minute ->
            sample(
                minutesAgo = 20L - minute,
                percentage = if (minute < 2) 50 else 44,
                temperature = if (minute < 2) 47f else 30f,
            )
        }
        val labels = detectBatteryAnomalies(samples, now, status = BatteryStatus.CHARGING).map { it.label }
        assertTrue(labels.contains("High temperature"))
        assertTrue(labels.contains("Sharp level drop"))
        assertTrue(labels.contains("Charging may be stalled"))
    }

    @Test
    fun dischargeEstimateRequiresObservedTrendAndCorrectStatus() {
        val samples = (0..15).map { minute ->
            sample(minutesAgo = 15L - minute, percentage = 80 - minute)
        }
        val estimate = estimateTimeToEmpty(samples, now, BatteryStatus.DISCHARGING)
        assertNotNull(estimate)
        assertEquals(65, estimate!!.value / 60_000)
        assertTrue(estimate.basis.contains("linear trend"))
        assertNull(estimateTimeToEmpty(samples, now, BatteryStatus.CHARGING))
    }

    @Test
    fun estimatesIgnoreFutureAndDuplicateSamples() {
        val samples = (0..15).map { minute -> sample(15L - minute, 20 + minute) }
        val duplicate = sample(minutesAgo = 15, percentage = 99)
        val future = sample(minutesAgo = -1, percentage = 99)
        val estimate = estimateTimeToFull(
            samples + duplicate + future,
            now,
            BatteryStatus.CHARGING,
        )
        assertNotNull(estimate)
        assertEquals(65, estimate!!.value / 60_000)
    }

    @Test
    fun stalledChargeRequiresLongChargingPlateau() {
        val briefPlateau = (0..13).map { minute -> sample(13L - minute, 50) }
        assertTrue(
            detectBatteryAnomalies(briefPlateau, now, status = BatteryStatus.CHARGING)
                .none { it.label == "Charging may be stalled" },
        )
        val sustainedPlateau = (0..20).map { minute -> sample(20L - minute, 50) }
        assertTrue(
            detectBatteryAnomalies(sustainedPlateau, now, status = BatteryStatus.CHARGING)
                .any { it.label == "Charging may be stalled" },
        )
        assertTrue(
            detectBatteryAnomalies(sustainedPlateau, now, status = BatteryStatus.DISCHARGING)
                .none { it.label == "Charging may be stalled" },
        )
    }

    @Test
    fun reportableEstimatesRequireMediumConfidence() {
        assertFalse(EstimateConfidence.LOW.isReportable)
        assertTrue(EstimateConfidence.MEDIUM.isReportable)
        assertTrue(EstimateConfidence.HIGH.isReportable)

        // Eleven readings stay LOW; the twelfth lifts the fit to MEDIUM. A number
        // exists internally in both cases, but only MEDIUM may be surfaced.
        val shortCharging = (0..10).map { minute ->
            sample(minutesAgo = 10L - minute, percentage = 20 + minute)
        }
        val raw = estimateTimeToFull(shortCharging, now, BatteryStatus.CHARGING)
        assertNotNull(raw)
        assertEquals(EstimateConfidence.LOW, raw!!.confidence)
        assertNull(reportableTimeToFull(shortCharging, now, BatteryStatus.CHARGING))

        val shortDischarging = (0..10).map { minute ->
            sample(minutesAgo = 10L - minute, percentage = 80 - minute)
        }
        assertNull(reportableTimeToEmpty(shortDischarging, now, BatteryStatus.DISCHARGING))

        val mediumCharging = (0..11).map { minute ->
            sample(minutesAgo = 11L - minute, percentage = 20 + minute)
        }
        assertNotNull(reportableTimeToFull(mediumCharging, now, BatteryStatus.CHARGING))
        val mediumDischarging = (0..11).map { minute ->
            sample(minutesAgo = 11L - minute, percentage = 80 - minute)
        }
        assertNotNull(reportableTimeToEmpty(mediumDischarging, now, BatteryStatus.DISCHARGING))
    }

    @Test
    fun healthGateRequiresTwoSessionsWithSixtyPointSpan() {
        val gate = batteryEvidenceGate(listOf(session(start = 20, end = 79)))
        assertEquals(0, gate.qualifyingSessions)
        assertFalse(gate.isSatisfied)
        assertEquals("Collecting data: 0 of 2 sessions", gate.progressLabel)

        val oneQualifying = batteryEvidenceGate(listOf(session(start = 20, end = 80)))
        assertEquals(1, oneQualifying.qualifyingSessions)
        assertFalse(oneQualifying.isSatisfied)
        assertEquals("Collecting data: 1 of 2 sessions", oneQualifying.progressLabel)

        val twoQualifying = batteryEvidenceGate(
            listOf(session(start = 20, end = 80), session(start = 10, end = 85)),
        )
        assertEquals(2, twoQualifying.qualifyingSessions)
        assertTrue(twoQualifying.isSatisfied)

        // Falling, missing, or out-of-range levels never count as evidence.
        assertEquals(
            0,
            qualifyingHealthSessionCount(
                listOf(session(start = 80, end = 20), session(null, 90), session(10, 120)),
            ),
        )
    }

    @Test
    fun reportableCapacityNeedsSessionsAndMediumConfidence() {
        val samples = (0 until 10).map { capacitySample(4_000f + it) }
        val twoSessions = listOf(session(20, 80), session(10, 90))
        // Ten samples reach MEDIUM, but one session is not enough evidence.
        assertNull(reportableObservedCapacity(samples, listOf(session(20, 80))))
        assertNotNull(reportableObservedCapacity(samples, twoSessions))

        // Nine samples stay LOW even with two qualifying sessions; the tenth shows it.
        assertNull(reportableObservedCapacity(samples.take(9), twoSessions))
        assertEquals(
            "Collecting data: 9 of 10 capacity samples",
            capacityCollectingLabel(samples.take(9), twoSessions),
        )

        // Two qualifying sessions are not enough while only three samples exist (LOW).
        val fewSamples = samples.take(3)
        assertNull(reportableObservedCapacity(fewSamples, twoSessions))
        assertEquals(
            "Collecting data: 3 of 10 capacity samples",
            capacityCollectingLabel(fewSamples, twoSessions),
        )
        assertEquals(
            "Collecting data: 1 of 2 sessions",
            capacityCollectingLabel(samples, listOf(session(20, 80))),
        )
    }

    @Test
    fun sourceComparisonAggregatesWithoutDroppingUnknowns() {
        fun session(source: String, duration: Long, power: Float?, start: Int, end: Int) =
            ChargingSessionEntity(
                startedAtMillis = now,
                endedAtMillis = now + duration,
                startPercentage = start,
                endPercentage = end,
                durationMillis = duration,
                source = source,
                averageCurrentMicroAmps = null,
                minVoltageMillivolts = null,
                maxVoltageMillivolts = null,
                averageVoltageMillivolts = null,
                minTemperatureCelsius = null,
                maxTemperatureCelsius = null,
                averagePowerWatts = power,
                peakPowerWatts = null,
                observedOnly = false,
            )
        val stats = compareChargingSources(
            listOf(
                session("AC", 60_000, 10f, 20, 40),
                session("AC", 120_000, 20f, 20, 30),
                session("USB", 60_000, 2f, 20, 20),
                session("DOCK_V2", -1_000, -2f, 50, 49),
            )
        )
        assertEquals(2, stats.getValue(com.privatefix.app.data.models.ChargingSource.AC).sessions)
        assertEquals(15.0, stats.getValue(com.privatefix.app.data.models.ChargingSource.AC).averagePowerWatts!!, 0.01)
        assertEquals(1, stats.getValue(com.privatefix.app.data.models.ChargingSource.USB).stalledSessions)
        val unknown = stats.getValue(com.privatefix.app.data.models.ChargingSource.UNKNOWN)
        assertEquals(1, unknown.sessions)
        assertEquals(0L, unknown.averageDurationMillis)
        assertNull(unknown.averagePowerWatts)
    }
}
