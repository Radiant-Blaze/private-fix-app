package com.privatefix.app.features.settings

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatefix.app.MainActivity
import com.privatefix.app.R
import com.privatefix.app.core.notifications.NotificationCenter
import com.privatefix.app.core.notifications.QuietHoursException
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.StorageScanInterval
import com.privatefix.app.data.models.TimeFormatMode
import com.privatefix.app.core.storage.StorageScanScheduler
import com.privatefix.app.core.utils.TimeFormatPreferences
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.repositories.NOTIFICATION_HISTORY_LIMIT
import com.privatefix.app.data.repositories.NotificationChannelKind
import com.privatefix.app.data.repositories.STORAGE_FILTER_PRESET_LIMIT
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.data.repositories.StorageFilterPreset
import com.privatefix.app.domain.StoragePreset
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.SetupTourDialog
import com.privatefix.app.ui.label
import com.privatefix.app.ui.rememberWindowWidthClass
import com.privatefix.app.ui.WindowWidthClass
import com.privatefix.app.ui.theme.LocalColorBlindSafeStatus
import com.privatefix.app.ui.theme.LocalStatusTreatments
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Locale

/**
 * Search is scoped to the block that owns a keyword. A long section such as
 * Notifications or History & retention therefore surfaces the matching rows
 * directly instead of dumping the whole group under the search field.
 */
private val BLOCK_KEYWORDS: Map<String, List<String>> = mapOf(
    "appearance.theme" to listOf(
        "appearance", "theme", "dark", "light", "system", "wallpaper", "amoled", "black",
    ),
    "appearance.color" to listOf(
        "color", "contrast", "dynamic", "wallpaper", "amoled", "color-blind", "accessibility",
    ),
    "appearance.motion" to listOf("motion", "animation", "reduce motion"),
    "appearance.time" to listOf(
        "time", "format", "clock", "12-hour", "24-hour", "hour", "timestamp",
    ),
    "monitoring.audit" to listOf("audit", "diagnostics", "automatic", "schedule"),
    "monitoring.health" to listOf(
        "monitoring", "service", "heartbeat", "sample", "gap", "foreground", "stop",
    ),
    "battery.pill" to listOf("battery", "pill", "ongoing", "foreground", "monitor"),
    "battery.optimization" to listOf(
        "optimization", "optimisation", "doze", "battery", "unrestricted",
    ),
    "battery.alert" to listOf(
        "battery", "alert", "level", "threshold", "percentage", "temperature",
    ),
    "battery.lead" to listOf("notification", "icon", "lead", "focus", "readout", "pill"),
    "storage.presets" to listOf(
        "storage", "preset", "presets", "filter", "category", "review",
    ),
    "storage.access" to listOf(
        "access", "folder", "all files", "all-files", "saf", "permission", "storage",
    ),
    "storage.scan" to listOf(
        "scheduled", "automatic", "background", "scan", "interval", "workmanager",
        "notification", "removable",
    ),
    "retention.background" to listOf(
        "history", "background", "sampling", "sample", "monitor", "pill",
    ),
    "retention.raw" to listOf("retention", "raw", "minute", "days"),
    "retention.data" to listOf(
        "data", "size", "database", "counts", "archive", "legacy",
    ),
    "retention.clear" to listOf("clear", "delete", "erase", "history"),
    "retention.backup" to listOf(
        "backup", "restore", "csv", "export", "import", "checksum",
    ),
    "notifications.alerts" to listOf(
        "notifications", "alerts", "local alerts", "permission",
    ),
    "notifications.channels" to listOf(
        "channels", "categories", "temperature", "charging", "audit", "summary",
    ),
    "notifications.test" to listOf("test", "snooze", "preview"),
    "notifications.quiet" to listOf("quiet", "hours", "silence", "exceptions"),
    "notifications.history" to listOf("notification history", "log", "entries"),
    "privacy.facts" to listOf(
        "privacy", "internet", "network", "analytics", "tracking", "data",
    ),
    "privacy.access" to listOf(
        "access", "permission", "doze", "battery optimization", "storage", "security",
    ),
    "privacy.incidents" to listOf(
        "crash", "anr", "incidents", "diagnostics", "logs", "strictmode",
    ),
    "about.version" to listOf("build", "version", "about", "android"),
    "about.tour" to listOf("tour", "help", "getting started", "setup"),
)

private val SECTION_BLOCKS: Map<String, List<String>> = linkedMapOf(
    "appearance" to listOf(
        "appearance.theme", "appearance.time", "appearance.color", "appearance.motion",
    ),
    "monitoring" to listOf("monitoring.audit", "monitoring.health"),
    "battery" to listOf(
        "battery.pill", "battery.optimization", "battery.alert", "battery.lead",
    ),
    "storage" to listOf("storage.scan", "storage.presets", "storage.access"),
    "retention" to listOf(
        "retention.background", "retention.raw", "retention.data",
        "retention.clear", "retention.backup",
    ),
    "notifications" to listOf(
        "notifications.alerts", "notifications.channels", "notifications.test",
        "notifications.quiet", "notifications.history",
    ),
    "privacy" to listOf("privacy.facts", "privacy.access", "privacy.incidents"),
    "about" to listOf("about.version", "about.tour"),
)

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    notificationsEnabled: Boolean,
    onNotificationsChange: (Boolean) -> Unit,
    persistentBatteryNotificationEnabled: Boolean,
    onPersistentBatteryNotificationChange: (Boolean) -> Unit,
    notificationFocus: NotificationFocus,
    quietHoursEnabled: Boolean,
    quietHoursStartMinutes: Int,
    quietHoursEndMinutes: Int,
    onQuietHoursChange: (Boolean, Int, Int) -> Unit,
    onNotificationFocusChange: (NotificationFocus) -> Unit,
    backgroundHistoryEnabled: Boolean,
    onBackgroundHistoryChange: (Boolean) -> Unit,
    rawRetentionDays: Int,
    onRawRetentionDaysChange: (Int) -> Unit,
    batteryOptimizationIgnored: Boolean,
    notificationsGranted: Boolean,
    storageFolderSelected: Boolean,
    allFilesGranted: Boolean,
    onRequestMissingAccess: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    autoAuditInterval: AutoAuditInterval,
    onAutoAuditIntervalChange: (AutoAuditInterval) -> Unit,
    autoBackupInterval: AutoBackupInterval,
    onAutoBackupIntervalChange: (AutoBackupInterval) -> Unit,
    backupMessage: String?,
    onOpenPermissions: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: (Uri) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showClearConfirmation by remember { mutableStateOf(false) }
    var clearConfirmationText by remember { mutableStateOf("") }
    var showAccessDialog by remember { mutableStateOf(false) }
    var notificationPermissionDenied by remember { mutableStateOf(false) }
    var persistentPermissionDenied by remember { mutableStateOf(false) }
    var pendingPermission by remember { mutableStateOf<PermissionRequest?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedSection by remember { mutableStateOf<SettingsSection?>(null) }
    var showTour by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val repository = remember(context) { SettingsRepository(context.applicationContext) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationPermissionDenied = !granted
        onNotificationsChange(granted)
    }
    val persistentPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        persistentPermissionDenied = !granted
        onPersistentBatteryNotificationChange(granted)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportBackup(uri)
    }

    fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    /** Every runtime/special request goes through an in-app explanation first. */
    fun requestNotifications(enabled: Boolean) {
        if (!enabled) {
            notificationPermissionDenied = false
            onNotificationsChange(false)
        } else if (hasNotificationPermission()) {
            notificationPermissionDenied = false
            onNotificationsChange(true)
        } else {
            pendingPermission = PermissionRequest.NOTIFICATIONS
        }
    }

    fun requestPersistentNotification(enabled: Boolean) {
        if (!enabled) {
            persistentPermissionDenied = false
            onPersistentBatteryNotificationChange(false)
        } else if (hasNotificationPermission()) {
            persistentPermissionDenied = false
            onPersistentBatteryNotificationChange(true)
        } else {
            pendingPermission = PermissionRequest.PERSISTENT_NOTIFICATIONS
        }
    }

    val trimmedQuery = searchQuery.trim()
    val visibleBlocks = remember(trimmedQuery) {
        BLOCK_KEYWORDS.filterValues { keywords ->
            trimmedQuery.isEmpty() ||
                keywords.any { it.contains(trimmedQuery, ignoreCase = true) }
        }.keys
    }
    val visibleSections = remember(visibleBlocks) {
        SECTION_BLOCKS.filterValues { blocks -> blocks.any { it in visibleBlocks } }.keys
    }
    val widthClass = rememberWindowWidthClass()

    // One dispatch point keeps every subsection composable and the search results
    // in sync, without threading a 30-argument list into each screen.
    val sectionBody: @Composable (SettingsSection, Set<String>) -> Unit = { section, blocks ->
        when (section) {
            SettingsSection.Appearance -> AppearanceContent(
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                dynamicColor = dynamicColor,
                onDynamicColorChange = onDynamicColorChange,
                repository = repository,
                visibleBlocks = blocks,
            )

            SettingsSection.Monitoring -> MonitoringContent(
                persistentBatteryNotificationEnabled = persistentBatteryNotificationEnabled,
                onPersistentBatteryNotificationChange = onPersistentBatteryNotificationChange,
                autoAuditInterval = autoAuditInterval,
                onAutoAuditIntervalChange = onAutoAuditIntervalChange,
                repository = repository,
                visibleBlocks = blocks,
            )

            SettingsSection.Battery -> BatteryContent(
                persistentBatteryNotificationEnabled = persistentBatteryNotificationEnabled,
                onPersistentBatteryNotificationChange = { requestPersistentNotification(it) },
                persistentPermissionDenied = persistentPermissionDenied,
                notificationFocus = notificationFocus,
                onNotificationFocusChange = onNotificationFocusChange,
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                onRequestMissingAccess = onRequestMissingAccess,
                repository = repository,
                visibleBlocks = blocks,
            )

            SettingsSection.Storage -> StorageContent(
                repository = repository,
                onOpenPermissions = onOpenPermissions,
                visibleBlocks = blocks,
            )

            SettingsSection.HistoryRetention -> RetentionContent(
                backgroundHistoryEnabled = backgroundHistoryEnabled,
                onBackgroundHistoryChange = onBackgroundHistoryChange,
                rawRetentionDays = rawRetentionDays,
                onRawRetentionDaysChange = onRawRetentionDaysChange,
                autoBackupInterval = autoBackupInterval,
                onAutoBackupIntervalChange = onAutoBackupIntervalChange,
                backupMessage = backupMessage,
                onExportBackup = onExportBackup,
                onImportBackup = {
                    importBackupLauncher.launch(
                        arrayOf("text/csv", "text/comma-separated-values", "text/plain"),
                    )
                },
                onClearHistory = {
                    clearConfirmationText = ""
                    showClearConfirmation = true
                },
                repository = repository,
                visibleBlocks = blocks,
            )

            SettingsSection.Notifications -> NotificationsContent(
                notificationsEnabled = notificationsEnabled,
                onNotificationsChange = { requestNotifications(it) },
                notificationPermissionDenied = notificationPermissionDenied,
                quietHoursEnabled = quietHoursEnabled,
                quietHoursStartMinutes = quietHoursStartMinutes,
                quietHoursEndMinutes = quietHoursEndMinutes,
                onQuietHoursChange = onQuietHoursChange,
                repository = repository,
                visibleBlocks = blocks,
            )

            SettingsSection.Privacy -> PrivacyContent(
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                notificationsGranted = notificationsGranted,
                storageFolderSelected = storageFolderSelected,
                allFilesGranted = allFilesGranted,
                onRequestMissingAccess = onRequestMissingAccess,
                onRequestNotifications = onRequestNotifications,
                onOpenPermissions = onOpenPermissions,
                onOpenBatterySettings = onOpenBatterySettings,
                onShowAccessDialog = { showAccessDialog = true },
                visibleBlocks = blocks,
            )

            SettingsSection.About -> AboutContent(
                onReplayTour = { showTour = true },
                visibleBlocks = blocks,
            )
        }
    }

    if (widthClass == WindowWidthClass.Compact) {
        BackHandler(enabled = selectedSection != null || trimmedQuery.isNotEmpty()) {
            if (selectedSection != null) selectedSection = null else searchQuery = ""
        }
        Column(modifier = modifier.fillMaxSize()) {
            SettingsHeader(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                showNoMatch = trimmedQuery.isNotEmpty() && visibleSections.isEmpty(),
            )
            if (trimmedQuery.isNotEmpty()) {
                SettingsSearchResults(
                    modifier = Modifier.weight(1f),
                    visibleSections = visibleSections,
                    visibleBlocks = visibleBlocks,
                    body = sectionBody,
                )
            } else {
                val section = selectedSection
                if (section == null) {
                    SettingsIndexList(
                        modifier = Modifier.weight(1f),
                        onOpenSection = { selectedSection = it },
                    )
                } else {
                    SettingsDetail(
                        modifier = Modifier.weight(1f),
                        section = section,
                        showBack = true,
                        onBack = { selectedSection = null },
                        body = sectionBody,
                    )
                }
            }
        }
    } else {
        Row(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(340.dp)
                    .fillMaxHeight(),
            ) {
                SettingsHeader(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    showNoMatch = trimmedQuery.isNotEmpty() && visibleSections.isEmpty(),
                )
                if (trimmedQuery.isNotEmpty()) {
                    SettingsSearchResults(
                        modifier = Modifier.weight(1f),
                        visibleSections = visibleSections,
                        visibleBlocks = visibleBlocks,
                        body = sectionBody,
                    )
                } else {
                    SettingsIndexList(
                        modifier = Modifier.weight(1f),
                        onOpenSection = { selectedSection = it },
                        selected = selectedSection,
                    )
                }
            }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsDetail(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                section = selectedSection ?: SettingsSection.Appearance,
                showBack = false,
                onBack = {},
                body = sectionBody,
            )
        }
    }

    if (showAccessDialog) {
        AlertDialog(
            onDismissRequest = { showAccessDialog = false },
            title = { Text("Remaining access") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        text = "Each opens its own explanation or system screen. Nothing is requested without your action.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AccessActionRow(
                        title = "Notifications",
                        status = if (notificationsGranted) "Granted" else "Not granted",
                        action = if (notificationsGranted) null else "Grant",
                        onAction = {
                            showAccessDialog = false
                            onRequestNotifications()
                        },
                    )
                    AccessActionRow(
                        title = "Battery optimisation",
                        status = if (batteryOptimizationIgnored) {
                            "Unrestricted (Doze exempt)"
                        } else {
                            "Optimized (managed)"
                        },
                        action = "Open",
                        onAction = {
                            showAccessDialog = false
                            pendingPermission = PermissionRequest.BATTERY_OPTIMIZATION
                        },
                    )
                    AccessActionRow(
                        title = "Storage folder",
                        status = if (storageFolderSelected) "Selected" else "Not selected",
                        action = null,
                        onAction = {},
                    )
                    AccessActionRow(
                        title = "App notifications",
                        status = "Android notification settings",
                        action = "Open",
                        onAction = {
                            showAccessDialog = false
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    },
                                )
                            }
                        },
                    )
                    AccessActionRow(
                        title = "App permissions",
                        status = "Android app info",
                        action = "Open",
                        onAction = {
                            showAccessDialog = false
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        "package:${context.packageName}".toUri(),
                                    ),
                                )
                            }
                        },
                    )
                    Text(
                        text = "Pick a folder in Storage Care for scoped storage; all-files access is optional there.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccessDialog = false }) { Text("Close") }
            },
        )
    }

    pendingPermission?.let { request ->
        val (title, body) = when (request) {
            PermissionRequest.NOTIFICATIONS -> "Allow notifications?" to
                "Android will show its notification prompt. It is used only for local alerts you enable " +
                    "below; there is no push service and no upload. You can deny it and change this later in " +
                    "Android settings."
            PermissionRequest.PERSISTENT_NOTIFICATIONS -> "Allow the battery pill?" to
                "The ongoing notification needs Android's notification permission; the prompt comes next. " +
                    "The pill reads public battery values and can be stopped from its own notification or Settings."
            PermissionRequest.BATTERY_OPTIMIZATION -> "Battery optimisation" to
                "Android may pause background sampling while optimized. Next is Android's app info page; " +
                    "open Battery usage and choose unrestricted to keep monitoring. Nothing changes unless " +
                    "you confirm in Android settings."
        }
        AlertDialog(
            onDismissRequest = { pendingPermission = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPermission = null
                        when (request) {
                            PermissionRequest.NOTIFICATIONS -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    )
                                } else {
                                    onNotificationsChange(true)
                                }
                            }
                            PermissionRequest.PERSISTENT_NOTIFICATIONS -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    persistentPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    )
                                } else {
                                    onPersistentBatteryNotificationChange(true)
                                }
                            }
                            PermissionRequest.BATTERY_OPTIMIZATION -> onOpenBatterySettings()
                        }
                    },
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPermission = null }) { Text("Not now") }
            },
        )
    }

    if (showTour) {
        SetupTourDialog(
            onFinish = { showTour = false },
            onSkip = { showTour = false },
        )
    }

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("Clear local history?") },
            text = {
                Column {
                    Text(
                        "Deletes battery sessions, capacity samples, audit reports and repair-action history " +
                            "from this device. Cannot be undone.",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    OutlinedTextField(
                        value = clearConfirmationText,
                        onValueChange = { clearConfirmationText = it },
                        label = { Text("Type DELETE to confirm") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmation = false
                        clearConfirmationText = ""
                        onClearHistory()
                    },
                    enabled = clearConfirmationText == "DELETE",
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showClearConfirmation = false
                    clearConfirmationText = ""
                }) {
                    Text("Cancel")
                }
            },
        )
    }
}

private enum class PermissionRequest { NOTIFICATIONS, PERSISTENT_NOTIFICATIONS, BATTERY_OPTIMIZATION }

/**
 * The settings index. Each entry opens a focused subscreen; search still resolves
 * individual blocks across every section.
 */
private enum class SettingsSection(
    val id: String,
    val title: String,
    val description: String,
) {
    Appearance(
        id = "appearance",
        title = "Appearance",
        description = "Theme, color, contrast, motion and status cues.",
    ),
    Monitoring(
        id = "monitoring",
        title = "Monitoring",
        description = "Audit schedule and service health.",
    ),
    Battery(
        id = "battery",
        title = "Battery",
        description = "Battery pill, optimization, alerts and lead.",
    ),
    Storage(
        id = "storage",
        title = "Storage",
        description = "Filter presets and access review.",
    ),
    HistoryRetention(
        id = "retention",
        title = "History & retention",
        description = "Sampling, local data, retention and backup.",
    ),
    Notifications(
        id = "notifications",
        title = "Notifications",
        description = "Alerts, categories, quiet hours and history.",
    ),
    Privacy(
        id = "privacy",
        title = "Privacy & security",
        description = "Data facts, access check and diagnostics.",
    ),
    About(
        id = "about",
        title = "About",
        description = "Version, Android targets and setup tour.",
    ),
}

@Composable
private fun SettingsIndexList(
    modifier: Modifier,
    onOpenSection: (SettingsSection) -> Unit,
    selected: SettingsSection? = null,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.sm,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        item {
            SettingsGroup(title = "All settings") {
                SettingsSection.entries.forEachIndexed { index, section ->
                    if (index > 0) SettingsDivider()
                    NavRow(
                        title = section.title,
                        description = section.description,
                        onClick = { onOpenSection(section) },
                        selected = section == selected,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSearchResults(
    modifier: Modifier,
    visibleSections: Set<String>,
    visibleBlocks: Set<String>,
    body: @Composable (SettingsSection, Set<String>) -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.sm,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        SettingsSection.entries.forEach { section ->
            if (section.id in visibleSections) {
                item(key = "search-${section.id}") {
                    SettingsGroup(title = section.title) {
                        body(section, visibleBlocks)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    showNoMatch: Boolean,
) {
    Column(
        modifier = Modifier.padding(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
        ),
    ) {
        ScreenHeader(
            title = "Settings",
            subtitle = "Choose a group. Search finds individual controls across every group.",
        )
        Spacer(Modifier.height(Spacing.md))
        SettingsSearchField(
            query = query,
            onQueryChange = onQueryChange,
        )
        Text(
            text = "Search is scoped to Settings. Reports, archived history and Activity Timeline run " +
                "their own searches from More › Search by scope.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        if (showNoMatch) {
            Text(
                text = "No settings match \"${query.trim()}\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
    }
}

@Composable
private fun SettingsDetail(
    modifier: Modifier,
    section: SettingsSection,
    showBack: Boolean,
    onBack: () -> Unit,
    body: @Composable (SettingsSection, Set<String>) -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        item {
            Column {
                if (showBack) {
                    TextButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(Spacing.xs))
                        Text("All settings")
                    }
                }
                ScreenHeader(
                    title = section.title,
                    subtitle = section.description,
                )
            }
        }
        item(key = "body-${section.id}") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column {
                    body(section, BLOCK_KEYWORDS.keys)
                }
            }
        }
    }
}

@Composable
private fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            label = { Text("Search settings") },
            placeholder = { Text("Theme, alerts, backup…") },
            singleLine = true,
        )
        if (query.isNotEmpty()) {
            TextButton(onClick = { onQueryChange("") }) { Text("Clear") }
        }
    }
}

@Composable
private fun AppearanceContent(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    repository: SettingsRepository,
    visibleBlocks: Set<String>,
) {
    val amoledDark by repository.amoledDark.collectAsStateWithLifecycle(initialValue = false)
    val highContrast by repository.highContrast.collectAsStateWithLifecycle(initialValue = false)
    val reducedMotion by repository.reducedMotion.collectAsStateWithLifecycle(initialValue = false)
    val colorBlindSafeStatus by repository.colorBlindSafeStatus
        .collectAsStateWithLifecycle(initialValue = true)
    val scope = rememberCoroutineScope()
    val showTheme = "appearance.theme" in visibleBlocks
    val showTime = "appearance.time" in visibleBlocks
    val showColor = "appearance.color" in visibleBlocks
    val showMotion = "appearance.motion" in visibleBlocks
    val timeFormat by repository.timeFormatMode
        .collectAsStateWithLifecycle(initialValue = TimeFormatMode.SYSTEM)
    val context = LocalContext.current

    Column {
        if (showTheme) {
            ThemeMode.entries.forEachIndexed { index, mode ->
                if (index > 0) SettingsDivider()
                ThemeRow(
                    label = mode.label(),
                    selected = mode == themeMode,
                    onClick = { onThemeModeChange(mode) },
                )
            }
            SettingsNote("Stored on this device; applied immediately.")
        }
        if (showTime) {
            if (showTheme) SettingsDivider()
            SettingsSubheading("Time format")
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    TimeFormatMode.entries.forEach { mode ->
                        FilterChip(
                            selected = mode == timeFormat,
                            onClick = {
                                scope.launch {
                                    repository.setTimeFormatMode(mode)
                                    TimeFormatPreferences.configure(context.applicationContext, mode)
                                }
                            },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }
            SettingsNote(
                "Applies to every displayed timestamp, including charts and detail rows. " +
                    "CSV exports, reports and backup file names keep their fixed machine-readable format.",
            )
        }
        if (showColor) {
            if (showTheme || showTime) SettingsDivider()
            SwitchRow(
                title = "Use wallpaper colors",
                description = "Android 12+ dynamic color. Off keeps the app's own palette.",
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange,
            )
            SettingsDivider()
            SwitchRow(
                title = "AMOLED black surfaces",
                description = "True-black panels in dark themes. Light theme is unchanged.",
                checked = amoledDark,
                onCheckedChange = { enabled ->
                    scope.launch { repository.setAmoledDark(enabled) }
                },
            )
            SettingsDivider()
            SwitchRow(
                title = "High-contrast text",
                description = "Stronger text, outline and status contrast without changing accents.",
                checked = highContrast,
                onCheckedChange = { enabled ->
                    scope.launch { repository.setHighContrast(enabled) }
                },
            )
            SettingsDivider()
            SwitchRow(
                title = "Color-blind-safe status",
                description = "Pairs status color with a symbol and label. Status is never conveyed by hue alone.",
                checked = colorBlindSafeStatus,
                onCheckedChange = { enabled ->
                    scope.launch { repository.setColorBlindSafeStatus(enabled) }
                },
            )
        }
        if (showMotion) {
            if (showTheme || showTime || showColor) SettingsDivider()
            SwitchRow(
                title = "Reduce motion",
                description = "Skips decorative transitions and animation; screen motion follows this preference.",
                checked = reducedMotion,
                onCheckedChange = { enabled ->
                    scope.launch { repository.setReducedMotion(enabled) }
                },
            )
        }
    }
}

@Composable
private fun MonitoringContent(
    persistentBatteryNotificationEnabled: Boolean,
    onPersistentBatteryNotificationChange: (Boolean) -> Unit,
    autoAuditInterval: AutoAuditInterval,
    onAutoAuditIntervalChange: (AutoAuditInterval) -> Unit,
    repository: SettingsRepository,
    visibleBlocks: Set<String>,
) {
    val showAudit = "monitoring.audit" in visibleBlocks
    val showHealth = "monitoring.health" in visibleBlocks

    Column {
        if (showAudit) {
            SettingsSubheading("Automatic audit")
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    AutoAuditInterval.entries.forEach { option ->
                        FilterChip(
                            selected = option == autoAuditInterval,
                            onClick = { onAutoAuditIntervalChange(option) },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            SettingsNote(
                "WorkManager runs the audit locally in the background at this interval; " +
                    "Android may delay it in Doze or while the battery is low.",
            )
        }
        if (showHealth) {
            if (showAudit) SettingsDivider()
            SettingsSubheading("Service health")
            MonitoringHealthContent(
                monitoringEnabled = persistentBatteryNotificationEnabled,
                onStopMonitoring = { onPersistentBatteryNotificationChange(false) },
                repository = repository,
            )
        }
    }
}

@Composable
private fun BatteryContent(
    persistentBatteryNotificationEnabled: Boolean,
    onPersistentBatteryNotificationChange: (Boolean) -> Unit,
    persistentPermissionDenied: Boolean,
    notificationFocus: NotificationFocus,
    onNotificationFocusChange: (NotificationFocus) -> Unit,
    batteryOptimizationIgnored: Boolean,
    onRequestMissingAccess: () -> Unit,
    repository: SettingsRepository,
    visibleBlocks: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val batteryAlertLevel by repository.batteryAlertLevelPercent
        .collectAsStateWithLifecycle(initialValue = 0)
    val showPill = "battery.pill" in visibleBlocks
    val showOptimization = "battery.optimization" in visibleBlocks
    val showAlert = "battery.alert" in visibleBlocks
    val showLead = "battery.lead" in visibleBlocks

    Column {
        if (showPill) {
            SwitchRow(
                title = "Ongoing battery pill",
                description = "Shows live percentage, temperature, voltage, current and power in an ongoing " +
                    "notification — the app's only foreground service. Stop it from its notification or here.",
                checked = persistentBatteryNotificationEnabled,
                onCheckedChange = onPersistentBatteryNotificationChange,
            )
            if (persistentBatteryNotificationEnabled) {
                SettingsNote(
                    "Expand the notification for readings or stop the monitor there. No network or analytics are used.",
                )
            }
            if (persistentPermissionDenied) {
                SettingsNote(
                    "Notification permission is required for the ongoing battery pill.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (showOptimization) {
            if (showPill) SettingsDivider()
            if (batteryOptimizationIgnored) {
                InfoRow(
                    label = "Battery optimisation",
                    value = "Unrestricted",
                )
                SettingsNote("Android will not stop the pill or background sampling.")
            } else {
                ActionRow(
                    title = "Battery optimisation",
                    description = "Optimized — Android may pause background work. Allow unrestricted use to keep sampling.",
                    actionLabel = "Allow",
                    onAction = onRequestMissingAccess,
                )
            }
        }
        if (showAlert) {
            if (showPill || showOptimization) SettingsDivider()
            SettingsSubheading("Battery-level alert")
            SettingsNote(
                if (persistentBatteryNotificationEnabled) {
                    "While monitoring, alert once when the battery drops to this level; it re-arms after the " +
                        "battery recovers by 5%."
                } else {
                    "Requires the ongoing battery pill; alerts post only while monitoring is active."
                },
            )
            SettingsControls {
                listOf(0, 5, 10, 15, 20, 25).chunked(3).forEach { levels ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        levels.forEach { level ->
                            FilterChip(
                                selected = batteryAlertLevel == level,
                                onClick = {
                                    scope.launch { repository.setBatteryAlertLevelPercent(level) }
                                },
                                label = { Text(if (level == 0) "Off" else "$level%") },
                            )
                        }
                    }
                }
            }
        }
        if (showLead) {
            if (showPill || showOptimization || showAlert) SettingsDivider()
            SettingsSubheading("Notification lead and icon")
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    NotificationFocus.entries.forEach { option ->
                        FilterChip(
                            selected = option == notificationFocus,
                            onClick = { onNotificationFocusChange(option) },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            SettingsNote("The notification updates every second and uses the chosen icon and lead value.")
        }
    }
}

@Composable
private fun StorageContent(
    repository: SettingsRepository,
    onOpenPermissions: () -> Unit,
    visibleBlocks: Set<String>,
) {
    val showScan = "storage.scan" in visibleBlocks
    val showPresets = "storage.presets" in visibleBlocks
    val showAccess = "storage.access" in visibleBlocks

    Column {
        if (showScan) {
            ScheduledScanContent(repository = repository)
        }
        if (showPresets) {
            if (showScan) SettingsDivider()
            SettingsNote(
                "Named presets are stored on this device and travel with portable settings and CSV backups. " +
                    "They only narrow which candidates Storage Care shows for review; applying one never selects, " +
                    "moves or deletes a file.",
            )
            StoragePresetContent(repository = repository)
        }
        if (showAccess) {
            if (showScan || showPresets) SettingsDivider()
            NavRow(
                title = "Storage access",
                description = "Folder access is the default. Review or change folder and all-files access in the permission center.",
                onClick = onOpenPermissions,
            )
        }
    }
}

@Composable
private fun ScheduledScanContent(repository: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val interval by repository.storageScheduledScanInterval
        .collectAsStateWithLifecycle(initialValue = StorageScanInterval.OFF)
    val treeUri by repository.storageTreeUri
        .collectAsStateWithLifecycle(initialValue = null)

    Column {
        SettingsSubheading("Scheduled scan")
        SwitchRow(
            title = "Background scan",
            description = "WorkManager scans the folder selected in Storage Care and posts one local " +
                "notification with the removable count. It never deletes, moves or uploads anything.",
            checked = interval != StorageScanInterval.OFF,
            onCheckedChange = { enabled ->
                val next = if (enabled) StorageScanInterval.WEEKLY else StorageScanInterval.OFF
                scope.launch {
                    repository.setStorageScheduledScanInterval(next)
                    runCatching { StorageScanScheduler.sync(context.applicationContext, next) }
                }
            },
        )
        if (interval != StorageScanInterval.OFF) {
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(
                        StorageScanInterval.DAILY,
                        StorageScanInterval.WEEKLY,
                        StorageScanInterval.MONTHLY,
                    ).forEach { option ->
                        FilterChip(
                            selected = option == interval,
                            onClick = {
                                scope.launch {
                                    repository.setStorageScheduledScanInterval(option)
                                    runCatching {
                                        StorageScanScheduler.sync(context.applicationContext, option)
                                    }
                                }
                            },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            SettingsNote(
                if (treeUri == null) {
                    "Select a folder in Storage Care first; scheduled runs are skipped until a folder is selected."
                } else {
                    "Notify-only: the scan prepares a review list. Deleting still requires opening Storage Care " +
                        "and confirming there. Android may delay runs in Doze or while the battery or storage is low."
                },
            )
        }
    }
}

@Composable
private fun RetentionContent(
    backgroundHistoryEnabled: Boolean,
    onBackgroundHistoryChange: (Boolean) -> Unit,
    rawRetentionDays: Int,
    onRawRetentionDaysChange: (Int) -> Unit,
    autoBackupInterval: AutoBackupInterval,
    onAutoBackupIntervalChange: (AutoBackupInterval) -> Unit,
    backupMessage: String?,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearHistory: () -> Unit,
    repository: SettingsRepository,
    visibleBlocks: Set<String>,
) {
    val context = LocalContext.current
    val retentionMonths by repository.retentionMonths
        .collectAsStateWithLifecycle(initialValue = 12)
    val notificationHistory by repository.notificationHistory
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val notificationHistoryEnabled by repository.notificationHistoryEnabled
        .collectAsStateWithLifecycle(initialValue = false)
    val snapshot by produceState(
        initialValue = LocalDataSnapshot(),
        rawRetentionDays,
        notificationHistory.size,
    ) {
        value = loadLocalDataSnapshot(context)
    }
    val showBackground = "retention.background" in visibleBlocks
    val showRaw = "retention.raw" in visibleBlocks
    val showData = "retention.data" in visibleBlocks
    val showClear = "retention.clear" in visibleBlocks
    val showBackup = "retention.backup" in visibleBlocks

    Column {
        if (showBackground) {
            SwitchRow(
                title = "Background sampling",
                description = "Saves one sample per minute while the battery pill runs so charts keep filling " +
                    "while the app is closed. Stored locally; the foreground service is already running.",
                checked = backgroundHistoryEnabled,
                onCheckedChange = onBackgroundHistoryChange,
            )
        }
        if (showRaw) {
            if (showBackground) SettingsDivider()
            SettingsSubheading("Raw sample retention")
            SettingsNote("Minute samples used by the 24H chart and exports. Bucketed long-term history is unaffected.")
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(7, 14, 30).forEach { days ->
                        FilterChip(
                            selected = rawRetentionDays == days,
                            onClick = { onRawRetentionDaysChange(days) },
                            label = { Text("$days days") },
                        )
                    }
                }
            }
        }
        if (showData) {
            if (showBackground || showRaw) SettingsDivider()
            SettingsSubheading("Local data")
            SettingsNote(
                "Battery sessions, capacity estimates, reports and repair actions live in a local database. " +
                    "Sizes are measured on this device; unavailable values are shown as such, never estimated.",
            )
            InfoRow("Database file", snapshot.databaseSizeLabel)
            SettingsDivider()
            InfoRow("Preferences file", snapshot.preferencesSizeLabel)
            SettingsDivider()
            InfoRow("Battery samples", snapshot.countLabel(snapshot.batterySamples))
            SettingsDivider()
            InfoRow("Charging sessions", snapshot.countLabel(snapshot.chargingSessions))
            SettingsDivider()
            InfoRow("Bucketed history rows", snapshot.countLabel(snapshot.bucketRows))
            SettingsDivider()
            InfoRow(
                "Notification history",
                if (notificationHistoryEnabled) {
                    "${notificationHistory.size} / $NOTIFICATION_HISTORY_LIMIT entries"
                } else {
                    "Off (opt-in)"
                },
            )
            SettingsDivider()
            InfoRow("Legacy archive retention", "$retentionMonths months")
        }
        if (showClear) {
            if (showBackground || showRaw || showData) SettingsDivider()
            ActionRow(
                title = "Clear local history",
                description = "Deletes battery sessions, capacity samples, audit reports and repair-action history. " +
                    "The legacy archive and unrelated preferences are kept.",
                actionLabel = "Clear",
                onAction = onClearHistory,
            )
        }
        if (showBackup) {
            if (showBackground || showRaw || showData || showClear) SettingsDivider()
            SettingsSubheading("Backup & restore")
            SettingsNote(
                "Plaintext CSV snapshots are written to Documents/PhoneMonitor so history survives reinstall or " +
                    "uninstall. Import to restore battery history, settings, active and archived reports and repair " +
                    "actions; duplicate rows are skipped. Records older than the retention window move to the legacy " +
                    "archive rather than being deleted. A SHA-256 checksum detects accidental corruption, but does " +
                    "not prove who created the file or protect against tampering.",
            )
            SettingsSubheading("Automatic backup")
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    AutoBackupInterval.entries.forEach { option ->
                        FilterChip(
                            selected = option == autoBackupInterval,
                            onClick = { onAutoBackupIntervalChange(option) },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = onExportBackup,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("Export CSV")
                    }
                    OutlinedButton(
                        onClick = onImportBackup,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("Import backup")
                    }
                }
            }
            backupMessage?.let { message ->
                SettingsNote(message, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun NotificationsContent(
    notificationsEnabled: Boolean,
    onNotificationsChange: (Boolean) -> Unit,
    notificationPermissionDenied: Boolean,
    quietHoursEnabled: Boolean,
    quietHoursStartMinutes: Int,
    quietHoursEndMinutes: Int,
    onQuietHoursChange: (Boolean, Int, Int) -> Unit,
    repository: SettingsRepository,
    visibleBlocks: Set<String>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val channels by repository.notificationChannels
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val historyEnabled by repository.notificationHistoryEnabled
        .collectAsStateWithLifecycle(initialValue = false)
    val history by repository.notificationHistory
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val exceptions by repository.quietHourExceptions
        .collectAsStateWithLifecycle(initialValue = QuietHoursException.defaults)
    val snoozeUntil by repository.snoozeUntilMillis
        .collectAsStateWithLifecycle(initialValue = 0L)
    var testResult by remember { mutableStateOf<String?>(null) }
    val nowMillis by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000L)
        }
    }
    val showAlerts = "notifications.alerts" in visibleBlocks
    val showChannels = "notifications.channels" in visibleBlocks
    val showTest = "notifications.test" in visibleBlocks
    val showQuiet = "notifications.quiet" in visibleBlocks
    val showHistory = "notifications.history" in visibleBlocks

    Column {
        if (showAlerts) {
            SwitchRow(
                title = "Local alerts",
                description = "Audit complete, charging session saved, battery temperature and monthly summary. " +
                    "No background collection.",
                checked = notificationsEnabled,
                onCheckedChange = onNotificationsChange,
            )
            if (notificationsEnabled) {
                SettingsNote("Alerts are posted only while the app is open. Lock-screen content is generic.")
            }
            if (notificationPermissionDenied) {
                SettingsNote(
                    "Notification permission was denied. You can enable it later in Android settings.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (showChannels) {
            if (showAlerts) SettingsDivider()
            NavRow(
                title = "Manage notification channels",
                description = "Opens Android's notification settings for Phone Monitor.",
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            },
                        )
                    }
                },
            )
            SettingsSubheading("Categories")
            NotificationChannelKind.entries.forEachIndexed { index, kind ->
                if (index > 0) SettingsDivider()
                ListItem(
                    headlineContent = { Text(kind.label, style = MaterialTheme.typography.bodyLarge) },
                    supportingContent = {
                        Text(kind.description, style = MaterialTheme.typography.bodySmall)
                    },
                    trailingContent = {
                        Switch(
                            checked = channels[kind] ?: true,
                            onCheckedChange = null,
                        )
                    },
                    colors = settingsItemColors(),
                    modifier = Modifier.toggleable(
                        value = channels[kind] ?: true,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            scope.launch { repository.setNotificationChannelEnabled(kind, enabled) }
                        },
                    ),
                )
            }
        }
        if (showTest) {
            if (showAlerts || showChannels) SettingsDivider()
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    TextButton(
                        onClick = {
                            testResult = when {
                                !notificationsEnabled -> "Turn on Local alerts first."
                                NotificationCenter(context).notifyTest() -> "Test notification posted."
                                else -> "Android is blocking notifications for this app."
                            }
                        },
                    ) {
                        Text("Send test notification")
                    }
                    if (snoozeUntil > nowMillis) {
                        TextButton(onClick = {
                            scope.launch { repository.clearSnooze() }
                        }) {
                            Text("Resume alerts")
                        }
                    } else {
                        TextButton(onClick = {
                            scope.launch {
                                repository.setSnoozeUntil(
                                    System.currentTimeMillis() + 60L * 60L * 1000L,
                                )
                            }
                        }) {
                            Text("Snooze 1 h")
                        }
                    }
                }
            }
            testResult?.let { message ->
                SettingsNote(message, color = MaterialTheme.colorScheme.primary)
            }
            if (snoozeUntil > nowMillis) {
                SettingsNote(
                    "Routine alerts snoozed until ${formatClock(snoozeUntil)}. Excepted categories still " +
                        "post, and an urgent low-battery alert always posts.",
                )
            }
        }
        if (showQuiet) {
            if (showAlerts || showChannels || showTest) SettingsDivider()
            SettingsSubheading("Quiet hours")
            SwitchRow(
                title = "Quiet hours",
                description = "Suppresses routine local alerts during the chosen local-time window. Excepted " +
                    "categories below still post; the urgent battery-at-or-below-10% alert always posts.",
                checked = quietHoursEnabled,
                onCheckedChange = {
                    onQuietHoursChange(it, quietHoursStartMinutes, quietHoursEndMinutes)
                },
            )
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(22 * 60 to 7 * 60, 23 * 60 to 8 * 60, 0 to 6 * 60).forEach { (start, end) ->
                        val label = when (start) {
                            1320 -> "22:00–07:00"
                            1380 -> "23:00–08:00"
                            else -> "00:00–06:00"
                        }
                        FilterChip(
                            selected = quietHoursStartMinutes == start && quietHoursEndMinutes == end,
                            onClick = { onQuietHoursChange(quietHoursEnabled, start, end) },
                            label = { Text(label) },
                        )
                    }
                }
            }
            SettingsSubheading("Quiet-hour exceptions")
            SettingsControls {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    QuietHoursException.allKeys.chunked(2).forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            rowKeys.forEach { key ->
                                val selected = key in exceptions
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val updated = if (selected) exceptions - key else exceptions + key
                                        scope.launch { repository.setQuietHourExceptions(updated) }
                                    },
                                    label = { Text(quietExceptionLabel(key)) },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showHistory) {
            if (showAlerts || showChannels || showTest || showQuiet) SettingsDivider()
            SettingsSubheading("Notification history")
            SwitchRow(
                title = "Keep notification history",
                description = "Keep the last $NOTIFICATION_HISTORY_LIMIT alerts on this device for review. " +
                    "Off by default; turning it off deletes them.",
                checked = historyEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { repository.setNotificationHistoryEnabled(enabled) }
                },
            )
            if (historyEnabled) {
                if (history.isEmpty()) {
                    SettingsNote("No alerts recorded yet.")
                } else {
                    SettingsControls {
                        Column {
                            history.asReversed().take(10).forEach { entry ->
                                Text(
                                    text = "${formatTimestamp(entry.timestampMillis)} · ${entry.channel.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(text = entry.title, style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(Spacing.xs))
                            }
                        }
                    }
                    if (history.size > 10) {
                        SettingsNote("Showing the 10 newest of ${history.size} local entries.")
                    }
                    ActionRow(
                        title = "Clear notification history",
                        description = "Deletes the stored alert log. Future alerts are still recorded while this stays on.",
                        actionLabel = "Clear",
                        onAction = { scope.launch { repository.clearNotificationHistory() } },
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyContent(
    batteryOptimizationIgnored: Boolean,
    notificationsGranted: Boolean,
    storageFolderSelected: Boolean,
    allFilesGranted: Boolean,
    onRequestMissingAccess: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onShowAccessDialog: () -> Unit,
    visibleBlocks: Set<String>,
) {
    val showFacts = "privacy.facts" in visibleBlocks
    val showAccess = "privacy.access" in visibleBlocks
    val showIncidents = "privacy.incidents" in visibleBlocks

    Column {
        if (showFacts) {
            SettingsSubheading("Data and permissions")
            InfoRow("Internet permission", "None")
            SettingsDivider()
            InfoRow("Network state", "ACCESS_NETWORK_STATE only; no Internet")
            SettingsDivider()
            InfoRow("All-files access", "Optional; off by default")
            SettingsDivider()
            InfoRow("Notification permission", "Optional; opt-in")
            SettingsDivider()
            InfoRow("Analytics or tracking", "None")
            SettingsDivider()
            InfoRow("Foreground service", "Optional battery pill")
            SettingsDivider()
            InfoRow("Data storage", "On-device only")
            SettingsNote(
                "Folder-scoped storage access is the default. No accessibility, device-administrator, VPN, " +
                    "overlay or package-visibility permission is requested.",
            )
        }
        if (showAccess) {
            if (showFacts) SettingsDivider()
            SettingsSubheading("Access check")
            SettingsNote("If part of the app is not working, compare this list first. Only these accesses exist.")
            InfoRow("Notifications", if (notificationsGranted) "Granted" else "Not granted")
            SettingsDivider()
            InfoRow(
                "Android Doze",
                if (batteryOptimizationIgnored) "Unrestricted" else "Optimized (managed)",
            )
            SettingsDivider()
            InfoRow("Storage folder", if (storageFolderSelected) "Selected" else "Not selected")
            SettingsDivider()
            InfoRow("All-files storage", if (allFilesGranted) "Enabled (optional)" else "Off (optional)")
            SettingsControls {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (!notificationsGranted || !batteryOptimizationIgnored) {
                        TextButton(onClick = onShowAccessDialog) {
                            Text("Prompt remaining access")
                        }
                    }
                    TextButton(onClick = onOpenPermissions) {
                        Text("Permission center")
                    }
                }
            }
            SettingsNote(
                "All-files access is optional and only for whole-volume scans; enable it in Storage Care. " +
                    "Network state is read only (ACCESS_NETWORK_STATE); there is no Internet permission.",
            )
            SettingsControls {
                TextButton(onClick = onOpenBatterySettings) {
                    Text("Open battery settings")
                }
            }
        }
        if (showIncidents) {
            if (showFacts || showAccess) SettingsDivider()
            SettingsSubheading("Local diagnostics")
            LocalIncidentContent()
        }
    }
}

@Composable
private fun AboutContent(
    onReplayTour: () -> Unit,
    visibleBlocks: Set<String>,
) {
    val showVersion = "about.version" in visibleBlocks
    val showTour = "about.tour" in visibleBlocks

    Column {
        if (showVersion) {
            InfoRow("Version", stringResource(R.string.app_version))
            SettingsDivider()
            InfoRow("Minimum Android", "8.0 (API 26)")
            SettingsDivider()
            InfoRow("Target Android", "15 (API 35)")
        }
        if (showTour) {
            if (showVersion) SettingsDivider()
            NavRow(
                title = "Replay setup tour",
                description = "Explains the local-first model and each optional access; it never requests " +
                    "permission by itself.",
                onClick = onReplayTour,
            )
        }
    }
}

@Composable
private fun MonitoringHealthContent(
    monitoringEnabled: Boolean,
    onStopMonitoring: () -> Unit,
    repository: SettingsRepository,
) {
    val heartbeat by repository.monitorHeartbeatMillis
        .collectAsStateWithLifecycle(initialValue = 0L)
    val stopReason by repository.monitorStopReason
        .collectAsStateWithLifecycle(initialValue = null)
    val nowMillis by produceState(System.currentTimeMillis(), monitoringEnabled) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000L)
        }
    }
    val context = LocalContext.current
    val snapshot by produceState(
        initialValue = LocalDataSnapshot(),
        monitoringEnabled,
        heartbeat,
    ) {
        value = loadLocalDataSnapshot(context)
    }
    val treatments = LocalStatusTreatments.current
    val colorBlindSafe = LocalColorBlindSafeStatus.current
    val heartbeatAge = if (heartbeat > 0L) nowMillis - heartbeat else null
    val gap = monitoringEnabled && heartbeatAge != null && heartbeatAge > GAP_THRESHOLD_MILLIS
    val state = when {
        !monitoringEnabled -> treatments.unavailable
        heartbeat == 0L -> treatments.warning
        gap -> treatments.critical
        else -> treatments.success
    }
    val stateLabel = when {
        !monitoringEnabled -> "Stopped"
        heartbeat == 0L -> "Starting"
        gap -> "Gap detected"
        else -> "Running"
    }
    val lastSampleAge = snapshot.lastSampleMillis
        ?.let { (nowMillis - it).coerceAtLeast(0L) }

    ListItem(
        headlineContent = { Text(stateLabel, style = MaterialTheme.typography.titleSmall) },
        supportingContent = {
            Text(
                "Foreground service ${if (monitoringEnabled) "enabled" else "off"}. " +
                    "Status is labeled; color is never the only cue.",
                style = MaterialTheme.typography.bodySmall,
            )
        },
        trailingContent = {
            Text(
                text = if (colorBlindSafe) "${state.symbol} ${state.label}" else state.label,
                style = MaterialTheme.typography.labelMedium,
                color = state.color,
            )
        },
        colors = settingsItemColors(),
    )
    SettingsDivider()
    InfoRow("Last heartbeat", heartbeatAge?.let { formatAge(it) } ?: "No heartbeat recorded")
    SettingsDivider()
    InfoRow(
        "Last battery sample",
        when {
            !snapshot.loaded -> "Unavailable"
            lastSampleAge == null -> "No sample stored"
            else -> formatAgeAgo(lastSampleAge)
        },
    )
    SettingsDivider()
    InfoRow(
        "Sampling gaps",
        when {
            !monitoringEnabled -> "Not applicable while monitoring is off"
            heartbeatAge == null -> "No heartbeat yet"
            gap -> "Gap of ${formatAge(heartbeatAge)} detected; Android may have paused the service"
            else -> "No gap larger than ${GAP_THRESHOLD_MILLIS / 60_000} min"
        },
    )
    stopReason?.let { reason ->
        SettingsNote("Last stop reason: $reason")
    }
    if (monitoringEnabled) {
        ActionRow(
            title = "Stop monitoring",
            description = "Stops the ongoing battery pill and background sampling.",
            actionLabel = "Stop",
            onAction = onStopMonitoring,
        )
    } else {
        SettingsNote("Enable the ongoing battery pill above to start monitoring.")
    }
}

@Composable
private fun StoragePresetContent(repository: SettingsRepository) {
    val scope = rememberCoroutineScope()
    val presets by repository.storageFilterPresets
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val pendingId by repository.pendingStorageFilterPresetId
        .collectAsStateWithLifecycle(initialValue = null)
    var presetName by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf<CandidateReason?>(null) }
    var reviewPreset by remember { mutableStateOf<StoragePreset?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val canSave = presetName.isNotBlank() && (reason != null || reviewPreset != null)

    SettingsSubheading("Category filter")
    SettingsControls {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            CandidateReason.entries.forEach { option ->
                FilterChip(
                    selected = reason == option,
                    onClick = { reason = if (reason == option) null else option },
                    label = { Text(storageReasonLabel(option)) },
                )
            }
        }
    }
    SettingsSubheading("Review preset")
    SettingsControls {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            StoragePreset.entries.forEach { option ->
                FilterChip(
                    selected = reviewPreset == option,
                    onClick = { reviewPreset = if (reviewPreset == option) null else option },
                    label = { Text(option.label) },
                )
            }
        }
    }
    SettingsControls {
        OutlinedTextField(
            value = presetName,
            onValueChange = { presetName = it.take(40) },
            label = { Text("Preset name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    SettingsControls {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            OutlinedButton(
                onClick = {
                    val savedName = presetName.trim()
                    scope.launch {
                        val saved = repository.saveStorageFilterPreset(
                            name = savedName,
                            reason = reason,
                            preset = reviewPreset,
                        )
                        message = if (saved) {
                            presetName = ""
                            "Saved \"$savedName\"."
                        } else {
                            "Choose a category or review preset, use a unique name, and stay within " +
                                "$STORAGE_FILTER_PRESET_LIMIT presets."
                        }
                    }
                },
                enabled = canSave,
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Save preset")
            }
            if (presets.isNotEmpty()) {
                TextButton(
                    onClick = {
                        scope.launch {
                            repository.clearStorageFilterPresets()
                            message = "Removed every stored preset."
                        }
                    },
                ) {
                    Text("Delete all")
                }
            }
        }
    }
    message?.let { text ->
        SettingsNote(text, color = MaterialTheme.colorScheme.primary)
    }
    if (presets.isEmpty()) {
        SettingsNote("No saved presets yet.")
    } else {
        presets.forEachIndexed { index, preset ->
            if (index > 0) SettingsDivider()
            ListItem(
                headlineContent = { Text(preset.name, style = MaterialTheme.typography.titleSmall) },
                supportingContent = {
                    Column {
                        Text(
                            text = storageFilterPresetLabel(preset),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        if (pendingId == preset.id) {
                            Text(
                                text = "Active for Storage Care",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    repository.applyStorageFilterPreset(preset.id)
                                    message = "Set \"${preset.name}\" as the active Storage Care preset."
                                }
                            },
                        ) {
                            Text("Apply")
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repository.deleteStorageFilterPreset(preset.id)
                                    message = "Deleted \"${preset.name}\"."
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete ${preset.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                colors = settingsItemColors(),
            )
        }
    }
    SettingsNote(
        "The review screen has its own in-session preset row; these stored presets are the durable source " +
            "that settings and backups round-trip.",
    )
}

@Composable
private fun LocalIncidentContent() {
    val context = LocalContext.current
    var refreshKey by remember { mutableStateOf(0) }
    val incidents by produceState(
        initialValue = emptyList<LocalIncident>(),
        refreshKey,
    ) {
        value = loadLocalIncidents(context)
    }

    SettingsNote(
        "Bounded crash and ANR records stay on this device. StrictMode checks run only in debug builds, " +
            "logging to logcat. Nothing is uploaded and no new permission is used.",
    )
    if (incidents.isEmpty()) {
        SettingsNote("No local crash or ANR records.")
    } else {
        SettingsControls {
            Column {
                incidents.take(5).forEach { incident ->
                    Text(
                        text = "${formatTimestamp(incident.timestampMillis)} · ${incident.kind}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(text = incident.detail, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(Spacing.xs))
                }
            }
        }
    }
    ActionRow(
        title = "Refresh local diagnostics",
        description = "Only the last ${MainActivity.MAX_LOCAL_CRASHES} recorded app failures are kept.",
        actionLabel = "Refresh",
        onAction = { refreshKey += 1 },
    )
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(start = Spacing.xs, bottom = Spacing.sm)
                .semantics { heading() },
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = Spacing.lg),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun SettingsSubheading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = Spacing.lg,
            end = Spacing.lg,
            top = Spacing.md,
            bottom = Spacing.xs,
        ),
    )
}

@Composable
private fun SettingsNote(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
    )
}

@Composable
private fun SettingsControls(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        content = content,
    )
}

@Composable
private fun settingsItemColors() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = {
            Text(description, style = MaterialTheme.typography.bodySmall)
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        colors = settingsItemColors(),
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
    )
}

@Composable
private fun ThemeRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        colors = settingsItemColors(),
        modifier = Modifier.selectable(
            selected = selected,
            role = Role.RadioButton,
            onClick = onClick,
        ),
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = settingsItemColors(),
    )
}

@Composable
private fun ActionRow(
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = {
            Text(description, style = MaterialTheme.typography.bodySmall)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        colors = settingsItemColors(),
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .clickable(onClickLabel = actionLabel, onClick = onAction),
    )
}

@Composable
private fun NavRow(
    title: String,
    description: String,
    onClick: () -> Unit,
    selected: Boolean = false,
) {
    ListItem(
        headlineContent = {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        },
        supportingContent = {
            Text(description, style = MaterialTheme.typography.bodySmall)
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = settingsItemColors(),
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .clickable(onClickLabel = title, onClick = onClick),
    )
}

@Composable
private fun AccessActionRow(
    title: String,
    status: String,
    action: String?,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (action != null) {
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

private data class LocalDataSnapshot(
    val databaseBytes: Long? = null,
    val preferencesBytes: Long = -1L,
    val batterySamples: Int? = null,
    val chargingSessions: Int? = null,
    val bucketRows: Int? = null,
    val lastSampleMillis: Long? = null,
    val loaded: Boolean = false,
) {
    val databaseSizeLabel: String
        get() = if (loaded && databaseBytes != null) formatBytes(databaseBytes) else "Unavailable"

    val preferencesSizeLabel: String
        get() = if (loaded && preferencesBytes >= 0L) formatBytes(preferencesBytes) else "Unavailable"

    fun countLabel(value: Int?): String =
        if (loaded && value != null) value.toString() else "Unavailable"
}

private data class LocalIncident(
    val timestampMillis: Long,
    val kind: String,
    val detail: String,
)

private const val GAP_THRESHOLD_MILLIS = 3L * 60L * 1000L

private suspend fun loadLocalDataSnapshot(context: Context): LocalDataSnapshot =
    withContext(Dispatchers.IO) {
        val databaseName = "phone_monitor.db"
        val databaseBytes = runCatching {
            val databaseFile = context.getDatabasePath(databaseName)
            listOf(databaseFile, java.io.File("${databaseFile.path}-wal"), java.io.File("${databaseFile.path}-shm"))
                .filter { it.exists() }
                .sumOf { it.length() }
        }.getOrNull()
        val preferencesBytes = runCatching {
            val preferencesFile = java.io.File(
                context.filesDir,
                "datastore/phone_monitor_settings.preferences_pb",
            )
            if (preferencesFile.exists()) preferencesFile.length() else -1L
        }.getOrDefault(-1L)
        val database = runCatching { PhoneMonitorDatabase.get(context) }.getOrNull()
        val samples = runCatching { database?.dao()?.countBatterySamples() }.getOrNull()
        val sessions = runCatching { database?.dao()?.countChargingSessions() }.getOrNull()
        val buckets = runCatching { database?.dao()?.countBatteryStatsBuckets() }.getOrNull()
        val lastSample = runCatching { database?.dao()?.latestBatterySampleTimestamp() }.getOrNull()
        LocalDataSnapshot(
            databaseBytes = databaseBytes,
            preferencesBytes = preferencesBytes,
            batterySamples = samples,
            chargingSessions = sessions,
            bucketRows = buckets,
            lastSampleMillis = lastSample,
            loaded = true,
        )
    }

private suspend fun loadLocalIncidents(context: Context): List<LocalIncident> =
    withContext(Dispatchers.IO) {
        val incidents = mutableListOf<LocalIncident>()
        val prefs = runCatching {
            context.getSharedPreferences(MainActivity.LOCAL_CRASH_PREFS, Context.MODE_PRIVATE)
        }.getOrNull()
        runCatching {
            val raw = prefs?.getString(MainActivity.LOCAL_CRASH_KEY, null)
                ?: return@runCatching
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                incidents += LocalIncident(
                    timestampMillis = entry.optLong("time", 0L),
                    kind = entry.optString("kind", "Crash"),
                    detail = entry.optString("detail", "Unknown failure"),
                )
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val activityManager = context.getSystemService(ActivityManager::class.java)
                activityManager?.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                    ?.forEach { info ->
                        val kind = when (info.reason) {
                            ApplicationExitInfo.REASON_ANR -> "ANR"
                            ApplicationExitInfo.REASON_CRASH -> "Crash"
                            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                            else -> null
                        } ?: return@forEach
                        incidents += LocalIncident(
                            timestampMillis = info.timestamp,
                            kind = kind,
                            detail = info.description
                                ?.takeIf { it.isNotBlank() }
                                ?: "No system description",
                        )
                    }
            }
        }
        incidents
            .filter { it.timestampMillis > 0L }
            .distinctBy { it.timestampMillis to it.kind }
            .sortedByDescending { it.timestampMillis }
            .take(MainActivity.MAX_LOCAL_CRASHES)
    }

private fun storageReasonLabel(reason: CandidateReason): String =
    reason.name.lowercase(Locale.US).replace('_', ' ').replaceFirstChar { it.uppercase(Locale.US) }

private fun storageFilterPresetLabel(preset: StorageFilterPreset): String {
    val category = preset.reason?.let(::storageReasonLabel) ?: "All categories"
    val review = preset.preset?.label ?: "No review preset"
    return "$category · $review"
}

private fun quietExceptionLabel(key: String): String = when (key) {
    QuietHoursException.TEMPERATURE -> "Temperature"
    QuietHoursException.BATTERY_ALERTS -> "Battery alerts"
    QuietHoursException.MONITOR -> "Monitor stopped"
    QuietHoursException.AUDIT -> "Audit findings"
    else -> key
}

private fun formatTimestamp(millis: Long): String = runCatching {
    TimeFormatPreferences.formatShortDateTime(millis)
}.getOrDefault("Unknown time")

private fun formatClock(millis: Long): String = runCatching {
    TimeFormatPreferences.formatClock(millis)
}.getOrDefault("later")

private fun formatAgeAgo(ageMillis: Long): String =
    if (ageMillis < 60_000L) "just now" else "${formatAge(ageMillis)} ago"

private fun formatAge(ageMillis: Long): String {
    val minutes = ageMillis / 60_000L
    return when {
        ageMillis < 60_000L -> "just now"
        minutes < 60L -> "$minutes min"
        else -> "${minutes / 60L} h ${minutes % 60L} min"
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kilobytes = bytes / 1024.0
    if (kilobytes < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kilobytes)
    val megabytes = kilobytes / 1024.0
    if (megabytes < 1024.0) return String.format(Locale.getDefault(), "%.1f MB", megabytes)
    return String.format(Locale.getDefault(), "%.2f GB", megabytes / 1024.0)
}
