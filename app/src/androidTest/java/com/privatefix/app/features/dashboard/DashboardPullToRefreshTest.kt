package com.privatefix.app.features.dashboard

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.features.health.SystemAuditUiState
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * Item 76: Dashboard pull-to-refresh.
 *
 * The real [DashboardScreen] is composed with a stateful host. A downward swipe must
 * call `onRunAudit` exactly once, a swipe while an audit is already running must not
 * call it again, and an audit error must stay visibly reported while a later pull can
 * still start a new audit.
 */
@RunWith(AndroidJUnit4::class)
class DashboardPullToRefreshTest {

    @get:Rule
    val rule = createComposeRule()

    private val auditCalls = AtomicInteger(0)
    private val running = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)

    private fun showDashboard() {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    DashboardScreen(
                        uiState = DeviceDiagnosticsUiState(isScanning = false),
                        auditState = SystemAuditUiState(
                            isRunning = running.value,
                            error = error.value,
                        ),
                        samples = emptyList(),
                        batteryStats = emptyList(),
                        sessions = emptyList(),
                        reports = emptyList(),
                        actions = emptyList(),
                        onRunAudit = {
                            auditCalls.incrementAndGet()
                            running.value = true
                        },
                        onNavigate = {},
                        onOpenReport = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun pullToRefreshStartsAuditOnceAndIgnoresAdditionalPullsWhileRunning() {
        showDashboard()

        pullUntil { auditCalls.get() > 0 }

        assertEquals("one pull must start exactly one audit", 1, auditCalls.get())
        scrollToAuditAction()
        rule.onNodeWithText("Auditing…").assertExists()

        // The audit is now running; further pulls must be coalesced away.
        pullDown()
        pullDown()
        rule.waitForIdle()
        assertEquals("a running audit must not be started twice", 1, auditCalls.get())
    }

    @Test
    fun pullToRefreshDoesNothingWhileAuditIsAlreadyRunning() {
        running.value = true
        showDashboard()

        scrollToAuditAction()
        assertEquals(1, rule.onAllNodesWithText("Auditing…").fetchSemanticsNodes().size)

        pullDown()
        pullDown()
        rule.waitForIdle()

        assertEquals("a pull while running must not invoke the audit", 0, auditCalls.get())
    }

    @Test
    fun auditErrorRemainsVisibleAndDoesNotBlockALaterRefresh() {
        showDashboard()
        val failure = "Audit failed: test-injected device read error"
        rule.runOnUiThread { error.value = failure }
        rule.waitForIdle()

        scrollLeafToError(failure)
        assertTrue(
            "the audit error must be reported on the dashboard",
            rule.onAllNodesWithText("Error: $failure", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )

        // Return to the top before pulling. Keep the host "running" so the scroll-back
        // gesture cannot itself start an audit.
        rule.runOnUiThread { running.value = true }
        scrollToTop()
        assertEquals("scrolling back to the top must not start an audit", 0, auditCalls.get())
        rule.runOnUiThread { running.value = false }
        rule.waitForIdle()

        pullUntil { auditCalls.get() > 0 }
        assertEquals("a pull after an error must start a new audit", 1, auditCalls.get())

        // Let the host finish, as the real ViewModel does before reporting an error.
        rule.runOnUiThread { running.value = false }
        rule.mainClock.advanceTimeBy(2_500)
        rule.waitForIdle()
        pullUntil { auditCalls.get() > 1 }
        assertEquals("the error must not permanently block refresh", 2, auditCalls.get())
    }

    private fun scrollToAuditAction() {
        rule.onNodeWithTag("home-list").performScrollToNode(hasTestTag("home-run-audit"))
        rule.waitForIdle()
    }

    private fun pullUntil(maxAttempts: Int = 5, predicate: () -> Boolean) {
        repeat(maxAttempts) {
            if (predicate()) return
            pullDown()
        }
        rule.waitUntil(5_000) { predicate() }
    }

    private fun pullDown() {
        rule.onRoot().performTouchInput {
            swipe(
                start = Offset(width * 0.5f, height * 0.2f),
                end = Offset(width * 0.5f, height * 0.95f),
                durationMillis = 600,
            )
        }
        rule.waitForIdle()
    }

    private fun scrollToTop() {
        repeat(4) {
            rule.onRoot().performTouchInput {
                swipe(
                    start = Offset(width * 0.5f, height * 0.2f),
                    end = Offset(width * 0.5f, height * 0.95f),
                    durationMillis = 400,
                )
            }
            rule.waitForIdle()
        }
    }

    private fun scrollLeafToError(message: String) {
        val target = "Error: $message"
        repeat(4) {
            if (
                rule.onAllNodesWithText(target, substring = true)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            ) {
                return
            }
            rule.onRoot().performTouchInput {
                swipe(
                    start = Offset(width * 0.5f, height * 0.85f),
                    end = Offset(width * 0.5f, height * 0.15f),
                    durationMillis = 400,
                )
            }
            rule.waitForIdle()
        }
    }
}
