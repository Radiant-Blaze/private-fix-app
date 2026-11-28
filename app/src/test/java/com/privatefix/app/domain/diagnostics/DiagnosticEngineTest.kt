package com.privatefix.app.domain.diagnostics

import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticEngineTest {

    private val engine = DiagnosticEngine()

    @Test
    fun missingMeasurementsAreUnknownNotHealthy() {
        val checks = engine.evaluate(snapshot(battery = null))
        val charge = checks.first { it.id == "battery.level" }
        val temperature = checks.first { it.id == "battery.temperature" }
        assertEquals(CheckStatus.UNKNOWN, charge.status)
        assertEquals(CheckStatus.UNKNOWN, temperature.status)
        assertTrue(checks.isNotEmpty())
    }

    @Test
    fun highBatteryTemperatureProducesCriticalCheck() {
        val checks = engine.evaluate(snapshot(battery = battery(46.0)))
        val temperature = checks.first { it.id == "battery.temperature" }
        assertEquals(CheckStatus.CRITICAL, temperature.status)
        assertEquals(CheckSeverity.CRITICAL, temperature.severity)
        assertTrue(temperature.recommendation?.isNotBlank() == true)
    }

    @Test
    fun configuredTemperatureThresholdChangesAdvisoryResult() {
        val configuredEngine = DiagnosticEngine(
            DiagnosticThresholds(batteryTemperatureWarningC = 38),
        )
        val check = configuredEngine.evaluate(snapshot(battery = battery(39.0)))
            .first { it.id == "battery.temperature" }

        assertEquals(CheckStatus.WARNING, check.status)
        assertTrue(check.expected?.contains("38 °C warning") == true)
    }

    @Test
    fun diagnosticThresholdsKeepDocumentedDefaultsAndAcceptBoundaries() {
        assertEquals(40, DiagnosticThresholds().batteryTemperatureWarningC)
        assertEquals(45, DiagnosticThresholds().batteryTemperatureCriticalC)
        assertEquals(15, DiagnosticThresholds().storageWarningPercentFree)
        assertEquals(5, DiagnosticThresholds().storageCriticalPercentFree)
        assertEquals(365, DiagnosticThresholds().securityPatchWarningDays)
        assertEquals(30, DiagnosticThresholds(30, 31, 5, 1, 90).batteryTemperatureWarningC)
        assertEquals(65, DiagnosticThresholds(55, 65, 50, 49, 730).batteryTemperatureCriticalC)
    }

    @Test
    fun diagnosticThresholdsRejectCriticalAtOrAboveWarning() {
        assertInvalidThresholds { DiagnosticThresholds(batteryTemperatureWarningC = 40, batteryTemperatureCriticalC = 40) }
        assertInvalidThresholds { DiagnosticThresholds(storageWarningPercentFree = 15, storageCriticalPercentFree = 15) }
    }

    @Test
    fun diagnosticThresholdsRejectOutOfRangeValues() {
        assertInvalidThresholds { DiagnosticThresholds(batteryTemperatureWarningC = 29) }
        assertInvalidThresholds { DiagnosticThresholds(batteryTemperatureCriticalC = 66) }
        assertInvalidThresholds { DiagnosticThresholds(storageWarningPercentFree = 51) }
        assertInvalidThresholds { DiagnosticThresholds(storageCriticalPercentFree = 0) }
        assertInvalidThresholds { DiagnosticThresholds(securityPatchWarningDays = 731) }
    }

    private fun assertInvalidThresholds(create: () -> DiagnosticThresholds) {
        try {
            create()
            throw AssertionError("Expected invalid thresholds to be rejected")
        } catch (_: IllegalArgumentException) {
            // Constructor validation is the invariant boundary used by persisted/UI settings.
        }
    }

    private fun snapshot(battery: BatteryInfo?) = AuditSnapshot(
        collectedAtMillis = 1_700_000_000_000,
        battery = battery,
        thermal = null,
        storage = null,
        device = null,
        security = null,
        network = null,
        apps = emptyList(),
        sensors = emptyList(),
        deviceMonitor = null,
        media = null,
        sdCardTests = emptyList(),
    )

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
}
