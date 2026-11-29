package com.privatefix.app.features.apps

import android.app.Activity
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.core.utils.formatDuration
import com.privatefix.app.data.models.AppResourceSnapshot
import com.privatefix.app.data.models.ResourceDataState
import com.privatefix.app.domain.appinsights.AppInsightsFilter
import com.privatefix.app.domain.appinsights.AppInsightsPolicy
import com.privatefix.app.domain.appinsights.AppInsightsSort
import com.privatefix.app.domain.appinsights.AppUnusedWindowSummary
import com.privatefix.app.ui.components.ActionButton
import com.privatefix.app.ui.components.ActionButtonStyle
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.ConsoleErrorState
import com.privatefix.app.ui.components.ConsoleLoadingState
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.SectionLabel
import com.privatefix.app.ui.theme.Spacing

private const val INITIAL_ROWS = 20

/**
 * Opt-in App Insights panel. The gate is deliberately explicit: nothing is read
 * until the local opt-in and system Usage Access are both present. All controls
 * open platform UI; this panel never clears cache or uninstalls anything itself.
 */
@Composable
fun AppInsightsSection(
    state: AppInsightsUiState,
    onEnable: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpenUsageAccessSettings: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    ConsolePanel(modifier = modifier) {
        PanelHeader(
            kicker = "APP INSIGHTS · ON DEVICE",
            title = "Per-app resource use",
            trailing = {
                Text(
                    text = if (state.enabled) "ENABLED" else "OFF",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))

        if (!state.enabled) {
            NoteText(
                "App Insights is optional and off by default. When enabled, it reads " +
                    "installed-app storage, Wi-Fi/mobile byte counters and last-used times " +
                    "from Android on this device. Nothing is uploaded, no packet capture is " +
                    "used, and no app is removed or cleared automatically.",
            )
            Spacer(Modifier.height(Spacing.md))
            ActionButton(
                label = "Enable App Insights",
                onClick = { onEnable(true) },
                style = ActionButtonStyle.Primary,
            )
            return@ConsolePanel
        }

        if (!state.usageAccessGranted) {
            NoteText(
                "Usage Access is not granted. Android lets this app show how to grant it, " +
                    "but the system screen owns the switch.",
            )
            Spacer(Modifier.height(Spacing.sm))
            ConsoleEmptyState(
                title = "Usage Access not granted",
                message = "No storage, traffic or usage statistics can be read without this " +
                    "special access. Enable App Insights stays on; collection begins only " +
                    "after the grant.",
                actionLabel = "Open Usage Access settings",
                onAction = { onOpenUsageAccessSettings() },
            )
            Spacer(Modifier.height(Spacing.sm))
            ActionButton(
                label = "Turn off App Insights",
                onClick = { onEnable(false) },
                style = ActionButtonStyle.Text,
            )
            return@ConsolePanel
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell(
                label = "Usage Access",
                value = "GRANTED",
                supporting = "System App Ops switch",
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "Window",
                value = "${state.report?.windowDays ?: AppInsightsViewModel.QUERY_WINDOW_DAYS} d",
                supporting = "Traffic and foreground query",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ActionButton(
                label = "Manage access",
                onClick = { onOpenUsageAccessSettings() },
                style = ActionButtonStyle.Outlined,
            )
            ActionButton(
                label = "Turn off",
                onClick = { onEnable(false) },
                style = ActionButtonStyle.Text,
            )
        }
        Text(
            text = "Grant or revoke Usage Access in the system screen; this app cannot change it.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            state.loading -> {
                Spacer(Modifier.height(Spacing.md))
                ConsoleLoadingState("Reading on-device resource data…")
            }

            state.error != null -> {
                Spacer(Modifier.height(Spacing.md))
                ConsoleErrorState(
                    message = state.error ?: "App resource data could not be read.",
                    onRetry = onRefresh,
                )
            }

            state.report != null -> {
                val report = state.report ?: return@ConsolePanel
                if (report.warnings.isNotEmpty()) {
                    NoteText(report.warnings.joinToString(" "))
                }
                if (report.partial) {
                    NoteText(
                        "Partial results: unavailable fields stay blank and are never " +
                            "displayed as zero.",
                    )
                }
                Spacer(Modifier.height(Spacing.md))
                AppInsightsBody(
                    snapshots = report.units,
                    nowMillis = report.generatedAtMillis,
                    onRefresh = onRefresh,
                )
            }

            else -> {
                Spacer(Modifier.height(Spacing.md))
                NoteText("No resource read has completed yet.")
                Spacer(Modifier.height(Spacing.sm))
                ActionButton(label = "Read resource data", onClick = onRefresh)
            }
        }
    }
}

@Composable
private fun AppInsightsBody(
    snapshots: List<AppResourceSnapshot>,
    nowMillis: Long,
    onRefresh: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(AppInsightsFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(AppInsightsSort.CACHE) }
    var showAll by rememberSaveable(filter, sort) { mutableStateOf(false) }
    var expandedUid by rememberSaveable { mutableStateOf<Int?>(null) }

    val summaries = remember(snapshots, nowMillis) {
        AppInsightsPolicy.summarizeUnused(snapshots, nowMillis)
    }
    val filterCounts = remember(snapshots, nowMillis) {
        AppInsightsFilter.entries.associateWith { option ->
            AppInsightsPolicy.filter(snapshots, option, nowMillis).size
        }
    }
    val filtered = remember(snapshots, filter, sort, nowMillis) {
        AppInsightsPolicy.sort(
            AppInsightsPolicy.filter(snapshots, filter, nowMillis),
            sort,
        )
    }
    val visible = if (showAll) filtered else filtered.take(INITIAL_ROWS)

    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        MetricCell(
            label = "Known cache",
            value = formatBytes(AppInsightsPolicy.knownCacheBytes(snapshots)),
            supporting = "${AppInsightsPolicy.unknownCacheCount(snapshots)} unknown",
            modifier = Modifier.weight(1f),
        )
        MetricCell(
            label = "Known data",
            value = formatBytes(AppInsightsPolicy.knownDataBytes(snapshots)),
            supporting = "${snapshots.size} UID groups",
            modifier = Modifier.weight(1f),
        )
        MetricCell(
            label = "Usage unknown",
            value = AppInsightsPolicy.unknownUsageCount(snapshots).toString(),
            supporting = "not guessed",
            modifier = Modifier.weight(1f),
        )
    }

    Spacer(Modifier.height(Spacing.sm))
    summaries.forEach { summary ->
        Text(
            text = unusedSummaryLine(summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(Spacing.sm))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items(AppInsightsFilter.entries) { option ->
            FilterChip(
                selected = filter == option,
                onClick = { filter = option },
                label = { Text("${option.label} · ${filterCounts[option] ?: 0}") },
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
        items(AppInsightsSort.entries) { option ->
            FilterChip(
                selected = sort == option,
                onClick = { sort = option },
                label = { Text(option.label) },
            )
        }
    }

    Spacer(Modifier.height(Spacing.xs))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "${filtered.size} of ${snapshots.size} UID groups",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        ActionButton(
            label = "Refresh",
            onClick = onRefresh,
            style = ActionButtonStyle.Text,
        )
    }

    Spacer(Modifier.height(Spacing.sm))
    if (filtered.isEmpty()) {
        ConsoleEmptyState(
            title = "No matching apps",
            message = if (snapshots.isEmpty()) {
                "No launcher-visible packages were returned. Android only exposes apps " +
                    "matched by the launcher query; the app does not request package-wide access."
            } else {
                "Change the filter. Rows without a last-used timestamp are never counted " +
                    "as unused."
            },
        )
    } else {
        ConsoleDivider()
        visible.forEach { snapshot ->
            AppResourceRow(
                snapshot = snapshot,
                windowDays = AppInsightsViewModel.QUERY_WINDOW_DAYS,
                expanded = expandedUid == snapshot.uid,
                onToggle = {
                    expandedUid = if (expandedUid == snapshot.uid) null else snapshot.uid
                },
            )
        }
        if (filtered.size > visible.size) {
            Spacer(Modifier.height(Spacing.sm))
            ActionButton(
                label = "Show all ${filtered.size}",
                onClick = { showAll = true },
            )
        }
    }

    NoteText(
        "Storage and traffic are Linux UID totals, so packages sharing a UID are merged " +
            "and labelled. Missing values mean the platform did not expose them, not zero. " +
            "Uninstall and battery buttons open system screens; nothing is changed here.",
    )
}

@Composable
private fun AppResourceRow(
    snapshot: AppResourceSnapshot,
    windowDays: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    val packageSummary = snapshot.packageNames.joinToString(", ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                stateDescription = if (expanded) "Expanded" else "Collapsed"
            }
            .clickable(
                onClickLabel = if (expanded) "Collapse app details" else "Expand app details",
                onClick = onToggle,
            )
            .padding(vertical = Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = snapshot.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (snapshot.isSharedUid) {
                        "UID ${snapshot.uid} · shared by ${snapshot.packageNames.size} packages"
                    } else {
                        snapshot.primaryPackageName
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(lastUsedLabel(snapshot))
                        append(" · ")
                        append(standbyLabel(snapshot.usage.standbyBucket))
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
                    text = byteLabel(snapshot.storage.cacheBytes),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (snapshot.storage.cacheBytes == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = "cache",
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

        if (expanded) {
            Spacer(Modifier.height(Spacing.sm))
            ConsoleDivider()
            Column(Modifier.padding(top = Spacing.sm)) {
                DetailRow(
                    label = "Packages",
                    value = packageSummary,
                    supporting = if (snapshot.isSharedUid) {
                        "Storage and traffic are totals for UID ${snapshot.uid}"
                    } else {
                        null
                    },
                )
                ConsoleDivider()
                DetailRow(label = "App size", value = byteLabel(snapshot.storage.appBytes))
                DetailRow(label = "Data", value = byteLabel(snapshot.storage.dataBytes))
                DetailRow(
                    label = "Cache",
                    value = byteLabel(snapshot.storage.cacheBytes),
                    supporting = snapshot.storage.note,
                )
                DetailRow(
                    label = "External cache",
                    value = byteLabel(snapshot.storage.externalCacheBytes),
                    supporting = storageStateNote(snapshot.storage.state),
                )
                ConsoleDivider()
                DetailRow(
                    label = "Wi-Fi traffic",
                    value = byteLabel(snapshot.network.wifiBytes),
                    supporting = "Last $windowDays days · platform bucket",
                )
                DetailRow(
                    label = "Mobile traffic",
                    value = byteLabel(snapshot.network.mobileBytes),
                    supporting = networkStateNote(snapshot),
                )
                ConsoleDivider()
                DetailRow(
                    label = "Last used",
                    value = lastUsedLabel(snapshot),
                    supporting = usageStateNote(snapshot.usage.state),
                )
                DetailRow(
                    label = "Foreground",
                    value = snapshot.usage.foregroundMillis?.let(::formatDuration) ?: "Not available",
                    supporting = "Summed within the query window",
                )
                DetailRow(
                    label = "Standby bucket",
                    value = standbyLabel(snapshot.usage.standbyBucket),
                    supporting = snapshot.usage.standbyBucketPackage?.let { "Reported for $it" },
                )
                snapshot.usage.note?.let { note ->
                    NoteText(note)
                }

                SectionLabel("Controls")
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    ActionButton(
                        label = "Open app info",
                        onClick = { openAppInfo(context, snapshot.primaryPackageName) },
                        style = ActionButtonStyle.Outlined,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription =
                                    "Open Android app settings for ${snapshot.label}"
                            },
                    )
                    ActionButton(
                        label = "Uninstall via system",
                        onClick = { requestUninstall(context, snapshot.primaryPackageName) },
                        style = ActionButtonStyle.Outlined,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription =
                                    "Ask Android to uninstall ${snapshot.label}"
                            },
                    )
                    ActionButton(
                        label = "Battery settings",
                        onClick = { openBatterySettings(context, snapshot.primaryPackageName) },
                        style = ActionButtonStyle.Outlined,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription =
                                    "Open battery settings for ${snapshot.label}"
                            },
                    )
                }
                val sharedUidNote = if (snapshot.isSharedUid) {
                    " Actions target ${snapshot.primaryPackageName}."
                } else {
                    ""
                }
                NoteText(
                    "Uninstall opens the system confirmation. This app does not remove " +
                        "packages, clear caches or change app state automatically." +
                        sharedUidNote,
                )
            }
        }
    }
    ConsoleDivider()
}

private fun unusedSummaryLine(summary: AppUnusedWindowSummary): String = buildString {
    append("Unused ${summary.window.label}: ${summary.appCount} apps")
    append(" · ${formatBytes(summary.knownCacheBytes)} known cache")
    if (summary.cacheUnknownCount > 0) {
        append(" · ${summary.cacheUnknownCount} cache unknown")
    }
}

private fun byteLabel(bytes: Long?): String = bytes?.let(::formatBytes) ?: "Not available"

private fun lastUsedLabel(snapshot: AppResourceSnapshot): String {
    val lastUsed = snapshot.usage.lastUsedMillis
        ?: return "Last used not recorded"
    return "Last used ${formatDateTime(lastUsed)}"
}

private fun standbyLabel(bucket: Int?): String = when (bucket) {
    // UsageStatsManager does not expose EXEMPTED in compileSdk 37; its value is stable.
    5 -> "Exempted"
    UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "Active"
    UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "Working set"
    UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "Frequent"
    UsageStatsManager.STANDBY_BUCKET_RARE -> "Rare"
    UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> "Restricted"
    else -> "Standby not reported"
}

private fun storageStateNote(state: ResourceDataState): String? = when (state) {
    ResourceDataState.AVAILABLE -> null
    ResourceDataState.PARTIAL -> "Partially read; missing fields stay blank"
    ResourceDataState.PERMISSION_REQUIRED -> "Usage Access is required"
    ResourceDataState.NOT_SUPPORTED -> "Not supported on this Android version"
    ResourceDataState.ERROR -> "Storage statistics could not be read"
}

private fun networkStateNote(snapshot: AppResourceSnapshot): String? =
    snapshot.network.note ?: when (snapshot.network.state) {
        ResourceDataState.AVAILABLE -> null
        ResourceDataState.PARTIAL -> "Only one transport was available"
        ResourceDataState.PERMISSION_REQUIRED -> "Usage Access is required"
        ResourceDataState.NOT_SUPPORTED -> "Not supported on this Android version"
        ResourceDataState.ERROR -> "Network statistics could not be read"
    }

private fun usageStateNote(state: ResourceDataState): String? = when (state) {
    ResourceDataState.AVAILABLE -> null
    ResourceDataState.PARTIAL -> "Partially read"
    ResourceDataState.PERMISSION_REQUIRED -> "Usage Access is required"
    ResourceDataState.NOT_SUPPORTED -> "Not supported on this Android version"
    ResourceDataState.ERROR -> "Usage statistics could not be read"
}

private fun openAppInfo(context: Context, packageName: String) {
    if (packageName.isBlank()) return
    launch(
        context,
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        ),
    )
}

private fun requestUninstall(context: Context, packageName: String) {
    if (packageName.isBlank()) return
    launch(
        context,
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)),
    )
}

/**
 * The public SDK has no per-app battery-settings action. AOSP and several vendors
 * do handle this platform action; when it is absent the app-details screen (which
 * exposes battery usage) is the safe fallback.
 */
private fun openBatterySettings(context: Context, packageName: String) {
    if (packageName.isBlank()) return
    val batteryIntent = Intent(ACTION_APP_BATTERY_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    if (launch(context, batteryIntent)) return
    openAppInfo(context, packageName)
}

private const val ACTION_APP_BATTERY_SETTINGS = "android.settings.APP_BATTERY_SETTINGS"

private fun launch(context: Context, intent: Intent): Boolean {
    if (context !is Activity) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { context.startActivity(intent) }.isSuccess
}
