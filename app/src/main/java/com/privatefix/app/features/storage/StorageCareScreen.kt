package com.privatefix.app.features.storage

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatefix.app.ui.components.LocalSnackbarHostState
import kotlinx.coroutines.launch
import androidx.lifecycle.viewmodel.compose.viewModel
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.domain.DeletionManifest
import com.privatefix.app.domain.FileDeletionResult
import com.privatefix.app.domain.ScanDiff
import com.privatefix.app.domain.StorageBreakdown
import com.privatefix.app.domain.StorageCandidateWindows
import com.privatefix.app.domain.StorageClassifier
import com.privatefix.app.domain.StorageExclusions
import com.privatefix.app.domain.StoragePreset
import com.privatefix.app.domain.StoragePresets
import com.privatefix.app.domain.StorageTrashPlanner
import com.privatefix.app.domain.TreemapTile
import com.privatefix.app.domain.media.MediaIntegrityStatus
import com.privatefix.app.domain.media.MediaKinds
import com.privatefix.app.domain.treemap
import com.privatefix.app.ui.WindowWidthClass
import com.privatefix.app.ui.components.CompactStatus
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.ConsoleErrorState
import com.privatefix.app.ui.components.ConsoleLoadingState
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.ProportionBar
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.rememberWindowWidthClass
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing

private const val QUICK_CLEAN_PICK_LIMIT = 100

@Composable
fun StorageCareScreen(
    modifier: Modifier = Modifier,
    viewModel: StorageCareViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = LocalSnackbarHostState.current
    val snackbarScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showNomediaCreateConfirm by remember { mutableStateOf(false) }
    var showNomediaRemoveConfirm by remember { mutableStateOf(false) }
    var showSaveFilterDialog by remember { mutableStateOf(false) }
    var showArchiveDeleteConfirm by remember { mutableStateOf(false) }
    var showQuickCleanPermanentConfirm by remember { mutableStateOf(false) }
    var evidenceCandidate by remember { mutableStateOf<StorageCandidate?>(null) }
    var pendingProtectedFolder by remember { mutableStateOf<Uri?>(null) }
    var pendingProtectedRemoval by remember { mutableStateOf<String?>(null) }
    var protectedPathInput by rememberSaveable { mutableStateOf("") }

    val protectedFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        // The picker is read-only here; protection itself needs an explicit confirm.
        if (uri != null) pendingProtectedFolder = uri
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.setTree(uri)
    }
    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onTrashCompleted { notice, _ ->
                snackbarScope.launch {
                    snackbarHostState?.showSnackbar(
                        notice
                            ?: "Trash accepted; unsupported items remain selected.",
                    )
                }
            }
        } else {
            viewModel.clearPendingTrash()
            snackbarScope.launch {
                snackbarHostState?.showSnackbar(
                    "Trash request was cancelled or denied by Android. No files were changed.",
                )
            }
        }
    }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onTrashCompleted(restoring = true) { notice, _ ->
                snackbarScope.launch {
                    snackbarHostState?.showSnackbar(
                        notice
                            ?: "Restore requested. Android controls trash availability.",
                    )
                }
            }
        } else {
            viewModel.clearPendingTrash()
            snackbarScope.launch {
                snackbarHostState?.showSnackbar(
                    "Restore request was cancelled or denied by Android. Trash state was not changed.",
                )
            }
        }
    }
    val manifestExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportManifest(uri) { message ->
                snackbarScope.launch {
                    snackbarHostState?.showSnackbar(message ?: "Deletion manifest exported.")
                }
            }
        }
    }
    val archiveDestinationPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.setArchiveDestination(uri)
    }
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(QUICK_CLEAN_PICK_LIMIT),
    ) { uris: List<Uri> ->
        viewModel.onQuickCleanPicked(uris)
    }
    val quickCleanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onQuickCleanCompleted(result.resultCode == Activity.RESULT_OK) { message ->
            snackbarScope.launch { snackbarHostState?.showSnackbar(message) }
        }
    }

    fun launchQuickCleanRequest(permanent: Boolean) {
        viewModel.prepareQuickCleanDelete(permanent = permanent) { sender, _, error ->
            if (sender == null) {
                snackbarScope.launch {
                    snackbarHostState?.showSnackbar(error ?: "Quick clean is unavailable for this selection.")
                }
            } else {
                val launched = runCatching {
                    quickCleanLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
                if (launched.isFailure) {
                    viewModel.onQuickCleanCompleted(false) { message ->
                        snackbarScope.launch { snackbarHostState?.showSnackbar(message) }
                    }
                }
            }
        }
    }
    val manifest = remember(state.candidates, state.selectedUris) {
        DeletionManifest.from(state.candidates, state.selectedUris)
    }
    val breakdown = remember(state.candidates) { StorageBreakdown.from(state.candidates) }
    val selectedCandidates = remember(state.candidates, state.selectedUris) {
        state.candidates.filter { it.uriString in state.selectedUris }
    }
    val trashPlan = remember(selectedCandidates) {
        StorageTrashPlanner.plan(selectedCandidates.map { it.uriString })
    }

    val selectedBytes = remember(selectedCandidates) { selectedCandidates.sumOf { it.sizeBytes } }
    val candidateBytes = remember(state.candidates) { state.candidates.sumOf { it.sizeBytes } }
    // Only the windowed slice becomes lazy-list item slots. A 20,000-file scan
    // therefore builds at most candidateRenderLimit row descriptors until the
    // user explicitly asks for more.
    val candidateWindow = remember(
        state.candidates,
        state.reasonFilter,
        state.candidateRenderLimit,
    ) {
        StorageCandidateWindows.window(
            candidates = state.candidates,
            reason = state.reasonFilter,
            limit = state.candidateRenderLimit,
        )
    }
    val visibleCandidates = candidateWindow.items
    val grouped = remember(visibleCandidates) {
        CandidateReason.entries.mapNotNull { reason ->
            val candidates = visibleCandidates.filter { reason in it.reasons }
            if (candidates.isEmpty()) null else reason to candidates
        }
    }
    val groupTotals = remember(state.candidates, state.selectedUris) {
        val counts = IntArray(CandidateReason.entries.size)
        val selectedCounts = IntArray(CandidateReason.entries.size)
        val bytes = LongArray(CandidateReason.entries.size)
        state.candidates.forEach { candidate ->
            val selected = candidate.uriString in state.selectedUris
            candidate.reasons.forEach { reason ->
                counts[reason.ordinal] += 1
                if (selected) selectedCounts[reason.ordinal] += 1
                bytes[reason.ordinal] += candidate.sizeBytes
            }
        }
        CandidateReason.entries.associateWith { reason ->
            val count = counts[reason.ordinal]
            GroupTotal(
                count = count,
                bytes = bytes[reason.ordinal],
                allSelected = count > 0 && selectedCounts[reason.ordinal] == count,
            )
        }
    }
    val reasonCounts = remember(state.candidates) {
        CandidateReason.entries.associateWith { reason ->
            state.candidates.count { reason in it.reasons }
        }
    }
    val presetUris = remember(state.candidates) {
        StoragePreset.entries.associateWith { preset ->
            StoragePresets.select(state.candidates, preset)
        }
    }

    val widthClass = rememberWindowWidthClass()
    val contentPadding = PaddingValues(
        start = Spacing.screenHorizontal,
        end = Spacing.screenHorizontal,
        top = Spacing.screenTop,
        bottom = Spacing.screenBottom,
    )
    val paneVerticalPadding = PaddingValues(
        top = Spacing.screenTop,
        bottom = Spacing.screenBottom,
    )
    val itemSpacing = Arrangement.spacedBy(Spacing.md)

    fun LazyListScope.statusItems() {
        item {
            ScreenHeader(
                kicker = "INSPECTION",
                title = "Storage Care",
                subtitle = "Folder access by default; all-files access optional. Deletion always requires review.",
            )
        }

        item {
            SectionHeader(title = "Overview", hint = "Read-only")
        }

        item {
            StorageOverviewPanel(storage = state.storage, forecast = state.storageForecast)
        }

        item {
            ConsoleDivider()
        }

        item {
            SectionHeader(title = "Scan scope", hint = "Nothing is deleted here")
        }

        item {
            ScanScopePanel(
                state = state,
                onPickFolder = { folderPicker.launch(null) },
                onScan = viewModel::scan,
                onScanAll = viewModel::scanAllDevice,
                onScanExternal = viewModel::scanExternalStorage,
                onCancelScan = viewModel::cancelScan,
                onLargeFileChange = viewModel::setLargeFileMb,
                onOldFileChange = viewModel::setOldFileDays,
                onZeroByteThresholdChange = viewModel::setStorageZeroByteThresholdKb,
                onOpenAllFiles = {
                    viewModel.requestFullScan {
                        val appSettings = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            "package:${context.packageName}".toUri(),
                        )
                        runCatching { context.startActivity(appSettings) }.onFailure {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                                )
                            }
                        }
                    }
                },
            )
        }

        item {
            SectionHeader(title = "Protected folders", hint = "Never scanned or deleted")
        }

        item {
            ProtectedFoldersPanel(
                state = state,
                pathInput = protectedPathInput,
                onPathInputChange = { protectedPathInput = it },
                onAddFolder = { protectedFolderPicker.launch(null) },
                onAddPath = {
                    val value = protectedPathInput
                    protectedPathInput = ""
                    viewModel.addProtectedPath(value)
                },
                onRemove = { pendingProtectedRemoval = it },
            )
        }

        if (state.isScanning) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(Spacing.sm))
                        Text(
                            text = when (state.scanMode) {
                                StorageScanMode.ALL_DEVICE -> "Scanning internal storage"
                                StorageScanMode.EXTERNAL -> "Scanning external storage"
                                StorageScanMode.FOLDER -> "Scanning folder"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Text(
                        text = "${state.scanFoldersSeen} entries checked · ${state.scanFilesSeen} files found",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                    state.scanCurrentPath?.let { path ->
                        Text(
                            text = path,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                    OutlinedButton(
                        onClick = viewModel::cancelScan,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Spacing.sm)
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Cancel scan")
                    }
                }
            }
        }
    }

    fun LazyListScope.reviewItems() {
        item {
            SectionHeader(title = "Review", hint = "Nothing is deleted yet")
        }
        item {
            ResultsSummaryPanel(
                candidates = state.candidates,
                breakdown = breakdown,
                selectedUris = state.selectedUris,
                selectedBytes = selectedBytes,
                candidateBytes = candidateBytes,
                lastScanMillis = state.lastScanMillis,
                truncated = state.truncated,
                error = state.error,
                onSelectAll = {
                    if (state.selectedUris.size == state.candidates.size) viewModel.clearSelection()
                    else viewModel.selectAll()
                },
                onReviewSelection = {
                    viewModel.clearDryRun()
                    showDeleteConfirm = true
                },
                onVerifyDuplicates = {
                    viewModel.verifySelectedDuplicates { checked, exactGroups, error ->
                        snackbarScope.launch {
                            snackbarHostState?.showSnackbar(
                                error ?: "Hashed $checked files; $exactGroups exact groups. Nothing selected or deleted.",
                            )
                        }
                    }
                },
            )
        }
        state.filterNotice?.let { notice ->
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Device preset applied",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
        state.scanDiff?.let { diff ->
            item {
                ScanDiffPanel(
                    diff = diff,
                    inaccessible = InaccessibleDelta(
                        current = state.scanInaccessibleCount,
                        added = state.scanInaccessibleNewCount,
                        resolved = state.scanInaccessibleResolvedCount,
                        examined = state.scanIntegrityExaminedCount,
                    ),
                )
            }
        }
        if (state.candidates.isNotEmpty()) {
            item {
                FolderTreemapPanel(
                    tiles = breakdown.treemap(limit = 8),
                    byFolder = breakdown.byFolder,
                )
            }
        }
        if (state.deletionResults.isNotEmpty()) {
            item {
                DeletionResultsPanel(
                    results = state.deletionResults,
                    cancelled = state.deletionCancelled,
                    isWorking = state.isWorking,
                    onRetry = {
                        viewModel.retryFailedDeletions { deleted, failed ->
                            snackbarScope.launch {
                                snackbarHostState?.showSnackbar(
                                    "Retry finished: $deleted deleted, $failed still failed. " +
                                        "Reasons are listed in the results panel.",
                                )
                            }
                        }
                    },
                )
            }
        }
        if (state.selectedUris.isNotEmpty()) {
            item {
                TextButton(
                    onClick = {
                        viewModel.inspectSelectedImageMetadata { checked, gpsTagged, error ->
                            snackbarScope.launch {
                                snackbarHostState?.showSnackbar(
                                    error ?: "Checked $checked selected image(s); GPS coordinates found in $gpsTagged.",
                                )
                            }
                        }
                    },
                    enabled = !state.isWorking,
                ) {
                    Text("Inspect selected image GPS metadata")
                }
            }
        }
        if (state.privacyFindings.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = "GPS metadata found",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "Images contain GPS EXIF. Review before sharing; files unchanged.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.privacyFindings.take(10).forEach { finding ->
                        Text("${finding.name} · ${finding.relativePath}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        state.duplicateCheckStatus?.let { status ->
            item { Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (state.duplicateGroups.isNotEmpty()) {
            item {
                DuplicateGroupsPanel(
                    groups = state.duplicateGroups,
                    selectedUris = state.selectedUris,
                    onToggle = viewModel::toggleSelection,
                    onExplain = { evidenceCandidate = it },
                )
            }
        }
        item {
            SectionHeader(title = "Media review", hint = "Read-only checks")
        }
        item {
            MediaGuardianPanel(
                state = state,
                hasSelectedFolder = state.treeUri != null,
                onToggleCandidate = viewModel::toggleSelection,
                onScanNearDuplicates = { treeWide ->
                    viewModel.scanNearDuplicates(treeWide) { scanned, groups, error ->
                        snackbarScope.launch {
                            snackbarHostState?.showSnackbar(
                                error ?: "Hashed $scanned image(s); $groups visually similar group(s). " +
                                    "Nothing was selected or deleted.",
                            )
                        }
                    }
                },
                onScanIntegrity = { treeWide ->
                    viewModel.scanMediaIntegrity(treeWide) { examined, corrupt, inaccessible, error ->
                        snackbarScope.launch {
                            snackbarHostState?.showSnackbar(
                                error ?: "Inspected $examined media item(s); $corrupt confirmed corrupt, " +
                                    "$inaccessible inaccessible. Nothing was changed.",
                            )
                        }
                    }
                },
            )
        }
        item {
            ArchivePanel(
                state = state,
                onPickDestination = { archiveDestinationPicker.launch(null) },
                onClearDestination = viewModel::clearArchiveDestination,
                onCopySelected = {
                    viewModel.archiveSelected { copied, failed, error ->
                        snackbarScope.launch {
                            snackbarHostState?.showSnackbar(
                                error ?: "Archive finished: $copied verified copy/copies, $failed failed. " +
                                    "Sources were preserved.",
                            )
                        }
                    }
                },
                onRetryFailed = {
                    viewModel.retryFailedArchives { copied, failed, error ->
                        snackbarScope.launch {
                            snackbarHostState?.showSnackbar(
                                error ?: "Retry finished: $copied verified, $failed failed. Sources were preserved.",
                            )
                        }
                    }
                },
                onDeleteVerified = { showArchiveDeleteConfirm = true },
                onClearJournal = {
                    viewModel.clearArchiveJournal { message ->
                        snackbarScope.launch { snackbarHostState?.showSnackbar(message) }
                    }
                },
            )
        }
        item {
            QuickCleanPanel(
                state = state,
                onPick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                    )
                },
                onTrash = { launchQuickCleanRequest(permanent = false) },
                onDeletePermanently = { showQuickCleanPermanentConfirm = true },
                onClear = viewModel::clearQuickClean,
            )
        }
        state.privacyCheckStatus?.let { status ->
            item { Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        state.privacyCheckError?.let { error ->
            item { ConsoleErrorState(message = error) }
        }
        if (state.recentlyTrashedUris.isNotEmpty() || state.trashNotice != null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Recent system trash",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (state.recentlyTrashedUris.isNotEmpty()) {
                        Text("${state.recentlyTrashedUris.size} in trash; recovery not guaranteed.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        ConsoleEmptyState(
                            title = "Trash not verified",
                            message = "No remembered item is currently verifiable in the system trash.",
                        )
                    }
                    state.trashNotice?.let { notice ->
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (state.recentlyTrashedUris.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showRestoreConfirm = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Request restore")
                        }
                    }
                }
            }
        }
        if (state.isWorking) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = state.workLabel ?: "Working…",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    val checked = state.workChecked
                    Text(
                        if (checked == null) "${state.workCompleted} of ${state.workTotal}"
                        else "${state.workCompleted} of ${state.workTotal} attempted · $checked successfully read",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    OutlinedButton(
                        onClick = viewModel::cancelStorageOperation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Cancel operation")
                    }
                }
            }
        }
    }

    fun LazyListScope.candidateItems() {
        if (state.candidates.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Categories",
                    hint = "${candidateWindow.items.size} of ${candidateWindow.visibleTotal} shown · " +
                        "${state.candidates.size} candidates",
                )
            }
            item {
                Column(Modifier.fillMaxWidth()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        item {
                            FilterChip(
                                selected = state.reasonFilter == null,
                                onClick = { viewModel.setReasonFilter(null) },
                                label = { Text("All ${state.candidates.size}") },
                            )
                        }
                        items(CandidateReason.entries) { reason ->
                            val count = reasonCounts[reason] ?: 0
                            if (count > 0) {
                                FilterChip(
                                    selected = state.reasonFilter == reason,
                                    onClick = {
                                        viewModel.setReasonFilter(
                                            if (state.reasonFilter == reason) null else reason,
                                        )
                                    },
                                    label = { Text("${reason.groupLabel()} · $count") },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = "Review presets · selects candidates, never deletes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(StoragePreset.entries) { preset ->
                            val uris = presetUris[preset].orEmpty()
                            if (uris.isNotEmpty()) {
                                FilterChip(
                                    selected = state.activePreset == preset && state.selectedUris == uris,
                                    onClick = { viewModel.applyPreset(preset) },
                                    label = { Text("${preset.label} · ${uris.size}") },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Saved filter presets · stored on this device",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { showSaveFilterDialog = true },
                            enabled = state.reasonFilter != null || state.activePreset != null,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Save filter")
                        }
                    }
                    if (state.savedFilterPresets.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(state.savedFilterPresets, key = { it.id }) { saved ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FilterChip(
                                        selected = state.reasonFilter == saved.reason &&
                                            state.activePreset == saved.preset,
                                        onClick = { viewModel.applyFilterPreset(saved.id) },
                                        label = { Text(saved.name) },
                                    )
                                    TextButton(
                                        onClick = { viewModel.removeFilterPreset(saved.id) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text("Remove")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                ConsoleDivider()
            }
            item {
                SectionHeader(
                    title = "Candidate files",
                    hint = "Review before selecting",
                )
            }

            grouped.forEach { (reason, candidates) ->
                val total = groupTotals[reason]
                item(key = "group-${reason.name}") {
                    ResultGroupHeader(
                        reason = reason,
                        groupCount = total?.count ?: candidates.size,
                        groupBytes = total?.bytes ?: candidates.sumOf { it.sizeBytes },
                        allSelected = total?.allSelected ?: false,
                        onSetGroupSelection = { selected ->
                            // The header always acts on the whole category, not only
                            // the currently windowed rows.
                            viewModel.setSelection(
                                state.candidates
                                    .filter { reason in it.reasons }
                                    .map { it.uriString },
                                selected,
                            )
                        },
                    )
                }
                items(candidates, key = { "cand-${reason.name}-${it.uriString}" }) { candidate ->
                    CandidateRow(
                        candidate = candidate,
                        selected = candidate.uriString in state.selectedUris,
                        onToggle = { viewModel.toggleSelection(candidate.uriString) },
                        onExplain = { evidenceCandidate = candidate },
                    )
                    ConsoleDivider()
                }
            }
            if (candidateWindow.hasMore) {
                item(key = "candidate-window-more") {
                    OutlinedButton(
                        onClick = viewModel::showMoreCandidates,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            "Show more candidates " +
                                "(${candidateWindow.items.size} of ${candidateWindow.visibleTotal} shown)",
                        )
                    }
                }
            }
        } else if (!state.isScanning && state.lastScanMillis != null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    ConsoleEmptyState(
                        title = "No candidates in this scan",
                        message = "No files matched these rules in the granted tree.",
                    )
                }
            }
        } else if (!state.isScanning && state.error == null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    ConsoleEmptyState(
                        title = "No scan yet",
                        message = "Select a folder, then scan. Nothing is uploaded.",
                    )
                }
            }
        }
    }

    fun LazyListScope.footerItems() {
        item {
            ConsoleDivider()
        }
        item {
            SectionHeader(title = "Media index", hint = "Folder mode")
        }
        item {
            NomediaPanel(
                state = state,
                onCreate = { showNomediaCreateConfirm = true },
                onRemove = { showNomediaRemoveConfirm = true },
            )
        }

        item {
            ConsoleDivider()
        }
        item {
            Text(
                text = "Deletion uses the granted SAF tree. Only selected files are removed; directories are not recursive.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (widthClass == WindowWidthClass.Compact) {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = contentPadding,
            verticalArrangement = itemSpacing,
        ) {
            // Overview -> categories -> candidates -> review/results. The review
            // summary stays last so nothing looks confirmed before it is reviewed.
            statusItems()
            candidateItems()
            reviewItems()
            footerItems()
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.screenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = paneVerticalPadding,
                verticalArrangement = itemSpacing,
            ) {
                statusItems()
                candidateItems()
                footerItems()
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = paneVerticalPadding,
                verticalArrangement = itemSpacing,
            ) {
                reviewItems()
            }
        }
    }

    pendingProtectedFolder?.let { folder ->
        AlertDialog(
            onDismissRequest = { pendingProtectedFolder = null },
            title = { Text("Protect this folder?") },
            text = {
                Text(
                    "\"${StorageExclusions.label(folder.toString())}\" will be excluded from scan results, " +
                        "counts, presets and totals. Deletion refuses its files. The entry is saved on this " +
                        "device and can be removed here at any time.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.addProtectedFolder(folder)
                    pendingProtectedFolder = null
                }) { Text("Protect") }
            },
            dismissButton = {
                TextButton(onClick = { pendingProtectedFolder = null }) { Text("Cancel") }
            },
        )
    }

    pendingProtectedRemoval?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingProtectedRemoval = null },
            title = { Text("Remove protection?") },
            text = {
                Text(
                    "\"${StorageExclusions.label(entry)}\" can appear in the next scan and be selected for " +
                        "review. Nothing is deleted or changed now.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeProtectedFolder(entry)
                    pendingProtectedRemoval = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { pendingProtectedRemoval = null }) { Text("Cancel") }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Review deletion manifest") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "You selected ${manifest.count} file(s), ${formatBytes(manifest.totalBytes)}. " +
                            "This manifest is the exact deletion input.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (manifest.uncertainCount > 0) {
                        Text(
                            "${manifest.uncertainCount} uncertain item(s); personal or Mihon-managed data may be included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    manifest.previewLines().forEach { line ->
                        Text(
                            "· $line",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (manifest.count > manifest.previewLines().size) {
                        Text(
                            "… ${manifest.count - manifest.previewLines().size} more",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    manifest.warnings.forEach { warning ->
                        Text(
                            "Warning: $warning",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text("Trash availability", style = MaterialTheme.typography.titleSmall)
                    when {
                        !StorageTrashPlanner.supportsSystemTrash(Build.VERSION.SDK_INT) -> Text(
                            "System trash needs Android 11+. Permanent deletion only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        trashPlan.unsupported.isNotEmpty() -> {
                            Text(
                                "${trashPlan.unsupported.size} selected item(s) cannot use the system trash. " +
                                    "Permanent deletion is the only path for them; moving " +
                                    "${trashPlan.eligible.size} item(s) to trash leaves the rest untouched.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            trashPlan.unsupportedReasons.values
                                .distinct()
                                .take(2)
                                .forEach { reason ->
                                    Text(
                                        "· $reason",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                        }
                        trashPlan.eligible.isNotEmpty() -> Text(
                            "Every selected item can be moved to the system trash instead of deleted permanently.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> Text(
                            "No selected item can use the system trash.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text("Deletion dry run", style = MaterialTheme.typography.titleSmall)
                    state.error?.let { message ->
                        ConsoleErrorState(message = message)
                    }
                    if (state.isDryRunRunning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            "Checking write access and estimating reclaimable space (read-only)…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val dryRun = state.dryRun
                        if (dryRun == null) {
                            Text(
                                "Run the read-only pre-check before permanent deletion. It estimates reclaimable " +
                                    "space and lists files that would likely fail. Nothing is deleted by the dry run.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "Reclaim estimate: ${formatBytes(dryRun.reclaimableBytes)} from " +
                                    "${dryRun.reclaimableCount} of ${dryRun.selectedCount} file(s).",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "${dryRun.blockedCount} file(s) would likely fail and are excluded; " +
                                    "${dryRun.permanentOnlyCount} item(s) cannot use the system trash.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            dryRun.blocked.take(6).forEach { blocked ->
                                Text(
                                    "· ${blocked.name}: ${blocked.reason.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (dryRun.blockedCount > 6) {
                                Text(
                                    "… ${dryRun.blockedCount - 6} more blocked file(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            dryRun.warnings.forEach { warning ->
                                Text(
                                    "Warning: $warning",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    TextButton(
                        onClick = {
                            manifestExporter.launch(
                                "deletion-manifest-${System.currentTimeMillis()}.txt",
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Export manifest (no files are touched)")
                    }
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    Row {
                        if (StorageTrashPlanner.supportsSystemTrash(Build.VERSION.SDK_INT) &&
                            trashPlan.eligible.isNotEmpty()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.prepareTrash { sender: IntentSender?, count: Int, error: String? ->
                                        if (sender != null) {
                                            error?.let { note ->
                                                snackbarScope.launch { snackbarHostState?.showSnackbar(note) }
                                            }
                                            showDeleteConfirm = false
                                            val launched = runCatching {
                                                trashLauncher.launch(
                                                    IntentSenderRequest.Builder(sender).build(),
                                                )
                                            }
                                            if (launched.isFailure) {
                                                viewModel.clearPendingTrash()
                                                snackbarScope.launch {
                                                    snackbarHostState?.showSnackbar(
                                                        "Android could not open the trash confirmation dialog " +
                                                            "(${launched.exceptionOrNull()?.message ?: "unavailable"}). " +
                                                            "No files were changed.",
                                                    )
                                                }
                                            }
                                        } else {
                                            snackbarScope.launch {
                                                snackbarHostState?.showSnackbar(
                                                    error ?: "Trash is unavailable for this selection.",
                                                )
                                            }
                                        }
                                    }
                                },
                            ) {
                                Text("Move ${trashPlan.eligible.size} to trash")
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.runDeletionDryRun() },
                            enabled = !state.isDryRunRunning,
                        ) {
                            Text(if (state.dryRun == null) "Run dry run" else "Re-run dry run")
                        }
                    }
                    Text(
                        text = "Permanent deletion cannot be undone.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        onClick = {
                            if (state.dryRun == null) return@Button
                            showDeleteConfirm = false
                            viewModel.deleteSelected { deleted, failed ->
                                snackbarScope.launch {
                                    snackbarHostState?.showSnackbar(
                                        "Finished: $deleted deleted, $failed failed or not attempted. " +
                                            "Open the results panel for cancellation state and failure reasons. " +
                                            "Permanent deletion cannot be undone.",
                                    )
                                }
                            }
                        },
                        enabled = state.dryRun != null && !state.isDryRunRunning,
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("Delete permanently")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showArchiveDeleteConfirm) {
        val verified = state.archiveItems.filter { it.canDeleteSource() }
        AlertDialog(
            onDismissRequest = { showArchiveDeleteConfirm = false },
            title = { Text("Delete verified sources?") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "Android will delete ${verified.size} source file(s) only after re-reading each " +
                            "destination copy and the source itself, matching byte counts and SHA-256.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    verified.take(8).forEach { item ->
                        Text(
                            "· ${item.source.displayName} → ${item.destinationName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (verified.size > 8) {
                        Text(
                            "… ${verified.size - 8} more",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "Destination copies are kept. Source deletion cannot be undone. Files whose " +
                            "destination fails verification, or whose provider forbids deletion, are kept.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showArchiveDeleteConfirm = false
                        viewModel.deleteVerifiedArchivedSources { deleted, failed, error ->
                            snackbarScope.launch {
                                snackbarHostState?.showSnackbar(
                                    error ?: "Deleted $deleted verified source(s); $failed kept. " +
                                        "Destination copies were kept.",
                                )
                            }
                        }
                    },
                    enabled = verified.isNotEmpty(),
                ) { Text("Delete sources") }
            },
            dismissButton = {
                TextButton(onClick = { showArchiveDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showQuickCleanPermanentConfirm) {
        AlertDialog(
            onDismissRequest = { showQuickCleanPermanentConfirm = false },
            title = { Text("Delete picked media permanently?") },
            text = {
                Text(
                    "Permanent deletion cannot be undone. Android will show its own consent dialog " +
                        "after you continue. The app has no media permission and cannot verify or undo " +
                        "the result. Cancel to keep every picked item.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showQuickCleanPermanentConfirm = false
                        launchQuickCleanRequest(permanent = true)
                    },
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showQuickCleanPermanentConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text("Request system restore?") },
            text = { Text("Android controls restore; this is not a guaranteed undo.") },
            confirmButton = {
                TextButton(onClick = {
                    showRestoreConfirm = false
                    viewModel.prepareRestore { sender, error ->
                        if (sender != null) {
                            error?.let { note ->
                                snackbarScope.launch { snackbarHostState?.showSnackbar(note) }
                            }
                            val launched = runCatching {
                                restoreLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            }
                            if (launched.isFailure) {
                                viewModel.clearPendingTrash()
                                snackbarScope.launch {
                                    snackbarHostState?.showSnackbar(
                                        "Android could not open the restore confirmation dialog " +
                                            "(${launched.exceptionOrNull()?.message ?: "unavailable"}). " +
                                            "Trash state was not changed.",
                                    )
                                }
                            }
                        } else {
                            snackbarScope.launch {
                                snackbarHostState?.showSnackbar(error ?: "Restore is unavailable.")
                            }
                        }
                    }
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { showRestoreConfirm = false }) { Text("Cancel") } },
        )
    }

    if (showNomediaCreateConfirm) {
        AlertDialog(
            onDismissRequest = { showNomediaCreateConfirm = false },
            title = { Text("Create .nomedia?") },
            text = {
                Text(
                    "Stops MediaStore indexing below this folder; other apps may still scan.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNomediaCreateConfirm = false
                        viewModel.createNomedia { created ->
                            snackbarScope.launch {
                                snackbarHostState?.showSnackbar(
                                    if (created) ".nomedia created" else "Could not create .nomedia",
                                )
                            }
                        }
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNomediaCreateConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showNomediaRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showNomediaRemoveConfirm = false },
            title = { Text("Remove .nomedia?") },
            text = {
                Text(
                    "Media indexing may resume below this folder.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNomediaRemoveConfirm = false
                        viewModel.removeNomedia { removed ->
                            snackbarScope.launch {
                                snackbarHostState?.showSnackbar(
                                    if (removed) ".nomedia removed" else "Could not remove .nomedia",
                                )
                            }
                        }
                    },
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { showNomediaRemoveConfirm = false }) { Text("Cancel") }
            },
        )
    }

    evidenceCandidate?.let { candidate ->
        val evidence = StorageClassifier.explain(
            candidate = candidate,
            allCandidates = state.candidates,
            thresholds = StorageClassifier.Thresholds(
                largeFileBytes = state.largeFileMb.toLong() * 1024L * 1024L,
                oldFileDays = state.oldFileDays,
                zeroByteThresholdBytes = state.zeroByteThresholdKb.toLong() * 1024L,
            ),
        )
        AlertDialog(
            onDismissRequest = { evidenceCandidate = null },
            title = { Text("Why this file was flagged") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(candidate.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        candidate.relativePath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${formatBytes(candidate.sizeBytes)} · modified ${formatDateTime(candidate.modifiedMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    evidence.lines.forEach { line ->
                        Text(
                            line.reason.groupLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            line.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Spacing.xs))
                    }
                    if (evidence.duplicatePeers.isNotEmpty()) {
                        Text(
                            "Same-name, same-size peers in this scan",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        evidence.duplicatePeers.take(6).forEach { peer ->
                            Text(
                                "· $peer",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (evidence.duplicatePeers.size > 6) {
                            Text(
                                "… ${evidence.duplicatePeers.size - 6} more",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "These are heuristics with measured values, not proof that the file is unwanted. " +
                            "Opening this sheet selects nothing and deletes nothing.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { evidenceCandidate = null }) { Text("Close") }
            },
        )
    }

    if (showSaveFilterDialog) {
        var presetName by remember { mutableStateOf("") }
        val reasonLabel = state.reasonFilter?.groupLabel() ?: "All categories"
        val presetLabel = state.activePreset?.label ?: "no review preset"
        AlertDialog(
            onDismissRequest = { showSaveFilterDialog = false },
            title = { Text("Save filter preset") },
            text = {
                Column {
                    Text(
                        "Saves the current category filter and review preset on this device so " +
                            "it survives app restarts. Applying a preset selects candidates for " +
                            "review; it never deletes anything.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Current: $reasonLabel · $presetLabel",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Preset name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Spacing.sm),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.saveFilterPreset(presetName)
                        showSaveFilterDialog = false
                    },
                    enabled = presetName.isNotBlank() &&
                        (state.reasonFilter != null || state.activePreset != null),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveFilterDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun StorageOverviewPanel(
    storage: StorageInfo?,
    forecast: com.privatefix.app.domain.StorageForecast?,
) {
    val internal = storage?.internal
    val usedFraction = if (internal != null && internal.totalBytes > 0L) {
        internal.usedBytes.toFloat() / internal.totalBytes
    } else {
        0f
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Internal storage",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            CompactStatus(
                status = if (internal == null) {
                    com.privatefix.app.data.models.DiagnosticStatus.NOT_AVAILABLE
                } else if (usedFraction >= 0.9f) {
                    com.privatefix.app.data.models.DiagnosticStatus.WARNING
                } else {
                    com.privatefix.app.data.models.DiagnosticStatus.NORMAL
                },
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = internal?.let { "${(usedFraction * 100).toInt()}%" } ?: "—",
                style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(Modifier.width(Spacing.xs))
            Text(
                text = "used",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Spacing.xs),
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        ProportionBar(
            usedFraction = usedFraction,
            color = if (usedFraction >= 0.9f) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell(
                "Used",
                internal?.let { formatBytes(it.usedBytes) } ?: "Unavailable",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                "Free",
                internal?.let { formatBytes(it.availableBytes) } ?: "Unavailable",
                modifier = Modifier.weight(1f),
            )
        }
        forecast?.let { estimate ->
            val days = estimate.daysToFull
            Text(
                text = if (days == null) {
                    "No sustained storage growth observed for a fill estimate"
                } else {
                    "Estimated free-space exhaustion in ${days.toInt()} days · ${estimate.confidence.name.lowercase()} confidence"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Based on up to 30 local samples; not a guarantee.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = internal?.let { "Total ${formatBytes(it.totalBytes)}" } ?: "StatFs unavailable",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        storage?.externalVolumes?.forEach { volume ->
            Text(
                text = "${volume.label} · ${formatBytes(volume.space.availableBytes)} free of ${formatBytes(volume.space.totalBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanScopePanel(
    state: StorageCareUiState,
    onPickFolder: () -> Unit,
    onScan: () -> Unit,
    onScanAll: () -> Unit,
    onScanExternal: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onCancelScan: () -> Unit,
    onLargeFileChange: (Int) -> Unit,
    onOldFileChange: (Int) -> Unit,
    onZeroByteThresholdChange: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "What is scanned",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = if (state.isScanning) "Scanning" else "Idle",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            MetricCell(
                "Folder scope",
                if (state.treeUri == null) "Not selected" else "Selected",
                supporting = "Storage Access Framework",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                "All files",
                when {
                    !state.allFilesSupported -> "Unsupported"
                    state.allFilesGranted -> "Granted"
                    else -> "Optional"
                },
                supporting = "Internal + SD card",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        if (state.treeUri == null) {
            Text(
                text = "Choose a folder to inspect files.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "GRANTED FOLDER",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = state.treeUri?.lastPathSegment ?: "Selected folder",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = if (state.folderGrantPersisted) {
                    "Access is limited to this tree and persists across app restarts."
                } else {
                    "Access is limited to this tree for this app session only; it was not persisted " +
                        "and must be reselected after the process ends."
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (state.folderGrantPersisted) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(
                onClick = onPickFolder,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.treeUri == null) "Select folder" else "Change folder")
            }
            FilledTonalButton(
                onClick = onScan,
                enabled = state.treeUri != null && !state.isScanning,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    when {
                        state.isScanning -> "Scanning…"
                        state.lastScanMillis == null -> "Scan folder"
                        else -> "Rescan"
                    },
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Scanning is read-only. Selecting or reviewing a file never changes it; " +
                "only the confirmation dialog can start a deletion.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        ConsoleDivider()
        Spacer(Modifier.height(Spacing.sm))
        when {
            !state.allFilesSupported -> Text(
                text = "All-files access requires Android 11 or newer. Folder mode remains available.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.allFilesGranted -> {
                OutlinedButton(
                    onClick = onScanAll,
                    enabled = !state.isScanning,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.scanMode == StorageScanMode.ALL_DEVICE) "Rescan internal storage" else "Scan internal storage")
                }
                Spacer(Modifier.height(Spacing.xs))
                OutlinedButton(
                    onClick = onScanExternal,
                    enabled = !state.isScanning && !state.storage?.externalVolumes.isNullOrEmpty(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (state.scanMode == StorageScanMode.EXTERNAL) {
                            "Rescan external storage"
                        } else {
                            "Scan SD card"
                        },
                    )
                }
            }
            else -> OutlinedButton(
                onClick = onOpenAllFiles,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Enable optional all-files access")
            }
        }
        if (state.pendingFullScan) {
            Text(
                text = "Waiting for the grant. The scan starts when you return to the app.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        state.folderAccessWarning?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            if (state.folderAccessLost) {
                OutlinedButton(
                    onClick = onPickFolder,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Reselect folder")
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text("Large-file threshold", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(50, 100, 250, 500).forEach { mb ->
                FilterChip(
                    selected = state.largeFileMb == mb,
                    onClick = { onLargeFileChange(mb) },
                    label = { Text("$mb MB") },
                )
            }
        }
        Text("Small-file threshold shown as zero-byte candidates", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(0, 1, 10).forEach { kb ->
                FilterChip(
                    selected = state.zeroByteThresholdKb == kb,
                    onClick = { onZeroByteThresholdChange(kb) },
                    label = { Text(if (kb == 0) "0 bytes" else "≤ $kb KB") },
                )
            }
        }
        Text("Old-file threshold", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(30, 90, 180, 365).forEach { days ->
                FilterChip(
                    selected = state.oldFileDays == days,
                    onClick = { onOldFileChange(days) },
                    label = { Text("$days d") },
                )
            }
        }
        Text(
            text = "Applies to next scan. Labels are candidates, not proof.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "All-files access is optional. Android/data and Android/obb stay excluded; deletion still requires selection.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProtectedFoldersPanel(
    state: StorageCareUiState,
    pathInput: String,
    onPathInputChange: (String) -> Unit,
    onAddFolder: () -> Unit,
    onAddPath: () -> Unit,
    onRemove: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "Protected entries stay out of results, counts, presets and totals. Deletion refuses " +
                "them and adding one never moves or removes a file.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.protectedFolders.isEmpty()) {
            Text(
                text = "No protected folders yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        } else {
            state.protectedFolders.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = StorageExclusions.label(entry),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = entry,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(
                        onClick = { onRemove(entry) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Remove")
                    }
                }
                ConsoleDivider()
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        OutlinedButton(
            onClick = onAddFolder,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Protect a folder")
        }
        Spacer(Modifier.height(Spacing.xs))
        OutlinedTextField(
            value = pathInput,
            onValueChange = onPathInputChange,
            label = { Text("Or a path such as DCIM/Private") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            onClick = onAddPath,
            enabled = pathInput.isNotBlank(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("Protect path")
        }
        state.protectionNotice?.let { notice ->
            Text(
                text = notice,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun ResultsSummaryPanel(
    candidates: List<StorageCandidate>,
    breakdown: StorageBreakdown,
    selectedUris: Set<String>,
    selectedBytes: Long,
    candidateBytes: Long,
    lastScanMillis: Long?,
    truncated: Boolean,
    error: String?,
    onSelectAll: () -> Unit,
    onReviewSelection: () -> Unit,
    onVerifyDuplicates: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Candidate set",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = candidates.size.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell("Candidates", formatBytes(candidateBytes), modifier = Modifier.weight(1f))
            MetricCell("Selected", formatBytes(selectedBytes), modifier = Modifier.weight(1f))
        }
        if (candidates.isNotEmpty()) {
            Text(
                text = "By folder: " + breakdown.byFolder.entries
                    .sortedByDescending { it.value.bytes }
                    .take(3)
                    .joinToString { "${it.key} ${formatBytes(it.value.bytes)}" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "By type: " + breakdown.byType.entries.sortedByDescending { it.value.bytes }.take(3)
                    .joinToString { "${it.key} ${formatBytes(it.value.bytes)}" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "By age: " + breakdown.byAge.entries
                    .sortedByDescending { it.value.bytes }
                    .joinToString { "${it.key} ${formatBytes(it.value.bytes)}" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Estimated from this scan's candidates, not total storage.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = lastScanMillis?.let { "Last scan ${formatDateTime(it)}" } ?: "No completed scan",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (truncated) {
            Text(
                text = "The scan was bounded for safety and did not cover the entire tree.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        error?.let {
            Spacer(Modifier.height(Spacing.xs))
            ConsoleErrorState(message = it)
        }
        Spacer(Modifier.height(Spacing.sm))
        ConsoleDivider()
        Spacer(Modifier.height(Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = candidates.isNotEmpty() && selectedUris.size == candidates.size,
                onCheckedChange = { onSelectAll() },
                enabled = candidates.isNotEmpty(),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Select all candidates",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "${selectedUris.size} of ${candidates.size} selected · selection is not deletion",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onReviewSelection,
                enabled = selectedUris.isNotEmpty(),
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Review ${selectedUris.size}")
            }
        }
        if (selectedUris.size > 1) {
            TextButton(onClick = onVerifyDuplicates) {
                Text("Verify selected duplicate hashes")
            }
        }
        Text(
            text = "Only the confirmation deletes. Hashing is read-only.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Totals for one candidate category across the whole scan, not just the window. */
private data class GroupTotal(val count: Int, val bytes: Long, val allSelected: Boolean)

@Composable
private fun ResultGroupHeader(
    reason: CandidateReason,
    groupCount: Int,
    groupBytes: Long,
    allSelected: Boolean,
    onSetGroupSelection: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = reason.groupLabel(),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = "$groupCount · ${formatBytes(groupBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = reason.groupExplanation(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = allSelected,
                onCheckedChange = onSetGroupSelection,
            )
            Text(
                text = if (allSelected) "Clear this category" else "Select all in ${reason.groupLabel()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CandidateRow(
    candidate: StorageCandidate,
    selected: Boolean,
    onToggle: () -> Unit,
    onExplain: () -> Unit,
) {
    val safe = candidate.safety == com.privatefix.app.data.models.StorageSafety.SAFE
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                } else {
                    androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .semantics {
                stateDescription = if (selected) "Selected" else "Not selected"
            }
            .clickable(
                onClickLabel = if (selected) "Deselect file" else "Select file",
                onClick = onToggle,
            ),
    ) {
        Row(
            modifier = Modifier.padding(vertical = Spacing.xs),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f)) {
                Text(text = candidate.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = candidate.relativePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${formatBytes(candidate.sizeBytes)} · ${formatDateTime(candidate.modifiedMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = candidate.reasons.joinToString(" · ") { it.groupLabel() },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(
                                if (safe) LocalStatusColors.current.success
                                else LocalStatusColors.current.warning,
                            ),
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Text(
                        text = if (safe) {
                            "Likely temporary/incomplete artifact · still review before deleting"
                        } else {
                            "Uncertain · may be personal or Mihon-managed data; do not delete blindly"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (safe) {
                            LocalStatusColors.current.success
                        } else {
                            LocalStatusColors.current.warning
                        },
                    )
                }
                TextButton(
                    onClick = onExplain,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Why flagged")
                }
            }
        }
    }
}

private data class InaccessibleDelta(
    val current: Int,
    val added: Int,
    val resolved: Int?,
    val examined: Int,
)

@Composable
private fun MediaGuardianPanel(
    state: StorageCareUiState,
    hasSelectedFolder: Boolean,
    onToggleCandidate: (String) -> Unit,
    onScanNearDuplicates: (treeWide: Boolean) -> Unit,
    onScanIntegrity: (treeWide: Boolean) -> Unit,
) {
    val imageCount = remember(state.candidates) {
        state.candidates.count {
            it.sizeBytes > 0L &&
                MediaKinds.isProbablyDecodableImage(it.name, Build.VERSION.SDK_INT)
        }
    }
    val candidateUris = remember(state.candidates) {
        state.candidates.mapTo(HashSet<String>()) { it.uriString }
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "Near-duplicate and media integrity",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "Appearance hashes find similar images; they never prove byte identity. " +
                "An exact duplicate group still requires the SHA-256 check. Integrity checks are bounded, " +
                "cancellable, and never select or delete anything.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        OutlinedButton(
            onClick = { onScanNearDuplicates(false) },
            enabled = !state.isWorking && !state.isScanning && imageCount >= 2,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Check near-duplicates in current results ($imageCount images)")
        }
        if (hasSelectedFolder) {
            Spacer(Modifier.height(Spacing.xs))
            OutlinedButton(
                onClick = { onScanNearDuplicates(true) },
                enabled = !state.isWorking && !state.isScanning,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Check near-duplicates in the selected folder")
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        OutlinedButton(
            onClick = { onScanIntegrity(false) },
            enabled = !state.isWorking && !state.isScanning && state.candidates.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Check integrity of current results")
        }
        if (hasSelectedFolder) {
            Spacer(Modifier.height(Spacing.xs))
            OutlinedButton(
                onClick = { onScanIntegrity(true) },
                enabled = !state.isWorking && !state.isScanning,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Check all media in the selected folder")
            }
        }
        state.similarMediaStatus?.let { status ->
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.similarMediaGroups.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Visually similar groups (not identical)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
            state.similarMediaGroups.take(8).forEachIndexed { index, group ->
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    "Similar group ${index + 1} · ${group.members.size} item(s) · " +
                        "max hash distance ${group.maxDistance} of 64",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                group.members.forEach { member ->
                    val reviewable = member.uriString in candidateUris
                    SimilarMediaMemberRow(
                        member = member,
                        selected = reviewable && member.uriString in state.selectedUris,
                        reviewable = reviewable,
                        onToggle = { onToggleCandidate(member.uriString) },
                    )
                    Spacer(Modifier.height(Spacing.xs))
                }
            }
            if (state.similarMediaGroups.size > 8) {
                Text(
                    "… ${state.similarMediaGroups.size - 8} more similar group(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.integrityStatus?.let { status ->
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val findings = state.integrityResults.filter { it.status != MediaIntegrityStatus.VERIFIED }
        if (findings.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Integrity findings",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.semantics { heading() },
            )
            findings.take(12).forEach { finding ->
                Text(
                    text = "${finding.displayName ?: finding.itemId} · ${finding.status.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (finding.status) {
                        MediaIntegrityStatus.CONFIRMED_CORRUPT,
                        MediaIntegrityStatus.INACCESSIBLE,
                        -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = finding.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (findings.size > 12) {
                Text(
                    "… ${findings.size - 12} more finding(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Findings are reported only. Nothing was selected, moved, or deleted.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SimilarMediaMemberRow(
    member: SimilarMediaMember,
    selected: Boolean,
    reviewable: Boolean,
    onToggle: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                else androidx.compose.ui.graphics.Color.Transparent,
            )
            .semantics {
                stateDescription = when {
                    !reviewable -> "Comparison only"
                    selected -> "Selected"
                    else -> "Not selected"
                }
            }
            .clickable(
                enabled = reviewable,
                onClickLabel = if (selected) "Deselect file" else "Select file",
                onClick = onToggle,
            ),
    ) {
        Row(
            modifier = Modifier.padding(vertical = Spacing.xs),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = if (reviewable) {
                    { onToggle() }
                } else {
                    null
                },
                enabled = reviewable,
            )
            Column(Modifier.weight(1f)) {
                Text(text = member.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = member.relativePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatBytes(member.sizeBytes) +
                        member.modifiedMillis?.let { " · ${formatDateTime(it)}" }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!reviewable) {
                    Text(
                        text = "Not in the current candidate review set; shown for comparison only.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchivePanel(
    state: StorageCareUiState,
    onPickDestination: () -> Unit,
    onClearDestination: () -> Unit,
    onCopySelected: () -> Unit,
    onRetryFailed: () -> Unit,
    onDeleteVerified: () -> Unit,
    onClearJournal: () -> Unit,
) {
    val verified = state.archiveItems.count { item ->
        item.canDeleteSource() &&
            !StorageExclusions.isProtected(item.source.uriString, "", state.protectedFolders)
    }
    val retryable = state.archiveItems.count {
        it.state == StorageArchivePlanner.ArchiveState.PLANNED ||
            it.state == StorageArchivePlanner.ArchiveState.FAILED ||
            it.state == StorageArchivePlanner.ArchiveState.ROLLED_BACK ||
            it.state == StorageArchivePlanner.ArchiveState.CANCELLED
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "Archive a verified copy",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "Copies the reviewed selection into a folder you choose. Every copy is re-read and " +
                "compared by byte count and SHA-256. The source is kept by default; deleting a source " +
                "is a separate action allowed only after verification.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = state.archiveDestination?.let { "Destination: ${StorageExclusions.label(it.toString())}" }
                ?: "No destination folder selected.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        OutlinedButton(
            onClick = onPickDestination,
            enabled = !state.isWorking,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Choose archive destination")
        }
        if (state.archiveDestination != null) {
            TextButton(
                onClick = onClearDestination,
                enabled = !state.isWorking,
            ) { Text("Clear destination") }
        }
        Spacer(Modifier.height(Spacing.xs))
        OutlinedButton(
            onClick = onCopySelected,
            enabled = !state.isWorking &&
                !state.isScanning &&
                state.archiveDestination != null &&
                state.selectedUris.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Copy ${state.selectedUris.size} selected file(s)")
        }
        if (retryable > 0) {
            Spacer(Modifier.height(Spacing.xs))
            OutlinedButton(
                onClick = onRetryFailed,
                enabled = !state.isWorking &&
                    !state.isScanning &&
                    state.archiveDestination != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Retry $retryable incomplete/failed copy/copies")
            }
        }
        if (verified > 0) {
            Spacer(Modifier.height(Spacing.xs))
            Button(
                onClick = onDeleteVerified,
                enabled = !state.isWorking && !state.isScanning,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Delete $verified verified source(s)…")
            }
        }
        state.archiveStatus?.let { status ->
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.archiveItems.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            state.archiveItems.take(10).forEach { item ->
                Text(
                    text = "${item.destinationName} · ${item.state.archiveLabel()} · " +
                        "${formatBytes(item.bytesWritten)} written",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (item.state) {
                        StorageArchivePlanner.ArchiveState.VERIFIED ->
                            MaterialTheme.colorScheme.primary
                        StorageArchivePlanner.ArchiveState.FAILED,
                        StorageArchivePlanner.ArchiveState.ROLLED_BACK,
                        StorageArchivePlanner.ArchiveState.SOURCE_DELETE_FAILED,
                        -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                item.error?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (state.archiveItems.size > 10) {
                Text(
                    "… ${state.archiveItems.size - 10} more archive item(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.archiveJournal.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Archive journal · ${state.archiveJournal.size} record(s)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                "Source deletion is offered for the current batch; earlier records stay in the " +
                    "journal for audit only.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.archiveJournal.take(3).forEach { entry ->
                Text(
                    "· ${entry.displayName} · ${entry.state.archiveLabel()} · ${entry.sourceUri}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onClearJournal, enabled = !state.archiveIsWorking) {
                Text("Clear archive journal")
            }
        }
    }
}

@Composable
private fun QuickCleanPanel(
    state: StorageCareUiState,
    onPick: () -> Unit,
    onTrash: () -> Unit,
    onDeletePermanently: () -> Unit,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "Photo Picker quick clean",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "Uses Android's privacy-preserving photo picker. No READ_MEDIA_IMAGES or " +
                "READ_MEDIA_VIDEO permission is requested. Android shows its own consent dialog and " +
                "the app never deletes on its own.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        OutlinedButton(
            onClick = onPick,
            enabled = !state.isWorking && !state.isScanning && state.quickCleanPendingUris.isEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Pick media with the system picker")
        }
        if (state.quickCleanItems.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "Picked media · ${state.quickCleanItems.size} item(s)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
            state.quickCleanItems.take(10).forEach { item ->
                val size = item.sizeBytes?.let(::formatBytes) ?: "size unknown"
                Text(
                    "· ${item.displayName} · $size",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.quickCleanItems.size > 10) {
                Text(
                    "… ${state.quickCleanItems.size - 10} more picked item(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(Spacing.xs))
            OutlinedButton(
                onClick = onTrash,
                enabled = !state.isWorking && !state.isScanning && state.quickCleanPendingUris.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Move picked media to system trash")
            }
            Spacer(Modifier.height(Spacing.xs))
            OutlinedButton(
                onClick = onDeletePermanently,
                enabled = !state.isWorking && !state.isScanning && state.quickCleanPendingUris.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Delete picked media permanently…")
            }
            TextButton(
                onClick = onClear,
                enabled = state.quickCleanPendingUris.isEmpty(),
            ) { Text("Clear picker selection") }
        }
        state.quickCleanStatus?.let { status ->
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

private fun StorageArchivePlanner.ArchiveState.archiveLabel(): String = when (this) {
    StorageArchivePlanner.ArchiveState.PLANNED -> "planned"
    StorageArchivePlanner.ArchiveState.COPYING -> "copying"
    StorageArchivePlanner.ArchiveState.COPIED -> "copied, not verified"
    StorageArchivePlanner.ArchiveState.VERIFIED -> "verified"
    StorageArchivePlanner.ArchiveState.FAILED -> "failed"
    StorageArchivePlanner.ArchiveState.ROLLED_BACK -> "failed, partial copy removed"
    StorageArchivePlanner.ArchiveState.CANCELLED -> "cancelled"
    StorageArchivePlanner.ArchiveState.SOURCE_DELETED -> "source deleted"
    StorageArchivePlanner.ArchiveState.SOURCE_DELETE_FAILED -> "source kept"
}

@Composable
private fun ScanDiffPanel(diff: ScanDiff, inaccessible: InaccessibleDelta) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "Since previous scan",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            "Compared with the previous completed scan in this session " +
                "(${diff.previousCount} → ${diff.currentCount} candidates). This comparison is not persisted.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell(
                "New",
                "${diff.addedCount} · ${formatBytes(diff.addedBytes)}",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                "Gone",
                "${diff.removedCount} · ${formatBytes(diff.removedBytes)}",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                "Size changed",
                diff.sizeChangedCount.toString(),
                supporting = signedBytes(diff.sizeDeltaBytes),
                modifier = Modifier.weight(1f),
            )
        }
        if (inaccessible.examined > 0) {
            Spacer(Modifier.height(Spacing.sm))
            MetricCell(
                "Inaccessible",
                "${inaccessible.current} · of ${inaccessible.examined} examined",
                supporting = if (inaccessible.resolved != null && inaccessible.added > 0) {
                    "+${inaccessible.added} newly inaccessible"
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = if (inaccessible.resolved == null) {
                    "Counts come from the last media integrity check and cover only examined items. " +
                        "No comparable previous integrity baseline exists, so a resolved count would be " +
                        "a guess; the count above is for this pass only."
                } else {
                    "Counts come from the last media integrity check and cover only examined items. " +
                        "${inaccessible.added} item(s) were not inaccessible in the previous comparable " +
                        "pass; ${inaccessible.resolved} previously inaccessible item(s) are no longer " +
                        "reported among the examined items."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!diff.hasChanges && inaccessible.examined == 0) {
            ConsoleEmptyState(
                title = "No changes",
                message = "No candidate changes between these two scans.",
            )
        }
    }
}

@Composable
private fun FolderTreemapPanel(
    tiles: List<TreemapTile>,
    byFolder: Map<String, StorageBreakdown.Bucket>,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Candidate treemap",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        if (tiles.isEmpty()) {
            ConsoleEmptyState(
                title = "No folders to show",
                message = "No folder-sized candidates to draw yet.",
            )
        } else {
        Text(
            "Tile area = candidate bytes; top 8 folders, rest grouped.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        // One chart node keeps TalkBack from walking decorative tiles; the same
        // numbers are repeated as ordinary text in the folder list below.
        val chartSummary = remember(tiles) {
            val total = tiles.sumOf { it.bytes }
            val largest = tiles.maxByOrNull { it.bytes }
            buildString {
                append("Folder treemap chart. ")
                append(tiles.size)
                append(if (tiles.size == 1) " folder tile, total " else " folder tiles, total ")
                append(formatBytes(total))
                append(". ")
                if (largest != null) {
                    append("Largest: ")
                    append(largest.label)
                    append(", ")
                    append(formatBytes(largest.bytes))
                    append(". ")
                }
                append("An equivalent text list follows below the chart.")
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clearAndSetSemantics {
                    contentDescription = chartSummary
                    role = Role.Image
                },
        ) {
            val availableWidth = maxWidth
            val availableHeight = maxHeight
            tiles.forEachIndexed { index, tile ->
                val tileWidth = availableWidth * (tile.right - tile.left)
                val tileHeight = availableHeight * (tile.bottom - tile.top)
                Box(
                    modifier = Modifier
                        .offset(
                            x = availableWidth * tile.left,
                            y = availableHeight * tile.top,
                        )
                        .size(
                            width = tileWidth.coerceAtLeast(1.dp),
                            height = tileHeight.coerceAtLeast(1.dp),
                        )
                        .padding(1.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primary.copy(
                                alpha = 0.16f + 0.5f * ((index + 1).toFloat() / tiles.size),
                            ),
                            shape = MaterialTheme.shapes.small,
                        )
                        .padding(4.dp),
                ) {
                    if (tileWidth >= 64.dp && tileHeight >= 36.dp) {
                        Column {
                            Text(
                                text = tile.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = formatBytes(tile.bytes),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Folder totals",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { heading() },
        )
        byFolder.entries
            .sortedByDescending { it.value.bytes }
            .take(8)
            .forEach { (folder, bucket) ->
                Text(
                    text = "· $folder · ${formatBytes(bucket.bytes)} · ${bucket.count} file(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DuplicateGroupsPanel(
    groups: List<VerifiedDuplicateGroup>,
    selectedUris: Set<String>,
    onToggle: (String) -> Unit,
    onExplain: (StorageCandidate) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Verified duplicate groups",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = groups.size.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            "These files have identical SHA-256 content hashes and byte sizes. Nothing is selected " +
                "automatically; choose exactly one copy to keep yourself.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        groups.forEachIndexed { index, group ->
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "Group ${index + 1} · ${formatBytes(group.sizeBytes)} · ${group.members.size} copies · " +
                    "digest ${group.digest.take(12)}…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            group.members.forEach { member ->
                CandidateRow(
                    candidate = member,
                    selected = member.uriString in selectedUris,
                    onToggle = { onToggle(member.uriString) },
                    onExplain = { onExplain(member) },
                )
                Spacer(Modifier.height(Spacing.xs))
            }
        }
    }
}

@Composable
private fun DeletionResultsPanel(
    results: List<FileDeletionResult>,
    cancelled: Boolean,
    isWorking: Boolean,
    onRetry: () -> Unit,
) {
    val succeeded = results.count { it.succeeded }
    val failed = results.filterNot { it.succeeded }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Deletion results",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            val allDeleted = failed.isEmpty()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(
                            if (allDeleted) {
                                LocalStatusColors.current.success
                            } else {
                                LocalStatusColors.current.critical
                            },
                        ),
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = if (cancelled) {
                        "Cancelled"
                    } else if (allDeleted) {
                        "Complete"
                    } else {
                        "Partial"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (allDeleted) {
                        LocalStatusColors.current.success
                    } else {
                        LocalStatusColors.current.critical
                    },
                )
            }
        }
        Text(
            text = "$succeeded deleted · ${failed.size} not deleted",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            if (cancelled) {
                "Batch cancelled. Untouched files remain; deleted files cannot be restored."
            } else {
                "Failures remain in place with reasons."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        failed.take(20).forEach { result ->
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = result.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = result.relativePath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${result.reasonCode?.label ?: "Failed"} · ${formatBytes(result.sizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            (result.detail ?: result.reasonCode?.explanation)?.let { explanation ->
                Text(
                    text = explanation,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (failed.size > 20) {
            Text(
                text = "… ${failed.size - 20} more failure(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (failed.isNotEmpty()) {
            OutlinedButton(
                onClick = onRetry,
                enabled = !isWorking,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm)
                    .heightIn(min = 48.dp),
            ) {
                Text("Retry ${failed.size} not-deleted file(s)")
            }
        }
    }
}

@Composable
private fun NomediaPanel(
    state: StorageCareUiState,
    onCreate: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = ".nomedia",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.sm))
        when {
            state.scanMode == StorageScanMode.ALL_DEVICE -> Text(
                text = "Folder-specific .nomedia management is available in folder mode.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.treeUri == null -> Text(
                text = "Select a folder to inspect its .nomedia marker.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.nomediaPresent == null -> ConsoleLoadingState(
                message = "Scanning the selected folder…",
            )
            state.nomediaPresent == true -> {
                Text(
                    text = ".nomedia is present in the selected folder.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Stops MediaStore indexing here; other apps may still scan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onRemove,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.padding(top = Spacing.sm),
                ) { Text("Remove .nomedia") }
            }
            else -> {
                Text(
                    text = ".nomedia is not present.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "May hide this folder from media indexing. Never created automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onCreate,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.padding(top = Spacing.sm),
                ) { Text("Create .nomedia") }
            }
        }
    }
}

private fun CandidateReason.groupLabel(): String = when (this) {
    CandidateReason.TEMP_FILE -> "Temporary files"
    CandidateReason.INCOMPLETE_DOWNLOAD -> "Incomplete downloads"
    CandidateReason.ZERO_BYTE -> "Zero-byte files"
    CandidateReason.LARGE_FILE -> "Large files"
    CandidateReason.DUPLICATE_CANDIDATE -> "Duplicate candidates"
    CandidateReason.MIHON_MANAGED -> "Mihon-managed folder"
    CandidateReason.OLD_FILE -> "Old files"
    CandidateReason.WHATSAPP_MEDIA -> "WhatsApp media"
    CandidateReason.TELEGRAM_MEDIA -> "Telegram media"
    CandidateReason.PERSONAL_MEDIA -> "Photos and videos"
}

private fun CandidateReason.groupExplanation(): String = when (this) {
    CandidateReason.TEMP_FILE -> "Temporary extension; a hint, not proof."
    CandidateReason.INCOMPLETE_DOWNLOAD -> "Likely an interrupted transfer."
    CandidateReason.ZERO_BYTE -> "Empty file or failed write."
    CandidateReason.LARGE_FILE -> "Listed for review; size alone is not a reason."
    CandidateReason.DUPLICATE_CANDIDATE -> "Same name and size; hash to verify."
    CandidateReason.MIHON_MANAGED -> "Mihon folder; treat downloads as personal."
    CandidateReason.OLD_FILE -> "Past the age threshold; age alone is not a reason."
    CandidateReason.WHATSAPP_MEDIA -> "Personal content; review in WhatsApp."
    CandidateReason.TELEGRAM_MEDIA -> "Personal content; review in Telegram."
    CandidateReason.PERSONAL_MEDIA -> "Grouped for inspection only; not a cleanup label."
}

private fun signedBytes(bytes: Long): String =
    if (bytes >= 0L) "+${formatBytes(bytes)}" else "−${formatBytes(-bytes)}"
