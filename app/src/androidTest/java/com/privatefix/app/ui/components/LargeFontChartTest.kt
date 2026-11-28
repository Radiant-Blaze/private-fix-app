package com.privatefix.app.ui.components

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
 * Item 78: DetailedLineChart at a 2.0x font scale must keep its axis, legend and
 * caller-provided table content present, and must grow the plot instead of clipping
 * it (the old 1.5x cap is gone).
 *
 * The table is rendered the way a caller renders it: production's concrete table
 * (BucketTable) is private to BatteryLabScreen, and DetailedLineChart's contract is
 * that the caller supplies the table alternative, so this drives the same
 * Chart/Table toggle the screen exposes.
 *
 * Why the real accessibility tree instead of a Compose test rule: compose-ui-test
 * 1.9.0 pulls espresso-core 3.5.0, whose InputManagerEventInjection strategy cannot
 * initialise on this API 37 image (`InputManager.getInstance()` no longer resolves),
 * so every createComposeRule test dies in the framework's Espresso idling hook before
 * the test body runs. Semantics are asserted through AccessibilityNodeInfo, which is
 * what TalkBack consumes. Screenshots are captured for manual review; no golden-image
 * framework exists, so nothing here claims pixel-level visual verification.
 */
@RunWith(AndroidJUnit4::class)
class LargeFontChartTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val density get() = context.resources.displayMetrics.density
    private lateinit var scenario: ActivityScenario<ComponentActivity>

    private val fontScale = mutableFloatStateOf(1f)
    private val showTable = mutableStateOf(false)

    @Before
    fun launchActivity() {
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
    }

    @After
    fun closeActivity() {
        scenario.close()
    }

    @Test
    fun twoXRenderKeepsAxisLegendAndTableReachable() {
        fontScale.floatValue = TWO_X
        setComposeContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale.floatValue),
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !showTable.value,
                                onClick = { showTable.value = false },
                                label = { Text("Chart") },
                            )
                            FilterChip(
                                selected = showTable.value,
                                onClick = { showTable.value = true },
                                label = { Text("Table") },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        if (showTable.value) {
                            TableAlternative(rows = tableRows())
                        } else {
                            DetailedLineChart(
                                points = samplePoints(),
                                title = CHART_TITLE,
                                valueFormatter = ::percent,
                                lineColor = Color(0xFF2F6F3E),
                                minValue = 0.0,
                                maxValue = 100.0,
                            )
                            Spacer(Modifier.height(8.dp))
                            ChartLegend(items = LEGEND)
                        }
                    }
                }
            }
        }

        val chart = awaitChart()
        val plotHeightDp = boundsOf(chart).height() / density
        assertTrue(
            "2.0x chart plot height was only ${plotHeightDp}dp; expected ~296dp so axis text is not squeezed",
            plotHeightDp >= 290f,
        )

        // Y axis labels are present, laid out, and do not overlap each other.
        val maxBounds = boundsOf(awaitText("100%"))
        val midBounds = boundsOf(awaitText("50%"))
        val minBounds = boundsOf(awaitText("0%"))
        assertTrue("2.0x max Y label has no height", maxBounds.height() > 0)
        assertTrue("2.0x mid Y label has no height", midBounds.height() > 0)
        assertTrue("2.0x min Y label has no height", minBounds.height() > 0)
        assertTrue(
            "2.0x Y labels overlap: max ends at ${maxBounds.bottom}, mid starts at ${midBounds.top}",
            maxBounds.bottom <= midBounds.top,
        )
        assertTrue(
            "2.0x Y labels overlap: mid ends at ${midBounds.bottom}, min starts at ${minBounds.top}",
            midBounds.bottom <= minBounds.top,
        )

        // X axis labels stay present for the fixed sample window.
        awaitText(clock(BASE))
        awaitText(clock(BASE + 90_000L))
        awaitText(clock(BASE + 180_000L))

        // Legend content stays present at 2.0x.
        LEGEND.forEach { (label, _) -> awaitText(label) }

        captureScreenshot("chart-2x")

        // The table alternative is reachable at 2.0x and mirrors the chart values.
        clickText("Table")
        awaitText("TIME")
        awaitText("BATTERY")
        awaitText("87%")
        awaitText("42%")
        awaitChartGone()
        captureScreenshot("table-2x")

        // And the chart is reachable again from the same toggle.
        clickText("Chart")
        awaitChart()
    }

    @Test
    fun chartHeightGrowsWithFontScaleInsteadOfClipping() {
        fontScale.floatValue = 1f
        setComposeContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale.floatValue),
                ) {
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

        val baselinePx = boundsOf(awaitChart()).height().toFloat()
        val baselineDp = baselinePx / density
        assertEquals("1.0x plot height should be the default 148dp", 148f, baselineDp, 6f)

        scenario.onActivity { fontScale.floatValue = TWO_X }
        val largePx = awaitChartHeight(atLeastPx = baselinePx * 1.8f)
        val ratio = largePx / baselinePx
        assertEquals(
            "1.0x plot was ${baselinePx}px and 2.0x plot was ${largePx}px; the 2.0x plot must be twice as tall",
            2.0,
            ratio.toDouble(),
            0.05,
        )
        assertTrue(
            "2.0x plot must keep the uncapped 296dp height, was ${largePx / density}dp",
            largePx / density >= 290f,
        )

        // The 2.0x chart still emits its axis labels.
        awaitText("100%")
        awaitText("0%")

        captureScreenshot("chart-scale-compare")
    }

    private fun setComposeContent(content: @Composable () -> Unit) {
        scenario.onActivity { activity -> activity.setContent(content = content) }
        instrumentation.waitForIdleSync()
    }

    private fun clock(millis: Long): String = formatClockTime(context, millis)

    private fun tableRows(): List<Pair<String, String>> =
        samplePoints().map { point -> clock(point.timestampMillis) to percent(point.value) }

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
        throw AssertionError("Timed out waiting for $what. Tree:\n${dumpTree()}")
    }

    private fun awaitChart(timeoutMs: Long = 10_000): AccessibilityNodeInfo =
        awaitNode("chart semantics", timeoutMs) {
            it.contentDescription?.contains("$CHART_TITLE chart with") == true
        }

    private fun awaitChartGone(timeoutMs: Long = 5_000) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (findNode { it.contentDescription?.contains("$CHART_TITLE chart with") == true } == null) {
                return
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Chart was still present after switching to the table")
    }

    private fun awaitText(text: String, timeoutMs: Long = 8_000): AccessibilityNodeInfo =
        awaitNode("text '$text'", timeoutMs) { it.text?.toString() == text }

    private fun awaitChartHeight(atLeastPx: Float, timeoutMs: Long = 8_000): Float {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = 0f
        while (SystemClock.uptimeMillis() < deadline) {
            last = boundsOf(awaitChart()).height().toFloat()
            if (last >= atLeastPx) return last
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Chart height never reached ${atLeastPx}px; last was ${last}px")
    }

    private fun clickText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        var lastState = ""
        while (SystemClock.uptimeMillis() < deadline) {
            val textNode = findNode { it.text?.toString() == text }
            if (textNode != null) {
                // FilterChip/Button labels are sometimes a child text node whose
                // clickable ancestor owns ACTION_CLICK, so walk up to the node that
                // actually exposes the action (the same action TalkBack triggers).
                var candidate: AccessibilityNodeInfo? = textNode
                while (candidate != null) {
                    val exposesClick = candidate.actionList.any {
                        it.id == AccessibilityNodeInfo.ACTION_CLICK
                    }
                    if (exposesClick &&
                        candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    ) {
                        return
                    }
                    candidate = candidate.parent
                }
                lastState = "found '$text' but no clickable ancestor performed the action"
            } else {
                lastState = dumpTree()
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
        }
        throw AssertionError("Could not click '$text' through the accessibility tree. $lastState")
    }

    private fun dumpTree(): String {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return "no active window"
        val lines = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (lines.size > 80) return
            val label = node.contentDescription?.toString()?.take(40)
                ?: node.text?.toString()?.take(40)
                ?: ""
            lines += "  ".repeat(depth) +
                "[${node.className?.toString()?.substringAfterLast('.')}]" +
                " '$label' click=${node.isClickable}" +
                " actions=[${node.actionList.joinToString(",") { it.id.toString() }}]"
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { walk(it, depth + 1) }
            }
        }
        walk(root, 0)
        return lines.joinToString("\n")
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

    @Composable
    private fun TableAlternative(rows: List<Pair<String, String>>) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    text = "TIME",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "BATTERY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            rows.forEach { (time, value) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        text = time,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = value, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private const val CHART_TITLE = "Battery level"
private const val TWO_X = 2.0f
private const val SCREENSHOT_DIR = "batch3-screenshots"
private const val SCREENSHOT_TAG = "Batch3Screenshots"
private const val BASE = 1_700_000_000_000L

private val LEGEND = listOf(
    "Charge level" to Color(0xFF2F6F3E),
    "Temperature" to Color(0xFFB3261E),
    "Voltage" to Color(0xFF1B5E9B),
)

private fun percent(value: Double): String = "${value.roundToInt()}%"

private fun samplePoints(): List<ChartPoint> = listOf(
    ChartPoint(BASE, 42.0),
    ChartPoint(BASE + 60_000L, 61.0),
    ChartPoint(BASE + 120_000L, 73.0),
    ChartPoint(BASE + 180_000L, 87.0),
)
