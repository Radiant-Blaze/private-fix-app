package com.privatefix.app.baselineprofile

import android.content.Intent
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/**
 * Shared launch/navigation/gesture helpers for the Macrobenchmark scenarios.
 *
 * The target is the app's `benchmark` build type (same application id as release,
 * non-debuggable). Results are written by the benchmark library; nothing here
 * fabricates values.
 *
 * Run the scenarios on a physical device (recommended) with:
 *
 *   gradlew.bat :baselineprofile:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.privatefix.app.baselineprofile.StartupBenchmark"
 *   gradlew.bat :baselineprofile:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.privatefix.app.baselineprofile.ScrollBenchmark"
 *
 * A single scenario:
 *
 *   gradlew.bat :baselineprofile:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.privatefix.app.baselineprofile.ScrollBenchmark#batteryScrollAndChart"
 */
internal const val TARGET_PACKAGE = "com.privatefix.app"

private const val TARGET_ACTIVITY = "com.privatefix.app.MainActivity"

/**
 * Same contract as launcher shortcuts (see MainActivity.EXTRA_SHORTCUT_DESTINATION):
 * valid Destination routes are opened after launch.
 */
private const val EXTRA_SHORTCUT_DESTINATION = "shortcut_destination"

internal const val ROUTE_HOME = "overview"
internal const val ROUTE_BATTERY = "battery_lab"
internal const val ROUTE_STORAGE = "storage_care"

/** Measured iterations per scenario; Macrobenchmark adds its own compile/warmup passes. */
internal const val ITERATIONS = 5

/** Explicit intent for the benchmark variant of MainActivity, bypassing the launcher. */
internal fun targetIntent(route: String? = null): Intent =
    Intent().apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_LAUNCHER)
        setClassName(TARGET_PACKAGE, TARGET_ACTIVITY)
        if (route != null) {
            putExtra(EXTRA_SHORTCUT_DESTINATION, route)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

/**
 * Launches the app once during `setupBlock`, dismisses optional first-run dialogs and
 * leaves it backgrounded so the first measured iteration starts predictably.
 */
internal fun MacrobenchmarkScope.prepareForMeasurement(route: String? = null) {
    startActivityAndWait(targetIntent(route))
    device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 10_000)
    dismissFirstRunDialogsIfPresent()
    // Give the DataStore writes behind dismissal time to land before a cold kill.
    SystemClock.sleep(1_000)
    pressHome()
}

/**
 * Opens [route] and waits for the first frame plus the initial data load.
 *
 * `waitForIdle()` is intentionally not used: the app refreshes live state on a
 * roughly one-second cadence, so UiAutomator idle never settles.
 */
internal fun MacrobenchmarkScope.openRoute(route: String? = null, settleMillis: Long = 1_000) {
    startActivityAndWait(targetIntent(route))
    device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 10_000)
    SystemClock.sleep(settleMillis)
}

/**
 * Dismisses the first-run setup checklist ("Done") and orientation tour ("Skip") when
 * they are present. Both are optional; a build without them just pays a short poll.
 */
internal fun MacrobenchmarkScope.dismissFirstRunDialogsIfPresent() {
    repeat(2) {
        val button = device.wait(Until.findObject(By.text("Done")), 2_000)
            ?: device.wait(Until.findObject(By.text("Skip")), 1_000)
            ?: return
        button.click()
        SystemClock.sleep(750)
    }
}

/** Vertical swipe across the content area, clear of the top app bar and bottom navigation. */
internal fun MacrobenchmarkScope.swipeUp(fromFraction: Float = 0.78f, toFraction: Float = 0.28f) {
    val x = device.displayWidth / 2
    val height = device.displayHeight
    device.swipe(x, (height * fromFraction).toInt(), x, (height * toFraction).toInt(), 30)
    SystemClock.sleep(250)
}

internal fun MacrobenchmarkScope.swipeDown(fromFraction: Float = 0.28f, toFraction: Float = 0.78f) {
    val x = device.displayWidth / 2
    val height = device.displayHeight
    device.swipe(x, (height * fromFraction).toInt(), x, (height * toFraction).toInt(), 30)
    SystemClock.sleep(250)
}

internal fun MacrobenchmarkScope.scrollDown(times: Int) = repeat(times) { swipeUp() }

internal fun MacrobenchmarkScope.scrollUp(times: Int) = repeat(times) { swipeDown() }

/**
 * Horizontal drags across the chart band. Charts draw in Compose, so these gestures
 * exercise chart hit-testing/redraw on Battery and Storage screens.
 */
internal fun MacrobenchmarkScope.swipeAcrossCharts(times: Int) {
    val left = (device.displayWidth * 0.2f).toInt()
    val right = (device.displayWidth * 0.8f).toInt()
    val y = (device.displayHeight * 0.55f).toInt()
    repeat(times) {
        device.swipe(left, y, right, y, 24)
        SystemClock.sleep(150)
        device.swipe(right, y, left, y, 24)
        SystemClock.sleep(150)
    }
}
