package com.privatefix.app.core.notifications

import java.util.Calendar

/** Local-clock quiet window. A start equal to end is treated as disabled. */
object NotificationQuietHours {

    fun containsMinute(startMinute: Int, endMinute: Int, minuteOfDay: Int): Boolean {
        if (startMinute !in 0 until MINUTES_PER_DAY ||
            endMinute !in 0 until MINUTES_PER_DAY ||
            minuteOfDay !in 0 until MINUTES_PER_DAY ||
            startMinute == endMinute
        ) return false
        return if (startMinute < endMinute) {
            minuteOfDay >= startMinute && minuteOfDay < endMinute
        } else {
            minuteOfDay >= startMinute || minuteOfDay < endMinute
        }
    }

    fun isQuietNow(enabled: Boolean, startMinute: Int, endMinute: Int, nowMillis: Long): Boolean {
        if (!enabled) return false
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        return containsMinute(startMinute, endMinute, minute)
    }

    const val MINUTES_PER_DAY = 24 * 60
}

/**
 * Stable keys for per-category quiet-hour exceptions. They are persisted as strings
 * so a backup written before this feature keeps working (absent = default set).
 */
object QuietHoursException {
    const val TEMPERATURE = "temperature"
    const val BATTERY_ALERTS = "battery_alerts"
    const val MONITOR = "monitor"
    const val AUDIT = "audit"

    val defaults: Set<String> = setOf(TEMPERATURE, MONITOR)

    val allKeys: List<String> = listOf(TEMPERATURE, BATTERY_ALERTS, MONITOR, AUDIT)
}

/**
 * Updated from persisted settings by the activity and by each NotificationCenter
 * instance. Temperature and monitor-stop alerts bypass the window by default;
 * an urgent low-battery alert always bypasses it regardless of configuration.
 */
object NotificationQuietHoursPolicy {
    private data class Window(
        val enabled: Boolean,
        val startMinute: Int,
        val endMinute: Int,
        val exceptions: Set<String>,
    )

    @Volatile
    private var window = Window(
        enabled = false,
        startMinute = 22 * 60,
        endMinute = 7 * 60,
        exceptions = QuietHoursException.defaults,
    )

    @Volatile
    private var snoozeUntilMillis = 0L

    fun configure(
        enabled: Boolean,
        startMinute: Int,
        endMinute: Int,
        exceptions: Set<String> = QuietHoursException.defaults,
    ) {
        window = Window(enabled, startMinute, endMinute, exceptions)
    }

    fun configureExceptions(exceptions: Set<String>) {
        val current = window
        window = current.copy(exceptions = exceptions)
    }

    fun configureSnooze(untilMillis: Long) {
        snoozeUntilMillis = untilMillis
    }

    /**
     * @param exceptionKey one of [QuietHoursException]; null means the alert has no
     * category and is always routine.
     */
    fun suppressRoutineAlerts(exceptionKey: String? = null): Boolean {
        if (exceptionKey != null && exceptionKey in window.exceptions) return false
        if (snoozeUntilMillis > System.currentTimeMillis()) return true
        val current = window
        return NotificationQuietHours.isQuietNow(
            enabled = current.enabled,
            startMinute = current.startMinute,
            endMinute = current.endMinute,
            nowMillis = System.currentTimeMillis(),
        )
    }
}
