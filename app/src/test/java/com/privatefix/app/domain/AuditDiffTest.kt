package com.privatefix.app.domain

import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditDiffTest {

    private fun check(name: String, status: CheckStatus) = ReportCheck(
        category = CheckCategory.BATTERY,
        name = name,
        status = status,
        severity = CheckSeverity.INFO,
        evidence = "",
        expected = null,
        explanation = "",
        recommendation = null,
    )

    @Test
    fun detectsNewResolvedWorsenedAndImprovedChecks() {
        val previous = ReportDigest(
            overall = CheckStatus.WARNING,
            checks = listOf(
                check("Resolved", CheckStatus.WARNING),
                check("Worse", CheckStatus.HEALTHY),
                check("Better", CheckStatus.WARNING),
            ),
        )
        val current = ReportDigest(
            overall = CheckStatus.WARNING,
            checks = listOf(
                check("Resolved", CheckStatus.HEALTHY),
                check("Worse", CheckStatus.CRITICAL),
                check("Better", CheckStatus.HEALTHY),
                check("New", CheckStatus.WARNING),
            ),
        )

        val diff = diffReports(previous, current)

        assertEquals(2, diff.newFindings)
        assertEquals(2, diff.resolvedFindings)
        assertEquals(1, diff.worsened)
        assertEquals(2, diff.improved)
        assertEquals(1, diff.addedChecks)
        assertTrue(diff.hasChanges)
    }

    @Test
    fun identicalReportsHaveNoChanges() {
        val digest = ReportDigest(CheckStatus.HEALTHY, listOf(check("Stable", CheckStatus.HEALTHY)))

        val diff = diffReports(digest, digest)

        assertFalse(diff.hasChanges)
        assertEquals(0, diff.removedChecks)
    }

    @Test
    fun onlyNewOrWorsenedFindingsAreNotificationTriggered() {
        val previous = ReportDigest(
            overall = CheckStatus.WARNING,
            checks = listOf(
                check("Stable", CheckStatus.HEALTHY),
                check("Improved", CheckStatus.WARNING),
                check("Worse", CheckStatus.WARNING),
            ),
        )
        val unchangedAndImproved = ReportDigest(
            overall = CheckStatus.HEALTHY,
            checks = listOf(
                check("Stable", CheckStatus.HEALTHY),
                check("Improved", CheckStatus.HEALTHY),
                check("Worse", CheckStatus.WARNING),
            ),
        )

        val noTrigger = diffReports(previous, unchangedAndImproved)
        assertEquals(0, noTrigger.newFindings)
        assertEquals(0, noTrigger.worsened)

        val worsened = diffReports(
            previous,
            unchangedAndImproved.copy(
                checks = unchangedAndImproved.checks.map {
                    if (it.name == "Worse") it.copy(status = CheckStatus.CRITICAL) else it
                },
            ),
        )
        assertEquals(0, worsened.newFindings)
        assertEquals(1, worsened.worsened)

        val newFinding = diffReports(
            previous,
            unchangedAndImproved.copy(
                checks = unchangedAndImproved.checks + check("New", CheckStatus.CRITICAL),
            ),
        )
        assertEquals(1, newFinding.newFindings)
        assertEquals(1, newFinding.addedChecks)
    }
}
