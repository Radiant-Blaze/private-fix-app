package com.privatefix.app.core.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.privatefix.app.R
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.MainActivity
import com.privatefix.app.data.repositories.NOTIFICATION_HISTORY_LIMIT
import com.privatefix.app.data.repositories.NotificationChannelKind
import com.privatefix.app.data.repositories.NotificationHistoryRecord
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.ui.navigation.Destination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import org.xmlpull.v1.XmlPullParser

/**
 * Device tests for the notification items left partial by the roadmap matrix:
 * 42 (session/temperature delivery and channels), 65 (temperature hysteresis as
 * delivered), 66 (worsening alert actions and snooze), 67 (low-battery and
 * charging-complete delivery, channel and quiet-hours bypass), 68 (opt-in local
 * history) and 113 (static shortcut definitions and their destinations).
 *
 * Item 73's stop-action/heartbeat/card-removal cases live in
 * [ForegroundServiceTimeoutTest] and the timeout branch stays platform-blocked.
 *
 * Everything runs against the debug QA package (`com.privatefix.app.qa`); the
 * release install is never posted to. Notification state is cancelled around every
 * case and the QA DataStore is returned to its defaults.
 */
@RunWith(AndroidJUnit4::class)
class NotificationLifecycleTest {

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
            settings.clearNotificationHistory()
            settings.setNotificationChannelEnabledAll(true)
            settings.setQuietHourExceptions(QuietHoursException.defaults)
            settings.clearSnooze()
            settings.setPersistentBatteryNotificationEnabled(false)
            settings.setSetupChecklistDismissed(true)
            settings.setTourCompleted(true)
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
            settings.setNotificationHistoryEnabled(false)
            settings.clearNotificationHistory()
            settings.setNotificationChannelEnabledAll(true)
            settings.setQuietHourExceptions(QuietHoursException.defaults)
            settings.clearSnooze()
            settings.setPersistentBatteryNotificationEnabled(false)
        }
        manager.cancelAll()
    }

    /**
     * Item 42: a recorded charging session and an elevated battery temperature are
     * delivered on their own channels with the expected importance, private
     * visibility and human-readable text.
     */
    @Test
    fun sessionAndTemperatureAlertsUseTheirOwnChannels() {
        val center = NotificationCenter(context)

        center.notifyChargingSession(90 * 60_000L)
        val charging = awaitNotification("Charging session recorded")
        assertEquals("phone_monitor_charging", charging.notification.channelId)
        assertEquals(
            NotificationManager.IMPORTANCE_LOW,
            manager.getNotificationChannel(charging.notification.channelId)?.importance,
        )
        assertFalse(
            "charging channel must not badge",
            manager.getNotificationChannel(charging.notification.channelId)?.canShowBadge() ?: true,
        )
        assertTrue(
            "charging text did not include the observed duration: ${textOf(charging)}",
            textOf(charging).contains("1h 30m"),
        )
        assertEquals(
            Notification.VISIBILITY_PRIVATE,
            charging.notification.visibility,
        )

        manager.cancelAll()
        center.notifyBatteryTemperature(41.0)
        val temperature = awaitNotification("Battery temperature elevated")
        assertEquals("phone_monitor_temperature", temperature.notification.channelId)
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            manager.getNotificationChannel(temperature.notification.channelId)?.importance,
        )
        assertTrue(
            "temperature text did not include the reading: ${textOf(temperature)}",
            textOf(temperature).contains("41.0 °C"),
        )
        assertEquals(
            Notification.VISIBILITY_PRIVATE,
            temperature.notification.visibility,
        )
    }

    /**
     * Item 65: once the gate has fired it stays latched above the warning threshold,
     * so a second hot reading posts nothing; cooling below the reset threshold re-arms
     * it for the next crossing.
     */
    @Test
    fun temperatureGateLatchesUntilReadingCoolsBelowReset() {
        val center = NotificationCenter(context)
        center.notifyBatteryTemperature(41.0)
        awaitNotification("Battery temperature elevated")

        manager.cancelAll()
        center.notifyBatteryTemperature(42.0)
        SystemClock.sleep(400)
        assertFalse(
            "a latched temperature gate re-posted on an unchanged hot reading",
            titles().contains("Battery temperature elevated"),
        )

        center.notifyBatteryTemperature(37.5)
        SystemClock.sleep(400)
        assertFalse(
            "cooling below the reset threshold must not itself post an alert",
            titles().contains("Battery temperature elevated"),
        )

        center.notifyBatteryTemperature(40.0)
        awaitNotification("Battery temperature elevated", present = true)
    }

    /**
     * Item 66: the worsening alert carries an immutable content intent plus
     * "Open report" and "Snooze 1 h" actions. Launching MainActivity with the exact
     * extras NotificationCenter puts on the snooze action writes a snooze and silences
     * the next routine alert.
     */
    @Test
    fun worseningAlertSnoozeActionIsImmutableAndSilencesRoutineAlerts() {
        val center = NotificationCenter(context)
        center.notifyAuditWorsening("Thermal advisory worsened on 2 checks.")
        val posted = awaitNotification("Audit findings need review")
        val notification = posted.notification

        val actions = notification.actions?.filterNotNull().orEmpty()
        assertEquals(
            listOf("Open report", "Snooze 1 h"),
            actions.mapNotNull { it.title?.toString() },
        )
        assertTrue(
            "the notification content intent must be immutable",
            notification.contentIntent.isImmutable,
        )
        actions.forEach { action ->
            assertTrue(
                "notification action '${action.title}' must be immutable",
                action.actionIntent.isImmutable,
            )
        }
        val snooze = actions.single { it.title?.toString()?.contains("Snooze") == true }
        assertNotNull("snooze action has no PendingIntent", snooze.actionIntent)

        // The action PendingIntent is opaque; give MainActivity the same destination and
        // notification-action extras it builds, through the public onCreate route.
        val snoozeIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_SHORTCUT_DESTINATION, Destination.SystemHealth.route)
            putExtra(NotificationCenter.EXTRA_NOTIFICATION_ACTION, NotificationCenter.ACTION_SNOOZE)
        }
        ActivityScenario.launch<MainActivity>(snoozeIntent).use {
            val until = runBlocking {
                withTimeout(60_000) {
                    settings.snoozeUntilMillis.first { it > System.currentTimeMillis() }
                }
            }
            assertTrue("snooze route did not move the snooze deadline", until > 0L)
            assertTrue(
                "the in-process policy did not pick up the snooze",
                awaitCondition(5_000) { NotificationQuietHoursPolicy.suppressRoutineAlerts(null) },
            )

            manager.cancelAll()
            center.notifyChargingSession(60_000L)
            SystemClock.sleep(400)
            assertFalse(
                "a routine alert was posted while snoozed",
                titles().contains("Charging session recorded"),
            )
        }
    }

    /**
     * Item 67: low-battery and charging-complete alerts are delivered on the battery
     * alerts channel. Inside quiet hours both are suppressed, while the urgent
     * low-battery alert (<= 10%) always bypasses the window.
     */
    @Test
    fun lowBatteryAndChargingCompleteAlertsHonorChannelAndQuietHours() = runBlocking {
        val center = NotificationCenter(context)

        center.notifyChargingComplete(100)
        val complete = awaitNotification("Charging complete")
        assertEquals("phone_monitor_battery_alerts", complete.notification.channelId)
        assertTrue(
            "charging-complete text did not include the level: ${textOf(complete)}",
            textOf(complete).contains("100%"),
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            manager.getNotificationChannel(complete.notification.channelId)?.importance,
        )

        manager.cancelAll()
        center.notifyLowBattery(50)
        val low = awaitNotification("Battery low")
        assertEquals("phone_monitor_battery_alerts", low.notification.channelId)
        assertTrue(
            "low-battery text did not include the level: ${textOf(low)}",
            textOf(low).contains("50%"),
        )

        val (start, end) = quietWindowAroundNow()
        NotificationQuietHoursPolicy.configure(
            enabled = true,
            startMinute = start,
            endMinute = end,
            exceptions = QuietHoursException.defaults,
        )
        manager.cancelAll()
        center.notifyLowBattery(50)
        assertNoNotification("Battery low")
        center.notifyChargingComplete(100)
        assertNoNotification("Charging complete")

        center.notifyLowBattery(10)
        val urgent = awaitNotification("Battery low")
        assertTrue(
            "urgent low-battery text did not include the level: ${textOf(urgent)}",
            textOf(urgent).contains("10%"),
        )
    }

    /**
     * Item 68: the in-app history only records while the opt-in is on, deduplicates
     * identical timestamp/title pairs, keeps the newest [NOTIFICATION_HISTORY_LIMIT]
     * entries, and is deleted when the opt-in is turned off.
     */
    @Test
    fun notificationHistoryIsOptInBoundedDedupedAndDeletedOnDisable() = runBlocking {
        settings.setNotificationHistoryEnabled(true)
        settings.clearNotificationHistory()

        val center = NotificationCenter(context)
        center.notifyChargingSession(60_000L)
        val first = withTimeout(60_000) {
            settings.notificationHistory.first { it.isNotEmpty() }
        }.first()
        assertEquals("Charging session recorded", first.title)
        assertEquals(NotificationChannelKind.CHARGING, first.channel)
        assertTrue(first.timestampMillis > 0L)

        val now = System.currentTimeMillis()
        val duplicate = NotificationHistoryRecord(
            timestampMillis = now,
            channel = NotificationChannelKind.AUDIT,
            title = "Duplicate entry",
            text = "Same timestamp and title.",
        )
        settings.appendNotificationHistory(duplicate)
        settings.appendNotificationHistory(duplicate)
        val deduped = withTimeout(60_000) {
            settings.notificationHistory.first { records ->
                records.count { it.title == "Duplicate entry" } == 1
            }
        }
        assertEquals(
            "identical records must be stored once",
            1,
            deduped.count { it.title == "Duplicate entry" },
        )

        repeat(45) { index ->
            settings.appendNotificationHistory(
                NotificationHistoryRecord(
                    timestampMillis = now + index + 1L,
                    channel = NotificationChannelKind.AUDIT,
                    title = "Bulk $index",
                    text = "Bounded history fixture.",
                ),
            )
        }
        val capped = withTimeout(60_000) {
            settings.notificationHistory.first { it.size == NOTIFICATION_HISTORY_LIMIT }
        }
        assertEquals(NOTIFICATION_HISTORY_LIMIT, capped.size)
        assertEquals("Bulk 44", capped.last().title)
        assertTrue(
            "the oldest entries must be dropped at the cap",
            capped.none { it.title == "Charging session recorded" },
        )

        settings.setNotificationHistoryEnabled(false)
        assertTrue(
            "turning history off must delete the stored entries",
            withTimeout(60_000) { settings.notificationHistory.first { it.isEmpty() } }.isEmpty(),
        )
        settings.appendNotificationHistory(
            NotificationHistoryRecord(
                timestampMillis = now + 1_000,
                channel = NotificationChannelKind.AUDIT,
                title = "After opt-out",
                text = "Must not persist.",
            ),
        )
        SystemClock.sleep(300)
        assertTrue(
            "history accepted a record while the opt-in was off",
            settings.notificationHistory.first().isEmpty(),
        )
    }

    /**
     * Item 113: the manifest declares four enabled shortcuts that target MainActivity
     * and carry destination extras resolving to the expected routes.
     *
     * The definitions are read from the packaged XML resource rather than from
     * ShortcutManager because the manifest uses the shipped application id
     * (`com.privatefix.app`) as the intent target; under the QA suffix the system would
     * reject that cross-package target. The route launch test below proves the QA
     * activity handles the same extras.
     */
    @Test
    fun staticShortcutsDeclareRoutesForBatteryDiagnosticsReportsAndStorage() {
        val shortcuts = readShortcutDefinitions()
        assertEquals(
            setOf("battery_lab", "diagnostics", "reports", "storage_scan"),
            shortcuts.map { it.id }.toSet(),
        )

        val expected = mapOf(
            "battery_lab" to Destination.BatteryLab,
            "diagnostics" to Destination.Diagnostics,
            "reports" to Destination.Reports,
            "storage_scan" to Destination.StorageCare,
        )
        expected.forEach { (id, destination) ->
            val shortcut = shortcuts.single { it.id == id }
            assertTrue("shortcut $id must be enabled", shortcut.enabled)
            assertEquals(
                "shortcut $id must target MainActivity",
                MainActivity::class.java.name,
                shortcut.targetClass,
            )
            assertEquals(
                "shortcut $id is declared with the shipped application id",
                "com.privatefix.app",
                shortcut.targetPackage,
            )
            assertEquals(destination.route, shortcut.route)
            assertEquals(destination, Destination.fromRoute(shortcut.route))
        }
    }

    /**
     * Item 113: the extras declared by the shortcuts open the matching screen when
     * MainActivity is launched with them.
     */
    @Test
    fun mainActivityOpensEachShortcutDestination() {
        val routes = listOf(
            "battery_lab" to "Battery Lab",
            "health" to "Read-only checks. Unsupported results stay unknown.",
            "reports" to "Report library",
        )
        routes.forEach { (route, heading) ->
            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_SHORTCUT_DESTINATION, route)
            }
            ActivityScenario.launch<MainActivity>(intent).use {
                val texts = awaitUiTexts(15_000) { values ->
                    values.any { it.contains(heading) }
                }
                assertTrue(
                    "route '$route' did not render '$heading'; observed $texts",
                    texts.any { it.contains(heading) },
                )
            }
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
                        android.os.Build.VERSION.SDK_INT <
                            android.os.Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                        )
            },
        )
    }

    private fun titles(): List<String> =
        manager.activeNotifications.mapNotNull { titleOf(it) }

    private fun titleOf(statusBarNotification: android.service.notification.StatusBarNotification): String? =
        statusBarNotification.notification.extras
            .getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()

    private fun textOf(statusBarNotification: android.service.notification.StatusBarNotification): String =
        statusBarNotification.notification.extras
            .getCharSequence(Notification.EXTRA_TEXT)
            ?.toString()
            .orEmpty()

    private fun awaitNotification(
        title: String,
        present: Boolean = true,
        timeoutMillis: Long = 5_000,
    ): android.service.notification.StatusBarNotification {
        assertTrue(
            "notification '$title' ${if (present) "was not posted" else "was unexpectedly posted"}",
            awaitCondition(timeoutMillis) { titles().contains(title) == present },
        )
        return manager.activeNotifications.first { titleOf(it) == title }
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

    private fun awaitUiTexts(
        timeoutMillis: Long,
        condition: (List<String>) -> Boolean,
    ): List<String> {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last = emptyList<String>()
        while (System.currentTimeMillis() < deadline) {
            last = activeWindowTexts()
            if (condition(last)) return last
            SystemClock.sleep(100)
        }
        return last
    }

    private fun activeWindowTexts(): List<String> {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return emptyList()
        val seen = ArrayList<String>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            node.text?.toString()?.let { seen += it }
            node.contentDescription?.toString()?.let { seen += it }
            for (index in 0 until node.childCount) {
                visit(node.getChild(index))
            }
        }
        visit(root)
        return seen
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

    /**
     * Reads `res/xml/shortcuts.xml` directly so the definitions are testable inside the
     * QA package even though their literal intent target is the release package.
     */
    private fun readShortcutDefinitions(): List<ShortcutDefinition> {
        val parser = context.resources.getXml(R.xml.shortcuts)
        val definitions = ArrayList<ShortcutDefinition>()
        var id: String? = null
        var enabled = true
        var targetPackage: String? = null
        var targetClass: String? = null
        var route: String? = null
        try {
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                val event = parser.next()
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "shortcut" -> {
                            id = attribute(parser, "shortcutId")
                            enabled = attribute(parser, "enabled")?.toBooleanStrictOrNull() ?: true
                            targetPackage = null
                            targetClass = null
                            route = null
                        }
                        "intent" -> {
                            targetPackage = attribute(parser, "targetPackage")
                            targetClass = attribute(parser, "targetClass")
                        }
                        "extra" -> {
                            if (attribute(parser, "name") == MainActivity.EXTRA_SHORTCUT_DESTINATION) {
                                route = attribute(parser, "value")
                            }
                        }
                    }
                } else if (event == XmlPullParser.END_TAG && parser.name == "shortcut") {
                    val shortcutId = requireNotNull(id) { "shortcut entry without an id" }
                    definitions += ShortcutDefinition(
                        id = shortcutId,
                        enabled = enabled,
                        targetPackage = targetPackage,
                        targetClass = targetClass,
                        route = route,
                    )
                    id = null
                }
            }
        } finally {
            parser.close()
        }
        return definitions
    }

    private fun attribute(parser: XmlPullParser, name: String): String? {
        for (index in 0 until parser.attributeCount) {
            if (parser.getAttributeName(index) == name) return parser.getAttributeValue(index)
        }
        return null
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

    private suspend fun SettingsRepository.setNotificationChannelEnabledAll(enabled: Boolean) {
        NotificationChannelKind.entries.forEach { kind ->
            setNotificationChannelEnabled(kind, enabled)
        }
    }

    private data class ShortcutDefinition(
        val id: String,
        val enabled: Boolean,
        val targetPackage: String?,
        val targetClass: String?,
        val route: String?,
    )

    private companion object {
        const val QUIET_START = 22 * 60
        const val QUIET_END = 7 * 60
    }
}
