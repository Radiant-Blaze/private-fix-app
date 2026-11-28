package com.privatefix.app.features.repairs

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.LocalSnackbarHostState
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import java.util.Locale
import kotlinx.coroutines.launch

private const val BEFORE_PREFIX = "Before: "
private const val AFTER_PREFIX = "After: "

private enum class RepairRisk(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
}

private enum class RepairImpact(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
}

private enum class RepairReversibility(val label: String) {
    REVERSIBLE("Reversible"),
    MANUAL_REVERT("Manual revert"),
}

private data class RepairRecommendation(
    val id: String,
    val category: String,
    val title: String,
    val problem: String,
    val explanation: String,
    val actionLabel: String,
    val severity: CheckSeverity,
    val intent: Intent?,
    val risk: RepairRisk,
    val impact: RepairImpact,
    val reversibility: RepairReversibility,
    val verification: String,
    val relatedCheckIds: List<String>,
    val oemNote: String? = null,
    val manualOnly: Boolean = true,
)

private data class RepairAuditResult(
    val label: String,
    val detail: String,
    val status: CheckStatus?,
)

private data class OemGuide(
    val family: String,
    val steps: List<String>,
)

@Composable
fun RepairCenterScreen(
    maintenanceActions: List<MaintenanceActionEntity>,
    checks: List<DiagnosticCheck>,
    onRecordAction: (actionId: String, title: String, detail: String, result: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<RepairRecommendation?>(null) }
    val recommendations = remember(context) { repairRecommendations(context) }
    val ranked = remember(recommendations) {
        recommendations.sortedWith(
            compareByDescending<RepairRecommendation> { it.priorityScore() }
                .thenBy { it.title },
        )
    }
    val detected = checks
        .filter {
            it.status == CheckStatus.WARNING ||
                it.status == CheckStatus.CRITICAL ||
                it.status == CheckStatus.UNKNOWN
        }
        .sortedWith(
            compareByDescending<DiagnosticCheck> { it.status == CheckStatus.CRITICAL }
                .thenByDescending { it.severity.ordinal },
        )
        .take(5)
    val grouped = recommendations
        .groupBy { it.category }
        .mapValues { (_, items) ->
            items.sortedByDescending { it.priorityScore() }
        }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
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
                kicker = "GUIDED RESOLUTION",
                title = "Repair Center",
                subtitle = "User-controlled links to Android settings. No automatic repairs.",
            )
        }

        item {
            ConsolePanel(
                accent = if (detected.isEmpty()) {
                    LocalStatusColors.current.success
                } else {
                    LocalStatusColors.current.warning
                },
            ) {
                PanelHeader(
                    kicker = "TRIAGE",
                    title = if (detected.isEmpty()) "No detected problems" else "Needs attention",
                    trailing = {
                        Text(
                            text = "${detected.size}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (detected.isEmpty()) {
                                LocalStatusColors.current.success
                            } else {
                                LocalStatusColors.current.warning
                            },
                        )
                    },
                )
                Spacer(Modifier.height(Spacing.sm))
                if (detected.isEmpty()) {
                    Text(
                        text = "No warning, critical or unknown findings in the latest audit. Routine recommendations are below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    detected.forEachIndexed { index, check ->
                        if (index > 0) Spacer(Modifier.height(Spacing.sm))
                        DetectedProblem(check)
                    }
                    Text(
                        text = "Observations, not proof of malware. Recommendations are separate actions.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )
                }
            }
        }

        item {
            ConsolePanel(accent = MaterialTheme.colorScheme.primary) {
                PanelHeader(
                    kicker = "RANKING",
                    title = "Ranked by risk and impact",
                    trailing = {
                        Text(
                            text = "TOP ${minOf(5, ranked.size)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = "Ranks by risk, impact and latest check severity. Guidance, not a device measurement.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.md))
                ranked.take(5).forEachIndexed { index, item ->
                    if (index > 0) Spacer(Modifier.height(Spacing.sm))
                    RecommendationRow(
                        item = item,
                        audit = auditResultFor(item, checks),
                        rank = index + 1,
                        onClick = { selected = item },
                    )
                }
            }
        }

        grouped.forEach { (category, items) ->
            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = category.uppercase(),
                        title = "${items.size} recommendations",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    items.forEachIndexed { index, item ->
                        if (index > 0) {
                            Spacer(Modifier.height(Spacing.sm))
                        }
                        RecommendationRow(
                            item = item,
                            audit = auditResultFor(item, checks),
                            onClick = { selected = item },
                        )
                    }
                }
            }
        }

        item {
            OemGuidancePanel()
        }

        item {
            ConsolePanel {
                PanelHeader(kicker = "LIMITS", title = "What is not possible")
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = "An ordinary app cannot force-stop MediaProvider, change protected settings or grant itself permissions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Optional ADB commands below are for manual diagnostics; the app never runs them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
                val snackbarHostState = LocalSnackbarHostState.current
                val snackbarScope = rememberCoroutineScope()
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val commands = listOf(
                    "adb logcat -s MediaProvider",
                    "adb shell content query --uri content://media/external/file --projection _id:_display_name",
                    "adb shell dumpsys media.extractor",
                )
                commands.forEach { command ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "Copy command") {
                                clipboard.setPrimaryClip(ClipData.newPlainText("MediaProvider command", command))
                                snackbarScope.launch {
                                    snackbarHostState?.showSnackbar("Command copied")
                                }
                            }
                            .padding(vertical = 3.dp),
                    ) {
                        Text(
                            text = command,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "COPY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        clipboard.setPrimaryClip(ClipData.newPlainText("MediaProvider commands", commands.joinToString("\n")))
                        snackbarScope.launch {
                            snackbarHostState?.showSnackbar("All commands copied")
                        }
                    },
                ) {
                    Text("Copy all commands")
                }
            }
        }

        if (maintenanceActions.isNotEmpty()) {
            item {
                ConsolePanel {
                    PanelHeader(kicker = "HISTORY", title = "Action history")
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "Before/after are recorded strings, not measurements. Older entries have no before-state.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    maintenanceActions.take(8).forEachIndexed { index, action ->
                        if (index > 0) Spacer(Modifier.height(Spacing.md))
                        ActionHistoryRow(
                            action = action,
                            recommendation = recommendations.firstOrNull { it.id == action.actionId },
                            checks = checks,
                        )
                    }
                }
            }
        }
    }

    selected?.let { item ->
        RepairWizardDialog(
            item = item,
            checks = checks,
            onDismiss = { selected = null },
            onOpenSettings = {
                val audit = auditResultFor(item, checks)
                val result = item.intent?.let { intent ->
                    runCatching { context.startActivity(intent) }.fold(
                        onSuccess = { "Opened settings" },
                        onFailure = { error ->
                            if (error is ActivityNotFoundException) {
                                "Settings screen not available"
                            } else {
                                "Could not open settings"
                            }
                        },
                    )
                } ?: "No settings intent"
                val before = buildString {
                    append(BEFORE_PREFIX)
                    append(item.risk.label)
                    append(" risk · ")
                    append(item.impact.label)
                    append(" impact · ")
                    append(item.reversibility.label)
                    append(" · ")
                    append(audit.detail)
                    append(" · ")
                    append(audit.label)
                }
                val after = "$AFTER_PREFIX$result · no automatic re-scan"
                onRecordAction(item.id, item.title, before, after)
                selected = null
            },
        )
    }
}

@Composable
private fun OemGuidancePanel() {
    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    val guide = oemGuide(manufacturer)
    ConsolePanel {
        PanelHeader(
            kicker = "OEM GUIDANCE",
            title = "Background restrictions",
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = "Detected manufacturer: ${manufacturer.ifBlank { "not reported" }}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = guide.family,
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(Spacing.xs))
        guide.steps.forEach { step ->
            Text(
                text = "• $step",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 1.dp),
            )
        }
        NoteText(
            "Vendor menus vary; treat as guidance and confirm the result. No automatic exemption.",
        )
    }
}

@Composable
private fun DetectedProblem(check: DiagnosticCheck) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                text = check.category.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = checkStatusColor(check.status),
            )
            Text(
                text = check.name,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = check.evidence,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = check.status.label(),
            style = MaterialTheme.typography.labelSmall,
            color = checkStatusColor(check.status),
        )
    }
}

@Composable
private fun RecommendationRow(
    item: RepairRecommendation,
    audit: RepairAuditResult,
    onClick: () -> Unit,
    rank: Int? = null,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(Spacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (rank != null) {
                        Text(
                            text = "#$rank",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = Spacing.xs),
                        )
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Text(
                    text = item.problem,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "RISK ${item.risk.label.uppercase()} · IMPACT ${item.impact.label.uppercase()} · ${item.reversibility.label.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = riskColor(item.risk),
                )
                Text(
                    text = "AUDIT · ${audit.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = audit.status?.let { checkStatusColor(it) }
                        ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActionHistoryRow(
    action: MaintenanceActionEntity,
    recommendation: RepairRecommendation?,
    checks: List<DiagnosticCheck>,
) {
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = action.title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatDateTime(action.performedAtMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "BEFORE · ${recordedBefore(action)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "AFTER · ${recordedAfter(action)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val reScan = reScanResult(action, recommendation, checks)
        Text(
            text = "RE-SCAN · ${reScan.label}",
            style = MaterialTheme.typography.labelSmall,
            color = reScan.status?.let { checkStatusColor(it) }
                ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RepairWizardDialog(
    item: RepairRecommendation,
    checks: List<DiagnosticCheck>,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var step by remember(item.id) { mutableStateOf(0) }
    val audit = auditResultFor(item, checks)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    text = "STEP ${step + 1} OF 3 · ${wizardStepLabel(step)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                when (step) {
                    0 -> WizardRiskStep(item)
                    1 -> WizardVerificationStep(item, audit)
                    else -> WizardHandoffStep(item)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (step < 2) step++ else onOpenSettings()
                },
            ) {
                Text(if (step < 2) "Next" else item.actionLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (step > 0) step-- else onDismiss()
                },
            ) {
                Text(if (step > 0) "Back" else "Cancel")
            }
        },
    )
}

@Composable
private fun WizardRiskStep(item: RepairRecommendation) {
    Text(item.problem, style = MaterialTheme.typography.bodyMedium)
    Text(item.explanation, style = MaterialTheme.typography.bodyMedium)
    Text(
        text = "RISK · ${item.risk.label.uppercase()}",
        style = MaterialTheme.typography.labelMedium,
        color = riskColor(item.risk),
    )
    Text(
        text = "IMPACT · ${item.impact.label.uppercase()} · ${item.reversibility.label.uppercase()}",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Severity: ${item.severity.label()}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    recommendationNote(item)
}

@Composable
private fun WizardVerificationStep(item: RepairRecommendation, audit: RepairAuditResult) {
    Text(
        text = "How to verify",
        style = MaterialTheme.typography.titleSmall,
    )
    Text(item.verification, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(Spacing.xs))
    Text(
        text = audit.label,
        style = MaterialTheme.typography.labelMedium,
        color = audit.status?.let { checkStatusColor(it) }
            ?: MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = audit.detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "No re-scan runs when a settings screen opens. This label is from the latest audit; run a new audit to refresh it.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WizardHandoffStep(item: RepairRecommendation) {
    Text(
        text = "This opens an Android settings screen. The app cannot change, verify or revert the setting for you.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = "The handoff is recorded locally with risk, impact and the latest audit state.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    recommendationNote(item)
}

@Composable
private fun recommendationNote(item: RepairRecommendation) {
    item.oemNote?.let { note ->
        Text(
            text = note,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (item.manualOnly) {
        Text(
            text = "MANUAL STEP · no automatic repair",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun riskColor(risk: RepairRisk): Color = when (risk) {
    RepairRisk.LOW -> LocalStatusColors.current.success
    RepairRisk.MEDIUM -> LocalStatusColors.current.warning
    RepairRisk.HIGH -> LocalStatusColors.current.critical
}

private fun wizardStepLabel(step: Int): String = when (step) {
    0 -> "RISK"
    1 -> "VERIFICATION"
    else -> "HANDOFF"
}

private fun RepairRecommendation.priorityScore(): Int =
    risk.ordinal * 10 +
        impact.ordinal * 6 +
        severity.ordinal * 2 +
        if (reversibility == RepairReversibility.MANUAL_REVERT) 1 else 0

private fun checkStatusRank(status: CheckStatus): Int = when (status) {
    CheckStatus.HEALTHY -> 0
    CheckStatus.INFORMATIONAL -> 1
    CheckStatus.UNKNOWN -> 2
    CheckStatus.WARNING -> 3
    CheckStatus.CRITICAL -> 4
}

private fun auditResultFor(
    item: RepairRecommendation,
    checks: List<DiagnosticCheck>,
): RepairAuditResult {
    val matches = checks.filter { it.id in item.relatedCheckIds }
    if (matches.isEmpty()) {
        return RepairAuditResult(
            label = "No matching audit check",
            detail = "No automated check covers this action. Verify manually, then run a new audit.",
            status = null,
        )
    }
    val worst = matches.maxByOrNull { checkStatusRank(it.status) } ?: matches.first()
    return RepairAuditResult(
        label = "Latest audit: ${worst.status.label()}",
        detail = "${worst.name}: ${worst.evidence}",
        status = worst.status,
    )
}

private fun hasAuditAfterHandoff(
    item: RepairRecommendation,
    checks: List<DiagnosticCheck>,
    handoffAtMillis: Long,
): Boolean {
    val matches = checks.filter { it.id in item.relatedCheckIds }
    return matches.isNotEmpty() && matches.all { it.timestampMillis < handoffAtMillis }
}

private data class ReScanResult(
    val label: String,
    val status: CheckStatus?,
)

private fun reScanResult(
    action: MaintenanceActionEntity,
    recommendation: RepairRecommendation?,
    checks: List<DiagnosticCheck>,
): ReScanResult {
    if (recommendation == null) {
        return ReScanResult("No linked audit check", null)
    }
    if (recommendation.relatedCheckIds.isEmpty()) {
        return ReScanResult("No automated check; verify manually", null)
    }
    val current = auditResultFor(recommendation, checks)
    if (hasAuditAfterHandoff(recommendation, checks, action.performedAtMillis)) {
        return ReScanResult("Not re-scanned since handoff; latest audit is older", null)
    }
    val beforeLabel = if (action.detail.startsWith(BEFORE_PREFIX)) {
        action.detail.removePrefix(BEFORE_PREFIX).substringAfterLast(" · ")
    } else {
        null
    }
    val beforeStatus = beforeLabel?.let(::statusFromAuditLabel)
    val currentStatus = current.status
    if (beforeStatus == null || currentStatus == null) {
        return ReScanResult(current.label, currentStatus)
    }
    return when {
        currentStatus == beforeStatus -> ReScanResult(
            "Unchanged · ${currentStatus.label()}",
            currentStatus,
        )

        checkStatusRank(currentStatus) < checkStatusRank(beforeStatus) -> ReScanResult(
            "Improved · ${beforeStatus.label()} → ${currentStatus.label()}",
            currentStatus,
        )

        else -> ReScanResult(
            "Worsened · ${beforeStatus.label()} → ${currentStatus.label()}",
            currentStatus,
        )
    }
}

private fun statusFromAuditLabel(label: String): CheckStatus? = when {
    label.endsWith(": Healthy") -> CheckStatus.HEALTHY
    label.endsWith(": Info") -> CheckStatus.INFORMATIONAL
    label.endsWith(": Warning") -> CheckStatus.WARNING
    label.endsWith(": Critical") -> CheckStatus.CRITICAL
    label.endsWith(": Unknown") -> CheckStatus.UNKNOWN
    else -> null
}

private fun recordedBefore(action: MaintenanceActionEntity): String =
    when {
        action.detail.startsWith(BEFORE_PREFIX) -> action.detail.removePrefix(BEFORE_PREFIX)
        action.detail.isBlank() -> "Not captured"
        else -> "Recorded context: ${action.detail}"
    }

private fun recordedAfter(action: MaintenanceActionEntity): String =
    when {
        action.result.startsWith(AFTER_PREFIX) -> action.result.removePrefix(AFTER_PREFIX)
        action.result.isBlank() -> "Not recorded"
        else -> action.result
    }

private fun oemGuide(manufacturer: String): OemGuide {
    val name = manufacturer.lowercase(Locale.US)
    return when {
        listOf("xiaomi", "redmi", "poco").any { name.contains(it) } -> OemGuide(
            family = "Xiaomi / Redmi / POCO (MIUI or HyperOS)",
            steps = listOf(
                "Settings → Apps → Manage apps → Phone Monitor → Autostart.",
                "Settings → Battery → App battery saver → Phone Monitor → No restrictions.",
                "Lock Phone Monitor in the recent-apps view if background work is still stopped.",
            ),
        )

        name.contains("samsung") -> OemGuide(
            family = "Samsung (One UI)",
            steps = listOf(
                "Settings → Battery → Background usage limits → Never sleeping apps.",
                "Settings → Apps → Phone Monitor → Battery → Unrestricted.",
            ),
        )

        listOf("oppo", "realme", "oneplus").any { name.contains(it) } -> OemGuide(
            family = "OPPO / realme / OnePlus (ColorOS or OxygenOS)",
            steps = listOf(
                "Settings → Battery → App battery management → Phone Monitor.",
                "Allow auto-launch and background activity for Phone Monitor.",
                "Lock Phone Monitor in the recent-apps view.",
            ),
        )

        listOf("vivo", "iqoo").any { name.contains(it) } -> OemGuide(
            family = "vivo / iQOO (Funtouch OS or OriginOS)",
            steps = listOf(
                "Settings → Battery → Background power consumption management → Phone Monitor.",
                "Settings → Apps → Autostart → allow Phone Monitor.",
            ),
        )

        listOf("huawei", "honor").any { name.contains(it) } -> OemGuide(
            family = "Huawei / HONOR (EMUI or MagicOS)",
            steps = listOf(
                "Settings → Battery → App launch → Phone Monitor → Manage manually.",
                "Enable auto-launch, secondary launch and run in background if offered.",
            ),
        )

        name.contains("google") -> OemGuide(
            family = "Google (Android)",
            steps = listOf(
                "Settings → Apps → Phone Monitor → App battery usage → Unrestricted.",
            ),
        )

        else -> OemGuide(
            family = "Android · vendor pages may differ",
            steps = listOf(
                "Settings → Apps → Phone Monitor → Battery → Unrestricted.",
                "Use settings search for autostart or background restrictions if your vendor adds them.",
            ),
        )
    }
}

private fun repairRecommendations(context: Context): List<RepairRecommendation> = listOf(
    RepairRecommendation(
        id = "app_info",
        category = "Application",
        title = "App information",
        problem = "Review this app's Android permissions and notification access.",
        explanation = "Opens the system app info page. No permission changes here.",
        actionLabel = "Open app info",
        severity = CheckSeverity.INFO,
        intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
        risk = RepairRisk.LOW,
        impact = RepairImpact.LOW,
        reversibility = RepairReversibility.REVERSIBLE,
        verification = "Check permissions and notification access, then run a new audit.",
        relatedCheckIds = listOf("apps.sensitive_permissions"),
    ),
    RepairRecommendation(
        id = "battery_settings",
        category = "Battery",
        title = "Battery settings",
        problem = "Review battery saver and charging behavior.",
        explanation = "Android controls battery optimization; the app only opens the system page.",
        actionLabel = "Open battery settings",
        severity = CheckSeverity.INFO,
        intent = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
        risk = RepairRisk.LOW,
        impact = RepairImpact.MEDIUM,
        reversibility = RepairReversibility.REVERSIBLE,
        verification = "Confirm the optional monitor survives a charge cycle; OEM restrictions are not readable.",
        relatedCheckIds = emptyList(),
        oemNote = "Vendor battery pages differ; see the OEM guidance panel.",
    ),
    RepairRecommendation(
        id = "storage_settings",
        category = "Storage",
        title = "Storage settings",
        problem = "Review internal storage pressure.",
        explanation = "System storage shows app and file usage beyond this app's scoped access.",
        actionLabel = "Open storage settings",
        severity = CheckSeverity.MEDIUM,
        intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        risk = RepairRisk.LOW,
        impact = RepairImpact.MEDIUM,
        reversibility = RepairReversibility.REVERSIBLE,
        verification = "Free space and the storage checks refresh on the next audit.",
        relatedCheckIds = listOf("storage.internal.free"),
    ),
    RepairRecommendation(
        id = "accessibility_settings",
        category = "Security",
        title = "Accessibility services",
        problem = "Review services that can observe or control the screen.",
        explanation = "Enabled services have broad control. Review each one in Android settings.",
        actionLabel = "Open accessibility",
        severity = CheckSeverity.HIGH,
        intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        risk = RepairRisk.HIGH,
        impact = RepairImpact.HIGH,
        reversibility = RepairReversibility.MANUAL_REVERT,
        verification = "Confirm only expected services are enabled; the check refreshes on the next audit.",
        relatedCheckIds = listOf("security.accessibility"),
        oemNote = "Vendors add their own accessibility services; review by name, not count.",
    ),
    RepairRecommendation(
        id = "developer_settings",
        category = "Security",
        title = "Developer options",
        problem = "Review USB debugging and developer settings.",
        explanation = "Useful for development; disable it when not in use.",
        actionLabel = "Open developer options",
        severity = CheckSeverity.MEDIUM,
        intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        risk = RepairRisk.MEDIUM,
        impact = RepairImpact.MEDIUM,
        reversibility = RepairReversibility.REVERSIBLE,
        verification = "USB debugging and developer options are rechecked on the next audit.",
        relatedCheckIds = listOf("security.adb", "security.developer_options"),
        oemNote = "Vendor developer pages may group USB debugging differently.",
    ),
    RepairRecommendation(
        id = "security_settings",
        category = "Security",
        title = "Security and privacy",
        problem = "Review the device security patch and privacy controls.",
        explanation = "The app reads some patch metadata but cannot update the device or verify every vendor setting.",
        actionLabel = "Open security settings",
        severity = CheckSeverity.MEDIUM,
        intent = Intent(Settings.ACTION_SECURITY_SETTINGS),
        risk = RepairRisk.MEDIUM,
        impact = RepairImpact.MEDIUM,
        reversibility = RepairReversibility.REVERSIBLE,
        verification = "The patch level and unknown-source state refresh on the next audit.",
        relatedCheckIds = listOf("device.security_patch", "security.unknown_sources"),
        oemNote = "Update availability depends on the device vendor, not this app.",
    ),
    RepairRecommendation(
        id = "overlay_settings",
        category = "Security",
        title = "Display over other apps",
        problem = "Review apps allowed to draw overlays.",
        explanation = "Overlays can obscure the interface. Review each requester in Android settings.",
        actionLabel = "Open overlay access",
        severity = CheckSeverity.HIGH,
        intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()),
        risk = RepairRisk.HIGH,
        impact = RepairImpact.HIGH,
        reversibility = RepairReversibility.MANUAL_REVERT,
        verification = "Confirm the requesters, then run a new audit. Requested access is not proof of a grant.",
        relatedCheckIds = listOf("security.overlay"),
    ),
    RepairRecommendation(
        id = "notification_settings",
        category = "Notifications",
        title = "Notification access",
        problem = "Review notification permission and channel behavior.",
        explanation = "The app requests notification permission only when local alerts are enabled.",
        actionLabel = "Open notification settings",
        severity = CheckSeverity.INFO,
        intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        },
        risk = RepairRisk.LOW,
        impact = RepairImpact.LOW,
        reversibility = RepairReversibility.REVERSIBLE,
        verification = "Notification permission is re-read when the permissions screen resumes; no audit check verifies it.",
        relatedCheckIds = emptyList(),
        oemNote = "Notification channel settings are controlled by Android or the vendor.",
    ),
)
