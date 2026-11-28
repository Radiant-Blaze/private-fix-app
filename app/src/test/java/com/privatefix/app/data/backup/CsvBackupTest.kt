package com.privatefix.app.data.backup

import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvBackupTest {

    private val sample = BatterySampleEntity(
        timestampMillis = 1_700_000_000_000L,
        percentage = 80,
        currentMicroAmps = 276_000,
        voltageMillivolts = 4161,
        temperatureCelsius = 41.9f,
        powerWatts = 1.148436,
    )

    private val session = ChargingSessionEntity(
        startedAtMillis = 1_700_000_100_000L,
        endedAtMillis = 1_700_003_700_000L,
        startPercentage = 70,
        endPercentage = 85,
        durationMillis = 3_600_000L,
        source = "USB",
        averageCurrentMicroAmps = 400_000,
        minVoltageMillivolts = 4100,
        maxVoltageMillivolts = 4200,
        averageVoltageMillivolts = 4150,
        minTemperatureCelsius = 38.0f,
        maxTemperatureCelsius = 42.0f,
        averagePowerWatts = 1.6f,
        peakPowerWatts = 1.8f,
        observedOnly = false,
    )

    private val capacity = BatteryCapacitySampleEntity(
        timestampMillis = 1_700_004_000_000L,
        percentage = 90,
        chargeCounterMicroAmpHours = 4_000_000L,
        estimatedFullCapacityMah = 4444f,
        method = "charge_counter_at_session_end",
    )

    @Test
    fun roundTripPreservesAllRows() {
        val original = BackupBundle(listOf(sample), listOf(session), listOf(capacity))
        val (decoded, skipped) = CsvBackup.decode(CsvBackup.encode(original))

        assertEquals(0, skipped)
        assertEquals(original, decoded)
    }

    @Test
    fun malformedRowsAreSkippedNotFatal() {
        val text = buildString {
            appendLine(CsvBackup.HEADER)
            appendLine("garbage")
            appendLine("2,sample,1,2,3") // unsupported version
            appendLine(CsvBackup.encode(BackupBundle(listOf(sample), emptyList(), emptyList())).lines()[1])
            appendLine("1,sample,0,,,,,") // invalid timestamp
        }
        val (decoded, skipped) = CsvBackup.decode(text)

        assertEquals(1, decoded.samples.size)
        assertEquals(3, skipped)
    }

    @Test
    fun roundTripPreservesSettings() {
        val original = BackupBundle(
            samples = emptyList(),
            sessions = emptyList(),
            capacities = emptyList(),
            settings = mapOf(
                "theme_mode" to "DARK",
                "notifications_enabled" to "true",
                "auto_audit_interval" to "DAILY",
            ),
        )
        val (decoded, skipped) = CsvBackup.decode(CsvBackup.encode(original))

        assertEquals(0, skipped)
        assertEquals(original.settings, decoded.settings)
        assertTrue(!decoded.isEmpty)
    }

    @Test
    fun formulaLikeSourceIsNeutralized() {
        val hostile = session.copy(source = "=HYPERLINK(\"http://x\",\"x\")")
        val (decoded, skipped) = CsvBackup.decode(
            CsvBackup.encode(
                BackupBundle(
                    samples = emptyList(),
                    sessions = listOf(hostile),
                    capacities = emptyList(),
                ),
            ),
        )

        assertEquals(0, skipped)
        assertTrue(decoded.sessions.single().source.startsWith("'="))
    }

    @Test
    fun roundTripPreservesReportsAndMaintenanceActions() {
        val report = DiagnosticReportEntity(
            id = 0,
            createdAtMillis = 1_700_010_000_000L,
            title = "Audit, \"quoted\"",
            overallStatus = "WARNING",
            reportJson = "{\"checks\":[\"a,b\"]}",
            reportText = "line1\nline2",
        )
        val action = MaintenanceActionEntity(
            id = 0,
            performedAtMillis = 1_700_020_000_000L,
            actionId = "storage.scan",
            title = "Scan storage",
            detail = "detail, with comma",
            result = "completed",
        )
        val original = BackupBundle(
            samples = emptyList(),
            sessions = emptyList(),
            capacities = emptyList(),
            reports = listOf(report),
            maintenanceActions = listOf(action),
        )

        val (decoded, skipped) = CsvBackup.decode(CsvBackup.encode(original))

        assertEquals(0, skipped)
        assertEquals(report, decoded.reports.single())
        assertEquals(action, decoded.maintenanceActions.single())
        assertEquals(2, decoded.rowCount)
    }

    @Test
    fun emptyBundleEncodesHeaderOnly() {
        val (decoded, skipped) = CsvBackup.decode(CsvBackup.encode(BackupBundle(emptyList(), emptyList(), emptyList())))

        assertTrue(decoded.isEmpty)
        assertEquals(0, skipped)
    }
}
