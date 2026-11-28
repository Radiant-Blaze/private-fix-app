package com.privatefix.app.core.notifications

/**
 * Emits only when the battery crosses the warning threshold from below.
 * It stays latched until the battery cools below the reset threshold, which
 * avoids repeat notifications for one unchanged hot condition.
 */
class BatteryTemperatureAlertGate(
    private val warningCelsius: Double = 40.0,
    private val resetCelsius: Double = 38.0,
) {
    private var active = false

    fun shouldNotify(temperatureCelsius: Double?): Boolean {
        if (temperatureCelsius == null) return false
        if (temperatureCelsius < resetCelsius) {
            active = false
            return false
        }
        if (temperatureCelsius >= warningCelsius && !active) {
            active = true
            return true
        }
        return false
    }
}
