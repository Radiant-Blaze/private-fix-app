package com.privatefix.app.domain.batterycoach

import com.privatefix.app.core.thermal.ThermalTransition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThermalCorrelationTest {

    private fun transition(
        status: Int,
        charging: Boolean?,
        temperature: Float?,
        timestamp: Long = 1_000L,
    ) = ThermalTransition(
        timestampMillis = timestamp,
        statusCode = status,
        charging = charging,
        batteryTemperatureCelsius = temperature,
        sessionStartedAtMillis = if (charging == true) 900L else null,
    )

    @Test
    fun emptyTimelineHasNoSummary() {
        assertNull(summarizeThermalCorrelation(emptyList()))
    }

    @Test
    fun countsElevatedTransitionsByChargingState() {
        val transitions = listOf(
            transition(0, charging = false, temperature = 33f),
            transition(2, charging = true, temperature = 41f),
            transition(3, charging = true, temperature = 44f),
            transition(1, charging = null, temperature = null),
            transition(2, charging = null, temperature = 39f),
            transition(4, charging = false, temperature = 46f),
        )

        val summary = requireNotNull(summarizeThermalCorrelation(transitions))

        assertEquals(6, summary.transitionCount)
        assertEquals(4, summary.elevatedCount)
        assertEquals(2, summary.elevatedWhileCharging)
        assertEquals(1, summary.elevatedWithUnknownChargingState)
        assertEquals(3, summary.elevatedWithKnownChargingState)
        assertEquals(46f, summary.highestBatteryTemperatureCelsius ?: Float.NaN, 0.0f)
        assertEquals(
            42.5f,
            summary.averageBatteryTemperatureWhileChargingCelsius ?: Float.NaN,
            0.0f,
        )
    }

    @Test
    fun allNormalTransitionsReportZeroElevated() {
        val summary = requireNotNull(
            summarizeThermalCorrelation(listOf(transition(0, charging = true, temperature = 35f))),
        )
        assertEquals(0, summary.elevatedCount)
        assertEquals(0, summary.elevatedWhileCharging)
        assertEquals(0, summary.elevatedWithUnknownChargingState)
        assertEquals(0, summary.elevatedWithKnownChargingState)
    }
}
