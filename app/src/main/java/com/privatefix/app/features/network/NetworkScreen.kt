package com.privatefix.app.features.network

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.data.models.AppNetworkUsageEntry
import com.privatefix.app.data.models.AppNetworkUsageReport
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.NetworkSnapshot
import com.privatefix.app.data.models.ResourceDataState
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.components.ActionButton
import com.privatefix.app.ui.components.ActionButtonStyle
import com.privatefix.app.ui.components.CompactStatus
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.ConsoleErrorState
import com.privatefix.app.ui.components.ConsoleLoadingState
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.label
import com.privatefix.app.ui.components.statusIndicatorColor
import com.privatefix.app.ui.theme.Spacing

@Composable
fun NetworkScreen(
    network: NetworkSnapshot?,
    checks: List<DiagnosticCheck>,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val networkChecks = checks.filter { it.category == CheckCategory.NETWORK }
    val status = networkStatus(network, networkChecks)
    val accent = statusIndicatorColor(status)

    val usageViewModel: NetworkUsageViewModel = viewModel()
    val usageState by usageViewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageViewModel.onResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        item {
            ScreenHeader(
                kicker = "CONNECTIVITY",
                title = "Network",
                subtitle = "ConnectivityManager facts. No packet capture, VPN permission or INTERNET permission.",
            )
        }

        if (network == null) {
            item {
                ConsolePanel(accent = MaterialTheme.colorScheme.outline) {
                    PanelHeader(kicker = "LINK", title = "Connection posture")
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        text = "No network snapshot yet.",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    NoteText("Run the full audit to read the link state. Missing values are unavailable, never guessed.")
                }
            }
        } else {
            item { LinkPosturePanel(network = network, status = status, accent = accent) }

            item {
                ConsolePanel {
                    PanelHeader(kicker = "CONNECTION", title = "Link detail")
                    Spacer(Modifier.height(Spacing.sm))
                    DetailRow(label = "Interface", value = network.interfaceName ?: "Not reported")
                    ConsoleDivider()
                    DetailRow(
                        label = "Transports",
                        value = network.transports.joinToString().ifBlank { "None" },
                        supporting = "${network.transports.size} active transport${if (network.transports.size == 1) "" else "s"}",
                    )
                    ConsoleDivider()
                    DetailRow(label = "Connected", value = network.connected.yesNo())
                    ConsoleDivider()
                    DetailRow(
                        label = "Validation",
                        value = network.validated.yesNo(),
                        supporting = "Captive-portal and internet check",
                    )
                }
            }

            item {
                ConsolePanel {
                    PanelHeader(kicker = "RESOLVER", title = "DNS and proxy")
                    Spacer(Modifier.height(Spacing.sm))
                    DetailRow(
                        label = "DNS servers",
                        value = network.dnsServers.joinToString().ifBlank { "Not reported" },
                        supporting = if (network.dnsServers.isEmpty()) "No resolver returned by the platform" else null,
                    )
                    ConsoleDivider()
                    DetailRow(
                        label = "Private DNS",
                        value = network.privateDnsHost
                            ?: network.privateDnsActive?.let { if (it) "Enabled" else "Disabled" }
                            ?: "Not reported",
                        supporting = privateDnsSupporting(network),
                    )
                    ConsoleDivider()
                    DetailRow(label = "HTTP proxy", value = network.proxy ?: "Not reported")
                    NoteText(
                        "Wi-Fi SSID needs location permission and is not read. Per-app traffic " +
                            "comes from NetworkStatsManager only when App Insights is enabled " +
                            "and Usage Access is granted; there is no packet capture or VPN.",
                    )
                }
            }
        }

        item {
            PerAppTrafficPanel(
                state = usageState,
                onRefresh = usageViewModel::refresh,
                onOpenUsageAccessSettings = usageViewModel::openUsageAccessSettings,
            )
        }

        if (networkChecks.isNotEmpty()) {
            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "EVIDENCE",
                        title = "Network checks",
                        trailing = {
                            Text(
                                text = "${networkChecks.size}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    networkChecks.forEachIndexed { index, check ->
                        if (index > 0) {
                            Spacer(Modifier.height(Spacing.sm))
                            ConsoleDivider()
                            Spacer(Modifier.height(Spacing.sm))
                        }
                        NetworkEvidenceRow(check = check)
                    }
                    Spacer(Modifier.height(Spacing.md))
                    NoteText(
                        "Rows show platform data and verifiable app facts; ADB checks are labelled, not emulated.",
                    )
                }
            }
        } else {
            item {
                ConsolePanel {
                    PanelHeader(kicker = "EVIDENCE", title = "Network checks")
                    NoteText("No checks have run yet. Run the audit to populate evidence rows.")
                }
            }
        }

        item {
            Button(
                onClick = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Refresh audit")
            }
        }
    }
}

@Composable
private fun LinkPosturePanel(
    network: NetworkSnapshot,
    status: DiagnosticStatus,
    accent: Color,
) {
    ConsolePanel(accent = accent) {
        PanelHeader(
            kicker = "LINK",
            title = "Connection posture",
            trailing = { CompactStatus(status = status) },
        )
        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = if (network.connected) "ONLINE" else "OFFLINE",
                style = MaterialTheme.typography.headlineMedium,
                color = accent,
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = network.interfaceName ?: "interface not reported",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Spacing.xs),
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        if (network.transports.isEmpty()) {
            Text(
                text = "No active transport reported",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                network.transports.forEach { transport ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = transport.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Spacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            MetricCell(
                label = "Validated",
                value = network.validated.yesNo(),
                supporting = "Captive portal check",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "Metered",
                value = network.metered.yesNo(),
                supporting = "Billing classification",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(Spacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            MetricCell(
                label = "VPN",
                value = if (network.vpnActive) "Active" else "Inactive",
                supporting = "Active network only",
                valueColor = if (network.vpnActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "Transports",
                value = network.transports.size.toString(),
                unit = if (network.transports.size == 1) "link" else "links",
                supporting = network.transports.joinToString().ifBlank { "None" },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NetworkEvidenceRow(check: DiagnosticCheck) {
    val statusColor = checkStatusColor(check.status)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 5.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = check.name,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        text = check.status.label().uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                    )
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "EVIDENCE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = check.evidence,
                    style = MaterialTheme.typography.bodySmall,
                )
                check.expected?.let { expected ->
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = "Expected · $expected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(Spacing.xs))
                Row {
                    Text(
                        text = "LIMITATION · ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = check.availability.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                check.recommendation?.let { recommendation ->
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = recommendation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PerAppTrafficPanel(
    state: NetworkUsageUiState,
    onRefresh: () -> Unit,
    onOpenUsageAccessSettings: () -> Boolean,
) {
    ConsolePanel {
        PanelHeader(
            kicker = "NETWORK STATS · APP INSIGHTS",
            title = "Per-app traffic",
            trailing = {
                Text(
                    text = when {
                        !state.enabled -> "OFF"
                        !state.usageAccessGranted -> "NO ACCESS"
                        else -> "${state.report?.windowDays ?: NetworkUsageViewModel.NETWORK_WINDOW_DAYS} d"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))

        when {
            !state.enabled -> {
                NoteText(
                    "Per-app traffic is off. It belongs to App Insights and starts only when " +
                        "you enable App Insights in Applications and grant Usage Access. The " +
                        "connectivity panels above do not need it.",
                )
            }

            !state.usageAccessGranted -> {
                ConsoleEmptyState(
                    title = "Usage Access not granted",
                    message = "Network statistics for other apps need the optional Usage " +
                        "Access special access. Nothing is read until the system grant exists.",
                    actionLabel = "Open Usage Access settings",
                    onAction = { onOpenUsageAccessSettings() },
                )
            }

            state.loading -> ConsoleLoadingState("Reading per-app network counters…")

            state.error != null -> ConsoleErrorState(
                message = state.error ?: "Per-app traffic could not be read.",
                onRetry = onRefresh,
            )

            state.report != null -> {
                val report = state.report
                if (report != null) {
                    PerAppTrafficReport(report = report, onRefresh = onRefresh)
                }
            }

            else -> {
                NoteText("No per-app traffic read has completed yet.")
                Spacer(Modifier.height(Spacing.sm))
                ActionButton(label = "Read per-app traffic", onClick = onRefresh)
            }
        }
    }
}

@Composable
private fun PerAppTrafficReport(report: AppNetworkUsageReport, onRefresh: () -> Unit) {
    val entries = report.entries
    val wifiKnown = entries.count { it.wifiBytes != null }
    val mobileKnown = entries.count { it.mobileBytes != null }
    val wifiTotal = entries.sumOf { it.wifiBytes ?: 0L }
    val mobileTotal = entries.sumOf { it.mobileBytes ?: 0L }

    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        MetricCell(
            label = "Wi-Fi",
            value = if (wifiKnown == 0) "Not available" else formatBytes(wifiTotal),
            supporting = "$wifiKnown UIDs known",
            modifier = Modifier.weight(1f),
        )
        MetricCell(
            label = "Mobile",
            value = if (mobileKnown == 0) "Not available" else formatBytes(mobileTotal),
            supporting = "$mobileKnown UIDs known",
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(Spacing.sm))

    val withTraffic = entries
        .filter { (it.wifiBytes ?: 0L) > 0L || (it.mobileBytes ?: 0L) > 0L }
        .sortedWith(
            compareByDescending<AppNetworkUsageEntry> {
                (it.wifiBytes ?: 0L) + (it.mobileBytes ?: 0L)
            }.thenBy { it.label.lowercase() },
        )

    if (withTraffic.isEmpty()) {
        ConsoleEmptyState(
            title = "No traffic recorded",
            message = "The platform reported no per-app buckets for the last " +
                "${report.windowDays} days. Zero here means the counters were read and " +
                "empty; unavailable counters are shown separately.",
        )
    } else {
        withTraffic.take(TOP_TRAFFIC_ROWS).forEach { entry ->
            PerAppTrafficRow(entry = entry)
            ConsoleDivider()
        }
        if (withTraffic.size > TOP_TRAFFIC_ROWS) {
            NoteText(
                "Showing the top $TOP_TRAFFIC_ROWS of ${withTraffic.size} UIDs with traffic.",
            )
        }
    }

    if (report.warnings.isNotEmpty()) {
        NoteText(report.warnings.take(3).joinToString(" "))
    }
    Spacer(Modifier.height(Spacing.sm))
    ActionButton(label = "Refresh per-app traffic", onClick = onRefresh)
    NoteText(
        "Counters are NetworkStatsManager buckets for the Linux UID, so packages that " +
            "share a UID are merged. Missing Wi-Fi or mobile counters are never shown as " +
            "zero. No packet capture, VPN permission or INTERNET permission is used.",
    )
}

@Composable
private fun PerAppTrafficRow(entry: AppNetworkUsageEntry) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = entry.label,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = entry.totalBytes?.let(::formatBytes) ?: "—",
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Text(
            text = if (entry.isSharedUid) {
                "UID ${entry.uid} · ${entry.packageNames.size} shared packages"
            } else {
                entry.primaryPackageName
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Wi-Fi ${networkByteLabel(entry.wifiBytes)} · " +
                "Mobile ${networkByteLabel(entry.mobileBytes)}",
            style = MaterialTheme.typography.bodySmall,
        )
        val stateNote = when (entry.state) {
            ResourceDataState.AVAILABLE -> null
            ResourceDataState.PARTIAL -> "Only one transport was available."
            ResourceDataState.PERMISSION_REQUIRED -> "Usage Access is required."
            ResourceDataState.NOT_SUPPORTED -> "Not supported on this Android version."
            ResourceDataState.ERROR -> "Network counters could not be read."
        }
        (entry.note ?: stateNote)?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun networkByteLabel(bytes: Long?): String =
    bytes?.let(::formatBytes) ?: "not available"

private const val TOP_TRAFFIC_ROWS = 8

private fun Boolean?.yesNo(): String = when (this) {
    true -> "Yes"
    false -> "No"
    null -> "Not reported"
}

private fun privateDnsSupporting(network: NetworkSnapshot): String? = when {
    network.privateDnsHost != null -> "Strict mode hostname configured"
    network.privateDnsActive == true -> "Private DNS active"
    network.privateDnsActive == false -> "Private DNS off"
    else -> null
}

private fun networkStatus(
    network: NetworkSnapshot?,
    checks: List<DiagnosticCheck>,
): DiagnosticStatus {
    checks.firstOrNull { it.status == CheckStatus.CRITICAL }?.let { return DiagnosticStatus.CRITICAL }
    if (network == null) return DiagnosticStatus.NOT_AVAILABLE
    if (!network.connected) return DiagnosticStatus.WARNING
    if (network.validated == false) return DiagnosticStatus.WARNING
    if (checks.any { it.status == CheckStatus.WARNING }) return DiagnosticStatus.WARNING
    if (network.validated == null) return DiagnosticStatus.NOT_AVAILABLE
    return DiagnosticStatus.NORMAL
}
