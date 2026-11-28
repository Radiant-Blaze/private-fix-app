package com.privatefix.app.data.repositories

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RetentionPolicyTest {

    @Test
    fun defaultRetentionIsTwelveCalendarMonths() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 25, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val expected = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.MONTH, -12)
        }.timeInMillis

        assertEquals(expected, RetentionPolicy.cutoffMillis(now, 12))
        assertTrue(RetentionPolicy.cutoffMillis(now, 6) > RetentionPolicy.cutoffMillis(now, 12))
        assertTrue(RetentionPolicy.cutoffMillis(now, 24) < RetentionPolicy.cutoffMillis(now, 12))
    }

    /**
     * Item 31: retention is calendar-month arithmetic, so a leap-year February means
     * twelve months is not the same instant as 365 days.
     */
    @Test
    fun twelveMonthsIsCalendarShiftNotThreeHundredSixtyFiveDays() {
        val now = dateMillis(2025, Calendar.FEBRUARY, 1)
        val expected = dateMillis(2024, Calendar.FEBRUARY, 1)

        assertEquals(expected, RetentionPolicy.cutoffMillis(now, 12))
        assertNotEquals(now - 365L * 24L * 60L * 60L * 1_000L, RetentionPolicy.cutoffMillis(now, 12))
    }

    @Test
    fun monthShiftClampsToLastValidDayLikeCalendar() {
        assertEquals(
            dateMillis(2025, Calendar.DECEMBER, 31),
            RetentionPolicy.cutoffMillis(dateMillis(2026, Calendar.JANUARY, 31), 1),
        )
        assertEquals(
            dateMillis(2026, Calendar.FEBRUARY, 28),
            RetentionPolicy.cutoffMillis(dateMillis(2026, Calendar.MARCH, 31), 1),
        )
        assertEquals(
            dateMillis(2024, Calendar.FEBRUARY, 29),
            RetentionPolicy.cutoffMillis(dateMillis(2024, Calendar.MARCH, 31), 1),
        )
    }

    @Test
    fun nonPositiveRetentionIsRejected() {
        val now = dateMillis(2026, Calendar.NOVEMBER, 25)
        assertThrows(IllegalArgumentException::class.java) {
            RetentionPolicy.cutoffMillis(now, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RetentionPolicy.cutoffMillis(now, -12)
        }
    }

    private fun dateMillis(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            set(year, month, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
}
