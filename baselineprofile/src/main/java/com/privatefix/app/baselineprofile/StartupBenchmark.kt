package com.privatefix.app.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Startup benchmarks against the app's `benchmark` build type.
 *
 * Compilation matrix:
 *  - [CompilationMode.None]: interpreted/JIT baseline (worst case),
 *  - [CompilationMode.Partial]: baseline-profile partial AOT (production-like),
 *  - [CompilationMode.Full]: fully AOT compiled (best case).
 *
 * `Partial()` defaults to `BaselineProfileMode.Require`; the app ships
 * `app/src/main/baseline-prof.txt` and depends on ProfileInstaller, so the profile is
 * packaged with the benchmark APK and installed by the benchmark library.
 *
 * Expected console output per test (values are device-dependent):
 *   startupMs   min ..., median ..., max ...
 * plus a line naming the compilation mode and startup mode.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartupUncompiled() = coldStartup(CompilationMode.None())

    @Test
    fun coldStartupBaselineProfile() = coldStartup(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))

    @Test
    fun coldStartupFullCompilation() = coldStartup(CompilationMode.Full())

    @Test
    fun warmStartupBaselineProfile() = warmStartup(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))

    private fun coldStartup(compilationMode: CompilationMode) =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.COLD,
            iterations = ITERATIONS,
            setupBlock = {
                // Runs before the per-iteration process kill; dismisses first-run UI
                // once so every measured cold start lands on the same screen.
                prepareForMeasurement(ROUTE_HOME)
            },
        ) {
            pressHome()
            startActivityAndWait()
        }

    private fun warmStartup(compilationMode: CompilationMode) =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.WARM,
            iterations = ITERATIONS,
            setupBlock = {
                prepareForMeasurement(ROUTE_HOME)
            },
        ) {
            // WARM: the process stays alive, the activity is recreated by the launch.
            pressHome()
            startActivityAndWait()
        }
}
