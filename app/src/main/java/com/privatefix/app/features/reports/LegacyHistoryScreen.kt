package com.privatefix.app.features.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.ConsoleErrorState
import com.privatefix.app.ui.components.LocalSnackbarHostState
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.launch

private enum class LegacyTab(val label: String) { Reports("Reports"), Actions("Repair actions") }

@Composable
fun LegacyHistoryScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LegacyHistoryViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val retentionMonths by viewModel.retentionMonths.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableStateOf(LegacyTab.Reports) }
    var query by rememberSaveable { mutableStateOf("") }
    var dateFilter by rememberSaveable { mutableStateOf(LegacyDateFilter.ALL) }
    var statusFilter by rememberSaveable { mutableStateOf("ALL") }
    var selectedReport by remember { mutableStateOf<ArchivedDiagnosticReportEntity?>(null) }
    var selectedAction by remember { mutableStateOf<ArchivedMaintenanceActionEntity?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var selectedReportIds by remember { mutableStateOf(setOf<Long>()) }
    var selectedActionIds by remember { mutableStateOf(setOf<Long>()) }
    var showBulkDelete by remember { mutableStateOf(false) }
    var showClearArchive by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                exporting = true
                val ok = viewModel.exportCsv(uri)
                exporting = false
                snackbar?.showSnackbar(if (ok) "Legacy CSV exported" else "Export failed")
            }
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar?.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    if (selectedReport != null) {
        val report = selectedReport!!
        ReportDetailScreen(
            report = DiagnosticReportEntity(
                id = report.originalId,
                createdAtMillis = report.createdAtMillis,
                title = report.title,
                overallStatus = report.overallStatus,
                reportJson = report.reportJson,
                reportText = report.reportText,
            ),
            onBack = { selectedReport = null },
            extraActions = {
                Button(
                    onClick = {
                        viewModel.restoreReport(report.archiveId)
                        selectedReport = null
                    },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text("Restore to active history")
                }
            },
        )
        return
    }

    val reportItems = viewModel.reportPages.collectAsLazyPagingItems()
    val actionItems = viewModel.actionPages.collectAsLazyPagingItems()

    // A restored (rememberSaveable) toolbar is pushed into the ViewModel once so a
    // configuration change does not show a filter that the paging flow does not use.
    LaunchedEffect(Unit) {
        viewModel.applyFilters(query, dateFilter, statusFilter)
    }

    val reportsLoading = state.isLoading || reportItems.loadState.refresh is LoadState.Loading
    val actionsLoading = state.isLoading || actionItems.loadState.refresh is LoadState.Loading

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
        item {
            ScreenHeader(
                kicker = "ARCHIVE",
                title = "Legacy history",
                subtitle = "Reports and repair actions older than the retention window. Archival never uploads or deletes.",
            )
        }

        item {
            HistoryTabs(
                labels = LegacyTab.entries.map { it.label },
                selectedIndex = tab.ordinal,
                onSelect = { index -> tab = LegacyTab.entries[index] },
            )
        }

        item {
            HistoryToolbar(
                query = query,
                onQueryChange = {
                    query = it
                    viewModel.setQuery(it)
                },
                searchLabel = "Search archive",
            ) {
                OutlinedButton(
                    onClick = { exportLauncher.launch("phone-monitor-legacy-archive.csv") },
                    enabled = !exporting,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(if (exporting) "Exporting…" else "Export legacy CSV")
                }
                TextButton(onClick = onBack) { Text("Back to reports") }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = "Date",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(LegacyDateFilter.entries) { option ->
                        FilterChip(
                            selected = dateFilter == option,
                            onClick = {
                                dateFilter = option
                                viewModel.setDateFilter(option)
                            },
                            label = { Text(option.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
                if (tab == LegacyTab.Reports) {
                    Text(
                        text = "Status",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(listOf("ALL", "HEALTHY", "WARNING", "CRITICAL", "UNKNOWN")) { option ->
                            FilterChip(
                                selected = statusFilter == option,
                                onClick = {
                                    statusFilter = option
                                    viewModel.setStatusFilter(option)
                                },
                                label = {
                                    Text(
                                        option.lowercase().replaceFirstChar { it.uppercase() },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                },
                            )
                        }
                    }
                }
                Text(
                    text = "${state.totalReports} archived ${if (state.totalReports == 1) "report" else "reports"} · " +
                        "${state.totalActions} archived ${if (state.totalActions == 1) "action" else "actions"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ConsoleDivider()
                Text(
                    text = "Active retention",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(LegacyHistoryViewModel.RETENTION_OPTIONS) { months ->
                        FilterChip(
                            selected = retentionMonths == months,
                            onClick = { viewModel.setRetentionMonths(months) },
                            label = { Text("$months mo") },
                        )
                    }
                }
            }
        }

        item {
            val selectedCount = selectedReportIds.size + selectedActionIds.size
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = {
                            if (tab == LegacyTab.Reports) {
                                selectedReportIds = reportItems.itemSnapshotList.items
                                    .map { it.archiveId }
                                    .toSet()
                            } else {
                                selectedActionIds = actionItems.itemSnapshotList.items
                                    .map { it.archiveId }
                                    .toSet()
                            }
                        },
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("Select visible")
                    }
                    TextButton(
                        onClick = {
                            selectedReportIds = emptySet()
                            selectedActionIds = emptySet()
                        },
                    ) { Text("Clear selection") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = { showBulkDelete = true },
                        enabled = selectedCount > 0,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text("Delete selected ($selectedCount)")
                    }
                    TextButton(
                        onClick = { showClearArchive = true },
                        enabled = state.totalReports + state.totalActions > 0,
                    ) {
                        Text("Clear archive", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (state.error != null) {
            item {
                ConsoleErrorState(message = state.error!!)
            }
        }

        if (tab == LegacyTab.Reports) {
            if (reportItems.itemCount == 0 && reportItems.loadState.refresh !is LoadState.Loading) {
                item {
                    ConsoleEmptyState(
                        title = if (reportsLoading) "Loading archive" else "No archived reports",
                        message = if (reportsLoading) {
                            "Loading archive…"
                        } else {
                            "No archived reports match the filters."
                        },
                    )
                }
            }
            items(
                count = reportItems.itemCount,
                key = reportItems.itemKey { report -> report.archiveId },
            ) { index ->
                reportItems[index]?.let { report ->
                    ArchivedReportRow(
                        report = report,
                        selected = report.archiveId in selectedReportIds,
                        onSelectedChange = { checked ->
                            selectedReportIds = selectedReportIds.toggle(report.archiveId, checked)
                        },
                        onClick = { selectedReport = report },
                    )
                }
            }
        } else {
            if (actionItems.itemCount == 0 && actionItems.loadState.refresh !is LoadState.Loading) {
                item {
                    ConsoleEmptyState(
                        title = if (actionsLoading) "Loading archive" else "No archived repair actions",
                        message = if (actionsLoading) {
                            "Loading archive…"
                        } else {
                            "No archived repair actions match the filters."
                        },
                    )
                }
            }
            items(
                count = actionItems.itemCount,
                key = actionItems.itemKey { action -> action.archiveId },
            ) { index ->
                actionItems[index]?.let { action ->
                    ArchivedActionRow(
                        action = action,
                        selected = action.archiveId in selectedActionIds,
                        onSelectedChange = { checked ->
                            selectedActionIds = selectedActionIds.toggle(action.archiveId, checked)
                        },
                        onClick = { selectedAction = action },
                    )
                }
            }
        }
    }

    if (showBulkDelete) {
        val reportIds = selectedReportIds
        val actionIds = selectedActionIds
        AlertDialog(
            onDismissRequest = { showBulkDelete = false },
            title = { Text("Delete selected archive items?") },
            text = {
                Text(
                    "Permanently removes ${reportIds.size} report(s) and " +
                        "${actionIds.size} repair action(s) from the local archive. " +
                        "Active history is unaffected. This cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBulkDelete = false
                        viewModel.deleteSelected(reportIds, actionIds)
                        selectedReportIds = emptySet()
                        selectedActionIds = emptySet()
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDelete = false }) { Text("Cancel") }
            },
        )
    }

    if (showClearArchive) {
        AlertDialog(
            onDismissRequest = { showClearArchive = false },
            title = { Text("Clear the entire archive?") },
            text = {
                Text(
                    "Permanently deletes every archived report and repair action. " +
                        "Active history and backup files are unaffected. This cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearArchive = false
                        viewModel.clearArchive()
                        selectedReportIds = emptySet()
                        selectedActionIds = emptySet()
                    },
                ) { Text("Clear archive", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearArchive = false }) { Text("Cancel") }
            },
        )
    }

    selectedAction?.let { action ->
        AlertDialog(
            onDismissRequest = { selectedAction = null },
            title = { Text(action.title.ifBlank { action.actionId }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Action: ${action.actionId}")
                    Text("Performed: ${formatDateTime(action.performedAtMillis)}")
                    Text("Detail: ${action.detail}")
                    Text("Result: ${action.result}")
                    Text("Original ID: ${action.originalId}")
                    Text("Archived: ${formatDateTime(action.archivedAtMillis)}")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.restoreAction(action.archiveId)
                        selectedAction = null
                    },
                ) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { selectedAction = null }) { Text("Close") }
            },
        )
    }
}

private fun Set<Long>.toggle(id: Long, selected: Boolean): Set<Long> =
    if (selected) this + id else this - id

@Composable
private fun ArchivedReportRow(
    report: ArchivedDiagnosticReportEntity,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected, onCheckedChange = onSelectedChange)
            Text(
                text = report.title.ifBlank { "Audit report" },
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            ArchivedStatusLabel(report.overallStatus)
            Spacer(Modifier.width(Spacing.xs))
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "${formatDateTime(report.createdAtMillis)} · original #${report.originalId}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.xs),
        )
        Text(
            text = "Archived ${formatDateTime(report.archivedAtMillis)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.xs),
        )
        Spacer(Modifier.height(Spacing.sm))
        ConsoleDivider()
    }
}

@Composable
private fun ArchivedStatusLabel(status: String) {
    val color = when (status.uppercase()) {
        "HEALTHY", "NORMAL" -> LocalStatusColors.current.success
        "WARNING" -> LocalStatusColors.current.warning
        "CRITICAL" -> LocalStatusColors.current.critical
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(Spacing.xs))
        Text(
            text = status.lowercase().replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

@Composable
private fun ArchivedActionRow(
    action: ArchivedMaintenanceActionEntity,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected, onCheckedChange = onSelectedChange)
            Text(
                text = action.title.ifBlank { action.actionId },
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "${formatDateTime(action.performedAtMillis)} · ${action.result}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.xs),
        )
        Text(
            text = "Archived ${formatDateTime(action.archivedAtMillis)} · original #${action.originalId}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.xs),
        )
        Spacer(Modifier.height(Spacing.sm))
        ConsoleDivider()
    }
}
