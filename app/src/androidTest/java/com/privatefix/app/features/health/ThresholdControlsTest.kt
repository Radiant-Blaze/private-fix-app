package com.privatefix.app.features.health

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.viewModelScope
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.diagnostics.DiagnosticThresholds
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 119: per-check advisory thresholds.
 *
 * The first test drives the real `DiagnosticThresholdsCard` inside `SystemHealthScreen`
 * through the same controls a user sees (Increase/Reset, the five sliders, the global
 * reset) and checks the values emitted to the ViewModel wiring.
 *
 * The second test runs the production `SystemAuditViewModel` against the real
 * `SettingsRepository`/DataStore, then loads a second ViewModel to prove edits and
 * resets survive a reload instead of only living in the in-memory state.
 */
@RunWith(AndroidJUnit4::class)
class ThresholdControlsTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val viewModels = mutableListOf<SystemAuditViewModel>()
    private var thresholdsState by mutableStateOf(DiagnosticThresholds.DEFAULT)
    private val emitted = mutableListOf<DiagnosticThresholds>()

    @After
    fun tearDown() {
        viewModels.forEach { viewModel -> runCatching { viewModel.viewModelScope.cancel() } }
        viewModels.clear()
        runBlocking {
            runCatching {
                SettingsRepository(context).setDiagnosticThresholds(DiagnosticThresholds.DEFAULT)
            }
        }
    }

    @Test
    fun thresholdControlsEditResetAndCouplePerCheck() {
        showThresholds()

        rule.onNodeWithText("40 °C · default 40 °C").assertExists()
        rule.onNodeWithText("45 °C · default 45 °C").assertExists()
        rule.onNodeWithText("15% free · default 15% free").assertExists()
        rule.onNodeWithText("5% free · default 5% free").assertExists()
        rule.onNodeWithText("365 days · default 365 days").assertExists()
        rule.onNodeWithText("Reset all thresholds to defaults").assertIsNotEnabled()

        // Per-check edit through the visible Increase button of the first control.
        rule.onAllNodesWithText("Increase")[0].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(
            "Battery-temperature Increase must edit only the warning value it belongs to",
            DiagnosticThresholds.DEFAULT.copy(batteryTemperatureWarningC = 41),
            emitted.last(),
        )
        rule.onNodeWithText("41 °C · default 40 °C").assertExists()
        rule.onNodeWithText("Reset all thresholds to defaults").assertIsEnabled()

        // Per-check reset restores that check only and returns the card to defaults.
        rule.onAllNodesWithText("Reset")[0].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(DiagnosticThresholds.DEFAULT, emitted.last())
        rule.onNodeWithText("40 °C · default 40 °C").assertExists()

        // Moving the warning slider must keep the critical value above it.
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))[0]
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(50f) }
        rule.waitForIdle()
        assertEquals(
            DiagnosticThresholds.DEFAULT.copy(
                batteryTemperatureWarningC = 50,
                batteryTemperatureCriticalC = 51,
            ),
            emitted.last(),
        )
        rule.onNodeWithText("50 °C · default 40 °C").assertExists()
        rule.onNodeWithText("51 °C · default 45 °C").assertExists()

        // The security-patch slider is the fifth control.
        val beforePatch = emitted.last()
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))[4]
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(500f) }
        rule.waitForIdle()
        assertEquals(
            beforePatch.copy(securityPatchWarningDays = 500),
            emitted.last(),
        )
        rule.onNodeWithText("500 days · default 365 days").assertExists()

        // Global reset restores every default at once.
        rule.onNodeWithText("Reset all thresholds to defaults").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(DiagnosticThresholds.DEFAULT, emitted.last())
        rule.onNodeWithText("40 °C · default 40 °C").assertExists()
        rule.onNodeWithText("45 °C · default 45 °C").assertExists()
        rule.onNodeWithText("15% free · default 15% free").assertExists()
        rule.onNodeWithText("5% free · default 5% free").assertExists()
        rule.onNodeWithText("365 days · default 365 days").assertExists()
        rule.onNodeWithText("All advisory thresholds currently match their defaults.").assertExists()
        rule.onNodeWithText("Reset all thresholds to defaults").assertIsNotEnabled()
    }

    @Test
    fun thresholdEditsAndResetPersistThroughRepositoryReload() = runBlocking {
        val repository = SettingsRepository(context)
        repository.setDiagnosticThresholds(DiagnosticThresholds.DEFAULT)
        withTimeout(15_000) {
            repository.settings.first { it.diagnosticThresholds == DiagnosticThresholds.DEFAULT }
        }

        val first = track(SystemAuditViewModel(context))
        val loaded = withTimeout(20_000) {
            first.state.first { it.diagnosticThresholdsLoaded }
        }
        assertEquals(DiagnosticThresholds.DEFAULT, loaded.diagnosticThresholds)

        val custom = DiagnosticThresholds(
            batteryTemperatureWarningC = 42,
            batteryTemperatureCriticalC = 50,
            storageWarningPercentFree = 20,
            storageCriticalPercentFree = 8,
            securityPatchWarningDays = 200,
        )
        first.setDiagnosticThresholds(custom)
        withTimeout(60_000) {
            first.state.first { it.diagnosticThresholds == custom }
        }
        withTimeout(15_000) {
            repository.settings.first { it.diagnosticThresholds == custom }
        }

        // A fresh ViewModel (fresh repository instance over the same DataStore) must
        // read the saved thresholds, not the canonical defaults.
        val second = track(SystemAuditViewModel(context))
        val reloaded = withTimeout(20_000) {
            second.state.first { it.diagnosticThresholdsLoaded }
        }
        assertEquals(
            "A reloaded ViewModel must restore the persisted thresholds",
            custom,
            reloaded.diagnosticThresholds,
        )

        second.setDiagnosticThresholds(DiagnosticThresholds.DEFAULT)
        assertEquals(DiagnosticThresholds.DEFAULT, second.state.value.diagnosticThresholds)
        withTimeout(15_000) {
            repository.settings.first { it.diagnosticThresholds == DiagnosticThresholds.DEFAULT }
        }
        assertTrue(
            "Reset must be persisted, not only reflected in memory",
            repository.settings.first().diagnosticThresholds == DiagnosticThresholds.DEFAULT,
        )
    }

    private fun showThresholds() {
        thresholdsState = DiagnosticThresholds.DEFAULT
        emitted.clear()
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                SystemHealthScreen(
                    state = SystemAuditUiState(
                        diagnosticThresholdsLoaded = true,
                        diagnosticThresholds = thresholdsState,
                    ),
                    reports = emptyList<DiagnosticReportEntity>(),
                    onRunAudit = {},
                    onRerunCheck = {},
                    onThresholdsChange = { updated ->
                        emitted += updated
                        thresholdsState = updated
                    },
                )
            }
        }
        rule.waitForIdle()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Technical evidence"))
        rule.onNodeWithText("Show").performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Advisory thresholds"))
        rule.waitForIdle()
    }

    private fun track(viewModel: SystemAuditViewModel): SystemAuditViewModel {
        viewModels += viewModel
        return viewModel
    }
}
