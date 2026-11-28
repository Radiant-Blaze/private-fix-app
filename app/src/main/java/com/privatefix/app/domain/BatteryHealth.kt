package com.privatefix.app.domain

import com.privatefix.app.data.models.BatteryCapacityLevel
import com.privatefix.app.data.models.BatteryCapabilities
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryOemProfile
import com.privatefix.app.data.models.BatterySignalAvailability
import java.util.Locale

/**
 * Rough full-charge capacity estimate from the coulomb counter. This is not the
 * design capacity and is only offered when the counter and level are plausible.
 */
fun estimateFullChargeCapacityMah(battery: BatteryInfo?): Float? {
    val counterMicroAmpHours = battery?.chargeCounterMicroAmpHours ?: return null
    val percentage = battery.percentage ?: return null
    if (percentage !in 5..100 || counterMicroAmpHours <= 0L) return null

    val capacityMah = (counterMicroAmpHours / 1000f) / (percentage / 100f)
    return capacityMah.takeIf { it in 500f..30_000f }
}

/**
 * Short charging windows are too noisy for a capacity estimate. Require at least
 * 20 percentage points of observed charge before recording a session sample.
 * This is the recording floor only: surfacing a health-like number additionally needs
 * multiple [HEALTH_SESSION_MIN_CHARGE_SPAN] sessions and MEDIUM confidence.
 */
fun hasUsableChargeWindow(startPercentage: Int?, endPercentage: Int?): Boolean {
    if (startPercentage == null || endPercentage == null) return false
    return endPercentage - startPercentage >= 20
}

/** `BatteryManager.EXTRA_CYCLE_COUNT` was added in API 34. */
const val CYCLE_COUNT_MIN_API = 34

/** `BatteryManager.EXTRA_CAPACITY_LEVEL` was added in API 36. */
const val CAPACITY_LEVEL_MIN_API = 36

/**
 * Normalises `Build.MANUFACTURER` into the families used by the fallback matrix.
 * Matching is case-insensitive and whitespace-trimmed because OEMs are inconsistent
 * (`samsung`, `Samsung`, `Redmi`, `realme`, `OnePlus`).
 */
fun batteryOemProfile(manufacturer: String?): BatteryOemProfile = when (
    manufacturer?.trim()?.lowercase(Locale.ROOT)
) {
    "google" -> BatteryOemProfile.AOSP_REFERENCE
    "samsung" -> BatteryOemProfile.SAMSUNG
    "xiaomi", "redmi", "poco" -> BatteryOemProfile.XIAOMI
    "realme", "oppo", "oneplus" -> BatteryOemProfile.COLOROS
    else -> BatteryOemProfile.OTHER
}

/**
 * Cycle count from the platform extra. Zero is a valid count for a new battery; negative
 * values are sentinels/absent and must not be displayed.
 */
fun usableCycleCount(raw: Int?): Int? = raw?.takeIf { it >= 0 }

/**
 * Maps the raw `BatteryManager.BATTERY_CAPACITY_LEVEL_*` value. The documented values are
 * CRITICAL=1, LOW=2, NORMAL=3, HIGH=4, FULL=5; -1 (unsupported), 0 (unknown), and any
 * future value are treated as unavailable rather than guessed.
 */
fun capacityLevelFromRaw(raw: Int?): BatteryCapacityLevel? = when (raw) {
    1 -> BatteryCapacityLevel.CRITICAL
    2 -> BatteryCapacityLevel.LOW
    3 -> BatteryCapacityLevel.NORMAL
    4 -> BatteryCapacityLevel.HIGH
    5 -> BatteryCapacityLevel.FULL
    else -> null
}

/** API guard for reading the cycle-count extra. */
fun shouldReadCycleCount(sdkInt: Int): Boolean = sdkInt >= CYCLE_COUNT_MIN_API

/** API guard for reading the capacity-level extra. */
fun shouldReadCapacityLevel(sdkInt: Int): Boolean = sdkInt >= CAPACITY_LEVEL_MIN_API

/**
 * API/OEM fallback matrix for optional battery-health signals.
 *
 * API branch: the signal's public extra must exist for the running platform.
 * OEM branch: when a value is supplied, Google/AOSP is treated as the reference
 * implementation and every other manufacturer is labelled "OEM reported", because the
 * platform exposes a vendor-provided value without guaranteeing accuracy or presence.
 * Design capacity has no public API on any OEM and is always [BatterySignalAvailability.NOT_PUBLIC].
 */
fun batteryCapabilities(
    sdkInt: Int,
    manufacturer: String?,
    cycleCount: Int?,
    capacityLevel: BatteryCapacityLevel?,
): BatteryCapabilities {
    val oem = batteryOemProfile(manufacturer)
    return BatteryCapabilities(
        oemProfile = oem,
        sdkInt = sdkInt,
        cycleCount = vendorExtraAvailability(
            sdkInt = sdkInt,
            minimumApi = CYCLE_COUNT_MIN_API,
            oemProfile = oem,
            valuePresent = cycleCount != null,
        ),
        capacityLevel = vendorExtraAvailability(
            sdkInt = sdkInt,
            minimumApi = CAPACITY_LEVEL_MIN_API,
            oemProfile = oem,
            valuePresent = capacityLevel != null,
        ),
        designCapacity = BatterySignalAvailability.NOT_PUBLIC,
    )
}

private fun vendorExtraAvailability(
    sdkInt: Int,
    minimumApi: Int,
    oemProfile: BatteryOemProfile,
    valuePresent: Boolean,
): BatterySignalAvailability = when {
    sdkInt < minimumApi -> BatterySignalAvailability.API_UNAVAILABLE
    !valuePresent -> BatterySignalAvailability.OEM_UNSUPPORTED
    else -> when (oemProfile) {
        BatteryOemProfile.AOSP_REFERENCE -> BatterySignalAvailability.AVAILABLE
        BatteryOemProfile.SAMSUNG,
        BatteryOemProfile.XIAOMI,
        BatteryOemProfile.COLOROS,
        BatteryOemProfile.OTHER,
        -> BatterySignalAvailability.AVAILABLE_OEM_REPORTED
    }
}

/**
 * Source label for a signal that may be shown. A vendor-supplied value is explicitly
 * labelled "OEM reported"; the Google/AOSP reference implementation is "Platform
 * reported". Unavailable signals have no label because they must not be displayed.
 */
fun batterySignalReportLabel(availability: BatterySignalAvailability): String? = when (availability) {
    BatterySignalAvailability.AVAILABLE -> "Platform reported"
    BatterySignalAvailability.AVAILABLE_OEM_REPORTED -> "OEM reported"
    else -> null
}

/** User-facing name for an Android 16 system capacity bucket. */
fun BatteryCapacityLevel.reportLabel(): String = when (this) {
    BatteryCapacityLevel.CRITICAL -> "Critical"
    BatteryCapacityLevel.LOW -> "Low"
    BatteryCapacityLevel.NORMAL -> "Normal"
    BatteryCapacityLevel.HIGH -> "High"
    BatteryCapacityLevel.FULL -> "Full"
}

/** One optional battery signal that this device actually reported. */
data class ReportedBatterySignal(
    val label: String,
    val value: String,
    val sourceLabel: String,
)

/**
 * Optional health signals that may be surfaced. A signal is included only when the
 * snapshot carries a value and [BatteryCapabilities] marks it available, so absent
 * extras never become a zero. Design capacity is never included: Android publishes no
 * public API for it on any device or OEM.
 */
fun reportedBatterySignals(battery: BatteryInfo?): List<ReportedBatterySignal> {
    if (battery == null) return emptyList()
    val signals = ArrayList<ReportedBatterySignal>(2)
    battery.cycleCount?.let { count ->
        batterySignalReportLabel(battery.capabilities.cycleCount)?.let { source ->
            signals += ReportedBatterySignal(
                label = "Cycle count",
                value = count.toString(),
                sourceLabel = source,
            )
        }
    }
    battery.capacityLevel?.let { level ->
        batterySignalReportLabel(battery.capabilities.capacityLevel)?.let { source ->
            signals += ReportedBatterySignal(
                label = "Capacity level",
                value = level.reportLabel(),
                sourceLabel = source,
            )
        }
    }
    return signals
}
