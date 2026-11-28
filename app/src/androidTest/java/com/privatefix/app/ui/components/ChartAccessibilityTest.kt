package com.privatefix.app.ui.components

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.core.utils.formatClockTime
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Item 79: the chart summary semantics and the Previous/Next/Select point custom
 * actions must exist, and stepping the selection must change the announced state,
 * including at the newest and oldest sample boundaries.
 *
 * Why this drives the real accessibility tree instead of a Compose test rule:
 * compose-ui-test 1.9.0 pulls espresso-core 3.5.0, whose InputManagerEventInjection
 * strategy cannot initialise on this API 37 image (`InputManager.getInstance()` no
 * longer resolves), so every `createComposeRule` test fails in the framework's
 * Espresso idling hook before the test body runs. Reading AccessibilityNodeInfo and
 * invoking its custom actions is the same tree and the same action ids TalkBack uses,
 * so this still proves the accessibility contract rather than a test-only path.
 */
@RunWith(AndroidJUnit4::class)
class ChartAccessibilityTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var scenario: ActivityScenario<ComponentActivity>

    @Before
    fun launchChart() {
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { activity ->
            activity.setContent {
                PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                    Column(Modifier.fillMaxSize()) {
                        DetailedLineChart(
                            points = samplePoints(),
                            title = CHART_TITLE,
                            valueFormatter = ::percent,
                            lineColor = Color(0xFF2F6F3E),
                            modifier = Modifier.padding(16.dp),
                            minValue = 0.0,
                            maxValue = 100.0,
                        )
                    }
                }
            }
        }
        awaitChart()
    }

    @After
    fun closeChart() {
        scenario.close()
    }

    @Test
    fun chartExposesSummarySemanticsAndPointActions() {
        val chart = awaitChart()

        val summary = chart.contentDescription?.toString().orEmpty()
        assertTrue(
            "Summary must state the sample count: $summary",
            summary.contains("$CHART_TITLE chart with 4 samples"),
        )
        assertTrue(
            "Summary must state the value range: $summary",
            summary.contains("minimum 0%, maximum 100%, latest 87%"),
        )
        assertTrue(
            "Summary must point at the point actions: $summary",
            summary.contains("use the point actions to step through samples"),
        )

        assertEquals(
            "Latest point 4 of 4: 87% at ${clock(LAST)}",
            stateOf(chart),
        )

        val labels = chart.actionList.mapNotNull { it.label?.toString() }
        assertTrue(
            "Missing point actions; found $labels",
            labels.containsAll(listOf("Previous point", "Next point", "Select point")),
        )

        awaitNode("scrub instruction") {
            it.text?.toString() == "Tap or drag the plot to inspect a sample"
        }
    }

    @Test
    fun pointActionsMoveSelectionAndClampAtBoundaries() {
        assertEquals("Latest point 4 of 4: 87% at ${clock(LAST)}", stateOf(awaitChart()))

        // Next at the newest sample is clamped but still reports success.
        assertTrue("Next point action must report success", performChartAction("Next point"))
        awaitState("Point 4 of 4: 87% at ${clock(LAST)}")

        // Previous steps back one sample and the selection is announced.
        assertTrue("Previous point action must report success", performChartAction("Previous point"))
        awaitState("Point 3 of 4: 73% at ${clock(BASE + 120_000L)}")
        val selectedText = "Selected 73% at ${clock(BASE + 120_000L)}"
        awaitNode("selected point announcement") { it.text?.toString() == selectedText }

        // Walk down to the oldest sample, then confirm the boundary clamps.
        repeat(2) { assertTrue(performChartAction("Previous point")) }
        awaitState("Point 1 of 4: 42% at ${clock(BASE)}")
        assertTrue("Previous point at the first sample stays successful", performChartAction("Previous point"))
        assertEquals("Point 1 of 4: 42% at ${clock(BASE)}", stateOf(awaitChart()))

        // Select point returns to the newest sample.
        assertTrue("Select point action must report success", performChartAction("Select point"))
        awaitState("Point 4 of 4: 87% at ${clock(LAST)}")

        captureScreenshot("chart-selected-point")

        // The visible reset returns to the unselected summary.
        clickText("Latest")
        awaitState("Latest point 4 of 4: 87% at ${clock(LAST)}")
    }

    private fun clock(millis: Long): String = formatClockTime(context, millis)

    private fun stateOf(node: AccessibilityNodeInfo): String =
        node.stateDescription?.toString().orEmpty()

    private fun findNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        return findInTree(root, predicate)
    }

    private fun findInTree(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (predicate(node)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            findInTree(child, predicate)?.let { return it }
        }
        return null
    }

    private fun awaitNode(
        what: String,
        timeoutMs: Long = 10_000,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            findNode(predicate)?.let { return it }
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for $what")
    }

    private fun awaitChart(timeoutMs: Long = 10_000): AccessibilityNodeInfo =
        awaitNode("chart semantics", timeoutMs) {
            it.contentDescription?.contains("$CHART_TITLE chart with") == true
        }

    private fun awaitState(expected: String, timeoutMs: Long = 8_000): String {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = ""
        while (SystemClock.uptimeMillis() < deadline) {
            val chart = findNode {
                it.contentDescription?.contains("$CHART_TITLE chart with") == true
            }
            last = chart?.let(::stateOf).orEmpty()
            if (last == expected) return last
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Expected chart state '$expected' but last was '$last'")
    }

    private fun performChartAction(label: String): Boolean {
        val chart = awaitChart()
        val action = chart.actionList.firstOrNull { it.label?.toString() == label }
            ?: throw AssertionError(
                "Chart is missing custom action '$label'; found " +
                    chart.actionList.mapNotNull { it.label?.toString() },
            )
        return chart.performAction(action.id)
    }

    private fun clickText(text: String) {
        val node = awaitNode("clickable '$text'") {
            it.text?.toString() == text && it.isClickable
        }
        assertTrue(
            "Could not click '$text' through the accessibility tree",
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK),
        )
    }

    private fun captureScreenshot(name: String) {
        instrumentation.waitForIdleSync()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
            ?: throw AssertionError("uiAutomation.takeScreenshot() returned null")
        val dir = File(context.getExternalFilesDir(null), SCREENSHOT_DIR).apply { mkdirs() }
        val file = File(dir, "$name.png")
        FileOutputStream(file).use { out ->
            assertTrue(
                "Screenshot could not be encoded: ${file.absolutePath}",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out),
            )
        }
        assertTrue("Screenshot was empty: ${file.absolutePath}", file.length() > 1_000L)
        Log.i(SCREENSHOT_TAG, file.absolutePath)
    }
}

private const val CHART_TITLE = "Battery level"
private const val SCREENSHOT_DIR = "batch3-screenshots"
private const val SCREENSHOT_TAG = "Batch3Screenshots"
private const val BASE = 1_700_000_000_000L
private const val LAST = BASE + 180_000L

private fun percent(value: Double): String = "${value.roundToInt()}%"

private fun samplePoints(): List<ChartPoint> = listOf(
    ChartPoint(BASE, 42.0),
    ChartPoint(BASE + 60_000L, 61.0),
    ChartPoint(BASE + 120_000L, 73.0),
    ChartPoint(LAST, 87.0),
)
