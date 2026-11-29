package com.privatefix.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import com.privatefix.app.ui.theme.Spacing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Deterministic golden matrix for the shared chart surface: light/dark,
 * 1.0x/2.0x font scale, and LTR/RTL. A checked-in PNG under
 * `app/src/androidTest/assets/goldens/` is compared pixel by pixel; the test
 * fails when a surface drifts beyond the small anti-aliasing tolerance.
 *
 * Regenerate after an intentional visual change:
 *
 *   adb shell am instrument -w \
 *     -e class com.privatefix.app.ui.components.ChartGoldenMatrixTest \
 *     -e golden.regenerate true \
 *     com.privatefix.app.qa.test/androidx.test.runner.AndroidJUnitRunner
 *   adb pull /sdcard/Android/data/com.privatefix.app.qa/files/goldens \
 *     app/src/androidTest/assets/goldens
 *
 * Baselines are pinned to one emulator image and its font renderer; they are a
 * drift alarm, not a cross-device rendering contract.
 */
@RunWith(AndroidJUnit4::class)
class ChartGoldenMatrixTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val defaultLocale = Locale.getDefault()
    private val defaultTimeZone = TimeZone.getDefault()

    @org.junit.Before
    fun wakeDevice() {
        instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        instrumentation.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
    }

    @After
    fun restoreEnvironment() {
        Locale.setDefault(defaultLocale)
        TimeZone.setDefault(defaultTimeZone)
    }

    @Test
    fun goldenMatrixMatchesCheckedInBaselines() {
        // Month-span samples keep axis/detail labels free of the device's
        // 12/24-hour clock setting and of second-level timing.
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val regenerate = InstrumentationRegistry.getArguments()
            .getString("golden.regenerate")
            ?.toBoolean() == true
        val outputDir = File(context.getExternalFilesDir(null), GOLDEN_OUTPUT_DIR).apply { mkdirs() }
        val missing = mutableListOf<String>()
        var regenerated = 0

        specs().forEach { spec ->
            val actual = capture(spec)
            val name = "${spec.name}.png"
            if (regenerate) {
                savePng(actual, File(outputDir, name))
                regenerated += 1
                return@forEach
            }
            val golden = loadGolden(name)
            if (golden == null) {
                savePng(actual, File(outputDir, name))
                missing += name
                return@forEach
            }
            compareGolden(spec.name, actual, golden, outputDir)
        }

        if (regenerate) {
            assertEquals(
                "Every matrix cell must be written during regeneration",
                specs().size,
                regenerated,
            )
            return
        }
        if (missing.isNotEmpty()) {
            throw AssertionError(
                "Missing golden baseline(s): ${missing.joinToString()}. " +
                    "Captured candidates were written to ${outputDir.absolutePath}. " +
                    "Re-run with -e golden.regenerate true, then adb pull ${outputDir.absolutePath} " +
                    "into app/src/androidTest/assets/goldens and commit them.",
            )
        }
    }

    private fun specs(): List<GoldenSpec> = buildList {
        listOf(ThemeMode.LIGHT, ThemeMode.DARK).forEach { theme ->
            listOf(1f, 2f).forEach { scale ->
                listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
                    val themeName = if (theme == ThemeMode.DARK) "dark" else "light"
                    val scaleName = if (scale == 1f) "1x" else "2x"
                    val directionName = if (direction == LayoutDirection.Rtl) "rtl" else "ltr"
                    add(
                        GoldenSpec(
                            name = "chart-$themeName-$scaleName-$directionName",
                            themeMode = theme,
                            fontScale = scale,
                            layoutDirection = direction,
                        ),
                    )
                }
            }
        }
    }

    private fun capture(spec: GoldenSpec): Bitmap {
        var activity: ComponentActivity? = null
        val intent = android.content.Intent(context, ComponentActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val scenario = ActivityScenario.launch<ComponentActivity>(intent)
        try {
            scenario.onActivity { host ->
                activity = host
                host.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                host.setContent {
                    CompositionLocalProvider(
                        LocalDensity provides Density(GOLDEN_DENSITY, spec.fontScale),
                        LocalLayoutDirection provides spec.layoutDirection,
                    ) {
                        PhoneMonitorTheme(themeMode = spec.themeMode) {
                            Box(
                                Modifier
                                    .width(GOLDEN_WIDTH)
                                    .height(GOLDEN_HEIGHT)
                                    .background(MaterialTheme.colorScheme.background)
                                    .semantics { contentDescription = GOLDEN_NODE_TAG },
                            ) {
                                Column(Modifier.padding(Spacing.md)) {
                                    DetailedLineChart(
                                        points = goldenPoints(),
                                        title = GOLDEN_CHART_TITLE,
                                        valueFormatter = ::percent,
                                        lineColor = MaterialTheme.colorScheme.primary,
                                        minValue = 0.0,
                                        maxValue = 100.0,
                                        chartHeight = 148.dp,
                                    )
                                    Spacer(Modifier.height(Spacing.sm))
                                    ChartLegend(
                                        items = listOf(
                                            "Charge level" to MaterialTheme.colorScheme.primary,
                                            "Temperature" to MaterialTheme.colorScheme.error,
                                        ),
                                    )
                                    Spacer(Modifier.height(Spacing.sm))
                                    ChartStats(
                                        points = goldenPoints(),
                                        valueFormatter = ::percent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            instrumentation.waitForIdleSync()
            awaitNode("golden surface ${spec.name}") {
                it.contentDescription?.toString() == GOLDEN_NODE_TAG
            }
            // Two compositor frames make the captured pixels deterministic
            // without sleeping on a wall-clock interval.
            awaitFrames(activity)
            val bounds = Rect().also { rect ->
                awaitNode("golden surface bounds") { node ->
                    node.contentDescription?.toString() == GOLDEN_NODE_TAG
                }.getBoundsInScreen(rect)
            }
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
                ?: throw AssertionError("uiAutomation.takeScreenshot() returned null for ${spec.name}")
            val left = bounds.left.coerceIn(0, max(0, screenshot.width - 1))
            val top = bounds.top.coerceIn(0, max(0, screenshot.height - 1))
            val width = bounds.width().coerceAtMost(screenshot.width - left)
            val height = bounds.height().coerceAtMost(screenshot.height - top)
            assertTrue(
                "Golden surface ${spec.name} had empty bounds $bounds",
                width > 0 && height > 0,
            )
            return Bitmap.createBitmap(screenshot, left, top, width, height)
        } finally {
            scenario.close()
        }
    }

    private fun awaitFrames(activity: ComponentActivity?, frames: Int = 2) {
        val view: View = activity?.window?.decorView ?: return
        repeat(frames) {
            val latch = CountDownLatch(1)
            view.postOnAnimation { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)
        }
        instrumentation.waitForIdleSync()
    }

    private fun compareGolden(
        name: String,
        actual: Bitmap,
        golden: Bitmap,
        outputDir: File,
    ) {
        if (actual.width != golden.width || actual.height != golden.height) {
            savePng(actual, File(outputDir, "$name.png"))
            throw AssertionError(
                "Golden $name.png size changed: expected ${golden.width}x${golden.height}, " +
                    "captured ${actual.width}x${actual.height}. Captured image: " +
                    "${File(outputDir, "$name.png").absolutePath}",
            )
        }
        val total = actual.width * actual.height
        val expectedPixels = IntArray(total)
        val actualPixels = IntArray(total)
        golden.getPixels(expectedPixels, 0, actual.width, 0, 0, actual.width, actual.height)
        actual.getPixels(actualPixels, 0, actual.width, 0, 0, actual.width, actual.height)
        var mismatches = 0
        var maxDelta = 0
        var firstX = -1
        var firstY = -1
        var y = 0
        while (y < actual.height) {
            var x = 0
            while (x < actual.width) {
                val expected = expectedPixels[y * actual.width + x]
                val found = actualPixels[y * actual.width + x]
                val delta = max(
                    max(
                        abs(android.graphics.Color.red(expected) - android.graphics.Color.red(found)),
                        abs(android.graphics.Color.green(expected) - android.graphics.Color.green(found)),
                    ),
                    abs(android.graphics.Color.blue(expected) - android.graphics.Color.blue(found)),
                )
                if (delta > CHANNEL_TOLERANCE) {
                    if (mismatches == 0) {
                        firstX = x
                        firstY = y
                    }
                    mismatches += 1
                    maxDelta = max(maxDelta, delta)
                }
                x += 1
            }
            y += 1
        }
        val allowed = (total * MAX_MISMATCH_FRACTION).roundToInt().coerceAtLeast(1)
        if (mismatches > allowed) {
            savePng(actual, File(outputDir, "$name.png"))
            throw AssertionError(
                "Golden $name.png drifted: $mismatches of $total pixels differ " +
                    "(allowed $allowed, channel tolerance $CHANNEL_TOLERANCE, max delta $maxDelta) " +
                    "first at ($firstX,$firstY). Captured image: " +
                    "${File(outputDir, "$name.png").absolutePath}. " +
                    "If the change is intentional, regenerate with -e golden.regenerate true.",
            )
        }
    }

    private fun loadGolden(name: String): Bitmap? = runCatching {
        instrumentation.context.assets.open("$GOLDEN_ASSET_DIR/$name").use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: error("Unable to decode golden $name")
    }.getOrNull()

    private fun savePng(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { output ->
            assertTrue(
                "PNG encode failed for ${file.absolutePath}",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output),
            )
        }
        assertTrue("Golden file ${file.absolutePath} is empty", file.length() > 1_000L)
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
}

private data class GoldenSpec(
    val name: String,
    val themeMode: ThemeMode,
    val fontScale: Float,
    val layoutDirection: LayoutDirection,
)

private const val GOLDEN_NODE_TAG = "Chart golden matrix surface"
private const val GOLDEN_ASSET_DIR = "goldens"
private const val GOLDEN_OUTPUT_DIR = "goldens"
private const val GOLDEN_CHART_TITLE = "Battery level"
private const val GOLDEN_DENSITY = 2f
private const val CHANNEL_TOLERANCE = 8
private const val MAX_MISMATCH_FRACTION = 0.002
private val GOLDEN_WIDTH = 360.dp
private val GOLDEN_HEIGHT = 760.dp
private const val MONTH_MILLIS = 30L * 24L * 60L * 60L * 1000L
private const val BASE = 1_735_689_600_000L // 2025-01-01T00:00:00Z

private fun percent(value: Double): String = "${value.roundToInt()}%"

private fun goldenPoints(): List<ChartPoint> = listOf(
    ChartPoint(BASE, 42.0),
    ChartPoint(BASE + MONTH_MILLIS, 58.0),
    ChartPoint(BASE + 2 * MONTH_MILLIS, 61.0),
    ChartPoint(BASE + 3 * MONTH_MILLIS, 73.0),
    ChartPoint(BASE + 4 * MONTH_MILLIS, 69.0),
    ChartPoint(BASE + 5 * MONTH_MILLIS, 87.0),
)
