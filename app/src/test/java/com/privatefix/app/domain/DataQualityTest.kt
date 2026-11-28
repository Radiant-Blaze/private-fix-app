package com.privatefix.app.domain

import com.privatefix.app.data.local.BatterySampleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataQualityTest {

    private val now = 10L * 24 * 60 * 60 * 1000
    private fun sample(at: Long) = BatterySampleEntity(
        timestampMillis = at,
        percentage = 50,
        currentMicroAmps = -100,
        voltageMillivolts = 4_000,
        temperatureCelsius = 30f,
        powerWatts = 0.4,
    )

    @Test
    fun emptySeriesIsZeroQuality() {
        val report = assessDataQuality(emptyList(), now)
        assertEquals(0, report.score)
        assertEquals("No data", report.label)
    }

    @Test
    fun gapsDuplicatesAndStalenessReduceScore() {
        val report = assessDataQuality(
            listOf(
                sample(0),
                sample(0),
                sample(4 * 60 * 60 * 1000),
            ),
            now,
        )
        assertEquals(1, report.duplicateTimestamps)
        assertEquals(1, report.gaps)
        assertTrue(report.stale)
        assertTrue(report.score < 70)
        assertEquals("Poor", report.label)
    }

    @Test
    fun denseRecentSeriesIsGood() {
        val samples = (0..10).map { sample(now - it * 60_000L) }
        val report = assessDataQuality(samples, now)
        assertEquals(0, report.gaps)
        assertEquals(0, report.duplicateTimestamps)
        assertEquals(100, report.score)
        assertEquals("Good", report.label)
    }
}
