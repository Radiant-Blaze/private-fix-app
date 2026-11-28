package com.privatefix.app.data.models

/**
 * Snapshot of the values Android publishes in ACTION_BATTERY_CHANGED.
 *
 * Null means "not reported"; it never means zero. Health is Android's coarse health
 * code, not a measured capacity or an estimate of remaining battery life.
 */
data class BatteryInfo(
    val percentage: Int?,
    val temperatureCelsius: Double?,
    val status: BatteryStatus,
    val chargingSource: ChargingSource,
    val health: BatteryHealth,
    val voltageMillivolts: Int?,
    val currentMicroAmps: Int?,
    val chargeCounterMicroAmpHours: Long?,
    val energyCounterNanoWattHours: Long?,
    /**
     * Vendor-supplied cycle count from `BatteryManager.EXTRA_CYCLE_COUNT` (API 34+).
     * Null when the platform extra is absent or the capability matrix rejects it;
     * zero is a valid count for a new battery. Never inferred from anything else.
     */
    val cycleCount: Int? = null,
    /** Android 16 system capacity bucket (`EXTRA_CAPACITY_LEVEL`), not design capacity. */
    val capacityLevel: BatteryCapacityLevel? = null,
    /** Which of the optional signals this snapshot could probe on this device. */
    val capabilities: BatteryCapabilities = BatteryCapabilities.Unknown,
) {
    val hasReading: Boolean
        get() = percentage != null ||
            temperatureCelsius != null ||
            voltageMillivolts != null

    companion object {
        val Unavailable = BatteryInfo(
            percentage = null,
            temperatureCelsius = null,
            status = BatteryStatus.UNKNOWN,
            chargingSource = ChargingSource.UNKNOWN,
            health = BatteryHealth.UNKNOWN,
            voltageMillivolts = null,
            currentMicroAmps = null,
            chargeCounterMicroAmpHours = null,
            energyCounterNanoWattHours = null,
            cycleCount = null,
            capacityLevel = null,
            capabilities = BatteryCapabilities.Unknown,
        )
    }
}

enum class BatteryStatus {
    CHARGING,
    DISCHARGING,
    FULL,
    NOT_CHARGING,
    UNKNOWN,
}

enum class ChargingSource {
    NONE,
    AC,
    USB,
    WIRELESS,
    OTHER,
    UNKNOWN,
}

enum class BatteryHealth {
    GOOD,
    OVERHEATING,
    DEAD,
    OVER_VOLTAGE,
    COLD,
    FAILURE,
    UNKNOWN,
}

/**
 * Android 16 system capacity bucket from `BatteryManager.EXTRA_CAPACITY_LEVEL`.
 * This is a power-management state, not design capacity or measured battery health.
 */
enum class BatteryCapacityLevel {
    CRITICAL,
    LOW,
    NORMAL,
    HIGH,
    FULL,
}

/** Manufacturer families used by the battery signal fallback matrix. */
enum class BatteryOemProfile {
    /** Google/AOSP builds, where the public extra is the reference implementation. */
    AOSP_REFERENCE,
    SAMSUNG,
    XIAOMI,
    COLOROS,
    OTHER,
}

/** Capability of one optional battery signal on the current device. */
enum class BatterySignalAvailability {
    /** Documented API is present and a value was supplied by an AOSP/Google build. */
    AVAILABLE,
    /** Documented API is present and a vendor gauge supplied a value. */
    AVAILABLE_OEM_REPORTED,
    /** The platform API level required for this signal is not present. */
    API_UNAVAILABLE,
    /** The API exists, but this device/OEM did not supply a usable value. */
    OEM_UNSUPPORTED,
    /** Android publishes no public API for this signal (for example, design capacity). */
    NOT_PUBLIC,
    /** The snapshot was built without a live probe. */
    UNKNOWN;

    val isAvailable: Boolean
        get() = this == AVAILABLE || this == AVAILABLE_OEM_REPORTED
}

/**
 * Result of the API/OEM fallback matrix for optional battery signals. Values are only
 * reported when [BatterySignalAvailability.isAvailable]; nothing here invents a cycle
 * count or a design capacity.
 */
data class BatteryCapabilities(
    val oemProfile: BatteryOemProfile,
    val sdkInt: Int,
    val cycleCount: BatterySignalAvailability,
    val capacityLevel: BatterySignalAvailability,
    val designCapacity: BatterySignalAvailability,
) {
    companion object {
        /** Placeholder for snapshots not produced by a live battery probe. */
        val Unknown = BatteryCapabilities(
            oemProfile = BatteryOemProfile.OTHER,
            sdkInt = 0,
            cycleCount = BatterySignalAvailability.UNKNOWN,
            capacityLevel = BatterySignalAvailability.UNKNOWN,
            designCapacity = BatterySignalAvailability.NOT_PUBLIC,
        )
    }
}
