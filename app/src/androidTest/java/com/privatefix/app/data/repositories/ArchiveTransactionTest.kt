package com.privatefix.app.data.repositories

import android.database.sqlite.SQLiteException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.backup.BackupBundle
import com.privatefix.app.data.backup.CsvBackup
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.data.local.PhoneMonitorDao
import com.privatefix.app.data.local.PhoneMonitorDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.io.Reader

/**
 * Device tests for the archive transaction and the streaming CSV importer.
 *
 * [HistoryRepository] resolves its database through [PhoneMonitorDatabase.get], which has
 * no injection seam, so these tests run against the debug QA package database
 * (`com.privatefix.app.qa`) and clear every history table around each case. The QA
 * package database is disposable; the release install is never touched.
 *
 * Failure injection uses real SQLite triggers instead of reflection: RAISE(ABORT)
 * proves the surrounding Room transaction rolls back, and RAISE(IGNORE) reproduces
 * the `INSERT OR IGNORE` path that returns -1 for a row that lost a uniqueness race.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveTransactionTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: PhoneMonitorDatabase
    private lateinit var dao: PhoneMonitorDao
    private lateinit var history: HistoryRepository

    @Before
    fun setUp() {
        database = PhoneMonitorDatabase.get(context)
        dao = database.dao()
        history = HistoryRepository(context)
        dropTriggers()
        runBlocking { clearHistory() }
    }

    @After
    fun tearDown() {
        dropTriggers()
        runBlocking { clearHistory() }
    }

    @Test
    fun archiveRollsBackInsertsAndDeletesWhenAnyInsertFails() = runBlocking {
        val old = oldTimestamp()
        val reportA = dao.insertReport(report(old, "report-a"))
        val reportB = dao.insertReport(report(old + 1_000, "report-b"))
        val actionA = dao.insertMaintenanceAction(action(old + 2_000, "action-a"))
        val actionB = dao.insertMaintenanceAction(action(old + 3_000, "action-b"))

        // Reports are archived (and their active rows deleted) before actions. The
        // trigger aborts the action insert, so the whole transaction must roll back,
        // including the report archive inserts and active deletes.
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER pm_fail_archive_action BEFORE INSERT ON archived_maintenance_actions " +
                "BEGIN SELECT RAISE(ABORT, 'injected archive failure'); END",
        )

        val failure = runCatching { history.archiveExpiredHistory() }

        assertTrue("archival must fail when an archive insert aborts", failure.isFailure)
        assertTrue(
            "expected a SQLite failure, got ${failure.exceptionOrNull()}",
            failure.exceptionOrNull() is SQLiteException,
        )
        assertEquals(2, dao.allReports().size)
        assertEquals(2, dao.allMaintenanceActions().size)
        assertNotNull(dao.reportById(reportA))
        assertNotNull(dao.reportById(reportB))
        assertNotNull(dao.maintenanceActionById(actionA))
        assertNotNull(dao.maintenanceActionById(actionB))
        assertEquals(0, dao.countArchivedReports())
        assertEquals(0, dao.countArchivedMaintenanceActions())
    }

    @Test
    fun ignoredArchiveInsertLeavesThatActiveRowInPlace() = runBlocking {
        val old = oldTimestamp()
        val archivedOriginalId = dao.insertReport(report(old, "archived"))
        val ignoredOriginalId = dao.insertReport(report(old + 1_000, "must-stay-active"))
        assertNotEquals(archivedOriginalId, ignoredOriginalId)

        // Reproduce INSERT OR IGNORE for one specific row: the statement succeeds with
        // zero changes, so Room returns -1 for that row while the other row archives.
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER pm_ignore_archive_report BEFORE INSERT ON archived_diagnostic_reports " +
                "WHEN NEW.originalId = $ignoredOriginalId " +
                "BEGIN SELECT RAISE(IGNORE); END",
        )

        val result = history.archiveExpiredHistory()

        assertEquals(1, result.reports)
        assertNull("the archived row must be removed from active history", dao.reportById(archivedOriginalId))
        assertNotNull(
            "a row whose archive insert was ignored must stay active instead of being lost",
            dao.reportById(ignoredOriginalId),
        )
        val archived = dao.allArchivedReports()
        assertEquals(1, archived.size)
        assertEquals(archivedOriginalId, archived.single().originalId)
    }

    @Test
    fun importIoFailureRollsBackEveryBatchedRowAndDerivedStats() = runBlocking {
        dao.insertBatterySample(sample(999L, 10))
        val samples = (0 until 1_000).map { index ->
            sample(100_000L + index, index % 100)
        }
        val csv = CsvBackup.encode(BackupBundle(samples, emptyList(), emptyList()))
        // Stop mid-file, after several 250-row batches have already been flushed.
        val reader = FailingReader(csv, csv.length - 100)

        val failure = runCatching { history.importBackupStream(reader) }

        assertTrue("an I/O failure must abort the import", failure.isFailure)
        assertTrue(
            "expected the reader failure to propagate, got ${failure.exceptionOrNull()}",
            failure.exceptionOrNull() is IOException,
        )
        assertEquals("batched inserts must roll back", 1, dao.countBatterySamples())
        assertEquals(999L, dao.allBatterySamples().single().timestampMillis)
        assertEquals("derived stats must not survive a rolled-back import", 0, dao.countBatteryStatsBuckets())
    }

    @Test
    fun previewCountsDuplicatesAndConflictsWithoutChangingAnything() = runBlocking {
        val now = System.currentTimeMillis()
        dao.insertBatterySample(sample(1_000L, 50))
        dao.insertReport(report(2_000L, "Original"))
        dao.insertMaintenanceAction(action(3_000L, "storage.scan"))
        dao.insertArchivedReports(
            listOf(
                ArchivedDiagnosticReportEntity(
                    originalId = 500L,
                    createdAtMillis = 4_000L,
                    title = "Archived report",
                    overallStatus = "OK",
                    reportJson = "{}",
                    reportText = "archived",
                    archivedAtMillis = 5_000L,
                ),
            ),
        )

        val bundle = BackupBundle(
            samples = listOf(sample(1_000L, 90), sample(1_001L, 91)),
            sessions = emptyList(),
            capacities = emptyList(),
            settings = mapOf("theme_mode" to "DARK"),
            reports = listOf(
                // Same identity and payload as the active row: duplicate.
                report(2_000L, "Original"),
                // Same identity, different payload: conflict, never overwritten.
                report(2_000L, "Different"),
                // New identity.
                report(2_001L, "Fresh"),
            ),
            maintenanceActions = listOf(
                action(3_000L, "storage.scan"),
                action(3_000L, "storage.scan").copy(title = "Conflicting scan"),
            ),
            archivedReports = listOf(
                ArchivedDiagnosticReportEntity(
                    originalId = 500L,
                    createdAtMillis = 4_000L,
                    title = "Archived report",
                    overallStatus = "OK",
                    reportJson = "{}",
                    reportText = "archived",
                    archivedAtMillis = 5_000L,
                ),
                ArchivedDiagnosticReportEntity(
                    originalId = 501L,
                    createdAtMillis = 4_100L,
                    title = "Fresh archived report",
                    overallStatus = "OK",
                    reportJson = "{}",
                    reportText = "fresh",
                    archivedAtMillis = 5_100L,
                ),
            ),
        )
        val csv = CsvBackup.encode(bundle)

        val preview = history.previewBackupStream(java.io.StringReader(csv))

        assertEquals(1, preview.samples)
        assertEquals(1, preview.reports)
        assertEquals(0, preview.actions)
        assertEquals(1, preview.archivedReports)
        assertEquals(0, preview.archivedActions)
        assertEquals(1, preview.settings)
        assertEquals(4, preview.duplicates)
        assertEquals(2, preview.conflicts)
        assertEquals(0, preview.malformed)

        // Preview is side-effect free: cancelling leaves the database untouched.
        assertEquals(1, dao.countBatterySamples())
        assertEquals(1, dao.allReports().size)
        assertEquals(1, dao.allMaintenanceActions().size)
        assertEquals(1, dao.countArchivedReports())
        assertEquals("Original", dao.allReports().single().title)

        // Confirm applies exactly the rows preview counted as new.
        val imported = history.importBackupStream(java.io.StringReader(csv))

        assertEquals(1, imported.counts.samples)
        assertEquals(1, imported.counts.reports)
        assertEquals(0, imported.counts.maintenanceActions)
        assertEquals(1, imported.counts.archivedReports)
        assertEquals(2, imported.counts.conflicts)
        assertEquals("DARK", imported.settings["theme_mode"])
        assertEquals(2, dao.countBatterySamples())
        assertEquals(2, dao.allReports().size)
        assertEquals(1, dao.allMaintenanceActions().size)
        assertEquals(2, dao.countArchivedReports())
        assertEquals(
            "a conflict must never overwrite the existing row",
            "Original",
            dao.allReports().first { it.createdAtMillis == 2_000L }.title,
        )
    }

    private suspend fun clearHistory() {
        dao.clearBatterySamples()
        dao.clearBatteryStatsBuckets()
        dao.clearSessions()
        dao.clearCapacitySamples()
        dao.clearReports()
        dao.clearMaintenanceActions()
        dao.deleteAllArchivedReports()
        dao.deleteAllArchivedMaintenanceActions()
    }

    private fun dropTriggers() {
        val raw = database.openHelper.writableDatabase
        raw.execSQL("DROP TRIGGER IF EXISTS pm_fail_archive_action")
        raw.execSQL("DROP TRIGGER IF EXISTS pm_ignore_archive_report")
    }

    private fun oldTimestamp(): Long =
        System.currentTimeMillis() - 400L * 24L * 60L * 60L * 1_000L

    private fun sample(timestampMillis: Long, percentage: Int) = BatterySampleEntity(
        timestampMillis = timestampMillis,
        percentage = percentage,
        currentMicroAmps = 100_000,
        voltageMillivolts = 4_000,
        temperatureCelsius = 30f,
        powerWatts = 0.4,
    )

    private fun report(timestampMillis: Long, title: String) = DiagnosticReportEntity(
        createdAtMillis = timestampMillis,
        title = title,
        overallStatus = "OK",
        reportJson = "{}",
        reportText = title,
    )

    private fun action(timestampMillis: Long, actionId: String) = MaintenanceActionEntity(
        performedAtMillis = timestampMillis,
        actionId = actionId,
        title = "Scan",
        detail = "detail",
        result = "completed",
    )

    /** Serves [prefix] for [limit] chars, then fails every read with an I/O error. */
    private class FailingReader(
        private val prefix: String,
        private val limit: Int,
    ) : Reader() {
        private var position = 0

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (position >= limit) throw IOException("injected read failure")
            val end = minOf(position + len, limit)
            val count = end - position
            for (index in 0 until count) {
                cbuf[off + index] = prefix[position + index]
            }
            position = end
            return count
        }

        override fun close() = Unit
    }
}
