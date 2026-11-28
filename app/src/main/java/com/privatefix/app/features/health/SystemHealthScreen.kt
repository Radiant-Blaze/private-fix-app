package com.privatefix.app.features.health

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.SensorInfo
import com.privatefix.app.data.models.ThermalLevel
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.AuditCheckChange
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.checkHistory
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.ConnectivityTransportEntry
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.DiagnosticThresholds
import com.privatefix.app.domain.diagnostics.FindingAcknowledgment
import com.privatefix.app.domain.diagnostics.FindingAcknowledgmentState
import com.privatefix.app.domain.diagnostics.IgnoredFinding
import com.privatefix.app.domain.diagnostics.PartialAuditState
import com.privatefix.app.domain.diagnostics.RamPressureSample
import com.privatefix.app.domain.diagnostics.StorageIoBenchmark
import com.privatefix.app.domain.diagnostics.ThermalHistoryEntry
import com.privatefix.app.domain.diagnostics.classifyAcknowledgment
import com.privatefix.app.domain.diagnostics.isIgnoredFinding
import com.privatefix.app.domain.diagnostics.overallStatus
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.components.ChartPoint
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.Sparkline
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Sizes
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Findings that still need attention. An acknowledged snapshot is excluded, while a check
 * whose status or evidence changed since acknowledgment stays actionable.
 */
fun List<DiagnosticCheck>.actionableFindings(
    acknowledgments: List<FindingAcknowledgment>,
    ignoredIds: Set<String> = emptySet(),
): List<DiagnosticCheck> {
    val byCheckId = acknowledgments.associateBy { it.checkId }
    return filter { check ->
        check.id !in ignoredIds &&
            classifyAcknowledgment(check, byCheckId[check.id]) !=
            FindingAcknowledgmentState.ACKNOWLEDGED
    }
}

private enum class SeverityGroup(val label: String, val status: CheckStatus) {
    CRITICAL("Critical", CheckStatus.CRITICAL),
    WARNING("Warning", CheckStatus.WARNING),
    INFO("Info", CheckStatus.INFORMATIONAL),
    HEALTHY("Healthy", CheckStatus.HEALTHY),
    UNKNOWN("Unavailable", CheckStatus.UNKNOWN),
}

@Composable
fun SystemHealthScreen(
    state: SystemAuditUiState,
    reports: List<DiagnosticReportEntity>,
    onRunAudit: () -> Unit,
    onRerunCheck: (String) -> Unit,
    onThresholdsChange: (DiagnosticThresholds) -> Unit,
    modifier: Modifier = Modifier,
    settingsRepository: SettingsRepository? = null,
) {
    val context = LocalContext.current
    val repository = remember(context, settingsRepository) {
        settingsRepository ?: SettingsRepository(context.applicationContext)
    }
    val scope = rememberCoroutineScope()
    var historyCheck by remember { mutableStateOf<DiagnosticCheck?>(null) }
    var showTechnical by rememberSaveable { mutableStateOf(false) }
    val acknowledgments by remember(repository) { repository.acknowledgedFindings }
        .collectAsState(initial = emptyList())
    val acknowledgmentsByCheckId = remember(acknowledgments) {
        acknowledgments.associateBy { it.checkId }
    }
    val ignoredFindings by remember(repository) { repository.ignoredFindings }
        .collectAsState(initial = emptyList())
    val ignoredByCheckId = remember(ignoredFindings) {
        ignoredFindings.associateBy { it.checkId }
    }
    var findingFilter by rememberSaveable { mutableStateOf(FindingFilter.ALL) }
    val checks = state.checks
    // An ignored snapshot only hides the finding while its status and evidence are unchanged.
    val ignoredCheckIdSet = remember(checks, ignoredFindings) {
        checks.asSequence()
            .filter { isIgnoredFinding(it, ignoredByCheckId[it.id]) }
            .map { it.id }
            .toSet()
    }
    fun acknowledgmentState(check: DiagnosticCheck): FindingAcknowledgmentState =
        classifyAcknowledgment(check, acknowledgmentsByCheckId[check.id])
    val actionableChecks = checks.actionableFindings(
        acknowledgments = acknowledgments,
        ignoredIds = ignoredCheckIdSet,
    )
    val acknowledgedCount = checks.count {
        acknowledgmentState(it) == FindingAcknowledgmentState.ACKNOWLEDGED
    }
    val changedSinceAcknowledged = checks.count {
        acknowledgmentState(it) == FindingAcknowledgmentState.CHANGED
    }
    val attentionCount = actionableChecks.count {
        it.status == CheckStatus.WARNING || it.status == CheckStatus.CRITICAL
    }
    val visibleChecks = when (findingFilter) {
        FindingFilter.ALL -> checks.filterNot { it.id in ignoredCheckIdSet }
        FindingFilter.NEEDS_ATTENTION -> actionableChecks
        FindingFilter.ACKNOWLEDGED -> checks.filter {
            acknowledgmentState(it) == FindingAcknowledgmentState.ACKNOWLEDGED &&
                it.id !in ignoredCheckIdSet
        }
        FindingFilter.IGNORED -> checks.filter { it.id in ignoredCheckIdSet }
    }
    val activeVisibleChecks = visibleChecks.filter {
        acknowledgmentState(it) != FindingAcknowledgmentState.ACKNOWLEDGED &&
            it.id !in ignoredCheckIdSet
    }
    val acknowledgedVisibleChecks = visibleChecks.filter {
        acknowledgmentState(it) == FindingAcknowledgmentState.ACKNOWLEDGED
    }
    val ignoredVisibleChecks = if (findingFilter == FindingFilter.IGNORED) {
        checks.filter { it.id in ignoredCheckIdSet }
    } else {
        emptyList()
    }
    val overall = actionableChecks.overallStatus()
    val snapshot = state.snapshot

    fun acknowledge(check: DiagnosticCheck) {
        scope.launch { repository.acknowledgeFinding(check) }
    }

    fun ignore(check: DiagnosticCheck) {
        scope.launch { repository.ignoreFinding(check) }
    }

    fun unignore(check: DiagnosticCheck) {
        scope.launch { repository.unignoreFinding(check.id) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
    ) {
        item {
            Column(Modifier.padding(top = Spacing.sm, bottom = Spacing.md)) {
                ScreenHeader(
                    title = "System Health",
                    subtitle = "Shared audit of battery, thermal, storage, security, network, apps, media and sensors.",
                )
                Spacer(Modifier.height(Spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusDotLabel(
                        label = overall.toDiagnosticStatus().label(),
                        color = statusColor(overall.toDiagnosticStatus()),
                    )
                    Spacer(Modifier.weight(1f))
                    state.lastRunMillis?.let {
                        Text(
                            text = "Last run ${formatDateTime(it)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = buildString {
                        append("$attentionCount need attention")
                        append(" · $acknowledgedCount acknowledged")
                        if (changedSinceAcknowledged > 0) {
                            append(" · $changedSinceAcknowledged changed since acknowledged")
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { SectionDivider() }

        item {
            Column(Modifier.padding(vertical = Spacing.md)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    FindingFilter.entries.forEach { option ->
                        FilterChip(
                            selected = findingFilter == option,
                            onClick = { findingFilter = option },
                            label = { Text(option.label) },
                            modifier = Modifier.heightIn(min = Sizes.touchTarget),
                        )
                    }
                }
                if (ignoredCheckIdSet.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            findingFilter = if (findingFilter == FindingFilter.IGNORED) {
                                FindingFilter.ALL
                            } else {
                                FindingFilter.IGNORED
                            }
                        },
                    ) {
                        Text(
                            if (findingFilter == FindingFilter.IGNORED) {
                                "Hide ${ignoredCheckIdSet.size} ignored"
                            } else {
                                "Show ${ignoredCheckIdSet.size} ignored"
                            },
                        )
                    }
                }
                Text(
                    text = "Acknowledged findings stay visible but don't count toward attention " +
                        "until status or evidence changes. Ignored findings stay hidden on this " +
                        "device until their status or evidence changes; undo ignore at any time.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            AuditProfileSection(
                selected = state.auditProfile,
                running = state.isRunning,
                onRun = state.onRunAudit,
            )
        }

        item { SectionDivider() }

        state.partialAudit?.let { partial ->
            item {
                ResumableAuditSection(
                    partial = partial,
                    running = state.isRunning,
                    onResume = state.onResumePartial,
                    onDismiss = state.onDismissPartial,
                )
            }
            item { SectionDivider() }
        }

        item {
            AuditDiffSection(
                diff = state.diff,
                changes = state.diffChanges,
                previousRunMillis = state.previousRunMillis,
            )
        }

        item { SectionDivider() }

        state.error?.let { error ->
            item {
                Column(Modifier.padding(vertical = Spacing.md)) {
                    Text(
                        text = "Audit error",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "No results were inferred from failed checks.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.partialAudit != null) {
                        Text(
                            text = "Collected categories are saved; resume rather than discard them.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onRunAudit, enabled = !state.isRunning) {
                        Text("Retry audit")
                    }
                }
            }
            item { SectionDivider() }
        }

        item {
            FindingsSection(
                visibleChecks = visibleChecks,
                activeVisibleChecks = activeVisibleChecks,
                acknowledgedVisibleChecks = acknowledgedVisibleChecks,
                ignoredVisibleChecks = ignoredVisibleChecks,
                findingFilter = findingFilter,
                checksEmpty = checks.isEmpty(),
                running = state.isRunning,
                acknowledgmentState = ::acknowledgmentState,
                acknowledgmentsByCheckId = acknowledgmentsByCheckId,
                ignoredByCheckId = ignoredByCheckId,
                onRerun = onRerunCheck,
                onHistory = { historyCheck = it },
                onAcknowledge = ::acknowledge,
                onUnacknowledge = { check ->
                    scope.launch { repository.unacknowledgeFinding(check.id) }
                },
                onIgnore = ::ignore,
                onUnignore = ::unignore,
            )
        }

        item { SectionDivider() }

        item {
            Column(Modifier.padding(vertical = Spacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Technical evidence",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    TextButton(onClick = { showTechnical = !showTechnical }) {
                        Text(if (showTechnical) "Hide" else "Show")
                    }
                }
                Text(
                    text = "Snapshot, thermal history, RAM trend, connectivity log, storage benchmark, sensor test and thresholds.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (showTechnical) {
            snapshot?.let { snapshot ->
                item {
                    TechnicalSection(title = "Current snapshot") {
                        DetailRow(
                            label = "Battery",
                            value = snapshot.battery?.percentage?.let { "$it%" } ?: "—",
                            supporting = snapshot.battery?.temperatureCelsius?.let {
                                "Battery ${formatTemperature(it)}"
                            } ?: "Temperature unavailable",
                        )
                        DetailRow(
                            label = "Internal storage",
                            value = snapshot.storage?.internal?.let {
                                "${formatBytes(it.availableBytes)} free"
                            } ?: "—",
                            supporting = snapshot.storage?.internal?.let {
                                "of ${formatBytes(it.totalBytes)}"
                            },
                        )
                        DetailRow(
                            label = "Visible applications",
                            value = snapshot.apps.size.toString(),
                        )
                        DetailRow(
                            label = "Sensors",
                            value = snapshot.sensors.size.toString(),
                        )
                        DetailRow(
                            label = "SD card test",
                            value = if (snapshot.sdCardTests.isEmpty()) {
                                "No removable card"
                            } else {
                                snapshot.sdCardTests.joinToString { card ->
                                    "${card.label}: ${if (card.verified) "read/write OK" else "failed"}"
                                }
                            },
                            supporting = snapshot.sdCardTests.firstOrNull()?.let { card ->
                                if (card.verified) {
                                    card.writeMegabytesPerSecond?.let {
                                        String.format(Locale.US, "%.1f MB/s write sample", it)
                                    }
                                } else {
                                    card.error
                                }
                            },
                        )
                        DetailRow(
                            label = "MediaProvider",
                            value = snapshot.media?.providerPackage ?: "Not found",
                        )
                    }
                }
                item { SectionDivider() }
            }

            item {
                ThermalHistorySection(history = state.thermalHistory)
            }
            item { SectionDivider() }

            item {
                RamPressureSection(samples = state.ramTrend)
            }
            item { SectionDivider() }

            item {
                ConnectivitySection(entries = state.transportLog)
            }
            item { SectionDivider() }

            item {
                StorageBenchmarkSection(benchmark = state.storageBenchmark)
            }
            item { SectionDivider() }

            item {
                SensorTestSection(sensors = snapshot?.sensors.orEmpty())
            }
            item { SectionDivider() }

            item {
                ThresholdsSection(
                    thresholds = state.diagnosticThresholds,
                    enabled = state.diagnosticThresholdsLoaded,
                    onChange = onThresholdsChange,
                )
            }
            item { SectionDivider() }
        }

        if (state.auditProfile == AuditProfile.QUICK) {
            item {
                TechnicalSection(title = "Not evaluated by Quick") {
                    Text(
                        text = "Quick skips apps, media and sensors; unavailable, not healthy.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { SectionDivider() }
        }

        item {
            TechnicalSection(title = "Evidence limits") {
                Text(
                    text = "Reports public Android API evidence only. Ordinary apps cannot fully inspect " +
                        "thermal-zone temperatures, OEM battery restrictions, encryption/lock-screen " +
                        "strength, HDR/variable-refresh support, other apps' unknown-source grants, " +
                        "or time-change history. Unknown means unavailable, not safe.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Status, severity and confidence are independent; unavailable data shows as unknown, never healthy.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    historyCheck?.let { check ->
        val history = checkHistory(reports, check.category, check.name)
        AlertDialog(
            onDismissRequest = { historyCheck = null },
            title = { Text(check.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (history.size < 2) {
                        Text("At least two saved audits are needed for a trend.")
                    } else {
                        history.take(12).forEach { entry ->
                            Text(
                                text = "${formatDateTime(entry.timestampMillis)} · " +
                                    entry.status.name.lowercase().replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { historyCheck = null }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun FindingsSection(
    visibleChecks: List<DiagnosticCheck>,
    activeVisibleChecks: List<DiagnosticCheck>,
    acknowledgedVisibleChecks: List<DiagnosticCheck>,
    ignoredVisibleChecks: List<DiagnosticCheck>,
    findingFilter: FindingFilter,
    checksEmpty: Boolean,
    running: Boolean,
    acknowledgmentState: (DiagnosticCheck) -> FindingAcknowledgmentState,
    acknowledgmentsByCheckId: Map<String, FindingAcknowledgment>,
    ignoredByCheckId: Map<String, IgnoredFinding>,
    onRerun: (String) -> Unit,
    onHistory: (DiagnosticCheck) -> Unit,
    onAcknowledge: (DiagnosticCheck) -> Unit,
    onUnacknowledge: (DiagnosticCheck) -> Unit,
    onIgnore: (DiagnosticCheck) -> Unit,
    onUnignore: (DiagnosticCheck) -> Unit,
) {
    Column(Modifier.padding(vertical = Spacing.md)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Findings by severity",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        if (visibleChecks.isEmpty() && !running) {
            Text(
                text = when {
                    checksEmpty ->
                        "Run the audit to populate checks. Unavailable data is never fabricated."
                    findingFilter == FindingFilter.ACKNOWLEDGED ->
                        "No findings acknowledged yet. Acknowledge one from All or Needs attention."
                    findingFilter == FindingFilter.IGNORED ->
                        "No findings are ignored. Ignored findings reappear here until their status or evidence changes."
                    else ->
                        "All findings are acknowledged or ignored; switch to All to review their evidence."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        SeverityGroup.entries.forEach { group ->
            val groupChecks = activeVisibleChecks.filter { it.status == group.status }
            if (groupChecks.isNotEmpty()) {
                GroupHeader(
                    title = group.label,
                    count = groupChecks.size,
                    status = group.status.toDiagnosticStatus(),
                )
                groupChecks.forEachIndexed { index, check ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    CheckItem(
                        check = check,
                        acknowledgment = acknowledgmentsByCheckId[check.id],
                        acknowledgmentState = acknowledgmentState(check),
                        ignored = ignoredByCheckId[check.id],
                        onRerun = { onRerun(check.id) },
                        onHistory = { onHistory(check) },
                        onAcknowledge = { onAcknowledge(check) },
                        onUnacknowledge = { onUnacknowledge(check) },
                        onIgnore = { onIgnore(check) },
                        onUnignore = { onUnignore(check) },
                    )
                }
            }
        }
        if (acknowledgedVisibleChecks.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            GroupHeader(
                title = "Acknowledged",
                count = acknowledgedVisibleChecks.size,
                status = null,
            )
            acknowledgedVisibleChecks.forEachIndexed { index, check ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                CheckItem(
                    check = check,
                    acknowledgment = acknowledgmentsByCheckId[check.id],
                    acknowledgmentState = FindingAcknowledgmentState.ACKNOWLEDGED,
                    ignored = ignoredByCheckId[check.id],
                    onRerun = { onRerun(check.id) },
                    onHistory = { onHistory(check) },
                    onAcknowledge = { onAcknowledge(check) },
                    onUnacknowledge = { onUnacknowledge(check) },
                    onIgnore = { onIgnore(check) },
                    onUnignore = { onUnignore(check) },
                )
            }
        }
        if (ignoredVisibleChecks.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            GroupHeader(
                title = "Ignored",
                count = ignoredVisibleChecks.size,
                status = null,
            )
            ignoredVisibleChecks.forEachIndexed { index, check ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                CheckItem(
                    check = check,
                    acknowledgment = acknowledgmentsByCheckId[check.id],
                    acknowledgmentState = acknowledgmentState(check),
                    ignored = ignoredByCheckId[check.id],
                    onRerun = { onRerun(check.id) },
                    onHistory = { onHistory(check) },
                    onAcknowledge = { onAcknowledge(check) },
                    onUnacknowledge = { onUnacknowledge(check) },
                    onIgnore = { onIgnore(check) },
                    onUnignore = { onUnignore(check) },
                )
            }
        }
    }
}

@Composable
private fun GroupHeader(
    title: String,
    count: Int,
    status: DiagnosticStatus?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm, bottom = Spacing.xxs)
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status != null) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor(status)),
            )
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(
            text = "$title · $count",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CheckItem(
    check: DiagnosticCheck,
    acknowledgment: FindingAcknowledgment?,
    acknowledgmentState: FindingAcknowledgmentState,
    ignored: IgnoredFinding?,
    onRerun: () -> Unit,
    onHistory: () -> Unit,
    onAcknowledge: () -> Unit,
    onUnacknowledge: () -> Unit,
    onIgnore: () -> Unit,
    onUnignore: () -> Unit,
) {
    var expanded by rememberSaveable(check.id) { mutableStateOf(false) }
    val isIgnored = ignored != null
    val color = checkStatusColor(check.status)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = if (expanded) "Hide check detail and actions" else "Show check detail and actions",
                ) { expanded = !expanded }
                .heightIn(min = Sizes.touchTarget),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(
                    text = check.name,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "${check.category.label} · ${check.status.label()} · " +
                        "${check.severity.label()} severity · ${check.confidence.label()} confidence",
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = check.evidence,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                when (acknowledgmentState) {
                    FindingAcknowledgmentState.ACKNOWLEDGED -> Text(
                        text = "Acknowledged ${acknowledgment?.let { formatDateTime(it.acknowledgedAtMillis) } ?: "previously"}" +
                            " · excluded from attention",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FindingAcknowledgmentState.CHANGED -> Text(
                        text = "Changed since acknowledged " +
                            "${acknowledgment?.let { formatDateTime(it.acknowledgedAtMillis) } ?: "previously"}" +
                            " · still counts toward attention",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    FindingAcknowledgmentState.CURRENT -> Unit
                }
                if (isIgnored) {
                    Text(
                        text = "Ignored ${ignored?.let { formatDateTime(it.ignoredAtMillis) } ?: "previously"}" +
                            " · hidden from attention",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = if (expanded) "Less" else "Details",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(Spacing.xs))
            check.expected?.let { expected ->
                DetailRow(label = "Expected", value = expected)
            }
            DetailRow(
                label = "Threshold",
                value = check.threshold ?: "No fixed threshold; records state only.",
            )
            DetailRow(label = "Why it matters", value = check.explanation)
            DetailRow(
                label = "Limitation",
                value = check.limitation ?: check.availability.label,
            )
            check.recommendation?.let { recommendation ->
                DetailRow(label = "Suggested action", value = recommendation)
            }
            DetailRow(
                label = "Checked",
                value = formatDateTime(check.timestampMillis),
            )
            DetailRow(
                label = "Availability",
                value = check.availability.label,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                OutlinedButton(
                    onClick = onHistory,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = Sizes.touchTarget),
                ) {
                    Text("History")
                }
                OutlinedButton(
                    onClick = onRerun,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = Sizes.touchTarget),
                ) {
                    Text("Recheck")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isIgnored) {
                    OutlinedButton(
                        onClick = onUnignore,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.heightIn(min = Sizes.touchTarget),
                    ) {
                        Text("Stop ignoring")
                    }
                } else {
                    if (acknowledgmentState == FindingAcknowledgmentState.ACKNOWLEDGED) {
                        OutlinedButton(
                            onClick = onUnacknowledge,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = Sizes.touchTarget),
                        ) {
                            Text("Stop acknowledging")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onAcknowledge,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = Sizes.touchTarget),
                        ) {
                            Text(
                                if (acknowledgmentState == FindingAcknowledgmentState.CHANGED) {
                                    "Acknowledge change"
                                } else {
                                    "Acknowledge"
                                },
                            )
                        }
                    }
                    Spacer(Modifier.width(Spacing.sm))
                    TextButton(
                        onClick = onIgnore,
                        modifier = Modifier.heightIn(min = Sizes.touchTarget),
                    ) {
                        Text("Ignore")
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditProfileSection(
    selected: AuditProfile,
    running: Boolean,
    onRun: (AuditProfile) -> Unit,
) {
    Column(Modifier.padding(vertical = Spacing.lg)) {
        Text(
            text = "Start a read-only audit",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = "Selected: ${selected.label} · ${selected.estimatedDuration}. ${selected.summary}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selected == AuditProfile.QUICK) {
            Text(
                text = "Quick skips Applications, Media and Sensors; missing categories stay unavailable, never healthy.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            AuditProfile.entries.forEach { profile ->
                OutlinedButton(
                    onClick = { onRun(profile) },
                    enabled = !running,
                    shape = MaterialTheme.shapes.small,
                    border = if (profile == selected) {
                        androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Sizes.touchTarget),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Run ${profile.label}", style = MaterialTheme.typography.labelMedium)
                        Text(
                            profile.estimatedDuration,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Text(
            text = "Profiles use one snapshot; depth changes checks and the storage benchmark.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ResumableAuditSection(
    partial: PartialAuditState,
    running: Boolean,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(Modifier.padding(vertical = Spacing.md)) {
        StatusDotLabel(
            label = "Interrupted audit",
            color = LocalStatusColors.current.warning,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = "Interrupted ${partial.profile.label.lowercase()} audit · ${partial.checks.size} checks",
            style = MaterialTheme.typography.bodyMedium,
        )
        DetailRow(
            label = "Started",
            value = formatDateTime(partial.startedAtMillis),
            supporting = "Phase: ${partial.phase.replace('_', ' ')}",
        )
        DetailRow(
            label = "Collected",
            value = "${partial.checks.size} checks",
            supporting = if (partial.completedCategories.isEmpty()) {
                "No category finished"
            } else {
                partial.completedCategories.joinToString { it.label }
            },
        )
        Text(
            text = "Resuming collects only missing categories; no unavailable evidence is inferred.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(
                onClick = onResume,
                enabled = !running,
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Resume")
            }
            TextButton(
                onClick = onDismiss,
                enabled = !running,
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
            ) {
                Text("Discard partial")
            }
        }
    }
}

@Composable
private fun AuditDiffSection(
    diff: AuditDiff?,
    changes: List<AuditCheckChange>,
    previousRunMillis: Long?,
) {
    Column(Modifier.padding(vertical = Spacing.md)) {
        Text(
            text = "Changes since previous run",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { heading() },
        )
        if (previousRunMillis == null || diff == null) {
            Text(
                text = "No previous completed audit yet. Partial and in-progress records are excluded from comparisons.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            text = "Previous completed run: ${formatDateTime(previousRunMillis)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val summary = "${diff.newFindings} new findings, ${diff.resolvedFindings} resolved, " +
            "${diff.worsened} worsened, ${diff.improved} improved, " +
            "${diff.addedChecks} added checks and ${diff.removedChecks} removed checks."
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { contentDescription = summary },
        )
        if (!diff.hasChanges) {
            Text(
                text = "Checks and statuses match the previous completed run.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Different profiles can add or remove checks; compare runs with the same profile.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            changes.take(10).forEach { change ->
                Text(
                    text = "${change.kind.label} · ${change.category.label} · ${change.name} " +
                        "(${change.previousStatus?.label() ?: "—"} → ${change.currentStatus?.label() ?: "—"})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (changes.size > 10) {
                Text(
                    text = "+${changes.size - 10} more changed checks in the saved-format comparison.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TechnicalSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.lg),
        content = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(bottom = Spacing.sm)
                    .semantics { heading() },
            )
            content()
        },
    )
}

@Composable
private fun ThermalHistorySection(history: List<ThermalHistoryEntry>) {
    TechnicalSection(title = "Thermal status history") {
        val current = history.lastOrNull()
        if (current == null) {
            Note("No thermal observations yet. History starts when this screen opens.")
            return@TechnicalSection
        }
        if (!current.isSupported) {
            DetailRow(label = "Current", value = "Not available")
            Note(
                "PowerManager thermal status requires Android 10+ and an OEM implementation. " +
                    "This is not a CPU temperature; no value is invented.",
            )
            return@TechnicalSection
        }
        val mostSevere = history.filter { it.isSupported }
            .maxByOrNull { it.level.ordinal }
            ?.level
            ?: ThermalLevel.UNKNOWN
        val summary = "Thermal status history, ${history.size} observations. " +
            "Current level ${thermalLevelLabel(current.level)}. " +
            "Most severe observed ${thermalLevelLabel(mostSevere)}."
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = summary },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            history.takeLast(24).forEach { entry ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(thermalLevelColor(entry.level)),
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        DetailRow(
            label = "Current level",
            value = thermalLevelLabel(current.level),
            supporting = "Observed ${formatDateTime(current.timestampMillis)}",
        )
        history.takeLast(4).reversed().forEach { entry ->
            Text(
                text = "${formatDateTime(entry.timestampMillis)} · ${thermalLevelLabel(entry.level)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Note(
            "Platform throttling state only, not a temperature. History is session-only; nothing is written to the database.",
        )
    }
}

@Composable
private fun RamPressureSection(samples: List<RamPressureSample>) {
    TechnicalSection(title = "RAM pressure trend") {
        val latest = samples.lastOrNull()
        if (latest == null) {
            Note("Memory-pressure readings unavailable; no percentage is invented.")
            return@TechnicalSection
        }
        DetailRow(
            label = "Available memory",
            value = "${formatBytes(latest.availableBytes)} of ${formatBytes(latest.totalBytes)}",
            supporting = "${latest.availablePercent}% available · low-memory flag " +
                if (latest.lowMemory) "set" else "clear",
        )
        val points = samples.map { ChartPoint(it.timestampMillis, it.usedPercent.toDouble()) }
        val summary = "RAM pressure trend, ${points.size} samples. " +
            "Latest used ${latest.usedPercent}%, available ${latest.availablePercent}%."
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = summary },
        ) {
            Sparkline(
                points = points,
                lineColor = if (latest.lowMemory) {
                    LocalStatusColors.current.warning
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            text = "Used ${latest.usedPercent}% · sampled every 15 s while this screen is open.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Note(
            "Device-wide ActivityManager snapshot only; no per-app usage or CPU utilization is collected.",
        )
    }
}

@Composable
private fun ConnectivitySection(entries: List<ConnectivityTransportEntry>) {
    TechnicalSection(title = "Connectivity transport log") {
        if (entries.isEmpty()) {
            Note("No observations yet; the log fills when the platform reports a network change.")
            return@TechnicalSection
        }
        val latest = entries.last()
        val latestTransports = if (latest.transports.isEmpty()) {
            "No active network"
        } else {
            latest.transports.joinToString()
        }
        DetailRow(
            label = "Latest observation",
            value = latestTransports,
            supporting = "${latest.cause} · ${formatDateTime(latest.timestampMillis)}" +
                (latest.metered?.let { metered -> " · metered $metered" } ?: ""),
        )
        entries.takeLast(6).reversed().forEach { entry ->
            val transports = if (entry.transports.isEmpty()) {
                "no transport"
            } else {
                entry.transports.joinToString()
            }
            Text(
                text = "${formatDateTime(entry.timestampMillis)} · ${entry.cause} · " +
                    transports +
                    (entry.validated?.let { validated -> " · validated $validated" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Note(
            "Passive ConnectivityManager data only. No ping, DNS lookup, traffic inspection or INTERNET permission.",
        )
    }
}

@Composable
private fun StorageBenchmarkSection(benchmark: StorageIoBenchmark?) {
    TechnicalSection(title = "Storage I/O latency benchmark") {
        val result = benchmark
        if (result == null) {
            Note(
                "Not run. Deep writes and reads a bounded " +
                    "128 KiB sample three times in the app cache; user files are never touched.",
            )
            return@TechnicalSection
        }
        if (!result.succeeded) {
            DetailRow(
                label = "Result",
                value = "Unavailable",
                supporting = result.error ?: "Benchmark failed.",
            )
            Note("No latency or throughput is reported when the sample fails.")
            return@TechnicalSection
        }
        val writeMillis = result.medianWriteMillis
        val readMillis = result.medianReadMillis
        if (writeMillis == null || readMillis == null) {
            Note("No median latency recorded; no value is inferred.")
            return@TechnicalSection
        }
        DetailRow(
            label = "Median write",
            value = String.format(Locale.US, "%.1f ms", writeMillis),
            supporting = result.writeMegabytesPerSecond?.let {
                String.format(Locale.US, "%.1f MB/s sample", it)
            },
        )
        DetailRow(
            label = "Median read",
            value = String.format(Locale.US, "%.1f ms", readMillis),
            supporting = result.readMegabytesPerSecond?.let {
                String.format(Locale.US, "%.1f MB/s sample", it)
            },
        )
        DetailRow(
            label = "Sample",
            value = "${formatBytes(result.sampleBytes.toLong())} × ${result.iterations}",
            supporting = "Completed ${formatDateTime(result.completedAtMillis)}",
        )
        Note(
            "App-cache sample only; not a full-disk test and does not predict app launch latency.",
        )
    }
}

@Composable
private fun SensorTestSection(sensors: List<SensorInfo>) {
    TechnicalSection(title = "Sensor test mode") {
        if (sensors.isEmpty()) {
            Note("No sensor inventory loaded. Run an audit to list SensorManager sensors; no reading is invented.")
            return@TechnicalSection
        }
        var selectedType by rememberSaveable { mutableStateOf("") }
        var running by rememberSaveable { mutableStateOf(false) }
        var latestValue by remember { mutableStateOf<String?>(null) }
        var eventCount by remember { mutableStateOf(0) }
        val context = LocalContext.current
        val sensorManager = remember(context) {
            context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }
        val selected = sensors.firstOrNull { it.stringType == selectedType }

        DisposableEffect(running, selectedType, sensorManager) {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    latestValue = event.values.joinToString(", ") {
                        String.format(Locale.US, "%.2f", it)
                    }
                    eventCount += 1
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            var registered = false
            if (running) {
                sensorManager?.let { manager ->
                    val selectedInfo = selected ?: return@let
                    val sensor = manager.getSensorList(Sensor.TYPE_ALL).firstOrNull {
                        it.name == selectedInfo.name &&
                            it.stringType == selectedInfo.stringType
                    }
                    registered = sensor?.let { target ->
                        runCatching {
                            manager.registerListener(
                                listener,
                                target,
                                SensorManager.SENSOR_DELAY_NORMAL,
                            )
                        }.getOrDefault(false)
                    } ?: false
                }
                if (!registered) {
                    latestValue = "This sensor could not start with available public APIs or permissions."
                    running = false
                }
            }
            onDispose {
                if (registered) {
                    runCatching { sensorManager?.unregisterListener(listener) }
                }
            }
        }

        Note(
            "Choose a SensorManager sensor. Readings show live and are never stored; " +
                "sensors needing an undeclared permission stay unavailable.",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            sensors.forEach { sensor ->
                OutlinedButton(
                    onClick = {
                        selectedType = sensor.stringType
                        running = true
                        latestValue = null
                        eventCount = 0
                    },
                    enabled = !running || sensor.stringType != selectedType,
                    modifier = Modifier.heightIn(min = Sizes.touchTarget),
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = sensor.stringType.substringAfterLast('.'),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        if (selected == null) {
            Note("No sensor selected.")
        } else {
            Spacer(Modifier.height(Spacing.sm))
            DetailRow(
                label = selected.name,
                value = selected.stringType.substringAfterLast('.'),
                supporting = "Vendor ${selected.vendor} · range ±${selected.maximumRange} · " +
                    "resolution ${selected.resolution}",
            )
            val sensorReading = latestValue ?: "not available yet"
            Text(
                text = if (latestValue == null) "Waiting for the first reading…" else sensorReading,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics {
                    contentDescription = "Sensor reading: $sensorReading"
                },
            )
            Text(
                text = "$eventCount events observed in this session",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(
                    onClick = { running = true },
                    enabled = !running,
                    modifier = Modifier.heightIn(min = Sizes.touchTarget),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text("Start test")
                }
                TextButton(
                    onClick = { running = false },
                    enabled = running,
                    modifier = Modifier.heightIn(min = Sizes.touchTarget),
                ) {
                    Text("Stop")
                }
            }
        }
        Note(
            "Uses public SensorManager APIs and existing permissions only; " +
                "stops when this screen closes.",
        )
    }
}

@Composable
private fun ThresholdsSection(
    thresholds: DiagnosticThresholds,
    enabled: Boolean,
    onChange: (DiagnosticThresholds) -> Unit,
) {
    TechnicalSection(title = "Advisory thresholds") {
        Note(
            "Defaults: ${DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_WARNING_C}/" +
                "${DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_CRITICAL_C} °C battery temperature, " +
                "${DiagnosticThresholds.DEFAULT_STORAGE_WARNING_PERCENT_FREE}/" +
                "${DiagnosticThresholds.DEFAULT_STORAGE_CRITICAL_PERCENT_FREE}% free storage, " +
                "${DiagnosticThresholds.DEFAULT_SECURITY_PATCH_WARNING_DAYS} days since the security patch. " +
                "Advisories, not Android guarantees or safety limits.",
        )
        Note(
            "Each maps to one check: battery temperature → battery.temperature, " +
                "free storage → storage.internal.free, patch age → device.security_patch. " +
                "Reset restores that check's default only; changes apply to the next audit or Recheck.",
        )
        if (!enabled) Note("Loading saved thresholds…")
        ThresholdControl(
            label = "Battery temperature warning",
            value = thresholds.batteryTemperatureWarningC,
            valueLabel = "${thresholds.batteryTemperatureWarningC} °C",
            defaultValue = DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_WARNING_C,
            defaultLabel = "${DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_WARNING_C} °C",
            range = 30..55,
            enabled = enabled,
        ) { warning ->
            val critical = thresholds.batteryTemperatureCriticalC.coerceAtLeast(warning + 1)
            onChange(
                thresholds.copy(
                    batteryTemperatureWarningC = warning,
                    batteryTemperatureCriticalC = critical,
                ),
            )
        }
        ThresholdControl(
            label = "Battery temperature critical",
            value = thresholds.batteryTemperatureCriticalC,
            valueLabel = "${thresholds.batteryTemperatureCriticalC} °C",
            defaultValue = DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_CRITICAL_C,
            defaultLabel = "${DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_CRITICAL_C} °C",
            range = (thresholds.batteryTemperatureWarningC + 1)..65,
            enabled = enabled,
        ) { critical ->
            onChange(thresholds.copy(batteryTemperatureCriticalC = critical))
        }
        ThresholdControl(
            label = "Free-storage warning",
            value = thresholds.storageWarningPercentFree,
            valueLabel = "${thresholds.storageWarningPercentFree}% free",
            defaultValue = DiagnosticThresholds.DEFAULT_STORAGE_WARNING_PERCENT_FREE,
            defaultLabel = "${DiagnosticThresholds.DEFAULT_STORAGE_WARNING_PERCENT_FREE}% free",
            range = 5..50,
            enabled = enabled,
        ) { warning ->
            val critical = thresholds.storageCriticalPercentFree.coerceAtMost(warning - 1)
            onChange(
                thresholds.copy(
                    storageWarningPercentFree = warning,
                    storageCriticalPercentFree = critical,
                ),
            )
        }
        ThresholdControl(
            label = "Free-storage critical",
            value = thresholds.storageCriticalPercentFree,
            valueLabel = "${thresholds.storageCriticalPercentFree}% free",
            defaultValue = DiagnosticThresholds.DEFAULT_STORAGE_CRITICAL_PERCENT_FREE,
            defaultLabel = "${DiagnosticThresholds.DEFAULT_STORAGE_CRITICAL_PERCENT_FREE}% free",
            range = 1 until thresholds.storageWarningPercentFree,
            enabled = enabled,
        ) { critical ->
            onChange(thresholds.copy(storageCriticalPercentFree = critical))
        }
        ThresholdControl(
            label = "Security-patch warning age",
            value = thresholds.securityPatchWarningDays,
            valueLabel = "${thresholds.securityPatchWarningDays} days",
            defaultValue = DiagnosticThresholds.DEFAULT_SECURITY_PATCH_WARNING_DAYS,
            defaultLabel = "${DiagnosticThresholds.DEFAULT_SECURITY_PATCH_WARNING_DAYS} days",
            range = 90..730,
            enabled = enabled,
        ) { days ->
            onChange(thresholds.copy(securityPatchWarningDays = days))
        }
        TextButton(
            onClick = { onChange(DiagnosticThresholds.DEFAULT) },
            enabled = enabled && !thresholds.isDefault,
            modifier = Modifier.heightIn(min = Sizes.touchTarget),
        ) {
            Text("Reset all thresholds to defaults")
        }
        if (thresholds.isDefault) {
            Note("All advisory thresholds currently match their defaults.")
        }
    }
}

@Composable
private fun ThresholdControl(
    label: String,
    value: Int,
    valueLabel: String,
    defaultValue: Int,
    defaultLabel: String,
    range: IntRange,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            "$valueLabel · default $defaultLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt().coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0),
            enabled = enabled && !range.isEmpty(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            TextButton(
                onClick = { onValueChange((value - 1).coerceIn(range)) },
                enabled = enabled && value > range.first,
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
            ) {
                Text("Decrease")
            }
            TextButton(
                onClick = { onValueChange((value + 1).coerceIn(range)) },
                enabled = enabled && value < range.last,
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
            ) {
                Text("Increase")
            }
            TextButton(
                onClick = { onValueChange(defaultValue.coerceIn(range)) },
                enabled = enabled && value != defaultValue && !range.isEmpty(),
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
            ) {
                Text("Reset")
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.xs),
    )
}

@Composable
private fun StatusDotLabel(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun thermalLevelColor(level: ThermalLevel): Color = when (level) {
    ThermalLevel.NORMAL -> LocalStatusColors.current.success
    ThermalLevel.MODERATE -> LocalStatusColors.current.success
    ThermalLevel.ELEVATED -> LocalStatusColors.current.warning
    ThermalLevel.SEVERE -> LocalStatusColors.current.warning
    ThermalLevel.CRITICAL -> LocalStatusColors.current.critical
    ThermalLevel.UNKNOWN -> MaterialTheme.colorScheme.outline
}

private fun thermalLevelLabel(level: ThermalLevel): String = when (level) {
    ThermalLevel.NORMAL -> "Normal"
    ThermalLevel.MODERATE -> "Light"
    ThermalLevel.ELEVATED -> "Moderate"
    ThermalLevel.SEVERE -> "Severe"
    ThermalLevel.CRITICAL -> "Critical"
    ThermalLevel.UNKNOWN -> "Unknown"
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

/** Which findings the list shows; acknowledged findings stay visible under their own filter. */
private enum class FindingFilter(val label: String) {
    ALL("All"),
    NEEDS_ATTENTION("Needs attention"),
    ACKNOWLEDGED("Acknowledged"),
    IGNORED("Ignored"),
}
