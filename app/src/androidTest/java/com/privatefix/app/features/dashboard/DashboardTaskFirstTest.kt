package com.privatefix.app.features.dashboard

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.DeviceInfo
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.models.VolumeSpace
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.features.health.SystemAuditUiState
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * W1: Home is task-first. Cleanup is the single primary action and only opens
 * Storage Care; the health audit is secondary and still runs the read-only audit.
 * Resource tiles and the top findings list survive the reorder.
 */
@RunWith(AndroidJUnit4::class)
class DashboardTaskFirstTest {

    @get:Rule
    val rule = createComposeRule()

    private val auditCalls = AtomicInteger(0)
    private val navigated = mutableListOf<Destination>()

    private val gib = 1024L * 1024L * 1024L

    @Test
    fun cleanupIsThePrimaryHomeTaskAndLeadsTheList() {
        showDashboard()

        rule.onNodeWithTag("home-cleanup").assertIsDisplayed()
        rule.onNodeWithText("Find removable files").assertIsDisplayed()
        rule.onNodeWithText("Review before removing. Deletion is always manual.")
            .assertIsDisplayed()
        assertEquals("showing Home must not start an audit", 0, auditCalls.get())
    }

    @Test
    fun primaryActionOpensStorageCareWithoutStartingAScan() {
        showDashboard()

        rule.onNodeWithText("Find removable files").performClick()
        rule.waitForIdle()

        assertEquals(listOf(Destination.StorageCare), navigated)
        assertEquals("opening Storage Care must not start an audit", 0, auditCalls.get())
    }

    @Test
    fun healthAuditIsTheOnlySecondaryAction() {
        showDashboard()

        // The old duplicate entry points are gone; one primary and one secondary remain.
        assertEquals(
            0,
            rule.onAllNodesWithText("Scan & review").fetchSemanticsNodes().size,
        )

        rule.onNodeWithTag("home-list").performScrollToNode(hasTestTag("home-health"))
        rule.onNodeWithTag("home-health").assertIsDisplayed()
        rule.onNodeWithTag("home-list").performScrollToNode(hasTestTag("home-run-audit"))

        rule.onNodeWithText("Run health audit").assertIsDisplayed()
        rule.onNodeWithText("Run health audit").performClick()
        rule.waitForIdle()

        assertEquals(1, auditCalls.get())
        assertTrue("a health audit must not navigate away", navigated.isEmpty())
    }

    @Test
    fun resourceTilesAndTopFindingsRemainAfterTheReorder() {
        showDashboard()

        rule.onNodeWithTag("home-list").performScrollToNode(hasText("Needs review"))
        rule.onNodeWithText("Needs review").assertExists()

        rule.onNodeWithTag("home-list").performScrollToNode(hasText("Thermal"))
        listOf("Battery", "Storage", "Memory", "Thermal").forEach { label ->
            rule.onNodeWithText(label).assertExists()
        }
    }

    private fun showDashboard() {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    DashboardScreen(
                        uiState = DeviceDiagnosticsUiState(
                            battery = BatteryInfo(
                                percentage = 64,
                                temperatureCelsius = 31.0,
                                status = BatteryStatus.DISCHARGING,
                                chargingSource = ChargingSource.NONE,
                                health = BatteryHealth.UNKNOWN,
                                voltageMillivolts = 4_000,
                                currentMicroAmps = -500_000,
                                chargeCounterMicroAmpHours = null,
                                energyCounterNanoWattHours = null,
                            ),
                            storage = StorageInfo(
                                internal = VolumeSpace(
                                    totalBytes = 64 * gib,
                                    availableBytes = 16 * gib,
                                ),
                                externalVolumes = emptyList(),
                            ),
                            device = DeviceInfo(
                                manufacturer = "Test",
                                model = "Instrument",
                                deviceName = null,
                                androidVersion = "16",
                                sdkInt = 36,
                                totalRamBytes = 8 * gib,
                                availableRamBytes = 4 * gib,
                            ),
                            batteryStatus = DiagnosticStatus.NORMAL,
                            storageStatus = DiagnosticStatus.NORMAL,
                            lastUpdatedEpochMillis = 1_000L,
                            isScanning = false,
                        ),
                        auditState = SystemAuditUiState(),
                        samples = emptyList(),
                        batteryStats = emptyList(),
                        sessions = emptyList(),
                        reports = emptyList(),
                        actions = emptyList(),
                        onRunAudit = { auditCalls.incrementAndGet() },
                        onNavigate = { navigated += it },
                        onOpenReport = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }
}
