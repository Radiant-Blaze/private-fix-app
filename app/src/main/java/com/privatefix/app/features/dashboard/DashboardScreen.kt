package com.privatefix.app.features.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.core.utils.formatPowerWatts
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.data.local.BatteryStatsBucketEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatterySample
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.models.batteryPowerWatts
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.FindingAcknowledgmentState
import com.privatefix.app.domain.diagnostics.classifyAcknowledgment
import com.privatefix.app.domain.diagnostics.isIgnoredFinding
import com.privatefix.app.domain.diagnostics.overallStatus
import com.privatefix.app.domain.toDigest
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.features.health.SystemAuditUiState
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.label
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Sizes
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.delay
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: DeviceDiagnosticsUiState,
    auditState: SystemAuditUiState,
    samples: List<BatterySample>,
    batteryStats: List<BatteryStatsBucketEntity>,
    sessions: List<ChargingSessionEntity>,
    reports: List<DiagnosticReportEntity>,
    actions: List<MaintenanceActionEntity>,
    onRunAudit: () -> Unit,
    onNavigate: (Destination) -> Unit,
    onOpenReport: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val checks = auditState.checks
    val datedDigests = remember(reports) {
        reports
            .sortedBy { it.createdAtMillis }
            .mapNotNull { report ->
                report.toDigest()
                    ?.takeIf { it.checks.isNotEmpty() }
                    ?.let { digest -> DatedDigest(report.id, report.createdAtMillis, digest) }
            }
    }
    val latestDigest = datedDigests.lastOrNull()
    val digest = latestDigest?.digest
    val latestReportId = latestDigest?.reportId
    val lastAuditMillis = auditState.lastRunMillis ?: latestDigest?.createdAtMillis
    val battery = uiState.battery ?: auditState.snapshot?.battery
    val storage = uiState.storage ?: auditState.snapshot?.storage
    val device = uiState.device ?: auditState.snapshot?.device
    val deviceMonitor = auditState.snapshot?.deviceMonitor
    val latestSample = samples.lastOrNull()

    val latestPower = latestSample?.powerWatts
        ?: batteryPowerWatts(battery?.currentMicroAmps, battery?.voltageMillivolts)
    val batteryTemperature = latestSample?.temperatureCelsius?.toDouble()
        ?: battery?.temperatureCelsius

    val context = androidx.compose.ui.platform.LocalContext.current
    val acknowledgmentRepository = remember(context) {
        SettingsRepository(context.applicationContext)
    }
    val acknowledgments by remember(acknowledgmentRepository) {
        acknowledgmentRepository.acknowledgedFindings
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val acknowledgedByCheckId = remember(acknowledgments) {
        acknowledgments.associateBy { it.checkId }
    }
    val ignoredFindings by remember(acknowledgmentRepository) {
        acknowledgmentRepository.ignoredFindings
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val ignoredByCheckId = remember(ignoredFindings) {
        ignoredFindings.associateBy { it.checkId }
    }
    val activeChecks = remember(checks, acknowledgedByCheckId, ignoredByCheckId) {
        if (checks.isEmpty()) {
            emptyList()
        } else {
            checks.filterNot { check ->
                classifyAcknowledgment(check, acknowledgedByCheckId[check.id]) ==
                    FindingAcknowledgmentState.ACKNOWLEDGED ||
                    isIgnoredFinding(check, ignoredByCheckId[check.id])
            }
        }
    }
    val acknowledgedCount = remember(checks, acknowledgedByCheckId) {
        if (checks.isEmpty()) {
            0
        } else {
            checks.count { check ->
                classifyAcknowledgment(check, acknowledgedByCheckId[check.id]) ==
                    FindingAcknowledgmentState.ACKNOWLEDGED
            }
        }
    }
    val overallCheck = remember(activeChecks) { activeChecks.overallStatus() }
    val overallStatus = when {
        checks.isNotEmpty() -> overallCheck.toDiagnosticStatus()
        digest != null -> digest.overall.toDiagnosticStatus()
        else -> uiState.overallStatus
    }
    val counts = remember(activeChecks, checks, digest) {
        when {
            checks.isNotEmpty() -> listOf(
                "Healthy" to activeChecks.count { it.status == CheckStatus.HEALTHY },
                "Info" to activeChecks.count { it.status == CheckStatus.INFORMATIONAL },
                "Warning" to activeChecks.count { it.status == CheckStatus.WARNING },
                "Critical" to activeChecks.count { it.status == CheckStatus.CRITICAL },
                "Unknown" to activeChecks.count { it.status == CheckStatus.UNKNOWN },
            )
            digest != null -> listOf(
                "Healthy" to digest.healthy,
                "Info" to digest.info,
                "Warning" to digest.warning,
                "Critical" to digest.critical,
                "Unknown" to digest.unknown,
            )
            else -> null
        }
    }
    val hasAudit = checks.isNotEmpty() || digest != null
    val allFindings: List<DashboardFinding> = remember(activeChecks, checks, digest) {
        if (checks.isNotEmpty()) {
            activeChecks.map { check ->
                DashboardFinding(
                    checkId = check.id,
                    category = check.category,
                    name = check.name,
                    status = check.status,
                    severity = check.severity,
                    evidence = check.evidence,
                    explanation = check.explanation,
                    recommendation = check.recommendation,
                    availability = check.availability,
                )
            }
        } else {
            digest?.checks.orEmpty().map { check ->
                DashboardFinding(
                    checkId = null,
                    category = check.category,
                    name = check.name,
                    status = check.status,
                    severity = check.severity,
                    evidence = check.evidence,
                    explanation = check.explanation,
                    recommendation = check.recommendation,
                    availability = check.availability,
                )
            }
        }
    }
    val inboxFindings = remember(allFindings) {
        allFindings
            .filter { it.status != CheckStatus.HEALTHY }
            .sortedWith(
                compareByDescending<DashboardFinding> { it.status == CheckStatus.CRITICAL }
                    .thenByDescending { it.status == CheckStatus.WARNING }
                    .thenByDescending { it.severity.ordinal }
                    .thenBy { it.name },
            )
    }
    val reviewFindings = inboxFindings
    // Home leads with cleanup, so the storage side of the last audit is surfaced
    // as one honest line rather than a second list of findings.
    val storageFindingCount = remember(allFindings) {
        allFindings.count { finding ->
            finding.category == CheckCategory.STORAGE && finding.status != CheckStatus.HEALTHY
        }
    }
    val warningCount = counts?.get(2)?.second ?: 0
    val criticalCount = counts?.get(3)?.second ?: 0
    val unknownCount = counts?.get(4)?.second ?: 0
    val healthyCount = counts?.get(0)?.second ?: 0
    val needsAttention = warningCount + criticalCount
    val activity = remember(sessions, reports, actions) {
        buildDashboardActivity(sessions, reports, actions)
    }

    var showReview by rememberSaveable { mutableStateOf(false) }
    var refreshRequested by remember { mutableStateOf(false) }

    if (showReview) {
        ScanRepairReviewDialog(
            findings = reviewFindings,
            lastScanMillis = lastAuditMillis,
            latestReportId = latestReportId,
            acknowledgedCount = acknowledgedCount,
            onDismiss = { showReview = false },
            onNavigate = { destination ->
                showReview = false
                onNavigate(destination)
            },
            onOpenReport = { reportId ->
                showReview = false
                onOpenReport(reportId)
            },
        )
    }

    LaunchedEffect(auditState.isRunning, uiState.isScanning) {
        if (refreshRequested && (auditState.isRunning || uiState.isScanning)) {
            refreshRequested = false
        }
    }
    LaunchedEffect(refreshRequested) {
        if (refreshRequested) {
            delay(2_000)
            refreshRequested = false
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useWideLayout = maxWidth >= 600.dp
        PullToRefreshBox(
            isRefreshing = refreshRequested || auditState.isRunning,
            onRefresh = {
                if (!auditState.isRunning) {
                    refreshRequested = true
                    onRunAudit()
                }
            },
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .align(Alignment.TopCenter),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home-list"),
                contentPadding = PaddingValues(
                    start = Spacing.screenHorizontal,
                    end = Spacing.screenHorizontal,
                    top = Spacing.screenTop,
                    bottom = Spacing.screenBottom,
                ),
            ) {
            item {
                DashboardIdentityHeader(
                    deviceLabel = device?.model ?: deviceMonitor?.hardware ?: "Android device",
                    androidLabel = device?.let { "Android ${it.androidVersion}" } ?: "Android",
                )
            }

            item {
                CleanupSection(
                    storage = storage,
                    lastInspectionMillis = uiState.lastUpdatedEpochMillis,
                    storageFindings = storageFindingCount,
                    hasAudit = hasAudit,
                    onFindRemovableFiles = { onNavigate(Destination.StorageCare) },
                )
            }

            item { SectionDivider() }

            item {
                HealthHero(
                    hasAudit = hasAudit,
                    running = auditState.isRunning || uiState.isScanning,
                    error = auditState.error,
                    overallStatus = overallStatus,
                    needsAttention = needsAttention,
                    healthy = healthyCount,
                    unavailable = unknownCount,
                    acknowledged = acknowledgedCount,
                    lastAuditMillis = lastAuditMillis,
                    reviewCount = reviewFindings.size,
                    latestReportId = latestReportId,
                    onRunAudit = onRunAudit,
                    onReview = { showReview = true },
                    onOpenDiagnostics = { onNavigate(Destination.Diagnostics) },
                    onOpenReport = onOpenReport,
                )
            }

            item { SectionDivider() }

            item {
                ExceptionsSection(
                    findings = reviewFindings,
                    hasAudit = hasAudit,
                    running = auditState.isRunning || uiState.isScanning,
                    error = auditState.error,
                    latestReportId = latestReportId,
                    onOpenFinding = { onNavigate(it.destination) },
                    onOpenDiagnostics = { onNavigate(Destination.Diagnostics) },
                    onOpenReport = onOpenReport,
                )
            }

            item { SectionDivider() }

            item {
                AtAGlanceSection(
                    wideLayout = useWideLayout,
                    battery = battery,
                    batteryStatus = uiState.batteryStatus,
                    batterySupporting = when {
                        battery == null -> "Battery data unavailable"
                        battery.status == BatteryStatus.CHARGING && latestPower != null ->
                            "${battery.status.label()} · ${formatPowerWatts(latestPower)}"
                        else -> battery.status.label()
                    },
                    batteryTemperature = batteryTemperature,
                    storage = storage,
                    lastInspectionMillis = uiState.lastUpdatedEpochMillis,
                    storageStatus = uiState.storageStatus,
                    totalRamBytes = device?.totalRamBytes ?: deviceMonitor?.totalRamBytes,
                    availableRamBytes = device?.availableRamBytes ?: deviceMonitor?.availableRamBytes,
                    lowMemory = deviceMonitor?.lowMemory == true,
                    thermalLabel = uiState.thermal?.level?.label() ?: "—",
                    thermalStatus = uiState.thermalStatus,
                    onOpenBattery = { onNavigate(Destination.BatteryLab) },
                    onOpenStorage = { onNavigate(Destination.StorageCare) },
                    onOpenDevice = { onNavigate(Destination.DeviceMonitor) },
                )
            }

            item { SectionDivider() }

            item {
                ActivityHeader(
                    hasActivity = activity.isNotEmpty(),
                    onOpenTimeline = { onNavigate(Destination.Timeline) },
                )
            }

            if (activity.isEmpty()) {
                item {
                    BodyText(
                        "Audits, sessions and repairs appear here."
                    )
                }
            } else {
                itemsIndexed(
                    items = activity,
                    key = { _, item -> "${item.type}-${item.timestampMillis}-${item.title}" },
                ) { index, item ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    ActivityRow(
                        item = item,
                        onClick = item.reportId?.let { reportId ->
                            { onOpenReport(reportId) }
                        },
                    )
                }
            }

            item {
                Text(
                    text = "Local only · no accounts · no telemetry · no INTERNET permission",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xxl),
                )
            }
            }
        }
    }
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = Spacing.xs),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun DashboardIdentityHeader(
    deviceLabel: String,
    androidLabel: String,
) {
    Column(Modifier.padding(top = Spacing.sm, bottom = Spacing.md)) {
        Text(
            text = deviceLabel,
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = "$androidLabel · Read-only device audit",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The one obvious Home task. It only opens Storage Care: nothing is scanned,
 * selected or deleted from here, and the copy says so.
 */
@Composable
private fun CleanupSection(
    storage: StorageInfo?,
    lastInspectionMillis: Long?,
    storageFindings: Int,
    hasAudit: Boolean,
    onFindRemovableFiles: () -> Unit,
) {
    val internal = storage?.internal
    val usedPercent = if (internal != null && internal.totalBytes > 0L) {
        (internal.usedBytes.toFloat() / internal.totalBytes * 100f).toInt()
    } else {
        null
    }
    Column(
        Modifier
            .padding(vertical = Spacing.lg)
            .testTag("home-cleanup"),
    ) {
        SectionTitle(title = "Cleanup")
        Text(
            text = usedPercent?.let { "$it% of storage used" } ?: "Find files you can remove",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = when {
                internal != null ->
                    "${formatBytes(internal.availableBytes)} free of " +
                        "${formatBytes(internal.totalBytes)}"
                lastInspectionMillis != null ->
                    "Storage was unavailable in the last device snapshot."
                else -> "Storage has not been measured yet."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val findingLine = when {
            storageFindings == 1 -> "1 open storage finding"
            storageFindings > 1 -> "$storageFindings open storage findings"
            hasAudit -> "No open storage findings."
            else -> null
        }
        findingLine?.let {
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.lg))
        Button(
            onClick = onFindRemovableFiles,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.touchTarget)
                .testTag("home-find-removable"),
        ) {
            Text("Find removable files")
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Review before removing. Deletion is always manual.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HealthHero(
    hasAudit: Boolean,
    running: Boolean,
    error: String?,
    overallStatus: DiagnosticStatus,
    needsAttention: Int,
    healthy: Int,
    unavailable: Int,
    acknowledged: Int,
    lastAuditMillis: Long?,
    reviewCount: Int,
    latestReportId: Long?,
    onRunAudit: () -> Unit,
    onReview: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenReport: (Long) -> Unit,
) {
    val title = when {
        !hasAudit && !running -> "Not inspected yet"
        overallStatus == DiagnosticStatus.CRITICAL -> "Critical issues found"
        overallStatus == DiagnosticStatus.WARNING -> "Needs attention"
        overallStatus == DiagnosticStatus.NORMAL -> "Device looks healthy"
        else -> "Waiting for measurements"
    }
    Column(
        Modifier
            .padding(vertical = Spacing.lg)
            .testTag("home-health"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor(overallStatus)),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = when {
                !hasAudit && !running ->
                    "Run a health audit to check battery, storage, security and network."
                lastAuditMillis != null ->
                    "${freshnessLabel(lastAuditMillis)} · ${formatDateTime(lastAuditMillis)}"
                else -> "A scan has not completed yet."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (running && !hasAudit) {
            Spacer(Modifier.height(Spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = "The read-only audit is running.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (hasAudit) {
            Spacer(Modifier.height(Spacing.lg))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        text = needsAttention.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        needsAttention == 0 -> MaterialTheme.colorScheme.outline
                                        overallStatus == DiagnosticStatus.CRITICAL ->
                                            LocalStatusColors.current.critical
                                        else -> LocalStatusColors.current.warning
                                    },
                                ),
                        )
                        Spacer(Modifier.width(Spacing.xs))
                        Text(
                            text = "need attention",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "$healthy healthy",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "$unavailable unavailable",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(Spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (reviewCount > 0) {
                    TextButton(onClick = onReview) {
                        Text(
                            if (reviewCount == 1) "Review 1 finding"
                            else "Review $reviewCount findings",
                        )
                    }
                } else {
                    Text(
                        text = "No findings need review.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    latestReportId?.let { reportId ->
                        TextButton(onClick = { onOpenReport(reportId) }) {
                            Text("Latest report")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onRunAudit,
                enabled = !running,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .heightIn(min = Sizes.touchTarget)
                    .testTag("home-run-audit"),
            ) {
                if (running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(Spacing.sm))
                }
                Text(if (running) "Auditing…" else "Run health audit")
            }
            if (hasAudit) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenDiagnostics) {
                    Text("All checks")
                }
            }
        }

        if (acknowledged > 0) {
            Text(
                text = "$acknowledged acknowledged · excluded from attention",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (error != null) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Error: $error",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ExceptionsSection(
    findings: List<DashboardFinding>,
    hasAudit: Boolean,
    running: Boolean,
    error: String?,
    latestReportId: Long?,
    onOpenFinding: (DashboardFinding) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenReport: (Long) -> Unit,
) {
    Column(Modifier.padding(vertical = Spacing.md)) {
        SectionTitle(
            title = "Needs review",
            hint = if (findings.isEmpty()) null else "Top ${minOf(3, findings.size)} of ${findings.size}",
        )
        when {
            running && !hasAudit -> {
                LoadingLine("Checking device state…")
            }
            !hasAudit -> {
                BodyText(
                    if (error != null) {
                        "No findings are available because the last scan did not complete."
                    } else {
                        "No scan yet. Findings appear after the first scan."
                    },
                )
            }
            findings.isEmpty() -> {
                BodyText("All checks are healthy. Nothing needs review.")
                latestReportId?.let { reportId ->
                    TextButton(onClick = { onOpenReport(reportId) }) {
                        Text("Open latest report")
                    }
                }
            }
            else -> {
                val visible = findings.take(3)
                visible.forEachIndexed { index, finding ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    ExceptionRow(
                        finding = finding,
                        onClick = { onOpenFinding(finding) },
                    )
                }
                TextButton(onClick = onOpenDiagnostics) {
                    Text(
                        if (findings.size == 1) "All checks"
                        else "View all ${findings.size} findings",
                    )
                }
            }
        }
    }
}

@Composable
private fun ExceptionRow(
    finding: DashboardFinding,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = "Open ${finding.destination.label}",
                onClick = onClick,
            )
            .heightIn(min = Sizes.touchTarget)
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(7.dp)
                .clip(CircleShape)
                .background(checkStatusColor(finding.status)),
        )
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(
                text = "${finding.category.label} · ${finding.status.label()}",
                style = MaterialTheme.typography.labelMedium,
                color = checkStatusColor(finding.status),
            )
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = finding.name,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = finding.evidence,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = "Open",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = Spacing.xs),
        )
    }
}

private data class DashboardMetric(
    val label: String,
    val value: String,
    val supporting: String,
    val status: DiagnosticStatus,
    val onClickLabel: String,
    val onClick: () -> Unit,
)

@Composable
private fun AtAGlanceSection(
    wideLayout: Boolean,
    battery: BatteryInfo?,
    batteryStatus: DiagnosticStatus,
    batterySupporting: String,
    batteryTemperature: Double?,
    storage: com.privatefix.app.data.models.StorageInfo?,
    lastInspectionMillis: Long?,
    storageStatus: DiagnosticStatus,
    totalRamBytes: Long?,
    availableRamBytes: Long?,
    lowMemory: Boolean,
    thermalLabel: String,
    thermalStatus: DiagnosticStatus,
    onOpenBattery: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenDevice: () -> Unit,
) {
    val internal = storage?.internal
    val storageUsedFraction = if (internal != null && internal.totalBytes > 0L) {
        internal.usedBytes.toFloat() / internal.totalBytes
    } else {
        null
    }
    val ramUsedPercent = if (totalRamBytes != null && availableRamBytes != null && totalRamBytes > 0L) {
        ((totalRamBytes - availableRamBytes).toFloat() / totalRamBytes * 100f).toInt()
    } else {
        null
    }
    val ramStatus = when {
        totalRamBytes == null || availableRamBytes == null -> DiagnosticStatus.NOT_AVAILABLE
        lowMemory -> DiagnosticStatus.WARNING
        else -> DiagnosticStatus.NORMAL
    }
    val metrics = listOf(
        DashboardMetric(
            label = "Battery",
            value = battery?.percentage?.let { "$it%" } ?: "—",
            supporting = batterySupporting,
            status = batteryStatus,
            onClickLabel = "Open Battery Lab",
            onClick = onOpenBattery,
        ),
        DashboardMetric(
            label = "Storage",
            value = storageUsedFraction?.let { "${(it * 100).toInt()}%" } ?: "—",
            supporting = internal?.let {
                "${formatBytes(it.availableBytes)} free of ${formatBytes(it.totalBytes)}"
            } ?: "Storage unavailable",
            status = storageStatus,
            onClickLabel = "Open Storage Care",
            onClick = onOpenStorage,
        ),
        DashboardMetric(
            label = "Memory",
            value = ramUsedPercent?.let { "$it%" } ?: "—",
            supporting = availableRamBytes?.let { "${formatBytes(it)} available" }
                ?: "Memory data unavailable",
            status = ramStatus,
            onClickLabel = "Open Device Monitor memory details",
            onClick = onOpenDevice,
        ),
        DashboardMetric(
            label = "Thermal",
            value = thermalLabel,
            supporting = batteryTemperature?.let { "Battery ${formatTemperature(it)}" }
                ?: "Platform throttling state",
            status = thermalStatus,
            onClickLabel = "Open Device Monitor thermal details",
            onClick = onOpenDevice,
        ),
    )
    Column(Modifier.padding(vertical = Spacing.md)) {
        SectionTitle(title = "At a glance")
        if (wideLayout) {
            Row(Modifier.fillMaxWidth()) {
                metrics.forEachIndexed { index, metric ->
                    if (index > 0) {
                        Spacer(Modifier.width(Spacing.lg))
                    }
                    MetricTile(
                        label = metric.label,
                        value = metric.value,
                        supporting = metric.supporting,
                        status = metric.status,
                        modifier = Modifier.weight(1f),
                        onClick = metric.onClick,
                        onClickLabel = metric.onClickLabel,
                    )
                }
            }
        } else {
            metrics.chunked(2).forEachIndexed { rowIndex, rowMetrics ->
                if (rowIndex > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = Spacing.sm),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    rowMetrics.forEachIndexed { index, metric ->
                        if (index > 0) {
                            Spacer(Modifier.width(Spacing.lg))
                        }
                        MetricTile(
                            label = metric.label,
                            value = metric.value,
                            supporting = metric.supporting,
                            status = metric.status,
                            modifier = Modifier.weight(1f),
                            onClick = metric.onClick,
                            onClickLabel = metric.onClickLabel,
                        )
                    }
                    if (rowMetrics.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        lastInspectionMillis?.let { inspected ->
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Device snapshot ${formatDateTime(inspected)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    supporting: String,
    status: DiagnosticStatus,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onClickLabel: String,
) {
    Column(
        modifier = modifier
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(vertical = Spacing.sm)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label $value. $supporting. ${status.label()}."
            },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(statusColor(status)),
            )
            Spacer(Modifier.width(Spacing.xs))
            Text(
                text = supporting,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class DashboardActivity(
    val timestampMillis: Long,
    val type: String,
    val title: String,
    val detail: String,
    val reportId: Long? = null,
)

@Composable
private fun ActivityHeader(
    hasActivity: Boolean,
    onOpenTimeline: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(title = "Recent activity", modifier = Modifier.weight(1f))
        TextButton(onClick = onOpenTimeline) {
            Text(if (hasActivity) "View all" else "Timeline")
        }
    }
}

private fun buildDashboardActivity(
    sessions: List<ChargingSessionEntity>,
    reports: List<DiagnosticReportEntity>,
    actions: List<MaintenanceActionEntity>,
): List<DashboardActivity> = buildList {
    reports.forEach { report ->
        add(
            DashboardActivity(
                report.createdAtMillis,
                "Audit",
                report.title.removePrefix("Phone Monitor audit · "),
                "Saved report · ${report.overallStatus.lowercase(Locale.getDefault())}",
                report.id,
            ),
        )
    }
    sessions.forEach { session ->
        add(
            DashboardActivity(
                session.endedAtMillis,
                "Charge",
                "${session.durationMillis / 60_000} min charging session",
                "${session.startPercentage ?: "—"}% → ${session.endPercentage ?: "—"}% · ${session.source}",
            ),
        )
    }
    actions.forEach { action ->
        add(
            DashboardActivity(
                action.performedAtMillis,
                "Repair",
                action.title,
                action.result,
            ),
        )
    }
}.sortedByDescending { it.timestampMillis }.take(3)

@Composable
private fun ActivityRow(
    item: DashboardActivity,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = "Open report", onClick = onClick)
                } else {
                    Modifier
                },
            )
            .heightIn(min = Sizes.touchTarget)
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = item.type,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(64.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.detail,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = formatDateTime(item.timestampMillis),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        hint?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BodyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = Spacing.xs),
    )
}

@Composable
private fun LoadingLine(text: String) {
    Row(
        modifier = Modifier.padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun freshnessLabel(lastAuditMillis: Long?): String {
    if (lastAuditMillis == null) return "No scan yet"
    val ageMillis = (System.currentTimeMillis() - lastAuditMillis).coerceAtLeast(0L)
    val minutes = ageMillis / 60_000L
    return when {
        minutes < 1 -> "Updated just now"
        minutes < 60 -> "Updated ${minutes} min ago"
        minutes < 24 * 60 -> "Updated ${minutes / 60} h ago"
        else -> "Updated ${formatDateTime(lastAuditMillis)}"
    }
}

private data class DatedDigest(
    val reportId: Long,
    val createdAtMillis: Long,
    val digest: com.privatefix.app.domain.ReportDigest,
)

private data class DashboardFinding(
    val checkId: String?,
    val category: CheckCategory,
    val name: String,
    val status: CheckStatus,
    val severity: CheckSeverity,
    val evidence: String,
    val explanation: String,
    val recommendation: String?,
    val availability: CheckAvailability,
) {
    val destination: Destination
        get() = category.dashboardDestination()
}

private fun CheckCategory.dashboardDestination(): Destination = when (this) {
    CheckCategory.BATTERY -> Destination.BatteryLab
    CheckCategory.THERMAL -> Destination.DeviceMonitor
    CheckCategory.STORAGE -> Destination.StorageCare
    CheckCategory.DEVICE -> Destination.DeviceMonitor
    CheckCategory.SECURITY -> Destination.Security
    CheckCategory.NETWORK -> Destination.Network
    CheckCategory.APPLICATIONS -> Destination.Applications
    CheckCategory.MEDIA -> Destination.MediaProvider
    CheckCategory.SENSORS -> Destination.Sensors
    CheckCategory.PERFORMANCE -> Destination.DeviceMonitor
}

private fun DashboardFinding.impactLabel(): String = when (severity) {
    CheckSeverity.CRITICAL ->
        "May affect safety, privacy or core function. Review first."
    CheckSeverity.HIGH -> "Likely affects reliability or privacy."
    CheckSeverity.MEDIUM -> "May reduce privacy or usability."
    CheckSeverity.LOW -> "Minor issue."
    CheckSeverity.INFO -> "Informational only."
}

@Composable
private fun ScanRepairReviewDialog(
    findings: List<DashboardFinding>,
    lastScanMillis: Long?,
    latestReportId: Long?,
    acknowledgedCount: Int,
    onDismiss: () -> Unit,
    onNavigate: (Destination) -> Unit,
    onOpenReport: (Long) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(Spacing.lg)) {
                Text(
                    text = "Review findings",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Review only. Nothing is repaired or deleted automatically.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = lastScanMillis?.let { "Scan saved ${formatDateTime(it)}" }
                        ?: "No completed scan",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (acknowledgedCount > 0) {
                    Text(
                        text = "$acknowledgedCount acknowledged findings are excluded from this list.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(Spacing.md))
                if (findings.isEmpty()) {
                    Text(
                        text = "No open findings in the latest scan. Run a new scan or open Diagnostics.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        items(
                            items = findings,
                        ) { finding ->
                            ReviewFindingItem(
                                finding = finding,
                                onOpen = { onNavigate(finding.destination) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.md))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (latestReportId != null) {
                        TextButton(onClick = { onOpenReport(latestReportId) }) {
                            Text("Latest report")
                        }
                    }
                    TextButton(onClick = { onNavigate(Destination.RepairCenter) }) {
                        Text("Repair Center")
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun ReviewFindingItem(
    finding: DashboardFinding,
    onOpen: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 5.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(checkStatusColor(finding.status)),
            )
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${finding.category.label} · ${finding.status.label()} · " +
                        "${finding.severity.label()} severity",
                    style = MaterialTheme.typography.labelMedium,
                    color = checkStatusColor(finding.status),
                )
                Text(
                    text = finding.name,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text("Evidence", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            text = finding.evidence,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text("Why it matters", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            text = finding.explanation,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text("Impact", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            text = finding.impactLabel(),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            "Suggested next step",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = finding.recommendation
                ?: "Open ${finding.destination.label} for details. No automated repair.",
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = onOpen) {
            Text("Open ${finding.destination.label}")
        }
    }
}

private fun CheckStatus.toDiagnosticStatus(): DiagnosticStatus = when (this) {
    CheckStatus.HEALTHY -> DiagnosticStatus.NORMAL
    CheckStatus.INFORMATIONAL -> DiagnosticStatus.NORMAL
    CheckStatus.WARNING -> DiagnosticStatus.WARNING
    CheckStatus.CRITICAL -> DiagnosticStatus.CRITICAL
    CheckStatus.UNKNOWN -> DiagnosticStatus.NOT_AVAILABLE
}

@Composable
private fun statusColor(status: DiagnosticStatus): Color = when (status) {
    DiagnosticStatus.NORMAL -> LocalStatusColors.current.success
    DiagnosticStatus.WARNING -> LocalStatusColors.current.warning
    DiagnosticStatus.CRITICAL -> LocalStatusColors.current.critical
    DiagnosticStatus.NOT_AVAILABLE -> MaterialTheme.colorScheme.onSurfaceVariant
}
