package com.privatefix.app.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Collects a Baseline Profile for the startup path. Run against the app's
 * `benchmark` variant:
 *   gradlew.bat :baselineprofile:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.privatefix.app.baselineprofile.BaselineProfileGenerator"
 * then copy the produced baseline-prof.txt into app/src/main/baseline-prof.txt.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateStartupProfile() {
        rule.collect(
            packageName = "com.privatefix.app",
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
            // waitForIdle() never returns while the 1 s battery updates run.
            Thread.sleep(2_000)
        }
    }
}
