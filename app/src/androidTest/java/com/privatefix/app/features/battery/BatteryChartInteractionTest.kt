package com.privatefix.app.features.battery

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Items 116, 117 and 118: drive the real Battery Lab history workspace.
 *
 * The zoom window, pan gesture wiring, brush state and compare-period charts all live
 * inside `HistoryWorkspace`, which is private to `BatteryLabScreen`. Rendering the
 * public screen and injecting touch events is therefore the closest public-API path
 * to the production behaviour: no test copy of the window/clamp math is used, and the
 * observations come from the chart semantics and the screen's own selection text.
 *
 * Fixture layout (relative to a base captured just before composition):
 * - 144 dense 10-minute samples across the older 24 hours, always 90%.
 * - 48 sparse 30-minute samples across the newer 24 hours, always 10%.
 * The newest sample is at base-30 min, so historyEnd = newest + 60 s = base-29 min;
 * brush selections that run to the right edge must be clamped to that boundary and
 * never extend to "now".
 */
@RunWith(AndroidJUnit4::class)
class BatteryChartInteractionTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun panAfterZoomMovesWindowAndClampsAtBothBoundaries() {
        showBattery(denseAndSparseSamples())
        scrollToChart(ZOOM_24H)

        // Explicit zoom: the history workspace starts at 24 h and pan only applies in
        // the 24H range. Move the zoom slider to its "12 h" step (index 8).
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(8f) }
        rule.waitForIdle()
        scrollToChart(ZOOM_12H)
        rule.onNodeWithText(ZOOM_12H).assertExists()

        val initial = summary(ZOOM_12H)
        assertTrue(
            "The 12 h window must start over the newest sparse half of the fixture: $initial",
            sampleCount(initial) in 22..24,
        )
        assertEquals("Newest visible value must be the newest sparse sample: $initial", 57, latestPercent(initial))

        // Right boundary: dragging towards newer data cannot pass "now", so the visible
        // window (and its summary) must be unchanged rather than empty or shifted.
        pan(ZOOM_12H, older = false)
        val atNow = summary(ZOOM_12H)
        assertEquals("Panning newer than now must clamp the window at now", initial, atNow)

        // A full swipe towards older data changes the visible window: the newest
        // visible sample becomes older and its value drops.
        pan(ZOOM_12H, older = true)
        val moved = summary(ZOOM_12H)
        assertNotEquals("Panning older must change the visible window", atNow, moved)
        assertTrue(
            "The visible window must move back in time after panning older: $moved",
            latestPercent(moved) < latestPercent(atNow),
        )

        // Keep panning towards the oldest sample. The window start must clamp at the
        // oldest stored sample instead of continuing into empty pre-history, and the
        // chart must eventually report the empty remainder of the clamped window.
        var sawOldestData = false
        var reachedEmptyState = false
        val observed = mutableListOf(moved)
        repeat(10) {
            if (emptyWindowShown()) {
                reachedEmptyState = true
                return@repeat
            }
            if (!chartExists(ZOOM_12H)) return@repeat
            pan(ZOOM_12H, older = true)
            if (chartExists(ZOOM_12H)) {
                val current = summary(ZOOM_12H)
                observed += current
                if (current.contains("latest 90%")) sawOldestData = true
            } else {
                observed += "<no chart>"
            }
            if (emptyWindowShown()) reachedEmptyState = true
        }
        assertTrue(
            "Panning into saved history must reach the oldest 90% samples; observed=$observed",
            sawOldestData,
        )
        assertTrue(
            "Panning past the oldest sample must clamp at the stored timeline instead of " +
                "requesting data before it; the chart never reached the clamped boundary",
            reachedEmptyState,
        )

        // The clamped state is stable: no crash, no fabricated samples.
        rule.waitForIdle()
        rule.onNodeWithText(EMPTY_WINDOW_TEXT, substring = true).assertExists()
        rule.onAllNodes(
            hasContentDescription("Charge · $ZOOM_12H window chart with", substring = true),
        ).assertCountEquals(0)
    }

    @Test
    fun brushSelectionOrdersAndClampsTheInterval() {
        showBattery(denseAndSparseSamples())
        scrollToChart(ZOOM_24H)

        rule.onNodeWithText("Brush range").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Brush: on").assertExists()
        rule.onNodeWithText("Compare periods").assertIsNotEnabled()

        val firstVisible = BASE - 24 * HOUR + 30 * MINUTE
        val historyEnd = BASE - 29 * MINUTE
        val expectedSelection =
            "Selected ${formatDateTime(firstVisible)} – ${formatDateTime(historyEnd)} · 47 points"

        // Forward brush across the whole visible window. The right edge maps to "now",
        // which must be clamped to the last saved sample plus one minute.
        brush(ZOOM_24H) {
            swipe(Offset(2f, centerY), Offset(width.toFloat() - 2f, centerY), 250)
        }
        rule.waitForIdle()
        rule.onNodeWithText(expectedSelection).assertExists()
        rule.onNodeWithText("Clear range").assertExists()
        rule.onNodeWithText("Compare periods").assertIsEnabled()

        // A backwards brush must produce the same ordered, clamped interval.
        brush(ZOOM_24H) {
            swipe(Offset(width.toFloat() - 2f, centerY), Offset(2f, centerY), 250)
        }
        rule.waitForIdle()
        rule.onNodeWithText(expectedSelection).assertExists()

        // Clearing restores the unselected state and disables comparison again.
        rule.onNodeWithText("Clear range").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Clear range").assertCountEquals(0)
        rule.onNodeWithText("Compare periods").assertIsNotEnabled()
    }

    @Test
    fun comparePeriodsRendersSelectedAndPrecedingWindows() {
        showBattery(denseAndSparseSamples())
        scrollToChart(ZOOM_24H)
        brushWholeVisibleWindow()

        val firstVisible = BASE - 24 * HOUR + 30 * MINUTE
        val historyEnd = BASE - 29 * MINUTE
        rule.onNodeWithText(
            "Selected ${formatDateTime(firstVisible)} – ${formatDateTime(historyEnd)} · 47 points",
        ).assertExists()
        rule.onNodeWithText("Compare periods").performScrollTo().performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("PREVIOUS").fetchSemanticsNodes().isNotEmpty()
        }

        // The preceding window is the equal-duration interval immediately before the
        // selection. With this selection it spans [base-46h31m, base-23h30m), which
        // holds 135 dense samples plus one sparse sample.
        rule.onNode(
            hasContentDescription("Charge · previous chart with 136 samples", substring = true),
        ).assertExists()
        rule.onNode(
            hasContentDescription("Charge · selected chart with 47 samples", substring = true),
        ).assertExists()
        rule.onNodeWithText("PREVIOUS").assertExists()
        rule.onNodeWithText("SELECTED").assertExists()
        rule.onNodeWithText("Previous avg").assertExists()
        rule.onNodeWithText("Selected avg").assertExists()
    }

    @Test
    fun comparePeriodsReportsMissingPrecedingData() {
        // Only the visible 24 hours exist, so the equal-duration preceding window is
        // entirely before the stored timeline.
        showBattery(sparseOnlySamples())
        scrollToChart(ZOOM_24H)
        brushWholeVisibleWindow()

        val oldest = BASE - 24 * HOUR + 5 * MINUTE
        val historyEnd = oldest + 47 * 30 * MINUTE + MINUTE
        rule.onNodeWithText(
            "Selected ${formatDateTime(oldest)} – ${formatDateTime(historyEnd)} · 48 points",
        ).assertExists()
        rule.onNodeWithText("Compare periods").performScrollTo().performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText(
                "Not enough persisted points in both equal-duration periods to compare.",
            ).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText(
            "Not enough persisted points in both equal-duration periods to compare.",
        ).assertExists()
        rule.onAllNodes(
            hasContentDescription("Charge · previous chart with", substring = true),
        ).assertCountEquals(0)
        rule.onAllNodes(
            hasContentDescription("Charge · selected chart with", substring = true),
        ).assertCountEquals(0)
    }

    private fun showBattery(storedSamples: List<BatterySampleEntity>) {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                BatteryLabScreen(
                    uiState = DeviceDiagnosticsUiState(),
                    samples = emptyList(),
                    sessions = emptyList(),
                    capacitySamples = emptyList(),
                    batteryStats = emptyList(),
                    storedSamples = storedSamples,
                    activeSession = null,
                    onRefresh = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        rule.waitForIdle()
    }

    private fun scrollToChart(zoom: String) {
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(
            hasContentDescription("Charge · $zoom window chart with", substring = true),
        )
        rule.waitForIdle()
    }

    private fun chartExists(zoom: String): Boolean =
        rule.onAllNodes(
            hasContentDescription("Charge · $zoom window chart with", substring = true),
        ).fetchSemanticsNodes().isNotEmpty()

    private fun summary(zoom: String): String =
        rule.onNode(
            hasContentDescription("Charge · $zoom window chart with", substring = true),
        ).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString(" ")

    private fun emptyWindowShown(): Boolean =
        rule.onAllNodesWithText(EMPTY_WINDOW_TEXT, substring = true)
            .fetchSemanticsNodes().isNotEmpty()

    private fun pan(zoom: String, older: Boolean) {
        rule.onNode(
            hasContentDescription("Charge · $zoom window chart with", substring = true),
        ).performTouchInput {
            // One full-width move event per gesture. In this harness a multi-event
            // swipe delivered only its first fraction of the distance, so panning
            // would need dozens of swipes. A single move still drives the production
            // pan callback with the full drag distance.
            if (older) {
                // Finger moves right: the visible window slides back in time.
                down(Offset(2f, centerY))
                moveTo(Offset(width.toFloat() - 2f, centerY))
                up()
            } else {
                down(Offset(width.toFloat() - 2f, centerY))
                moveTo(Offset(2f, centerY))
                up()
            }
        }
        rule.waitForIdle()
    }

    private fun brush(zoom: String, gesture: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        rule.onNode(
            hasContentDescription("Charge · $zoom window chart with", substring = true),
        ).performTouchInput(gesture)
    }

    private fun brushWholeVisibleWindow() {
        rule.onNodeWithText("Brush range").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Brush: on").assertExists()
        brush(ZOOM_24H) {
            swipe(Offset(2f, centerY), Offset(width.toFloat() - 2f, centerY), 250)
        }
        rule.waitForIdle()
    }

    private fun sampleCount(description: String): Int =
        Regex("chart with (\\d+) samples").find(description)?.groupValues?.get(1)?.toInt()
            ?: throw AssertionError("Chart summary has no sample count: $description")

    private fun latestPercent(description: String): Int =
        Regex("latest (\\d+)%").find(description)?.groupValues?.get(1)?.toInt()
            ?: throw AssertionError("Chart summary has no latest percentage: $description")

    private fun sample(timestampMillis: Long, percentage: Int) = BatterySampleEntity(
        timestampMillis = timestampMillis,
        percentage = percentage,
        currentMicroAmps = null,
        voltageMillivolts = null,
        temperatureCelsius = null,
        powerWatts = null,
    )

    private fun denseAndSparseSamples(): List<BatterySampleEntity> = buildList {
        // Older 24 h: dense 10-minute series at a constant value.
        repeat(144) { index ->
            add(sample(BASE - 48 * HOUR + index * 10 * MINUTE, 90))
        }
        // Newer 24 h: sparse 30-minute series whose value encodes its age, so every
        // pan step is observable in the chart summary.
        repeat(48) { index ->
            add(sample(BASE - 24 * HOUR + index * 30 * MINUTE, 10 + index))
        }
    }

    private fun sparseOnlySamples(): List<BatterySampleEntity> = buildList {
        // Oldest sample sits five minutes after base-24h so the default 24h window
        // (which starts at "now - 24h") includes it. A full brush then starts exactly
        // at the stored timeline, leaving the preceding equal-duration window empty.
        val oldest = BASE - 24 * HOUR + 5 * MINUTE
        repeat(48) { index ->
            add(sample(oldest + index * 30 * MINUTE, 10 + index))
        }
    }

    private companion object {
        const val HOUR = 60L * 60L * 1000L
        const val MINUTE = 60L * 1000L
        const val ZOOM_12H = "12 h"
        const val ZOOM_24H = "24 h"
        const val EMPTY_WINDOW_TEXT = "No samples yet"

        // Captured before composition; composition observes a strictly later "now".
        val BASE = System.currentTimeMillis() - 5_000L
    }
}
