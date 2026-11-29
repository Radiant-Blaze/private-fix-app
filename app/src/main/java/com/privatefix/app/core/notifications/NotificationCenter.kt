package com.privatefix.app.core.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.privatefix.app.MainActivity
import com.privatefix.app.R
import com.privatefix.app.core.utils.formatDuration
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.data.repositories.NotificationChannelKind
import com.privatefix.app.data.repositories.NotificationHistoryRecord
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.ui.navigation.Destination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Process-wide delivery gate, filled from DataStore by each NotificationCenter
 * instance (and refreshed by the activity while it is open). Defaults are permissive
 * so a cold start never swallows an alert that the user has not disabled.
 */
internal object NotificationDeliveryState {
    @Volatile
    private var channels: Map<NotificationChannelKind, Boolean> = emptyMap()

    fun update(channels: Map<NotificationChannelKind, Boolean>) {
        this.channels = channels
    }

    fun channelEnabled(kind: NotificationChannelKind): Boolean = channels[kind] ?: true
}

/**
 * Event-based local notifications. This class does not start a service; callers
 * post only from an existing foreground event. The optional ongoing battery pill
 * lives in BatteryNotificationService and is user-controlled.
 */
class NotificationCenter(context: Context) {

    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)
    private val temperatureGate = BatteryTemperatureAlertGate()
    private val historyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsRepository by lazy { SettingsRepository(appContext) }

    init {
        createChannels()
        historyScope.launch {
            runCatching {
                val channels = settingsRepository.notificationChannels.first()
                NotificationDeliveryState.update(channels)
                NotificationQuietHoursPolicy.configureExceptions(
                    settingsRepository.quietHourExceptions.first(),
                )
                NotificationQuietHoursPolicy.configureSnooze(
                    settingsRepository.snoozeUntilMillis.first(),
                )
            }
        }
    }

    fun notifyAuditComplete(overallStatus: String) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT)) return
        val label = when (overallStatus) {
            "HEALTHY" -> "Healthy"
            "WARNING" -> "Warning"
            "CRITICAL" -> "Critical"
            else -> "Unknown"
        }
        post(
            id = ID_AUDIT,
            kind = NotificationChannelKind.AUDIT,
            channelId = CHANNEL_AUDIT,
            title = "Audit complete",
            text = "Overall: $label. Open Phone Monitor to review the local report.",
            destination = Destination.SystemHealth.route,
            actionLabel = "Open report",
        )
    }

    fun notifyAuditWorsening(summary: String) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.AUDIT)) return
        post(
            id = ID_AUDIT_WORSENING,
            kind = NotificationChannelKind.AUDIT,
            channelId = CHANNEL_AUDIT,
            title = "Audit findings need review",
            text = summary.take(MAX_NOTIFICATION_TEXT_LENGTH),
            destination = Destination.SystemHealth.route,
            actionLabel = "Open report",
        )
    }

    /**
     * Notify-only scheduled Storage Care scan. The count is the number of review
     * candidates the background scan found; the worker never deletes or selects
     * anything, so the copy always says a review is required.
     */
    fun notifyScheduledScan(removableCount: Int) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts()) return
        val text = if (removableCount > 0) {
            "$removableCount file(s) match the review rules. Nothing was deleted — open Storage Care to review."
        } else {
            "No files matched the review rules this time. Nothing was deleted."
        }
        post(
            id = ID_STORAGE_SCAN,
            kind = NotificationChannelKind.STORAGE_SCAN,
            channelId = CHANNEL_STORAGE_SCAN,
            title = "Scheduled storage scan finished",
            text = text.take(MAX_NOTIFICATION_TEXT_LENGTH),
            destination = Destination.StorageCare.route,
            actionLabel = "Review",
            snoozeable = false,
        )
    }

    fun notifyChargingSession(durationMillis: Long) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts()) return
        post(
            id = ID_CHARGING,
            kind = NotificationChannelKind.CHARGING,
            channelId = CHANNEL_CHARGING,
            title = "Charging session recorded",
            text = "Observed session: ${formatDuration(durationMillis)}. Open Battery Lab for details.",
            destination = Destination.BatteryLab.route,
        )
    }

    fun notifyBatteryTemperature(temperatureCelsius: Double) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.TEMPERATURE)) return
        if (!temperatureGate.shouldNotify(temperatureCelsius)) return
        post(
            id = ID_TEMPERATURE,
            kind = NotificationChannelKind.TEMPERATURE,
            channelId = CHANNEL_TEMPERATURE,
            title = "Battery temperature elevated",
            text = "Battery sensor reports ${formatTemperature(temperatureCelsius)}. Let the device cool.",
            destination = Destination.BatteryLab.route,
        )
    }

    fun notifyLowBattery(percentage: Int) {
        // An urgent (<=10%) alert is safety-relevant and always bypasses quiet hours.
        val urgent = percentage <= 10
        if (!urgent &&
            NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.BATTERY_ALERTS)
        ) return
        post(
            id = ID_LOW_BATTERY,
            kind = NotificationChannelKind.BATTERY_ALERTS,
            channelId = CHANNEL_BATTERY_ALERTS,
            title = "Battery low",
            text = "$percentage% remaining. Connect a charger if you need more runtime.",
            destination = Destination.BatteryLab.route,
        )
    }

    /** User-defined threshold crossing while the optional monitor is running. */
    fun notifyBatteryLevelThreshold(percentage: Int, thresholdPercent: Int) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.BATTERY_ALERTS)) {
            return
        }
        post(
            id = ID_BATTERY_LEVEL_ALERT,
            kind = NotificationChannelKind.BATTERY_ALERTS,
            channelId = CHANNEL_BATTERY_ALERTS,
            title = "Battery at your alert level",
            text = "$percentage% remaining (your alert is ${thresholdPercent}%). " +
                "Connect a charger if you need more runtime.",
            destination = Destination.BatteryLab.route,
        )
    }

    fun notifyChargingComplete(percentage: Int) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.BATTERY_ALERTS)) return
        post(
            id = ID_CHARGING_COMPLETE,
            kind = NotificationChannelKind.BATTERY_ALERTS,
            channelId = CHANNEL_BATTERY_ALERTS,
            title = "Charging complete",
            text = "Battery reached $percentage%. You can disconnect the charger.",
            destination = Destination.BatteryLab.route,
        )
    }

    /**
     * Optional Battery Coach reminder that a charge passed the 80% mark. The
     * foreground monitor owns the once-per-session latch; this method only
     * delivers, so the existing Battery alerts toggle and quiet hours still win.
     */
    fun notifyChargeCoachThresholdReached(thresholdPercent: Int, percentage: Int) {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.BATTERY_ALERTS)) {
            return
        }
        post(
            id = ID_CHARGE_COACH,
            kind = NotificationChannelKind.BATTERY_ALERTS,
            channelId = CHANNEL_CHARGE_COACH,
            title = "Charging reminder",
            text = "Battery is $percentage% while charging (your ${thresholdPercent}% reminder). " +
                "You can unplug when convenient; nothing is changed automatically.",
            destination = Destination.BatteryLab.route,
        )
    }

    fun notifyMonitorStopped() {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts(QuietHoursException.MONITOR)) return
        post(
            id = ID_MONITOR,
            kind = NotificationChannelKind.MONITOR,
            channelId = CHANNEL_AUDIT,
            title = "Battery monitor stopped",
            text = "Android ended the foreground monitor. Open Phone Monitor to restart it.",
            destination = Destination.Settings.route,
            actionLabel = "Open settings",
            snoozeable = false,
        )
    }

    fun notifyMonthlyBatterySummary() {
        if (NotificationQuietHoursPolicy.suppressRoutineAlerts()) return
        post(
            id = ID_MONTHLY_BATTERY,
            kind = NotificationChannelKind.MONTHLY_BATTERY,
            channelId = CHANNEL_MONTHLY_BATTERY,
            title = "Monthly battery summary",
            text = "A new monthly battery summary is available in Battery Lab.",
            destination = Destination.BatteryLab.route,
        )
    }

    /**
     * Posts a one-off local notification so the user can verify permission, channel
     * toggles and quiet hours. Returns false when Android blocks notifications.
     */
    fun notifyTest(): Boolean {
        if (!canPost()) return false
        val channel = appContext.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(CHANNEL_AUDIT)
        if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
            return false
        }
        post(
            id = ID_TEST,
            kind = NotificationChannelKind.AUDIT,
            channelId = CHANNEL_AUDIT,
            title = "Test notification",
            text = "Local notifications work. Nothing was uploaded.",
            destination = Destination.Settings.route,
            respectChannelToggle = false,
        )
        return true
    }

    private fun createChannels() {
        val system = appContext.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_AUDIT,
                "Audit results",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "A local audit finished. No report content is shown on the lock screen."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHARGING,
                "Charging sessions",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "An observed charging session was saved."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TEMPERATURE,
                "Battery temperature",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "The battery sensor crossed the advisory temperature threshold."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BATTERY_ALERTS,
                "Battery alerts",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Low-battery and charging-complete alerts. No network content."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHARGE_COACH,
                "Battery coach reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Optional once-per-session reminder when a charge passes 80%. " +
                    "No charge limit is applied and no content leaves the device."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONTHLY_BATTERY,
                "Monthly battery summary",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "A new monthly battery summary is available."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_STORAGE_SCAN,
                "Scheduled storage scan",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "A background scan found files to review. Nothing is deleted automatically."
                setShowBadge(false)
            },
        )
    }

    @SuppressLint("MissingPermission")
    private fun post(
        id: Int,
        kind: NotificationChannelKind,
        channelId: String,
        title: String,
        text: String,
        destination: String = Destination.Overview.route,
        actionLabel: String? = null,
        snoozeable: Boolean = true,
        respectChannelToggle: Boolean = true,
    ) {
        if (!canPost()) return
        if (respectChannelToggle && !NotificationDeliveryState.channelEnabled(kind)) return
        val contentIntent = activityIntent(id, destination, null)
        val builder = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup("phone_monitor_event_$id")
            .setGroupSummary(true)
        if (actionLabel != null) {
            builder.addAction(
                0,
                actionLabel,
                activityIntent(id + ACTION_REQUEST_CODE_OFFSET, destination, null),
            )
        }
        if (snoozeable) {
            builder.addAction(
                0,
                "Snooze 1 h",
                activityIntent(id + SNOOZE_REQUEST_CODE_OFFSET, destination, ACTION_SNOOZE),
            )
        }
        val posted = runCatching {
            manager.notify(id, builder.build())
            true
        }.getOrDefault(false)
        if (posted) {
            // The repository checks the opt-in; attempting the write keeps the gate
            // authoritative even when this instance started before a preference change.
            val record = NotificationHistoryRecord(
                timestampMillis = System.currentTimeMillis(),
                channel = kind,
                title = title,
                text = text,
            )
            historyScope.launch { runCatching { settingsRepository.appendNotificationHistory(record) } }
        }
    }

    private fun activityIntent(
        requestCode: Int,
        destination: String,
        notificationAction: String?,
    ): PendingIntent = PendingIntent.getActivity(
        appContext,
        requestCode,
        Intent(appContext, MainActivity::class.java).apply {
            putExtra(EXTRA_SHORTCUT_DESTINATION, destination)
            if (notificationAction != null) {
                putExtra(EXTRA_NOTIFICATION_ACTION, notificationAction)
            }
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    companion object {
        const val EXTRA_SHORTCUT_DESTINATION = "shortcut_destination"
        const val EXTRA_NOTIFICATION_ACTION = "notification_action"
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_STOP_MONITOR = "stop_monitor"
        const val GROUP_STATUS = "phone_monitor_status_group"
        private const val ACTION_REQUEST_CODE_OFFSET = 50_000
        private const val SNOOZE_REQUEST_CODE_OFFSET = 70_000
        private const val MAX_NOTIFICATION_TEXT_LENGTH = 240
        private const val CHANNEL_AUDIT = "phone_monitor_audit"
        private const val CHANNEL_CHARGING = "phone_monitor_charging"
        private const val CHANNEL_TEMPERATURE = "phone_monitor_temperature"
        private const val CHANNEL_MONTHLY_BATTERY = "phone_monitor_monthly_battery"
        private const val CHANNEL_BATTERY_ALERTS = "phone_monitor_battery_alerts"
        private const val CHANNEL_STORAGE_SCAN = "phone_monitor_storage_scan"
        private const val CHANNEL_CHARGE_COACH = "phone_monitor_charge_coach"
        private const val ID_AUDIT = 1001
        private const val ID_CHARGING = 1002
        private const val ID_TEMPERATURE = 1003
        private const val ID_MONTHLY_BATTERY = 1004
        private const val ID_MONITOR = 1005
        private const val ID_LOW_BATTERY = 1006
        private const val ID_CHARGING_COMPLETE = 1007
        private const val ID_AUDIT_WORSENING = 1008
        private const val ID_TEST = 1009
        private const val ID_BATTERY_LEVEL_ALERT = 1010
        private const val ID_STORAGE_SCAN = 1011
        private const val ID_CHARGE_COACH = 1012
    }
}

