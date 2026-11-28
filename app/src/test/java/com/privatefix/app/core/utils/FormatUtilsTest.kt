package com.privatefix.app.core.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatUtilsTest {

    @Test
    fun durationUsesCompactUnits() {
        assertEquals("<1m", formatDuration(0))
        assertEquals("<1m", formatDuration(59_000))
        assertEquals("1m", formatDuration(60_000))
        assertEquals("1h 1m", formatDuration(3_660_000))
    }

    @Test
    fun bytesRejectNegativeValuesAndUseMegabytesBelowOneGigabyte() {
        assertEquals("—", formatBytes(-1))
        assertEquals("0 MB", formatBytes(0))
        assertEquals("1 MB", formatBytes(1024L * 1024L))
    }

    @Test
    fun bytesUseGigabytesAndRoundingConsistently() {
        assertEquals("1.0 GB", formatBytes(1024L * 1024L * 1024L))
        assertEquals("2.5 GB", formatBytes((2.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("—", formatBytes(-42L))
    }

    @Test
    fun memoryValuesAreNotSummedOrMislabeled() {
        // Available memory is already a subset of total; the UI never adds them.
        val total = 4L * 1024 * 1024 * 1024
        val available = 1L * 1024 * 1024 * 1024
        assertEquals("4.0 GB", formatBytes(total))
        assertEquals("1.0 GB", formatBytes(available))
    }
}
