package com.privatefix.app.ui.components

import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/**
 * Tap-to-select must work for the LongPress scrub mode too (Battery Lab is inside
 * a vertical scroller), map the tapped X to the nearest sample, update the state
 * description and the visible detail label, and survive a vertical drag without
 * changing the selection or stealing the scroll.
 */
@RunWith(AndroidJUnit4::class)
class ChartTapSelectionTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var scenario: ActivityScenario<ComponentActivity>

    @After
    fun closeHost() {
        if (::scenario.isInitialized) scenario.close()
    }

    @Test
    fun tapSelectsNearestPointInLongPressMode() {
        launch {
            DetailedLineChart(
                points = samplePoints(),
                title = CHART_TITLE,
                valueFormatter = ::percent,
                lineColor = Color(0xFF2F6F3E),
                modifier = Modifier.padding(16.dp),
                minValue = 0.0,
                maxValue = 100.0,
                scrubActivation = ScrubActivation.LongPress,
            )
        }

        val chart = awaitChart()
        val bounds = boundsOf(chart)
        assertTrue("Chart bounds were empty: $bounds", bounds.width() > 0 && bounds.height() > 0)

        // One third across the domain is the second of four samples (60s).
        tap(bounds.left + bounds.width() / 3, bounds.centerY())
        awaitState("Point 2 of 4: 61% at ${clock(BASE + 60_000L)}")
        awaitText("Selected 61% at ${clock(BASE + 60_000L)}")

        // A vertical drag must not select a new point.
        val selectedBeforeDrag = stateOf(awaitChart())
        drag(
            bounds.left + bounds.width() * 3 / 4,
            bounds.centerY(),
            bounds.left + bounds.width() * 3 / 4,
            bounds.centerY() - bounds.height(),
        )
        Thread.sleep(100)
        instrumentation.waitForIdleSync()
        assertEquals(
            "Vertical drag must not change the tapped selection",
            selectedBeforeDrag,
            stateOf(awaitChart()),
        )

        // The last quarter maps to the newest sample and updates the detail label.
        tap(bounds.left + bounds.width() * 9 / 10, bounds.centerY())
        awaitState("Point 4 of 4: 87% at ${clock(LAST)}")
        awaitText("Selected 87% at ${clock(LAST)}")

        // The visible reset clears the selection back to the latest sample summary.
        clickText("Latest")
        awaitState("Latest point 4 of 4: 87% at ${clock(LAST)}")

        // Clear is also available as a TalkBack custom action.
        tap(bounds.left + bounds.width() / 3, bounds.centerY())
        awaitState("Point 2 of 4: 61% at ${clock(BASE + 60_000L)}")
        assertTrue(
            "Clear point selection must report success",
            performAction(awaitChart(), "Clear point selection"),
        )
        awaitState("Latest point 4 of 4: 87% at ${clock(LAST)}")
    }

    @Test
    fun normalizedChartTapSelectsNearestTenPercentStep() {
        launch {
            NormalizedComparisonChart(
                series = normalizedSeries(),
                title = COMPARISON_TITLE,
                valueFormatter = ::percent,
                minValue = 0.0,
                maxValue = 100.0,
                modifier = Modifier.padding(16.dp),
            )
        }

        val chart = awaitNode("comparison chart") {
            it.contentDescription?.startsWith(COMPARISON_TITLE) == true
        }
        val bounds = boundsOf(chart)
        assertTrue("Comparison bounds were empty: $bounds", bounds.width() > 0)
        tap(bounds.left + bounds.width() / 2, bounds.centerY())
        awaitStateFor(COMPARISON_TITLE, "At 50% of session: Charge 42%, Temperature 30%")
        awaitText("At 50% of session: Charge 42%, Temperature 30%")

        tap(bounds.left + bounds.width() * 98 / 100, bounds.centerY())
        awaitStateFor(COMPARISON_TITLE, "At 100% of session: Charge 87%, Temperature 45%")
    }

    @Test
    fun lineChartTapSelectsNearestPointAndIgnoresDrag() {
        launch {
            LineChart(
                points = samplePoints(),
                minValue = 0.0,
                maxValue = 100.0,
                lineColor = Color(0xFF2F6F3E),
                modifier = Modifier.padding(16.dp),
                valueFormatter = ::percent,
            )
        }

        val chart = awaitNode("trend chart") {
            it.contentDescription?.startsWith("Trend chart, 4 samples") == true
        }
        assertEquals("Latest point 4 of 4: 87% at ${clock(LAST)}", stateOf(chart))
        val bounds = boundsOf(chart)

        tap(bounds.left + bounds.width() * 2 / 3, bounds.centerY())
        awaitNodeState("Point 3 of 4: 73% at ${clock(BASE + 120_000L)}")

        val selectedBeforeDrag = stateOf(
            awaitNode("trend chart") {
                it.contentDescription?.startsWith("Trend chart, 4 samples") == true
            },
        )
        drag(
            bounds.left + bounds.width() / 4,
            bounds.centerY(),
            bounds.left + bounds.width() / 4,
            bounds.centerY() - bounds.height(),
        )
        Thread.sleep(100)
        instrumentation.waitForIdleSync()
        val afterDrag = awaitNode("trend chart") {
            it.contentDescription?.startsWith("Trend chart, 4 samples") == true
        }
        assertEquals("Vertical drag must not change the tap selection", selectedBeforeDrag, stateOf(afterDrag))

        assertTrue(
            "Clear point selection must report success",
            performAction(afterDrag, "Clear point selection"),
        )
        awaitNodeState("Latest point 4 of 4: 87% at ${clock(LAST)}")
        assertNotEquals(
            "Clearing must return to the latest-point state",
            "Point 3 of 4: 73% at ${clock(BASE + 120_000L)}",
            stateOf(
                awaitNode("trend chart") {
                    it.contentDescription?.startsWith("Trend chart, 4 samples") == true
                },
            ),
        )
    }

    @Test
    fun brushGestureReportsSelectionWithoutStalling() {
        val brushed = androidx.compose.runtime.mutableStateOf("Brush none")
        launch {
            Column {
                DetailedLineChart(
                    points = samplePoints(),
                    title = CHART_TITLE,
                    valueFormatter = ::percent,
                    lineColor = Color(0xFF2F6F3E),
                    modifier = Modifier.padding(16.dp),
                    minValue = 0.0,
                    maxValue = 100.0,
                    brushEnabled = true,
                    onBrushSelected = { start, end ->
                        brushed.value = "Brush $start-$end"
                    },
                )
                Text(brushed.value)
            }
        }

        val chart = awaitNode("brush chart") {
            it.contentDescription?.contains("$CHART_TITLE chart with 4 samples") == true
        }
        val bounds = boundsOf(chart)
        // A brush drag must reach onBrushSelected and the UI must settle again;
        // a spinning pointer recogniser would time out every semantic poll here.
        drag(
            bounds.left + bounds.width() / 5,
            bounds.centerY(),
            bounds.left + bounds.width() * 4 / 5,
            bounds.centerY(),
        )
        val result = awaitNode("brush selection result") { node ->
            node.text?.toString()?.matches(Regex("Brush \\d+-\\d+")) == true
        }
        val text = result.text.toString()
        val timestamps = text.removePrefix("Brush ").split("-")
        assertEquals("Brush callback must pass a start and end: $text", 2, timestamps.size)
        assertTrue(
            "Brush start must be before brush end: $text",
            timestamps[1].toLong() > timestamps[0].toLong(),
        )
    }

    private fun launch(content: @Composable () -> Unit) {
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { activity ->
            activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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

    private fun boundsOf(node: AccessibilityNodeInfo): Rect = Rect().also { node.getBoundsInScreen(it) }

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
        awaitNode("chart summary", timeoutMs) {
            it.contentDescription?.contains("$CHART_TITLE chart with 4 samples") == true
        }

    private fun awaitText(text: String, timeoutMs: Long = 8_000): AccessibilityNodeInfo =
        awaitNode("text '$text'", timeoutMs) { it.text?.toString() == text }

    private fun awaitState(expected: String, timeoutMs: Long = 8_000) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = ""
        while (SystemClock.uptimeMillis() < deadline) {
            last = stateOf(awaitChart())
            if (last == expected) return
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Expected chart state '$expected' but last was '$last'")
    }

    private fun awaitNodeState(expected: String, timeoutMs: Long = 8_000) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = ""
        while (SystemClock.uptimeMillis() < deadline) {
            val node = awaitNode("trend chart") {
                it.contentDescription?.startsWith("Trend chart, 4 samples") == true
            }
            last = stateOf(node)
            if (last == expected) return
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Expected trend state '$expected' but last was '$last'")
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

    private fun performAction(chart: AccessibilityNodeInfo, label: String): Boolean {
        val action = chart.actionList.firstOrNull { it.label?.toString() == label }
            ?: throw AssertionError(
                "Chart is missing custom action '$label'; found " +
                    chart.actionList.mapNotNull { it.label?.toString() },
            )
        return chart.performAction(action.id)
    }

    private fun awaitStateFor(prefix: String, expected: String, timeoutMs: Long = 8_000) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = ""
        while (SystemClock.uptimeMillis() < deadline) {
            val node = findNode { it.contentDescription?.startsWith(prefix) == true }
            last = node?.let(::stateOf).orEmpty()
            if (last == expected) return
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Expected state '$expected' for $prefix but last was '$last'")
    }

    private fun tap(x: Int, y: Int) {
        val downTime = SystemClock.uptimeMillis()
        send(MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat(), 0))
        send(MotionEvent.obtain(downTime, downTime + 48, MotionEvent.ACTION_UP, x.toFloat(), y.toFloat(), 0))
        instrumentation.waitForIdleSync()
    }

    private fun drag(startX: Int, startY: Int, endX: Int, endY: Int) {
        val downTime = SystemClock.uptimeMillis()
        val steps = 8
        send(
            MotionEvent.obtain(
                downTime,
                downTime,
                MotionEvent.ACTION_DOWN,
                startX.toFloat(),
                startY.toFloat(),
                0,
            ),
        )
        for (step in 1..steps) {
            val x = startX + (endX - startX) * step / steps
            val y = startY + (endY - startY) * step / steps
            send(
                MotionEvent.obtain(
                    downTime,
                    downTime + step * 16L,
                    MotionEvent.ACTION_MOVE,
                    x.toFloat(),
                    y.toFloat(),
                    0,
                ),
            )
        }
        send(
            MotionEvent.obtain(
                downTime,
                downTime + (steps + 1) * 16L,
                MotionEvent.ACTION_UP,
                endX.toFloat(),
                endY.toFloat(),
                0,
            ),
        )
        instrumentation.waitForIdleSync()
    }

    private fun send(event: MotionEvent) {
        try {
            instrumentation.sendPointerSync(event)
        } finally {
            event.recycle()
        }
    }
}

private const val CHART_TITLE = "Battery level"
private const val COMPARISON_TITLE = "Charging comparison"
private const val BASE = 1_700_000_000_000L
private const val LAST = BASE + 180_000L

private fun percent(value: Double): String = "${value.roundToInt()}%"

private fun normalizedSeries(): List<NormalizedSeriesSpec> = listOf(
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
)

private fun samplePoints(): List<ChartPoint> = listOf(
    ChartPoint(BASE, 42.0),
    ChartPoint(BASE + 60_000L, 61.0),
    ChartPoint(BASE + 120_000L, 73.0),
    ChartPoint(LAST, 87.0),
)
