package com.privatefix.app.domain

import com.privatefix.app.data.models.StorageSpaceSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StorageForecastTest {

    @Test
    fun estimatesExhaustionFromObservedFreeSpaceSlope() {
        val samples = listOf(
            StorageSpaceSample(timestampMillis = 1_000L, availableBytes = 800L),
            StorageSpaceSample(timestampMillis = 172_801_000L, availableBytes = 600L),
        )

        val forecast = forecastStorage(samples)

        assertEquals(100.0, forecast?.dailyGrowthBytes ?: error("Expected a forecast"), 0.001)
        assertEquals(6.0, forecast?.daysToFull ?: error("Expected a forecast"), 0.001)
        assertEquals(StorageForecast.Confidence.LOW, forecast?.confidence)
    }

    @Test
    fun ordersSamplesByTimeBeforeEstimatingTrend() {
        val forecast = forecastStorage(
            listOf(
                StorageSpaceSample(timestampMillis = 172_801_000L, availableBytes = 600L),
                StorageSpaceSample(timestampMillis = 1_000L, availableBytes = 800L),
            ),
        )

        assertEquals(6.0, forecast?.daysToFull ?: error("Expected a forecast"), 0.001)
    }

    @Test
    fun confidenceRequiresBothSampleCountAndElapsedTime() {
        val samples = (0..6).map { day ->
            StorageSpaceSample(
                timestampMillis = 1_000L + day * 86_400_000L,
                availableBytes = 10_000L - day * 100L,
            )
        }

        assertEquals(StorageForecast.Confidence.HIGH, forecastStorage(samples)?.confidence)
    }

    @Test
    fun requiresMultipleDistinctTimestampedSamples() {
        assertNull(forecastStorage(emptyList()))
        assertNull(forecastStorage(listOf(StorageSpaceSample(1L, 100L))))
        assertNull(
            forecastStorage(
                listOf(
                    StorageSpaceSample(1L, 100L),
                    StorageSpaceSample(1L, 80L),
                ),
            ),
        )
    }

    @Test
    fun ignoresInvalidSamplesWithoutLettingThemChangeTheSlope() {
        val forecast = forecastStorage(
            listOf(
                StorageSpaceSample(1_000L, 800L),
                StorageSpaceSample(172_801_000L, 600L),
                StorageSpaceSample(200_000_000L, -1L),
                StorageSpaceSample(0L, 500L),
            ),
        )

        assertEquals(6.0, forecast?.daysToFull ?: error("Expected a forecast"), 0.001)
    }

    @Test
    fun nonDecliningFreeSpaceDoesNotPredictExhaustion() {
        val forecast = forecastStorage(
            listOf(
                StorageSpaceSample(1_000L, 100L),
                StorageSpaceSample(86_401_000L, 200L),
            ),
        )

        assertNotNull(forecast)
        assertNull(forecast?.daysToFull)
    }
}
