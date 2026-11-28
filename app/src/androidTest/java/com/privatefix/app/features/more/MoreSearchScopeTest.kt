package com.privatefix.app.features.more

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 75: cross-domain search is explicit and scoped. The More hub offers one
 * row per real search surface and navigates to the screen that owns the data
 * instead of presenting a merged omnibox.
 */
@RunWith(AndroidJUnit4::class)
class MoreSearchScopeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun scopedSearchRowsDescribeTheirOwnData() {
        showMore()

        rule.onNodeWithText("Search by scope").assertIsDisplayed()

        reveal("Search settings")
        rule.onNodeWithText("Search settings").assertIsDisplayed()
        rule.onNodeWithText("Settings controls only", substring = true).assertIsDisplayed()

        reveal("Search reports")
        rule.onNodeWithText("Search reports").assertIsDisplayed()
        rule.onNodeWithText("Saved audit reports and local history", substring = true)
            .assertIsDisplayed()

        reveal("Search history")
        rule.onNodeWithText("Search history").assertIsDisplayed()
        rule.onNodeWithText("Archived report and action history", substring = true)
            .assertIsDisplayed()

        reveal("Search activity")
        rule.onNodeWithText("Search activity").assertIsDisplayed()
        rule.onNodeWithText("Timeline events by type and text", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun searchRowsNavigateToTheOwningScreen() {
        val opened = mutableListOf<Destination>()
        showMore(onNavigate = { opened += it })

        reveal("Search settings")
        rule.onNodeWithText("Search settings").performClick()
        reveal("Search reports")
        rule.onNodeWithText("Search reports").performClick()
        reveal("Search history")
        rule.onNodeWithText("Search history").performClick()
        reveal("Search activity")
        rule.onNodeWithText("Search activity").performClick()

        assertEquals(
            listOf(
                Destination.Settings,
                Destination.Reports,
                Destination.LegacyHistory,
                Destination.Timeline,
            ),
            opened,
        )
    }

    private fun reveal(text: String) {
        rule.onNodeWithTag("more-list").performScrollToNode(hasText(text))
        rule.waitForIdle()
    }

    private fun showMore(onNavigate: (Destination) -> Unit = {}) {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                MoreScreen(onNavigate = onNavigate)
            }
        }
        rule.waitForIdle()
    }
}
