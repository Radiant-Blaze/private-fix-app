package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.CheckAvailability
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportDigestTest {

    @Test
    fun availabilityIsParsedFromReportJson() {
        val json = """
            {
              "overallStatus": "HEALTHY",
              "checks": [{
                "category": "NETWORK",
                "name": "Validated",
                "status": "UNKNOWN",
                "severity": "INFO",
                "evidence": "Not verifiable without INTERNET",
                "explanation": "Passive check only",
                "availability": "UNAVAILABLE"
              }]
            }
        """.trimIndent()
        val report = DiagnosticReportEntity(
            id = 1,
            createdAtMillis = 1,
            title = "audit",
            overallStatus = "HEALTHY",
            reportJson = json,
            reportText = "audit",
        )

        val digest = report.toDigest()
        assertEquals(CheckAvailability.UNAVAILABLE, digest?.checks?.single()?.availability)
    }
}
