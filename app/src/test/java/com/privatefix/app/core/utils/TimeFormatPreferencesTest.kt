package com.privatefix.app.core.utils

import com.privatefix.app.data.models.TimeFormatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class TimeFormatPreferencesTest {

    /** Fixed local 14:07 so the expected strings do not depend on the test machine's zone. */
    private val afternoon: Long = Calendar.getInstance().apply {
        set(2026, Calendar.JANUARY, 5, 14, 7, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun systemModeFollowsTheDeviceButExplicitModesWin() {
        assertTrue(TimeFormatPreferences.use24Hour(TimeFormatMode.SYSTEM, systemUses24Hour = true))
        assertFalse(TimeFormatPreferences.use24Hour(TimeFormatMode.SYSTEM, systemUses24Hour = false))
        assertTrue(TimeFormatPreferences.use24Hour(TimeFormatMode.HOUR_24, systemUses24Hour = false))
        assertFalse(TimeFormatPreferences.use24Hour(TimeFormatMode.HOUR_12, systemUses24Hour = true))
        assertTrue(
            "unknown system state falls back to 24-hour rather than inventing AM/PM",
            TimeFormatPreferences.use24Hour(TimeFormatMode.SYSTEM, systemUses24Hour = null),
        )
    }

    @Test
    fun patternsSwitchBetweenTwelveAndTwentyFourHour() {
        assertEquals("HH:mm", TimeFormatPreferences.clockPattern(use24Hour = true))
        assertEquals("h:mm a", TimeFormatPreferences.clockPattern(use24Hour = false))
        assertEquals("yyyy-MM-dd HH:mm", TimeFormatPreferences.dateTimePattern(use24Hour = true))
        assertEquals("yyyy-MM-dd h:mm a", TimeFormatPreferences.dateTimePattern(use24Hour = false))
        assertEquals("MMM d, HH:mm", TimeFormatPreferences.shortDateTimePattern(use24Hour = true))
        assertEquals("MMM d, h:mm a", TimeFormatPreferences.shortDateTimePattern(use24Hour = false))
        assertEquals("d MMM HH:mm", TimeFormatPreferences.dayTimePattern(use24Hour = true))
        assertEquals("d MMM h:mm a", TimeFormatPreferences.dayTimePattern(use24Hour = false))
    }

    @Test
    fun formattersRenderTheSameInstantInBothPreferences() {
        assertEquals("14:07", TimeFormatPreferences.formatClock(afternoon, true, Locale.US))
        val clock12 = TimeFormatPreferences.formatClock(afternoon, false, Locale.US)
        assertTrue(clock12, clock12.startsWith("2:07") && clock12.endsWith("PM"))

        assertEquals("2026-01-05 14:07", TimeFormatPreferences.formatDateTime(afternoon, true, Locale.US))
        val dateTime12 = TimeFormatPreferences.formatDateTime(afternoon, false, Locale.US)
        assertTrue(dateTime12, dateTime12.startsWith("2026-01-05 2:07") && dateTime12.endsWith("PM"))

        assertEquals("Jan 5, 14:07", TimeFormatPreferences.formatShortDateTime(afternoon, true, Locale.US))
        val short12 = TimeFormatPreferences.formatShortDateTime(afternoon, false, Locale.US)
        assertTrue(short12, short12.startsWith("Jan 5, 2:07") && short12.endsWith("PM"))

        assertEquals("5 Jan 14:07", TimeFormatPreferences.formatDayTime(afternoon, true, Locale.US))
        val day12 = TimeFormatPreferences.formatDayTime(afternoon, false, Locale.US)
        assertTrue(day12, day12.startsWith("5 Jan 2:07") && day12.endsWith("PM"))
    }

    @Test
    fun modesCarryUserFacingLabels() {
        assertEquals("System default", TimeFormatMode.SYSTEM.label)
        assertEquals("12-hour", TimeFormatMode.HOUR_12.label)
        assertEquals("24-hour", TimeFormatMode.HOUR_24.label)
    }
}
