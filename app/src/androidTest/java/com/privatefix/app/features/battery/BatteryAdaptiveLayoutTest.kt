package com.privatefix.app.features.battery

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max
import kotlin.math.min

/**
 * Item 83: Battery Lab keeps the original single scroll in Compact and splits
 * into a history/analysis navigation list plus a detail pane in Medium and
 * Expanded. Selection is saveable per destination and Back returns to Live.
 */
@RunWith(AndroidJUnit4::class)
class BatteryAdaptiveLayoutTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun compactWidthUsesSinglePane() {
        showBattery(widthDp = 400)

        rule.onNodeWithText("Battery Lab").assertIsDisplayed()
        rule.onNodeWithText("History & analysis").assertDoesNotExist()
        rule.onNodeWithText("History").assertDoesNotExist()
        rule.onNodeWithText("Live").assertDoesNotExist()
        rule.onNodeWithTag("battery-list-pane").assertDoesNotExist()
        rule.onNodeWithTag("battery-detail-pane").assertDoesNotExist()

        rule.onNodeWithTag("battery-compact-list")
            .performScrollToNode(hasText("Saved history"))
        rule.onNodeWithText("Saved history").assertIsDisplayed()
        rule.onNodeWithTag("battery-compact-list")
            .performScrollToNode(hasText("Analysis"))
        rule.onNodeWithText("Analysis").assertIsDisplayed()
    }

    @Test
    fun mediumWidthUsesListAndDetailPanes() {
        showBattery(widthDp = 700)

        rule.onNodeWithText("History & analysis").assertIsDisplayed()
        assertPanesAreSideBySide()
        rule.onNodeWithText("Battery state").assertIsDisplayed()
    }

    @Test
    fun expandedWidthUsesListAndDetailPanes() {
        showBattery(widthDp = 1000)

        rule.onNodeWithText("History & analysis").assertIsDisplayed()
        assertPanesAreSideBySide()
        rule.onNodeWithText("Live").assertIsDisplayed()
        rule.onNodeWithText("History").assertIsDisplayed()
    }

    @Test
    fun detailSelectionIsStableAndBackReturnsToLive() {
        showBattery(widthDp = 700)

        destination("History").performClick()
        destination("History").assertIsSelected()
        rule.onNodeWithText("Saved history").assertIsDisplayed()

        // Selecting another destination replaces the detail pane without losing
        // the list selection or the surrounding two-pane arrangement.
        destination("Sessions").performClick()
        destination("Sessions").assertIsSelected()
        rule.onNodeWithText("Analysis").assertIsDisplayed()
        rule.onNodeWithText("Saved history").assertDoesNotExist()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()

        destination("Live").assertIsSelected()
        rule.onNodeWithText("Battery state").assertIsDisplayed()
        rule.onNodeWithText("Analysis").assertDoesNotExist()
    }

    private fun destination(label: String) =
        rule.onAllNodes(hasText(label) and hasClickAction()).onFirst()

    private fun showBattery(widthDp: Int) {
        val windowWidthPx = InstrumentationRegistry.getInstrumentation()
            .targetContext
            .resources
            .displayMetrics
            .widthPixels
        rule.setContent {
            val baseDensity = LocalDensity.current
            val configuration = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = widthDp
            }
            val density = Density(
                density = windowWidthPx.toFloat() / widthDp,
                fontScale = baseDensity.fontScale,
            )
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalDensity provides density,
            ) {
                PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                    BatteryLabScreen(
                        uiState = DeviceDiagnosticsUiState(),
                        samples = emptyList(),
                        sessions = emptyList(),
                        capacitySamples = emptyList(),
                        batteryStats = emptyList(),
                        storedSamples = emptyList(),
                        activeSession = null,
                        onRefresh = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertPanesAreSideBySide() {
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag("battery-list-pane").fetchSemanticsNode().boundsInRoot
        val detail = rule.onNodeWithTag("battery-detail-pane").fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Navigation list should start on the left (list at ${list.left}, root ${root.width})",
            list.left < root.width * 0.4f,
        )
        assertTrue(
            "Detail pane should start on the right (detail at ${detail.left}, root ${root.width})",
            detail.left > root.width * 0.3f,
        )
        assertTrue(
            "Panes should share vertical space instead of stacking",
            max(list.top, detail.top) < min(list.bottom, detail.bottom),
        )
    }
}
