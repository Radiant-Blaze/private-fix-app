package com.privatefix.app.features.apps

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatefix.app.data.models.AppInventoryItem
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.HealthSegment
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.components.SectionLabel
import com.privatefix.app.ui.components.SegmentedBar
import com.privatefix.app.ui.theme.Spacing
import com.privatefix.app.ui.WindowWidthClass
import com.privatefix.app.ui.rememberWindowWidthClass

private enum class ApplicationFilter(val label: String) {
    All("All"),
    User("User"),
    System("System"),
    SpecialAccess("Special access"),
    SensitivePermissions("Sensitive perms"),
    Debuggable("Debuggable"),
    OldTarget("Target < 29"),
    InstallerUnknown("Installer unknown"),
}

private enum class ApplicationSort(val label: String) {
    Name("Name A–Z"),
    Package("Package"),
    TargetSdk("Target SDK"),
    Sensitive("Sensitive perms"),
    Installer("Installer"),
}


@Composable
fun ApplicationsScreen(
    apps: List<AppInventoryItem>,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ApplicationFilter.All) }
    var sort by rememberSaveable { mutableStateOf(ApplicationSort.Name) }

    val appInsightsViewModel: AppInsightsViewModel = viewModel()
    val appInsightsState by appInsightsViewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                appInsightsViewModel.onResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val systemCount = remember(apps) { apps.count { it.isSystem } }
    val userCount = apps.size - systemCount
    val sensitiveCount = remember(apps) { apps.count { it.sensitivePermissions.isNotEmpty() } }
    val specialAccessCount = remember(apps) { apps.count { it.hasSpecialAccess() } }
    val debuggableCount = remember(apps) { apps.count { it.isDebuggable } }
    val oldTargetCount = remember(apps) { apps.count { it.targetSdk < 29 } }
    val installerUnknownCount = remember(apps) { apps.count { it.installer.isNullOrBlank() } }

    val filtered = remember(apps, query, filter, sort) {
        val normalized = query.trim().lowercase()
        apps.filter { app ->
            val matchesQuery = normalized.isEmpty() ||
                app.label.lowercase().contains(normalized) ||
                app.packageName.lowercase().contains(normalized) ||
                app.sensitivePermissions.any { it.lowercase().contains(normalized) }
            matchesQuery && when (filter) {
                ApplicationFilter.All -> true
                ApplicationFilter.User -> !app.isSystem
                ApplicationFilter.System -> app.isSystem
                ApplicationFilter.SpecialAccess -> app.hasSpecialAccess()
                ApplicationFilter.SensitivePermissions -> app.sensitivePermissions.isNotEmpty()
                ApplicationFilter.Debuggable -> app.isDebuggable
                ApplicationFilter.OldTarget -> app.targetSdk < 29
                ApplicationFilter.InstallerUnknown -> app.installer.isNullOrBlank()
            }
        }.sortedWith(sort.comparator())
    }

    val wide = rememberWindowWidthClass() == WindowWidthClass.Expanded
    var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedApp = apps.firstOrNull { it.packageName == selectedPackage }

    Row(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(if (wide) 0.58f else 1f)
                .fillMaxHeight(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("applications-list"),
                contentPadding = PaddingValues(
                    start = Spacing.screenHorizontal,
                    end = Spacing.screenHorizontal,
                    top = Spacing.screenTop,
                    bottom = Spacing.screenBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
        item {
            ScreenHeader(
                kicker = "PRIVACY",
                title = "Applications",
                subtitle = "Installed packages with versions, installers, signing hashes and sensitive permission requests.",
            )
        }

        item {
            AppInsightsSection(
                state = appInsightsState,
                onEnable = appInsightsViewModel::setEnabled,
                onRefresh = appInsightsViewModel::refresh,
                onOpenUsageAccessSettings = appInsightsViewModel::openUsageAccessSettings,
            )
        }

        item {
            SectionHeader(title = "Inventory", hint = "${filtered.size} shown")
        }

        item {
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(Spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricCell(
                        label = "Visible",
                        value = apps.size.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "System",
                        value = systemCount.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "preinstalled",
                    )
                    MetricCell(
                        label = "User",
                        value = userCount.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "installed",
                    )
                }
                Spacer(Modifier.height(Spacing.md))
                SegmentedBar(
                    segments = listOf(
                        HealthSegment("System", systemCount, MaterialTheme.colorScheme.secondary),
                        HealthSegment("User", userCount, MaterialTheme.colorScheme.primary),
                    ),
                )
                Spacer(Modifier.height(Spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricCell(
                        label = "Sensitive permissions",
                        value = sensitiveCount.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "packages requesting",
                        valueColor = if (sensitiveCount > 0) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    MetricCell(
                        label = "Special access",
                        value = specialAccessCount.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "accessibility · listener · overlay · admin",
                        valueColor = if (specialAccessCount > 0) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                NoteText(
                    "A request is not a grant. Old or sideloaded apps are listed for context, not declared malicious.",
                )
            }
        }

        item {
            SectionHeader(title = "Filter", hint = "Search and status")
        }

        item {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search applications") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.height(Spacing.sm))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(ApplicationFilter.entries) { option ->
                        val count = when (option) {
                            ApplicationFilter.All -> apps.size
                            ApplicationFilter.User -> userCount
                            ApplicationFilter.System -> systemCount
                            ApplicationFilter.SpecialAccess -> specialAccessCount
                            ApplicationFilter.SensitivePermissions -> sensitiveCount
                            ApplicationFilter.Debuggable -> debuggableCount
                            ApplicationFilter.OldTarget -> oldTargetCount
                            ApplicationFilter.InstallerUnknown -> installerUnknownCount
                        }
                        FilterChip(
                            selected = filter == option,
                            onClick = { filter = option },
                            label = { Text("${option.label} · $count") },
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Sort",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(ApplicationSort.entries) { option ->
                        FilterChip(
                            selected = sort == option,
                            onClick = { sort = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Sorted by ${sort.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("application-sort-summary"),
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Search matches permission names. Target < 29 filters old Android apps. " +
                        "Installer unknown ≠ sideloading. Sort order applies after filtering.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            ConsoleDivider()
        }

        item {
            SectionHeader(title = "Applications", hint = "${filtered.size} of ${apps.size}")
        }

        if (filtered.isEmpty()) {
            item {
                ConsoleEmptyState(
                    title = if (apps.isEmpty()) {
                        "No applications reported"
                    } else {
                        "No matching applications"
                    },
                    message = if (apps.isEmpty()) {
                        "The audit snapshot had no application inventory. Run a new audit to populate it."
                    } else {
                        "Change the search or widen the filter."
                    },
                )
            }
        }

                items(filtered, key = { it.packageName }) { app ->
                    ApplicationRow(
                        app = app,
                        wide = wide,
                        selected = app.packageName == selectedPackage,
                        onSelect = { selectedPackage = it },
                    )
                }
            }
        }
        if (wide) {
            Surface(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                if (selectedApp != null) {
                    ApplicationDetailsPane(
                        app = selectedApp,
                        modifier = Modifier
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(Spacing.lg),
                    )
                } else {
                    Text(
                        text = "Select an application for details.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.lg),
                    )
                }
            }
        }
    }
}

@Composable
private fun ApplicationDetailsPane(app: AppInventoryItem, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = app.label,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = app.packageName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.md))
        ApplicationDetails(app)
    }
}

@Composable
private fun ApplicationDetails(app: AppInventoryItem) {
    val context = LocalContext.current
    DetailRow(label = "Package", value = app.packageName)
    DetailRow(label = "Version", value = app.versionName ?: "Unknown")
    DetailRow(
        label = "Target SDK",
        value = app.targetSdk.toString(),
        supporting = targetSdkNote(app.targetSdk),
    )
    DetailRow(
        label = "Build",
        value = if (app.isSystem) "System app" else "User app",
        supporting = if (app.isEnabled) "Enabled" else "Disabled",
    )
    DetailRow(
        label = "Installer",
        value = app.installer ?: "Not visible",
        supporting = if (app.installer == null) {
            "No installer reported; not proof of sideloading"
        } else {
            null
        },
    )
    DetailRow(
        label = "Signing SHA-256",
        value = app.signingSha256 ?: "Not readable",
    )
    DetailRow(
        label = "Debuggable",
        value = if (app.isDebuggable) "Yes" else "No",
        supporting = "Debuggable is not automatically malicious",
    )
    DetailRow(
        label = "Backup allowed",
        value = when (app.allowsBackup) {
            true -> "Yes"
            false -> "No"
            null -> "Not readable"
        },
    )
    DetailRow(
        label = "Cleartext traffic",
        value = when (app.usesCleartextTraffic) {
            true -> "Permitted by manifest"
            false -> "Not enabled"
            null -> "Not readable"
        },
    )
    DetailRow(
        label = "Granted sensitive",
        value = "${app.grantedSensitivePermissions} of ${app.sensitivePermissions.size} requested",
        supporting = "Requested ≠ granted",
    )

    SectionLabel("Sensitive permissions")
    if (app.sensitivePermissions.isEmpty()) {
        Text(
            text = "None requested",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        app.sensitivePermissions.forEach { permission ->
            Column(Modifier.padding(vertical = 3.dp)) {
                Text(
                    text = permission,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = permissionRisk(permission),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        OutlinedButton(
            onClick = { openAppDetails(context, app.packageName) },
            modifier = Modifier
                .height(48.dp)
                .semantics {
                    contentDescription = "Open Android app settings for ${app.label}"
                },
        ) {
            Text("Open app settings")
        }
    }

    SectionLabel("Special access")
    AccessFlagRow(
        label = "Accessibility service",
        active = app.hasAccessibility,
        activeLabel = "ENABLED",
        description = "Can observe screen content and perform actions in other apps.",
        actionLabel = "Review accessibility",
        onOpen = settingsAction(context, Settings.ACTION_ACCESSIBILITY_SETTINGS),
    )
    AccessFlagRow(
        label = "Notification listener",
        active = app.hasNotificationListener,
        activeLabel = "ENABLED",
        description = "Can read notification contents, including message previews.",
        actionLabel = "Review notification access",
        onOpen = settingsAction(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    )
    AccessFlagRow(
        label = "Overlay permission",
        active = app.requestsOverlay,
        activeLabel = "REQUESTED",
        description = "Can draw over other apps. Manifest request is not a grant.",
        actionLabel = "Review overlay access",
        onOpen = overlaySettingsAction(context, app.packageName),
    )
    AccessFlagRow(
        label = "Device admin",
        active = app.isDeviceAdmin,
        activeLabel = "ACTIVE",
        description = "Can enforce device policy, lock or wipe the device.",
        actionLabel = "Open security settings",
        onOpen = settingsAction(context, Settings.ACTION_SECURITY_SETTINGS),
    )

    SectionLabel("Exported components")
    Text(
        text = "Export flags are not collected, so exported-component risk is not inferred.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ApplicationRow(
    app: AppInventoryItem,
    wide: Boolean = false,
    selected: Boolean = false,
    onSelect: (String) -> Unit = {},
) {
    var localExpanded by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val expanded = if (wide) selected else localExpanded
    val accessFlags = app.accessFlagLabels()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("application-row-${app.packageName}")
            .background(
                if (expanded) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                } else {
                    androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .semantics {
                stateDescription = if (expanded) "Expanded" else "Collapsed"
            }
            .clickable(
                onClickLabel = if (expanded) "Collapse details" else "Expand details",
            ) {
                if (wide) onSelect(app.packageName) else localExpanded = !localExpanded
            },
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!app.isEnabled) {
                            Spacer(Modifier.width(Spacing.sm))
                            Text(
                                text = "DISABLED",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = buildString {
                            append(app.versionName ?: "version unknown")
                            append(if (app.isSystem) " · system" else " · user")
                            if (app.isDebuggable) append(" · debuggable")
                            if (app.targetSdk < 29) append(" · target ${app.targetSdk}")
                            if (accessFlags.isNotEmpty()) {
                                append(" · ${accessFlags.size} access flags")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(Spacing.sm))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (app.sensitivePermissions.isEmpty()) "—" else app.sensitivePermissions.size.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (app.sensitivePermissions.isEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                    )
                    Text(
                        text = "sensitive",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (expanded) "▾" else "▸",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (expanded && !wide) {
                ConsoleDivider(Modifier.padding(horizontal = Spacing.lg))
                Column(
                    Modifier.padding(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = Spacing.md,
                    ),
                ) {
                    ApplicationDetails(app)
                }
            }
        }
        ConsoleDivider()
    }
}

@Composable
private fun AccessFlagRow(
    label: String,
    active: Boolean,
    activeLabel: String,
    description: String,
    actionLabel: String,
    onOpen: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (active) activeLabel else "NOT SET",
                style = MaterialTheme.typography.labelSmall,
                color = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (active && onOpen != null) {
            Spacer(Modifier.height(Spacing.xs))
            OutlinedButton(
                onClick = onOpen,
                modifier = Modifier
                    .height(48.dp)
                    .semantics { contentDescription = actionLabel },
            ) {
                Text(actionLabel)
            }
        }
    }
}

private fun targetSdkNote(targetSdk: Int): String = when {
    targetSdk < 29 -> "Below Android 10: no scoped storage enforcement"
    targetSdk < 31 -> "Below Android 12: some export and pending-intent protections absent"
    targetSdk < 33 -> "Below Android 13: newer media and notification rules absent"
    else -> "Targets a recent Android platform"
}

private fun permissionRisk(permission: String): String = when {
    permission.endsWith("CAMERA") -> "Can take photos and video while in use."
    permission.endsWith("RECORD_AUDIO") -> "Can capture microphone audio while in use."
    permission.contains("BACKGROUND_LOCATION") -> "Can read location in the background."
    permission.contains("ACCESS_FINE_LOCATION") -> "Can read precise location while in use."
    permission.contains("ACCESS_COARSE_LOCATION") -> "Can read approximate location while in use."
    permission.contains("CONTACTS") -> "Can read or change the contacts list."
    permission.contains("SMS") -> "Can read or send text messages."
    permission.contains("CALL_LOG") || permission.endsWith(".CALL_PHONE") ->
        "Can read call history or place calls."
    permission.contains("READ_PHONE_STATE") -> "Can read phone and SIM state."
    permission.contains("BODY_SENSORS") -> "Can read body sensors such as heart rate."
    permission == "android.permission.MANAGE_EXTERNAL_STORAGE" ->
        "Can access most shared storage files."
    permission.contains("EXTERNAL_STORAGE") -> "Can read or write shared storage files."
    permission == "android.permission.SYSTEM_ALERT_WINDOW" ->
        "Can draw over other apps and intercept taps."
    permission == "android.permission.PACKAGE_USAGE_STATS" ->
        "Can read app usage history with user-granted access."
    permission == "android.permission.QUERY_ALL_PACKAGES" -> "Can see every installed package."
    permission.contains("READ_MEDIA_IMAGES") -> "Can read image media files."
    permission.contains("READ_MEDIA_VIDEO") -> "Can read video media files."
    permission.contains("READ_MEDIA_AUDIO") -> "Can read audio media files."
    else -> "Sensitive permission; review whether it is needed."
}

private fun settingsAction(context: Context, action: String): () -> Unit = {
    runCatching { context.startActivity(Intent(action)) }
}

private fun overlaySettingsAction(context: Context, packageName: String): () -> Unit = {
    val perPackage = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:$packageName"),
    )
    if (runCatching { context.startActivity(perPackage) }.isFailure) {
        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }
}

private fun openAppDetails(context: Context, packageName: String) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            ),
        )
    }
}

private fun AppInventoryItem.hasSpecialAccess(): Boolean =
    hasAccessibility || hasNotificationListener || requestsOverlay || isDeviceAdmin

private fun ApplicationSort.comparator(): Comparator<AppInventoryItem> = when (this) {
    ApplicationSort.Name ->
        compareBy<AppInventoryItem, String>(String.CASE_INSENSITIVE_ORDER) { app -> app.label }
            .thenBy { app -> app.packageName }
    ApplicationSort.Package -> compareBy { app -> app.packageName }
    ApplicationSort.TargetSdk ->
        compareBy<AppInventoryItem> { app -> app.targetSdk }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { app -> app.label }
    ApplicationSort.Sensitive ->
        compareByDescending<AppInventoryItem> { app -> app.sensitivePermissions.size }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { app -> app.label }
    ApplicationSort.Installer ->
        compareBy<AppInventoryItem> { app -> app.installer.isNullOrBlank() }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { app -> app.label }
}

private fun AppInventoryItem.accessFlagLabels(): List<String> = buildList {
    if (hasAccessibility) add("accessibility")
    if (hasNotificationListener) add("notifications")
    if (requestsOverlay) add("overlay requested")
    if (isDeviceAdmin) add("device admin")
}
