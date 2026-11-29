package com.privatefix.app.domain.batterycoach

import com.privatefix.app.core.thermal.ThermalTransition
import com.privatefix.app.core.thermal.ThermalTransitionPolicy

/**
 * Shown next to every thermal correlation. Kept as one constant so the UI cannot
 * accidentally present the counts as a cause.
 */
const val THERMAL_CORRELATION_CAVEAT: String =
    "These are saved observations. A thermal transition during charging is a " +
        "correlation, not proof that charging caused it; battery temperature is the " +
        "battery sensor, never a CPU temperature."

data class ThermalCorrelationSummary(
    val transitionCount: Int,
    val elevatedCount: Int,
    val elevatedWhileCharging: Int,
    val elevatedWithUnknownChargingState: Int,
    val highestBatteryTemperatureCelsius: Float?,
    val averageBatteryTemperatureWhileChargingCelsius: Float?,
) {
    /** Elevated transitions where the monitor knew whether a charger was connected. */
    val elevatedWithKnownChargingState: Int
        get() = elevatedCount - elevatedWithUnknownChargingState
}

/**
 * Descriptive summary of persisted thermal transitions. It answers "how many
 * elevated transitions happened while charging?" and nothing more: no physio-
 * logical inference and no claim about causes.
 */
fun summarizeThermalCorrelation(
    transitions: List<ThermalTransition>,
    elevatedFromStatusCode: Int = ThermalTransitionPolicy.ELEVATED_FROM_STATUS,
): ThermalCorrelationSummary? {
    if (transitions.isEmpty()) return null
    val elevated = transitions.filter { it.statusCode >= elevatedFromStatusCode }
    val chargingTemperatures = transitions
        .filter { it.charging == true }
        .mapNotNull { it.batteryTemperatureCelsius }
    return ThermalCorrelationSummary(
        transitionCount = transitions.size,
        elevatedCount = elevated.size,
        elevatedWhileCharging = elevated.count { it.charging == true },
        elevatedWithUnknownChargingState = elevated.count { it.charging == null },
        highestBatteryTemperatureCelsius = transitions
            .mapNotNull { it.batteryTemperatureCelsius }
            .maxOrNull(),
        averageBatteryTemperatureWhileChargingCelsius = chargingTemperatures
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.toFloat(),
    )
}
