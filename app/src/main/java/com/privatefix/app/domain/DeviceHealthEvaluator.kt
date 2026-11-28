package com.privatefix.app.domain

import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.models.ThermalInfo
import com.privatefix.app.data.models.ThermalLevel
import com.privatefix.app.core.utils.formatTemperature
import kotlin.math.roundToInt

/**
 * Conservative, advisory thresholds. They are not Android health guarantees and
 * they do not estimate capacity, charging power or discharge power.
 */
object DeviceHealthEvaluator {

    const val BATTERY_TEMPERATURE_WARNING_C = 40.0
    const val BATTERY_TEMPERATURE_CRITICAL_C = 45.0
    const val STORAGE_WARNING_FRACTION = 0.15f
    const val STORAGE_CRITICAL_FRACTION = 0.05f

    fun evaluate(
        battery: BatteryInfo?,
        thermal: ThermalInfo?,
        storage: StorageInfo?,
    ): DeviceAssessment {
        val findings = mutableListOf<String>()

        val batteryStatus = batteryStatus(battery)
        if (battery?.temperatureCelsius != null) {
            when (batteryStatus) {
                DiagnosticStatus.CRITICAL -> findings +=
                    "Battery temperature is critically high (${formatTemperature(battery.temperatureCelsius)}). Stop demanding use and let the device cool."

                DiagnosticStatus.WARNING -> findings +=
                    "Battery temperature is elevated (${formatTemperature(battery.temperatureCelsius)}). Keep the device ventilated."

                else -> Unit
            }
        }

        val thermalStatus = thermal?.severity ?: DiagnosticStatus.NOT_AVAILABLE
        when (thermal?.level) {
            ThermalLevel.ELEVATED -> findings +=
                "The platform reports elevated thermal throttling (advisory)."

            ThermalLevel.SEVERE -> findings +=
                "The platform reports severe thermal throttling. Close demanding apps and let the device cool."

            ThermalLevel.CRITICAL -> findings +=
                "The platform reports a critical thermal state. Stop demanding use and let the device cool."

            else -> Unit
        }

        val storageStatus = storageStatus(storage)
        val internal = storage?.internal
        if (internal != null && internal.totalBytes > 0L) {
            val freePercent = (internal.availableFraction * 100).roundToInt()
            when (storageStatus) {
                DiagnosticStatus.CRITICAL -> findings +=
                    "Internal storage is critically low ($freePercent% free). Free space before installing or downloading more."

                DiagnosticStatus.WARNING -> findings +=
                    "Internal storage is low ($freePercent% free)."

                else -> Unit
            }
        }

        return DeviceAssessment(
            overallStatus = worstOf(batteryStatus, thermalStatus, storageStatus),
            batteryStatus = batteryStatus,
            temperatureStatus = temperatureStatus(battery),
            storageStatus = storageStatus,
            findings = findings,
        )
    }

    private fun temperatureStatus(battery: BatteryInfo?): DiagnosticStatus {
        val temperature = battery?.temperatureCelsius ?: return DiagnosticStatus.NOT_AVAILABLE
        return when {
            temperature >= BATTERY_TEMPERATURE_CRITICAL_C -> DiagnosticStatus.CRITICAL
            temperature >= BATTERY_TEMPERATURE_WARNING_C -> DiagnosticStatus.WARNING
            else -> DiagnosticStatus.NORMAL
        }
    }

    private fun batteryStatus(battery: BatteryInfo?): DiagnosticStatus {
        if (battery == null || !battery.hasReading) {
            return DiagnosticStatus.NOT_AVAILABLE
        }
        val temperature = battery.temperatureCelsius
        return when {
            temperature != null && temperature >= BATTERY_TEMPERATURE_CRITICAL_C ->
                DiagnosticStatus.CRITICAL

            temperature != null && temperature >= BATTERY_TEMPERATURE_WARNING_C ->
                DiagnosticStatus.WARNING

            else -> DiagnosticStatus.NORMAL
        }
    }

    private fun storageStatus(storage: StorageInfo?): DiagnosticStatus {
        val internal = storage?.internal ?: return DiagnosticStatus.NOT_AVAILABLE
        if (internal.totalBytes <= 0L) return DiagnosticStatus.NOT_AVAILABLE
        return when {
            internal.availableFraction < STORAGE_CRITICAL_FRACTION -> DiagnosticStatus.CRITICAL
            internal.availableFraction < STORAGE_WARNING_FRACTION -> DiagnosticStatus.WARNING
            else -> DiagnosticStatus.NORMAL
        }
    }

    private fun worstOf(vararg statuses: DiagnosticStatus): DiagnosticStatus {
        var worst = DiagnosticStatus.NOT_AVAILABLE
        statuses.forEach { status ->
            if (rank(status) > rank(worst)) {
                worst = status
            }
        }
        return worst
    }

    private fun rank(status: DiagnosticStatus): Int = when (status) {
        DiagnosticStatus.NOT_AVAILABLE -> -1
        DiagnosticStatus.NORMAL -> 0
        DiagnosticStatus.WARNING -> 1
        DiagnosticStatus.CRITICAL -> 2
    }
}

data class DeviceAssessment(
    val overallStatus: DiagnosticStatus,
    val batteryStatus: DiagnosticStatus,
    val temperatureStatus: DiagnosticStatus,
    val storageStatus: DiagnosticStatus,
    val findings: List<String>,
)
