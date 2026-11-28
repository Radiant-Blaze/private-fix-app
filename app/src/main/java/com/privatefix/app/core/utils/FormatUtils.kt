package com.privatefix.app.core.utils

import android.content.Context
import android.text.format.DateFormat
import com.privatefix.app.data.models.TimeFormatMode
import java.util.Date
import java.util.Locale

private const val BYTES_PER_MB = 1024.0 * 1024.0
private const val BYTES_PER_GB = BYTES_PER_MB * 1024.0

fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "—"
    return if (bytes >= BYTES_PER_GB) {
        String.format(Locale.getDefault(), "%.1f GB", bytes / BYTES_PER_GB)
    } else {
        String.format(Locale.getDefault(), "%.0f MB", bytes / BYTES_PER_MB)
    }
}

fun formatTemperature(celsius: Double): String =
    String.format(Locale.getDefault(), "%.1f °C", celsius)

fun formatVoltage(voltageMillivolts: Int): String =
    String.format(Locale.getDefault(), "%.2f V", voltageMillivolts / 1000.0)

fun formatCurrentMilliamps(currentMicroAmps: Int): String =
    String.format(Locale.getDefault(), "%.1f mA", currentMicroAmps / 1000.0)

fun formatPowerWatts(watts: Double): String =
    String.format(Locale.getDefault(), "%+.2f W", watts)

/**
 * System default keeps the platform's own 12/24-hour rendering; explicit
 * preferences override it consistently across screens, charts and details.
 */
fun formatClockTime(context: Context, epochMillis: Long): String =
    if (TimeFormatPreferences.currentMode() == TimeFormatMode.SYSTEM) {
        DateFormat.getTimeFormat(context).format(Date(epochMillis))
    } else {
        TimeFormatPreferences.formatClock(epochMillis, TimeFormatPreferences.is24Hour(context))
    }

fun formatDateTime(epochMillis: Long): String =
    TimeFormatPreferences.formatDateTime(epochMillis)

fun formatShortDateTime(epochMillis: Long): String =
    TimeFormatPreferences.formatShortDateTime(epochMillis)

fun formatDayMonthTime(context: Context, epochMillis: Long): String =
    TimeFormatPreferences.formatDayTime(
        epochMillis = epochMillis,
        use24Hour = TimeFormatPreferences.is24Hour(context),
    )

fun formatDuration(durationMillis: Long): String {
    val totalMinutes = (durationMillis / 60_000L).coerceAtLeast(0L)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        totalMinutes > 0 -> "${minutes}m"
        else -> "<1m"
    }
}
