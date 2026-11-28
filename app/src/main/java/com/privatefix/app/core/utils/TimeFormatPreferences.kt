package com.privatefix.app.core.utils

import android.content.Context
import android.text.format.DateFormat
import com.privatefix.app.data.models.TimeFormatMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One process-wide clock-format preference for every displayed timestamp. The
 * holder is configured from DataStore (SettingsViewModel and Storage Care), so
 * composables and pure formatters do not each need a Context. Pattern selection
 * is pure and testable; exports keep their own fixed patterns.
 */
object TimeFormatPreferences {

    @Volatile
    private var mode: TimeFormatMode = TimeFormatMode.SYSTEM

    @Volatile
    private var applicationContext: Context? = null

    fun configure(context: Context, mode: TimeFormatMode) {
        applicationContext = context.applicationContext
        this.mode = mode
    }

    fun currentMode(): TimeFormatMode = mode

    /** Pure override decision; [systemUses24Hour] is ignored for explicit modes. */
    fun use24Hour(mode: TimeFormatMode, systemUses24Hour: Boolean?): Boolean = when (mode) {
        TimeFormatMode.HOUR_24 -> true
        TimeFormatMode.HOUR_12 -> false
        TimeFormatMode.SYSTEM -> systemUses24Hour ?: true
    }

    fun is24Hour(context: Context? = null): Boolean {
        val source = context ?: applicationContext
        val systemValue = source?.let { runCatching { DateFormat.is24HourFormat(it) }.getOrNull() }
        return use24Hour(mode, systemValue)
    }

    fun clockPattern(use24Hour: Boolean): String = if (use24Hour) "HH:mm" else "h:mm a"

    fun dateTimePattern(use24Hour: Boolean): String =
        if (use24Hour) "yyyy-MM-dd HH:mm" else "yyyy-MM-dd h:mm a"

    fun shortDateTimePattern(use24Hour: Boolean): String =
        if (use24Hour) "MMM d, HH:mm" else "MMM d, h:mm a"

    fun dayTimePattern(use24Hour: Boolean): String =
        if (use24Hour) "d MMM HH:mm" else "d MMM h:mm a"

    fun formatClock(
        epochMillis: Long,
        use24Hour: Boolean = is24Hour(),
        locale: Locale = Locale.getDefault(),
    ): String = formatter(clockPattern(use24Hour), locale).format(Date(epochMillis))

    fun formatDateTime(
        epochMillis: Long,
        use24Hour: Boolean = is24Hour(),
        locale: Locale = Locale.getDefault(),
    ): String = formatter(dateTimePattern(use24Hour), locale).format(Date(epochMillis))

    fun formatShortDateTime(
        epochMillis: Long,
        use24Hour: Boolean = is24Hour(),
        locale: Locale = Locale.getDefault(),
    ): String = formatter(shortDateTimePattern(use24Hour), locale).format(Date(epochMillis))

    fun formatDayTime(
        epochMillis: Long,
        use24Hour: Boolean = is24Hour(),
        locale: Locale = Locale.getDefault(),
    ): String = formatter(dayTimePattern(use24Hour), locale).format(Date(epochMillis))

    private fun formatter(pattern: String, locale: Locale): SimpleDateFormat =
        SimpleDateFormat(pattern, locale)
}
