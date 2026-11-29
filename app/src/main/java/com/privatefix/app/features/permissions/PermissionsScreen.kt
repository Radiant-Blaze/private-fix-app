package com.privatefix.app.features.permissions

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatefix.app.core.notifications.BatteryNotificationService
import com.privatefix.app.core.usage.UsageAccess
import com.privatefix.app.core.usage.UsageAccessState
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.theme.Spacing

@Composable
fun PermissionsScreen(
    notificationsGranted: Boolean,
    batteryOptimizationIgnored: Boolean,
    storageFolderSelected: Boolean,
    allFilesGranted: Boolean,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenStorage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationsEnabled by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    var allFilesNow by remember { mutableStateOf(allFilesGranted) }
    var usageAccessState by remember { mutableStateOf(UsageAccess.state(context)) }
    var showBatteryRationale by remember { mutableStateOf(false) }
    var showAllFilesRationale by remember { mutableStateOf(false) }
    val monitorSettings = remember { SettingsRepository(context) }
    val heartbeat by monitorSettings.monitorHeartbeatMillis.collectAsStateWithLifecycle(0L)
    val stopReason by monitorSettings.monitorStopReason.collectAsStateWithLifecycle(null)
    val monitorAge = System.currentTimeMillis() - heartbeat
    val monitorRunning = heartbeat > 0L && monitorAge < 2L * 60L * 1000L

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled =
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
                allFilesNow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    Environment.isExternalStorageManager()
                usageAccessState = UsageAccess.state(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openAppDetails() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        }
    }

    fun openAllFilesSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        if (runCatching { context.startActivity(intent) }.isFailure) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        item {
            ScreenHeader(
                title = "Permission center",
                subtitle = "Every access the app can use, why, and where Android controls it. Nothing is granted silently.",
            )
        }

        item {
            PermissionGroup(title = "Requested access") {
                PermissionRow(
                    title = "Notifications",
                    risk = "Low · optional local alerts",
                    status = when {
                        !notificationsEnabled -> "Blocked in Android"
                        notificationsGranted -> "Granted"
                        else -> "Not granted"
                    },
                    purpose = "Optional audit, charging and temperature alerts. Nothing is sent remotely.",
                    actionHint = when {
                        !notificationsEnabled -> "Open Android notification settings"
                        !notificationsGranted -> "Grant notification permission"
                        else -> "Open Android notification settings"
                    },
                    statusIsWarning = !notificationsEnabled,
                    onClick = {
                        if (!notificationsGranted && notificationsEnabled) {
                            onRequestNotifications()
                        } else {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    },
                                )
                            }
                        }
                    },
                )
                PermissionDivider()
                PermissionRow(
                    title = "Usage access (App Insights)",
                    risk = "Medium · optional on-device app statistics",
                    status = when (usageAccessState) {
                        UsageAccessState.GRANTED -> "Granted (optional)"
                        UsageAccessState.DENIED -> "Denied in Android"
                        UsageAccessState.NOT_SET -> "Not granted (optional)"
                        UsageAccessState.UNKNOWN -> "Not readable"
                    },
                    purpose = "Optional App Insights: per-app storage, Wi-Fi/mobile byte counters, " +
                        "last used and standby bucket for launcher-visible apps. Read-only; no " +
                        "cache clearing or packet capture.",
                    actionHint = "Open Android Usage Access settings",
                    onClick = { UsageAccess.openSettings(context) },
                )
                PermissionDivider()
                PermissionRow(
                    title = "Battery optimization",
                    risk = "Low · optional Doze exemption",
                    status = if (batteryOptimizationIgnored) "Unrestricted" else "Managed by Android",
                    purpose = "Optional Doze exemption for the foreground monitor. Android controls this; the app cannot grant it.",
                    actionHint = if (batteryOptimizationIgnored) {
                        "Open Android battery settings"
                    } else {
                        "Explain and open Android battery settings"
                    },
                    onClick = {
                        if (batteryOptimizationIgnored) {
                            onOpenBatterySettings()
                        } else {
                            showBatteryRationale = true
                        }
                    },
                )
                PermissionDivider()
                PermissionRow(
                    title = "Storage folder (SAF)",
                    risk = "Medium · access limited to the chosen folder",
                    status = if (storageFolderSelected) "Selected" else "Not selected",
                    purpose = "Scoped read/write for Storage Care. You choose the folder; no broad access is implied.",
                    actionHint = "Open Storage Care",
                    onClick = onOpenStorage,
                )
                PermissionDivider()
                PermissionRow(
                    title = "All-files access",
                    risk = "High · broad shared-storage access",
                    status = if (allFilesNow) "Enabled (optional)" else "Off (optional)",
                    purpose = "Optional whole-volume scans. Android/data and Android/obb stay blocked.",
                    actionHint = when {
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> "Requires Android 11 or newer"
                        allFilesNow -> "Open Android all-files access settings"
                        else -> "Explain and open Android all-files access settings"
                    },
                    statusIsWarning = allFilesNow,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            if (allFilesNow) {
                                openAllFilesSettings()
                            } else {
                                showAllFilesRationale = true
                            }
                        }
                    },
                )
                Text(
                    text = "Risk labels describe capability, not intent. Runtime grants can be revoked in Android " +
                        "settings; this screen re-reads state when you return.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
                )
            }
        }

        item {
            PermissionGroup(title = "Foreground monitor") {
                ListItem(
                    headlineContent = {
                        Text(
                            text = when {
                                monitorRunning -> "Running"
                                stopReason != null -> "Stopped"
                                else -> "Not running"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = when {
                                monitorRunning -> "Heartbeat ${monitorAge / 1000}s ago; written locally every 60s."
                                stopReason != null -> "Last stop reason: $stopReason"
                                else -> "The optional battery pill is off."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                Text(
                    text = "Detects OEM kills and foreground-service timeouts; the heartbeat never leaves the device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                )
                if (!monitorRunning) {
                    PermissionDivider()
                    NavRow(
                        title = if (notificationsGranted) "Restart monitor" else "Grant notifications",
                        description = if (notificationsGranted) {
                            "Start the ongoing battery pill again."
                        } else {
                            "Notification permission is required before the monitor can start."
                        },
                        onClick = {
                            if (notificationsGranted) {
                                BatteryNotificationService.start(context)
                            } else {
                                onRequestNotifications()
                            }
                        },
                    )
                }
                Text(
                    text = "Realme / ColorOS note: if the ongoing notification stops updating " +
                        "when the app is in the background, open Settings → Battery → App " +
                        "battery management → Phone Monitor and allow auto-launch, foreground " +
                        "activity and background activity. If App Quick Freeze is enabled for " +
                        "this app, disable it there. Android gives an app no API to override " +
                        "an OEM package freeze.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                )
            }
        }

        item {
            PermissionGroup(title = "Foreground service") {
                Text(
                    text = "The optional battery pill uses FOREGROUND_SERVICE_SPECIAL_USE, subtype " +
                        "“Persistent on-device battery status monitor”. Android shows the required " +
                        "ongoing notification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
                )
                PermissionDivider()
                NavRow(
                    title = "Open app permissions",
                    description = "Android's app info screen lists every permission and grant.",
                    onClick = ::openAppDetails,
                )
            }
        }

        item {
            PermissionGroup(title = "Never requested") {
                Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
                    listOf(
                        "Internet",
                        "Accessibility services",
                        "Device administrator",
                        "VPN service",
                        "Display over other apps",
                        "Exact alarms",
                        "Location",
                        "Contacts / SMS / call log",
                    ).forEach { line ->
                        Text(
                            text = "• $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        text = "Declared permissions: ACCESS_NETWORK_STATE, FOREGROUND_SERVICE, " +
                            "FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, POST_PROMOTED_NOTIFICATIONS. " +
                            "PACKAGE_USAGE_STATS and MANAGE_EXTERNAL_STORAGE are optional special access " +
                            "granted only from Android settings.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // Explanation appears here, immediately before Android's own screen, and only
    // when the access is not already granted. Dismissing leaves state unchanged.
    if (showBatteryRationale) {
        PermissionRationaleDialog(
            rationale = PermissionPromptPolicy.rationale(AccessNeed.BATTERY_OPTIMIZATION),
            onConfirm = {
                showBatteryRationale = false
                onOpenBatterySettings()
            },
            onDismiss = { showBatteryRationale = false },
        )
    }
    if (showAllFilesRationale) {
        PermissionRationaleDialog(
            rationale = PermissionPromptPolicy.allFilesRationale,
            onConfirm = {
                showAllFilesRationale = false
                openAllFilesSettings()
            },
            onDismiss = { showAllFilesRationale = false },
        )
    }
}

@Composable
private fun PermissionGroup(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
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
private fun PermissionRow(
    title: String,
    risk: String,
    status: String,
    purpose: String,
    actionHint: String,
    onClick: () -> Unit,
    statusIsWarning: Boolean = false,
) {
    ListItem(
        headlineContent = {
            Row {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (statusIsWarning) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.padding(start = Spacing.sm),
                )
            }
        },
        supportingContent = {
            Column {
                Text(
                    text = purpose,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Risk · $risk",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClickLabel = actionHint, onClick = onClick),
    )
}

@Composable
private fun NavRow(
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = { Text(description, style = MaterialTheme.typography.bodySmall) },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClickLabel = title, onClick = onClick),
    )
}

@Composable
private fun PermissionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = Spacing.lg),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
