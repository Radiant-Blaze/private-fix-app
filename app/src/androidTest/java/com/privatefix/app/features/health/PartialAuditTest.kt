package com.privatefix.app.features.health

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.core.notifications.NotificationQuietHoursPolicy
import com.privatefix.app.core.notifications.QuietHoursException
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.NotificationChannelKind
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.buildDiffReport
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.isPartialAuditRecord
import com.privatefix.app.domain.partialAuditJson
import com.privatefix.app.domain.toPartialAuditState
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

/**
 * Batch 2 item 52: partial audits.
 *
 * Persisted partial rows must round-trip through the real Room history repository, be
 * identifiable as partial, never serve as a comparison baseline, and never suppress a
 * newer completed audit or be offered for resume when a completed audit is newer.
 */
@RunWith(AndroidJUnit4::class)
class PartialAuditTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val dao = PhoneMonitorDatabase.get(context).dao()
    private var viewModel: SystemAuditViewModel? = null

    @Before
    fun setUp() = runBlocking {
        dao.clearReports()
    }

    @After
    fun tearDown() {
        viewModel?.let { runCatching { it.viewModelScope.cancel() } }
        viewModel = null
        runBlocking { dao.clearReports() }
    }

    private fun batteryCheck() = DiagnosticCheck(
        id = "audit.battery.level",
        category = CheckCategory.BATTERY,
        name = "Battery level",
        status = CheckStatus.WARNING,
        severity = CheckSeverity.MEDIUM,
        confidence = CheckConfidence.HIGH,
        evidence = "38% while idle",
        expected = "Above 40%",
        explanation = "Battery is below the advisory level.",
        recommendation = "Charge soon.",
        availability = CheckAvailability.PUBLIC_API,
        timestampMillis = 1_700_000_123_456L,
        threshold = "Below 40% (advisory)",
        limitation = "Public battery API only.",
    )

    private fun partialEntity(startedAtMillis: Long, phase: String = "cancelled") =
        DiagnosticReportEntity(
            createdAtMillis = startedAtMillis,
            title = if (phase == "in_progress") {
                "Phone Monitor audit · in progress"
            } else {
                "Phone Monitor audit · partial"
            },
            overallStatus = "UNKNOWN",
            reportJson = partialAuditJson(
                startedAtMillis = startedAtMillis,
                profile = AuditProfile.FULL,
                completedCategories = setOf(CheckCategory.BATTERY),
                checks = listOf(batteryCheck()),
                phase = phase,
            ),
            reportText = "Partial audit",
        )

    private fun completedEntity(createdAtMillis: Long) = DiagnosticReportEntity(
        createdAtMillis = createdAtMillis,
        title = "Phone Monitor audit · completed",
        overallStatus = "HEALTHY",
        reportJson = JSONObject()
            .put("overallStatus", "HEALTHY")
            .put("partial", false)
            .put(
                "checks",
                JSONArray().put(
                    JSONObject()
                        .put("category", "BATTERY")
                        .put("name", "Battery level")
                        .put("status", "HEALTHY")
                        .put("severity", "INFO")
                        .put("evidence", "72%")
                        .put("explanation", "Battery level is healthy.")
                        .put("availability", "PUBLIC_API"),
                ),
            )
            .toString(),
        reportText = "Completed audit",
    )

    @Test
    fun persistedPartialRoundTripsAndIsExcludedFromDiff() = runBlocking {
        val startedAt = System.currentTimeMillis() - 60_000
        val history = HistoryRepository(context)
        val partialId = history.insertReport(partialEntity(startedAt))
        val storedPartial = history.reportById(partialId)!!

        assertTrue(storedPartial.isPartialAuditRecord())
        val state = storedPartial.toPartialAuditState()!!
        assertEquals(partialId, state.reportId)
        assertEquals(AuditProfile.FULL, state.profile)
        assertEquals(setOf(CheckCategory.BATTERY), state.completedCategories)
        assertEquals(listOf(batteryCheck()), state.checks)
        assertEquals("cancelled", state.phase)

        val completedId = history.insertReport(completedEntity(startedAt + 30_000))
        val storedCompleted = history.reportById(completedId)!!

        assertNull(buildDiffReport(storedCompleted, storedPartial))
        assertNull(buildDiffReport(storedPartial, storedCompleted))
    }

    @Test
    fun completedAuditNewerThanStalePartialSuppressesResume() = runBlocking {
        val now = System.currentTimeMillis()
        val history = HistoryRepository(context)
        history.insertReport(partialEntity(now - 90 * 60_000))
        history.insertReport(completedEntity(now - 30 * 60_000))

        val vm = SystemAuditViewModel(context).also { viewModel = it }
        invokeRefreshResumableAudit(vm)

        assertNull(
            "A completed audit newer than the partial must suppress resume",
            vm.state.value.partialAudit,
        )
    }

    @Test
    fun partialNewerThanCompletedAuditStaysResumable() = runBlocking {
        val now = System.currentTimeMillis()
        val history = HistoryRepository(context)
        val partialId = history.insertReport(partialEntity(now - 30 * 60_000))
        history.insertReport(completedEntity(now - 90 * 60_000))

        val vm = SystemAuditViewModel(context).also { viewModel = it }
        invokeRefreshResumableAudit(vm)

        val partial = vm.state.value.partialAudit
        assertNotNull("A newer partial must still be offered for resume", partial)
        assertEquals(partialId, partial!!.reportId)
        assertEquals(setOf(CheckCategory.BATTERY), partial.completedCategories)
    }

    /** Calls the private resume scan directly so the assertion does not race init. */
    private suspend fun invokeRefreshResumableAudit(viewModel: SystemAuditViewModel) {
        val method = SystemAuditViewModel::class.java.getDeclaredMethod(
            "refreshResumableAudit",
            Continuation::class.java,
        )
        method.isAccessible = true
        suspendCancellableCoroutine<Unit> { continuation ->
            val result = method.invoke(viewModel, continuation)
            if (result is Unit) continuation.resume(Unit)
        }
    }
}

/**
 * Batch 2 item 55: audit-worsening notification.
 *
 * The gate is private to [SystemAuditViewModel]; the test invokes it directly (no UI
 * dialog is involved) and observes the real posted notification. A notification is
 * allowed only for new or worsened findings, except a first run that finds a critical
 * check, which still notifies.
 */
@RunWith(AndroidJUnit4::class)
class AuditWorseningNotificationTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val settings = SettingsRepository(context)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var viewModel: SystemAuditViewModel? = null

    @Before
    fun setUp() = runBlocking {
        manager.cancelAll()
        allowNotifications()
        settings.setNotificationsEnabled(true)
        settings.setQuietHours(enabled = false, startMinute = 22 * 60, endMinute = 7 * 60)
        settings.setSnoozeUntil(0L)
        settings.setNotificationChannelEnabled(NotificationChannelKind.AUDIT, true)
        NotificationQuietHoursPolicy.configure(
            enabled = false,
            startMinute = 22 * 60,
            endMinute = 7 * 60,
            exceptions = QuietHoursException.allKeys.toSet(),
        )
        NotificationQuietHoursPolicy.configureSnooze(0L)
        viewModel = SystemAuditViewModel(context)
        // Let NotificationCenter load the persisted channel toggles before asserting.
        delay(250)
    }

    @After
    fun tearDown() {
        manager.cancelAll()
        viewModel?.let { runCatching { it.viewModelScope.cancel() } }
        viewModel = null
        runBlocking {
            settings.setNotificationsEnabled(false)
            settings.setSnoozeUntil(0L)
        }
    }

    @Test
    fun newFindingNotifiesButUnchangedAndImprovedRunsDoNot() = runBlocking {
        val vm = viewModel!!

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.WARNING)),
            diff = AuditDiff(
                newFindings = 1,
                resolvedFindings = 0,
                worsened = 0,
                improved = 0,
                addedChecks = 0,
                removedChecks = 0,
            ),
            hadPreviousRun = true,
        )
        val posted = awaitWorseningNotification()
        assertEquals("Audit findings need review", posted.notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(
            posted.notification.extras.getString(Notification.EXTRA_TEXT)!!
                .contains("1 new finding(s), 0 worsened check(s)."),
        )
        manager.cancelAll()

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.HEALTHY)),
            diff = AuditDiff(
                newFindings = 0,
                resolvedFindings = 0,
                worsened = 0,
                improved = 0,
                addedChecks = 0,
                removedChecks = 0,
            ),
            hadPreviousRun = true,
        )
        assertNull("An unchanged run must not notify", activeWorseningNotification())

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.HEALTHY)),
            diff = AuditDiff(
                newFindings = 0,
                resolvedFindings = 1,
                worsened = 0,
                improved = 2,
                addedChecks = 0,
                removedChecks = 0,
            ),
            hadPreviousRun = true,
        )
        assertNull("An improved run must not notify", activeWorseningNotification())
    }

    @Test
    fun worsenedFindingNotifiesButResolvedOnlyRunDoesNot() = runBlocking {
        val vm = viewModel!!

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.CRITICAL)),
            diff = AuditDiff(
                newFindings = 0,
                resolvedFindings = 0,
                worsened = 1,
                improved = 0,
                addedChecks = 0,
                removedChecks = 0,
            ),
            hadPreviousRun = true,
        )
        val posted = awaitWorseningNotification()
        assertTrue(
            posted.notification.extras.getString(Notification.EXTRA_TEXT)!!
                .contains("0 new finding(s), 1 worsened check(s)."),
        )
        manager.cancelAll()

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.HEALTHY)),
            diff = AuditDiff(
                newFindings = 0,
                resolvedFindings = 2,
                worsened = 0,
                improved = 0,
                addedChecks = 0,
                removedChecks = 0,
            ),
            hadPreviousRun = true,
        )
        assertNull("Resolved findings alone must not notify", activeWorseningNotification())
    }

    @Test
    fun firstRunCriticalExceptionStillNotifiesButFirstRunWithoutCriticalDoesNot() = runBlocking {
        val vm = viewModel!!

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.CRITICAL)),
            diff = null,
            hadPreviousRun = false,
        )
        val posted = awaitWorseningNotification()
        assertTrue(
            posted.notification.extras.getString(Notification.EXTRA_TEXT)!!
                .contains("Critical check present."),
        )
        manager.cancelAll()

        invokeNotifyIfWorsened(
            vm,
            checks = listOf(check(CheckStatus.HEALTHY)),
            diff = null,
            hadPreviousRun = false,
        )
        assertNull("A first run without a critical finding must not notify", activeWorseningNotification())
    }

    private fun check(status: CheckStatus) = DiagnosticCheck(
        id = "audit.notification",
        category = CheckCategory.DEVICE,
        name = "Notification gate",
        status = status,
        severity = CheckSeverity.HIGH,
        confidence = CheckConfidence.MEDIUM,
        evidence = "evidence",
        expected = null,
        explanation = "explanation",
        recommendation = null,
        availability = CheckAvailability.PUBLIC_API,
        timestampMillis = 1_700_000_123_456L,
    )

    private fun invokeNotifyIfWorsened(
        viewModel: SystemAuditViewModel,
        checks: List<DiagnosticCheck>,
        diff: AuditDiff?,
        hadPreviousRun: Boolean,
    ) {
        val method = SystemAuditViewModel::class.java.getDeclaredMethod(
            "notifyIfWorsened",
            List::class.java,
            AuditDiff::class.java,
            java.lang.Boolean.TYPE,
            Continuation::class.java,
        )
        method.isAccessible = true
        runBlocking {
            suspendCancellableCoroutine<Unit> { continuation ->
                val result = method.invoke(viewModel, checks, diff, hadPreviousRun, continuation)
                if (result is Unit) continuation.resume(Unit)
            }
        }
    }

    private fun activeWorseningNotification() =
        manager.activeNotifications.firstOrNull { statusBar ->
            statusBar.notification.extras.getString(Notification.EXTRA_TITLE) ==
                "Audit findings need review"
        }

    private fun awaitWorseningNotification(): android.service.notification.StatusBarNotification {
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            activeWorseningNotification()?.let { return it }
            Thread.sleep(25)
        }
        fail("No audit-worsening notification was posted")
        throw AssertionError("unreachable")
    }

    private fun allowNotifications() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        runCatching {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        runCatching {
            val descriptors = instrumentation.uiAutomation.executeShellCommand(
                "appops set ${context.packageName} POST_NOTIFICATION allow",
            )
            ParcelFileDescriptor.AutoCloseInputStream(descriptors).use { it.readBytes() }
        }
        assertTrue(
            "QA package must be allowed to post notifications for this test",
            NotificationManagerCompat.from(context).areNotificationsEnabled(),
        )
    }
}
