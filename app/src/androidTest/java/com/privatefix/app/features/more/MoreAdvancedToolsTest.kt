package com.privatefix.app.features.more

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
 * W1: diagnostics, reports, system health and archived history left the main bar
 * but must stay one row away in the More hub, with their routes intact.
 */
@RunWith(AndroidJUnit4::class)
class MoreAdvancedToolsTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun diagnosticsAndEvidenceOpenFromMore() {
        val opened = mutableListOf<Destination>()
        showMore { opened += it }

        listOf(
            "Diagnostics" to Destination.Diagnostics,
            "System Health" to Destination.SystemHealth,
            "Reports" to Destination.Reports,
            "Legacy History" to Destination.LegacyHistory,
        ).forEach { (label, destination) ->
            scrollTo(label)
            rule.onNodeWithText(label).performClick()
            rule.waitForIdle()
            assertEquals("$label row must open its screen", destination, opened.last())
        }

        assertEquals(
            listOf(
                Destination.Diagnostics,
                Destination.SystemHealth,
                Destination.Reports,
                Destination.LegacyHistory,
            ),
            opened,
        )
    }

    @Test
    fun deviceToolsStayInMore() {
        val opened = mutableListOf<Destination>()
        showMore { opened += it }

        scrollTo("Device Monitor")
        rule.onNodeWithText("Device Monitor").performClick()
        rule.waitForIdle()

        assertEquals(listOf(Destination.DeviceMonitor), opened)
    }

    private fun scrollTo(label: String) {
        rule.onNodeWithTag("more-list").performScrollToNode(hasText(label))
        rule.waitForIdle()
    }

    private fun showMore(onNavigate: (Destination) -> Unit) {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                MoreScreen(onNavigate = onNavigate)
            }
        }
        rule.waitForIdle()
    }
}
