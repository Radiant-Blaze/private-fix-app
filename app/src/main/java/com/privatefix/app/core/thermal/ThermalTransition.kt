package com.privatefix.app.core.thermal

/**
 * One saved platform thermal-status change. PowerManager's thermal status is a
 * throttling state, not a temperature; [batteryTemperatureCelsius] is the battery
 * sensor read at the same moment and is kept separate on purpose.
 */
data class ThermalTransition(
    val timestampMillis: Long,
    val statusCode: Int,
    val charging: Boolean?,
    val batteryTemperatureCelsius: Float?,
    val sessionStartedAtMillis: Long?,
)

/** Values read from the battery monitor when a transition arrives. */
data class ThermalTransitionReading(
    val charging: Boolean?,
    val batteryTemperatureCelsius: Float?,
    val sessionStartedAtMillis: Long?,
)

/** Human label for a PowerManager thermal status code. */
enum class ThermalStatusLevel(val label: String) {
    NONE("No throttling"),
    LIGHT("Light"),
    MODERATE("Moderate"),
    SEVERE("Severe"),
    CRITICAL("Critical"),
    EMERGENCY("Emergency"),
    SHUTDOWN("Shutdown"),
    UNKNOWN("Unknown"),
}

/**
 * Pure, testable rules for the API 29+ thermal timeline. No Android types here so
 * the API guard, dedupe and retention bound are exercised on the JVM.
 */
object ThermalTransitionPolicy {

    /** PowerManager.addThermalStatusListener was added in Android 10 (API 29). */
    const val MIN_SUPPORTED_API = 29

    /** Bounded history; the oldest transition is dropped first. */
    const val MAX_TRANSITIONS = 120

    /** Elevated starts at THERMAL_STATUS_MODERATE (2). */
    const val ELEVATED_FROM_STATUS = 2

    fun isSupported(sdkInt: Int): Boolean = sdkInt >= MIN_SUPPORTED_API

    /** The initial status seeds [previousStatusCode]; only an actual change is saved. */
    fun shouldRecord(previousStatusCode: Int?, nextStatusCode: Int): Boolean =
        previousStatusCode != null && previousStatusCode != nextStatusCode

    fun statusLevel(statusCode: Int): ThermalStatusLevel = when (statusCode) {
        0 -> ThermalStatusLevel.NONE
        1 -> ThermalStatusLevel.LIGHT
        2 -> ThermalStatusLevel.MODERATE
        3 -> ThermalStatusLevel.SEVERE
        4 -> ThermalStatusLevel.CRITICAL
        5 -> ThermalStatusLevel.EMERGENCY
        6 -> ThermalStatusLevel.SHUTDOWN
        else -> ThermalStatusLevel.UNKNOWN
    }

    /**
     * Appends while keeping the store bounded and ordered. A repeated status code
     * or a non-increasing timestamp is dropped, so a noisy OEM callback cannot
     * create duplicate rows.
     */
    fun append(
        existing: List<ThermalTransition>,
        next: ThermalTransition,
        maxEntries: Int = MAX_TRANSITIONS,
    ): List<ThermalTransition> {
        if (maxEntries <= 0) return emptyList()
        val last = existing.lastOrNull()
        if (last != null) {
            if (next.timestampMillis <= last.timestampMillis) return existing
            if (last.statusCode == next.statusCode) return existing
        }
        return if (existing.size >= maxEntries) {
            existing.takeLast(maxEntries - 1) + next
        } else {
            existing + next
        }
    }
}

/**
 * Plain-text codec for the feature-owned DataStore value. Hand-rolled so the
 * store has no JSON dependency and the round trip is testable off-device.
 *
 * Format per line: `timestamp|status|charging|temperature|sessionStart`
 * where charging is `0`/`1`/`-1` (unknown) and nullable numbers are empty.
 */
object ThermalTransitionCodec {

    private const val FIELD_COUNT = 5

    fun encode(transitions: List<ThermalTransition>): String =
        transitions.joinToString(separator = "\n") { transition ->
            listOf(
                transition.timestampMillis.toString(),
                transition.statusCode.toString(),
                when (transition.charging) {
                    true -> "1"
                    false -> "0"
                    null -> "-1"
                },
                transition.batteryTemperatureCelsius?.toString().orEmpty(),
                transition.sessionStartedAtMillis?.toString().orEmpty(),
            ).joinToString("|")
        }

    fun decode(serialized: String?): List<ThermalTransition> {
        if (serialized.isNullOrBlank()) return emptyList()
        return serialized.lineSequence()
            .mapNotNull { line -> decodeLine(line) }
            .sortedBy { it.timestampMillis }
            .toList()
            .takeLast(ThermalTransitionPolicy.MAX_TRANSITIONS)
    }

    private fun decodeLine(line: String): ThermalTransition? {
        if (line.isBlank()) return null
        val fields = line.split('|')
        if (fields.size != FIELD_COUNT) return null
        val timestamp = fields[0].toLongOrNull() ?: return null
        if (timestamp <= 0L) return null
        val status = fields[1].toIntOrNull() ?: return null
        if (status < 0) return null
        val charging = when (fields[2]) {
            "1" -> true
            "0" -> false
            "-1", "" -> null
            else -> return null
        }
        val temperature = fields[3].takeIf { it.isNotBlank() }?.toFloatOrNull()
        val sessionStart = fields[4].takeIf { it.isNotBlank() }?.toLongOrNull()
        return ThermalTransition(
            timestampMillis = timestamp,
            statusCode = status,
            charging = charging,
            batteryTemperatureCelsius = temperature,
            sessionStartedAtMillis = sessionStart,
        )
    }
}
