package com.privatefix.app.core.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.repositories.NotificationChannelKind
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream

/**
 * Device tests for the item 63 delivery gate (per-category toggles and the test
 * notification's allowed path) and the item 64 quiet-hours / snooze policy as it
 * actually reaches [NotificationManager].
 *
 * Everything runs inside the debug QA package (`com.privatefix.app.qa`); the release
 * install is never installed over, cleared, or posted to. Settings live in the QA
 * DataStore and notification state is cancelled around every case.
 *
 * Not covered here because Android cannot drive it without breaking the install or
 * the process: a blocked notification channel, a revoked POST_NOTIFICATIONS
 * permission, and the platform foreground-service timeout (see the per-case notes).
 */
@RunWith(AndroidJUnit4::class)
class NotificationDeliveryTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val manager: NotificationManager by lazy {
        context.getSystemService(NotificationManager::class.java)
    }
    private val settings by lazy { SettingsRepository(context) }

    @Before
    fun setUp() {
        grantNotificationAccess()
        runBlocking {
            settings.setNotificationHistoryEnabled(false)
            NotificationChannelKind.entries.forEach {
                settings.setNotificationChannelEnabled(it, true)
            }
            settings.clearSnooze()
            settings.setQuietHourExceptions(QuietHoursException.defaults)
        }
        NotificationDeliveryState.update(emptyMap())
        NotificationQuietHoursPolicy.configure(
            enabled = false,
            startMinute = QUIET_START,
            endMinute = QUIET_END,
            exceptions = QuietHoursException.defaults,
        )
        NotificationQuietHoursPolicy.configureSnooze(0L)
        manager.cancelAll()
    }

    @After
    fun tearDown() {
        manager.cancelAll()
        NotificationQuietHoursPolicy.configure(
            enabled = false,
            startMinute = QUIET_START,
            endMinute = QUIET_END,
            exceptions = QuietHoursException.defaults,
        )
        NotificationQuietHoursPolicy.configureSnooze(0L)
        NotificationDeliveryState.update(emptyMap())
        runBlocking {
            settings.clearSnooze()
            settings.setQuietHourExceptions(QuietHoursException.defaults)
            NotificationChannelKind.entries.forEach {
                settings.setNotificationChannelEnabled(it, true)
            }
        }
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
        shell("appops set ${context.packageName} POST_NOTIFICATION allow")
    }

    /**
     * Item 63: the user's per-category switches gate delivery, one category at a time,
     * and re-enabling a category restores delivery on the next [NotificationCenter].
     */
    @Test
    fun perCategoryToggleGatesDeliveryWithoutAffectingOtherCategories() = runBlocking {
        settings.setNotificationChannelEnabled(NotificationChannelKind.AUDIT, false)
        val auditGated = NotificationCenter(context)
        assertTrue(
            "audit toggle never reached the process-wide gate",
            awaitCondition { !NotificationDeliveryState.channelEnabled(NotificationChannelKind.AUDIT) },
        )
        manager.cancelAll()
        auditGated.notifyAuditComplete("HEALTHY")
        assertNoNotification("Audit complete")

        settings.setNotificationChannelEnabled(NotificationChannelKind.AUDIT, true)
        val auditEnabled = NotificationCenter(context)
        assertTrue(
            "audit re-enable never reached the process-wide gate",
            awaitCondition { NotificationDeliveryState.channelEnabled(NotificationChannelKind.AUDIT) },
        )
        auditEnabled.notifyAuditComplete("HEALTHY")
        awaitNotification("Audit complete", present = true)

        settings.setNotificationChannelEnabled(NotificationChannelKind.BATTERY_ALERTS, false)
        val batteryGated = NotificationCenter(context)
        assertTrue(
            "battery-alert toggle never reached the process-wide gate",
            awaitCondition {
                !NotificationDeliveryState.channelEnabled(NotificationChannelKind.BATTERY_ALERTS)
            },
        )
        manager.cancelAll()
        batteryGated.notifyLowBattery(50)
        assertNoNotification("Battery low")

        // A different category must keep working while battery alerts are muted.
        batteryGated.notifyBatteryTemperature(41.0)
        awaitNotification("Battery temperature elevated", present = true)
    }

    /**
     * Item 63: with POST_NOTIFICATIONS granted and the audit channel at a delivery
     * importance, the one-off test notification is reported and actually delivered.
     *
     * The blocked-channel and denied-permission branches are not drivable from this
     * process and are reported blocked:
     * - An app may lower a channel's importance, but cannot raise it again. Deleting
     *   and recreating the channel keeps the lowered importance (observed importance 0
     *   after recreating with IMPORTANCE_DEFAULT), so blocking the audit channel would
     *   poison the QA install for every later test.
     * - `pm revoke POST_NOTIFICATIONS` kills the instrumentation process (observed
     *   Process crashed).
     * - The non-killing `appops ... POST_NOTIFICATION ignore` hooks (package and uid
     *   mode) leave `areNotificationsEnabled()` true and delivery working on API 37
     *   (observed enabled=true, reported=true, delivered=true).
     * - The remaining hook is the user-only notification settings screen.
     */
    @Test
    fun testNotificationIsReportedAndDeliveredWhenAndroidAllowsIt() {
        val center = NotificationCenter(context)
        assertTrue(
            "notifications must start enabled for this test",
            NotificationManagerCompat.from(context).areNotificationsEnabled(),
        )
        assertEquals(
            "the QA audit channel must not be left blocked from an earlier run",
            NotificationManager.IMPORTANCE_DEFAULT,
            manager.getNotificationChannel(auditChannelId())?.importance,
        )

        assertTrue(center.notifyTest())
        awaitNotification("Test notification", present = true)
    }

    /**
     * Item 64: inside the window only exempt categories pass, while a battery alert at
     * or below 10% is urgent and always bypasses. Removing an exception re-suppresses
     * the category; re-adding it restores delivery.
     */
    @Test
    fun quietHoursSuppressRoutineNotificationsButHonorExceptionsAndUrgentBattery() =
        runBlocking {
            settings.setQuietHourExceptions(QuietHoursException.defaults)
            // Sentinel: the center's init writes snooze last, so observing it proves the
            // persisted exceptions are already applied to the process-wide policy.
            settings.setSnoozeUntil(System.currentTimeMillis() + SNOOZE_SENTINEL_MILLIS)
            val center = NotificationCenter(context)
            assertTrue(
                "quiet-hours policy never received the persisted settings",
                awaitCondition(10_000) { NotificationQuietHoursPolicy.suppressRoutineAlerts(null) },
            )
            NotificationQuietHoursPolicy.configureSnooze(0L)
            val (start, end) = quietWindowAroundNow()
            NotificationQuietHoursPolicy.configure(
                enabled = true,
                startMinute = start,
                endMinute = end,
                exceptions = QuietHoursException.defaults,
            )

            manager.cancelAll()
            center.notifyAuditComplete("HEALTHY")
            assertNoNotification("Audit complete")

            center.notifyChargingSession(10 * 60_000L)
            assertNoNotification("Charging session recorded")

            // Default exceptions bypass the window.
            center.notifyMonitorStopped()
            awaitNotification("Battery monitor stopped", present = true)

            manager.cancelAll()
            center.notifyLowBattery(11)
            assertNoNotification("Battery low")
            center.notifyLowBattery(10)
            awaitNotification("Battery low", present = true)

            // No exception for temperature: the gate must never be reached.
            NotificationQuietHoursPolicy.configureExceptions(emptySet())
            manager.cancelAll()
            center.notifyBatteryTemperature(41.0)
            assertNoNotification("Battery temperature elevated")

            NotificationQuietHoursPolicy.configureExceptions(
                setOf(QuietHoursException.TEMPERATURE),
            )
            center.notifyBatteryTemperature(41.0)
            awaitNotification("Battery temperature elevated", present = true)

            NotificationQuietHoursPolicy.configureExceptions(setOf(QuietHoursException.AUDIT))
            manager.cancelAll()
            center.notifyAuditComplete("WARNING")
            awaitNotification("Audit complete", present = true)
        }

    /**
     * Item 64: an active snooze silences routine alerts outside the window while a
     * configured category exception still gets through; expiry restores delivery.
     */
    @Test
    fun snoozeSuppressesRoutineAlertsOutsideQuietHoursButNotCategoryExceptions() = runBlocking {
        settings.setQuietHourExceptions(QuietHoursException.defaults)
        settings.setSnoozeUntil(System.currentTimeMillis() + 60 * 60 * 1000L)
        val center = NotificationCenter(context)
        assertTrue(
            "persisted snooze never reached the process-wide policy",
            awaitCondition(10_000) { NotificationQuietHoursPolicy.suppressRoutineAlerts(null) },
        )

        manager.cancelAll()
        center.notifyChargingSession(10 * 60_000L)
        assertNoNotification("Charging session recorded")

        center.notifyMonitorStopped()
        awaitNotification("Battery monitor stopped", present = true)

        center.notifyBatteryTemperature(42.0)
        awaitNotification("Battery temperature elevated", present = true)

        NotificationQuietHoursPolicy.configureSnooze(System.currentTimeMillis() - 1L)
        manager.cancelAll()
        center.notifyChargingSession(10 * 60_000L)
        awaitNotification("Charging session recorded", present = true)
    }

    /**
     * Item 73 (notification half): a monitor-stop alert is posted, carries no snooze
     * action (snoozing it would hide the fact that monitoring ended), and is
     * auto-cancelled when the user opens it.
     */
    @Test
    fun monitorStoppedNotificationIsPostedWithoutSnoozeAction() {
        val center = NotificationCenter(context)
        manager.cancelAll()
        center.notifyMonitorStopped()
        awaitNotification("Battery monitor stopped", present = true)

        val posted = manager.activeNotifications
            .first { titleOf(it) == "Battery monitor stopped" }
            .notification
        val actionTitles = posted.actions?.filterNotNull()?.mapNotNull { it.title?.toString() }.orEmpty()
        assertEquals(listOf("Open settings"), actionTitles)
        assertTrue(
            "monitor-stop alert must not offer snooze",
            actionTitles.none { it.contains("Snooze") },
        )
        assertTrue(posted.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    private fun grantNotificationAccess() {
        shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
        shell("appops set ${context.packageName} POST_NOTIFICATION allow")
        assertTrue(
            "POST_NOTIFICATIONS could not be enabled for the QA package",
            awaitCondition(5_000) {
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            },
        )
    }

    private fun auditChannelId(): String =
        manager.notificationChannels.first { it.name == AUDIT_CHANNEL_NAME }.id

    private fun titles(): List<String> = manager.activeNotifications.mapNotNull { titleOf(it) }

    private fun titleOf(statusBarNotification: android.service.notification.StatusBarNotification): String? =
        statusBarNotification.notification.extras
            .getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()

    private fun awaitNotification(title: String, present: Boolean, timeoutMillis: Long = 5_000) {
        assertTrue(
            "notification '$title' ${if (present) "was not posted" else "was unexpectedly posted"}",
            awaitCondition(timeoutMillis) { titles().contains(title) == present },
        )
    }

    private fun assertNoNotification(title: String) {
        // NotificationManager.notify is synchronous in-process; a short settle window
        // still catches an unexpected asynchronous post.
        SystemClock.sleep(400)
        assertFalse("notification '$title' was unexpectedly posted", titles().contains(title))
    }

    private fun awaitCondition(
        timeoutMillis: Long = 5_000,
        condition: () -> Boolean,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(25)
        }
        return condition()
    }

    private fun quietWindowAroundNow(): Pair<Int, Int> {
        val minute = currentMinuteOfDay()
        val start = Math.floorMod(minute - 2, NotificationQuietHours.MINUTES_PER_DAY)
        val end = Math.floorMod(minute + 3, NotificationQuietHours.MINUTES_PER_DAY)
        return start to end
    }

    private fun currentMinuteOfDay(): Int {
        val calendar = java.util.Calendar.getInstance()
        return calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
            calendar.get(java.util.Calendar.MINUTE)
    }

    private fun shell(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return try {
            FileInputStream(descriptor.fileDescriptor).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        } finally {
            descriptor.close()
        }
    }

    private companion object {
        const val AUDIT_CHANNEL_NAME = "Audit results"
        const val QUIET_START = 22 * 60
        const val QUIET_END = 7 * 60
        const val SNOOZE_SENTINEL_MILLIS = 90 * 60 * 1000L
    }
}
