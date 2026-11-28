package com.privatefix.app.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.MainActivity
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 87: the setup tour auto-shows once for a fresh state, pages forward and
 * back, can be skipped, records completion, and can be replayed from Settings.
 * Reduced motion must not stop page changes (item 81 feeds the same component).
 *
 * Only the disposable debug/QA package state is used; release data is untouched.
 */
@RunWith(AndroidJUnit4::class)
class SetupTourTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val repository: SettingsRepository
        get() = SettingsRepository(
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext,
        )

    @Before
    fun resetTourState() {
        runBlocking {
            repository.setReducedMotion(false)
            repository.setTourCompleted(true)
            repository.setSetupChecklistDismissed(true)
        }
        // Starting from tourCompleted=true guarantees no dialog leaks between cases.
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText("Step 1 of 5").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun firstRunTourShowsPagesThenFinishesAndPersistsCompletion() {
        runBlocking { repository.setTourCompleted(false) }

        waitForText("Welcome")
        rule.onNodeWithText("Step 1 of 5").assertIsDisplayed()

        rule.onNodeWithText("Next").performClick()
        waitForText("Step 2 of 5")
        rule.onNodeWithText("What it records").assertIsDisplayed()

        rule.onNodeWithText("Back").performClick()
        waitForText("Step 1 of 5")
        rule.onNodeWithText("Welcome").assertIsDisplayed()

        repeat(4) {
            rule.onNodeWithText("Next").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText("Step 5 of 5").assertIsDisplayed()
        rule.onNodeWithText("Done").performClick()

        waitForTextGone("Step 5 of 5")
        assertTrue(
            "finishing the tour must persist completion",
            runBlocking { repository.tourCompleted.first() },
        )
    }

    @Test
    fun skipDismissesTourAndPersistsCompletion() {
        runBlocking { repository.setTourCompleted(false) }

        waitForText("Welcome")
        rule.onNodeWithText("Skip").performClick()

        waitForTextGone("Step 1 of 5")
        assertTrue(
            "skipping the tour must persist completion",
            runBlocking { repository.tourCompleted.first() },
        )
    }

    @Test
    fun replayFromSettingsStartsAtFirstPage() {
        waitForText("Phone Monitor")

        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Appearance")

        rule.onNode(hasSetTextAction()).performTextInput("tour")
        rule.onNodeWithText("Replay setup tour").performScrollTo().performClick()

        waitForText("Welcome")
        rule.onNodeWithText("Step 1 of 5").assertIsDisplayed()

        rule.onNodeWithText("Next").performClick()
        waitForText("Step 2 of 5")
        rule.onNodeWithText("What it records").assertIsDisplayed()

        rule.onNodeWithText("Skip").performClick()
        waitForTextGone("Step 2 of 5")
    }

    @Test
    fun reducedMotionDoesNotBreakTourPageNavigation() {
        runBlocking { repository.setReducedMotion(true) }
        assertTrue(runBlocking { repository.reducedMotion.first() })

        waitForText("Phone Monitor")
        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Appearance")

        rule.onNode(hasSetTextAction()).performTextInput("tour")
        rule.onNodeWithText("Replay setup tour").performScrollTo().performClick()
        waitForText("Welcome")
        rule.onNodeWithText("Step 1 of 5").assertIsDisplayed()

        rule.onNodeWithText("Next").performClick()
        waitForText("Step 2 of 5")
        rule.onNodeWithText("Next").performClick()
        waitForText("Step 3 of 5")
        rule.onNodeWithText("Permissions are optional").assertIsDisplayed()

        rule.onNodeWithText("Back").performClick()
        waitForText("Step 2 of 5")
        rule.onNodeWithText("What it records").assertIsDisplayed()

        rule.onNodeWithText("Skip").performClick()
        waitForTextGone("Step 2 of 5")
        assertTrue(
            "reduced motion is not cleared by the tour",
            runBlocking { repository.reducedMotion.first() },
        )
    }

    private fun waitForText(text: String) {
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTextGone(text: String) {
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}
