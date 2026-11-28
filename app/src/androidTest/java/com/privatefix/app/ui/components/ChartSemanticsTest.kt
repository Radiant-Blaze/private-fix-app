package com.privatefix.app.ui.components

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import kotlin.math.roundToInt

/**
 * Chart semantics contract for the shared chart family: every plot states its
 * sample count, range and latest value in the content description; the selected
 * point is reported through the state description; and custom actions step the
 * selection without colour being the only cue.
 *
 * The tree is driven through AccessibilityNodeInfo for the same reason as
 * ChartAccessibilityTest: compose-ui-test's Espresso injection strategy cannot
 * initialise on this API 37 image, while AccessibilityNodeInfo is exactly what
 * TalkBack consumes (and the action ids it invokes are the same custom actions).
 */
@RunWith(AndroidJUnit4::class)
class ChartSemanticsTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var scenario: ActivityScenario<ComponentActivity>

    @Before
    fun launchHost() {
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
    }

    @After
    fun closeHost() {
        scenario.close()
    }

    @Test
    fun lineChartStatesSummaryAndStepsThroughPoints() {
        setContent {
            LineChart(
                points = samplePoints(),
                minValue = 0.0,
                maxValue = 100.0,
                lineColor = Color(0xFF2F6F3E),
                modifier = Modifier.padding(16.dp),
                valueFormatter = ::percent,
            )
        }

        val chart = awaitNode("line chart summary") {
            it.contentDescription?.startsWith("Trend chart, 4 samples") == true
        }
        val summary = chart.contentDescription.toString()
        assertTrue("Summary must state the latest value: $summary", summary.contains("latest 87%"))
        assertTrue("Summary must state the minimum: $summary", summary.contains("minimum 42%"))
        assertTrue("Summary must state the maximum: $summary", summary.contains("maximum 87%"))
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

        assertTrue("Previous point must report success", performAction(chart, "Previous point"))
        awaitState("Point 3 of 4: 73% at ${clock(BASE + 120_000L)}")
        assertTrue("Next point must report success", performAction(awaitChart(), "Next point"))
        awaitState("Point 4 of 4: 87% at ${clock(LAST)}")

        repeat(2) { assertTrue(performAction(awaitChart(), "Previous point")) }
        awaitState("Point 2 of 4: 61% at ${clock(BASE + 60_000L)}")
        assertTrue(performAction(awaitChart(), "Previous point"))
        awaitState("Point 1 of 4: 42% at ${clock(BASE)}")
        assertTrue(
            "Previous point at the first sample must still report success",
            performAction(awaitChart(), "Previous point"),
        )
        assertEquals("Point 1 of 4: 42% at ${clock(BASE)}", stateOf(awaitChart()))

        assertTrue(performAction(awaitChart(), "Select point"))
        awaitState("Point 4 of 4: 87% at ${clock(LAST)}")
    }

    @Test
    fun normalizedChartStepsTenPercentAndAnnouncesValues() {
        setContent {
            NormalizedComparisonChart(
                series = listOf(
                    NormalizedSeriesSpec(
                        label = "Charge",
                        points = listOf(NormalizedPoint(0.0, 42.0), NormalizedPoint(1.0, 87.0)),
                        color = Color(0xFF2F6F3E),
                    ),
                    NormalizedSeriesSpec(
                        label = "Temperature",
                        points = listOf(NormalizedPoint(0.0, 30.0), NormalizedPoint(1.0, 45.0)),
                        color = Color(0xFFB3261E),
                    ),
                ),
                title = COMPARISON_TITLE,
                valueFormatter = ::percent,
                minValue = 0.0,
                maxValue = 100.0,
                modifier = Modifier.padding(16.dp),
            )
        }

        val chart = awaitNode("normalized chart summary") {
            it.contentDescription?.startsWith(COMPARISON_TITLE) == true
        }
        val summary = chart.contentDescription.toString()
        assertTrue("Summary must state the axis range: $summary", summary.contains("Y axis 0% to 100%"))
        assertTrue("Summary must state sample counts: $summary", summary.contains("4 samples across 2 series"))

        assertEquals("No point selected", stateOf(chart))
        val labels = chart.actionList.mapNotNull { it.label?.toString() }
        assertTrue(
            "Missing ten-percent actions; found $labels",
            labels.containsAll(
                listOf("Previous 10 percent", "Next 10 percent", "Clear point selection"),
            ),
        )

        assertTrue(performAction(chart, "Next 10 percent"))
        awaitState("At 0% of session: Charge 42%, Temperature 30%")
        awaitText("At 0% of session: Charge 42%, Temperature 30%")

        assertTrue(performAction(awaitComparison(), "Next 10 percent"))
        awaitState("At 10% of session: Charge 42%, Temperature 30%")
        assertTrue(performAction(awaitComparison(), "Next 10 percent"))
        awaitState("At 20% of session: Charge 42%, Temperature 30%")

        // Eight more steps clamp at 100% and read the last sample.
        repeat(8) { assertTrue(performAction(awaitComparison(), "Next 10 percent")) }
        awaitState("At 100% of session: Charge 87%, Temperature 45%")
        assertTrue(performAction(awaitComparison(), "Next 10 percent"))
        assertEquals("At 100% of session: Charge 87%, Temperature 45%", stateOf(awaitComparison()))

        assertTrue(performAction(awaitComparison(), "Clear point selection"))
        awaitState("No point selected")
    }

    @Test
    fun heatmapSummarizesExtremesAndStepsHours() {
        setContent {
            HourlyHeatmap(
                rowLabels = listOf("CPU", "GPU"),
                cells = listOf(
                    HeatmapCellSpec(rowIndex = 0, hourOfDay = 0, value = 40.0, sampleCount = 2),
                    HeatmapCellSpec(rowIndex = 1, hourOfDay = 0, value = 35.0, sampleCount = 2),
                    HeatmapCellSpec(rowIndex = 1, hourOfDay = 3, value = 30.0, sampleCount = 1),
                    HeatmapCellSpec(rowIndex = 0, hourOfDay = 14, value = 80.0, sampleCount = 3),
                ),
                minValue = 30.0,
                maxValue = 80.0,
                valueFormatter = ::celsius,
                modifier = Modifier.padding(16.dp),
            )
        }

        val heatmap = awaitNode("heatmap summary") {
            it.contentDescription?.startsWith("Temperature heatmap.") == true
        }
        val summary = heatmap.contentDescription.toString()
        assertTrue("Summary must name the warmest cell: $summary", summary.contains("Warmest 80°C at 14:00, CPU"))
        assertTrue("Summary must name the coolest cell: $summary", summary.contains("Coolest 30°C at 3:00, GPU"))
        assertTrue(
            "Summary must explain the non-colour path: $summary",
            summary.contains("Use the hour actions to read each hour without relying on colour"),
        )
        assertEquals("No hour selected. Use the hour actions to inspect values.", stateOf(heatmap))

        val labels = heatmap.actionList.mapNotNull { it.label?.toString() }
        assertTrue(
            "Missing hour actions; found $labels",
            labels.containsAll(listOf("Previous hour", "Next hour", "Clear hour selection")),
        )

        assertTrue(performAction(heatmap, "Next hour"))
        awaitState("Hour 0 of 23: CPU 40°C, GPU 35°C")
        awaitText("0:00 · CPU 40°C, GPU 35°C")

        assertTrue(performAction(awaitHeatmap(), "Next hour"))
        awaitState("Hour 1 of 23: no samples")
        assertTrue(performAction(awaitHeatmap(), "Previous hour"))
        awaitState("Hour 0 of 23: CPU 40°C, GPU 35°C")
        assertTrue(
            "Previous hour at hour zero must still report success",
            performAction(awaitHeatmap(), "Previous hour"),
        )
        assertEquals("Hour 0 of 23: CPU 40°C, GPU 35°C", stateOf(awaitHeatmap()))

        assertTrue(performAction(awaitHeatmap(), "Clear hour selection"))
        awaitState("No hour selected. Use the hour actions to inspect values.")
    }

    @Test
    fun legendAnnouncesLineStyleNotOnlyColour() {
        setContent {
            Column(Modifier.fillMaxSize()) {
                ChartLegend(
                    items = listOf(
                        "Charge level" to Color(0xFF2F6F3E),
                        "Temperature" to Color(0xFFB3261E),
                        "Voltage" to Color(0xFF1B5E9B),
                    ),
                    patterns = listOf(
                        LegendPattern.Solid,
                        LegendPattern.Dashed,
                        LegendPattern.Dotted,
                    ),
                )
            }
        }

        awaitNode("solid legend entry") {
            it.contentDescription?.toString() == "Charge level, solid line"
        }
        awaitNode("dashed legend entry") {
            it.contentDescription?.toString() == "Temperature, dashed line"
        }
        awaitNode("dotted legend entry") {
            it.contentDescription?.toString() == "Voltage, dotted line"
        }
    }

    private fun setContent(content: @Composable () -> Unit) {
        scenario.onActivity { activity ->
            activity.setContent {
                PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                    Column(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        instrumentation.waitForIdleSync()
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

    private fun awaitText(text: String, timeoutMs: Long = 8_000): AccessibilityNodeInfo =
        awaitNode("text '$text'", timeoutMs) { it.text?.toString() == text }

    private fun awaitChart(timeoutMs: Long = 8_000): AccessibilityNodeInfo =
        awaitNode("line chart summary", timeoutMs) {
            it.contentDescription?.startsWith("Trend chart, 4 samples") == true
        }

    private fun awaitComparison(timeoutMs: Long = 8_000): AccessibilityNodeInfo =
        awaitNode("normalized chart summary", timeoutMs) {
            it.contentDescription?.startsWith(COMPARISON_TITLE) == true
        }

    private fun awaitHeatmap(timeoutMs: Long = 8_000): AccessibilityNodeInfo =
        awaitNode("heatmap summary", timeoutMs) {
            it.contentDescription?.startsWith("Temperature heatmap.") == true
        }

    private fun awaitState(expected: String, timeoutMs: Long = 8_000): String {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = ""
        while (SystemClock.uptimeMillis() < deadline) {
            val node = findNode { candidate ->
                candidate.contentDescription?.let { text ->
                    text.startsWith("Trend chart, 4 samples") ||
                        text.startsWith(COMPARISON_TITLE) ||
                        text.startsWith("Temperature heatmap.")
                } == true
            }
            last = node?.let(::stateOf).orEmpty()
            if (last == expected) return last
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Expected chart state '$expected' but last was '$last'")
    }

    private fun performAction(chart: AccessibilityNodeInfo, label: String): Boolean {
        val action = chart.actionList.firstOrNull { it.label?.toString() == label }
            ?: throw AssertionError(
                "Chart is missing custom action '$label'; found " +
                    chart.actionList.mapNotNull { it.label?.toString() },
            )
        return chart.performAction(action.id)
    }
}

private const val COMPARISON_TITLE = "Charging comparison"
private const val BASE = 1_700_000_000_000L
private const val LAST = BASE + 180_000L

private fun percent(value: Double): String = "${value.roundToInt()}%"

private fun celsius(value: Double): String = "${value.roundToInt()}°C"

private fun samplePoints(): List<ChartPoint> = listOf(
    ChartPoint(BASE, 42.0),
    ChartPoint(BASE + 60_000L, 61.0),
    ChartPoint(BASE + 120_000L, 73.0),
    ChartPoint(LAST, 87.0),
)
