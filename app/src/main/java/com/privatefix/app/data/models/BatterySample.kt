package com.privatefix.app.data.models

import kotlin.math.abs

/**
 * One reading of the public battery interface. Power is derived, not metered:
 * P (W) = |I (µA)| / 1,000,000 × V (mV) / 1000.
 */
data class BatterySample(
    val timestampMillis: Long,
    val percentage: Int?,
    val currentMicroAmps: Int?,
    val voltageMillivolts: Int?,
    val temperatureCelsius: Float?,
    val powerWatts: Double?,
)

fun batteryPowerWatts(currentMicroAmps: Int?, voltageMillivolts: Int?): Double? {
    if (currentMicroAmps == null || voltageMillivolts == null) return null
    if (currentMicroAmps == 0 || voltageMillivolts <= 0) return null
    return abs(currentMicroAmps) / 1_000_000.0 * (voltageMillivolts / 1000.0)
}

/**
 * Charge is positive, discharge is negative. Battery current sign is not reliable
 * across OEMs (this device reports negative current while charging), so the
 * ACTION_BATTERY_CHANGED status decides the sign.
 */
fun signedBatteryPowerWatts(
    currentMicroAmps: Int?,
    voltageMillivolts: Int?,
    status: BatteryStatus,
): Double? {
    val magnitude = batteryPowerWatts(currentMicroAmps, voltageMillivolts) ?: return null
    return when (status) {
        BatteryStatus.DISCHARGING, BatteryStatus.NOT_CHARGING -> -magnitude
        BatteryStatus.CHARGING, BatteryStatus.FULL -> magnitude
        BatteryStatus.UNKNOWN -> magnitude
    }
}
