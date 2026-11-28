package com.privatefix.app.features.settings

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 86: the settings search box filters whole sections, reports a no-match
 * state, and can be cleared and reused without losing the rest of the screen.
 */
@RunWith(AndroidJUnit4::class)
class SettingsSearchTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun searchFiltersSectionsAndRemainsUsable() {
        rule.setContent { TestSettingsScreen() }

        rule.onNodeWithText("Appearance").assertIsDisplayed()

        val search = rule.onNode(hasSetTextAction())
        search.performTextInput("backup")

        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Backup & restore"))
        rule.onNodeWithText("Backup & restore").assertIsDisplayed()
        rule.onNodeWithText("Appearance").assertDoesNotExist()
        rule.onNodeWithText("Notifications").assertDoesNotExist()
        rule.onNodeWithText("Privacy").assertDoesNotExist()

        // Clearing the query restores the unfiltered list and the field stays editable.
        rule.onNodeWithText("Clear").performClick()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Appearance"))
        rule.onNodeWithText("Appearance").assertIsDisplayed()
        rule.onNodeWithText("Clear").assertDoesNotExist()

        rule.onNode(hasSetTextAction()).performTextInput("theme")
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Appearance"))
        rule.onNodeWithText("Appearance").assertIsDisplayed()
        rule.onNodeWithText("Backup & restore").assertDoesNotExist()
    }

    @Test
    fun noMatchShowsMessageAndClearResetsIt() {
        rule.setContent { TestSettingsScreen() }

        rule.onNode(hasSetTextAction()).performTextInput("zzzz-no-such-setting")

        rule.onNodeWithText("No settings match \"zzzz-no-such-setting\".", substring = true)
            .assertIsDisplayed()
        rule.onNodeWithText("Appearance").assertDoesNotExist()

        rule.onNodeWithText("Clear").performClick()

        rule.onNodeWithText("No settings match", substring = true).assertDoesNotExist()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Appearance"))
        rule.onNodeWithText("Appearance").assertIsDisplayed()

        // The cleared field accepts a new query immediately.
        rule.onNode(hasSetTextAction()).performTextInput("backup")
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Backup & restore"))
        rule.onNodeWithText("Backup & restore").assertIsDisplayed()
    }

    @Test
    fun sectionKeywordSearchFindsExpectedSection() {
        rule.setContent { TestSettingsScreen() }

        rule.onNode(hasSetTextAction()).performTextInput("doze")
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Access check"))
        rule.onNodeWithText("Access check").assertIsDisplayed()
        rule.onNodeWithText("Appearance").assertDoesNotExist()

        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("csv")
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Backup & restore"))
        rule.onNodeWithText("Backup & restore").assertIsDisplayed()
    }

    /**
     * Item 75: one query resolves real controls inside more than one settings
     * group. "Doze" appears in both the Battery and Privacy groups, so the
     * result list must keep both groups and their controls instead of stopping
     * at the first matching section.
     */
    @Test
    fun searchFindsControlsAcrossGroups() {
        rule.setContent { TestSettingsScreen() }

        rule.onNodeWithText(
            "Search is scoped to Settings. Reports, archived history and Activity Timeline run",
            substring = true,
        ).assertIsDisplayed()

        rule.onNode(hasSetTextAction()).performTextInput("doze")

        rule.onNodeWithText("Battery").assertIsDisplayed()
        rule.onNodeWithText("Battery optimisation").assertIsDisplayed()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Privacy & security"))
        rule.onNodeWithText("Privacy & security").assertIsDisplayed()
        rule.onNodeWithText("Access check").assertIsDisplayed()
        rule.onNodeWithText("Appearance").assertDoesNotExist()
        rule.onNodeWithText("Categories").assertDoesNotExist()
        rule.onNodeWithText("Quiet hours").assertDoesNotExist()
        rule.onNodeWithText("About").assertDoesNotExist()
    }
}

@Composable
private fun TestSettingsScreen() {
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
            onClearHistory = {},
        )
    }
}
