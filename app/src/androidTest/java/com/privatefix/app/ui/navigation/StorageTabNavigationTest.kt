package com.privatefix.app.ui.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression for a reported bug: tapping the Storage primary destination opened
 * Settings. Tab selection used to restore the saved back stack of the tab, so a
 * Settings screen pushed from Storage Care came back on the next tab tap.
 *
 * The Storage tab must always land on Storage Care and never start a settings
 * intent of its own.
 */
@RunWith(AndroidJUnit4::class)
class StorageTabNavigationTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun storageTabOpensStorageCare() {
        rule.waitForIdle()
        dismissSetupChecklistIfPresent()

        rule.onNodeWithTag("nav-storage_care").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Storage Care").assertIsDisplayed()
        assertNoSettingsScreen()
    }

    @Test
    fun storageTabReturnsToStorageCareAfterVisitingSettings() {
        rule.waitForIdle()
        dismissSetupChecklistIfPresent()

        // Build the saved-state chain: Storage Care -> Settings -> Storage tab.
        rule.onNodeWithTag("nav-storage_care").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Storage Care").assertIsDisplayed()

        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Appearance").assertIsDisplayed()

        rule.onNodeWithTag("nav-storage_care").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Storage Care").assertIsDisplayed()
        assertNoSettingsScreen()
    }

    private fun assertNoSettingsScreen() {
        val settingsRows = rule.onAllNodesWithText("Appearance").fetchSemanticsNodes()
        assertTrue("the Storage tab must not open Settings", settingsRows.isEmpty())
    }

    private fun dismissSetupChecklistIfPresent() {
        val matches = rule.onAllNodesWithText("Finish setup").fetchSemanticsNodes()
        if (matches.isNotEmpty()) {
            rule.onNodeWithText("Done").performClick()
            rule.waitForIdle()
        }
    }
}
