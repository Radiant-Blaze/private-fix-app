package com.privatefix.app.data.models

/**
 * PowerManager's thermal status is a platform throttling state, not a temperature.
 * It is deliberately kept separate from the battery temperature.
 */
data class ThermalInfo(
    val level: ThermalLevel,
    val severity: DiagnosticStatus,
    val isSupported: Boolean,
    val platformStatusCode: Int?,
) {
    companion object {
        val Unsupported = ThermalInfo(
            level = ThermalLevel.UNKNOWN,
            severity = DiagnosticStatus.NOT_AVAILABLE,
            isSupported = false,
            platformStatusCode = null,
        )
    }
}

enum class ThermalLevel {
    NORMAL,
    MODERATE,
    ELEVATED,
    SEVERE,
    CRITICAL,
    UNKNOWN,
}
