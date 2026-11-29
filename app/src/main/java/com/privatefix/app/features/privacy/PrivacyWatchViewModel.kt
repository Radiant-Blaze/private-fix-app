package com.privatefix.app.features.privacy

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatefix.app.core.privacy.GpsAuditItem
import com.privatefix.app.core.privacy.GpsAuditSummary
import com.privatefix.app.core.privacy.GpsExifReader
import com.privatefix.app.core.privacy.GpsExtractionStatus
import com.privatefix.app.core.privacy.GpsInspection
import com.privatefix.app.core.privacy.GpsJournalAction
import com.privatefix.app.core.privacy.GpsSourceActionOutcome
import com.privatefix.app.core.privacy.GpsStripEngine
import com.privatefix.app.core.privacy.GpsStripJournal
import com.privatefix.app.core.privacy.GpsStripJournalEntry
import com.privatefix.app.core.privacy.GpsStripJournalStore
import com.privatefix.app.core.privacy.GpsStripOutcome
import com.privatefix.app.core.privacy.GpsStripResult
import com.privatefix.app.core.privacy.GpsStripSupport
import com.privatefix.app.data.repositories.AppWatchlistRepository
import com.privatefix.app.data.repositories.AuditRepository
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.domain.ReportDigest
import com.privatefix.app.domain.isPartialAuditRecord
import com.privatefix.app.domain.privacy.AppBaseline
import com.privatefix.app.domain.privacy.AppChangeDetector
import com.privatefix.app.domain.privacy.AppChangeReport
import com.privatefix.app.domain.privacy.AppMetadata
import com.privatefix.app.domain.privacy.PrivacyMaintenanceDigest
import com.privatefix.app.domain.privacy.buildPrivacyMaintenanceDigest
import com.privatefix.app.domain.privacy.toAppMetadata
import com.privatefix.app.domain.toDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class GpsFileTarget(val uriString: String, val name: String)

data class PrivacyWatchUiState(
    val hasLoaded: Boolean = false,
    val isRefreshing: Boolean = false,
    val isAcknowledging: Boolean = false,
    val inventory: List<AppMetadata> = emptyList(),
    val baseline: AppBaseline? = null,
    val previousBaseline: AppBaseline? = null,
    val changes: AppChangeReport? = null,
    val appError: String? = null,
    val notice: String? = null,
    val digest: PrivacyMaintenanceDigest? = null,
    // GPS audit
    val treeUri: Uri? = null,
    val treeGrantPersisted: Boolean = false,
    val treeWritable: Boolean = false,
    val gpsFiles: List<GpsAuditItem> = emptyList(),
    val gpsSelectedUris: Set<String> = emptySet(),
    val gpsSummary: GpsAuditSummary? = null,
    val gpsScanTruncated: Boolean = false,
    val isScanning: Boolean = false,
    val scanInspected: Int = 0,
    val scanTotal: Int = 0,
    val gpsNotice: String? = null,
    val gpsError: String? = null,
    // GPS stripping
    val isStripping: Boolean = false,
    val stripCompleted: Int = 0,
    val stripTotal: Int = 0,
    val stripResults: List<GpsStripResult> = emptyList(),
    val journal: List<GpsStripJournalEntry> = emptyList(),
    val verifiedCopyBySource: Map<String, String> = emptyMap(),
    val rollbackableEntryIds: Set<String> = emptySet(),
    val pendingDeleteSource: GpsFileTarget? = null,
    val pendingReplaceSource: GpsFileTarget? = null,
    val pendingRollbackEntry: GpsStripJournalEntry? = null,
    val isSourceActionRunning: Boolean = false,
) {
    val baselineAvailable: Boolean get() = baseline != null
    val verifiedCopyCount: Int get() = verifiedCopyBySource.size
    val gpsTaggedCount: Int get() = gpsFiles.count { it.hasGpsTags }
    val selectedGpsCount: Int get() = gpsFiles.count { it.uriString in gpsSelectedUris && it.hasGpsTags }
}

/**
 * Privacy Watch: permission-free app-inventory diffing, a bounded SAF GPS audit with
 * verified GPS-free copies, and a rollback journal. It performs no network access and
 * never deletes or rewrites an original without an explicit user confirmation.
 */
class PrivacyWatchViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val auditRepository = AuditRepository(context)
    private val watchlistRepository = AppWatchlistRepository(context)
    private val historyRepository = HistoryRepository(context)
    private val stripEngine = GpsStripEngine(context)
    private val journalStore = GpsStripJournalStore(context)
    private val contentResolver = context.contentResolver

    private val _state = MutableStateFlow(PrivacyWatchUiState())
    val state: StateFlow<PrivacyWatchUiState> = _state.asStateFlow()

    private var appRefreshJob: Job? = null
    private var scanJob: Job? = null
    private var stripJob: Job? = null

    /** Document handles from the current scan; never persisted. */
    private val documentIndex = mutableMapOf<String, DocumentFile>()
    private val parentIndex = mutableMapOf<String, DocumentFile>()

    private var latestReportDigest: ReportDigest? = null
    private var latestReportAtMillis: Long? = null

    init {
        viewModelScope.launch {
            journalStore.entries.collect { entries ->
                update { it.copy(journal = entries) }
            }
        }
        viewModelScope.launch {
            historyRepository.observeReports(limit = 8).collect { reports ->
                val latest = reports
                    .filterNot { it.isPartialAuditRecord() }
                    .maxByOrNull { it.createdAtMillis }
                latestReportDigest = withContext(Dispatchers.Default) { latest?.toDigest() }
                latestReportAtMillis = latest?.createdAtMillis
                update { it }
            }
        }
    }

    fun ensureLoaded() {
        if (_state.value.hasLoaded) return
        update { it.copy(hasLoaded = true) }
        viewModelScope.launch {
            val baseline = runCatching { watchlistRepository.loadBaseline() }.getOrNull()
            val previous = runCatching { watchlistRepository.loadPrevious() }.getOrNull()
            update { it.copy(baseline = baseline, previousBaseline = previous) }
            refreshApps()
        }
    }

    /** Refreshes the installed-app inventory; no special access or usage permission is used. */
    fun refreshApps() {
        if (appRefreshJob?.isActive == true) return
        appRefreshJob = viewModelScope.launch {
            update { it.copy(isRefreshing = true, appError = null, notice = null) }
            try {
                val inventory = withContext(Dispatchers.IO) {
                    auditRepository.collectAppInventory()
                        .map { item -> item.toAppMetadata() }
                        .sortedBy { it.label.lowercase() }
                }
                val baseline = runCatching { watchlistRepository.loadBaseline() }.getOrNull()
                if (inventory.isEmpty()) {
                    update {
                        it.copy(
                            isRefreshing = false,
                            inventory = emptyList(),
                            baseline = baseline,
                            changes = null,
                            appError = "The app inventory returned no apps, so no removals were " +
                                "reported. Try refreshing again.",
                        )
                    }
                    return@launch
                }
                val report = AppChangeDetector.detect(
                    current = inventory,
                    baseline = baseline,
                    inventoryComplete = true,
                )
                update {
                    it.copy(
                        isRefreshing = false,
                        inventory = inventory,
                        baseline = baseline,
                        changes = report,
                        appError = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                update {
                    it.copy(
                        isRefreshing = false,
                        appError = "The app inventory could not be read: " +
                            (failure.message ?: "unexpected error") + ".",
                    )
                }
            }
        }
    }

    /** Makes the current inventory the baseline and keeps the previous baseline for comparison. */
    fun acknowledgeBaseline() {
        if (_state.value.isAcknowledging) return
        val inventory = _state.value.inventory
        if (inventory.isEmpty()) {
            update {
                it.copy(
                    appError = "Refresh the app inventory before setting a baseline.",
                )
            }
            return
        }
        viewModelScope.launch {
            update { it.copy(isAcknowledging = true, appError = null) }
            try {
                val previous = _state.value.baseline
                val baseline = watchlistRepository.acknowledge(inventory)
                val report = AppChangeDetector.detect(
                    current = inventory,
                    baseline = baseline,
                    inventoryComplete = true,
                )
                update {
                    it.copy(
                        isAcknowledging = false,
                        baseline = baseline,
                        previousBaseline = previous ?: it.previousBaseline,
                        changes = report,
                        notice = "Baseline updated with ${baseline.apps.size} app(s). " +
                            "Future changes are compared against this snapshot.",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                update {
                    it.copy(
                        isAcknowledging = false,
                        appError = "The baseline could not be saved: " +
                            (failure.message ?: "unexpected error") + ".",
                    )
                }
            }
        }
    }

    fun dismissNotice() {
        update { it.copy(notice = null, gpsNotice = null) }
    }

    // ---- GPS audit -----------------------------------------------------------------

    fun onTreeSelected(uri: Uri) {
        val writeGrant = runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }.isSuccess
        val readGrant = writeGrant || runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        val persisted = readGrant && contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        val persistedWrite = writeGrant && contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
        documentIndex.clear()
        parentIndex.clear()
        update {
            it.copy(
                treeUri = uri,
                treeGrantPersisted = persisted,
                treeWritable = writeGrant || persistedWrite,
                gpsFiles = emptyList(),
                gpsSelectedUris = emptySet(),
                gpsSummary = null,
                gpsError = null,
                gpsNotice = when {
                    writeGrant -> "Folder selected. Write access is available for verified output copies."
                    persistedWrite -> "Folder selected with persisted write access."
                    else -> "Folder selected read-only. GPS can be inspected, but copies cannot be " +
                        "created here. Re-select the folder and allow write access to strip GPS."
                },
            )
        }
        scanTree()
    }

    fun scanTree() {
        if (scanJob?.isActive == true) return
        val treeUri = _state.value.treeUri ?: return
        val root = DocumentFile.fromTreeUri(context, treeUri)
        if (root == null) {
            update { it.copy(gpsError = "The selected folder is no longer accessible.", isScanning = false) }
            return
        }
        scanJob = viewModelScope.launch {
            update {
                it.copy(
                    isScanning = true,
                    gpsFiles = emptyList(),
                    gpsSelectedUris = emptySet(),
                    gpsSummary = null,
                    gpsError = null,
                    gpsNotice = null,
                    scanInspected = 0,
                    scanTotal = 0,
                )
            }
            try {
                val envelope = withContext(Dispatchers.IO) { collectImages(root) }
                documentIndex.clear()
                parentIndex.clear()
                envelope.files.forEach { entry ->
                    documentIndex[entry.document.uri.toString()] = entry.document
                    parentIndex[entry.document.uri.toString()] = entry.parent
                }
                val placeholders = envelope.files.map { entry ->
                    GpsAuditItem(
                        uriString = entry.document.uri.toString(),
                        name = entry.name,
                        sizeBytes = entry.sizeBytes,
                        status = GpsExtractionStatus.PENDING,
                    )
                }
                update {
                    it.copy(
                        isScanning = true,
                        gpsFiles = placeholders,
                        scanTotal = placeholders.size,
                        scanInspected = 0,
                        gpsScanTruncated = envelope.truncated,
                    )
                }
                val inspected = mutableListOf<GpsAuditItem>()
                envelope.files.forEachIndexed { index, entry ->
                    currentCoroutineContext().ensureActive()
                    val uriString = entry.document.uri.toString()
                    val inspection = withContext(Dispatchers.IO) { inspectDocument(entry.document.uri) }
                    val item = GpsAuditItem(
                        uriString = uriString,
                        name = entry.name,
                        sizeBytes = entry.sizeBytes,
                        status = inspection?.status ?: GpsExtractionStatus.PROVIDER_ERROR,
                        latitude = inspection?.latitude,
                        longitude = inspection?.longitude,
                        detail = inspection?.detail,
                    )
                    inspected += item
                    val snapshot = inspected.toList()
                    update {
                        it.copy(
                            gpsFiles = snapshot + placeholders.drop(snapshot.size),
                            scanInspected = index + 1,
                        )
                    }
                }
                val summary = GpsAuditSummary.of(inspected, truncated = envelope.truncated)
                update {
                    it.copy(
                        isScanning = false,
                        gpsFiles = inspected,
                        gpsSummary = summary,
                        gpsError = summary.error,
                    )
                }
            } catch (cancelled: CancellationException) {
                val current = _state.value.gpsFiles
                val summary = GpsAuditSummary.of(current, cancelled = true)
                update {
                    it.copy(
                        isScanning = false,
                        gpsSummary = summary,
                        gpsError = summary.error,
                    )
                }
                throw cancelled
            } catch (failure: Exception) {
                update {
                    it.copy(
                        isScanning = false,
                        gpsError = "The image scan failed: " +
                            (failure.message ?: "unexpected error") + ".",
                    )
                }
            }
        }
    }

    private data class ScannedImage(
        val document: DocumentFile,
        val parent: DocumentFile,
        val name: String,
        val sizeBytes: Long,
    )
    private data class ScanEnvelope(val files: List<ScannedImage>, val truncated: Boolean)

    private fun collectImages(root: DocumentFile): ScanEnvelope {
        val files = mutableListOf<ScannedImage>()
        val pending = ArrayDeque<Pair<DocumentFile, Int>>()
        pending.add(root to 0)
        var visited = 0
        var truncated = false
        scan@ while (pending.isNotEmpty()) {
            val (directory, depth) = pending.removeFirst()
            if (depth > MAX_SCAN_DEPTH) {
                truncated = true
                continue
            }
            val children = runCatching { directory.listFiles() }.getOrNull() ?: emptyArray()
            for (child in children) {
                visited++
                if (visited > MAX_SCAN_ENTRIES) {
                    truncated = true
                    break@scan
                }
                if (child.isDirectory) {
                    if (depth + 1 <= MAX_SCAN_DEPTH) pending.add(child to depth + 1)
                    continue
                }
                val name = child.name ?: continue
                if (!GpsStripSupport.isAuditableImage(name)) continue
                if (files.size >= MAX_IMAGES) {
                    truncated = true
                    break@scan
                }
                files += ScannedImage(
                    document = child,
                    parent = directory,
                    name = name,
                    sizeBytes = runCatching { child.length() }.getOrDefault(0L).coerceAtLeast(0L),
                )
            }
        }
        return ScanEnvelope(files.sortedBy { it.name.lowercase() }, truncated)
    }

    private fun inspectDocument(uri: Uri): GpsInspection? = try {
        contentResolver.openInputStream(uri)?.use { input -> GpsExifReader.inspectStream(input) }
    } catch (_: Exception) {
        null
    }

    fun toggleGpsSelection(uriString: String) {
        val current = _state.value.gpsSelectedUris
        update {
            it.copy(
                gpsSelectedUris = if (uriString in current) current - uriString else current + uriString,
            )
        }
    }

    fun selectAllGps() {
        update {
            it.copy(
                gpsSelectedUris = it.gpsFiles
                    .filter { item -> item.hasGpsTags }
                    .map { item -> item.uriString }
                    .toSet(),
            )
        }
    }

    fun clearGpsSelection() {
        update { it.copy(gpsSelectedUris = emptySet()) }
    }

    // ---- GPS stripping -------------------------------------------------------------

    fun stripSelected() {
        if (stripJob?.isActive == true || _state.value.isScanning) return
        val selected = _state.value.gpsFiles.filter {
            it.uriString in _state.value.gpsSelectedUris && it.hasGpsTags
        }
        if (selected.isEmpty()) {
            update {
                it.copy(gpsNotice = "Select at least one image with GPS tags to create a stripped copy.")
            }
            return
        }
        stripJob = viewModelScope.launch {
            update {
                it.copy(
                    isStripping = true,
                    stripCompleted = 0,
                    stripTotal = selected.size,
                    stripResults = emptyList(),
                    gpsNotice = null,
                    gpsError = null,
                )
            }
            val results = mutableListOf<GpsStripResult>()
            var currentOutput: Uri? = null
            var journalFailed = false
            try {
                selected.forEachIndexed { index, item ->
                    currentCoroutineContext().ensureActive()
                    val document = documentIndex[item.uriString]
                        ?: DocumentFile.fromSingleUri(context, Uri.parse(item.uriString))
                    val parent = parentIndex[item.uriString] ?: document?.parentFile
                    if (document == null) {
                        results += GpsStripResult(
                            sourceUri = item.uriString,
                            sourceName = item.name,
                            outcome = GpsStripOutcome.PROVIDER_ERROR,
                            detail = "The source document is no longer available.",
                        )
                    } else if (!GpsStripSupport.canStrip(item.name)) {
                        results += GpsStripResult(
                            sourceUri = item.uriString,
                            sourceName = item.name,
                            outcome = GpsStripOutcome.UNSUPPORTED_FORMAT,
                        )
                    } else if (parent == null || !parent.canWrite()) {
                        results += GpsStripResult(
                            sourceUri = item.uriString,
                            sourceName = item.name,
                            outcome = GpsStripOutcome.OUTPUT_WRITE_FAILED,
                            detail = "No writable parent folder is available for the copy.",
                        )
                    } else {
                        val created = withContext(Dispatchers.IO) {
                            val existing = runCatching {
                                parent.listFiles().mapNotNull { it.name }
                            }.getOrDefault(emptyList()).toSet()
                            val candidate = GpsStripSupport.outputName(item.name, existing)
                            candidate to runCatching {
                                parent.createFile(GpsStripSupport.mimeType(item.name), candidate)
                            }.getOrNull()
                        }
                        val outputName = created.first
                        val output = created.second
                        if (output == null) {
                            results += GpsStripResult(
                                sourceUri = item.uriString,
                                sourceName = item.name,
                                outcome = GpsStripOutcome.OUTPUT_WRITE_FAILED,
                                detail = "Android could not create a sibling copy in this folder.",
                            )
                        } else {
                            currentOutput = output.uri
                            val result = stripEngine.createStrippedCopy(
                                source = document.uri,
                                sourceName = item.name,
                                output = output.uri,
                                outputName = output.name ?: outputName,
                            )
                            currentOutput = null
                            results += result
                            if (result.verified) {
                                val entry = GpsStripJournalEntry(
                                    id = UUID.randomUUID().toString(),
                                    timestampMillis = System.currentTimeMillis(),
                                    sourceName = item.name,
                                    sourceUri = item.uriString,
                                    outputName = result.outputName,
                                    outputUri = result.outputUri,
                                    action = GpsJournalAction.COPY,
                                    verified = true,
                                    note = result.detail,
                                )
                                if (!recordJournal(entry)) {
                                    journalFailed = true
                                }
                            } else {
                                // An unverified or empty output must not be left behind.
                                stripEngine.deleteDocument(output.uri)
                            }
                        }
                    }
                    val done = results.toList()
                    update {
                        it.copy(
                            stripResults = done,
                            stripCompleted = index + 1,
                            gpsFiles = it.gpsFiles,
                        )
                    }
                }
                val verified = results.count { it.verified }
                update {
                    it.copy(
                        isStripping = false,
                        stripResults = results.toList(),
                        gpsNotice = buildString {
                            if (verified > 0) {
                                append(
                                    "$verified GPS-free copy/copies were created and verified. " +
                                        "Originals are unchanged until you explicitly replace or delete one.",
                                )
                            } else {
                                append("No GPS-free copy was verified. No original was changed.")
                            }
                            if (journalFailed) {
                                append(
                                    " Some verified copies could not be saved to the local journal, " +
                                        "so source actions are unavailable for them.",
                                )
                            }
                        },
                        gpsError = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                currentOutput?.let { stripEngine.deleteDocument(it) }
                update {
                    it.copy(
                        isStripping = false,
                        stripResults = results.toList(),
                        gpsNotice = "GPS stripping was cancelled. Any partial copy was removed.",
                    )
                }
                throw cancelled
            } catch (failure: Exception) {
                currentOutput?.let { stripEngine.deleteDocument(it) }
                update {
                    it.copy(
                        isStripping = false,
                        stripResults = results.toList(),
                        gpsError = "GPS stripping failed: " +
                            (failure.message ?: "unexpected error") + ". " +
                            "No original was changed.",
                    )
                }
            }
        }
    }

    fun cancelStripping() {
        stripJob?.cancel()
    }

    fun requestDeleteSource(uriString: String) {
        val item = _state.value.gpsFiles.firstOrNull { it.uriString == uriString } ?: return
        if (GpsStripJournal.verifiedCopy(_state.value.journal, uriString) == null) {
            update {
                it.copy(
                    gpsNotice = "Create and verify a GPS-free copy before deleting the original.",
                )
            }
            return
        }
        update { it.copy(pendingDeleteSource = GpsFileTarget(uriString, item.name)) }
    }

    fun requestReplaceSource(uriString: String) {
        val item = _state.value.gpsFiles.firstOrNull { it.uriString == uriString } ?: return
        if (GpsStripJournal.verifiedCopy(_state.value.journal, uriString) == null) {
            update {
                it.copy(
                    gpsNotice = "Create and verify a GPS-free copy before replacing the original.",
                )
            }
            return
        }
        update { it.copy(pendingReplaceSource = GpsFileTarget(uriString, item.name)) }
    }

    fun cancelPendingSourceAction() {
        update {
            it.copy(
                pendingDeleteSource = null,
                pendingReplaceSource = null,
                pendingRollbackEntry = null,
            )
        }
    }

    /**
     * Deletes the original only after the journal's verified copy is re-read and still
     * has no GPS tags. The confirmation dialog is the explicit user authorization.
     */
    fun confirmDeleteSource() {
        val target = _state.value.pendingDeleteSource ?: return
        if (_state.value.isSourceActionRunning) return
        viewModelScope.launch {
            update { it.copy(isSourceActionRunning = true, pendingDeleteSource = null) }
            try {
                val copy = GpsStripJournal.verifiedCopy(_state.value.journal, target.uriString)
                val outputUri = copy?.outputUri
                if (copy == null || outputUri == null) {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = GpsSourceActionOutcome.NO_VERIFIED_OUTPUT.message,
                        )
                    }
                    return@launch
                }
                val copyCheck = withContext(Dispatchers.IO) {
                    stripEngine.inspectUri(Uri.parse(outputUri))
                }
                if (copyCheck == null) {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = GpsSourceActionOutcome.OUTPUT_MISSING.message,
                        )
                    }
                    return@launch
                }
                if (!copyCheck.isConfirmedNoGps) {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = if (copyCheck.hasGpsTags) {
                                "The verified copy now contains GPS tags, so the original " +
                                    "was not deleted."
                            } else {
                                "The copy could not be parsed to confirm GPS absence, so the " +
                                    "original was not deleted."
                            },
                        )
                    }
                    return@launch
                }
                val deleted = withContext(Dispatchers.IO) {
                    stripEngine.deleteDocument(Uri.parse(target.uriString))
                }
                if (deleted) {
                    recordJournal(
                        GpsStripJournalEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            sourceName = target.name,
                            sourceUri = target.uriString,
                            outputName = copy.outputName,
                            outputUri = copy.outputUri,
                            action = GpsJournalAction.DELETE_SOURCE,
                            verified = true,
                            note = "Original deleted after GPS-free copy verification.",
                        ),
                    )
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsFiles = it.gpsFiles.filterNot { item -> item.uriString == target.uriString },
                            gpsSelectedUris = it.gpsSelectedUris - target.uriString,
                            gpsNotice = GpsSourceActionOutcome.SOURCE_DELETED.message,
                        )
                    }
                } else {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = "Android did not delete the original. Nothing is claimed.",
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                update {
                    it.copy(
                        isSourceActionRunning = false,
                        gpsError = "The original could not be deleted: " +
                            (failure.message ?: "unexpected error") + ".",
                    )
                }
            }
        }
    }

    /** Replaces the original with the verified copy, then re-reads the original. */
    fun confirmReplaceSource() {
        val target = _state.value.pendingReplaceSource ?: return
        if (_state.value.isSourceActionRunning) return
        viewModelScope.launch {
            update { it.copy(isSourceActionRunning = true, pendingReplaceSource = null) }
            try {
                val copy = GpsStripJournal.verifiedCopy(_state.value.journal, target.uriString)
                val outputUri = copy?.outputUri
                if (copy == null || outputUri == null) {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = GpsSourceActionOutcome.NO_VERIFIED_OUTPUT.message,
                        )
                    }
                    return@launch
                }
                val result = withContext(Dispatchers.IO) {
                    stripEngine.replaceSourceWithCopy(
                        source = Uri.parse(target.uriString),
                        sourceName = target.name,
                        verifiedCopy = Uri.parse(outputUri),
                    )
                }
                if (result.verified) {
                    recordJournal(
                        GpsStripJournalEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            sourceName = target.name,
                            sourceUri = target.uriString,
                            outputName = copy.outputName,
                            outputUri = copy.outputUri,
                            action = GpsJournalAction.REPLACE_SOURCE,
                            verified = true,
                            note = "Original replaced with the verified GPS-free copy.",
                        ),
                    )
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsFiles = it.gpsFiles.map { item ->
                                if (item.uriString == target.uriString) {
                                    item.copy(
                                        status = GpsExtractionStatus.NO_GPS,
                                        latitude = null,
                                        longitude = null,
                                        detail = "Replaced with the verified GPS-free copy.",
                                    )
                                } else {
                                    item
                                }
                            },
                            gpsSelectedUris = it.gpsSelectedUris - target.uriString,
                            gpsNotice = result.message,
                        )
                    }
                } else {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = result.message,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                update {
                    it.copy(
                        isSourceActionRunning = false,
                        gpsError = "The replacement failed: " +
                            (failure.message ?: "unexpected error") + ".",
                    )
                }
            }
        }
    }

    fun requestRollback(entry: GpsStripJournalEntry) {
        if (!GpsStripJournal.canRollbackOutput(_state.value.journal, entry)) {
            update {
                it.copy(
                    gpsNotice = "This copy cannot be rolled back because the original was already " +
                        "replaced or deleted.",
                )
            }
            return
        }
        update { it.copy(pendingRollbackEntry = entry) }
    }

    fun confirmRollbackOutput() {
        val entry = _state.value.pendingRollbackEntry ?: return
        if (_state.value.isSourceActionRunning) return
        viewModelScope.launch {
            update { it.copy(isSourceActionRunning = true, pendingRollbackEntry = null) }
            try {
                if (!GpsStripJournal.canRollbackOutput(_state.value.journal, entry)) {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = "Rollback is not allowed for this journal state.",
                        )
                    }
                    return@launch
                }
                val outputUri = entry.outputUri
                if (outputUri == null) {
                    update {
                        it.copy(
                            isSourceActionRunning = false,
                            gpsNotice = "This journal entry has no output copy to remove.",
                        )
                    }
                    return@launch
                }
                val removed = withContext(Dispatchers.IO) {
                    stripEngine.deleteDocument(Uri.parse(outputUri))
                }
                if (removed) {
                    recordJournal(
                        GpsStripJournalEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            sourceName = entry.sourceName,
                            sourceUri = entry.sourceUri,
                            outputName = entry.outputName,
                            outputUri = entry.outputUri,
                            action = GpsJournalAction.ROLLBACK_OUTPUT,
                            verified = false,
                            note = "Removed the GPS-free copy; the original was never modified.",
                        ),
                    )
                }
                update {
                    it.copy(
                        isSourceActionRunning = false,
                        gpsNotice = if (removed) {
                            "The GPS-free copy was removed. The original was not modified."
                        } else {
                            "The copy could not be removed; it may already be gone. The original " +
                                "was not modified."
                        },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                update {
                    it.copy(
                        isSourceActionRunning = false,
                        gpsError = "Rollback failed: " +
                            (failure.message ?: "unexpected error") + ".",
                    )
                }
            }
        }
    }

    /** Journal persistence is best-effort; a verified file action must not be misreported. */
    private suspend fun recordJournal(entry: GpsStripJournalEntry): Boolean =
        runCatching { journalStore.append(entry) }.isSuccess

    private fun update(transform: (PrivacyWatchUiState) -> PrivacyWatchUiState) {
        _state.value = withDigest(transform(_state.value))
    }

    private fun withDigest(state: PrivacyWatchUiState): PrivacyWatchUiState {
        val verifiedCopies = GpsStripJournal.verifiedCopies(state.journal)
        val copyBySource = verifiedCopies
            .asReversed()
            .mapNotNull { entry -> entry.outputUri?.let { output -> entry.sourceUri to output } }
            .toMap()
        val rollbackable = verifiedCopies
            .filter { entry -> GpsStripJournal.canRollbackOutput(state.journal, entry) }
            .map { it.id }
            .toSet()
        val digest = buildPrivacyMaintenanceDigest(
            report = latestReportDigest,
            reportAtMillis = latestReportAtMillis,
            appChanges = state.changes,
            gpsTaggedFiles = state.gpsFiles.count { it.hasGpsTags },
            gpsStrippedFiles = verifiedCopies.size,
        )
        return state.copy(
            verifiedCopyBySource = copyBySource,
            rollbackableEntryIds = rollbackable,
            digest = digest,
        )
    }

    private companion object {
        const val MAX_SCAN_DEPTH = 8
        const val MAX_IMAGES = 300
        const val MAX_SCAN_ENTRIES = 2000
    }
}
