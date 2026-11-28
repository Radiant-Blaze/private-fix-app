package com.privatefix.app.core.notifications

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class NotificationQuietHoursTest {

    @After
    fun resetPolicy() {
        NotificationQuietHoursPolicy.configure(
            enabled = false,
            startMinute = QUIET_START,
            endMinute = QUIET_END,
            exceptions = QuietHoursException.defaults,
        )
        NotificationQuietHoursPolicy.configureSnooze(0L)
    }

    @Test
    fun midnightCrossingWindowIncludesBothSidesAndExcludesEnd() {
        val start = 22 * 60
        val end = 7 * 60
        assertTrue(NotificationQuietHours.containsMinute(start, end, 22 * 60))
        assertTrue(NotificationQuietHours.containsMinute(start, end, 23 * 60 + 59))
        assertTrue(NotificationQuietHours.containsMinute(start, end, 0))
        assertTrue(NotificationQuietHours.containsMinute(start, end, 6 * 60 + 59))
        assertFalse(NotificationQuietHours.containsMinute(start, end, end))
        assertFalse(NotificationQuietHours.containsMinute(start, end, 12 * 60))
    }

    @Test
    fun daytimeWindowAndDisabledInvalidOrEqualWindow() {
        assertTrue(NotificationQuietHours.containsMinute(9 * 60, 17 * 60, 12 * 60))
        assertFalse(NotificationQuietHours.containsMinute(9 * 60, 17 * 60, 18 * 60))
        assertFalse(NotificationQuietHours.containsMinute(500, 500, 500))
        assertFalse(NotificationQuietHours.containsMinute(-1, 20, 10))
    }

    /**
     * Item 64: during the window only categories in the exception set are delivered.
     * Removing an exception must start suppressing that category again.
     */
    @Test
    fun perCategoryExceptionsBypassQuietHoursOnlyWhenConfigured() {
        val (start, end) = quietWindowAroundNow()
        NotificationQuietHoursPolicy.configure(true, start, end, QuietHoursException.defaults)

        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.TEMPERATURE))
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.MONITOR))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.BATTERY_ALERTS))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts())

        NotificationQuietHoursPolicy.configureExceptions(emptySet())
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.TEMPERATURE))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.MONITOR))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT))

        NotificationQuietHoursPolicy.configureExceptions(setOf(QuietHoursException.AUDIT))
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.TEMPERATURE))
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts())
    }

    /**
     * Item 64: a snooze suppresses routine alerts outside the window, while a
     * configured category exception still bypasses the snooze.
     */
    @Test
    fun snoozeSuppressesRoutineAlertsOutsideQuietHoursButKeepsCategoryExceptions() {
        NotificationQuietHoursPolicy.configure(
            false,
            QUIET_START,
            QUIET_END,
            QuietHoursException.defaults,
        )
        NotificationQuietHoursPolicy.configureSnooze(System.currentTimeMillis() + 60 * 60 * 1000L)

        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts())
        assertTrue(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT))
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.TEMPERATURE))
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.MONITOR))

        NotificationQuietHoursPolicy.configureSnooze(System.currentTimeMillis() - 1L)
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts())
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT))
    }

    @Test
    fun disabledWindowNeverSuppressesEvenInsideTheConfiguredMinutes() {
        val (start, end) = quietWindowAroundNow()
        NotificationQuietHoursPolicy.configure(false, start, end, QuietHoursException.defaults)
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT))
        assertFalse(NotificationQuietHoursPolicy.suppressRoutineAlerts())
    }

    /** Window that contains the local clock right now, including across midnight. */
    private fun quietWindowAroundNow(): Pair<Int, Int> {
        val calendar = Calendar.getInstance()
        val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val start = Math.floorMod(minute - 2, NotificationQuietHours.MINUTES_PER_DAY)
        val end = Math.floorMod(minute + 3, NotificationQuietHours.MINUTES_PER_DAY)
        return start to end
    }

    private companion object {
        const val QUIET_START = 22 * 60
        const val QUIET_END = 7 * 60
    }
}
