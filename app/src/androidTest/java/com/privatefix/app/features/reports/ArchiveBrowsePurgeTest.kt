package com.privatefix.app.features.reports

import android.app.Application
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.data.local.PhoneMonitorDao
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.RetentionPolicy
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsViewModel
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Items 20, 21 and 31: archive browse/filter/restore, archive purge/clear, and the
 * raw-sample retention preference driving pruning.
 *
 * [HistoryRepository] resolves the Room database through [PhoneMonitorDatabase.get]
 * without an injection seam, so these tests use the disposable debug QA package
 * (`com.privatefix.app.qa`) database and clear every history table around each case.
 * The release install is never touched.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveBrowsePurgeTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: PhoneMonitorDatabase
    private lateinit var dao: PhoneMonitorDao
    private lateinit var history: HistoryRepository

    @Before
    fun setUp() = runBlocking {
        database = PhoneMonitorDatabase.get(context)
        dao = database.dao()
        history = HistoryRepository(context)
        clearHistory()
    }

    @After
    fun tearDown() = runBlocking {
        clearHistory()
        SettingsRepository(context).setRawRetentionDays(7)
    }

    // ---- Item 20 ----------------------------------------------------------------

    @Test
    fun emptyArchiveShowsEmptyStateForBothTabs() {
        val viewModel = LegacyHistoryViewModel(application())
        setArchiveScreen(viewModel)
        waitForLoaded(viewModel, expectedReports = 0)

        rule.onNodeWithText("0 archived reports · 0 archived actions").assertIsDisplayed()
        scrollArchiveTo("No archived reports match the filters.")
        rule.onNodeWithText("No archived reports match the filters.").assertIsDisplayed()

        scrollArchiveTo("Repair actions")
        rule.onNodeWithText("Repair actions").performClick()
        rule.waitForIdle()
        scrollArchiveTo("No archived repair actions match the filters.")
        rule.onNodeWithText("No archived repair actions match the filters.").assertIsDisplayed()
    }

    @Test
    fun populatedArchiveBrowsesFiltersAndRestores() = runBlocking {
        val now = System.currentTimeMillis()
        val day = DAY_MILLIS
        val alphaId = dao.insertArchivedReports(
            listOf(
                archivedReport(
                    originalId = 101L,
                    createdAtMillis = now - 40L * day,
                    title = "Old report alpha",
                    status = "HEALTHY",
                ),
            ),
        ).single()
        dao.insertArchivedReports(
            listOf(
                archivedReport(
                    originalId = 102L,
                    createdAtMillis = now - 2L * day,
                    title = "Recent report beta",
                    status = "WARNING",
                ),
            ),
        )
        dao.insertArchivedReports(
            listOf(
                archivedReport(
                    originalId = 103L,
                    createdAtMillis = now - 500L * day,
                    title = "Ancient report gamma",
                    status = "CRITICAL",
                ),
            ),
        )
        dao.insertArchivedMaintenanceActions(
            listOf(
                archivedAction(
                    originalId = 201L,
                    performedAtMillis = now - 5L * day,
                    actionId = "storage.scan",
                    title = "Rollback check",
                ),
            ),
        )

        val viewModel = LegacyHistoryViewModel(application())
        setArchiveScreen(viewModel)
        waitForLoaded(viewModel, expectedReports = 3)

        rule.onNodeWithText("3 archived reports · 1 archived action").assertIsDisplayed()

        // Browse each row and prove the text filter narrows the list.
        search("alpha")
        scrollArchiveTo("Old report alpha")
        rule.onNodeWithText("Old report alpha").assertIsDisplayed()
        rule.onNodeWithText("Recent report beta").assertDoesNotExist()
        rule.onNodeWithText("Ancient report gamma").assertDoesNotExist()

        search("beta")
        scrollArchiveTo("Recent report beta")
        rule.onNodeWithText("Recent report beta").assertIsDisplayed()
        rule.onNodeWithText("Old report alpha").assertDoesNotExist()

        search("gamma")
        scrollArchiveTo("Ancient report gamma")
        rule.onNodeWithText("Ancient report gamma").assertIsDisplayed()
        rule.onNodeWithText("Recent report beta").assertDoesNotExist()

        // A query that matches nothing proves the filter actually removes rows.
        search("no-such-report")
        scrollArchiveTo("No archived reports match the filters.")
        rule.onNodeWithText("No archived reports match the filters.").assertIsDisplayed()

        // Date filter: only the two-day-old report is inside "Last 30 days".
        search("")
        scrollArchiveTo("Last 30 days")
        rule.onNodeWithText("Last 30 days").performClick()
        rule.waitForIdle()
        scrollArchiveTo("Recent report beta")
        rule.onNodeWithText("Recent report beta").assertIsDisplayed()
        rule.onNodeWithText("Old report alpha").assertDoesNotExist()
        rule.onNodeWithText("Ancient report gamma").assertDoesNotExist()

        scrollArchiveTo("All time")
        rule.onNodeWithText("All time").performClick()
        rule.waitForIdle()

        // Status filter: only the healthy report remains.
        scrollArchiveTo("Healthy")
        rule.onAllNodes(
            hasText("Healthy") and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox),
        ).onFirst().performClick()
        rule.waitForIdle()
        scrollArchiveTo("Old report alpha")
        rule.onNodeWithText("Old report alpha").assertIsDisplayed()
        rule.onNodeWithText("Recent report beta").assertDoesNotExist()
        rule.onNodeWithText("Ancient report gamma").assertDoesNotExist()

        scrollArchiveTo("All")
        rule.onNodeWithText("All").performClick()
        rule.waitForIdle()

        // Restore the report that is far older than the retention window through the
        // real screen action, then prove it stays in active history even after a new
        // archival pass (the archive copy is intentionally non-destructive).
        search("gamma")
        scrollArchiveTo("Ancient report gamma")
        rule.onNodeWithText("Ancient report gamma").performClick()
        rule.waitForIdle()
        scrollArchiveTo("Restore to active history")
        rule.onNodeWithText("Restore to active history").performClick()
        rule.waitUntil(15_000) {
            runBlocking { dao.reportByTimestamp(now - 500L * day) } != null
        }
        val restored = runBlocking { dao.reportByTimestamp(now - 500L * day) }
        assertNotNull("restoring an archived report must create an active row", restored)
        assertEquals("Ancient report gamma", restored!!.title)
        assertEquals("archival must keep its copy", 3, dao.countArchivedReports())

        val secondRepository = HistoryRepository(context)
        secondRepository.archiveExpiredHistory(months = 12)
        assertNotNull(
            "a restored old report must remain active instead of being re-archived",
            dao.reportByTimestamp(now - 500L * day),
        )

        // Restore a repair action through its dialog and verify the active row.
        search("")
        scrollArchiveTo("Repair actions")
        rule.onNodeWithText("Repair actions").performClick()
        rule.waitForIdle()
        scrollArchiveTo("Rollback check")
        rule.onNodeWithText("Rollback check").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Restore") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(15_000) {
            runBlocking { dao.maintenanceActionByKey(now - 5L * day, "storage.scan") } != null
        }
        assertNotNull(dao.maintenanceActionByKey(now - 5L * day, "storage.scan"))
        assertEquals(
            "restoring a repair action must not delete the archive copy",
            1,
            dao.countArchivedMaintenanceActions(),
        )
        assertTrue("the seeded archive row had a valid id", alphaId > 0)
    }

    // ---- Item 21 ----------------------------------------------------------------

    @Test
    fun purgeBoundariesDeleteOnlyTargetRowsAndClearArchiveKeepsActiveHistory() = runBlocking {
        val now = System.currentTimeMillis()
        val activeReportId = dao.insertReport(report(now - 1_000, "Active report"))
        val activeActionId = dao.insertMaintenanceAction(action(now - 2_000, "active.scan"))
        dao.insertSession(session(now - 3_000))
        history.insertBatterySample(sample(now - 4_000, 55))
        dao.insertCapacitySample(capacity(now - 5_000))

        val reportA = dao.insertArchivedReports(
            listOf(archivedReport(301L, now - 10_000, "Archive A", "OK")),
        ).single()
        val reportB = dao.insertArchivedReports(
            listOf(archivedReport(302L, now - 11_000, "Archive B", "OK")),
        ).single()
        val actionA = dao.insertArchivedMaintenanceActions(
            listOf(archivedAction(401L, now - 12_000, "action.a", "Action A")),
        ).single()
        val actionB = dao.insertArchivedMaintenanceActions(
            listOf(archivedAction(402L, now - 13_000, "action.b", "Action B")),
        ).single()

        // Empty and unknown-id purges are no-ops at the boundary.
        assertEquals(0, history.deleteArchivedReports(emptySet()))
        assertEquals(0, history.deleteArchivedMaintenanceActions(emptySet()))
        assertEquals(0, history.deleteArchivedReports(setOf(Long.MAX_VALUE)))
        assertEquals(0, history.deleteArchivedMaintenanceActions(setOf(Long.MIN_VALUE)))
        assertEquals(2, dao.countArchivedReports())
        assertEquals(2, dao.countArchivedMaintenanceActions())

        // Deleting one report leaves the other archive rows, the other category, and
        // active history untouched.
        assertEquals(1, history.deleteArchivedReports(setOf(reportA)))
        assertNull(dao.archivedReportById(reportA))
        assertNotNull(dao.archivedReportById(reportB))
        assertEquals(2, dao.countArchivedMaintenanceActions())
        assertNotNull(dao.reportById(activeReportId))
        assertNotNull(dao.maintenanceActionById(activeActionId))
        assertEquals(1, dao.countBatterySamples())
        assertEquals(1, dao.countChargingSessions())
        assertEquals(1, dao.allCapacitySamples().size)

        assertEquals(1, history.deleteArchivedMaintenanceActions(setOf(actionA)))
        assertNull(dao.archivedMaintenanceActionById(actionA))
        assertNotNull(dao.archivedMaintenanceActionById(actionB))

        // Clear archive removes every remaining archived row and reports the count.
        assertEquals(2, history.clearArchive())
        assertEquals(0, dao.countArchivedReports())
        assertEquals(0, dao.countArchivedMaintenanceActions())
        assertEquals("an empty archive clears to zero", 0, history.clearArchive())

        // Unrelated active history and derived stats survive the purge.
        assertNotNull(dao.reportById(activeReportId))
        assertNotNull(dao.maintenanceActionById(activeActionId))
        assertEquals(1, dao.countBatterySamples())
        assertEquals(1, dao.countChargingSessions())
        assertEquals(1, dao.allCapacitySamples().size)
        assertTrue("inserting a raw sample also built aggregate buckets", dao.countBatteryStatsBuckets() > 0)
    }

    @Test
    fun userFacingSelectedDeleteAndClearArchiveKeepActiveHistory() = runBlocking {
        val now = System.currentTimeMillis()
        val activeReportId = dao.insertReport(report(now - 1_000, "Active report"))
        val activeActionId = dao.insertMaintenanceAction(action(now - 2_000, "active.scan"))
        dao.insertSession(session(now - 3_000))
        history.insertBatterySample(sample(now - 4_000, 55))
        dao.insertCapacitySample(capacity(now - 5_000))
        dao.insertArchivedReports(
            listOf(
                archivedReport(501L, now - 10_000, "Purge one", "OK"),
                archivedReport(502L, now - 11_000, "Purge two", "OK"),
            ),
        )
        dao.insertArchivedMaintenanceActions(
            listOf(
                archivedAction(601L, now - 12_000, "action.c", "Clear me one"),
                archivedAction(602L, now - 13_000, "action.d", "Clear me two"),
            ),
        )

        val viewModel = LegacyHistoryViewModel(application())
        setArchiveScreen(viewModel)
        waitForLoaded(viewModel, expectedReports = 2)

        // Select every visible archived report and delete the selection via the UI.
        rule.onNodeWithText("Select visible").performClick()
        rule.onNodeWithText("Delete selected (2)").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(15_000) { runBlocking { dao.countArchivedReports() } == 0 }
        assertEquals(2, dao.countArchivedMaintenanceActions())
        assertNotNull("active reports are not part of an archive purge", dao.reportById(activeReportId))

        // Clear the remaining archive and verify only archive rows are removed.
        rule.onNodeWithText("Clear archive").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Clear archive") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(15_000) { runBlocking { dao.countArchivedMaintenanceActions() } == 0 }

        assertNotNull(dao.reportById(activeReportId))
        assertNotNull(dao.maintenanceActionById(activeActionId))
        assertEquals(1, dao.countBatterySamples())
        assertEquals(1, dao.countChargingSessions())
        assertEquals(1, dao.allCapacitySamples().size)
    }

    // ---- Item 31 ----------------------------------------------------------------

    @Test
    fun archiveCutoffIsStrictCalendarMonthBoundary() = runBlocking {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 25, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val cutoff = RetentionPolicy.cutoffMillis(now, 12)
        val atCutoff = dao.insertReport(report(cutoff, "Exactly at cutoff"))
        val olderId = dao.insertReport(report(cutoff - 1L, "One millisecond older"))
        val recentId = dao.insertReport(report(now - 1_000L, "Recent"))

        val result = history.archiveExpiredHistory(months = 12, nowMillis = now)

        assertEquals(1, result.reports)
        assertNotNull("the cutoff instant is inside the retention window", dao.reportById(atCutoff))
        assertNull("only rows strictly older than the cutoff are archived", dao.reportById(olderId))
        assertNotNull(dao.reportById(recentId))
        val archived = dao.allArchivedReports().single()
        assertEquals(olderId, archived.originalId)
        assertEquals(cutoff - 1L, archived.createdAtMillis)
    }

    private fun setArchiveScreen(viewModel: LegacyHistoryViewModel) {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT, dynamicColor = false) {
                LegacyHistoryScreen(onBack = {}, viewModel = viewModel)
            }
        }
    }

    private fun waitForLoaded(viewModel: LegacyHistoryViewModel, expectedReports: Int) {
        rule.waitUntil(15_000) {
            val state = viewModel.state.value
            !state.isLoading && state.totalReports == expectedReports &&
                state.error == null
        }
        rule.waitForIdle()
    }

    private fun search(query: String) {
        scrollArchiveTo("Search archive")
        val field = rule.onAllNodes(hasSetTextAction()).onFirst()
        field.performTextClearance()
        if (query.isNotEmpty()) field.performTextInput(query)
        rule.waitForIdle()
    }

    /**
     * Scrolls the screen's vertical LazyColumn to a node. Off-screen lazy items are
     * not in the semantics tree until scrolled in, so assertions and clicks must
     * bring them into view first.
     */
    private fun scrollArchiveTo(text: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasText(text))
        rule.waitForIdle()
    }

    private fun application(): Application =
        ApplicationProvider.getApplicationContext()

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

    private fun archivedReport(
        originalId: Long,
        createdAtMillis: Long,
        title: String,
        status: String,
    ) = ArchivedDiagnosticReportEntity(
        originalId = originalId,
        createdAtMillis = createdAtMillis,
        title = title,
        overallStatus = status,
        reportJson = "{}",
        reportText = title,
        archivedAtMillis = System.currentTimeMillis(),
    )

    private fun archivedAction(
        originalId: Long,
        performedAtMillis: Long,
        actionId: String,
        title: String,
    ) = ArchivedMaintenanceActionEntity(
        originalId = originalId,
        performedAtMillis = performedAtMillis,
        actionId = actionId,
        title = title,
        detail = "detail",
        result = "completed",
        archivedAtMillis = System.currentTimeMillis(),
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

    private fun session(timestampMillis: Long) = ChargingSessionEntity(
        startedAtMillis = timestampMillis,
        endedAtMillis = timestampMillis + 1_000,
        startPercentage = 40,
        endPercentage = 60,
        durationMillis = 1_000,
        source = "usb",
        averageCurrentMicroAmps = 100_000,
        minVoltageMillivolts = 4_000,
        maxVoltageMillivolts = 4_200,
        averageVoltageMillivolts = 4_100,
        minTemperatureCelsius = 30f,
        maxTemperatureCelsius = 31f,
        averagePowerWatts = 0.4f,
        peakPowerWatts = 0.5f,
        observedOnly = false,
    )

    private fun sample(timestampMillis: Long, percentage: Int) = BatterySampleEntity(
        timestampMillis = timestampMillis,
        percentage = percentage,
        currentMicroAmps = 100_000,
        voltageMillivolts = 4_000,
        temperatureCelsius = 30f,
        powerWatts = 0.4,
    )

    private fun capacity(timestampMillis: Long) = BatteryCapacitySampleEntity(
        timestampMillis = timestampMillis,
        percentage = 50,
        chargeCounterMicroAmpHours = 2_000_000,
        estimatedFullCapacityMah = 4_000f,
        method = "charge_counter",
    )

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1_000L
    }
}

/**
 * Item 31: a changed raw-sample retention preference drives the real pruning loop in
 * [DeviceDiagnosticsViewModel]; the default seven days would have removed the eight-day
 * sample that a thirty-day preference must retain.
 */
@RunWith(AndroidJUnit4::class)
class RawRetentionPruningTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dao: PhoneMonitorDao
    private lateinit var history: HistoryRepository
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() = runBlocking {
        dao = PhoneMonitorDatabase.get(context).dao()
        history = HistoryRepository(context)
        settings = SettingsRepository(context)
        clearHistory()
    }

    @After
    fun tearDown() = runBlocking {
        clearHistory()
        settings.setRawRetentionDays(7)
    }

    @Test
    fun thirtyDayPreferenceKeepsEightDaySampleAndPrunesFortyDaySample() = runBlocking {
        settings.setRawRetentionDays(30)
        assertEquals(30, settings.rawRetentionDays.first())

        val now = System.currentTimeMillis()
        val fortyDaysOld = now - 40L * DAY_MILLIS
        val eightDaysOld = now - 8L * DAY_MILLIS
        history.insertBatterySample(sample(fortyDaysOld, 10))
        history.insertBatterySample(sample(eightDaysOld, 20))
        assertEquals(2, dao.countBatterySamples())

        val viewModel = DeviceDiagnosticsViewModel(
            ApplicationProvider.getApplicationContext<Application>(),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val uiJob = scope.launch { viewModel.uiState.collect {} }
        var trackingJob: kotlinx.coroutines.Job? = null
        try {
            withTimeout(20_000) {
                while (viewModel.uiState.value.battery == null) delay(100)
            }
            // StateFlow.first() would return the initial Unit without starting the
            // upstream loop, so collect until the prune is visible in Room.
            trackingJob = scope.launch { viewModel.persistedSampleTracking.collect {} }
            withTimeout(20_000) {
                while (dao.allBatterySamples().any { it.timestampMillis == fortyDaysOld }) {
                    delay(100)
                }
            }
        } finally {
            trackingJob?.cancel()
            uiJob.cancel()
            scope.cancel()
        }

        val remaining = dao.allBatterySamples().map { it.timestampMillis }
        assertTrue(
            "a 40-day sample is older than the 30-day preference and must be pruned",
            remaining.none { it == fortyDaysOld },
        )
        assertTrue(
            "an 8-day sample is inside the 30-day preference and must be kept",
            remaining.any { it == eightDaysOld },
        )
    }

    @Test
    fun rawRetentionPreferenceRejectsUnsupportedValues() = runBlocking {
        settings.setRawRetentionDays(14)
        assertEquals(14, settings.rawRetentionDays.first())
        settings.setRawRetentionDays(10)
        assertEquals("only 7, 14 and 30 days are selectable", 14, settings.rawRetentionDays.first())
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

    private fun sample(timestampMillis: Long, percentage: Int) = BatterySampleEntity(
        timestampMillis = timestampMillis,
        percentage = percentage,
        currentMicroAmps = 100_000,
        voltageMillivolts = 4_000,
        temperatureCelsius = 30f,
        powerWatts = 0.4,
    )

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1_000L
    }
}
