package com.privatefix.app.core.notifications

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.privatefix.app.MainActivity
import com.privatefix.app.core.utils.formatClockTime
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.core.utils.formatVoltage
import com.privatefix.app.core.utils.formatPowerWatts
import com.privatefix.app.core.session.AppVisibility
import com.privatefix.app.core.session.ChargingSessionTracker
import com.privatefix.app.core.session.SessionReading
import com.privatefix.app.core.thermal.ThermalTimelineRecorder
import com.privatefix.app.core.thermal.ThermalTimelineStore
import com.privatefix.app.core.thermal.ThermalTransitionReading
import com.privatefix.app.domain.batterycoach.ChargeAlertInput
import com.privatefix.app.domain.batterycoach.ChargeAlertPolicy
import com.privatefix.app.features.battery.BatteryCoachPreferences
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Optional foreground battery pill. This is the only background service in the app.
 * It reads public battery properties, never network state, and can be stopped from
 * the notification or from Settings.
 */
class BatteryNotificationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settingsRepository by lazy { SettingsRepository(this) }
    @Volatile
    private var focus = NotificationFocus.BATTERY
    private val batteryManager by lazy { getSystemService(BatteryManager::class.java) }
    private val boldTypeface by lazy { Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val notificationManager by lazy { NotificationManagerCompat.from(this) }
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private val contentIntent by lazy {
        PendingIntent.getActivity(
            this,
            ID_STATUS,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private var iconBitmap: Bitmap? = null
    private var iconCanvas: Canvas? = null
    private var updateJob: Job? = null
    private var historyJob: Job? = null
    private val historyRepository by lazy { HistoryRepository(this) }
    private val sessionTracker by lazy { ChargingSessionTracker.get(this) }
    private val notificationCenter by lazy { NotificationCenter(this) }
    private val coachPreferences by lazy { BatteryCoachPreferences(this) }
    private val thermalTimelineStore by lazy { ThermalTimelineStore(this) }
    private var thermalRecorder: ThermalTimelineRecorder? = null
    @Volatile
    private var chargeAlertEnabled = false
    @Volatile
    private var chargeAlertLatched = false
    @Volatile
    private var chargeAlertNotifiedSessionStartedAtMillis: Long? = null
    private val stopMonitorIntent by lazy {
        PendingIntent.getService(
            this,
            ID_STATUS + 1,
            Intent(this, BatteryNotificationService::class.java).apply {
                action = NotificationCenter.ACTION_STOP_MONITOR
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    @Volatile
    private var backgroundHistoryEnabled = false
    @Volatile
    private var stopping = false
    private val reportIntent by lazy {
        PendingIntent.getActivity(
            this,
            ID_STATUS + 2,
            Intent(this, MainActivity::class.java).apply {
                putExtra(NotificationCenter.EXTRA_SHORTCUT_DESTINATION, Destination.BatteryLab.route)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    @Volatile
    private var batteryAlertLevelPercent = 0
    @Volatile
    private var batteryAlertLatched = false
    @Volatile
    private var lastNotificationSignature: String? = null
    @Volatile
    private var lastPromotionAvailability: PromotedOngoingAvailability? = null
    /** Real allowance guard: inert for `specialUse`, active for any future time-limited type. */
    private val foregroundRuntime =
        ForegroundRuntimeAllowance(MonitorServiceType.SPECIAL_USE)
    @Volatile
    private var screenOn = true
    @Volatile
    private var foregroundStarted = false
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    lastNotificationSignature = null
                    updateStatusNotification()
                }
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                Intent.ACTION_BATTERY_CHANGED,
                -> {
                    // Do not wait for the one-second loop or the screen-off backoff.
                    // A power change is exactly when the visible card is most stale.
                    lastNotificationSignature = null
                    updateStatusNotification()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        lastPromotionAvailability = promotedOngoingAvailability()
        screenOn = runCatching {
            getSystemService(PowerManager::class.java)?.isInteractive
        }.getOrNull() ?: true
        val statusFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(statusReceiver, statusFilter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(statusReceiver, statusFilter)
            }
        }
        startForeground(ID_STATUS, buildNotification(readBattery()))
        foregroundStarted = true
        running = true
        serviceScope.launch {
            settingsRepository.setMonitorStopReason(null)
            settingsRepository.setMonitorHeartbeat(System.currentTimeMillis())
        }
        serviceScope.launch {
            settingsRepository.notificationFocus.collect { selected ->
                focus = selected
                updateStatusNotification()
            }
        }
        serviceScope.launch {
            settingsRepository.backgroundHistoryEnabled.collect { enabled ->
                backgroundHistoryEnabled = enabled
            }
        }
        serviceScope.launch {
            settingsRepository.batteryAlertLevelPercent.collect { level ->
                batteryAlertLevelPercent = level
                if (level == 0) batteryAlertLatched = false
            }
        }
        serviceScope.launch {
            coachPreferences.chargeAlertEnabled.collect { enabled ->
                chargeAlertEnabled = enabled
            }
        }
        serviceScope.launch {
            coachPreferences.lastAlertedSessionStartedAtMillis.collect { sessionStartedAt ->
                chargeAlertNotifiedSessionStartedAtMillis = sessionStartedAt
            }
        }
        thermalRecorder = ThermalTimelineRecorder(
            context = this,
            scope = serviceScope,
            store = thermalTimelineStore,
            readingProvider = {
                val readings = readBattery()
                ThermalTransitionReading(
                    charging = readings.isPluggedCharging(),
                    batteryTemperatureCelsius = readings.temperatureCelsius?.toFloat(),
                    sessionStartedAtMillis = sessionTracker.active.value?.startedAtMillis,
                )
            },
        ).also { it.start() }
        updateJob = serviceScope.launch {
            while (isActive) {
                if (foregroundRuntime.exceeded()) {
                    stopMonitor(
                        reason = ForegroundMonitorPolicy.allowanceStopReason(
                            MonitorServiceType.SPECIAL_USE,
                        ),
                        notifyUser = true,
                    )
                    return@launch
                }
                updateStatusNotification()
                // The shade is not visible while the screen is off; keep freshness but
                // reduce wake-ups. History sampling remains at 60 s.
                delay(if (screenOn) 1_000L else 30_000L)
            }
        }
        historyJob = serviceScope.launch {
            while (isActive) {
                if (stopping) break
                // Promotion state changes rarely; re-check once a minute so enabling or
                // disabling Live Updates in Android Settings is reflected without a value change.
                val promotion = promotedOngoingAvailability()
                if (promotion != lastPromotionAvailability) {
                    lastPromotionAvailability = promotion
                    lastNotificationSignature = null
                    updateStatusNotification()
                }
                val readings = readBattery()
                sessionTracker.feed(readings.toSessionReading())
                if (backgroundHistoryEnabled) {
                    runCatching {
                        historyRepository.insertBatterySampleThrottled(readings.toSampleEntity())
                    }
                }
                if (!stopping) {
                    runCatching { settingsRepository.setMonitorHeartbeat(System.currentTimeMillis()) }
                }
                evaluateBatteryLevelAlert(readings)
                evaluateChargeAlert(readings)
                delay(60_000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == NotificationCenter.ACTION_STOP_MONITOR) {
            stopMonitor(
                reason = "Stopped from the notification.",
                notifyUser = false,
            )
            return START_NOT_STICKY
        }
        if (!canPost(this)) {
            stopMonitor(
                reason = "Notification permission is not granted.",
                notifyUser = false,
            )
            return START_NOT_STICKY
        }
        stopping = false
        if (!foregroundStarted) {
            startForeground(ID_STATUS, buildNotification(readBattery()))
            foregroundStarted = true
        }
        serviceScope.launch {
            runCatching {
                settingsRepository.setMonitorStopReason(null)
                settingsRepository.setMonitorHeartbeat(System.currentTimeMillis())
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Defensive recovery for [Service.onTimeout]. `specialUse` has no documented platform
     * time limit, so this callback is not expected for the battery monitor; if an OEM or a
     * future platform invokes it, the service still flips persisted state off and tells the
     * user. The reason text is produced by [ForegroundMonitorPolicy] and does not claim a
     * six-hour limit for a type that does not have one.
     */
    override fun onTimeout(startId: Int) {
        stopMonitor(
            reason = ForegroundMonitorPolicy.timeoutStopReason(MonitorServiceType.SPECIAL_USE),
            notifyUser = true,
            startId = startId,
        )
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopMonitor(
            reason = ForegroundMonitorPolicy.timeoutStopReason(
                ForegroundMonitorPolicy.monitorTypeFor(fgsType),
            ),
            notifyUser = true,
            startId = startId,
        )
    }

    /**
     * Single recovery path for user stops, notification stops, permission loss, platform
     * timeouts, and the app-side allowance guard. Callers supply the reason; none fabricate
     * a platform callback.
     */
    private fun stopMonitor(reason: String, notifyUser: Boolean, startId: Int? = null) {
        if (stopping) return
        stopping = true
        thermalRecorder?.stop()
        historyJob?.cancel()
        updateJob?.cancel()
        serviceScope.launch {
            runCatching {
                settingsRepository.setPersistentBatteryNotificationEnabled(false)
                settingsRepository.setMonitorStopReason(reason)
                settingsRepository.setMonitorHeartbeat(0L)
            }
            if (notifyUser) notificationCenter.notifyMonitorStopped()
            if (startId != null) stopSelf(startId) else stopSelf()
        }
    }

    override fun onDestroy() {
        running = false
        thermalRecorder?.stop()
        thermalRecorder = null
        updateJob?.cancel()
        historyJob?.cancel()
        runCatching { unregisterReceiver(statusReceiver) }
        serviceScope.cancel()
        if (stopping) {
            runCatching {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                    settingsRepository.setMonitorHeartbeat(0L)
                }
            }
        }
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun updateStatusNotification() {
        if (!canPost(this)) {
            stopSelf()
            return
        }
        val readings = readBattery()
        // Every posted update makes SystemUI cross-fade the card. Skip identical
        // frames so the 1 s loop only touches the shade when a displayed value changed.
        val signature = notificationSignature(readings)
        if (signature != lastNotificationSignature) {
            lastNotificationSignature = signature
            runCatching {
                notificationManager.notify(ID_STATUS, buildNotification(readings))
            }
        }
    }

    private fun notificationSignature(readings: BatteryReadings): String = listOf(
        focus.name,
        readings.percentage,
        readings.temperature,
        readings.voltage,
        readings.current,
        readings.power,
        readings.status,
        readings.source,
    ).joinToString("|")

    private fun buildNotification(readings: BatteryReadings): Notification {
        if (promotedOngoingAvailability() == PromotedOngoingAvailability.AVAILABLE &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
        ) {
            val promoted = buildPromotedNotification(readings)
            if (promoted.hasPromotableCharacteristics()) {
                return promoted
            }
        }
        return buildStandardNotification(readings)
    }

    private fun notificationTitle(readings: BatteryReadings): String {
        val percentage = readings.percentage?.let { "$it%" } ?: "—"
        return "Battery $percentage · ${readings.status}"
    }

    private fun notificationSummary(readings: BatteryReadings): String =
        "${readings.source} · ${readings.power} · ${readings.temperature}"

    private fun notificationBigText(readings: BatteryReadings): String = buildString {
        if (readings.status == "Charging") {
            append("Charging from ${readings.source}")
        } else {
            append("${readings.status} · ${readings.source}")
        }
        append('\n')
        append("${readings.power} · ${readings.voltage} · ${readings.current} · ${readings.temperature}")
        append('\n')
        append("Updated ${formatClockTime(this@BatteryNotificationService, System.currentTimeMillis())}")
    }

    /**
     * Standard-style body required by Live Updates: no RemoteViews, ongoing, titled,
     * not a group summary, not colorized, channel above `IMPORTANCE_MIN`. Promotion is
     * requested through the documented extra so no API 36.1-only method is called
     * unconditionally; on API 36.0 the extra is ignored, but this branch is not selected.
     */
    @Suppress("DEPRECATION")
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildPromotedNotification(readings: BatteryReadings): Notification {
        val percentage = readings.percentage?.let { "$it%" } ?: "—"
        val chipText = shortCriticalText(readings) ?: percentage
        return Notification.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(Icon.createWithBitmap(smallIconBitmap(readings)))
            .setContentTitle(notificationTitle(readings))
            .setSubText("Battery monitor")
            .setContentText(notificationSummary(readings))
            .setStyle(Notification.BigTextStyle().bigText(notificationBigText(readings)))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSound(null)
            .setDefaults(0)
            .setLocalOnly(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setShortCriticalText(
                chipText.take(PromotedOngoingPolicy.MAX_CHIP_TEXT_LENGTH),
            )
            .addExtras(
                Bundle().apply {
                    putBoolean(PromotedOngoingPolicy.EXTRA_REQUEST_PROMOTED_ONGOING, true)
                },
            )
            .apply {
                readings.percentage?.let { setProgress(100, it, false) }
            }
            .addAction(
                Notification.Action.Builder(null as Icon?, "Open Battery Lab", reportIntent).build(),
            )
            .addAction(
                Notification.Action.Builder(null as Icon?, "Stop monitor", stopMonitorIntent).build(),
            )
            .build()
    }

    /** Standard notification for every non-promoted configuration. */
    private fun buildStandardNotification(readings: BatteryReadings): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(IconCompat.createWithBitmap(smallIconBitmap(readings)))
            .setContentTitle(notificationTitle(readings))
            .setSubText("Battery monitor")
            .setContentText(notificationSummary(readings))
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationBigText(readings)))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setShowWhen(false)
            .addAction(0, "Open Battery Lab", reportIntent)
            .addAction(0, "Stop monitor", stopMonitorIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        readings.percentage?.let { builder.setProgress(100, it, false) }
        return builder.build()
    }

    /** Live Update chip text; the platform recommends at most seven characters. */
    private fun shortCriticalText(readings: BatteryReadings): String? = when (focus) {
        NotificationFocus.BATTERY -> readings.percentage?.let { "$it%" }
        NotificationFocus.TEMPERATURE ->
            readings.temperatureCelsius?.let { "${it.roundToInt()}°C" }
        NotificationFocus.POWER -> readings.powerWatts?.let {
            if (it >= 10.0) {
                String.format(Locale.getDefault(), "%.0fW", it)
            } else {
                String.format(Locale.getDefault(), "%.1fW", it)
            }
        }
    }

    private fun promotedOngoingAvailability(): PromotedOngoingAvailability =
        promotedOngoingAvailability(this)

    /**
     * Emits one alert when the level crosses the user threshold from above and
     * re-arms only after the battery recovers. Monitoring is already running here.
     */
    private fun evaluateBatteryLevelAlert(readings: BatteryReadings) {
        val level = batteryAlertLevelPercent
        val percentage = readings.percentage
        if (level <= 0 || percentage == null) {
            batteryAlertLatched = false
            return
        }
        if (percentage > level + LEVEL_ALERT_RECOVERY_MARGIN) {
            batteryAlertLatched = false
            return
        }
        val discharging = readings.status == "Discharging" || readings.status == "Not charging"
        if (discharging && percentage <= level && !batteryAlertLatched) {
            batteryAlertLatched = true
            runCatching { notificationCenter.notifyBatteryLevelThreshold(percentage, level) }
        }
    }

    /**
     * Optional coach reminder. The pure policy owns the once-per-session latch and
     * the reset on unplug; this method only feeds it live readings and persists the
     * session marker so a monitor restart cannot duplicate the reminder.
     */
    private fun evaluateChargeAlert(readings: BatteryReadings) {
        val decision = ChargeAlertPolicy.evaluate(
            ChargeAlertInput(
                enabled = chargeAlertEnabled,
                thresholdPercent = ChargeAlertPolicy.DEFAULT_THRESHOLD_PERCENT,
                charging = readings.isPluggedCharging(),
                percentage = readings.percentage,
                latchedSinceUnplug = chargeAlertLatched,
                sessionStartedAtMillis = sessionTracker.active.value?.startedAtMillis,
                notifiedSessionStartedAtMillis = chargeAlertNotifiedSessionStartedAtMillis,
            ),
        )
        val previousSession = chargeAlertNotifiedSessionStartedAtMillis
        chargeAlertLatched = decision.latchedSinceUnplug
        chargeAlertNotifiedSessionStartedAtMillis = decision.notifiedSessionStartedAtMillis
        if (decision.notify) {
            readings.percentage?.let { percentage ->
                runCatching {
                    notificationCenter.notifyChargeCoachThresholdReached(
                        thresholdPercent = ChargeAlertPolicy.DEFAULT_THRESHOLD_PERCENT,
                        percentage = percentage,
                    )
                }
            }
        }
        if (decision.notifiedSessionStartedAtMillis != previousSession) {
            val session = decision.notifiedSessionStartedAtMillis
            serviceScope.launch {
                runCatching { coachPreferences.setLastAlertedSessionStartedAtMillis(session) }
            }
        }
    }

    private fun BatteryReadings.isPluggedCharging(): Boolean =
        source != "No power" && status != "Discharging"

    private fun readBattery(): BatteryReadings {
        val bm = batteryManager
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val sticky = registerReceiver(null, batteryFilter)
        val voltageMv = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val tempTenths = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }
        val currentUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?.takeIf { it != Int.MIN_VALUE && it != 0 }
        val chargeCounter = runCatching {
            bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
                ?.takeIf { it > 0L }
        }.getOrNull()
        val rawPower = if (currentUa != null && voltageMv != null) {
            abs(currentUa) / 1_000_000.0 * (voltageMv / 1000.0)
        } else {
            null
        }
        val status = when (sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Unknown"
        }
        val power = when (status) {
            "Discharging", "Not charging" -> rawPower?.let { -it }
            else -> rawPower
        }
        val source = when (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "No power"
        }
        return BatteryReadings(
            percentage = level?.takeIf { it in 0..100 },
            status = status,
            source = source,
            temperature = tempTenths?.let { formatTemperature(it / 10.0) } ?: "Temp unavailable",
            voltage = voltageMv?.let { formatVoltage(it) } ?: "Voltage unavailable",
            current = currentUa?.let {
                String.format(Locale.getDefault(), "%+.0f mA", it / 1000.0)
            } ?: "Current unavailable",
            power = power?.let { formatPowerWatts(it) } ?: "Power unavailable",
            temperatureCelsius = tempTenths?.div(10.0),
            currentMilliamps = currentUa?.div(1000.0),
            powerWatts = power,
            voltageMillivolts = voltageMv,
            chargeCounterMicroAmpHours = chargeCounter,
        )
    }

    private fun BatteryReadings.toSessionReading(): SessionReading = SessionReading(
        timestampMillis = System.currentTimeMillis(),
        percentage = percentage,
        currentMicroAmps = currentMilliamps?.let { (it * 1000).roundToInt() },
        voltageMillivolts = voltageMillivolts,
        temperatureCelsius = temperatureCelsius?.toFloat(),
        status = when (status) {
            "Charging" -> BatteryStatus.CHARGING
            "Discharging" -> BatteryStatus.DISCHARGING
            "Full" -> BatteryStatus.FULL
            "Not charging" -> BatteryStatus.NOT_CHARGING
            else -> BatteryStatus.UNKNOWN
        },
        source = when (source) {
            "AC" -> ChargingSource.AC
            "USB" -> ChargingSource.USB
            "Wireless" -> ChargingSource.WIRELESS
            "No power" -> ChargingSource.NONE
            else -> ChargingSource.UNKNOWN
        },
        chargeCounterMicroAmpHours = chargeCounterMicroAmpHours,
        visible = AppVisibility.isVisible,
    )

    private fun BatteryReadings.toSampleEntity(): BatterySampleEntity = BatterySampleEntity(
        timestampMillis = System.currentTimeMillis(),
        percentage = percentage,
        currentMicroAmps = currentMilliamps?.let { (it * 1000).roundToInt() },
        voltageMillivolts = voltageMillivolts,
        temperatureCelsius = temperatureCelsius?.toFloat(),
        powerWatts = powerWatts,
    )

    private fun focusText(readings: BatteryReadings): Pair<String, String> = when (focus) {
        NotificationFocus.BATTERY -> (readings.percentage?.toString() ?: "—") to "%"
        NotificationFocus.TEMPERATURE ->
            (readings.temperatureCelsius?.roundToInt()?.toString() ?: "—") to "°C"
        NotificationFocus.POWER -> (
            readings.powerWatts?.let {
                if (it >= 10.0) String.format(Locale.getDefault(), "%.0f", it)
                else String.format(Locale.getDefault(), "%.1f", it)
            } ?: "—"
            ) to "W"
    }

    /**
     * Monochrome text-only glyph, mirroring Traffic Light's notification icon approach:
     * the glyph fills the whole 24dp canvas so the system renders it at full container size
     * instead of shrinking a pre-drawn coloured disc.
     */
    /**
     * Traffic Light-style status bitmap: a 24dp square drawn on a 96-unit design
     * canvas. Reuses the bitmap, canvas and paints across one-second refreshes.
     */
    @Synchronized
    private fun smallIconBitmap(readings: BatteryReadings): Bitmap {
        val size = (ICON_SIZE_DP * resources.displayMetrics.density)
            .roundToInt()
            .coerceAtLeast(MIN_ICON_SIZE_PX)
        val scale = size / DESIGN_SIZE
        var bitmap = iconBitmap
        if (bitmap == null || bitmap.width != size) {
            bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            iconBitmap = bitmap
            iconCanvas = Canvas(bitmap)
        } else {
            bitmap.eraseColor(Color.TRANSPARENT)
        }
        val canvas = iconCanvas ?: Canvas(bitmap).also { iconCanvas = it }
        val (main, unit) = focusText(readings)
        val centerX = size / 2f
        val maxWidth = size * 0.96f

        valuePaint.typeface = boldTypeface
        valuePaint.textSize = DESIGN_VALUE_TEXT_SIZE * scale
        val measured = valuePaint.measureText(main)
        if (measured > maxWidth) {
            valuePaint.textSize *= maxWidth / measured
        }
        canvas.drawText(main, centerX, DESIGN_VALUE_BASELINE * scale, valuePaint)

        unitPaint.typeface = boldTypeface
        unitPaint.textSize = DESIGN_UNIT_TEXT_SIZE * scale
        canvas.drawText(unit, centerX, DESIGN_UNIT_BASELINE * scale, unitPaint)
        return bitmap.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.deleteNotificationChannel("phone_monitor_battery_status")
        manager.deleteNotificationChannel("phone_monitor_battery_status_v2")
        manager.deleteNotificationChannel("phone_monitor_battery_status_v3")
        manager.deleteNotificationChannel("phone_monitor_battery_status_v4")
        manager.deleteNotificationChannel("phone_monitor_battery_status_v5")
        manager.deleteNotificationChannel("phone_monitor_battery_status_v6")
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_STATUS,
                "Battery status",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Live battery percentage, temperature, voltage, current and power. Visible ongoing status; silent refreshes."
                setShowBadge(false)
                enableVibration(false)
            },
        )
    }

    private data class BatteryReadings(
        val percentage: Int?,
        val status: String,
        val source: String,
        val temperature: String,
        val voltage: String,
        val current: String,
        val power: String,
        val temperatureCelsius: Double?,
        val currentMilliamps: Double?,
        val powerWatts: Double?,
        val voltageMillivolts: Int?,
        val chargeCounterMicroAmpHours: Long?,
    )

    companion object {
        const val CHANNEL_STATUS = "phone_monitor_battery_status_v7"
        @Volatile
        private var running = false
        private const val ID_STATUS = 1101
        private const val LEVEL_ALERT_RECOVERY_MARGIN = 5
        private const val ICON_SIZE_DP = 24f
        private const val MIN_ICON_SIZE_PX = 48
        private const val DESIGN_SIZE = 96f
        private const val DESIGN_VALUE_TEXT_SIZE = 72f
        private const val DESIGN_UNIT_TEXT_SIZE = 46f
        private const val DESIGN_VALUE_BASELINE = 54f
        private const val DESIGN_UNIT_BASELINE = 94f

        /**
         * Runtime gates for a Live Update chip, evaluated from the same state the service
         * uses. Public so instrumentation can verify the posted notification against the
         * decision that produced it.
         */
        fun promotedOngoingAvailability(context: Context): PromotedOngoingAvailability {
            val sdkInt = Build.VERSION.SDK_INT
            val sdkIntFull = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                Build.VERSION.SDK_INT_FULL
            } else {
                sdkInt
            }
            val permissionGranted =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                    ContextCompat.checkSelfPermission(
                        context,
                        PromotedOngoingPolicy.PERMISSION,
                    ) == PackageManager.PERMISSION_GRANTED
            val canPostPromoted =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    context.getSystemService(NotificationManager::class.java)
                        ?.canPostPromotedNotifications() == true
                } else {
                    false
                }
            val importance = context.getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(CHANNEL_STATUS)
                ?.importance
            val channelEligible = importance == null ||
                (
                    importance != NotificationManager.IMPORTANCE_NONE &&
                        importance != NotificationManager.IMPORTANCE_MIN
                    )
            return PromotedOngoingPolicy.availability(
                supportsPromotionRequest = PromotedOngoingPolicy.supportsPromotionRequest(
                    sdkInt,
                    sdkIntFull,
                ),
                notificationsEnabled =
                    NotificationManagerCompat.from(context).areNotificationsEnabled(),
                promotedPermissionGranted = permissionGranted,
                canPostPromoted = canPostPromoted,
                channelImportanceEligible = channelEligible,
            )
        }

        fun canPost(context: Context): Boolean {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            }
            return true
        }

        fun start(context: Context) {
            if (!canPost(context)) return
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, BatteryNotificationService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BatteryNotificationService::class.java))
        }
    }
}
