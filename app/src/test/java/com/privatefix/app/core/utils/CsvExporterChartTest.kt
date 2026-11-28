package com.privatefix.app.core.utils

import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterChartTest {

    @Test
    fun chartViewExportsOnlyGivenPointsInOrder() {
        val csv = CsvExporter.chartView(
            points = listOf(1_700_000_120_000L to -1.25, 1_700_000_000_000L to 2.5),
            title = "Power 5 min",
        )

        assertTrue(csv.startsWith("timestamp,value\n"))
        assertTrue(csv.contains(",2.5"))
        assertTrue(csv.contains(",-1.25"))
        assertTrue(csv.indexOf("2.5") < csv.indexOf("-1.25"))
    }
}
