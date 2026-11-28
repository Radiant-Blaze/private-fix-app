package com.privatefix.app.core.utils

import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {

    @Test
    fun exportsHeaderSessionAndCapacityRows() {
        val session = ChargingSessionEntity(
            id = 1,
            startedAtMillis = 1_700_000_000_000,
            endedAtMillis = 1_700_003_600_000,
            startPercentage = 20,
            endPercentage = 80,
            durationMillis = 3_600_000,
            source = "AC",
            averageCurrentMicroAmps = 500_000,
            minVoltageMillivolts = 4_000,
            maxVoltageMillivolts = 4_200,
            averageVoltageMillivolts = 4_100,
            minTemperatureCelsius = 30f,
            maxTemperatureCelsius = 35f,
            averagePowerWatts = 2f,
            peakPowerWatts = 2.5f,
            observedOnly = true,
        )
        val capacity = BatteryCapacitySampleEntity(
            timestampMillis = 1_700_003_600_000,
            percentage = 80,
            chargeCounterMicroAmpHours = 3_200_000,
            estimatedFullCapacityMah = 4_000f,
            method = "test",
        )

        val csv = CsvExporter.batteryHistory(listOf(session), listOf(capacity))

        assertTrue(csv.startsWith("type,start,end,start_percent"))
        assertTrue(csv.contains("session,"))
        assertTrue(csv.contains("capacity,"))
        assertTrue(csv.contains("observed_only"))
        assertTrue(csv.contains(",AC,"))
        assertTrue(csv.contains("4000.0"))
    }

    @Test
    fun emptyHistoryStillHasHeader() {
        val csv = CsvExporter.batteryHistory(emptyList(), emptyList())
        assertTrue(csv.startsWith("type,start,end,start_percent"))
    }
}
