package com.privatefix.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.StrictMode
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.privatefix.app.core.audit.AuditScheduler
import com.privatefix.app.core.notifications.BatteryNotificationService
import com.privatefix.app.core.notifications.NotificationCenter
import com.privatefix.app.core.notifications.NotificationDeliveryState
import com.privatefix.app.core.notifications.NotificationQuietHoursPolicy
import com.privatefix.app.core.notifications.QuietHoursException
import com.privatefix.app.core.session.AppVisibility
import com.privatefix.app.features.permissions.AccessNeed
import com.privatefix.app.features.permissions.OnboardingPrompt
import com.privatefix.app.features.permissions.PermissionPromptPolicy
import com.privatefix.app.features.permissions.PermissionRationaleDialog
import com.privatefix.app.features.settings.SettingsViewModel
import com.privatefix.app.ui.PrivateFixApp
import com.privatefix.app.ui.components.SetupChecklistDialog
import com.privatefix.app.ui.components.SetupTourDialog
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SHORTCUT_DESTINATION = "shortcut_destination"
        const val LOCAL_CRASH_PREFS = "local_crash_log"
        const val LOCAL_CRASH_KEY = "entries"
        const val MAX_LOCAL_CRASHES = 5

        @Volatile
        private var crashRecorderInstalled = false
    }

    private var pendingShortcutRoute by mutableStateOf<String?>(null)
    private var pendingNotificationAction by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShortcutRoute = shortcutRoute(intent)
        pendingNotificationAction = notificationAction(intent)
    }

    private fun notificationAction(intent: Intent?): String? =
        intent?.getStringExtra(NotificationCenter.EXTRA_NOTIFICATION_ACTION)

    /** Shortcut/deep-link extras are validated against known routes before use. */
    private fun shortcutRoute(intent: Intent?): String? =
        intent?.getStringExtra(EXTRA_SHORTCUT_DESTINATION)
            ?.takeIf { route -> Destination.fromRoute(route) != null }

    override fun onStart() {
        super.onStart()
        AppVisibility.foregroundCount++
    }

    override fun onStop() {
        AppVisibility.foregroundCount = (AppVisibility.foregroundCount - 1).coerceAtLeast(0)
        super.onStop()
    }

    /**
     * Debug-only policy: flag blocking disk/network work on the main thread in logcat.
     * Release builds never install it, so there is no runtime cost for users.
     */
    private fun enableStrictModeIfDebuggable() {
        val isDebuggable =
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebuggable) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyLog()
                .build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectActivityLeaks()
                .detectLeakedClosableObjects()
                .detectFileUriExposure()
                .penaltyLog()
                .build(),
        )
    }

    /**
     * Bounded, local-only crash capture. The system's own handler still runs, so this
     * only appends a summary for the Settings diagnostics card. No file, no upload.
     */
    private fun installCrashRecorder() {
        if (crashRecorderInstalled) return
        crashRecorderInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { recordCrash(thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun recordCrash(thread: Thread, error: Throwable) {
        val preferences = getSharedPreferences(LOCAL_CRASH_PREFS, Context.MODE_PRIVATE)
        val existing = runCatching {
            JSONArray(preferences.getString(LOCAL_CRASH_KEY, null) ?: "[]")
        }.getOrElse { JSONArray() }
        val entries = ArrayList<JSONObject>(existing.length() + 1)
        for (index in 0 until existing.length()) {
            existing.optJSONObject(index)?.let { entries += it }
        }
        val frames = error.stackTrace.take(6).joinToString(" | ") {
            "${it.className}.${it.methodName}:${it.lineNumber}"
        }
        entries += JSONObject()
            .put("time", System.currentTimeMillis())
            .put("kind", "Crash")
            .put(
                "detail",
                "${error.javaClass.simpleName} in ${thread.name}: " +
                    "${error.message ?: "no message"} @ $frames",
            )
        while (entries.size > MAX_LOCAL_CRASHES) entries.removeAt(0)
        // Synchronous write: the process is terminating after this handler returns.
        preferences.edit().putString(LOCAL_CRASH_KEY, JSONArray(entries).toString()).commit()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        pendingShortcutRoute = shortcutRoute(intent)
        pendingNotificationAction = notificationAction(intent)
        enableStrictModeIfDebuggable()
        installCrashRecorder()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsViewModel: SettingsViewModel = viewModel()
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            val backupMessage by settingsViewModel.backupMessage.collectAsStateWithLifecycle()
            val pendingBackup by settingsViewModel.pendingBackup.collectAsStateWithLifecycle()
            val importPreview by settingsViewModel.importPreview.collectAsStateWithLifecycle()
            val manualRestoreOffer by settingsViewModel.manualRestoreOffer.collectAsStateWithLifecycle()
            val amoledDark by settingsViewModel.amoledDark.collectAsStateWithLifecycle()
            val highContrast by settingsViewModel.highContrast.collectAsStateWithLifecycle()
            val reducedMotion by settingsViewModel.reducedMotion.collectAsStateWithLifecycle()
            val colorBlindSafeStatus by settingsViewModel.colorBlindSafeStatus
                .collectAsStateWithLifecycle()
            val tourCompleted by settingsViewModel.tourCompleted.collectAsStateWithLifecycle()
            val notificationChannels by settingsViewModel.notificationChannels
                .collectAsStateWithLifecycle(initialValue = emptyMap())
            val quietHourExceptions by settingsViewModel.quietHourExceptions
                .collectAsStateWithLifecycle(initialValue = QuietHoursException.defaults)
            val snoozeUntilMillis by settingsViewModel.snoozeUntilMillis
                .collectAsStateWithLifecycle(initialValue = 0L)
            val storageFolderSelected by settingsViewModel.storageTreeSelected.collectAsStateWithLifecycle()
            val manualImportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    settingsViewModel.previewImport(uri)
                } else {
                    settingsViewModel.dismissManualRestoreOffer()
                }
            }

            LaunchedEffect(Unit) {
                settingsViewModel.checkForBackupOnFreshInstall()
            }
            // One unique periodic request, reconciled on every load and settings
            // change. Waiting for loaded=true prevents the default Off value from
            // cancelling a schedule that is still being read from DataStore.
            LaunchedEffect(settings.loaded, settings.autoAuditInterval) {
                if (settings.loaded) {
                    AuditScheduler.sync(this@MainActivity, settings.autoAuditInterval)
                }
            }
            var notificationsGranted by remember {
                mutableStateOf(
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED,
                )
            }
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted ->
                notificationsGranted = granted
                settingsViewModel.markNotificationPermissionPrompted()
                if (!granted) {
                    // Denial is not a dead end: alerts stay off and Android settings can
                    // reverse it without the app asking again.
                    Toast.makeText(
                        this@MainActivity,
                        "Notifications stay off. Enable them later in Permission center.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }

            LaunchedEffect(
                settings.persistentBatteryNotificationEnabled,
                settings.notificationFocus,
            ) {
                // Keep the foreground service start off the first frame.
                withFrameNanos { }
                if (settings.persistentBatteryNotificationEnabled) {
                    // The service refreshes its own notification; calling refresh here
                    // re-posted the ongoing card on every warm start.
                    BatteryNotificationService.start(this@MainActivity)
                } else {
                    BatteryNotificationService.stop(this@MainActivity)
                }
            }

            val powerManager = getSystemService(PowerManager::class.java)
            var ignoringBatteryOptimizations by remember {
                mutableStateOf(
                    powerManager?.isIgnoringBatteryOptimizations(packageName) == true,
                )
            }
            var allFilesGranted by remember {
                mutableStateOf(
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        Environment.isExternalStorageManager(),
                )
            }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        notificationsGranted =
                            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                                ContextCompat.checkSelfPermission(
                                    this@MainActivity,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) == PackageManager.PERMISSION_GRANTED
                        ignoringBatteryOptimizations =
                            powerManager?.isIgnoringBatteryOptimizations(packageName) == true
                        allFilesGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            Environment.isExternalStorageManager()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            // No REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission: open the system list
            // and let the user decide there.
            val openBatteryOptimizationSettings = {
                // Public, reliable per-app screen: App info contains the OEM Battery row
                // ("Battery usage"), which always lists this app. Global optimisation
                // screen is only a fallback and hides Optimized apps behind "All apps".
                val appDetails = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName"),
                )
                val global = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                for (intent in listOf(appDetails, global)) {
                    if (runCatching { startActivity(intent) }.isSuccess) break
                }
                Unit
            }
            // At most one access rationale is queued, and only when something is
            // actually missing. Granted access never re-prompts.
            var pendingAccess by remember { mutableStateOf<AccessNeed?>(null) }
            val requestMissingAccess = {
                pendingAccess = PermissionPromptPolicy.firstMissingAccess(
                    notificationsGranted = notificationsGranted,
                    batteryOptimizationIgnored = ignoringBatteryOptimizations,
                )
            }

            // Turning the monitor on is the point of use for the Doze explanation.
            // The first emission only records state, so a monitor that was already on
            // at launch never raises a prompt.
            var observedMonitorEnabled by remember { mutableStateOf<Boolean?>(null) }
            LaunchedEffect(
                settings.loaded,
                settings.persistentBatteryNotificationEnabled,
                settings.batteryOptimizationPromptShown,
            ) {
                if (!settings.loaded) return@LaunchedEffect
                val wasEnabled = observedMonitorEnabled
                observedMonitorEnabled = settings.persistentBatteryNotificationEnabled
                if (
                    PermissionPromptPolicy.shouldExplainBatteryOptimizationOnMonitorChange(
                        monitorWasEnabled = wasEnabled,
                        monitorEnabled = settings.persistentBatteryNotificationEnabled,
                        batteryOptimizationIgnored = ignoringBatteryOptimizations,
                        promptAlreadyShown = settings.batteryOptimizationPromptShown,
                    )
                ) {
                    pendingAccess = AccessNeed.BATTERY_OPTIMIZATION
                    settingsViewModel.markBatteryOptimizationPromptShown()
                }
            }

            LaunchedEffect(pendingNotificationAction) {
                val action = pendingNotificationAction ?: return@LaunchedEffect
                if (action == NotificationCenter.ACTION_SNOOZE) {
                    settingsViewModel.snoozeNotifications()
                    Toast.makeText(
                        this@MainActivity,
                        "Alerts snoozed for 1 hour",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                pendingNotificationAction = null
                // Drop the extra so a configuration change cannot replay the action.
                intent?.removeExtra(NotificationCenter.EXTRA_NOTIFICATION_ACTION)
            }

            PhoneMonitorTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                amoledDark = amoledDark,
                highContrast = highContrast,
                reducedMotion = reducedMotion,
                colorBlindSafeStatus = colorBlindSafeStatus,
            ) {
            val chooseBackup = {
                manualImportLauncher.launch(
                    arrayOf(
                        "text/csv",
                        "text/comma-separated-values",
                        "application/csv",
                        "text/plain",
                    ),
                )
            }

            // One first-run dialog at a time: orientation, then the optional setup
            // list. The list contains no permission actions, so launch never becomes
            // a permission wall.
            val onboardingPrompt = if (settings.loaded) {
                PermissionPromptPolicy.nextOnboardingPrompt(
                    tourCompleted = tourCompleted,
                    setupChecklistDismissed = settings.setupChecklistDismissed,
                )
            } else {
                OnboardingPrompt.NONE
            }
            val dialogAlreadyVisible = pendingAccess != null || importPreview != null
            val onboardingVisible =
                !dialogAlreadyVisible && onboardingPrompt != OnboardingPrompt.NONE
            if (onboardingVisible && onboardingPrompt == OnboardingPrompt.TOUR) {
                SetupTourDialog(
                    onFinish = settingsViewModel::markTourCompleted,
                    onSkip = settingsViewModel::markTourCompleted,
                )
            }
            if (onboardingVisible && onboardingPrompt == OnboardingPrompt.CHECKLIST) {
                SetupChecklistDialog(
                    backupFileName = pendingBackup?.displayName,
                    onRestoreBackup = {
                        if (pendingBackup != null) {
                            settingsViewModel.restorePendingBackup()
                        } else {
                            chooseBackup()
                        }
                    },
                    onChooseBackup = chooseBackup,
                    backgroundHistoryEnabled = settings.backgroundHistoryEnabled,
                    onBackgroundHistoryChange = settingsViewModel::setBackgroundHistoryEnabled,
                    onDismiss = {
                        settingsViewModel.markSetupChecklistDismissed()
                        if (manualRestoreOffer) settingsViewModel.dismissManualRestoreOffer()
                        if (pendingBackup != null) settingsViewModel.dismissBackupPrompt()
                    },
                )
            }


            LaunchedEffect(
                settings.quietHoursEnabled,
                settings.quietHoursStartMinutes,
                settings.quietHoursEndMinutes,
                quietHourExceptions,
            ) {
                NotificationQuietHoursPolicy.configure(
                    settings.quietHoursEnabled,
                    settings.quietHoursStartMinutes,
                    settings.quietHoursEndMinutes,
                    quietHourExceptions,
                )
            }
            LaunchedEffect(snoozeUntilMillis) {
                NotificationQuietHoursPolicy.configureSnooze(snoozeUntilMillis)
            }
            LaunchedEffect(notificationChannels) {
                NotificationDeliveryState.update(notificationChannels)
            }

                PrivateFixApp(
                    themeMode = settings.themeMode,
                    onThemeModeChange = settingsViewModel::setThemeMode,
                    dynamicColor = settings.dynamicColor,
                    onDynamicColorChange = settingsViewModel::setDynamicColor,
                    notificationsEnabled = settings.notificationsEnabled,
                    onNotificationsChange = settingsViewModel::setNotificationsEnabled,
                    persistentBatteryNotificationEnabled = settings.persistentBatteryNotificationEnabled,
                    onPersistentBatteryNotificationChange =
                        settingsViewModel::setPersistentBatteryNotificationEnabled,
                    notificationFocus = settings.notificationFocus,
                    onNotificationFocusChange = settingsViewModel::setNotificationFocus,
                    backgroundHistoryEnabled = settings.backgroundHistoryEnabled,
                    onBackgroundHistoryChange = settingsViewModel::setBackgroundHistoryEnabled,
                    rawRetentionDays = settings.rawRetentionDays,
                    onRawRetentionDaysChange = settingsViewModel::setRawRetentionDays,
                    quietHoursEnabled = settings.quietHoursEnabled,
                    quietHoursStartMinutes = settings.quietHoursStartMinutes,
                    quietHoursEndMinutes = settings.quietHoursEndMinutes,
                    onQuietHoursChange = settingsViewModel::setQuietHours,
                    batteryOptimizationIgnored = ignoringBatteryOptimizations,
                    notificationsGranted = notificationsGranted,
                    storageFolderSelected = storageFolderSelected,
                    allFilesGranted = allFilesGranted,
                    onRequestMissingAccess = requestMissingAccess,
                    onRequestNotifications = {
                        pendingAccess = AccessNeed.NOTIFICATIONS
                    },
                    onOpenBatterySettings = openBatteryOptimizationSettings,
                    autoAuditInterval = settings.autoAuditInterval,
                    onAutoAuditIntervalChange = settingsViewModel::setAutoAuditInterval,
                    autoBackupInterval = settings.autoBackupInterval,
                    onAutoBackupIntervalChange = settingsViewModel::setAutoBackupInterval,
                    backupMessage = backupMessage,
                    onExportBackup = settingsViewModel::exportBackup,
                    onImportBackup = settingsViewModel::previewImport,
                    initialDestination = pendingShortcutRoute,
                    onInitialDestinationConsumed = { pendingShortcutRoute = null },
                )
            if (
                PermissionPromptPolicy.canPresentRationale(
                    onboardingVisible = onboardingVisible,
                    otherDialogVisible = importPreview != null,
                )
            ) {
                pendingAccess?.let { access ->
                    PermissionRationaleDialog(
                        rationale = PermissionPromptPolicy.rationale(access),
                        onConfirm = {
                            pendingAccess = null
                            when (access) {
                                AccessNeed.NOTIFICATIONS -> {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        )
                                    }
                                }
                                AccessNeed.BATTERY_OPTIMIZATION -> openBatteryOptimizationSettings()
                            }
                        },
                        onDismiss = { pendingAccess = null },
                    )
                }
            }

            importPreview?.let { preview ->
                AlertDialog(
                    onDismissRequest = settingsViewModel::cancelImport,
                    title = { Text("Review backup") },
                    text = {
                        androidx.compose.foundation.layout.Column(
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Restore ${preview.preview.newRows} new rows?")
                            Text("Battery samples: ${preview.preview.samples}")
                            Text("Sessions: ${preview.preview.sessions}")
                            Text("Capacity samples: ${preview.preview.capacities}")
                            Text("Reports: ${preview.preview.reports} active, ${preview.preview.archivedReports} archived")
                            Text("Repair actions: ${preview.preview.actions} active, ${preview.preview.archivedActions} archived")
                            Text("Settings: ${preview.preview.settings}")
                            if (preview.preview.malformed > 0) {
                                Text("Malformed rows skipped: ${preview.preview.malformed}")
                            }
                            Text(
                                "Duplicates skipped: ${preview.preview.duplicates} · " +
                                    "conflicts skipped: ${preview.preview.conflicts}",
                            )
                            Text(
                                when (preview.checksumVerified) {
                                    true -> "Checksum matches. It detects accidental corruption only; the backup is not authenticated."
                                    false -> "Checksum mismatch. The backup may be corrupted or modified."
                                    null -> "No checksum (older backup); file authenticity cannot be verified."
                                },
                            )
                            Text("CSV backups are plaintext; only import files from a source you trust. A matching SHA-256 checksum detects accidental corruption, not authenticity or tampering.")
                            Text("Existing rows with the same timestamp are skipped.")
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = settingsViewModel::confirmImport) {
                            Text("Restore")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = settingsViewModel::cancelImport) {
                            Text("Cancel")
                        }
                    },
                )
            }
        }
    }
}
}
