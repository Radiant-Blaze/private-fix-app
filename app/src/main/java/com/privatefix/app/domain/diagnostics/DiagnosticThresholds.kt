package com.privatefix.app.domain.diagnostics

/**
 * User-adjustable advisory thresholds; these are not Android health guarantees.
 * Each value maps to one diagnostic check, so a reset can be explained per check.
 */
data class DiagnosticThresholds(
    val batteryTemperatureWarningC: Int = 40,
    val batteryTemperatureCriticalC: Int = 45,
    val storageWarningPercentFree: Int = 15,
    val storageCriticalPercentFree: Int = 5,
    val securityPatchWarningDays: Int = 365,
) {
    init {
        require(batteryTemperatureWarningC in 30..55)
        require(batteryTemperatureCriticalC in (batteryTemperatureWarningC + 1)..65)
        require(storageWarningPercentFree in 5..50)
        require(storageCriticalPercentFree in 1 until storageWarningPercentFree)
        require(securityPatchWarningDays in 90..730)
    }

    val isDefault: Boolean
        get() = this == DEFAULT

    companion object {
        const val DEFAULT_BATTERY_TEMPERATURE_WARNING_C = 40
        const val DEFAULT_BATTERY_TEMPERATURE_CRITICAL_C = 45
        const val DEFAULT_STORAGE_WARNING_PERCENT_FREE = 15
        const val DEFAULT_STORAGE_CRITICAL_PERCENT_FREE = 5
        const val DEFAULT_SECURITY_PATCH_WARNING_DAYS = 365

        /** Canonical defaults used by the reset controls and by the check explanations. */
        val DEFAULT = DiagnosticThresholds(
            batteryTemperatureWarningC = DEFAULT_BATTERY_TEMPERATURE_WARNING_C,
            batteryTemperatureCriticalC = DEFAULT_BATTERY_TEMPERATURE_CRITICAL_C,
            storageWarningPercentFree = DEFAULT_STORAGE_WARNING_PERCENT_FREE,
            storageCriticalPercentFree = DEFAULT_STORAGE_CRITICAL_PERCENT_FREE,
            securityPatchWarningDays = DEFAULT_SECURITY_PATCH_WARNING_DAYS,
        )
    }
}
