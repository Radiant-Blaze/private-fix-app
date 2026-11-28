package com.privatefix.app.ui

import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.ThermalLevel
import com.privatefix.app.data.models.ThemeMode

fun DiagnosticStatus.label(): String = when (this) {
    DiagnosticStatus.NORMAL -> "Normal"
    DiagnosticStatus.WARNING -> "Warning"
    DiagnosticStatus.CRITICAL -> "Critical"
    DiagnosticStatus.NOT_AVAILABLE -> "Not available"
}

fun DiagnosticStatus.description(): String = when (this) {
    DiagnosticStatus.NORMAL -> "All measured signals are within advisory thresholds."
    DiagnosticStatus.WARNING -> "One or more measured signals need attention."
    DiagnosticStatus.CRITICAL -> "A measured signal is critical. Review the findings below."
    DiagnosticStatus.NOT_AVAILABLE -> "Waiting for the first measurement."
}

fun BatteryStatus.label(): String = when (this) {
    BatteryStatus.CHARGING -> "Charging"
    BatteryStatus.DISCHARGING -> "Discharging"
    BatteryStatus.FULL -> "Full"
    BatteryStatus.NOT_CHARGING -> "Not charging"
    BatteryStatus.UNKNOWN -> "Unknown"
}

fun ChargingSource.label(): String = when (this) {
    ChargingSource.NONE -> "Not connected"
    ChargingSource.AC -> "AC charger"
    ChargingSource.USB -> "USB"
    ChargingSource.WIRELESS -> "Wireless"
    ChargingSource.OTHER -> "Other source"
    ChargingSource.UNKNOWN -> "Unknown"
}

fun BatteryHealth.label(): String = when (this) {
    BatteryHealth.GOOD -> "Good"
    BatteryHealth.OVERHEATING -> "Overheating"
    BatteryHealth.DEAD -> "Dead"
    BatteryHealth.OVER_VOLTAGE -> "Over voltage"
    BatteryHealth.COLD -> "Cold"
    BatteryHealth.FAILURE -> "Failure"
    BatteryHealth.UNKNOWN -> "Unknown"
}

fun ThermalLevel.label(): String = when (this) {
    ThermalLevel.NORMAL -> "Normal"
    ThermalLevel.MODERATE -> "Moderate"
    ThermalLevel.ELEVATED -> "Elevated"
    ThermalLevel.SEVERE -> "Severe"
    ThermalLevel.CRITICAL -> "Critical"
    ThermalLevel.UNKNOWN -> "Unknown"
}

fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "System default"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}
