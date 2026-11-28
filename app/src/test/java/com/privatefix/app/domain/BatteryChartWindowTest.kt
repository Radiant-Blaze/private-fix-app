package com.privatefix.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryChartWindowTest {
    @Test
    fun selectionOrdersHandlesAndClampsToPersistedTimeline() {
        assertEquals(
            BatteryChartWindow(20L, 80L),
            selectChartWindow(100L, 0L, 20L, 80L),
        )
    }
    @Test
    fun selectionIncludesLastSampleUsingHalfOpenEndBoundary() {
        val samples = listOf(10L, 20L, 30L)
        val selection = selectChartWindow(10L, 40L, 10L, 40L)

        assertEquals(
            listOf(10L, 20L, 30L),
            samples.filter { it >= selection.startMillis && it < selection.endMillis },
        )
    }

    @Test
    fun extremeTimestampsSaturateDurationInsteadOfOverflowingNegative() {
        assertEquals(Long.MAX_VALUE, BatteryChartWindow(Long.MIN_VALUE, Long.MAX_VALUE).durationMillis)
    }


    @Test
    fun panClampKeepsWindowDurationAndClampsBothEnds() {
        assertEquals(
            BatteryChartWindow(0L, 30L),
            clampChartWindow(BatteryChartWindow(-100L, 30L), 0L, 100L),
        )
        assertEquals(
            BatteryChartWindow(70L, 100L),
            clampChartWindow(BatteryChartWindow(200L, 230L), 0L, 100L),
        )
    }

    @Test
    fun previousWindowHasEqualDurationAndEndsAtSelectionStart() {
        assertEquals(
            BatteryChartWindow(20L, 50L),
            previousComparableChartWindow(BatteryChartWindow(50L, 80L)),
        )
        assertNull(previousComparableChartWindow(BatteryChartWindow(50L, 50L)))
    }
}
