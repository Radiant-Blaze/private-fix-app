package com.privatefix.app.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Scroll and chart interaction benchmarks for the three task surfaces.
 *
 * Each iteration relaunches the target route with a clear task (`StartupMode.WARM`),
 * so scrolling always starts at the top. `FrameTimingMetric` captures real frame
 * timing for the launch + gestures that follow; the numbers reported by the
 * benchmark library are the measurement, not constants in this file.
 *
 * Expected console output per test (values are device-dependent):
 *   frameDurationCpuMs   P50 ..., P90 ..., P95 ..., P99 ...
 *   frameOverrunMs       P50 ..., P90 ..., P95 ..., P99 ...   (API 31+ only)
 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun dashboardScroll() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
        startupMode = StartupMode.WARM,
        iterations = ITERATIONS,
        setupBlock = {
            prepareForMeasurement(ROUTE_HOME)
        },
    ) {
        openRoute(ROUTE_HOME)
        scrollDown(2)
        scrollUp(1)
        scrollDown(2)
    }

    @Test
    fun batteryScrollAndChart() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
        startupMode = StartupMode.WARM,
        iterations = ITERATIONS,
        setupBlock = {
            prepareForMeasurement(ROUTE_BATTERY)
        },
    ) {
        openRoute(ROUTE_BATTERY)
        // Live status -> insights -> live signal charts.
        scrollDown(2)
        swipeAcrossCharts(2)
        // History workspace and analysis tabs.
        scrollDown(2)
        scrollUp(2)
    }

    @Test
    fun storageScrollAndChart() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
        startupMode = StartupMode.WARM,
        iterations = ITERATIONS,
        setupBlock = {
            prepareForMeasurement(ROUTE_STORAGE)
        },
    ) {
        openRoute(ROUTE_STORAGE)
        // Overview -> scan scope -> review/candidates.
        scrollDown(3)
        scrollUp(1)
        scrollDown(1)
        // Storage forecast chart and category breakdown.
        swipeAcrossCharts(2)
        scrollDown(2)
        scrollUp(2)
    }
}
