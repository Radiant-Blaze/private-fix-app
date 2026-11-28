package com.privatefix.app.ui.components

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** Item 115: the visible chart PNG renderer produces a valid image with the expected series. */
@RunWith(AndroidJUnit4::class)
class BatteryChartPngTest {

    @Test
    fun writesValidPngForVisibleSeries() {
        val points = listOf(
            ChartPoint(0L, 40.0),
            ChartPoint(60_000L, 55.0),
            ChartPoint(120_000L, 70.0),
            ChartPoint(180_000L, 90.0),
        )
        val bytes = ByteArrayOutputStream().use { output ->
            assertTrue(
                writeBatteryChartPng(
                    output,
                    "Battery · test",
                    listOf(BatteryChartPngSeries("Charge", points, 0xFF6FBF73.toInt())),
                    0.0,
                    100.0,
                    expectedIntervalMillis = 60_000L,
                    domainStartMillis = 0L,
                    domainEndMillis = 180_000L,
                ),
            )
            output.toByteArray()
        }
        assertTrue("PNG signature", bytes.size > 8 && bytes[0] == 0x89.toByte())
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertEquals(1200, bitmap.width)
        assertEquals(700, bitmap.height)
        bitmap.recycle()
    }
}
