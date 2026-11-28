package com.privatefix.app.domain

import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.models.VolumeSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceHealthEvaluatorTest {

    @Test
    fun missingDataIsNotAvailableNotHealthy() {
        val assessment = DeviceHealthEvaluator.evaluate(null, null, null)
        assertEquals(DiagnosticStatus.NOT_AVAILABLE, assessment.overallStatus)
        assertEquals(DiagnosticStatus.NOT_AVAILABLE, assessment.batteryStatus)
        assertEquals(DiagnosticStatus.NOT_AVAILABLE, assessment.temperatureStatus)
        assertEquals(DiagnosticStatus.NOT_AVAILABLE, assessment.storageStatus)
        assertTrue(assessment.findings.isEmpty())
    }

    @Test
    fun temperatureThresholdsAreInclusive() {
        assertEquals(
            DiagnosticStatus.NORMAL,
            DeviceHealthEvaluator.evaluate(battery(39.9), null, null).temperatureStatus,
        )
        assertEquals(
            DiagnosticStatus.WARNING,
            DeviceHealthEvaluator.evaluate(battery(40.0), null, null).temperatureStatus,
        )
        assertEquals(
            DiagnosticStatus.CRITICAL,
            DeviceHealthEvaluator.evaluate(battery(45.0), null, null).temperatureStatus,
        )
    }

    @Test
    fun storageThresholdsUseAvailableFraction() {
        assertEquals(
            DiagnosticStatus.NORMAL,
            DeviceHealthEvaluator.evaluate(null, null, storage(1_000, 200)).storageStatus,
        )
        assertEquals(
            DiagnosticStatus.WARNING,
            DeviceHealthEvaluator.evaluate(null, null, storage(1_000, 100)).storageStatus,
        )
        assertEquals(
            DiagnosticStatus.CRITICAL,
            DeviceHealthEvaluator.evaluate(null, null, storage(1_000, 40)).storageStatus,
        )
    }

    @Test
    fun criticalComponentWinsOverallStatus() {
        val assessment = DeviceHealthEvaluator.evaluate(
            battery(46.0),
            null,
            storage(1_000, 40),
        )
        assertEquals(DiagnosticStatus.CRITICAL, assessment.overallStatus)
        assertTrue(assessment.findings.any { it.contains("critically high") })
        assertTrue(assessment.findings.any { it.contains("critically low") })
    }

    private fun battery(temperatureCelsius: Double): BatteryInfo = BatteryInfo(
        percentage = 50,
        temperatureCelsius = temperatureCelsius,
        status = BatteryStatus.DISCHARGING,
        chargingSource = ChargingSource.NONE,
        health = BatteryHealth.GOOD,
        voltageMillivolts = 4_000,
        currentMicroAmps = -200_000,
        chargeCounterMicroAmpHours = 2_000_000,
        energyCounterNanoWattHours = null,
    )

    private fun storage(total: Long, available: Long): StorageInfo = StorageInfo(
        internal = VolumeSpace(totalBytes = total, availableBytes = available),
        externalVolumes = emptyList(),
    )
}
