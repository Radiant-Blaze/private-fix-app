package com.privatefix.app.features.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.AuditCheckChange
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.FindingAcknowledgmentState
import com.privatefix.app.domain.diagnostics.IgnoredFinding
import com.privatefix.app.domain.diagnostics.PartialAuditState
import com.privatefix.app.domain.diagnostics.classifyAcknowledgment
import com.privatefix.app.domain.diagnostics.isIgnoredFinding
import com.privatefix.app.domain.diagnostics.overallStatus
import com.privatefix.app.features.health.SystemAuditUiState
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.label
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Sizes
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.launch

private data class DiagnosticCategoryTile(
    val title: String,
    val description: String,
    val category: CheckCategory?,
    val destination: Destination,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private val diagnosticTiles = listOf(
    DiagnosticCategoryTile(
        "Device Monitor",
        "Memory, CPU hardware, storage and thermal pressure.",
        CheckCategory.DEVICE,
        Destination.DeviceMonitor,
        Destination.DeviceMonitor.icon,
    ),
    DiagnosticCategoryTile(
        "Security",
        "Patch level, developer options, access services and administrators.",
        CheckCategory.SECURITY,
        Destination.Security,
        Destination.Security.icon,
    ),
    DiagnosticCategoryTile(
        "Network",
        "Transports, validation, private DNS, proxy and VPN state.",
        CheckCategory.NETWORK,
        Destination.Network,
        Destination.Network.icon,
    ),
    DiagnosticCategoryTile(
        "Applications",
        "Installed packages, signatures, installers and sensitive permissions.",
        CheckCategory.APPLICATIONS,
        Destination.Applications,
        Destination.Applications.icon,
    ),
    DiagnosticCategoryTile(
        "Sensors",
        "Public SensorManager inventory with expandable metadata.",
        CheckCategory.SENSORS,
        Destination.Sensors,
        Destination.Sensors.icon,
    ),
    DiagnosticCategoryTile(
        "MediaProvider",
        "Provider package, version, storage state and documented limits.",
        CheckCategory.MEDIA,
        Destination.MediaProvider,
        Destination.MediaProvider.icon,
    ),
    DiagnosticCategoryTile(
        "Timeline",
        "Saved reports, charging sessions, samples and repair actions.",
        null,
        Destination.Timeline,
        Destination.Timeline.icon,
    ),
    DiagnosticCategoryTile(
        "System Health",
        "The complete audit register, grouped by inspection area.",
        null,
        Destination.SystemHealth,
        Destination.SystemHealth.icon,
    ),
)

private enum class SeverityGroup(val label: String, val status: CheckStatus) {
    CRITICAL("Critical", CheckStatus.CRITICAL),
    WARNING("Warning", CheckStatus.WARNING),
    INFO("Info", CheckStatus.INFORMATIONAL),
    HEALTHY("Healthy", CheckStatus.HEALTHY),
    UNKNOWN("Unavailable", CheckStatus.UNKNOWN),
}

@Composable
fun DiagnosticsScreen(
    state: SystemAuditUiState,
    onRunAudit: () -> Unit,
    onNavigate: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { SettingsRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val acknowledgments by remember(repository) { repository.acknowledgedFindings }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val acknowledgmentsByCheckId = remember(acknowledgments) {
        acknowledgments.associateBy { it.checkId }
    }
    val ignoredFindings by remember(repository) { repository.ignoredFindings }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ignoredByCheckId = remember(ignoredFindings) {
        ignoredFindings.associateBy { it.checkId }
    }
    fun acknowledgmentState(check: DiagnosticCheck): FindingAcknowledgmentState =
        classifyAcknowledgment(check, acknowledgmentsByCheckId[check.id])

    val checks = state.checks
    val ignoredIds = remember(checks, ignoredFindings) {
        checks.asSequence()
            .filter { isIgnoredFinding(it, ignoredByCheckId[it.id]) }
            .map { it.id }
            .toSet()
    }
    val acknowledgedChecks = checks.filter {
        acknowledgmentState(it) == FindingAcknowledgmentState.ACKNOWLEDGED &&
            it.id !in ignoredIds
    }
    val ignoredChecks = checks.filter { it.id in ignoredIds }
    val activeChecks = checks.filterNot {
        acknowledgmentState(it) == FindingAcknowledgmentState.ACKNOWLEDGED ||
            it.id in ignoredIds
    }
    val overall = activeChecks.overallStatus()
    val status = overall.toDiagnosticStatus()
    val healthy = activeChecks.count { it.status == CheckStatus.HEALTHY }
    val info = activeChecks.count { it.status == CheckStatus.INFORMATIONAL }
    val warning = activeChecks.count { it.status == CheckStatus.WARNING }
    val critical = activeChecks.count { it.status == CheckStatus.CRITICAL }
    val unknown = activeChecks.count { it.status == CheckStatus.UNKNOWN }
    val changedSinceAcknowledged = checks.count {
        acknowledgmentState(it) == FindingAcknowledgmentState.CHANGED
    }
    val attentionCount = warning + critical
    var expandedGroups by rememberSaveable {
        mutableStateOf("${SeverityGroup.CRITICAL.name},${SeverityGroup.WARNING.name}")
    }
    var acknowledgedExpanded by rememberSaveable { mutableStateOf(true) }
    var ignoredExpanded by rememberSaveable { mutableStateOf(true) }

    fun isGroupExpanded(group: SeverityGroup): Boolean =
        expandedGroups.split(',').contains(group.name)

    fun toggleGroup(group: SeverityGroup) {
        val current = expandedGroups.split(',').filter { it.isNotBlank() }
        expandedGroups = if (group.name in current) {
            current.filterNot { it == group.name }.joinToString(",")
        } else {
            (current + group.name).joinToString(",")
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
    ) {
        item {
            ScreenHeader(
                title = "Diagnostics",
                subtitle = "Read-only checks. Unsupported results stay unknown.",
            )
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

        item {
            AuditPostureSection(
                hasChecks = checks.isNotEmpty(),
                running = state.isRunning,
                status = status,
                healthy = healthy,
                info = info,
                warning = warning,
                critical = critical,
                unknown = unknown,
                acknowledged = acknowledgedChecks.size,
                changedSinceAcknowledged = changedSinceAcknowledged,
                ignored = ignoredChecks.size,
                lastRunMillis = state.lastRunMillis,
            )
        }

        state.error?.let { message ->
            item {
                Column(Modifier.padding(vertical = Spacing.md)) {
                    Text(
                        text = "Audit error",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "No result was inferred from the failed checks.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRunAudit, enabled = !state.isRunning) {
                        Text("Retry audit")
                    }
                }
            }
        }

        item { SectionDivider() }

        item {
            FindingsSection(
                checks = activeChecks,
                acknowledgedChecks = acknowledgedChecks,
                ignoredChecks = ignoredChecks,
                acknowledgmentState = ::acknowledgmentState,
                ignoredByCheckId = ignoredByCheckId,
                isGroupExpanded = ::isGroupExpanded,
                acknowledgedExpanded = acknowledgedExpanded,
                ignoredExpanded = ignoredExpanded,
                onToggleGroup = ::toggleGroup,
                onToggleAcknowledged = { acknowledgedExpanded = !acknowledgedExpanded },
                onToggleIgnored = { ignoredExpanded = !ignoredExpanded },
                onAcknowledge = { check -> scope.launch { repository.acknowledgeFinding(check) } },
                onUnacknowledge = { check -> scope.launch { repository.unacknowledgeFinding(check.id) } },
                onIgnore = { check -> scope.launch { repository.ignoreFinding(check) } },
                onUnignore = { check -> scope.launch { repository.unignoreFinding(check.id) } },
                running = state.isRunning,
                attentionCount = attentionCount,
            )
        }

        item { SectionDivider() }

        item {
            InspectionAreasSection(
                checks = checks,
                overallStatus = status,
                lastRunMillis = state.lastRunMillis,
                onNavigate = onNavigate,
            )
        }

        if (checks.isEmpty() && !state.isRunning) {
            item {
                Text(
                    text = "No checks yet. Run an audit above.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.lg),
                )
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
            text = "Depth changes how many checks run.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            AuditProfile.entries.forEach { profile ->
                val isSelected = profile == selected
                OutlinedButton(
                    onClick = { onRun(profile) },
                    enabled = !running,
                    shape = MaterialTheme.shapes.small,
                    border = if (isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        null
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Sizes.touchTarget),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = "Run ${profile.label}", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = profile.estimatedDuration,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = if (running) {
                "Running the ${selected.label.lowercase()} audit…"
            } else {
                "${selected.label} selected · ${selected.summary}"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selected == AuditProfile.QUICK) {
            Text(
                text = "Quick skips apps, media and sensors; they stay unavailable, never healthy.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AuditPostureSection(
    hasChecks: Boolean,
    running: Boolean,
    status: DiagnosticStatus,
    healthy: Int,
    info: Int,
    warning: Int,
    critical: Int,
    unknown: Int,
    acknowledged: Int,
    changedSinceAcknowledged: Int,
    ignored: Int,
    lastRunMillis: Long?,
) {
    Column(Modifier.padding(vertical = Spacing.lg)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (hasChecks) "Audit result" else "Not inspected yet",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            StatusDotLabel(label = status.label(), color = statusColor(status))
        }
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = when {
                running && !hasChecks -> "The first audit is running."
                lastRunMillis != null -> "Last checked ${formatDateTime(lastRunMillis)}"
                else -> "No audit timestamp"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (hasChecks) {
            Spacer(Modifier.height(Spacing.md))
            Text(
                text = "Severity distribution of evaluated checks",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Spacing.xs))
            SegmentedCountBar(
                healthy = healthy,
                info = info,
                warning = warning,
                critical = critical,
                unknown = unknown,
            )
            if (acknowledged > 0 || changedSinceAcknowledged > 0 || ignored > 0) {
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = buildString {
                        if (acknowledged > 0) {
                            append("$acknowledged acknowledged · excluded from attention")
                        }
                        if (ignored > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("$ignored ignored on this device")
                        }
                        if (changedSinceAcknowledged > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("$changedSinceAcknowledged changed since acknowledged")
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SegmentedCountBar(
    healthy: Int,
    info: Int,
    warning: Int,
    critical: Int,
    unknown: Int,
) {
    val total = healthy + info + warning + critical + unknown
    val description = "Healthy: $healthy, info: $info, warning: $warning, critical: $critical, unavailable: $unknown"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (total > 0) {
            listOf(
                healthy to LocalStatusColors.current.success,
                info to MaterialTheme.colorScheme.onSurfaceVariant,
                warning to LocalStatusColors.current.warning,
                critical to LocalStatusColors.current.critical,
                unknown to MaterialTheme.colorScheme.outline,
            ).forEach { (count, color) ->
                if (count > 0) {
                    Box(
                        Modifier
                            .weight(count.toFloat())
                            .height(8.dp)
                            .background(color),
                    )
                }
            }
        }
    }
}

@Composable
private fun FindingsSection(
    checks: List<DiagnosticCheck>,
    acknowledgedChecks: List<DiagnosticCheck>,
    ignoredChecks: List<DiagnosticCheck>,
    acknowledgmentState: (DiagnosticCheck) -> FindingAcknowledgmentState,
    ignoredByCheckId: Map<String, IgnoredFinding>,
    isGroupExpanded: (SeverityGroup) -> Boolean,
    acknowledgedExpanded: Boolean,
    ignoredExpanded: Boolean,
    onToggleGroup: (SeverityGroup) -> Unit,
    onToggleAcknowledged: () -> Unit,
    onToggleIgnored: () -> Unit,
    onAcknowledge: (DiagnosticCheck) -> Unit,
    onUnacknowledge: (DiagnosticCheck) -> Unit,
    onIgnore: (DiagnosticCheck) -> Unit,
    onUnignore: (DiagnosticCheck) -> Unit,
    running: Boolean,
    attentionCount: Int,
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
            Text(
                text = if (attentionCount == 1) "1 needs attention" else "$attentionCount need attention",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        if (checks.isEmpty() && acknowledgedChecks.isEmpty()) {
            Text(
                text = if (running) {
                    "No results yet. Findings appear when the audit completes."
                } else {
                    "No checks are available. Run an audit to inspect this device."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        SeverityGroup.entries.forEach { group ->
            val groupChecks = checks.filter { it.status == group.status }
            if (groupChecks.isNotEmpty()) {
                SeverityGroupHeader(
                    title = group.label,
                    count = groupChecks.size,
                    status = group.status.toDiagnosticStatus(),
                    expanded = isGroupExpanded(group),
                    onToggle = { onToggleGroup(group) },
                )
                if (isGroupExpanded(group)) {
                    groupChecks.forEachIndexed { index, check ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        CheckRow(
                            check = check,
                            acknowledgmentState = acknowledgmentState(check),
                            ignored = ignoredByCheckId[check.id],
                            onAcknowledge = { onAcknowledge(check) },
                            onUnacknowledge = { onUnacknowledge(check) },
                            onIgnore = { onIgnore(check) },
                            onUnignore = { onUnignore(check) },
                        )
                    }
                }
            }
        }
        if (acknowledgedChecks.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            SeverityGroupHeader(
                title = "Acknowledged",
                count = acknowledgedChecks.size,
                status = null,
                expanded = acknowledgedExpanded,
                onToggle = onToggleAcknowledged,
            )
            if (acknowledgedExpanded) {
                acknowledgedChecks.forEachIndexed { index, check ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    CheckRow(
                        check = check,
                        acknowledgmentState = FindingAcknowledgmentState.ACKNOWLEDGED,
                        ignored = ignoredByCheckId[check.id],
                        onAcknowledge = { onAcknowledge(check) },
                        onUnacknowledge = { onUnacknowledge(check) },
                        onIgnore = { onIgnore(check) },
                        onUnignore = { onUnignore(check) },
                    )
                }
            }
        }
        if (ignoredChecks.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            SeverityGroupHeader(
                title = "Ignored",
                count = ignoredChecks.size,
                status = null,
                expanded = ignoredExpanded,
                onToggle = onToggleIgnored,
            )
            if (ignoredExpanded) {
                ignoredChecks.forEachIndexed { index, check ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    CheckRow(
                        check = check,
                        acknowledgmentState = acknowledgmentState(check),
                        ignored = ignoredByCheckId[check.id],
                        onAcknowledge = { onAcknowledge(check) },
                        onUnacknowledge = { onUnacknowledge(check) },
                        onIgnore = { onIgnore(check) },
                        onUnignore = { onUnignore(check) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SeverityGroupHeader(
    title: String,
    count: Int,
    status: DiagnosticStatus?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = if (expanded) "Collapse $title findings" else "Expand $title findings",
                onClick = onToggle,
            )
            .heightIn(min = Sizes.touchTarget),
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
        Text(
            text = if (expanded) "Hide" else "Show",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun CheckRow(
    check: DiagnosticCheck,
    acknowledgmentState: FindingAcknowledgmentState,
    ignored: IgnoredFinding?,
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
                    onClickLabel = if (expanded) "Hide check detail" else "Show check detail",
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
                        "${check.severity.label()} severity",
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
                        text = "Acknowledged · excluded from attention",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FindingAcknowledgmentState.CHANGED -> Text(
                        text = "Changed since acknowledged · still needs review",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    FindingAcknowledgmentState.CURRENT -> Unit
                }
                if (isIgnored) {
                    Text(
                        text = "Ignored " +
                            (ignored?.let { formatDateTime(it.ignoredAtMillis) } ?: "previously") +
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
            DetailLine(
                label = "Threshold",
                value = check.threshold ?: "No fixed threshold; this check is informational.",
            )
            DetailLine(
                label = "Limitation",
                value = check.limitation ?: check.availability.label,
            )
            check.expected?.let { expected ->
                DetailLine(label = "Expected", value = expected)
            }
            DetailLine(
                label = "Checked",
                value = formatDateTime(check.timestampMillis),
            )
            DetailLine(
                label = "Availability",
                value = check.availability.label,
            )
            check.recommendation?.let { recommendation ->
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = "Action: $recommendation",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (isIgnored) {
                    OutlinedButton(
                        onClick = onUnignore,
                        modifier = Modifier.heightIn(min = Sizes.touchTarget),
                    ) {
                        Text("Stop ignoring")
                    }
                } else {
                    if (acknowledgmentState == FindingAcknowledgmentState.ACKNOWLEDGED) {
                        OutlinedButton(
                            onClick = onUnacknowledge,
                            modifier = Modifier.heightIn(min = Sizes.touchTarget),
                        ) {
                            Text("Stop acknowledging")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onAcknowledge,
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
private fun InspectionAreasSection(
    checks: List<DiagnosticCheck>,
    overallStatus: DiagnosticStatus,
    lastRunMillis: Long?,
    onNavigate: (Destination) -> Unit,
) {
    Column(Modifier.padding(vertical = Spacing.md)) {
        Text(
            text = "Inspection areas",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .padding(bottom = Spacing.xs)
                .semantics { heading() },
        )
        diagnosticTiles.forEachIndexed { index, tile ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val categoryChecks = tile.category?.let { category ->
                checks.filter { it.category == category }
            }.orEmpty()
            val categoryStatus = when {
                tile.title == "System Health" -> overallStatus
                categoryChecks.isEmpty() -> DiagnosticStatus.NOT_AVAILABLE
                else -> categoryChecks.overallStatus().toDiagnosticStatus()
            }
            val count = if (tile.title == "System Health") checks.size else categoryChecks.size
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = "Open ${tile.title}",
                        onClick = { onNavigate(tile.destination) },
                    )
                    .heightIn(min = Sizes.touchTarget)
                    .padding(vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = tile.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(Spacing.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = tile.title,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = if (count == 0) "No checks" else "$count checks",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusColor(categoryStatus)),
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = categoryStatus.label(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = "›",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (index == diagnosticTiles.lastIndex && lastRunMillis != null) {
                Text(
                    text = "Last checked ${formatDateTime(lastRunMillis)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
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
        Text(
            text = "Started ${formatDateTime(partial.startedAtMillis)} · phase ${partial.phase.replace('_', ' ')}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (partial.completedCategories.isEmpty()) {
                "No category finished before the interruption."
            } else {
                "Finished: ${partial.completedCategories.joinToString { it.label }}"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Resume collects only the missing categories. Missing evidence is not invented.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(
                onClick = onResume,
                enabled = !running,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
            ) {
                Text("Resume audit")
            }
            TextButton(
                onClick = onDismiss,
                enabled = !running,
                modifier = Modifier.heightIn(min = Sizes.touchTarget),
            ) {
                Text("Discard")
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
        Text(
            text = when {
                previousRunMillis == null || diff == null -> "No previous audit"
                !diff.hasChanges -> "No changes"
                else -> "Audit differences"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        previousRunMillis?.let {
            Text(
                text = formatDateTime(it),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        if (previousRunMillis == null || diff == null) {
            return@Column
        }
        val summary = "Compared with ${formatDateTime(previousRunMillis)}: " +
            "${diff.newFindings} new findings, ${diff.resolvedFindings} resolved, " +
            "${diff.worsened} worsened, ${diff.improved} improved, " +
            "${diff.addedChecks} added and ${diff.removedChecks} removed checks."
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { contentDescription = summary },
        )
        if (changes.isEmpty()) {
            Text(
                text = "Statuses and check inventory match the previous completed run.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Profiles add or remove checks; compare the same profile.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            changes.take(8).forEach { change ->
                Text(
                    text = "${change.kind.label} · ${change.name} " +
                        "(${change.previousStatus?.label() ?: "—"} → ${change.currentStatus?.label() ?: "—"})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (changes.size > 8) {
                Text(
                    text = "+${changes.size - 8} more changed checks",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xxs),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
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
