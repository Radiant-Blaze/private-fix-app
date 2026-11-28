package com.privatefix.app.features.reports

import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 90: the paged archive must filter with exactly the semantics the old
 * in-memory list used (title/status/text for reports, title/detail/action/result
 * for actions, inclusive lower bounds and strict "older than" upper bound).
 */
class LegacyArchiveFiltersTest {

    private val now = 1_700_000_000_000L
    private val day = 24L * 60L * 60L * 1_000L

    private fun report(title: String, status: String, created: Long, text: String = title) =
        ArchivedDiagnosticReportEntity(
            originalId = created,
            createdAtMillis = created,
            title = title,
            overallStatus = status,
            reportJson = "{}",
            reportText = text,
            archivedAtMillis = now,
        )

    private fun action(title: String, actionId: String, performed: Long, detail: String = "detail", result: String = "completed") =
        ArchivedMaintenanceActionEntity(
            originalId = performed,
            performedAtMillis = performed,
            actionId = actionId,
            title = title,
            detail = detail,
            result = result,
            archivedAtMillis = now,
        )

    @Test
    fun reportSearchMatchesTitleStatusAndTextIgnoringCase() {
        val base = LegacyArchiveFilters(nowMillis = now)
        val old = report("Old report alpha", "HEALTHY", now - 40 * day, text = "plain")
        assertTrue(old.matches(base.copy(query = "alpha")))
        assertTrue(old.matches(base.copy(query = "healthy")))
        assertTrue(old.matches(base.copy(query = "PLAIN")))
        assertFalse(old.matches(base.copy(query = "beta")))
    }

    @Test
    fun reportDateBucketsKeepTheOldInclusiveAndStrictBoundaries() {
        val recent = report("Recent", "WARNING", now - 2 * day)
        val monthAgo = report("Month", "WARNING", now - 31 * day)
        val ancient = report("Ancient", "CRITICAL", now - 500 * day)

        val last30 = LegacyArchiveFilters(dateFilter = LegacyDateFilter.LAST_30_DAYS, nowMillis = now)
        assertTrue(recent.matches(last30))
        assertFalse(monthAgo.matches(last30))
        assertFalse(ancient.matches(last30))

        val lastYear = LegacyArchiveFilters(dateFilter = LegacyDateFilter.LAST_YEAR, nowMillis = now)
        assertTrue(monthAgo.matches(lastYear))
        assertFalse(ancient.matches(lastYear))

        // Older uses a strict upper bound, exactly like the previous UI.
        val older = LegacyArchiveFilters(dateFilter = LegacyDateFilter.OLDER, nowMillis = now)
        assertFalse(monthAgo.matches(older))
        assertTrue(ancient.matches(older))
    }

    @Test
    fun reportStatusFilterIsCaseInsensitiveAndAllKeepsEverything() {
        val healthy = report("H", "HEALTHY", now)
        assertTrue(healthy.matches(LegacyArchiveFilters(statusFilter = "HEALTHY", nowMillis = now)))
        assertTrue(healthy.matches(LegacyArchiveFilters(statusFilter = "healthy", nowMillis = now)))
        assertFalse(healthy.matches(LegacyArchiveFilters(statusFilter = "CRITICAL", nowMillis = now)))
        assertTrue(healthy.matches(LegacyArchiveFilters(statusFilter = "ALL", nowMillis = now)))
    }

    @Test
    fun actionSearchAndDateUsePerformedTimestamp() {
        val action = action(
            title = "Rollback check",
            actionId = "storage.scan",
            performed = now - 5 * day,
            detail = "free space recovered",
            result = "completed",
        )
        assertTrue(action.matches(LegacyArchiveFilters(query = "rollback", nowMillis = now)))
        assertTrue(action.matches(LegacyArchiveFilters(query = "storage.scan", nowMillis = now)))
        assertTrue(action.matches(LegacyArchiveFilters(query = "RECOVERED", nowMillis = now)))
        assertTrue(action.matches(LegacyArchiveFilters(query = "completed", nowMillis = now)))
        assertFalse(action.matches(LegacyArchiveFilters(query = "no-such-action", nowMillis = now)))
        assertTrue(
            action.matches(
                LegacyArchiveFilters(dateFilter = LegacyDateFilter.LAST_30_DAYS, nowMillis = now),
            ),
        )
        assertFalse(
            action.matches(
                LegacyArchiveFilters(dateFilter = LegacyDateFilter.LAST_30_DAYS, nowMillis = now + 30 * day),
            ),
        )
    }
}
