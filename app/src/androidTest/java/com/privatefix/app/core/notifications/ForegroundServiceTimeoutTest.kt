package com.privatefix.app.core.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream

/**
 * Device tests for the item 73 monitor lifecycle: the foreground service writes a
 * heartbeat and clears a stale stop reason while running, the stop action flips the
 * persisted state and records a reason (no silent "on" state), and the ongoing card
 * is torn down. The platform-timeout branch of item 73 and item 120 is not exercised
 * here: the service is declared `specialUse`, and API 37 enforces `Service.onTimeout`
 * only for dataSync / mediaProcessing / shortService foreground types (see the report).
 */
@RunWith(AndroidJUnit4::class)
class ForegroundServiceTimeoutTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val settings by lazy { SettingsRepository(context) }
    private val manager: NotificationManager by lazy {
        context.getSystemService(NotificationManager::class.java)
    }

    @Before
    fun setUp() {
        grantNotificationAccess()
        // Notification suites share a process; stop any monitor left by a prior class
        // so the static running flag cannot suppress this class's service start.
        BatteryNotificationService.stop(context)
        Thread.sleep(1_000)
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
            awaitCondition(60_000) { !ongoingMonitorCard() },
        )
        runBlocking {
            settings.setPersistentBatteryNotificationEnabled(false)
            settings.setMonitorHeartbeat(0L)
            settings.setMonitorStopReason(null)
        }
        manager.cancelAll()
    }

    /**
     * Item 73: enabling the monitor through the real activity path starts the service,
     * publishes a heartbeat, clears a stale stop reason, and posts the ongoing card.
     */
    @Test
    fun enabledMonitorPublishesHeartbeatAndClearsStaleStopReason() {
        runBlocking {
            settings.setMonitorStopReason("stale reason from a previous run")
            settings.setPersistentBatteryNotificationEnabled(true)
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            val heartbeat = runBlocking {
                withTimeout(60_000) { settings.monitorHeartbeatMillis.first { it > 0L } }
            }
            assertTrue("service never published a heartbeat", heartbeat > 0L)
            assertNull(
                "starting the monitor must clear a stale stop reason",
                runBlocking { settings.monitorStopReason.first() },
            )
            assertTrue(runBlocking { settings.persistentBatteryNotificationEnabled.first() })
            assertTrue(
                "ongoing monitor card was not posted",
                awaitCondition(60_000) { ongoingMonitorCard() },
            )
        }
    }

    /**
     * Item 73: the stop action carried by the monitor notification must turn the
     * persisted monitor state off, zero the heartbeat, and record why it stopped, so
     * the UI cannot keep showing an "on" state without a live service.
     */
    @Test
    fun stopActionFlipsMonitorStateOffAndRecordsReason() {
        runBlocking {
            settings.setPersistentBatteryNotificationEnabled(true)
            settings.setMonitorHeartbeat(0L)
            settings.setMonitorStopReason(null)
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            // This test covers the stop action; start the monitor explicitly so the
            // result cannot depend on activity/settings flow timing from a prior test.
            // Long full-suite runs can transiently refuse a background start; retry a
            // few times after re-granting notifications instead of masking a real stop.
            var heartbeat = false
            for (attempt in 1..3) {
                grantNotificationAccess()
                BatteryNotificationService.stop(context)
                SystemClock.sleep(500)
                BatteryNotificationService.start(context)
                heartbeat = runCatching {
                    runBlocking {
                        withTimeout(15_000) {
                            settings.monitorHeartbeatMillis.first { it > 0L }
                        }
                    }
                }.isSuccess
                if (heartbeat) break
            }
            assertTrue("service never published a heartbeat", heartbeat)

            context.startForegroundService(
                Intent(context, BatteryNotificationService::class.java).apply {
                    action = NotificationCenter.ACTION_STOP_MONITOR
                },
            )

            val reason = runBlocking {
                withTimeout(60_000) { settings.monitorStopReason.first { it != null } }
            }
            assertEquals("Stopped from the notification.", reason)
            assertFalse(
                "monitor preference stayed enabled after the service stopped",
                runBlocking { settings.persistentBatteryNotificationEnabled.first() },
            )
            runBlocking {
                withTimeout(60_000) {
                    settings.monitorHeartbeatMillis.first { it == 0L }
                }
            }
            assertTrue(
                "ongoing monitor card survived the stop",
                awaitCondition(60_000) { !ongoingMonitorCard() },
            )
        }
    }

    private fun grantNotificationAccess() {
        shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
        shell("appops set ${context.packageName} POST_NOTIFICATION allow")
        assertTrue(
            "POST_NOTIFICATIONS could not be enabled for the QA package",
            awaitCondition(5_000) {
                NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                    (
                        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                        )
            },
        )
    }

    private fun ongoingMonitorCard(): Boolean = manager.activeNotifications.any { posted ->
        posted.isOngoing &&
            posted.notification.extras
                .getCharSequence(Notification.EXTRA_TITLE)
                ?.toString()
                ?.startsWith("Battery ") == true
    }

    private fun awaitCondition(timeoutMillis: Long, condition: () -> Boolean): Boolean {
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
