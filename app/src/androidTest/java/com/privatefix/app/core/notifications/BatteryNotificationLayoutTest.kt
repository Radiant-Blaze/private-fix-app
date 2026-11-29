package com.privatefix.app.core.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.MainActivity
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream

/**
 * Item 69 / item 71: the monitor must use a standard BigText notification with no
 * custom RemoteViews. This is the contract required for Android 16 Live Updates and
 * the recommended shape on every other version.
 */
@RunWith(AndroidJUnit4::class)
class BatteryNotificationLayoutTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val settings by lazy { SettingsRepository(context) }
    private val manager: NotificationManager by lazy {
        context.getSystemService(NotificationManager::class.java)
    }

    @Before
    fun setUp() {
        grantNotificationAccess()
        runBlocking {
            settings.setNotificationHistoryEnabled(false)
            settings.setPersistentBatteryNotificationEnabled(false)
            settings.setMonitorHeartbeat(0L)
            settings.setMonitorStopReason(null)
        }
        manager.cancelAll()
    }

    @After
    fun tearDown() {
        BatteryNotificationService.stop(context)
        assertTrue(
            "foreground monitor card did not go away after stopService",
            awaitTrue(20_000) { ongoingMonitorCard() == null },
        )
        runBlocking {
            settings.setPersistentBatteryNotificationEnabled(false)
            settings.setMonitorHeartbeat(0L)
            settings.setMonitorStopReason(null)
        }
        manager.cancelAll()
    }

    @Test
    fun monitorUsesStandardBigTextProgressAndActions() {
        runBlocking { settings.setPersistentBatteryNotificationEnabled(true) }

        ActivityScenario.launch(MainActivity::class.java).use {
            runBlocking {
                withTimeout(20_000) { settings.monitorHeartbeatMillis.first { it > 0L } }
            }
            val posted = awaitCondition(20_000) { ongoingMonitorCard() }
            assertNotNull("the ongoing monitor notification was not posted", posted)
            val notification = posted!!.notification
            assertTrue("monitor notification must be ongoing", posted.isOngoing)

            val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            assertTrue("title must identify the battery card: $title", title?.startsWith("Battery ") == true)
            assertEquals(
                "Battery monitor",
                notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            )

            val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            assertTrue("content text must keep source/power/temperature: $text", text?.contains(" · ") == true)

            val bigText = notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            assertTrue("expanded text must state recency: $bigText", bigText?.contains("Updated ") == true)
            assertTrue(
                "expanded text must keep electrical detail: $bigText",
                bigText?.contains(" · ") == true,
            )

            val template = notification.extras.getCharSequence(Notification.EXTRA_TEMPLATE)?.toString()
            assertTrue("notification must use BigTextStyle, saw $template", template?.contains("BigTextStyle") == true)
            assertNull("standard notification must not attach contentView", notification.contentView)
            assertNull("standard notification must not attach bigContentView", notification.bigContentView)

            val actionTitles = notification.actions.orEmpty().mapNotNull { it.title?.toString() }
            assertTrue(
                "expected Open Battery Lab and Stop monitor, saw $actionTitles",
                actionTitles.contains("Open Battery Lab") && actionTitles.contains("Stop monitor"),
            )
            assertTrue(
                "every action must carry an intent",
                notification.actions.orEmpty().all { it.actionIntent != null },
            )

            assertEquals(
                "progress bar maximum",
                100,
                notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1),
            )
            val progress = notification.extras.getInt(Notification.EXTRA_PROGRESS, -1)
            assertTrue("progress must be a valid battery percentage: $progress", progress in 0..100)
            assertFalse(
                "battery level progress must be determinate",
                notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
            )
            assertFalse(
                "standard body must not be colorized",
                notification.extras.getBoolean(Notification.EXTRA_COLORIZED, false),
            )
            assertEquals(
                "standard body must not be a group summary",
                0,
                notification.flags and Notification.FLAG_GROUP_SUMMARY,
            )

            val availability = BatteryNotificationService.promotedOngoingAvailability(context)
            val promoted = notification.extras.getBoolean(
                PromotedOngoingPolicy.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            )
            if (availability == PromotedOngoingAvailability.AVAILABLE &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            ) {
                assertTrue("eligible Live Update must request promotion", promoted)
                assertTrue(
                    "eligible body must satisfy the platform checks",
                    notification.hasPromotableCharacteristics(),
                )
            } else {
                assertFalse("ineligible body must not request promotion", promoted)
            }
        }
    }

    /**
     * Regression: unplugging must refresh the ongoing card without opening the app.
     * The service listens to the power/battery broadcasts in addition to its loop.
     */
    @Test
    fun unplugRefreshesOngoingNotificationWithoutOpeningApp() {
        runBlocking { settings.setPersistentBatteryNotificationEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            runBlocking {
                withTimeout(20_000) { settings.monitorHeartbeatMillis.first { it > 0L } }
            }
            assertNotNull("monitor card was not posted", awaitCondition(20_000) { ongoingMonitorCard() })
            shell("dumpsys battery unplug")
            shell("dumpsys battery set status 3")
            try {
                val refreshed = awaitCondition(30_000) {
                    ongoingMonitorCard()?.takeIf { posted ->
                        val title = posted.notification.extras
                            .getCharSequence(Notification.EXTRA_TITLE)
                            ?.toString()
                            .orEmpty()
                        val text = posted.notification.extras
                            .getCharSequence(Notification.EXTRA_TEXT)
                            ?.toString()
                            .orEmpty()
                        "Discharging" in title || "No power" in text || "Discharging" in text
                    }
                }
                assertNotNull(
                    "unplug did not refresh the ongoing notification; open-app requirement regressed",
                    refreshed,
                )
            } finally {
                shell("dumpsys battery reset")
            }
        }
    }

    private fun ongoingMonitorCard(): android.service.notification.StatusBarNotification? =
        manager.activeNotifications.firstOrNull { posted ->
            posted.isOngoing &&
                posted.notification.extras
                    .getCharSequence(Notification.EXTRA_TITLE)
                    ?.toString()
                    ?.startsWith("Battery ") == true
        }

    private fun awaitCondition(
        timeoutMillis: Long,
        condition: () -> android.service.notification.StatusBarNotification?,
    ): android.service.notification.StatusBarNotification? {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            condition()?.let { return it }
            SystemClock.sleep(50)
        }
        return condition()
    }

    private fun grantNotificationAccess() {
        shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
        shell("appops set ${context.packageName} POST_NOTIFICATION allow")
        assertTrue(
            "POST_NOTIFICATIONS could not be enabled for the QA package",
            awaitTrue(5_000) {
                NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                    (
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                        )
            },
        )
    }

    private fun awaitTrue(timeoutMillis: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(50)
        }
        return condition()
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
}
