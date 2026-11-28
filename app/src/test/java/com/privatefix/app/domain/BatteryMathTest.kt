package com.privatefix.app.domain

import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.batteryPowerWatts
import com.privatefix.app.data.models.signedBatteryPowerWatts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryMathTest {

    @Test
    fun powerUsesCurrentMagnitudeAndVoltage() {
        assertEquals(1.0, batteryPowerWatts(-500_000, 2_000)!!, 1e-6)
        assertEquals(2.0, batteryPowerWatts(500_000, 4_000)!!, 1e-6)
        assertEquals(0.5, batteryPowerWatts(100_000, 5_000)!!, 1e-6)
    }

    @Test
    fun signedPowerIsPositiveWhileChargingAndNegativeWhileDischarging() {
        assertEquals(2.0, signedBatteryPowerWatts(-500_000, 4_000, BatteryStatus.CHARGING)!!, 1e-6)
        assertEquals(-2.0, signedBatteryPowerWatts(500_000, 4_000, BatteryStatus.DISCHARGING)!!, 1e-6)
        assertEquals(-2.0, signedBatteryPowerWatts(500_000, 4_000, BatteryStatus.NOT_CHARGING)!!, 1e-6)
        assertEquals(2.0, signedBatteryPowerWatts(500_000, 4_000, BatteryStatus.FULL)!!, 1e-6)
        assertNull(signedBatteryPowerWatts(null, 4_000, BatteryStatus.CHARGING))
    }

    @Test
    fun powerIsUnavailableWhenInputIsMissingOrImplausible() {
        assertNull(batteryPowerWatts(null, 4_000))
        assertNull(batteryPowerWatts(500_000, null))
        assertNull(batteryPowerWatts(0, 4_000))
        assertNull(batteryPowerWatts(500_000, 0))
        assertNull(batteryPowerWatts(500_000, -1))
    }

    @Test
    fun capacityEstimateUsesChargeCounterAndPercentage() {
        assertEquals(4_000f, estimateFullChargeCapacityMah(battery(50, 2_000_000))!!, 0.01f)
        assertEquals(1_000f, estimateFullChargeCapacityMah(battery(100, 1_000_000))!!, 0.01f)
    }

    @Test
    fun capacityEstimateRejectsImplausibleInputs() {
        assertNull(estimateFullChargeCapacityMah(null))
        assertNull(estimateFullChargeCapacityMah(battery(4, 2_000_000)))
        assertNull(estimateFullChargeCapacityMah(battery(0, 2_000_000)))
        assertNull(estimateFullChargeCapacityMah(battery(50, 0)))
        assertNull(estimateFullChargeCapacityMah(battery(50, -1)))
        assertNull(estimateFullChargeCapacityMah(battery(100, 31_000_000)))
    }

    @Test
    fun chargeWindowRequiresAtLeastTwentyPoints() {
        assertFalse(hasUsableChargeWindow(null, 80))
        assertFalse(hasUsableChargeWindow(20, null))
        assertFalse(hasUsableChargeWindow(20, 39))
        assertTrue(hasUsableChargeWindow(20, 40))
        assertTrue(hasUsableChargeWindow(5, 80))
        assertFalse(hasUsableChargeWindow(80, 20))
    }

    private fun battery(percentage: Int?, counter: Long?): BatteryInfo = BatteryInfo(
        percentage = percentage,
        temperatureCelsius = 30.0,
        status = BatteryStatus.DISCHARGING,
        chargingSource = ChargingSource.NONE,
        health = BatteryHealth.GOOD,
        voltageMillivolts = 4_000,
        currentMicroAmps = -200_000,
        chargeCounterMicroAmpHours = counter,
        energyCounterNanoWattHours = null,
    )
}
