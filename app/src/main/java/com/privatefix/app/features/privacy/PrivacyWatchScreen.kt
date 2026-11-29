package com.privatefix.app.features.privacy

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.privatefix.app.core.privacy.GpsAuditItem
import com.privatefix.app.core.privacy.GpsExtractionStatus
import com.privatefix.app.core.privacy.GpsJournalAction
import com.privatefix.app.core.privacy.GpsStripJournalEntry
import com.privatefix.app.core.privacy.GpsStripResult
import com.privatefix.app.core.privacy.GpsStripSupport
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.domain.privacy.AppChange
import com.privatefix.app.domain.privacy.AppChangeKind
import com.privatefix.app.domain.privacy.PrivacyMaintenanceDigest
import com.privatefix.app.ui.components.ActionButton
import com.privatefix.app.ui.components.ActionButtonStyle
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.ConsoleErrorState
import com.privatefix.app.ui.components.ConsoleLoadingState
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing

/**
 * Standalone Privacy Watch screen. It takes no navigation callbacks: the orchestrator
 * only needs to add a route that calls `PrivacyWatchScreen()`.
 */
@Composable
fun PrivacyWatchScreen(
    modifier: Modifier = Modifier,
    viewModel: PrivacyWatchViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val treePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) viewModel.onTreeSelected(uri) }

    LaunchedEffect(Unit) { viewModel.ensureLoaded() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = "Privacy Watch",
                subtitle = "Local app-change review, a folder-bounded GPS audit and a " +
                    "maintenance digest. Nothing is uploaded.",
                kicker = "Privacy",
            )
        }

        item(key = "digest") {
            DigestPanel(state.digest)
        }

        item(key = "app-watch") {
            AppWatchPanel(
                state = state,
                onRefresh = viewModel::refreshApps,
                onAcknowledge = viewModel::acknowledgeBaseline,
                onDismissNotice = viewModel::dismissNotice,
            )
        }

        item(key = "gps-header") {
            GpsAuditPanel(
                state = state,
                onChooseFolder = { treePicker.launch(null) },
                onRescan = viewModel::scanTree,
                onSelectAll = viewModel::selectAllGps,
                onClearSelection = viewModel::clearGpsSelection,
                onStripSelected = viewModel::stripSelected,
                onCancelStrip = viewModel::cancelStripping,
                onDismissNotice = viewModel::dismissNotice,
            )
        }

        items(
            items = state.gpsFiles,
            key = { item -> "gps-${item.uriString}" },
        ) { item ->
            GpsImageRow(
                item = item,
                selected = item.uriString in state.gpsSelectedUris,
                busy = state.isScanning || state.isStripping || state.isSourceActionRunning,
                verifiedCopyName = state.verifiedCopyBySource[item.uriString]?.let { outputUri ->
                    state.journal.firstOrNull { it.outputUri == outputUri }?.outputName
                },
                onToggle = { viewModel.toggleGpsSelection(item.uriString) },
                onReplace = { viewModel.requestReplaceSource(item.uriString) },
                onDelete = { viewModel.requestDeleteSource(item.uriString) },
            )
        }

        if (state.stripResults.isNotEmpty()) {
            item(key = "strip-results") {
                StripResultsPanel(state.stripResults)
            }
        }

        if (state.journal.isNotEmpty()) {
            item(key = "journal") {
                JournalPanel(
                    entries = state.journal,
                    rollbackableIds = state.rollbackableEntryIds,
                    busy = state.isSourceActionRunning,
                    onRollback = viewModel::requestRollback,
                )
            }
        }
    }

    state.pendingDeleteSource?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPendingSourceAction,
            title = { Text("Delete original?") },
            text = {
                Text(
                    "\"${target.name}\" will be permanently deleted by the document provider. " +
                        "A verified GPS-free copy exists, but this deletion cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDeleteSource) {
                    Text("Delete original")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPendingSourceAction) {
                    Text("Cancel")
                }
            },
        )
    }

    state.pendingReplaceSource?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPendingSourceAction,
            title = { Text("Replace original?") },
            text = {
                Text(
                    "\"${target.name}\" will be overwritten with the verified GPS-free copy. " +
                        "The app re-reads the original afterwards and reports a failure without " +
                        "claiming success if GPS tags remain.",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmReplaceSource) {
                    Text("Replace original")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPendingSourceAction) {
                    Text("Cancel")
                }
            },
        )
    }

    state.pendingRollbackEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPendingSourceAction,
            title = { Text("Remove GPS-free copy?") },
            text = {
                Text(
                    "The copy \"${entry.outputName ?: "unnamed"}\" created in this journal will " +
                        "be deleted. The original image was not modified by the copy step.",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmRollbackOutput) {
                    Text("Remove copy")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPendingSourceAction) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun DigestPanel(digest: PrivacyMaintenanceDigest?) {
    ConsolePanel {
        PanelHeader(kicker = "Maintenance digest", title = digest?.headline ?: "Local summary")
        if (digest == null) {
            ConsoleLoadingState("Reading the latest stored report and watchlist.")
            return@ConsolePanel
        }
        Text(
            text = "Derived from the latest stored audit report, app watch changes and this " +
                "session's GPS review. No new collection and no notifications.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        digest.reportAtMillis?.let { timestamp ->
            Text(
                text = "Latest completed report: ${formatDateTime(timestamp)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        digest.lines.forEach { line ->
            Text(
                text = "· $line",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        if (digest.appChanges > 0 || digest.gpsTaggedFiles > 0) {
            Text(
                text = "Items marked for review are local observations, not malware verdicts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
    }
}

@Composable
private fun AppWatchPanel(
    state: PrivacyWatchUiState,
    onRefresh: () -> Unit,
    onAcknowledge: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    ConsolePanel {
        PanelHeader(
            kicker = "Permission-free inventory",
            title = "App watch",
            trailing = {
                TextButton(onClick = onRefresh, enabled = !state.isRefreshing) {
                    Text(if (state.isRefreshing) "Refreshing…" else "Refresh")
                }
            },
        )
        when {
            state.isRefreshing && state.inventory.isEmpty() ->
                ConsoleLoadingState("Reading installed app metadata.")
            state.appError != null ->
                ConsoleErrorState(message = state.appError, onRetry = onRefresh)
            state.changes == null -> {
                ConsoleEmptyState(
                    title = "No baseline yet",
                    message = "Refresh the inventory, review the current app metadata, then set " +
                        "a baseline. Only install metadata is stored locally.",
                    actionLabel = "Set baseline",
                    onAction = onAcknowledge,
                )
            }
            else -> {
                val changes = state.changes
                Text(
                    text = changes.summary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                val captured = state.baseline?.capturedAtMillis?.let { formatDateTime(it) }
                NoteText(
                    "Baseline: ${state.baseline?.apps?.size ?: 0} app(s)" +
                        (captured?.let { " · captured $it" } ?: "") +
                        ". Current inventory: ${state.inventory.size} app(s).",
                )
                state.previousBaseline?.let { previous ->
                    NoteText(
                        "Previous baseline kept for comparison: ${previous.apps.size} app(s).",
                    )
                }
                NoteText(
                    "The inventory follows the app's declared package visibility. A removal can " +
                        "mean uninstalled, disabled, or outside that scope; a signing or installer " +
                        "difference is a review signal, not a malware verdict.",
                )
                if (changes.baselineTruncated) {
                    NoteText(
                        "The baseline is bounded and stores fewer apps than the device; " +
                            "apps that did not fit are not reported as added or removed.",
                    )
                }
                if (changes.changes.isNotEmpty()) {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "Changes",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    changes.changes.take(MAX_APP_CHANGES).forEach { change ->
                        Spacer(Modifier.height(Spacing.sm))
                        ConsoleDivider()
                        Spacer(Modifier.height(Spacing.sm))
                        AppChangeRow(change)
                    }
                    if (changes.changes.size > MAX_APP_CHANGES) {
                        NoteText(
                            "${changes.changes.size - MAX_APP_CHANGES} more change(s) are not " +
                                "listed on screen. The full set is still counted above.",
                        )
                    }
                }
                if (changes.unverifiedFieldCount > 0) {
                    NoteText(
                        "${changes.unverifiedFieldCount} field(s) could not be compared because " +
                            "one side had no metadata. Missing metadata is never treated as a change.",
                    )
                }
                Spacer(Modifier.height(Spacing.sm))
                ActionButton(
                    label = if (state.baseline == null) "Set baseline" else "Update baseline",
                    onClick = onAcknowledge,
                    style = ActionButtonStyle.Primary,
                )
            }
        }
        state.notice?.let { notice ->
            Spacer(Modifier.height(Spacing.sm))
            Text(text = notice, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismissNotice) { Text("Dismiss") }
        }
    }
}

@Composable
private fun AppChangeRow(change: AppChange) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = change.label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when (change.kind) {
                    AppChangeKind.ADDED -> "Added"
                    AppChangeKind.REMOVED -> "Removed"
                    AppChangeKind.CHANGED -> when {
                        !change.isConfirmedChange -> "Unverified"
                        change.isHighPriority -> "Review"
                        else -> "Changed"
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (change.isHighPriority) {
                    LocalStatusColors.current.warning
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Text(
            text = change.packageName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(text = change.summary, style = MaterialTheme.typography.bodyMedium)
        change.unverifiedNote?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GpsAuditPanel(
    state: PrivacyWatchUiState,
    onChooseFolder: () -> Unit,
    onRescan: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onStripSelected: () -> Unit,
    onCancelStrip: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    ConsolePanel {
        PanelHeader(
            kicker = "Bounded SAF scan",
            title = "GPS photo audit",
            trailing = {
                TextButton(onClick = onChooseFolder) { Text("Choose folder") }
            },
        )
        if (state.treeUri == null) {
            ConsoleEmptyState(
                title = "No folder selected",
                message = "Pick a folder with the system picker. Only image files under that " +
                    "folder are listed; nothing outside it is read.",
                actionLabel = "Choose folder",
                onAction = onChooseFolder,
            )
            return@ConsolePanel
        }

        val grantText = when {
            !state.treeWritable -> "read-only"
            state.treeGrantPersisted -> "read/write, persisted until revoked"
            else -> "read/write for this session only"
        }
        Text(
            text = "Folder grant: $grantText. The scan stops at 300 images, depth 8 and " +
                "2000 entries.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ActionButton(
                label = if (state.isScanning) "Scanning…" else "Rescan",
                onClick = onRescan,
                style = ActionButtonStyle.Tonal,
            )
            ActionButton(
                label = "Select all GPS",
                onClick = onSelectAll,
                style = ActionButtonStyle.Outlined,
            )
            ActionButton(
                label = "Clear",
                onClick = onClearSelection,
                style = ActionButtonStyle.Text,
            )
        }

        if (state.isScanning) {
            Spacer(Modifier.height(Spacing.sm))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            NoteText(
                "Inspected ${state.scanInspected} of ${state.scanTotal} image(s).",
            )
        }

        state.gpsSummary?.let { summary ->
            Spacer(Modifier.height(Spacing.sm))
            Text(text = summary.summary, style = MaterialTheme.typography.bodyMedium)
        }
        if (state.gpsScanTruncated) {
            NoteText("The scan stopped at the safety limit; only listed files were inspected.")
        }
        state.gpsError?.let { error ->
            Spacer(Modifier.height(Spacing.sm))
            ConsoleErrorState(message = error, onRetry = onRescan)
        }
        state.gpsNotice?.let { notice ->
            Spacer(Modifier.height(Spacing.sm))
            Text(text = notice, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismissNotice) { Text("Dismiss") }
        }

        Spacer(Modifier.height(Spacing.sm))
        ActionButton(
            label = if (state.isStripping) {
                "Creating copies… ${state.stripCompleted}/${state.stripTotal}"
            } else {
                "Create GPS-free copy (${state.selectedGpsCount})"
            },
            onClick = onStripSelected,
            style = ActionButtonStyle.Primary,
        )
        if (state.isStripping) {
            Spacer(Modifier.height(Spacing.sm))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            TextButton(onClick = onCancelStrip) { Text("Cancel stripping") }
        }
        NoteText(
            "Only ${GpsStripSupport.STRIP_EXTENSIONS.sorted().joinToString(", ")} copies can " +
                "be rewritten by the platform EXIF writer. Other formats are inspected but " +
                "cannot be stripped. Output copies are re-read before they are offered for " +
                "source replacement or deletion.",
        )
    }
}

@Composable
private fun GpsImageRow(
    item: GpsAuditItem,
    selected: Boolean,
    busy: Boolean,
    verifiedCopyName: String?,
    onToggle: () -> Unit,
    onReplace: () -> Unit,
    onDelete: () -> Unit,
) {
    val statusColor = when (item.status) {
        GpsExtractionStatus.COORDINATES -> LocalStatusColors.current.warning
        GpsExtractionStatus.GPS_TAGS_ONLY -> LocalStatusColors.current.warning
        GpsExtractionStatus.NO_GPS -> LocalStatusColors.current.success
        GpsExtractionStatus.UNREADABLE,
        GpsExtractionStatus.UNSUPPORTED_FORMAT,
        GpsExtractionStatus.PROVIDER_ERROR -> LocalStatusColors.current.critical
        GpsExtractionStatus.PENDING,
        GpsExtractionStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    ConsolePanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggle() },
                enabled = item.hasGpsTags && !busy,
            )
            Column(Modifier.weight(1f)) {
                Text(text = item.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = item.statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                )
            }
        }
        item.locationText?.let { location ->
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Latitude, longitude: $location",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
        }
        item.detail?.let { detail ->
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (verifiedCopyName != null && item.hasGpsTags) {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Verified copy: $verifiedCopyName",
                style = MaterialTheme.typography.bodySmall,
                color = LocalStatusColors.current.success,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                TextButton(onClick = onReplace, enabled = !busy) {
                    Text("Replace original")
                }
                TextButton(onClick = onDelete, enabled = !busy) {
                    Text("Delete original")
                }
            }
        } else if (item.hasGpsTags && !GpsStripSupport.canStrip(item.name)) {
            Text(
                text = "Audit only: this format cannot be rewritten.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StripResultsPanel(results: List<GpsStripResult>) {
    ConsolePanel {
        PanelHeader(kicker = "Verification", title = "GPS-free copies")
        results.take(MAX_STRIP_RESULTS).forEachIndexed { index, result ->
            if (index > 0) {
                Spacer(Modifier.height(Spacing.sm))
                ConsoleDivider()
                Spacer(Modifier.height(Spacing.sm))
            }
            Text(
                text = result.sourceName,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = if (result.verified) "Verified GPS-free" else result.outcome.name
                    .lowercase()
                    .replace('_', ' '),
                style = MaterialTheme.typography.labelMedium,
                color = if (result.verified) {
                    LocalStatusColors.current.success
                } else {
                    LocalStatusColors.current.warning
                },
            )
            Text(
                text = result.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (results.size > MAX_STRIP_RESULTS) {
            NoteText("${results.size - MAX_STRIP_RESULTS} more result(s) are not listed.")
        }
    }
}

@Composable
private fun JournalPanel(
    entries: List<GpsStripJournalEntry>,
    rollbackableIds: Set<String>,
    busy: Boolean,
    onRollback: (GpsStripJournalEntry) -> Unit,
) {
    val recent = entries.asReversed()
    ConsolePanel {
        PanelHeader(
            kicker = "Rollback journal",
            title = "Recent GPS operations",
            trailing = { Text("${entries.size} kept") },
        )
        if (recent.isEmpty()) {
            ConsoleEmptyState(
                title = "No journal entries",
                message = "Verified copies and explicit source actions are recorded here. " +
                    "Journal entries never store coordinates.",
            )
        } else {
            recent.take(MAX_JOURNAL_ROWS).forEachIndexed { index, entry ->
                if (index > 0) {
                    Spacer(Modifier.height(Spacing.sm))
                    ConsoleDivider()
                    Spacer(Modifier.height(Spacing.sm))
                }
                Text(text = entry.sourceName, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = journalActionText(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.verified) {
                        LocalStatusColors.current.success
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (entry.id in rollbackableIds) {
                    TextButton(onClick = { onRollback(entry) }, enabled = !busy) {
                        Text("Remove copy")
                    }
                }
            }
            if (recent.size > MAX_JOURNAL_ROWS) {
                NoteText("${recent.size - MAX_JOURNAL_ROWS} older journal entries are not listed.")
            }
        }
    }
}

private fun journalActionText(entry: GpsStripJournalEntry): String = when (entry.action) {
    GpsJournalAction.COPY -> {
        val suffix = if (entry.verified) " · verified GPS-free" else " · unverified"
        "Copy created: ${entry.outputName ?: "unnamed"}$suffix"
    }
    GpsJournalAction.REPLACE_SOURCE -> {
        val suffix = if (entry.verified) " · verified" else " · unverified"
        "Original replaced with the verified copy$suffix"
    }
    GpsJournalAction.DELETE_SOURCE ->
        "Original deleted after the verified copy was confirmed"
    GpsJournalAction.ROLLBACK_OUTPUT ->
        "GPS-free copy removed; the original was not modified"
}

private const val MAX_APP_CHANGES = 60
private const val MAX_STRIP_RESULTS = 10
private const val MAX_JOURNAL_ROWS = 10
