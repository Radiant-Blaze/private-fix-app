package com.privatefix.app.features.reports

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.privatefix.app.core.utils.ReportRedactor
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.backup.BackupCrypto
import com.privatefix.app.data.backup.BackupRepository
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.HistorySearchHit
import com.privatefix.app.data.repositories.HistorySearchKind
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.CheckSelectionKey
import com.privatefix.app.domain.ReportCheck
import com.privatefix.app.domain.ReportExporter
import com.privatefix.app.domain.ReportFormat
import com.privatefix.app.domain.ReportGenerator
import com.privatefix.app.domain.ReportPreset
import com.privatefix.app.domain.ReportPresetCodec
import com.privatefix.app.domain.ReportRedactionPreview
import com.privatefix.app.domain.ReportTemplate
import com.privatefix.app.domain.SelectableReportCheck
import com.privatefix.app.domain.buildDiffReport
import com.privatefix.app.domain.ReportDigest
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.isPartialAuditRecord
import com.privatefix.app.domain.readReportScope
import com.privatefix.app.domain.selectableChecks
import com.privatefix.app.domain.toDigest
import com.privatefix.app.domain.filterReports
import com.privatefix.app.domain.ReportFilter
import com.privatefix.app.domain.ReportSort
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.components.ChartStat
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.LocalSnackbarHostState
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.components.StatusPill
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import com.privatefix.app.ui.WindowWidthClass
import com.privatefix.app.ui.rememberWindowWidthClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ReportSection(val label: String) {
    LIBRARY("Library"),
    SEARCH("Search"),
    COMPARE("Compare"),
    BACKUP("Backup"),
}

private enum class ReportDateFilter(val label: String) {
    ALL("All time"),
    LAST_30_DAYS("Last 30 days"),
    LAST_YEAR("Last 12 months"),
    OLDER("Older");

    fun matches(createdAtMillis: Long, now: Long): Boolean = when (this) {
        ALL -> true
        LAST_30_DAYS -> createdAtMillis >= now - 30L * DAY_MILLIS
        LAST_YEAR -> createdAtMillis >= now - 365L * DAY_MILLIS
        OLDER -> createdAtMillis < now - 365L * DAY_MILLIS
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    }
}

/**
 * One toolbar for the reports area: section tabs first, then the single primary
 * action, the record count and the archive link. No duplicate toolbars below.
 */
@Composable
private fun ReportsToolbar(
    section: ReportSection,
    onSectionChange: (ReportSection) -> Unit,
    reportCount: Int,
    onRunAudit: () -> Unit,
    onOpenLegacy: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        TabRow(
            selectedTabIndex = section.ordinal,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            ReportSection.entries.forEach { option ->
                Tab(
                    selected = section == option,
                    onClick = { onSectionChange(option) },
                    text = { Text(option.label, maxLines = 1) },
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onRunAudit,
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Run new audit")
            }
            Text(
                text = "$reportCount local reports",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenLegacy) {
                Text("Legacy history")
            }
        }
    }
}

/** Shared search + action row used by the report library and the legacy archive. */
@Composable
internal fun HistoryToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    searchLabel: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text(searchLabel) },
            singleLine = true,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                )
            },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

/** Shared tab row so Reports and Legacy History use the same navigation control. */
@Composable
internal fun HistoryTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    TabRow(
        selectedTabIndex = selectedIndex,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        labels.forEachIndexed { index, label ->
            Tab(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                text = { Text(label, maxLines = 1) },
            )
        }
    }
}

@Composable
fun ReportsScreen(
    reports: List<DiagnosticReportEntity>,
    onRunAudit: () -> Unit,
    onOpenReport: (Long) -> Unit,
    onOpenLegacy: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val wide = rememberWindowWidthClass() == WindowWidthClass.Expanded
    var selectedReportId by rememberSaveable { mutableStateOf<Long?>(null) }
    val selectedReport = reports.firstOrNull { it.id == selectedReportId }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ReportFilter.ALL) }
    var dateFilter by rememberSaveable { mutableStateOf(ReportDateFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(ReportSort.NEWEST) }
    val digestById = remember(reports) { reports.associate { it.id to it.toDigest() } }
    val visibleReports = remember(reports, digestById, query, filter, sort, dateFilter) {
        val base = filterReports(reports, digestById, query, filter, sort)
        val now = System.currentTimeMillis()
        base.filter { dateFilter.matches(it.createdAtMillis, now) }
    }
    val context = LocalContext.current
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val presetStore = remember(context) { ReportPresetStore(context) }
    var presets by remember { mutableStateOf(presetStore.load()) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showManagePresetsDialog by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(ReportSection.LIBRARY) }

    fun applyPreset(preset: ReportPreset) {
        query = preset.query
        filter = preset.filter
        sort = preset.sort
        dateFilter = ReportDateFilter.ALL
    }

    fun savePreset(rawName: String) {
        val name = rawName.trim().take(ReportPresetCodec.MAX_NAME_LENGTH)
            .ifBlank { "View ${presets.size + 1}" }
        val replacing = presets.any { it.name.equals(name, ignoreCase = true) }
        if (!replacing && presets.size >= ReportPresetCodec.MAX_PRESETS) {
            scope.launch {
                snackbar?.showSnackbar(
                    "Remove a saved view first (limit ${ReportPresetCodec.MAX_PRESETS}).",
                )
            }
            return
        }
        val updated = presets.filterNot { it.name.equals(name, ignoreCase = true) } +
            ReportPreset(name = name, query = query, filter = filter, sort = sort)
        presets = updated
        presetStore.save(updated)
        scope.launch { snackbar?.showSnackbar("Saved view “$name”") }
    }

    fun deletePreset(name: String) {
        val updated = presets.filterNot { it.name.equals(name, ignoreCase = true) }
        presets = updated
        presetStore.save(updated)
    }

    Row(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(if (wide) 0.55f else 1f)
                .fillMaxHeight(),
        ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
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
                kicker = "EVIDENCE",
                title = "Report library",
                subtitle = "Local audit records: category breakdown, evidence and recommendations. " +
                    "Exports go only to a document you choose.",
            )
        }

        item {
            ReportsToolbar(
                section = section,
                onSectionChange = { section = it },
                reportCount = reports.size,
                onRunAudit = onRunAudit,
                onOpenLegacy = onOpenLegacy,
            )
        }

        when (section) {
            ReportSection.LIBRARY -> {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("Search reports") },
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            FilterChip(
                                selected = sort == ReportSort.NEWEST,
                                onClick = { sort = ReportSort.NEWEST },
                                label = { Text("Newest") },
                            )
                            FilterChip(
                                selected = sort == ReportSort.OLDEST,
                                onClick = { sort = ReportSort.OLDEST },
                                label = { Text("Oldest") },
                            )
                            FilterChip(
                                selected = sort == ReportSort.SEVERITY,
                                onClick = { sort = ReportSort.SEVERITY },
                                label = { Text("Severity") },
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(ReportDateFilter.entries) { option ->
                                FilterChip(
                                    selected = dateFilter == option,
                                    onClick = { dateFilter = option },
                                    label = { Text(option.label, maxLines = 1, softWrap = false) },
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(ReportFilter.entries) { option ->
                                FilterChip(
                                    selected = filter == option,
                                    onClick = { filter = option },
                                    label = {
                                        Text(option.label, maxLines = 1, softWrap = false)
                                    },
                                )
                            }
                        }
                        Text(
                            text = "Saved views store only search text, filter and sort order on this device.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(presets, key = { it.name }) { preset ->
                                FilterChip(
                                    selected = preset.query == query &&
                                        preset.filter == filter &&
                                        preset.sort == sort,
                                    onClick = { applyPreset(preset) },
                                    label = { Text(preset.name, maxLines = 1, softWrap = false) },
                                )
                            }
                            item {
                                TextButton(onClick = { showSavePresetDialog = true }) {
                                    Text("Save current view")
                                }
                            }
                            if (presets.isNotEmpty()) {
                                item {
                                    TextButton(onClick = { showManagePresetsDialog = true }) {
                                        Text("Manage")
                                    }
                                }
                            }
                        }
                    }
                }

                if (reports.isEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth()) {
                            ConsoleEmptyState(
                                title = "No reports yet",
                                message = "Run a full audit to create the first local report; counts, evidence and recommendations replace the raw text.",
                            )
                        }
                    }
                }

                if (visibleReports.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "Reports",
                            hint = "${visibleReports.size} of ${reports.size}",
                        )
                    }
                }

                items(visibleReports, key = { it.id }) { report ->
                    val digest = remember(report.reportJson) { report.toDigest() }
                    ReportLibraryRow(
                        report = report,
                        digest = digest,
                        onClick = {
                            if (wide) selectedReportId = report.id else onOpenReport(report.id)
                        },
                    )
                }

                if (reports.isNotEmpty() && visibleReports.isEmpty()) {
                    item {
                        ConsoleEmptyState(
                            title = "No matches",
                            message = "No reports match the search or filter. Clear the search or choose another status.",
                        )
                    }
                }
            }

            ReportSection.SEARCH -> item {
                HistorySearchPanel(
                    onOpenReport = { reportId ->
                        if (wide) selectedReportId = reportId else onOpenReport(reportId)
                    },
                    onOpenLegacy = onOpenLegacy,
                )
            }

            ReportSection.COMPARE -> item {
                DiffComparePanel(
                    reports = reports,
                    onOpenReport = { reportId ->
                        if (wide) selectedReportId = reportId else onOpenReport(reportId)
                    },
                )
            }

            ReportSection.BACKUP -> item {
                EncryptedBackupPanel()
            }
        }

        item {
            ConsoleDivider()
        }

        item {
            Text(
                text = "Reports live in the local database. Nothing is uploaded; export uses the Android document picker.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
        }
        if (wide) {
            Surface(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                if (selectedReport != null) {
                    ReportDetailScreen(
                        report = selectedReport,
                        onBack = {},
                        embedded = true,
                        modifier = Modifier.fillMaxHeight(),
                    )
                } else {
                    Text(
                        text = "Select a report to read its evidence.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.lg),
                    )
                }
            }
        }
    }

    if (showSavePresetDialog) {
        SavePresetDialog(
            onDismiss = { showSavePresetDialog = false },
            onSave = { name ->
                showSavePresetDialog = false
                savePreset(name)
            },
        )
    }
    if (showManagePresetsDialog) {
        ManagePresetsDialog(
            presets = presets,
            onDismiss = { showManagePresetsDialog = false },
            onDelete = { name -> deletePreset(name) },
        )
    }
}

@Composable
private fun ReportLibraryRow(
    report: DiagnosticReportEntity,
    digest: ReportDigest?,
    onClick: () -> Unit,
) {
    val status = digest?.overall ?: CheckStatus.UNKNOWN
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "AUDIT · ${formatDateTime(report.createdAtMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = "Report ${report.id}",
                    style = MaterialTheme.typography.titleMedium,
                )
                report.partialMarkerLabel()?.let { marker ->
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(
                        text = marker,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            StatusPill(
                label = status.label(),
                status = status.toDiagnosticStatus(),
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ChartStat("FINDINGS", (digest?.checks?.size ?: 0).toString(), Modifier.weight(1f))
            ChartStat("CRITICAL", (digest?.critical ?: 0).toString(), Modifier.weight(1f))
            ChartStat("WARNING", (digest?.warning ?: 0).toString(), Modifier.weight(1f))
            ChartStat("UNAVAILABLE", (digest?.unknown ?: 0).toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Open report",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        ConsoleDivider()
    }
}

@Composable
fun ReportDetailScreen(
    report: DiagnosticReportEntity?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    embedded: Boolean = false,
    extraActions: (@Composable () -> Unit)? = null,
) {
    if (report == null) {
        Column(
            modifier = modifier.padding(Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text("Report not found", style = MaterialTheme.typography.headlineMedium)
            Text(
                "The report may have been removed from local history.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onBack, shape = MaterialTheme.shapes.small) {
                Text("Back to reports")
            }
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val digest = remember(report.reportJson) { report.toDigest() }
    val reportScope = remember(report.reportJson) { readReportScope(report.reportJson) }
    val selectable = remember(report.reportJson) { selectableChecks(report.reportJson) }
    val partialMarker = report.partialMarkerLabel()
    val status = digest?.overall ?: CheckStatus.UNKNOWN
    var redactIdentifiers by rememberSaveable { mutableStateOf(true) }
    var template by rememberSaveable { mutableStateOf(ReportTemplate.FULL) }
    var pendingExport by remember { mutableStateOf<ReportExportRequest?>(null) }
    var showCheckSelection by remember { mutableStateOf(false) }
    var selectedExportDraft by remember { mutableStateOf<SelectedExportDraft?>(null) }
    var pendingSelectedPayload by remember { mutableStateOf<String?>(null) }
    fun exportText(): String =
        if (redactIdentifiers) ReportRedactor.redact(report.reportText) else report.reportText
    fun exportJson(): String =
        if (redactIdentifiers) ReportRedactor.redact(report.reportJson) else report.reportJson
    val txtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(exportText().toByteArray())
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(if (ok) "TXT report exported" else "TXT export failed")
            }
        }
    }
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        org.json.JSONObject(exportJson()) // validate before writing
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(exportJson().toByteArray())
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(if (ok) "JSON report exported" else "JSON export failed")
            }
        }
    }
    val htmlLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportFormat.HTML.mimeType),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val html = ReportExporter.html(report, template, redactIdentifiers)
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(html.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(if (ok) "HTML report exported" else "HTML export failed")
            }
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportFormat.PDF.mimeType),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = ReportExporter.pdf(report, template, redactIdentifiers)
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(bytes)
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(if (ok) "PDF report exported" else "PDF export failed")
            }
        }
    }
    val selectedTxtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val payload = pendingSelectedPayload
        pendingSelectedPayload = null
        if (uri != null && payload != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(payload.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(
                    if (ok) "Selected checks exported" else "Selected-check export failed",
                )
            }
        }
    }
    val selectedJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingSelectedPayload
        pendingSelectedPayload = null
        if (uri != null && payload != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        org.json.JSONObject(payload) // validate before writing
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(payload.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(
                    if (ok) "Selected checks exported" else "Selected-check export failed",
                )
            }
        }
    }
    fun launchExport(request: ReportExportRequest) {
        val suffix = template.name.lowercase()
        when (request) {
            ReportExportRequest.TXT ->
                txtLauncher.launch("phone-monitor-report-${report.id}.txt")
            ReportExportRequest.JSON ->
                jsonLauncher.launch("phone-monitor-report-${report.id}.json")
            ReportExportRequest.HTML ->
                htmlLauncher.launch("phone-monitor-report-${report.id}-$suffix.html")
            ReportExportRequest.PDF ->
                pdfLauncher.launch("phone-monitor-report-${report.id}-$suffix.pdf")
        }
    }
    fun requestExport(request: ReportExportRequest) {
        if (redactIdentifiers) {
            pendingExport = request
        } else {
            launchExport(request)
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
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item {
            ScreenHeader(
                kicker = "REPORT ${report.id}",
                title = "Audit report",
                subtitle = formatDateTime(report.createdAtMillis),
            )
        }

        if (extraActions != null) {
            item { extraActions() }
        }

        if (partialMarker != null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = partialMarker,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = "Saved before the audit finished: excluded from previous-run comparisons and " +
                            "not a complete audit. Resume it from System Health if still resumable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (reportScope?.isRecorded == true) {
            item {
                Text(
                    text = "Scope: ${reportScope.displayLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Combined result",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    StatusPill(
                        label = status.label(),
                        status = status.toDiagnosticStatus(),
                    )
                }
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = when {
                        digest == null -> "This saved report could not be structured. The original TXT and JSON remain available below."
                        digest.critical > 0 -> "Critical findings require review before treating the device as healthy."
                        digest.warning > 0 -> "Warnings are present. Review evidence and recommended actions."
                        else -> "No warning or critical findings were recorded in this audit."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                digest?.let {
                    Spacer(Modifier.height(Spacing.sm))
                    ConsoleDivider()
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ChartStat("HEALTHY", it.healthy.toString(), Modifier.weight(1f))
                        ChartStat("INFO", it.info.toString(), Modifier.weight(1f))
                        ChartStat("WARNING", it.warning.toString(), Modifier.weight(1f))
                        ChartStat("CRITICAL", it.critical.toString(), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ChartStat("UNAVAILABLE", it.unknown.toString(), Modifier.weight(1f))
                        ChartStat("TOTAL", it.checks.size.toString(), Modifier.weight(1f))
                    }
                }
            }
        }

        digest?.byCategory?.forEach { (category, checks) ->
            item {
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { heading() },
                        )
                        Text(
                            text = buildString {
                                append("${checks.size} checks")
                                val critical = checks.count { it.status == CheckStatus.CRITICAL }
                                if (critical > 0) append(" · $critical critical")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (checks.any { it.status == CheckStatus.CRITICAL }) {
                                LocalStatusColors.current.critical
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    checks.forEachIndexed { index, check ->
                        if (index > 0) ConsoleDivider()
                        ReportCheckRow(check)
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Export", hint = "Document picker")
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Redact identifiers",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Removes MAC, IP, SSID, serial and IMEI values from TXT, JSON, HTML and PDF " +
                            "exports. A preview shows the scrubbed text before writing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(
                    checked = redactIdentifiers,
                    onCheckedChange = { redactIdentifiers = it },
                )
            }
        }

        item {
            ConsoleDivider()
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = "Document template",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(ReportTemplate.entries) { option ->
                        FilterChip(
                            selected = template == option,
                            onClick = { template = option },
                            label = { Text(option.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
                Text(
                    text = template.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = { requestExport(ReportExportRequest.TXT) },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) { Text("Export TXT") }
                    OutlinedButton(
                        onClick = { requestExport(ReportExportRequest.JSON) },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) { Text("Export JSON") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = { requestExport(ReportExportRequest.HTML) },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) { Text("Export HTML") }
                    OutlinedButton(
                        onClick = { requestExport(ReportExportRequest.PDF) },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) { Text("Export PDF") }
                }
                OutlinedButton(
                    onClick = { showCheckSelection = true },
                    enabled = selectable.isNotEmpty(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Export selected checks…") }
                Text(
                    text = "Choose individual checks; the dialog previews exactly what is written. " +
                        "Nothing else from the report is exported.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "HTML and PDF are self-contained, built on this device with framework APIs. " +
                        "TXT and JSON keep the stored report; all four formats stay compatible with earlier exports.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            if (!embedded) {
                TextButton(onClick = onBack) { Text("Back to report library") }
            }
        }

        if (digest == null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Stored report text",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = report.reportText.take(6_000),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    pendingExport?.let { request ->
        RedactionPreviewDialog(
            original = report.reportText,
            onDismiss = { pendingExport = null },
            onConfirm = {
                pendingExport = null
                launchExport(request)
            },
        )
    }

    if (showCheckSelection) {
        CheckSelectionDialog(
            checks = selectable,
            onDismiss = { showCheckSelection = false },
            onPreview = { keys, format ->
                val export = ReportGenerator.exportSelected(report, keys)
                if (export != null) {
                    showCheckSelection = false
                    val textPreview = if (redactIdentifiers) {
                        ReportRedactor.redact(export.text)
                    } else {
                        export.text
                    }
                    val payload = when (format) {
                        SelectedExportFormat.TXT -> textPreview
                        SelectedExportFormat.JSON -> if (redactIdentifiers) {
                            ReportRedactor.redact(export.json)
                        } else {
                            export.json
                        }
                    }
                    selectedExportDraft = SelectedExportDraft(
                        format = format,
                        checkCount = export.checkCount,
                        preview = payload,
                        payload = payload,
                    )
                }
            },
        )
    }

    selectedExportDraft?.let { draft ->
        SelectedExportPreviewDialog(
            draft = draft,
            onDismiss = { selectedExportDraft = null },
            onConfirm = {
                pendingSelectedPayload = draft.payload
                selectedExportDraft = null
                when (draft.format) {
                    SelectedExportFormat.TXT ->
                        selectedTxtLauncher.launch("phone-monitor-selected-${report.id}.txt")
                    SelectedExportFormat.JSON ->
                        selectedJsonLauncher.launch("phone-monitor-selected-${report.id}.json")
                }
            },
        )
    }
}

@Composable
private fun ReportCheckRow(check: ReportCheck) {
    val color = checkStatusColor(check.status)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = check.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = check.status.label(),
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
        Text(
            text = "Severity ${check.severity.name.lowercase()} · ${check.evidence}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Source / limitation: ${check.availability.label}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = check.explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        check.expected?.let {
            Text(
                text = "Expected: $it",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        check.recommendation?.let {
            Text(
                text = "Recommendation: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun CheckStatus.toDiagnosticStatus(): com.privatefix.app.data.models.DiagnosticStatus = when (this) {
    CheckStatus.HEALTHY -> com.privatefix.app.data.models.DiagnosticStatus.NORMAL
    CheckStatus.INFORMATIONAL -> com.privatefix.app.data.models.DiagnosticStatus.NORMAL
    CheckStatus.WARNING -> com.privatefix.app.data.models.DiagnosticStatus.WARNING
    CheckStatus.CRITICAL -> com.privatefix.app.data.models.DiagnosticStatus.CRITICAL
    CheckStatus.UNKNOWN -> com.privatefix.app.data.models.DiagnosticStatus.NOT_AVAILABLE
}

private enum class ReportExportRequest { TXT, JSON, HTML, PDF }

private enum class SelectedExportFormat(val label: String) {
    TXT("TXT"),
    JSON("JSON"),
}

private data class SelectedExportDraft(
    val format: SelectedExportFormat,
    val checkCount: Int,
    val preview: String,
    val payload: String,
)

/** A partial record is always labelled; it never looks like a finished audit. */
private fun DiagnosticReportEntity.partialMarkerLabel(): String? {
    if (!isPartialAuditRecord()) return null
    return when {
        title.contains("discarded", ignoreCase = true) -> "PARTIAL · DISCARDED"
        title.contains("failed", ignoreCase = true) -> "PARTIAL · FAILED"
        title.contains("in progress", ignoreCase = true) -> "PARTIAL · IN PROGRESS"
        else -> "PARTIAL · INTERRUPTED"
    }
}

@Composable
private fun CheckSelectionDialog(
    checks: List<SelectableReportCheck>,
    onDismiss: () -> Unit,
    onPreview: (Set<CheckSelectionKey>, SelectedExportFormat) -> Unit,
) {
    var selectedKeys by remember { mutableStateOf(emptySet<CheckSelectionKey>()) }
    var format by remember { mutableStateOf(SelectedExportFormat.TXT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select checks to export") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = "Only checked checks are written; the rest stays on this device. Unavailable checks " +
                        "can be selected too, keeping their availability and limitation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${selectedKeys.size} of ${checks.size} checks selected",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SelectedExportFormat.entries.forEach { option ->
                        FilterChip(
                            selected = format == option,
                            onClick = { format = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    checks.forEach { check ->
                        val key = check.key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedKeys = if (key in selectedKeys) {
                                        selectedKeys - key
                                    } else {
                                        selectedKeys + key
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = key in selectedKeys,
                                onCheckedChange = { checked ->
                                    selectedKeys = if (checked) {
                                        selectedKeys + key
                                    } else {
                                        selectedKeys - key
                                    }
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = check.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = "${check.category.label} · ${check.status.name} · " +
                                        (check.availability?.label ?: "Availability not recorded"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onPreview(selectedKeys, format) },
                enabled = selectedKeys.isNotEmpty(),
            ) { Text("Preview") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun SelectedExportPreviewDialog(
    draft: SelectedExportDraft,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Preview selected export") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = "${draft.checkCount} selected ${if (draft.checkCount == 1) "check" else "checks"} · " +
                        "${draft.format.label} · nothing else is included",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = draft.preview.take(2_000),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (draft.preview.length > 2_000) {
                    Text(
                        text = "Preview truncated; the full selected export is written.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Export ${draft.format.label}") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Back") }
        },
    )
}

/** Local-only store for saved library views; a preference file, not a schema change. */
private class ReportPresetStore(context: Context) {

    private val preferences = context.applicationContext
        .getSharedPreferences("report_presets", Context.MODE_PRIVATE)

    fun load(): List<ReportPreset> =
        ReportPresetCodec.decode(preferences.getString(KEY, null))

    fun save(presets: List<ReportPreset>) {
        preferences.edit().putString(KEY, ReportPresetCodec.encode(presets)).apply()
    }

    private companion object {
        const val KEY = "saved_views"
    }
}

@Composable
private fun SavePresetDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save current view") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = "Saves the search text, status filter and sort order on this device only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(ReportPresetCodec.MAX_NAME_LENGTH) },
                    label = { Text("View name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ManagePresetsDialog(
    presets: List<ReportPreset>,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved views") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (presets.isEmpty()) {
                    Text(
                        text = "No saved views yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                presets.forEach { preset ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            val querySuffix =
                                if (preset.query.isBlank()) "" else " · “${preset.query}”"
                            Text(preset.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${preset.filter.label} · ${preset.sort.name.lowercase()}" +
                                    querySuffix,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onDelete(preset.name) }) { Text("Delete") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun HistorySearchPanel(
    onOpenReport: (Long) -> Unit,
    onOpenLegacy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { HistoryRepository(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<HistorySearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val needle = query.trim()
        if (needle.length < 2) {
            results = emptyList()
            searching = false
            searched = false
            return@LaunchedEffect
        }
        searching = true
        delay(250)
        val found = withContext(Dispatchers.IO) {
            runCatching { repository.searchHistory(needle) }.getOrDefault(emptyList())
        }
        results = found
        searching = false
        searched = true
    }

    Column(modifier.fillMaxWidth()) {
        Text(
            text = "Search all local history",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Matches report text, archived reports, repair actions and their notes, and charging sessions. " +
                "Reads the local database only.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search history (2+ characters)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        when {
            searching -> {
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Searching…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            query.trim().length < 2 -> {
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Type at least two characters to search local history.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            searched && results.isEmpty() -> {
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "No local history matches that search.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            results.isNotEmpty() -> {
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "${results.size} ${if (results.size == 1) "match" else "matches"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(Spacing.xs))
                results.forEach { hit ->
                    HistorySearchResultRow(
                        hit = hit,
                        onOpenReport = onOpenReport,
                        onOpenLegacy = onOpenLegacy,
                    )
                    Spacer(Modifier.height(Spacing.xs))
                }
            }
        }
    }
}

@Composable
private fun HistorySearchResultRow(
    hit: HistorySearchHit,
    onOpenReport: (Long) -> Unit,
    onOpenLegacy: () -> Unit,
) {
    val actionable = hit.kind == HistorySearchKind.ACTIVE_REPORT ||
        hit.kind == HistorySearchKind.ARCHIVED_REPORT
    val modifier = if (actionable) {
        Modifier
            .fillMaxWidth()
            .clickable {
                if (hit.kind == HistorySearchKind.ACTIVE_REPORT) {
                    onOpenReport(hit.id)
                } else {
                    onOpenLegacy()
                }
            }
    } else {
        Modifier.fillMaxWidth()
    }
    Column(modifier.padding(vertical = Spacing.sm)) {
        Text(
            text = "${hit.kind.label} · ${formatDateTime(hit.timestampMillis)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = hit.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
        )
        Text(
            text = hit.snippet,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionable) {
            Text(
                text = "Open ›",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        ConsoleDivider(Modifier.padding(top = Spacing.sm))
    }
}

@Composable
private fun DiffComparePanel(
    reports: List<DiagnosticReportEntity>,
    onOpenReport: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val sorted = remember(reports) {
        reports.filterNot { it.isPartialAuditRecord() }.sortedByDescending { it.createdAtMillis }
    }
    val partialCount = remember(reports) {
        reports.count { it.isPartialAuditRecord() }
    }
    var previousId by rememberSaveable { mutableStateOf<Long?>(null) }
    var currentId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var pendingHtml by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }

    val previous = sorted.firstOrNull { it.id == previousId } ?: sorted.getOrNull(1)
    val current = sorted.firstOrNull { it.id == currentId } ?: sorted.firstOrNull()
    val diff = remember(previous?.id, current?.id) {
        if (previous != null && current != null && previous.id != current.id) {
            buildDiffReport(previous, current)
        } else {
            null
        }
    }

    val htmlLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportFormat.HTML.mimeType),
    ) { uri ->
        val html = pendingHtml
        pendingHtml = null
        if (uri != null && html != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(html.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(if (ok) "Diff report exported" else "Diff export failed")
            }
        }
    }
    val textLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val text = pendingText
        pendingText = null
        if (uri != null && text != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(text.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                snackbar?.showSnackbar(if (ok) "Diff report exported" else "Diff export failed")
            }
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Diff report",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            TextButton(
                onClick = { showPicker = true },
                enabled = sorted.size >= 2,
            ) { Text("Change") }
        }
        if (sorted.size < 2) {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Two stored audits are needed to build a diff report.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val from = previous
            val to = current
            if (from == null || to == null || diff == null) {
                Spacer(Modifier.height(Spacing.xs))
                val message = when {
                    from == null || to == null -> "Choose a baseline and a comparison audit."
                    from?.id == to?.id -> "Choose two different audits to compare."
                    else -> "These reports predate the structured JSON payload, so they cannot be compared."
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "From report ${from.id} · ${formatDateTime(from.createdAtMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "To report ${to.id} · ${formatDateTime(to.createdAtMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.sm))
                DiffSummary(diff.summary)
                if (diff.changedEntries.isEmpty()) {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = "No status changes in the checks shared by both audits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Spacer(Modifier.height(Spacing.xs))
                    diff.changedEntries.take(6).forEach { entry ->
                        Text(
                            text = "${entry.label} · ${entry.category.label} · ${entry.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (diff.changedEntries.size > 6) {
                        Text(
                            text = "… ${diff.changedEntries.size - 6} more changed checks in the exported report.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(
                        onClick = {
                            pendingHtml = ReportExporter.diffHtml(diff)
                            htmlLauncher.launch("phone-monitor-diff-${from.id}-${to.id}.html")
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) { Text("Export diff HTML") }
                    OutlinedButton(
                        onClick = {
                            pendingText = ReportExporter.diffText(diff)
                            textLauncher.launch("phone-monitor-diff-${from.id}-${to.id}.txt")
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) { Text("Export TXT") }
                }
                TextButton(onClick = { onOpenReport(to.id) }) { Text("Open newer report") }
            }
        }
        Text(
            text = if (partialCount > 0) {
                "Checks are matched by category and name. $partialCount partial or in-progress " +
                    "record${if (partialCount == 1) " is" else "s are"} excluded from comparisons."
            } else {
                "Checks are matched by category and name, so list order does not matter."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showPicker) {
        AuditPairPickerDialog(
            reports = sorted,
            previousId = previous?.id,
            currentId = current?.id,
            onPrevious = { previousId = it },
            onCurrent = { currentId = it },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun DiffSummary(diff: AuditDiff) {
    if (!diff.hasChanges) {
        Text(
            text = "No status changes in the checks shared by both audits.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ChartStat("NEW", diff.newFindings.toString(), Modifier.weight(1f))
        ChartStat("RESOLVED", diff.resolvedFindings.toString(), Modifier.weight(1f))
        ChartStat("WORSE", diff.worsened.toString(), Modifier.weight(1f))
        ChartStat("BETTER", diff.improved.toString(), Modifier.weight(1f))
    }
    Spacer(Modifier.height(Spacing.xs))
    Text(
        text = "Added checks: ${diff.addedChecks} · removed checks: ${diff.removedChecks}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AuditPairPickerDialog(
    reports: List<DiagnosticReportEntity>,
    previousId: Long?,
    currentId: Long?,
    onPrevious: (Long) -> Unit,
    onCurrent: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose audits to compare") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = "Baseline",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                reports.forEach { report ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPrevious(report.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = previousId == report.id,
                            onClick = { onPrevious(report.id) },
                        )
                        Text(
                            text = "Report ${report.id} · ${formatDateTime(report.createdAtMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = "Compare to",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                reports.forEach { report ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCurrent(report.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = currentId == report.id,
                            onClick = { onCurrent(report.id) },
                        )
                        Text(
                            text = "Report ${report.id} · ${formatDateTime(report.createdAtMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

private data class PendingEncryptedRestore(
    val uri: android.net.Uri,
    val passphrase: String,
    val preview: BackupRepository.PreviewResult,
)

@Composable
private fun EncryptedBackupPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val repository = remember(context) { BackupRepository(context) }
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var acknowledged by remember { mutableStateOf(false) }
    var showWarning by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<PendingEncryptedRestore?>(null) }
    var pendingImport by remember { mutableStateOf<PendingEncryptedRestore?>(null) }

    fun createBackup() {
        val secret = passphrase
        when {
            secret.length < BackupCrypto.MIN_PASSPHRASE_LENGTH -> {
                scope.launch {
                    snackbar?.showSnackbar(
                        "Use at least ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters for the passphrase.",
                    )
                }
                return
            }
            secret != confirmation -> {
                scope.launch { snackbar?.showSnackbar("The passphrases do not match.") }
                return
            }
        }
        scope.launch {
            busy = true
            val result = repository.exportEncrypted(secret.toCharArray())
            busy = false
            result.fold(
                onSuccess = {
                    passphrase = ""
                    confirmation = ""
                    acknowledged = false
                    snackbar?.showSnackbar("Encrypted backup saved to Documents/PhoneMonitor")
                },
                onFailure = { error ->
                    snackbar?.showSnackbar(error.message ?: "Encrypted backup failed")
                },
            )
        }
    }

    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val secret = passphrase
            if (secret.length < BackupCrypto.MIN_PASSPHRASE_LENGTH) {
                scope.launch {
                    snackbar?.showSnackbar(
                        "Enter the backup passphrase above before opening the file.",
                    )
                }
            } else {
                scope.launch {
                    busy = true
                    val result = repository.preview(uri, secret.toCharArray())
                    busy = false
                    result.fold(
                        onSuccess = { preview ->
                            pendingRestore = PendingEncryptedRestore(uri, secret, preview)
                        },
                        onFailure = { error ->
                            snackbar?.showSnackbar(
                                error.message ?: "Could not read the encrypted backup",
                            )
                        },
                    )
                }
            }
        }
    }

    LaunchedEffect(pendingImport) {
        val request = pendingImport ?: return@LaunchedEffect
        pendingImport = null
        busy = true
        val result = repository.import(request.uri, request.passphrase.toCharArray())
        busy = false
        result.fold(
            onSuccess = { counts ->
                passphrase = ""
                confirmation = ""
                snackbar?.showSnackbar(
                    buildString {
                        append(if (counts.imported > 0) "Restored ${counts.imported} rows" else "No new rows")
                        if (counts.settingsApplied) append(" · settings applied")
                        if (counts.conflicts > 0) append(" · ${counts.conflicts} conflicts skipped")
                        if (counts.skipped > 0) append(" · ${counts.skipped} skipped")
                    },
                )
            },
            onFailure = { error ->
                snackbar?.showSnackbar(error.message ?: "Encrypted restore failed")
            },
        )
    }

    Column(modifier.fillMaxWidth()) {
        Text(
            text = "Passphrase-encrypted backup",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Writes a .pmenc file plus a checksum and HMAC-authenticated manifest to " +
                "Documents/PhoneMonitor. The CSV payload is unchanged, so it restores like any other " +
                "backup once decrypted. Nothing leaves the device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        OutlinedTextField(
            value = passphrase,
            onValueChange = { passphrase = it.take(BackupCrypto.MAX_PASSPHRASE_LENGTH) },
            label = { Text("Passphrase (8+ characters)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        Spacer(Modifier.height(Spacing.sm))
        OutlinedTextField(
            value = confirmation,
            onValueChange = { confirmation = it.take(BackupCrypto.MAX_PASSPHRASE_LENGTH) },
            label = { Text("Confirm passphrase") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(
                onClick = {
                    acknowledged = false
                    showWarning = true
                },
                enabled = !busy,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            ) { Text("Create backup") }
            OutlinedButton(
                onClick = {
                    pickLauncher.launch(
                        arrayOf("application/octet-stream", "text/plain", "*/*"),
                    )
                },
                enabled = !busy,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            ) { Text("Restore backup") }
        }
        if (busy) {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Working…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "The passphrase is never stored or exported; without it the backup cannot be opened. " +
                "The manifest HMAC proves the file came from someone who knew the passphrase; the " +
                "SHA-256 checksum only detects corruption.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showWarning) {
        AlertDialog(
            onDismissRequest = { showWarning = false },
            title = { Text("No passphrase recovery") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        text = "This backup is encrypted with your passphrase. The passphrase is not stored; " +
                            "there is no recovery key, reset or support override.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Without the passphrase, neither this app nor anyone else can decrypt the " +
                            "backup. Losing both this device and the passphrase loses the backup.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                        )
                        Text(
                            text = "I understand this backup cannot be recovered without the passphrase.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWarning = false
                        createBackup()
                    },
                    enabled = acknowledged && !busy,
                ) { Text("Create backup") }
            },
            dismissButton = {
                TextButton(onClick = { showWarning = false }) { Text("Cancel") }
            },
        )
    }

    pendingRestore?.let { request ->
        val preview = request.preview
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore encrypted backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        text = "Manifest authentication: HMAC-SHA256 verified with the passphrase. " +
                            "Checksum: SHA-256 matched.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Rows ${preview.preview.total} · duplicates ${preview.preview.duplicates} · " +
                            "conflicts ${preview.preview.conflicts} · malformed ${preview.preview.malformed}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Reports ${preview.preview.reports} · actions ${preview.preview.actions} · " +
                            "samples ${preview.preview.samples} · sessions ${preview.preview.sessions} · " +
                            "settings ${preview.preview.settings}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Archived reports ${preview.preview.archivedReports} · " +
                            "archived actions ${preview.preview.archivedActions}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Restore merges into local history; existing rows are never overwritten, and " +
                            "conflicting records are skipped and counted.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingImport = request
                        pendingRestore = null
                    },
                    enabled = !busy,
                ) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun RedactionPreviewDialog(
    original: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val preview = remember(original) { ReportRedactionPreview.preview(original) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Redaction preview") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = preview.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                preview.counts.filterValues { it > 0 }.forEach { (kind, count) ->
                    Text(
                        text = "• ${kind.label}: $count replaced",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "The file will be written with these replacements applied.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = preview.redacted.take(1_500),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (preview.redacted.length > 1_500) {
                    Text(
                        text = "Preview truncated; the full report is exported.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Export") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
