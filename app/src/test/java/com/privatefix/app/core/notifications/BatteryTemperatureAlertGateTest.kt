package com.privatefix.app.core.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryTemperatureAlertGateTest {

    @Test
    fun warnsOnlyOnCrossingTheWarningThreshold() {
        val gate = BatteryTemperatureAlertGate()
        assertFalse(gate.shouldNotify(39.0))
        assertTrue(gate.shouldNotify(40.0))
        assertFalse(gate.shouldNotify(41.0))
        assertFalse(gate.shouldNotify(39.9))
    }

    @Test
    fun resetsOnlyAfterCoolingBelowResetThreshold() {
        val gate = BatteryTemperatureAlertGate()
        assertTrue(gate.shouldNotify(40.0))
        assertFalse(gate.shouldNotify(38.1))
        assertFalse(gate.shouldNotify(39.0))
        assertFalse(gate.shouldNotify(40.1))
        assertFalse(gate.shouldNotify(37.9))
        assertTrue(gate.shouldNotify(40.1))
    }

    @Test
    fun latchSurvivesTheExactResetBoundaryAndRearmsOnlyStrictlyBelow() {
        val gate = BatteryTemperatureAlertGate()
        assertTrue(gate.shouldNotify(40.0))
        assertFalse(gate.shouldNotify(40.0))
        // 38.0 is the reset threshold: it must not clear the latch on its own.
        assertFalse(gate.shouldNotify(38.0))
        assertFalse(gate.shouldNotify(40.0))
        assertFalse(gate.shouldNotify(37.99))
        assertTrue(gate.shouldNotify(40.0))
    }

    @Test
    fun missingReadingNeverWarns() {
        val gate = BatteryTemperatureAlertGate()
        assertFalse(gate.shouldNotify(null))
    }
}
