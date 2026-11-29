package com.privatefix.app.domain.privacy

import com.privatefix.app.domain.ReportCheck
import com.privatefix.app.domain.ReportDigest
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyMaintenanceDigestTest {

    private fun check(status: CheckStatus, name: String) = ReportCheck(
        category = CheckCategory.DEVICE,
        name = name,
        status = status,
        severity = CheckSeverity.INFO,
        evidence = "evidence",
        expected = null,
        explanation = "explanation",
        recommendation = null,
    )

    @Test
    fun missingReportIsExplicit() {
        val digest = buildPrivacyMaintenanceDigest(
            report = null,
            reportAtMillis = null,
            appChanges = null,
            gpsTaggedFiles = 0,
            gpsStrippedFiles = 0,
            generatedAtMillis = 10L,
        )

        assertFalse(digest.reportAvailable)
        assertFalse(digest.needsAttention)
        assertEquals("No completed audit yet", digest.headline)
        assertTrue(digest.lines.first().contains("No completed audit report"))
    }

    @Test
    fun reportCountsAndHighPriorityChangesAreSummarized() {
        val report = ReportDigest(
            overall = CheckStatus.CRITICAL,
            checks = listOf(
                check(CheckStatus.CRITICAL, "a"),
                check(CheckStatus.CRITICAL, "b"),
                check(CheckStatus.WARNING, "c"),
                check(CheckStatus.HEALTHY, "d"),
            ),
        )
        val changeReport = AppChangeReport(
            baselineCapturedAtMillis = 1L,
            evaluatedAtMillis = 2L,
            baselineAvailable = true,
            inventoryComplete = true,
            currentAppCount = 2,
            baselineAppCount = 2,
            changes = listOf(
                AppChange(
                    packageName = "com.example.app",
                    label = "Example",
                    kind = AppChangeKind.CHANGED,
                    changes = listOf(
                        AppFieldChange(AppChangeField.SIGNER, "aa", "bb"),
                    ),
                ),
            ),
        )

        val digest = buildPrivacyMaintenanceDigest(
            report = report,
            reportAtMillis = 99L,
            appChanges = changeReport,
            gpsTaggedFiles = 3,
            gpsStrippedFiles = 1,
        )

        assertTrue(digest.reportAvailable)
        assertEquals(2, digest.critical)
        assertEquals(1, digest.warning)
        assertEquals(1, digest.healthy)
        assertEquals(4, digest.checkCount)
        assertEquals(1, digest.appChanges)
        assertEquals(1, digest.highPriorityAppChanges)
        assertEquals(3, digest.gpsTaggedFiles)
        assertEquals(1, digest.gpsStrippedFiles)
        assertTrue(digest.headline.contains("2 critical"))
        assertTrue(digest.needsAttention)
        assertTrue(digest.lines.any { it.contains("2 critical") })
        assertTrue(digest.lines.any { it.contains("app change") })
    }

    @Test
    fun noBaselineIsReportedInsteadOfZeroChanges() {
        val digest = buildPrivacyMaintenanceDigest(
            report = null,
            reportAtMillis = null,
            appChanges = AppChangeReport(
                baselineCapturedAtMillis = null,
                evaluatedAtMillis = 1L,
                baselineAvailable = false,
                inventoryComplete = true,
                currentAppCount = 5,
                baselineAppCount = 0,
                changes = emptyList(),
            ),
            gpsTaggedFiles = 0,
            gpsStrippedFiles = 0,
        )

        assertTrue(digest.lines.any { it.contains("no baseline") })
        assertFalse(digest.needsAttention)
    }
}
