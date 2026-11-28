package com.privatefix.app.features.settings

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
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
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.features.health.SystemAuditViewModel
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 103: the clear-history dialog only clears when the exact token `DELETE` is
 * typed, and the confirmed action removes local history while leaving the legacy
 * archive and unrelated preferences intact.
 *
 * The dialog and its gate live in [SettingsScreen]; the confirmed action is the
 * production [SystemAuditViewModel.clearLocalHistory] callback. The QA-package Room
 * database is disposable and cleared around every case.
 */
@RunWith(AndroidJUnit4::class)
class TypedDeleteTest {

    @get:Rule
    val rule = createComposeRule()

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
        settings.setRawRetentionDays(14)
    }

    @After
    fun tearDown() = runBlocking {
        clearHistory()
        settings.setRawRetentionDays(7)
    }

    @Test
    fun wrongTokenIsRejectedAndConfirmedDeleteClearsOnlyLocalHistory() = runBlocking {
        val now = System.currentTimeMillis()
        history.insertBatterySample(sample(now - 1_000L, 55))
        dao.insertSession(session(now - 2_000L))
        dao.insertCapacitySample(capacity(now - 3_000L))
        dao.insertReport(report(now - 4_000L, "Active report"))
        dao.insertMaintenanceAction(action(now - 5_000L, "active.scan"))
        dao.insertArchivedReports(
            listOf(archivedReport(701L, now - 6_000L, "Archived report")),
        )
        dao.insertArchivedMaintenanceActions(
            listOf(archivedAction(801L, now - 7_000L)),
        )
        assertTrue(dao.countBatteryStatsBuckets() > 0)
        assertEquals(14, settings.rawRetentionDays.first())

        var clearCalls = 0
        val auditViewModel = SystemAuditViewModel(application())
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT, dynamicColor = false) {
                SettingsScreen(
                    themeMode = ThemeMode.LIGHT,
                    onThemeModeChange = {},
                    dynamicColor = false,
                    onDynamicColorChange = {},
                    notificationsEnabled = false,
                    onNotificationsChange = {},
                    persistentBatteryNotificationEnabled = false,
                    onPersistentBatteryNotificationChange = {},
                    notificationFocus = NotificationFocus.BATTERY,
                    quietHoursEnabled = false,
                    quietHoursStartMinutes = 22 * 60,
                    quietHoursEndMinutes = 7 * 60,
                    onQuietHoursChange = { _, _, _ -> },
                    onNotificationFocusChange = {},
                    backgroundHistoryEnabled = false,
                    onBackgroundHistoryChange = {},
                    rawRetentionDays = 14,
                    onRawRetentionDaysChange = {},
                    batteryOptimizationIgnored = false,
                    notificationsGranted = false,
                    storageFolderSelected = false,
                    allFilesGranted = false,
                    onRequestMissingAccess = {},
                    onRequestNotifications = {},
                    onOpenBatterySettings = {},
                    autoAuditInterval = AutoAuditInterval.OFF,
                    onAutoAuditIntervalChange = {},
                    autoBackupInterval = AutoBackupInterval.DAILY,
                    onAutoBackupIntervalChange = {},
                    backupMessage = null,
                    onOpenPermissions = {},
                    onExportBackup = {},
                    onImportBackup = { _: Uri -> },
                    onClearHistory = {
                        clearCalls++
                        auditViewModel.clearLocalHistory()
                    },
                )
            }
        }

        // Narrow the settings list to the Local data section so its clear button is
        // reachable without depending on the full screen's scroll position.
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("clear")
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("Clear local history"))
        rule.onNodeWithText("Clear local history").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Clear local history?").assertIsDisplayed()

        val tokenField = rule.onAllNodes(
            hasSetTextAction() and hasAnyAncestor(isDialog()),
        ).onFirst()
        val confirm = rule.onNode(hasText("Clear") and hasAnyAncestor(isDialog()))

        // Lowercase is not the exact token.
        tokenField.performTextInput("delete")
        rule.waitForIdle()
        confirm.assertIsNotEnabled()
        assertEquals("a wrong token must not invoke the clear action", 0, clearCalls)
        assertEquals(1, dao.countBatterySamples())

        // Whitespace padding is also not the exact token.
        tokenField.performTextClearance()
        tokenField.performTextInput("DELETE ")
        rule.waitForIdle()
        confirm.assertIsNotEnabled()
        assertEquals(0, clearCalls)
        assertNotEquals(0, dao.countChargingSessions() + dao.countBatterySamples())

        // The exact token enables the action.
        tokenField.performTextClearance()
        tokenField.performTextInput("DELETE")
        rule.waitForIdle()
        confirm.assertIsEnabled()
        confirm.performClick()

        rule.waitUntil(20_000) {
            runBlocking {
                clearCalls == 1 &&
                    dao.countBatterySamples() == 0 &&
                    dao.countChargingSessions() == 0 &&
                    dao.allReports().isEmpty() &&
                    dao.allMaintenanceActions().isEmpty()
            }
        }
        rule.waitForIdle()

        assertEquals(0, dao.countBatterySamples())
        assertEquals(0, dao.countChargingSessions())
        assertEquals(0, dao.allCapacitySamples().size)
        assertEquals(0, dao.allReports().size)
        assertEquals(0, dao.allMaintenanceActions().size)
        assertEquals(0, dao.countBatteryStatsBuckets())

        // Archive rows and unrelated preferences are not part of "local history".
        assertEquals(1, dao.countArchivedReports())
        assertEquals(1, dao.countArchivedMaintenanceActions())
        assertEquals(14, settings.rawRetentionDays.first())
    }

    private fun application(): Application = ApplicationProvider.getApplicationContext()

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

    private fun session(timestampMillis: Long) = ChargingSessionEntity(
        startedAtMillis = timestampMillis,
        endedAtMillis = timestampMillis + 1_000L,
        startPercentage = 40,
        endPercentage = 60,
        durationMillis = 1_000L,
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

    private fun capacity(timestampMillis: Long) = BatteryCapacitySampleEntity(
        timestampMillis = timestampMillis,
        percentage = 50,
        chargeCounterMicroAmpHours = 2_000_000L,
        estimatedFullCapacityMah = 4_000f,
        method = "charge_counter",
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

    private fun archivedReport(originalId: Long, createdAtMillis: Long, title: String) =
        ArchivedDiagnosticReportEntity(
            originalId = originalId,
            createdAtMillis = createdAtMillis,
            title = title,
            overallStatus = "OK",
            reportJson = "{}",
            reportText = title,
            archivedAtMillis = System.currentTimeMillis(),
        )

    private fun archivedAction(originalId: Long, performedAtMillis: Long) =
        ArchivedMaintenanceActionEntity(
            originalId = originalId,
            performedAtMillis = performedAtMillis,
            actionId = "archived.scan",
            title = "Archived action",
            detail = "detail",
            result = "completed",
            archivedAtMillis = System.currentTimeMillis(),
        )
}
