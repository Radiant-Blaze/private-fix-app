package com.privatefix.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 82: the shared loading/empty/error treatments must preserve the caller's
 * exact copy, expose Retry only when a retry lambda is supplied, and never hide an
 * error behind a generic message.
 */
@RunWith(AndroidJUnit4::class)
class StateTreatmentTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun loadingStateAnnouncesTheExactSuppliedMessage() {
        val message = "Reading folder metadata. Nothing is uploaded."
        setStateContent { ConsoleLoadingState(message = message) }

        rule.onNodeWithContentDescription(message).assertIsDisplayed()
        rule.onAllNodesWithText(message).assertCountEquals(0)
    }

    @Test
    fun loadingStateWithTitleAnnouncesTitleAndMessageVerbatim() {
        setStateContent {
            ConsoleLoadingState(title = "Scan status", message = "Indexing 12 of 40 folders")
        }

        rule.onNodeWithContentDescription("Scan status. Indexing 12 of 40 folders")
            .assertIsDisplayed()
    }

    @Test
    fun emptyStateShowsTheExactTitleAndMessage() {
        val message = "No files matched the preview rules in the selected scope."
        setStateContent {
            ConsoleEmptyState(title = "No candidates in this scan", message = message)
        }

        rule.onNodeWithText("No candidates in this scan").assertIsDisplayed()
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onNodeWithText("Something went wrong", substring = true).assertDoesNotExist()
    }

    @Test
    fun errorWithoutRetryShowsTheMessageAndNoRetryButton() {
        val message = "Folder access expired. Rescan to continue."
        setStateContent { ConsoleErrorState(message = message) }

        rule.onNodeWithText("Error").assertIsDisplayed()
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onAllNodesWithText("Retry").assertCountEquals(0)
    }

    @Test
    fun errorWithRetryStaysVisibleAndInvokesTheSuppliedAction() {
        var retried = 0
        val message = "Folder access expired. Rescan to continue."
        setStateContent {
            ConsoleErrorState(message = message, onRetry = { retried += 1 })
        }

        rule.onNodeWithText("Error").assertIsDisplayed()
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onNodeWithText("Retry").assertIsDisplayed().performClick()

        assertEquals(1, retried)
        rule.onNodeWithText(message).assertIsDisplayed()
    }

    @Test
    fun errorIsAnnouncedPolitelyAndKeepsItsExactCopy() {
        val message = "Storage provider returned no readable documents."
        setStateContent { ConsoleErrorState(message = message) }

        val node = rule.onNodeWithText(message).fetchSemanticsNode()
        assertEquals(
            LiveRegionMode.Polite,
            node.config.getOrNull(SemanticsProperties.LiveRegion),
        )
        assertNull(node.config.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue(node.config.getOrNull(SemanticsProperties.Text).orEmpty().isNotEmpty())
    }

    private fun setStateContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                Column { content() }
            }
        }
        rule.waitForIdle()
    }
}

