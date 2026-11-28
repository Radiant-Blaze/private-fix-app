package com.privatefix.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 smoke/accessibility coverage: shell renders, settings is reachable by its
 * content description, and the first-run checklist can be completed without dialogs stacking.
 */
@RunWith(AndroidJUnit4::class)
class Phase1UiTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun shellAndSettingsAreReachable() {
        rule.waitForIdle()
        dismissFirstRunDialogs()

        rule.onNodeWithText("Phone Monitor").assertIsDisplayed()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Settings").assertIsDisplayed()
        rule.onNodeWithText("Appearance").assertIsDisplayed()
    }

    /** Orientation runs first, then the optional setup list; never both at once. */
    private fun dismissFirstRunDialogs() {
        if (rule.onAllNodesWithText("Skip").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithText("Skip").performClick()
            rule.waitForIdle()
        }
        if (rule.onAllNodesWithText("Finish setup").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithText("Done").performClick()
            rule.waitForIdle()
        }
    }
}
