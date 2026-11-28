package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class CheckHistoryTest {

    private fun report(timestamp: Long, status: String) = DiagnosticReportEntity(
        id = timestamp,
        createdAtMillis = timestamp,
        title = "Audit",
        overallStatus = "WARNING",
        reportJson = """{"overallStatus":"WARNING","checks":[{"category":"BATTERY","name":"Battery temperature","status":"$status","severity":"INFO","evidence":"x","explanation":"x"}]}""",
        reportText = "",
    )

    @Test
    fun historyIsNewestFirstAndOnlyForRequestedCheck() {
        val history = checkHistory(
            reports = listOf(report(1_000, "HEALTHY"), report(2_000, "WARNING")),
            category = CheckCategory.BATTERY,
            name = "Battery temperature",
        )

        assertEquals(2, history.size)
        assertEquals(2_000, history[0].timestampMillis)
        assertEquals(CheckStatus.WARNING, history[0].status)
        assertEquals(CheckStatus.HEALTHY, history[1].status)
    }
}
