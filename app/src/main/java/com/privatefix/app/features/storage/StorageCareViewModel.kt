package com.privatefix.app.features.storage

import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatefix.app.core.media.MediaIntegrityProber
import com.privatefix.app.core.media.MediaPoolItem
import com.privatefix.app.core.media.MediaTreeWalker
import com.privatefix.app.core.media.PerceptualHashReader
import com.privatefix.app.core.storage.StorageScanScheduler
import com.privatefix.app.core.utils.ExifGpsInspector
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.data.repositories.STORAGE_FILTER_PRESET_LIMIT
import com.privatefix.app.data.repositories.StorageFilterPreset
import com.privatefix.app.data.repositories.StorageRepository
import com.privatefix.app.data.repositories.StorageScanner
import com.privatefix.app.domain.DeletionDryRun
import com.privatefix.app.domain.DeletionFailureReason
import com.privatefix.app.domain.DeletionManifest
import com.privatefix.app.domain.DuplicateHasher
import com.privatefix.app.domain.FileDeletionResult
import com.privatefix.app.domain.ScanDiff
import com.privatefix.app.domain.StorageCandidateWindows
import com.privatefix.app.domain.StorageClassifier
import com.privatefix.app.domain.StorageExclusions
import com.privatefix.app.domain.StorageFilter
import com.privatefix.app.domain.StorageForecast
import com.privatefix.app.domain.StorageMetadataReview
import com.privatefix.app.domain.forecastStorage
import com.privatefix.app.domain.StoragePreset
import com.privatefix.app.domain.StoragePresets
import com.privatefix.app.domain.StorageTrashPlanner
import com.privatefix.app.domain.deletionDryRun
import com.privatefix.app.domain.media.HashedMedia
import com.privatefix.app.domain.media.MediaIntegrityResult
import com.privatefix.app.domain.media.MediaIntegrityStatus
import com.privatefix.app.domain.media.MediaIntegritySummary
import com.privatefix.app.domain.media.MediaKinds
import com.privatefix.app.domain.media.SimilarMediaGroup
import com.privatefix.app.domain.media.groupSimilarMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest

enum class StorageScanMode {
    FOLDER,
    ALL_DEVICE,
    EXTERNAL,
}


data class StoragePrivacyFinding(val name: String, val relativePath: String)

/** Hash-verified duplicate group for the review UI; nothing is selected automatically. */
data class VerifiedDuplicateGroup(
    val digest: String,
    val sizeBytes: Long,
    val members: List<StorageCandidate>,
)

/** One member of a visually similar group, including tree-walk items outside the candidate set. */
data class SimilarMediaMember(
    val uriString: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val modifiedMillis: Long?,
)

/**
 * Visually similar group. The UI must never call these "identical": only the
 * SHA-256 exact-duplicate flow can establish byte identity.
 */
data class SimilarMediaGroupView(
    val members: List<SimilarMediaMember>,
    val maxDistance: Int,
    val meanDistance: Double,
)

/** One item returned by the system Photo Picker; no media permission is used. */
data class QuickCleanItem(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long?,
    val mimeType: String?,
)

data class StorageCareUiState(
    val treeUri: Uri? = null,
    val storage: StorageInfo? = null,
    val storageForecast: StorageForecast? = null,
    val candidates: List<StorageCandidate> = emptyList(),
    val selectedUris: Set<String> = emptySet(),
    val nomediaPresent: Boolean? = null,
    val isScanning: Boolean = false,
    val truncated: Boolean = false,
    val lastScanMillis: Long? = null,
    val error: String? = null,
    val folderAccessWarning: String? = null,
    val folderAccessLost: Boolean = false,
    /** True only when a matching persisted SAF grant exists; false for session-only picks. */
    val folderGrantPersisted: Boolean = false,
    val scanMode: StorageScanMode = StorageScanMode.FOLDER,
    val allFilesSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
    val allFilesGranted: Boolean = false,
    val pendingFullScan: Boolean = false,
    val scanFilesSeen: Int = 0,
    val scanFoldersSeen: Int = 0,
    val scanCurrentPath: String? = null,
    val largeFileMb: Int = 100,
    val oldFileDays: Int = 90,
    val zeroByteThresholdKb: Int = 0,
    val pendingTrashUris: List<String> = emptyList(),
    val pendingTrashOriginalUris: Set<String> = emptySet(),
    val pendingRestoreUris: List<String> = emptyList(),
    val recentlyTrashedUris: List<String> = emptyList(),
    val trashNotice: String? = null,
    val privacyFindings: List<StoragePrivacyFinding> = emptyList(),
    val isWorking: Boolean = false,
    val workLabel: String? = null,
    val workCompleted: Int = 0,
    val workTotal: Int = 0,
    val workChecked: Int? = null,
    val privacyCheckError: String? = null,
    val duplicateCheckStatus: String? = null,
    val privacyCheckStatus: String? = null,
    val reasonFilter: CandidateReason? = null,
    val activePreset: StoragePreset? = null,
    val filterNotice: String? = null,
    val protectedFolders: List<String> = emptyList(),
    val protectionNotice: String? = null,
    val savedFilterPresets: List<StorageFilterPreset> = emptyList(),
    val duplicateGroups: List<VerifiedDuplicateGroup> = emptyList(),
    val similarMediaGroups: List<SimilarMediaGroupView> = emptyList(),
    val similarMediaStatus: String? = null,
    val integrityResults: List<MediaIntegrityResult> = emptyList(),
    val integrityStatus: String? = null,
    /** Inaccessible items from the latest integrity pass, used by the scan-diff panel. */
    val scanInaccessibleCount: Int = 0,
    val scanInaccessibleNewCount: Int = 0,
    /** Null when the previous baseline cannot be compared honestly. */
    val scanInaccessibleResolvedCount: Int? = null,
    val scanIntegrityExaminedCount: Int = 0,
    val archiveDestination: Uri? = null,
    val archiveItems: List<StorageArchivePlanner.PlannedArchive> = emptyList(),
    val archiveStatus: String? = null,
    val archiveIsWorking: Boolean = false,
    val archiveJournal: List<StorageArchivePlanner.ArchiveJournalEntry> = emptyList(),
    val quickCleanItems: List<QuickCleanItem> = emptyList(),
    val quickCleanStatus: String? = null,
    val quickCleanPendingUris: List<String> = emptyList(),
    val quickCleanPendingPermanent: Boolean = false,
    val deletionResults: List<FileDeletionResult> = emptyList(),
    val deletionCancelled: Boolean = false,
    val dryRun: DeletionDryRun? = null,
    val isDryRunRunning: Boolean = false,
    val scanDiff: ScanDiff? = null,
    /** Bound on candidate rows the Compose list may build one by one. */
    val candidateRenderLimit: Int = StorageCandidateWindows.PAGE_SIZE,
)

/**
 * Folder-scoped Storage Access Framework is the default. All-files access is an explicit
 * opt-in used only for whole-volume scans; deletions always require review.
 */
@SuppressLint("StaticFieldLeak") // application context in an AndroidViewModel; not an Activity.
class StorageCareViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val storageRepository = StorageRepository(context)
    private val settingsRepository = SettingsRepository(context)
    private val storageScanner = StorageScanner(context)
    private val mediaTreeWalker = MediaTreeWalker(context)
    private val perceptualHashReader = PerceptualHashReader(context)
    private val mediaIntegrityProber = MediaIntegrityProber(context)
    private val archiveManager = StorageArchiveManager(context)
    private val archiveJournal = StorageArchiveJournal(context)

    private val _state = MutableStateFlow(
        StorageCareUiState(allFilesGranted = isAllFilesAccessGranted()),
    )
    val state: StateFlow<StorageCareUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var operationJob: Job? = null

    /** Incremented per scan so a cancelled scan cannot reset the state of its successor. */
    private var scanGeneration = 0

    /** Incremented per destructive/read operation so a cancelled job cannot clear a successor's UI state. */
    private var operationGeneration = 0

    /**
     * Exact selection that completed a read-only dry run. Permanent deletion is
     * only started while this still equals the current selection, so a cancelled
     * or stale dry run can never authorize a destructive batch.
     */
    private var deletionAuthorization: Set<String>? = null

    /**
     * Device preset applied before any candidates existed. It is applied to the
     * first completed scan so a cold start does not silently lose the selection.
     */
    private var pendingAppliedFilter: StorageFilter? = null
    private var pendingAppliedFilterName: String? = null

    /**
     * URIs handed to MediaStore in a just-accepted trash request, with the accepting
     * timestamp. Trash state can lag the confirmation result, so a negative reading is
     * not trusted for a short grace window. The window expires so a partial result is
     * never kept as "recently trashed" forever.
     */
    private var trashGrace: MutableMap<String, Long> = mutableMapOf()

    /** Original URI -> MediaStore URI for the request currently in the system dialog. */
    private var pendingTrashMediaByOriginal: Map<String, Uri> = emptyMap()

    /**
     * Tree picked in this session when the persistable grant could not be taken.
     * Access is valid for the process but cannot be verified through
     * persistedUriPermissions, so it is tracked explicitly instead of falsely
     * reporting the folder as revoked.
     */
    private var sessionOnlyTreeUri: Uri? = null

    /** Previous completed candidate list, kept only in memory for the scan diff. */
    private var previousScanCandidates: List<StorageCandidate>? = null
    private var previousScanMode: StorageScanMode? = null

    /**
     * Inaccessible item ids from the last media integrity pass. It is a baseline
     * only for the items that pass examined; the UI is told when a comparison
     * against an earlier set would be dishonest.
     */
    private var previousInaccessibleUris: Set<String> = emptySet()

    /** Discards a stale Photo Picker metadata query after a newer pick or clear. */
    private var quickCleanGeneration = 0

    init {
        viewModelScope.launch {
            settingsRepository.storageLargeFileMb.collect { value ->
                _state.value = _state.value.copy(largeFileMb = value)
            }
        }
        viewModelScope.launch {
            settingsRepository.storageOldFileDays.collect { value ->
                _state.value = _state.value.copy(oldFileDays = value)
            }
        }
        viewModelScope.launch {
            settingsRepository.storageZeroByteThresholdKb.collect { value ->
                _state.value = _state.value.copy(zeroByteThresholdKb = value)
            }
        }
        // Protected folders are persistent and authoritative: a new list immediately
        // removes protected rows from the current results and selection, and every
        // later scan filters against it.
        viewModelScope.launch {
            settingsRepository.storageProtectedFolders.collect { entries ->
                applyProtection(entries)
            }
        }
        // Keeps the unique periodic work in step with the persisted opt-in. The
        // worker itself cancels when the stored interval is Off.
        viewModelScope.launch {
            settingsRepository.storageScheduledScanInterval.collect { interval ->
                runCatching { StorageScanScheduler.sync(context, interval) }
            }
        }
        // Named presets are stored in DataStore so they survive process death and
        // appear in both Storage Care and Settings.
        viewModelScope.launch {
            settingsRepository.storageFilterPresets.collect { presets ->
                _state.value = _state.value.copy(savedFilterPresets = presets)
            }
        }
        // Archive history is owned by this feature so the shared settings store does
        // not need a schema change. It is an audit trail, not proof of a copy.
        viewModelScope.launch {
            archiveJournal.entries.collect { entries ->
                _state.value = _state.value.copy(
                    archiveJournal = entries.takeLast(20).reversed(),
                )
            }
        }
        // Settings stores a preset id; Storage Care is the consumer. The id is
        // cleared only after the filter is applied to state so a stale id cannot
        // re-apply on every later launch.
        viewModelScope.launch {
            combine(
                settingsRepository.appliedStorageFilter,
                settingsRepository.storageFilterPresets,
            ) { filter, presets -> filter to presets }
                .collect { (filter, presets) ->
                    if (filter == null) return@collect
                    applyDeviceFilter(filter, presetNameFor(filter, presets))
                    runCatching { settingsRepository.clearAppliedStorageFilterPreset() }
                }
        }
        viewModelScope.launch {
            settingsRepository.storageTrashUris.collect { stored ->
                val states = withContext(Dispatchers.IO) { queryTrashStates(stored) }
                val refresh = classifyRememberedTrash(stored, states, System.currentTimeMillis())
                refresh.confirmed.forEach { trashGrace.remove(it) }
                trashGrace.keys.retainAll(stored.toSet())
                if (refresh.keep.toSet() != stored.toSet()) {
                    settingsRepository.setStorageTrashUris(refresh.keep)
                }
                val notice = if (refresh.dropped > 0) {
                    "${refresh.dropped} remembered trash item(s) are no longer in the system trash " +
                        "(emptied, expired, or restored elsewhere) and were removed from the recent list."
                } else {
                    _state.value.trashNotice
                }
                _state.value = _state.value.copy(
                    recentlyTrashedUris = refresh.keep,
                    trashNotice = notice,
                )
            }
        }
        viewModelScope.launch {
            settingsRepository.storageTreeUri.collect { stored ->
                if (!stored.isNullOrBlank() && _state.value.treeUri?.toString() != stored) {
                    _state.value = _state.value.copy(treeUri = stored.toUri())
                    if (_state.value.scanMode == StorageScanMode.FOLDER) {
                        scan()
                    }
                }
                if (!stored.isNullOrBlank()) {
                    // A cold start must derive the grant state from the persisted
                    // permissions before the UI can claim the folder is still usable.
                    validateStoredTreeAccess()
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.pendingFullScan.collect { pending ->
                _state.value = _state.value.copy(
                    pendingFullScan = pending,
                    allFilesGranted = isAllFilesAccessGranted(),
                )
                if (pending && isAllFilesAccessGranted()) {
                    scanAllDevice()
                }
            }
        }
        viewModelScope.launch {
            val storage = withContext(Dispatchers.IO) { storageRepository.readStorageInfo() }
            val forecast = withContext(Dispatchers.IO) { recordFreeSpaceTrend() }
            _state.value = _state.value.copy(storage = storage, storageForecast = forecast)
        }
    }

    private fun applyProtection(entries: List<String>) {
        val current = _state.value
        val filtered = StorageExclusions.filterCandidates(current.candidates, entries)
        if (filtered.size != current.candidates.size) {
            val kept = filtered.map { it.uriString }.toSet()
            previousScanCandidates = previousScanCandidates?.let {
                StorageExclusions.filterCandidates(it, entries)
            }
            _state.value = current.copy(
                protectedFolders = entries,
                candidates = filtered,
                selectedUris = current.selectedUris.intersect(kept),
                scanDiff = null,
                // Media review results referred to rows that may now be hidden.
                similarMediaGroups = emptyList(),
                similarMediaStatus = null,
                integrityResults = emptyList(),
                integrityStatus = null,
                scanInaccessibleCount = 0,
                scanInaccessibleNewCount = 0,
                scanInaccessibleResolvedCount = null,
                scanIntegrityExaminedCount = 0,
            )
        } else {
            _state.value = current.copy(protectedFolders = entries)
        }
    }

    /** Adds a folder chosen through the system picker as a persistent exclusion. */
    fun addProtectedFolder(uri: Uri) {
        addProtectionValue(uri.toString())
    }

    /** Adds a typed absolute or relative path as a persistent exclusion. */
    fun addProtectedPath(path: String) {
        addProtectionValue(path)
    }

    private fun addProtectionValue(value: String) {
        val label = StorageExclusions.label(value)
        viewModelScope.launch {
            val added = settingsRepository.addStorageProtectedFolder(value)
            _state.value = _state.value.copy(
                protectionNotice = if (added) {
                    "Protected \"$label\". It is excluded from scan results, counts and deletion."
                } else {
                    "That folder could not be protected. It is blank, already listed, " +
                        "or the list is full (${StorageExclusions.LIMIT})."
                },
            )
        }
    }

    fun removeProtectedFolder(value: String) {
        val label = StorageExclusions.label(value)
        viewModelScope.launch {
            settingsRepository.removeStorageProtectedFolder(value)
            _state.value = _state.value.copy(
                protectionNotice = "Removed protection for \"$label\". It can appear in the next scan.",
            )
        }
    }

    fun dismissProtectionNotice() {
        _state.value = _state.value.copy(protectionNotice = null)
    }

    private suspend fun recordFreeSpaceTrend(): StorageForecast? {
        val space = storageRepository.readStorageInfo().internal?.availableBytes ?: return null
        val samples = settingsRepository.recordStorageSpaceSample(
            com.privatefix.app.data.models.StorageSpaceSample(System.currentTimeMillis(), space),
        )
        return forecastStorage(samples)
    }
    /**
     * Reads MediaStore.IS_TRASHED per item. A missing row is UNAVAILABLE, not
     * "not trashed": the system may have emptied it, or an expired entry may no
     * longer exist. A failed query stays UNKNOWN so no false success is shown.
     */
    private fun queryTrashStates(uris: List<String>): Map<String, StorageTrashPlanner.TrashState> {
        val result = linkedMapOf<String, StorageTrashPlanner.TrashState>()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            uris.forEach { result[it] = StorageTrashPlanner.TrashState.NOT_TRASHED }
            return result
        }
        uris.forEach { value ->
            val uri = runCatching { value.toUri() }.getOrNull()
            if (uri == null || uri.scheme != "content" || uri.authority != "media") {
                result[value] = StorageTrashPlanner.TrashState.NOT_TRASHED
                return@forEach
            }
            result[value] = try {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns.IS_TRASHED),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    when {
                        !cursor.moveToFirst() -> StorageTrashPlanner.TrashState.UNAVAILABLE
                        cursor.isNull(0) -> StorageTrashPlanner.TrashState.NOT_TRASHED
                        cursor.getInt(0) != 0 -> StorageTrashPlanner.TrashState.TRASHED
                        else -> StorageTrashPlanner.TrashState.NOT_TRASHED
                    }
                } ?: StorageTrashPlanner.TrashState.UNKNOWN
            } catch (_: Exception) {
                StorageTrashPlanner.TrashState.UNKNOWN
            }
        }
        return result
    }

    private data class TrashRefresh(
        val keep: List<String>,
        val confirmed: List<String>,
        val dropped: Int,
    )

    /**
     * Classifies the remembered trash list. Only a definitive negative reading drops
     * an entry, and only after the just-accepted grace window expires. Unverifiable
     * entries stay persisted so a later restore attempt can verify them again.
     */
    private fun classifyRememberedTrash(
        stored: List<String>,
        states: Map<String, StorageTrashPlanner.TrashState>,
        now: Long,
    ): TrashRefresh {
        val keep = mutableListOf<String>()
        val confirmed = mutableListOf<String>()
        var dropped = 0
        stored.forEach { value ->
            when (states[value]) {
                StorageTrashPlanner.TrashState.TRASHED -> {
                    keep += value
                    confirmed += value
                }
                StorageTrashPlanner.TrashState.UNKNOWN -> keep += value
                StorageTrashPlanner.TrashState.NOT_TRASHED,
                StorageTrashPlanner.TrashState.UNAVAILABLE,
                null -> {
                    val acceptedAt = trashGrace[value]
                    if (acceptedAt != null && now - acceptedAt < TRASH_GRACE_MS) {
                        keep += value
                    } else {
                        dropped++
                    }
                }
            }
        }
        return TrashRefresh(keep, confirmed, dropped)
    }

    fun onResumed() {
        viewModelScope.launch {
            val granted = isAllFilesAccessGranted()
            val pending = runCatching { settingsRepository.pendingFullScan.first() }
                .getOrDefault(false)
            _state.value = _state.value.copy(
                allFilesGranted = granted,
                pendingFullScan = pending,
            )
            validateStoredTreeAccess()
            refreshRememberedTrash()
            if (granted && pending) {
                scanAllDevice()
            }
        }
    }

    /**
     * Re-reads the remembered trash entries whenever the app returns to the
     * foreground. Android may have emptied the trash, restored an item elsewhere,
     * or applied a batch only partially while this process was stopped.
     */
    private suspend fun refreshRememberedTrash() {
        val stored = _state.value.recentlyTrashedUris
        if (stored.isEmpty()) return
        val states = withContext(Dispatchers.IO) { queryTrashStates(stored) }
        val refresh = classifyRememberedTrash(stored, states, System.currentTimeMillis())
        refresh.confirmed.forEach { trashGrace.remove(it) }
        trashGrace.keys.retainAll(stored.toSet())
        if (refresh.keep.toSet() != stored.toSet()) {
            runCatching { settingsRepository.setStorageTrashUris(refresh.keep) }
        }
        _state.value = _state.value.copy(
            recentlyTrashedUris = refresh.keep,
            trashNotice = if (refresh.dropped > 0) {
                "${refresh.dropped} remembered trash item(s) are no longer in the system trash " +
                    "(emptied, expired, or restored elsewhere) and were removed from the recent list."
            } else {
                _state.value.trashNotice
            },
        )
    }

    fun requestFullScan(onNeedsPermission: () -> Unit = {}) {
        _state.value = _state.value.copy(
            pendingFullScan = true,
            error = null,
        )
        viewModelScope.launch {
            runCatching { settingsRepository.setPendingFullScan(true) }
            if (isAllFilesAccessGranted()) {
                scanAllDevice()
            } else {
                onNeedsPermission()
            }
        }
    }

    fun setTree(uri: Uri) {
        val previous = _state.value.treeUri
        val granted = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }.isSuccess
        // Do not trust the call alone: only a matching entry in
        // persistedUriPermissions survives process death.
        val persisted = granted && hasPersistedGrant(uri)
        if (persisted && previous != null && !sameTree(previous, uri)) {
            // Replacing the folder must not leave an orphan grant behind.
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    previous,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        viewModelScope.launch {
            settingsRepository.setStorageTreeUri(uri.toString())
            previousScanCandidates = null
            previousScanMode = null
            deletionAuthorization = null
            sessionOnlyTreeUri = if (persisted) null else uri
            _state.value = _state.value.copy(
                treeUri = uri,
                scanMode = StorageScanMode.FOLDER,
                candidates = emptyList(),
                selectedUris = emptySet(),
                nomediaPresent = null,
                error = null,
                scanDiff = null,
                dryRun = null,
                folderAccessLost = false,
                folderGrantPersisted = persisted,
                folderAccessWarning = if (persisted) {
                    null
                } else {
                    sessionOnlyWarningText()
                },
            )
            scan()
        }
    }

    fun scan() {
        if (scanJob?.isActive == true) return
        val treeUri = _state.value.treeUri ?: return
        val grant = treeGrant(treeUri)
        validateStoredTreeAccess()
        if (!grant.read) {
            _state.value = _state.value.copy(
                isScanning = false,
                scanCurrentPath = null,
                folderAccessLost = true,
                folderAccessWarning = folderAccessWarningText(grant),
                error = "The selected folder is no longer accessible because its grant was revoked. " +
                    "Reselect the folder; the saved folder was kept.",
            )
            return
        }
        val generation = ++scanGeneration
        scanJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isScanning = true,
                error = null,
                scanMode = StorageScanMode.FOLDER,
                scanFilesSeen = 0,
                scanFoldersSeen = 0,
                scanDiff = null,
                duplicateGroups = emptyList(),
                duplicateCheckStatus = null,
            )
            try {
                val result = withContext(Dispatchers.IO) {
                    scanTree(treeUri) { path, folders, files ->
                        if (scanGeneration == generation) {
                            _state.value = _state.value.copy(
                                scanCurrentPath = path,
                                scanFoldersSeen = folders,
                                scanFilesSeen = files,
                            )
                        }
                    }
                }
                publishScan(result, clearPending = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (scanGeneration == generation) {
                    scanJob = null
                    if (_state.value.isScanning) {
                        _state.value = _state.value.copy(
                            isScanning = false,
                            scanCurrentPath = null,
                        )
                    }
                }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _state.value = _state.value.copy(
            scanCurrentPath = null,
            isScanning = false,
            error = "Scan cancelled. No additional files will be changed.",
        )
    }

    fun cancelStorageOperation() {
        operationJob?.cancel()
    }

    fun setLargeFileMb(value: Int) {
        viewModelScope.launch { settingsRepository.setStorageLargeFileMb(value) }
    }

    fun setOldFileDays(value: Int) {
        viewModelScope.launch { settingsRepository.setStorageOldFileDays(value) }
    }
    fun setStorageZeroByteThresholdKb(value: Int) {
        viewModelScope.launch { settingsRepository.setStorageZeroByteThresholdKb(value) }
    }

    fun scanAllDevice() {
        if (!isAllFilesAccessGranted()) {
            _state.value = _state.value.copy(
                error = "All-files access is not granted. Android requires you to enable it on the system settings screen.",
            )
            return
        }
        if (scanJob?.isActive == true) {
            if (_state.value.scanMode == StorageScanMode.ALL_DEVICE) return
            scanJob?.cancel()
        }
        val generation = ++scanGeneration
        scanJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isScanning = true,
                error = null,
                scanMode = StorageScanMode.ALL_DEVICE,
                selectedUris = emptySet(),
                pendingFullScan = false,
                scanDiff = null,
                dryRun = null,
                duplicateGroups = emptyList(),
                duplicateCheckStatus = null,
            )
            deletionAuthorization = null
            settingsRepository.setPendingFullScan(false)
            _state.value = _state.value.copy(scanFilesSeen = 0, scanFoldersSeen = 0)
            try {
                val result = withContext(Dispatchers.IO) {
                    scanDeviceTree { path, folders, files ->
                        if (scanGeneration == generation) {
                            _state.value = _state.value.copy(
                                scanCurrentPath = path,
                                scanFoldersSeen = folders,
                                scanFilesSeen = files,
                            )
                        }
                    }
                }
                publishScan(result, clearPending = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (scanGeneration == generation) {
                    scanJob = null
                    if (_state.value.isScanning) {
                        _state.value = _state.value.copy(
                            isScanning = false,
                            scanCurrentPath = null,
                        )
                    }
                }
            }
        }
    }

    fun scanExternalStorage() {
        if (!isAllFilesAccessGranted()) {
            _state.value = _state.value.copy(
                error = "All-files access is required to scan a removable external volume.",
            )
            return
        }
        val roots = externalRoots()
        if (roots.isEmpty()) {
            _state.value = _state.value.copy(error = "No removable external storage detected.")
            return
        }
        if (scanJob?.isActive == true) {
            if (_state.value.scanMode == StorageScanMode.EXTERNAL) return
            scanJob?.cancel()
        }
        val generation = ++scanGeneration
        scanJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isScanning = true,
                error = null,
                scanMode = StorageScanMode.EXTERNAL,
                selectedUris = emptySet(),
                pendingFullScan = false,
                scanDiff = null,
                dryRun = null,
                duplicateGroups = emptyList(),
                duplicateCheckStatus = null,
            )
            deletionAuthorization = null
            settingsRepository.setPendingFullScan(false)
            _state.value = _state.value.copy(scanFilesSeen = 0, scanFoldersSeen = 0)
            try {
                val result = withContext(Dispatchers.IO) {
                    scanRoots(roots, "External storage") { path, folders, files ->
                        if (scanGeneration == generation) {
                            _state.value = _state.value.copy(
                                scanCurrentPath = path,
                                scanFoldersSeen = folders,
                                scanFilesSeen = files,
                            )
                        }
                    }
                }
                publishScan(result, clearPending = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (scanGeneration == generation) {
                    scanJob = null
                    if (_state.value.isScanning) {
                        _state.value = _state.value.copy(
                            isScanning = false,
                            scanCurrentPath = null,
                        )
                    }
                }
            }
        }
    }

    /**
     * Publishes one completed scan, computing the diff against the previous
     * in-memory candidate set. A scan that ended with an error does not overwrite
     * the previous snapshot, so the diff never compares against a failed scan.
     */
    private suspend fun publishScan(result: ScanResult, clearPending: Boolean) {
        val previous = previousScanCandidates
        val currentMode = _state.value.scanMode
        val failed = result.error != null
        val exclusions = _state.value.protectedFolders
        // Protection is applied once more on publish so a folder protected while the
        // walk was running cannot slip into results, counts or presets.
        val visibleCandidates = if (failed) {
            result.candidates
        } else {
            StorageExclusions.filterCandidates(result.candidates, exclusions)
        }
        val diff = if (!failed && previous != null && previousScanMode == currentMode) {
            ScanDiff.between(previous, visibleCandidates)
        } else {
            null
        }
        if (!failed) {
            previousScanCandidates = visibleCandidates
            previousScanMode = currentMode
            deletionAuthorization = null
        }
        val forecast = withContext(Dispatchers.IO) { recordFreeSpaceTrend() }
        val existing = _state.value
        _state.value = existing.copy(
            storageForecast = forecast,
            storage = if (failed) existing.storage else result.storage,
            candidates = if (failed) existing.candidates else visibleCandidates,
            nomediaPresent = if (failed) existing.nomediaPresent else result.nomediaPresent,
            isScanning = false,
            scanCurrentPath = null,
            truncated = if (failed) existing.truncated else result.truncated,
            lastScanMillis = if (failed) existing.lastScanMillis else System.currentTimeMillis(),
            error = result.error,
            scanDiff = diff,
            duplicateGroups = if (failed) existing.duplicateGroups else emptyList(),
            duplicateCheckStatus = if (failed) existing.duplicateCheckStatus else null,
            // A new candidate set invalidates media review results that referred to
            // the previous set. The user can rerun either bounded check.
            similarMediaGroups = if (failed) existing.similarMediaGroups else emptyList(),
            similarMediaStatus = if (failed) existing.similarMediaStatus else null,
            integrityResults = if (failed) existing.integrityResults else emptyList(),
            integrityStatus = if (failed) existing.integrityStatus else null,
            scanInaccessibleCount = if (failed) existing.scanInaccessibleCount else 0,
            scanInaccessibleNewCount = if (failed) existing.scanInaccessibleNewCount else 0,
            scanInaccessibleResolvedCount = if (failed) existing.scanInaccessibleResolvedCount else null,
            scanIntegrityExaminedCount = if (failed) existing.scanIntegrityExaminedCount else 0,
            dryRun = if (failed) existing.dryRun else null,
            pendingFullScan = if (clearPending) false else existing.pendingFullScan,
            candidateRenderLimit = StorageCandidateWindows.initialLimit(),
        )
        if (!failed) {
            // A manual scan counts as the current review window, so the scheduled
            // scan does not post a duplicate prompt right after it.
            withContext(Dispatchers.IO) {
                runCatching {
                    settingsRepository.setLastStorageScanMillis(
                        _state.value.lastScanMillis ?: System.currentTimeMillis(),
                    )
                }
            }
        }
        if (failed && existing.treeUri != null) {
            validateStoredTreeAccess()
        }
        if (!failed) {
            val pendingFilter = pendingAppliedFilter
            if (pendingFilter != null) {
                pendingAppliedFilter = null
                val name = pendingAppliedFilterName
                pendingAppliedFilterName = null
                val selected = pendingFilter.select(result.candidates)
                val label = name?.let { "\"$it\"" } ?: "the saved device preset"
                _state.value = _state.value.copy(
                    selectedUris = selected,
                    filterNotice = "Applied device preset $label after the scan: " +
                        "${selected.size} candidate(s) selected for review.",
                )
            }
        }
    }

    fun toggleSelection(uriString: String) {
        val selected = _state.value.selectedUris.toMutableSet()
        if (!selected.add(uriString)) selected.remove(uriString)
        deletionAuthorization = null
        _state.value = _state.value.copy(
            selectedUris = selected,
            dryRun = null,
            trashNotice = null,
        )
    }

    fun selectAll() {
        deletionAuthorization = null
        _state.value = _state.value.copy(
            selectedUris = _state.value.candidates.map { it.uriString }.toSet(),
            dryRun = null,
            trashNotice = null,
        )
    }

    fun clearSelection() {
        deletionAuthorization = null
        _state.value = _state.value.copy(
            selectedUris = emptySet(),
            dryRun = null,
            trashNotice = null,
        )
    }

    fun replaceSelection(uris: Collection<String>) {
        deletionAuthorization = null
        _state.value = _state.value.copy(
            selectedUris = uris.toSet(),
            dryRun = null,
            trashNotice = null,
        )
    }

    fun setSelection(uris: Collection<String>, selected: Boolean) {
        val next = _state.value.selectedUris.toMutableSet()
        if (selected) next.addAll(uris) else next.removeAll(uris.toSet())
        deletionAuthorization = null
        _state.value = _state.value.copy(
            selectedUris = next,
            dryRun = null,
            trashNotice = null,
        )
    }

    fun setReasonFilter(reason: CandidateReason?) {
        pendingAppliedFilter = null
        pendingAppliedFilterName = null
        _state.value = _state.value.copy(
            reasonFilter = reason,
            filterNotice = null,
            candidateRenderLimit = StorageCandidateWindows.initialLimit(),
        )
    }

    /** Adds one bounded page of candidate rows after an explicit user request. */
    fun showMoreCandidates() {
        val state = _state.value
        val window = StorageCandidateWindows.window(
            candidates = state.candidates,
            reason = state.reasonFilter,
            limit = state.candidateRenderLimit,
        )
        if (!window.hasMore) return
        _state.value = state.copy(
            candidateRenderLimit = StorageCandidateWindows.nextLimit(
                current = state.candidateRenderLimit,
                visibleTotal = window.visibleTotal,
            ),
        )
    }

    /** Turning a review preset into a selection; the user still approves deletion. */
    fun applyPreset(preset: StoragePreset) {
        pendingAppliedFilter = null
        pendingAppliedFilterName = null
        deletionAuthorization = null
        _state.value = _state.value.copy(
            activePreset = preset,
            selectedUris = StoragePresets.select(_state.value.candidates, preset),
            filterNotice = null,
            dryRun = null,
            trashNotice = null,
        )
    }

    fun saveFilterPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val filter = StorageFilter(
            reason = _state.value.reasonFilter,
            preset = _state.value.activePreset,
        )
        if (filter.reason == null && filter.preset == null) return
        viewModelScope.launch {
            val saved = settingsRepository.saveStorageFilterPreset(
                name = trimmed,
                reason = filter.reason,
                preset = filter.preset,
            )
            if (!saved) {
                _state.value = _state.value.copy(
                    filterNotice = "Preset \"${trimmed.take(40)}\" could not be saved. " +
                        "The preset list is limited to ${STORAGE_FILTER_PRESET_LIMIT}.",
                )
            } else {
                _state.value = _state.value.copy(
                    filterNotice = "Preset \"${trimmed.take(40)}\" saved on this device.",
                )
            }
        }
    }

    fun applyFilterPreset(id: String) {
        val saved = _state.value.savedFilterPresets.firstOrNull { it.id == id } ?: return
        pendingAppliedFilter = null
        pendingAppliedFilterName = null
        deletionAuthorization = null
        val filter = saved.toFilter()
        _state.value = _state.value.copy(
            reasonFilter = filter.reason,
            activePreset = filter.preset,
            selectedUris = filter.select(_state.value.candidates),
            filterNotice = null,
            dryRun = null,
            trashNotice = null,
        )
    }

    private fun presetNameFor(filter: StorageFilter, presets: List<StorageFilterPreset>): String? =
        presets.firstOrNull { it.toFilter() == filter }?.name

    /**
     * Applies a preset chosen in Settings. The filter state is shown immediately;
     * candidate selection waits for a completed scan when none exists yet, so a
     * cold start cannot select against an empty candidate list.
     */
    private fun applyDeviceFilter(filter: StorageFilter, name: String?) {
        deletionAuthorization = null
        val label = name?.let { "\"$it\"" } ?: "a saved device preset"
        val candidates = _state.value.candidates
        if (candidates.isEmpty()) {
            pendingAppliedFilter = filter
            pendingAppliedFilterName = name
            _state.value = _state.value.copy(
                reasonFilter = filter.reason,
                activePreset = filter.preset,
                filterNotice = "Device preset $label is active. " +
                    "Its candidates are selected after the next completed scan.",
                dryRun = null,
                trashNotice = null,
                candidateRenderLimit = StorageCandidateWindows.initialLimit(),
            )
            return
        }
        val selected = filter.select(candidates)
        // A scan already running may add candidates; re-apply once it lands.
        pendingAppliedFilter = filter.takeIf { _state.value.isScanning }
        pendingAppliedFilterName = name.takeIf { _state.value.isScanning }
        _state.value = _state.value.copy(
            reasonFilter = filter.reason,
            activePreset = filter.preset,
            selectedUris = selected,
            filterNotice = "Device preset $label is active: " +
                "${selected.size} candidate(s) selected for review.",
            dryRun = null,
            trashNotice = null,
            candidateRenderLimit = StorageCandidateWindows.initialLimit(),
        )
    }

    fun removeFilterPreset(id: String) {
        viewModelScope.launch {
            settingsRepository.deleteStorageFilterPreset(id)
            _state.value = _state.value.copy(filterNotice = null)
        }
    }

    fun clearDryRun() {
        deletionAuthorization = null
        _state.value = _state.value.copy(dryRun = null, error = null)
    }

    fun deleteSelected(onFinished: (deleted: Int, failed: Int) -> Unit) {
        val selectedUris = _state.value.selectedUris
        val authorization = deletionAuthorization
        if (authorization == null || authorization != selectedUris) {
            _state.value = _state.value.copy(
                error = "Run the read-only dry run again for this exact selection; " +
                    "the previous pre-check no longer authorizes deletion.",
            )
            return
        }
        val targets = _state.value.candidates
            .filter { it.uriString in selectedUris }
        launchDeletion(targets, onFinished)
    }

    /**
     * Retries only the files that failed in the last batch. Metadata comes from the
     * stored results because a rescan may already have removed them from the list.
     */
    fun retryFailedDeletions(onFinished: (deleted: Int, failed: Int) -> Unit) {
        val targets = _state.value.deletionResults
            .filterNot { it.succeeded }
            .map { result ->
                StorageCandidate(
                    uriString = result.uriString,
                    name = result.name,
                    relativePath = result.relativePath,
                    sizeBytes = result.sizeBytes,
                    modifiedMillis = 0L,
                    reasons = emptyList(),
                )
            }
        launchDeletion(targets, onFinished)
    }

    /**
     * Read-only pre-flight used by the review dialog. It probes write access and
     * estimates reclaimable bytes; it never deletes, moves or truncates anything.
     */
    fun runDeletionDryRun() {
        if (operationJob?.isActive == true) {
            _state.value = _state.value.copy(
                error = "Another storage operation is already running. Wait for it to finish before the dry run.",
            )
            return
        }
        if (_state.value.isScanning) {
            _state.value = _state.value.copy(
                error = "A scan is running. Wait for it to finish before the read-only dry run.",
            )
            return
        }
        val selectedUris = _state.value.selectedUris
        val selectedCandidates = _state.value.candidates
        val selected = selectedCandidates.filter { it.uriString in selectedUris }
        if (selected.isEmpty()) {
            deletionAuthorization = null
            _state.value = _state.value.copy(
                dryRun = null,
                error = "No files are selected for a dry run.",
            )
            return
        }
        val protectedSelected = selected.filter {
            StorageExclusions.isProtected(it.uriString, it.relativePath, _state.value.protectedFolders)
        }
        if (protectedSelected.isNotEmpty()) {
            deletionAuthorization = null
            _state.value = _state.value.copy(
                dryRun = null,
                error = "${protectedSelected.size} selected item(s) are inside a protected folder. " +
                    "Remove the protection in Protected folders first; nothing was checked or changed.",
            )
            return
        }
        deletionAuthorization = null
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isWorking = true,
                isDryRunRunning = true,
                workLabel = "Checking deletion preconditions (read-only)",
                workCompleted = 0,
                workTotal = selected.size,
                workChecked = null,
                dryRun = null,
                error = null,
            )
            try {
                val job = currentCoroutineContext()[Job]
                val plan = withContext(Dispatchers.IO) {
                    deletionDryRun(
                        candidates = selectedCandidates,
                        selectedUris = selectedUris,
                        trashSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                        onProgress = { done, total ->
                            job?.ensureActive()
                            if (operationGeneration == generation) {
                                _state.value = _state.value.copy(
                                    workCompleted = done,
                                    workTotal = total,
                                )
                            }
                        },
                        probe = { candidate ->
                            job?.ensureActive()
                            probeDeletion(candidate)
                        },
                    )
                }
                currentCoroutineContext().ensureActive()
                if (_state.value.selectedUris != selectedUris) {
                    _state.value = _state.value.copy(
                        dryRun = null,
                        error = "The selection changed during the dry run, so its result was discarded. " +
                            "Run the dry run again for the current selection. No file was changed.",
                    )
                } else {
                    // Only a completed dry run for this exact selection may authorize deletion.
                    deletionAuthorization = selectedUris
                    _state.value = _state.value.copy(dryRun = plan, error = null)
                }
            } catch (cancelled: CancellationException) {
                deletionAuthorization = null
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        dryRun = null,
                        error = "Dry run cancelled. No file was changed.",
                    )
                }
                throw cancelled
            } catch (failure: Exception) {
                deletionAuthorization = null
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        dryRun = null,
                        error = "Dry run failed: ${failure.message ?: "unexpected error"}. No file was changed.",
                    )
                }
            } finally {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        isWorking = false,
                        isDryRunRunning = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                    )
                }
            }
        }
    }

    /** Exports the exact pre-deletion manifest through a user-chosen SAF document. */
    fun exportManifest(uri: Uri, onFinished: (message: String?) -> Unit) {
        val manifest = DeletionManifest.from(_state.value.candidates, _state.value.selectedUris)
        if (manifest.count == 0) {
            onFinished("No files are selected; there is nothing to export.")
            return
        }
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: return@runCatching "The chosen destination could not be opened; nothing was written."
                    output.use { stream ->
                        stream.write(manifest.toText().toByteArray(Charsets.UTF_8))
                    }
                    null
                }.getOrElse { failure ->
                    "Manifest export failed: ${failure.message ?: "unexpected error"}."
                }
            }
            onFinished(message)
        }
    }

    private fun launchDeletion(
        targets: List<StorageCandidate>,
        onFinished: (deleted: Int, failed: Int) -> Unit,
    ) {
        if (targets.isEmpty()) {
            _state.value = _state.value.copy(error = "No files are selected for deletion.")
            return
        }
        if (operationJob?.isActive == true) {
            _state.value = _state.value.copy(
                error = "Another storage operation is already running; no deletion was started.",
            )
            return
        }
        if (_state.value.isScanning) {
            _state.value = _state.value.copy(
                error = "A scan is running; no deletion was started. Wait for the scan to finish.",
            )
            return
        }
        val protectedTargets = targets.filter { target ->
            StorageExclusions.isProtected(
                target.uriString,
                target.relativePath,
                _state.value.protectedFolders,
            )
        }
        if (protectedTargets.isNotEmpty()) {
            _state.value = _state.value.copy(
                error = "${protectedTargets.size} selected item(s) are inside a protected folder and were " +
                    "not deleted. Remove the protection in Protected folders first if you intend to include them.",
            )
            return
        }
        if (_state.value.scanMode == StorageScanMode.FOLDER) {
            val treeUri = _state.value.treeUri
            if (treeUri != null) {
                val grant = treeGrant(treeUri)
                if (!grant.write) {
                    validateStoredTreeAccess()
                    _state.value = _state.value.copy(
                        error = "Folder write access was revoked, so no file was deleted. " +
                            "Reselect the folder to restore access, then review and retry.",
                    )
                    return
                }
            }
        }
        val uniqueTargets = targets.distinctBy { it.uriString }
        deletionAuthorization = null
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            val results = mutableListOf<FileDeletionResult>()
            var cancelled = false
            var attemptedCount = 0
            var revokedAccessSeen = false
            _state.value = _state.value.copy(
                isWorking = true,
                workLabel = "Deleting ${uniqueTargets.size} file(s)",
                workCompleted = 0,
                workTotal = uniqueTargets.size,
                workChecked = null,
                deletionResults = emptyList(),
                deletionCancelled = false,
                dryRun = null,
                error = null,
            )
            try {
                uniqueTargets.forEachIndexed { index, candidate ->
                    currentCoroutineContext().ensureActive()
                    // This file has started: from here on it must receive exactly one outcome.
                    attemptedCount = index + 1
                    // Once a delete starts it must finish and be recorded, otherwise a
                    // cancelled job could report "untouched" for a file it just removed.
                    val result = try {
                        withContext(Dispatchers.IO + NonCancellable) {
                            deleteCandidateWithReason(candidate)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        FileDeletionResult(
                            uriString = candidate.uriString,
                            name = candidate.name,
                            relativePath = candidate.relativePath,
                            sizeBytes = candidate.sizeBytes,
                            succeeded = false,
                            reasonCode = DeletionFailureReason.UNKNOWN,
                            detail = "Deletion failed unexpectedly: ${failure.message ?: failure.javaClass.simpleName}. " +
                                "The file may or may not still exist; it was not reported as deleted.",
                        )
                    } catch (fatal: Throwable) {
                        // Even a fatal failure must leave exactly one outcome for this
                        // started file before the batch aborts.
                        results += FileDeletionResult(
                            uriString = candidate.uriString,
                            name = candidate.name,
                            relativePath = candidate.relativePath,
                            sizeBytes = candidate.sizeBytes,
                            succeeded = false,
                            reasonCode = DeletionFailureReason.UNKNOWN,
                            detail = "Deletion aborted unexpectedly: ${fatal.message ?: fatal.javaClass.simpleName}. " +
                                "The file may or may not still exist; it was not reported as deleted.",
                        )
                        if (operationGeneration == generation) {
                            _state.value = _state.value.copy(
                                workCompleted = index + 1,
                                deletionResults = results.toList(),
                            )
                        }
                        throw fatal
                    }
                    results += result
                    if (result.reasonCode == DeletionFailureReason.ACCESS_REVOKED) revokedAccessSeen = true
                    if (operationGeneration == generation) {
                        _state.value = _state.value.copy(
                            workCompleted = index + 1,
                            deletionResults = results.toList(),
                        )
                    }
                }
            } catch (cancelledError: CancellationException) {
                cancelled = true
                // A delete that was already in flight under NonCancellable normally returns
                // its own result before cancellation is observed. If it did not, report the
                // in-flight file as indeterminate instead of pretending it was untouched.
                if (attemptedCount > results.size) {
                    val inFlight = uniqueTargets[results.size]
                    results += FileDeletionResult(
                        uriString = inFlight.uriString,
                        name = inFlight.name,
                        relativePath = inFlight.relativePath,
                        sizeBytes = inFlight.sizeBytes,
                        succeeded = false,
                        reasonCode = DeletionFailureReason.UNKNOWN,
                        detail = "The batch was cancelled while this file's delete request was in flight. " +
                            "The provider may or may not have completed it; verify this file before retrying.",
                    )
                }
                uniqueTargets.drop(attemptedCount).forEach { candidate ->
                    results += FileDeletionResult(
                        uriString = candidate.uriString,
                        name = candidate.name,
                        relativePath = candidate.relativePath,
                        sizeBytes = candidate.sizeBytes,
                        succeeded = false,
                        reasonCode = DeletionFailureReason.CANCELLED,
                        detail = "The batch was cancelled before this file was attempted; it was left untouched.",
                    )
                }
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        deletionResults = results.toList(),
                        deletionCancelled = true,
                    )
                }
                throw cancelledError
            } finally {
                val succeededUris = results.filter { it.succeeded }.map { it.uriString }.toSet()
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        isWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        selectedUris = _state.value.selectedUris - succeededUris,
                        deletionCancelled = cancelled,
                    )
                } else if (succeededUris.isNotEmpty()) {
                    // A newer operation owns the working indicators; still reflect
                    // that these files are gone in the selection.
                    _state.value = _state.value.copy(
                        selectedUris = _state.value.selectedUris - succeededUris,
                    )
                }
                if (revokedAccessSeen) validateStoredTreeAccess()
                onFinished(
                    results.count { it.succeeded },
                    results.count { !it.succeeded },
                )
                if (succeededUris.isNotEmpty()) rescanCurrentMode()
            }
        }
    }

    fun createNomedia(onFinished: (Boolean) -> Unit) {
        val treeUri = _state.value.treeUri
        if (treeUri == null || _state.value.scanMode != StorageScanMode.FOLDER) {
            onFinished(false)
            return
        }
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                runCatching {
                    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@runCatching false
                    if (root.findFile(".nomedia") != null) return@runCatching true
                    val file = root.createFile("application/octet-stream", ".nomedia")
                        ?: DocumentsContract.createDocument(
                            context.contentResolver,
                            root.uri,
                            "application/octet-stream",
                            ".nomedia",
                        )?.let { DocumentFile.fromSingleUri(context, it) }
                    file != null
                }.getOrDefault(false)
            }
            onFinished(created)
            scan()
        }
    }

    fun removeNomedia(onFinished: (Boolean) -> Unit) {
        val treeUri = _state.value.treeUri
        if (treeUri == null || _state.value.scanMode != StorageScanMode.FOLDER) {
            onFinished(false)
            return
        }
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                runCatching {
                    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@runCatching false
                    val file = root.findFile(".nomedia") ?: return@runCatching false
                    DocumentsContract.deleteDocument(context.contentResolver, file.uri)
                }.getOrDefault(false)
            }
            onFinished(removed)
            scan()
        }
    }

    private fun deleteCandidateWithReason(candidate: StorageCandidate): FileDeletionResult {
        val uriString = candidate.uriString

        fun success() = FileDeletionResult(
            uriString = uriString,
            name = candidate.name,
            relativePath = candidate.relativePath,
            sizeBytes = candidate.sizeBytes,
            succeeded = true,
        )

        fun failure(reason: DeletionFailureReason, detail: String?) = FileDeletionResult(
            uriString = uriString,
            name = candidate.name,
            relativePath = candidate.relativePath,
            sizeBytes = candidate.sizeBytes,
            succeeded = false,
            reasonCode = reason,
            detail = detail,
        )

        if (uriString.startsWith("content://")) {
            val uri = runCatching { uriString.toUri() }.getOrNull()
                ?: return failure(
                    DeletionFailureReason.INVALID_URI,
                    "The stored URI could not be parsed; the file was not touched.",
                )
            val resolver = context.contentResolver
            val isDocument = runCatching { DocumentsContract.isDocumentUri(context, uri) }
                .getOrDefault(false)
            return try {
                // MediaStore and other non-document providers are deleted through the
                // resolver; DocumentsContract only accepts document URIs.
                val deleted = if (isDocument) {
                    DocumentsContract.deleteDocument(resolver, uri)
                } else {
                    resolver.delete(uri, null, null) > 0
                }
                if (deleted) {
                    success()
                } else {
                    failure(
                        DeletionFailureReason.PROVIDER_REJECTED,
                        if (isDocument) {
                            "The document provider returned false; the file was left in place."
                        } else {
                            "The provider deleted no rows for this URI; the file was left in place."
                        },
                    )
                }
            } catch (security: SecurityException) {
                failure(
                    contentPermissionReason(uri),
                    security.message ?: "The provider denied access; the file was not deleted.",
                )
            } catch (notFound: FileNotFoundException) {
                failure(
                    revokedTreeReason(uri) ?: DeletionFailureReason.NOT_FOUND,
                    notFound.message ?: "The provider reported the document as missing.",
                )
            } catch (unsupported: UnsupportedOperationException) {
                failure(
                    DeletionFailureReason.PROVIDER_REJECTED,
                    unsupported.message ?: "The provider does not support document deletion.",
                )
            } catch (illegal: IllegalArgumentException) {
                failure(
                    DeletionFailureReason.INVALID_URI,
                    illegal.message ?: "The provider rejected the document URI.",
                )
            } catch (io: IOException) {
                failure(
                    DeletionFailureReason.UNKNOWN,
                    io.message ?: "The provider failed while deleting the document.",
                )
            } catch (unexpected: RuntimeException) {
                failure(
                    DeletionFailureReason.PROVIDER_REJECTED,
                    unexpected.message ?: "The provider failed unexpectedly while deleting the document.",
                )
            }
        }

        val file = try {
            File(uriString).canonicalFile
        } catch (security: SecurityException) {
            return failure(
                DeletionFailureReason.PERMISSION_DENIED,
                security.message ?: "SecurityException while resolving the stored path.",
            )
        } catch (invalid: IOException) {
            return failure(
                DeletionFailureReason.INVALID_URI,
                invalid.message ?: "The stored path could not be resolved; the file was not touched.",
            )
        } catch (invalid: IllegalArgumentException) {
            return failure(
                DeletionFailureReason.INVALID_URI,
                invalid.message ?: "The stored path is not a valid file reference; the file was not touched.",
            )
        }
        val exists = try {
            file.exists()
        } catch (security: SecurityException) {
            return failure(
                DeletionFailureReason.PERMISSION_DENIED,
                security.message ?: "SecurityException while checking the file.",
            )
        }
        if (!exists) {
            return failure(
                DeletionFailureReason.NOT_FOUND,
                "The canonical path no longer exists.",
            )
        }
        if (!isInsideSharedStorage(file)) {
            return failure(
                DeletionFailureReason.OUTSIDE_SCOPE,
                "The resolved path is outside the shared-storage roots this app may modify.",
            )
        }
        val isFile = try {
            file.isFile
        } catch (security: SecurityException) {
            return failure(
                DeletionFailureReason.PERMISSION_DENIED,
                security.message ?: "SecurityException while inspecting the file.",
            )
        }
        if (!isFile) {
            return failure(
                DeletionFailureReason.UNKNOWN,
                "Only regular files are deleted; directories are never removed.",
            )
        }
        val parent = file.parentFile
        val parentWritable = try {
            parent != null && parent.canWrite()
        } catch (security: SecurityException) {
            return failure(
                DeletionFailureReason.PERMISSION_DENIED,
                security.message ?: "SecurityException while checking the parent folder.",
            )
        }
        if (!parentWritable) {
            return failure(
                DeletionFailureReason.READ_ONLY,
                "The parent folder is not writable by this app.",
            )
        }
        return try {
            if (file.delete()) {
                success()
            } else {
                failure(
                    DeletionFailureReason.UNKNOWN,
                    "File.delete() returned false; the filesystem refused the request.",
                )
            }
        } catch (security: SecurityException) {
            failure(
                DeletionFailureReason.PERMISSION_DENIED,
                security.message ?: "SecurityException while deleting the file.",
            )
        }
    }

    /**
     * A SecurityException on a document under the stored tree usually means the
     * persisted grant was revoked, which needs reselection rather than a retry.
     */
    private fun contentPermissionReason(uri: Uri): DeletionFailureReason =
        revokedTreeReason(uri) ?: DeletionFailureReason.PERMISSION_DENIED

    private fun revokedTreeReason(uri: Uri): DeletionFailureReason? {
        val treeUri = _state.value.treeUri ?: return null
        if (!isWithinStoredTree(treeUri, uri)) return null
        return if (treeGrant(treeUri).write) null else DeletionFailureReason.ACCESS_REVOKED
    }

    private fun isWithinStoredTree(treeUri: Uri, documentUri: Uri): Boolean {
        if (treeUri.authority != documentUri.authority) return false
        val treeDocumentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
            .getOrNull() ?: return false
        val documentId = runCatching { DocumentsContract.getDocumentId(documentUri) }
            .getOrNull() ?: return false
        return documentId == treeDocumentId || documentId.startsWith("$treeDocumentId/")
    }

    /** Read-only probe for the dry run; never opens a file for writing. */
    private fun probeDeletion(candidate: StorageCandidate): DeletionFailureReason? {
        val value = candidate.uriString
        if (value.startsWith("content://")) {
            if (value.startsWith("content://media/")) return null
            val uri = runCatching { value.toUri() }.getOrNull()
                ?: return DeletionFailureReason.INVALID_URI
            val treeUri = _state.value.treeUri
            if (treeUri != null && isWithinStoredTree(treeUri, uri) && !treeGrant(treeUri).write) {
                return DeletionFailureReason.ACCESS_REVOKED
            }
            val document = try {
                DocumentFile.fromSingleUri(context, uri)
            } catch (security: SecurityException) {
                return contentPermissionReason(uri)
            } catch (invalid: IllegalArgumentException) {
                return DeletionFailureReason.INVALID_URI
            } ?: return DeletionFailureReason.PROVIDER_REJECTED
            val exists = try {
                document.exists()
            } catch (security: SecurityException) {
                return contentPermissionReason(uri)
            }
            if (!exists) return DeletionFailureReason.NOT_FOUND
            val writable = try {
                document.canWrite()
            } catch (security: SecurityException) {
                return contentPermissionReason(uri)
            }
            return if (writable) null else DeletionFailureReason.READ_ONLY
        }
        val file = try {
            File(value).canonicalFile
        } catch (security: SecurityException) {
            return DeletionFailureReason.PERMISSION_DENIED
        } catch (invalid: IOException) {
            return DeletionFailureReason.INVALID_URI
        } catch (invalid: IllegalArgumentException) {
            return DeletionFailureReason.INVALID_URI
        }
        val exists = try {
            file.exists()
        } catch (security: SecurityException) {
            return DeletionFailureReason.PERMISSION_DENIED
        }
        if (!exists) return DeletionFailureReason.NOT_FOUND
        if (!isInsideSharedStorage(file)) return DeletionFailureReason.OUTSIDE_SCOPE
        val isFile = try {
            file.isFile
        } catch (security: SecurityException) {
            return DeletionFailureReason.PERMISSION_DENIED
        }
        if (!isFile) return DeletionFailureReason.UNKNOWN
        val parent = file.parentFile ?: return DeletionFailureReason.UNKNOWN
        val writable = try {
            parent.canWrite()
        } catch (security: SecurityException) {
            return DeletionFailureReason.PERMISSION_DENIED
        }
        return if (writable) null else DeletionFailureReason.READ_ONLY
    }

    private fun isInsideSharedStorage(file: File): Boolean {
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return false
        return sharedStorageRoots().any { root ->
            canonical.path.startsWith(root.path + File.separator)
        }
    }

    private fun sharedStorageRoots(): List<File> = buildList {
        add(Environment.getExternalStorageDirectory())
        addAll(externalRoots())
    }.mapNotNull { root -> runCatching { root.canonicalFile }.getOrNull() }
        .distinctBy { it.path }

    private fun rescanCurrentMode() {
        when (_state.value.scanMode) {
            StorageScanMode.ALL_DEVICE -> scanAllDevice()
            StorageScanMode.EXTERNAL -> scanExternalStorage()
            StorageScanMode.FOLDER -> scan()
        }
    }

    private suspend fun scanTree(
        treeUri: Uri,
        progress: (path: String, folders: Int, files: Int) -> Unit,
    ): ScanResult {
        val storage = storageRepository.readStorageInfo()
        val result = storageScanner.scanTree(
            treeUri = treeUri,
            thresholds = StorageScanner.Thresholds(
                largeFileBytes = _state.value.largeFileMb.toLong() * 1024L * 1024L,
                oldFileDays = _state.value.oldFileDays,
                zeroByteThresholdBytes = _state.value.zeroByteThresholdKb.toLong() * 1024L,
            ),
            exclusions = _state.value.protectedFolders,
            onProgress = progress,
        )
        return ScanResult(
            storage = storage,
            candidates = result.candidates,
            nomediaPresent = result.nomediaPresent,
            truncated = result.truncated,
            error = result.error,
        )
    }

    private fun externalRoots(): List<File> {
        val shared = runCatching { Environment.getExternalStorageDirectory().canonicalFile }
            .getOrNull()
        return runCatching {
            context.getExternalFilesDirs(null)
                .filterNotNull()
                .mapNotNull { dir ->
                    dir.absolutePath.substringBefore("/Android/")
                        .takeIf { it.isNotBlank() }
                        ?.let(::File)
                }
                .distinctBy { it.absolutePath }
                .filterNot { root ->
                    runCatching { root.canonicalFile == shared }.getOrDefault(false)
                }
        }.getOrDefault(emptyList())
    }

    private suspend fun scanDeviceTree(
        progress: (path: String, folders: Int, files: Int) -> Unit,
    ): ScanResult = scanRoots(
        roots = listOf(Environment.getExternalStorageDirectory()),
        label = "Shared storage",
        progress = progress,
    )

    private suspend fun scanRoots(
        roots: List<File>,
        label: String,
        progress: (path: String, folders: Int, files: Int) -> Unit,
    ): ScanResult {
        val storage = storageRepository.readStorageInfo()
        if (!isAllFilesAccessGranted()) {
            return ScanResult(
                storage = storage,
                candidates = emptyList(),
                nomediaPresent = null,
                truncated = false,
                error = "All-files access is not granted.",
            )
        }
        val validRoots = roots.mapNotNull { root ->
            runCatching { root.canonicalFile }.getOrNull()
        }.filter { it.isDirectory }
        if (validRoots.isEmpty()) {
            return ScanResult(
                storage = storage,
                candidates = emptyList(),
                nomediaPresent = null,
                truncated = false,
                error = "The requested storage root is not accessible.",
            )
        }

        val files = mutableListOf<FoundFile>()
        val exclusions = _state.value.protectedFolders
        var truncated = false
        var visited = 0
        for ((rootIndex, root) in validRoots.withIndex()) {
            val rootCanonical = root
            val directories = ArrayDeque<Pair<File, String>>()
            directories.add(root to "$label ${rootIndex + 1}")
            while (directories.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                if (files.size >= MAX_FILES) {
                    truncated = true
                    break
                }
                val (directory, path) = directories.removeFirst()
                progress(path, visited, files.size)
                val children = runCatching { directory.listFiles() }.getOrDefault(emptyArray())
                for (child in children) {
                    currentCoroutineContext().ensureActive()
                    visited++
                    if (visited > MAX_VISITED) {
                        truncated = true
                        break
                    }
                    if (visited % PROGRESS_ENTRY_INTERVAL == 0) {
                        progress(path, visited, files.size)
                    }
                    val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                    if (!canonical.path.startsWith(rootCanonical.path + File.separator)) {
                        continue
                    }
                    if (canonical.isDirectory &&
                        path.endsWith("/Android") &&
                        canonical.name in setOf("data", "obb")
                    ) {
                        continue
                    }
                    val childPath = "$path/${child.name}"
                    if (StorageExclusions.isProtected(canonical.absolutePath, childPath, exclusions)) {
                        continue
                    }
                    if (canonical.isDirectory) {
                        if (childPath.count { it == '/' } <= MAX_DEPTH) {
                            directories.add(canonical to childPath)
                        } else {
                            truncated = true
                        }
                    } else if (canonical.isFile) {
                        files += FoundFile(
                            uriString = canonical.absolutePath,
                            name = canonical.name,
                            relativePath = childPath,
                            sizeBytes = canonical.length().coerceAtLeast(0L),
                            modifiedMillis = canonical.lastModified(),
                        )
                    }
                }
            }
        }

        currentCoroutineContext().ensureActive()
        return ScanResult(
            storage = storage,
            candidates = classifyFiles(files),
            nomediaPresent = null,
            truncated = truncated,
            error = null,
        )
    }

    private fun classifyFiles(files: List<FoundFile>): List<StorageCandidate> {
        val exclusions = _state.value.protectedFolders
        return StorageClassifier.classify(
            files.asSequence()
                .filterNot { file ->
                    StorageExclusions.isProtected(file.uriString, file.relativePath, exclusions)
                }
                .map { file ->
                    StorageClassifier.FileInfo(
                        uriString = file.uriString,
                        name = file.name,
                        relativePath = file.relativePath,
                        sizeBytes = file.sizeBytes,
                        modifiedMillis = file.modifiedMillis,
                    )
                }
                .toList(),
            thresholds = StorageClassifier.Thresholds(
                largeFileBytes = _state.value.largeFileMb.toLong() * 1024L * 1024L,
                oldFileDays = _state.value.oldFileDays,
                zeroByteThresholdBytes = _state.value.zeroByteThresholdKb.toLong() * 1024L,
            ),
        )
    }

    private fun validateStoredTreeAccess() {
        val uri = _state.value.treeUri
        if (uri == null) {
            _state.value = _state.value.copy(
                folderAccessLost = false,
                folderAccessWarning = null,
                folderGrantPersisted = false,
            )
            return
        }
        val grant = treeGrant(uri)
        val sessionOnly = sessionOnlyTreeUri?.let { sameTree(it, uri) } == true
        _state.value = _state.value.copy(
            folderAccessLost = !(grant.read && grant.write),
            folderGrantPersisted = if (sessionOnly) false else grant.persisted,
            folderAccessWarning = when {
                sessionOnly -> sessionOnlyWarningText()
                else -> folderAccessWarningText(grant)
            },
        )
    }

    private data class TreeGrant(val read: Boolean, val write: Boolean, val persisted: Boolean)

    private fun hasPersistedGrant(uri: Uri): Boolean = runCatching {
        context.contentResolver.persistedUriPermissions.any { permission ->
            sameTree(permission.uri, uri) &&
                (permission.isReadPermission || permission.isWritePermission)
        }
    }.getOrDefault(false)

    /**
     * Persisted SAF grants can be revoked at any time. The saved tree URI is never
     * cleared here: an unknown query result keeps the last verified persistence
     * claim and is left to the per-file provider response so a transient failure
     * cannot masquerade as a revocation.
     */
    private fun treeGrant(uri: Uri): TreeGrant {
        val sessionUri = sessionOnlyTreeUri
        if (sessionUri != null && sameTree(sessionUri, uri)) {
            return TreeGrant(read = true, write = true, persisted = false)
        }
        return try {
            val matching = context.contentResolver.persistedUriPermissions.filter { permission ->
                sameTree(permission.uri, uri)
            }
            TreeGrant(
                read = matching.any { it.isReadPermission },
                write = matching.any { it.isWritePermission },
                persisted = matching.isNotEmpty(),
            )
        } catch (_: SecurityException) {
            TreeGrant(read = false, write = false, persisted = false)
        } catch (_: Exception) {
            TreeGrant(read = true, write = true, persisted = _state.value.folderGrantPersisted)
        }
    }

    private fun sameTree(first: Uri, second: Uri): Boolean =
        first.authority == second.authority &&
            first.path?.trimEnd('/') == second.path?.trimEnd('/')

    private fun sessionOnlyWarningText(): String =
        "Folder access is active for this session but could not be persisted. " +
            "It is lost when the app process ends; select the folder again after restarting."

    private fun folderAccessWarningText(grant: TreeGrant): String? = when {
        grant.read && grant.write -> null
        !grant.read -> "Folder access was revoked. The saved folder is kept; reselect it before scanning or deleting."
        else -> "Folder write access was revoked. Scanning still works, but reselect the folder before deleting anything."
    }

    /**
     * Builds a system MediaStore trash request for the eligible subset. Items from
     * other providers cannot use the trash; the UI is told exactly how many, and
     * those items are left untouched for a separate permanent-deletion decision.
     */
    fun prepareTrash(onReady: (IntentSender?, Int, String?) -> Unit) {
        val selected = _state.value.candidates.filter { it.uriString in _state.value.selectedUris }
        if (selected.isEmpty()) {
            onReady(null, 0, "No files selected.")
            return
        }
        val protectedUris = selected.filter {
            StorageExclusions.isProtected(it.uriString, it.relativePath, _state.value.protectedFolders)
        }.map { it.uriString }.toSet()
        val permitted = selected.filterNot { it.uriString in protectedUris }
        if (permitted.isEmpty()) {
            onReady(
                null,
                0,
                "Every selected item is inside a protected folder. Nothing was sent to the system trash.",
            )
            return
        }
        if (!StorageTrashPlanner.supportsSystemTrash(Build.VERSION.SDK_INT)) {
            onReady(
                null,
                0,
                "System trash requires Android 11 or newer. Permanent deletion is the only path on this device.",
            )
            return
        }
        val plan = StorageTrashPlanner.plan(permitted.map { it.uriString })
        if (plan.eligible.isEmpty()) {
            onReady(
                null,
                0,
                "None of the selected items can use the system trash. " +
                    (plan.unsupportedReasons.values.firstOrNull()
                        ?: "Permanent deletion is the only path for this selection."),
            )
            return
        }
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) { resolveMediaUris(plan.eligible) }
            if (resolved.isEmpty()) {
                val unsupportedNote = if (plan.unsupported.isNotEmpty()) {
                    " ${plan.unsupported.size} selected item(s) also cannot use the system trash."
                } else {
                    ""
                }
                onReady(
                    null,
                    0,
                    "Android could not map any selected file to MediaStore. Nothing was changed." + unsupportedNote,
                )
                return@launch
            }
            val uris = resolved.values.distinct().toList()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                onReady(
                    null,
                    0,
                    "System trash requires Android 11 or newer. Nothing was changed.",
                )
                return@launch
            }
            val sender = try {
                MediaStore.createTrashRequest(
                    context.contentResolver,
                    uris,
                    true,
                ).intentSender
            } catch (security: SecurityException) {
                onReady(
                    null,
                    0,
                    "Android denied the trash request (${security.message ?: "permission"}). " +
                        "No file was changed. Check folder/media permissions and try again.",
                )
                return@launch
            } catch (invalid: IllegalArgumentException) {
                onReady(
                    null,
                    0,
                    "Android rejected the trash request as invalid (${invalid.message ?: "invalid URI"}). " +
                        "No file was changed.",
                )
                return@launch
            } catch (failure: Exception) {
                onReady(
                    null,
                    0,
                    "Android could not prepare the trash request: ${failure.message ?: "unexpected error"}. " +
                        "No file was changed.",
                )
                return@launch
            }
            val notes = buildList {
                if (protectedUris.isNotEmpty()) {
                    add(
                        "${protectedUris.size} item(s) are inside protected folders and were left " +
                            "untouched and selected.",
                    )
                }
                if (plan.unsupported.isNotEmpty()) {
                    add(
                        "${plan.unsupported.size} item(s) cannot use the system trash and were left " +
                            "untouched and selected; permanent deletion is their only path.",
                    )
                }
                val unmapped = plan.eligible.size - resolved.size
                if (unmapped > 0) {
                    add(
                        "$unmapped eligible item(s) could not be mapped to MediaStore and were left " +
                            "untouched and selected.",
                    )
                }
            }.joinToString(" ")
            val notice = notes.takeIf { it.isNotBlank() }
            pendingTrashMediaByOriginal = resolved
            _state.value = _state.value.copy(
                pendingTrashUris = uris.map(Uri::toString),
                pendingTrashOriginalUris = resolved.keys,
                pendingRestoreUris = emptyList(),
                trashNotice = notice,
            )
            onReady(sender, uris.size, notice)
        }
    }

    // ---------------------------------------------------------------------
    // v1.3 Storage Guardian: near-duplicates, integrity, archive, quick clean
    // ---------------------------------------------------------------------

    private fun mediaPoolFromCandidates(limit: Int): List<MediaPoolItem> =
        _state.value.candidates.asSequence()
            .filter { MediaKinds.isMedia(it.name) }
            .take(limit)
            .map { candidate ->
                MediaPoolItem(
                    uriString = candidate.uriString,
                    displayName = candidate.name,
                    relativePath = candidate.relativePath,
                    sizeBytes = candidate.sizeBytes,
                )
            }
            .toList()

    private fun imagePoolFromCandidates(limit: Int): List<MediaPoolItem> =
        _state.value.candidates.asSequence()
            .filter { it.sizeBytes > 0L }
            .filter { MediaKinds.isProbablyDecodableImage(it.name, Build.VERSION.SDK_INT) }
            .take(limit)
            .map { candidate ->
                MediaPoolItem(
                    uriString = candidate.uriString,
                    displayName = candidate.name,
                    relativePath = candidate.relativePath,
                    sizeBytes = candidate.sizeBytes,
                )
            }
            .toList()

    private fun similarGroupsView(
        hashed: List<HashedMedia>,
        membersById: Map<String, SimilarMediaMember>,
    ): List<SimilarMediaGroupView> = groupSimilarMedia(
        items = hashed,
        maxDistance = SIMILARITY_HAMMING_THRESHOLD,
    ).mapNotNull { group: SimilarMediaGroup ->
        val members = group.ids.mapNotNull(membersById::get)
        if (members.size < 2) {
            null
        } else {
            SimilarMediaGroupView(
                members = members,
                maxDistance = group.maxDistance,
                meanDistance = group.meanDistance,
            )
        }
    }

    /**
     * Perceptual (dHash) review of images from the current reviewed candidate set
     * or, when [treeWide] is true, the selected SAF tree. It never opens videos,
     * never selects anything, and never claims byte identity: exact SHA-256 groups
     * remain a separate flow.
     */
    fun scanNearDuplicates(
        treeWide: Boolean = false,
        onFinished: (scanned: Int, groups: Int, error: String?) -> Unit,
    ) {
        if (operationJob?.isActive == true) {
            onFinished(0, 0, "Another storage operation is already running.")
            return
        }
        if (_state.value.isScanning) {
            onFinished(0, 0, "Wait for the current scan to finish before checking near-duplicates.")
            return
        }
        val treeUri = _state.value.treeUri
        if (treeWide && treeUri == null) {
            onFinished(0, 0, "Select a folder before checking near-duplicates in it.")
            return
        }
        val candidatePool = if (treeWide) {
            emptyList()
        } else {
            imagePoolFromCandidates(MAX_MEDIA_INSPECTION_ITEMS)
        }
        if (!treeWide && candidatePool.size < 2) {
            onFinished(0, 0, "Scan at least two images first, then run the near-duplicate check.")
            return
        }
        val membersById = _state.value.candidates.associate { candidate ->
            candidate.uriString to SimilarMediaMember(
                uriString = candidate.uriString,
                displayName = candidate.name,
                relativePath = candidate.relativePath,
                sizeBytes = candidate.sizeBytes,
                modifiedMillis = candidate.modifiedMillis,
            )
        }.toMutableMap()
        val candidateImageCount = _state.value.candidates.count {
            it.sizeBytes > 0L &&
                MediaKinds.isProbablyDecodableImage(it.name, Build.VERSION.SDK_INT)
        }
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            val hashed = mutableListOf<HashedMedia>()
            var attempted = 0
            var pool = candidatePool
            var walkError: String? = null
            _state.value = _state.value.copy(
                isWorking = true,
                workLabel = if (treeWide) {
                    "Collecting images from the selected folder"
                } else {
                    "Computing appearance hashes for ${candidatePool.size} image(s)"
                },
                workCompleted = 0,
                workTotal = candidatePool.size,
                workChecked = 0,
                similarMediaStatus = null,
                similarMediaGroups = emptyList(),
            )
            fun publish(status: String) {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        similarMediaGroups = similarGroupsView(hashed, membersById),
                        similarMediaStatus = status,
                    )
                }
            }
            try {
                if (treeWide) {
                    val walked = withContext(Dispatchers.IO) {
                        mediaTreeWalker.collect(
                            treeUri = treeUri!!,
                            limit = MAX_MEDIA_INSPECTION_ITEMS,
                            exclusions = _state.value.protectedFolders,
                            mediaFilter = { name ->
                                MediaKinds.isProbablyDecodableImage(name, Build.VERSION.SDK_INT)
                            },
                        ) { folders, files ->
                            if (operationGeneration == generation) {
                                _state.value = _state.value.copy(
                                    workLabel = "Collecting images from the selected folder",
                                    workCompleted = folders,
                                    workTotal = files,
                                )
                            }
                        }
                    }
                    pool = walked.items.filter {
                        it.sizeBytes > 0L &&
                            MediaKinds.isProbablyDecodableImage(it.displayName, Build.VERSION.SDK_INT)
                    }
                    pool.forEach { item ->
                        membersById.putIfAbsent(
                            item.uriString,
                            SimilarMediaMember(
                                uriString = item.uriString,
                                displayName = item.displayName,
                                relativePath = item.relativePath,
                                sizeBytes = item.sizeBytes,
                                modifiedMillis = null,
                            ),
                        )
                    }
                    walkError = walked.error
                    if (walked.truncated && walkError == null) {
                        walkError = "The folder walk was partial (provider error or a bounded " +
                            "media/depth/entry limit); results are not exhaustive."
                    }
                }
                if (pool.size < 2) {
                    val message = walkError
                        ?: "Fewer than two readable image candidates were found for a near-duplicate check."
                    _state.value = _state.value.copy(similarMediaStatus = message)
                    onFinished(0, 0, message)
                    return@launch
                }
                _state.value = _state.value.copy(
                    workTotal = pool.size,
                    workCompleted = 0,
                    workLabel = "Computing appearance hashes for ${pool.size} image(s)",
                )
                withContext(Dispatchers.IO) {
                    pool.forEach { item ->
                        currentCoroutineContext().ensureActive()
                        val hash = perceptualHashReader.hash(item)
                        currentCoroutineContext().ensureActive()
                        attempted++
                        if (hash != null) {
                            hashed += HashedMedia(item.uriString, hash, item.sizeBytes)
                        }
                        if (operationGeneration == generation) {
                            _state.value = _state.value.copy(
                                workCompleted = attempted,
                                workChecked = hashed.size,
                            )
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val groups = similarGroupsView(hashed, membersById)
                val skipped = if (treeWide) {
                    0
                } else {
                    (candidateImageCount - pool.size).coerceAtLeast(0)
                }
                val suffix = buildString {
                    if (skipped > 0) {
                        append(" $skipped image(s) beyond the ${MAX_MEDIA_INSPECTION_ITEMS}-item bound ")
                        append("were not examined.")
                    }
                    if (walkError != null) {
                        append(" ")
                        append(walkError)
                    }
                }
                publish(
                    "Hashed ${hashed.size} of ${pool.size} image(s); ${groups.size} visually similar " +
                        "group(s). Similar appearance is not byte identity and nothing was selected. " +
                        "Use the SHA-256 check for exact duplicates.$suffix",
                )
                onFinished(
                    hashed.size,
                    groups.size,
                    if (hashed.isEmpty()) "None of the selected images could be read for a perceptual hash." else null,
                )
            } catch (cancelled: CancellationException) {
                val groups = similarGroupsView(hashed, membersById)
                publish(
                    "Cancelled after hashing ${hashed.size} of ${pool.size} image(s); " +
                        "${groups.size} visually similar group(s) are shown for images already read. " +
                        "Nothing was selected or deleted.",
                )
                onFinished(hashed.size, groups.size, "The near-duplicate check was cancelled.")
                throw cancelled
            } catch (failure: Exception) {
                val groups = similarGroupsView(hashed, membersById)
                publish(
                    "Partial result: hashed ${hashed.size} of ${pool.size} image(s); " +
                        "${groups.size} visually similar group(s). Nothing was selected or deleted.",
                )
                onFinished(
                    hashed.size,
                    groups.size,
                    "The near-duplicate check stopped: ${failure.message ?: "unexpected error"}.",
                )
            } finally {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        isWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        workChecked = null,
                    )
                }
            }
        }
    }

    /**
     * Checks zero-byte, invalid/truncated images and unreadable video metadata for
     * the current candidate set or, when requested, all media in the selected SAF
     * tree. The pass is bounded and cancellable and retains no decoded bitmaps.
     */
    fun scanMediaIntegrity(
        treeWide: Boolean = false,
        onFinished: (examined: Int, corrupt: Int, inaccessible: Int, error: String?) -> Unit,
    ) {
        if (operationJob?.isActive == true) {
            onFinished(0, 0, 0, "Another storage operation is already running.")
            return
        }
        if (_state.value.isScanning) {
            onFinished(0, 0, 0, "Wait for the current scan to finish before checking media integrity.")
            return
        }
        val treeUri = _state.value.treeUri
        if (treeWide && treeUri == null) {
            onFinished(0, 0, 0, "Select a folder before checking all media in it.")
            return
        }
        val totalMediaInCandidates = if (treeWide) {
            0
        } else {
            _state.value.candidates.count { MediaKinds.isMedia(it.name) }
        }
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isWorking = true,
                workLabel = if (treeWide) {
                    "Inspecting media in the selected folder"
                } else {
                    "Inspecting media integrity in the current results"
                },
                workCompleted = 0,
                workTotal = 0,
                workChecked = 0,
                integrityStatus = null,
                integrityResults = emptyList(),
            )
            val collected = mutableListOf<MediaIntegrityResult>()
            var poolIds: Set<String> = emptySet()
            try {
                val pool: List<MediaPoolItem>
                var walkError: String? = null
                if (treeWide) {
                    val walked = withContext(Dispatchers.IO) {
                        mediaTreeWalker.collect(
                            treeUri = treeUri!!,
                            limit = MAX_MEDIA_INSPECTION_ITEMS,
                            exclusions = _state.value.protectedFolders,
                        ) { folders, files ->
                            if (operationGeneration == generation) {
                                _state.value = _state.value.copy(
                                    workLabel = "Inspecting media in the selected folder",
                                    workCompleted = folders,
                                    workTotal = files,
                                )
                            }
                        }
                    }
                    pool = walked.items
                    walkError = walked.error
                    if (walked.truncated && walkError == null) {
                        walkError = "The folder walk was partial (provider error or a bounded " +
                            "media/depth/entry limit); results are not exhaustive."
                    }
                } else {
                    pool = mediaPoolFromCandidates(MAX_MEDIA_INSPECTION_ITEMS)
                }
                poolIds = pool.map { it.uriString }.toSet()
                if (pool.isEmpty()) {
                    val message = walkError
                        ?: "No image or video items were found to inspect. Scan the folder first."
                    _state.value = _state.value.copy(integrityStatus = message)
                    onFinished(0, 0, 0, message)
                    return@launch
                }
                _state.value = _state.value.copy(
                    workTotal = pool.size,
                    workCompleted = 0,
                    workLabel = "Inspecting ${pool.size} media item(s)",
                )
                val batch = withContext(Dispatchers.IO) {
                    mediaIntegrityProber.examineBatch(
                        items = pool,
                        limit = MAX_MEDIA_INSPECTION_ITEMS,
                    ) { done, total, result ->
                        collected += result
                        if (operationGeneration == generation) {
                            _state.value = _state.value.copy(
                                workCompleted = done,
                                workTotal = total,
                            )
                        }
                    }
                }
                if (collected.size != batch.results.size) {
                    collected.clear()
                    collected.addAll(batch.results)
                }
                currentCoroutineContext().ensureActive()
                val boundedOut = if (treeWide) {
                    0
                } else {
                    (totalMediaInCandidates - pool.size).coerceAtLeast(0)
                }
                val summary = MediaIntegritySummary.from(
                    batch.results,
                    batch.skipped + boundedOut,
                )
                val status = buildMediaIntegrityStatus(summary, walkError)
                publishIntegrity(collected, poolIds, status)
                onFinished(summary.examined, summary.corrupt, summary.inaccessible, null)
            } catch (cancelled: CancellationException) {
                if (operationGeneration == generation) {
                    publishIntegrity(
                        collected,
                        poolIds,
                        "Media integrity check cancelled after ${collected.size} item(s). " +
                            "Partial results are shown; nothing was selected or deleted.",
                    )
                }
                onFinished(
                    collected.size,
                    collected.count { it.status == MediaIntegrityStatus.CONFIRMED_CORRUPT },
                    collected.count { it.status == MediaIntegrityStatus.INACCESSIBLE },
                    "The media integrity check was cancelled.",
                )
                throw cancelled
            } catch (failure: Exception) {
                if (operationGeneration == generation) {
                    publishIntegrity(
                        collected,
                        poolIds,
                        "Media integrity check stopped after ${collected.size} item(s): " +
                            "${failure.message ?: "unexpected error"}. Nothing was selected or deleted.",
                    )
                }
                onFinished(
                    collected.size,
                    collected.count { it.status == MediaIntegrityStatus.CONFIRMED_CORRUPT },
                    collected.count { it.status == MediaIntegrityStatus.INACCESSIBLE },
                    "The media integrity check stopped: ${failure.message ?: "unexpected error"}.",
                )
            } finally {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        isWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        workChecked = null,
                    )
                }
            }
        }
    }

    private fun publishIntegrity(
        results: List<MediaIntegrityResult>,
        examinedIds: Set<String>,
        status: String,
    ) {
        val inaccessible = results
            .filter { it.status == MediaIntegrityStatus.INACCESSIBLE }
            .map { it.itemId }
            .toSet()
        val previous = previousInaccessibleUris
        val hasBaseline = previous.isNotEmpty()
        val comparable = hasBaseline && previous.all { it in examinedIds }
        val resolved = if (comparable) previous.count { it !in inaccessible } else null
        previousInaccessibleUris = inaccessible
        _state.value = _state.value.copy(
            integrityResults = results.toList(),
            integrityStatus = status,
            scanIntegrityExaminedCount = results.size,
            scanInaccessibleCount = inaccessible.size,
            scanInaccessibleNewCount = (inaccessible - previous).size,
            scanInaccessibleResolvedCount = resolved,
        )
    }

    private fun buildMediaIntegrityStatus(
        summary: MediaIntegritySummary,
        walkError: String?,
    ): String = buildString {
        append("Inspected ")
        append(summary.examined)
        append(" media item(s): ")
        append(summary.verified)
        append(" readable, ")
        append(summary.corrupt)
        append(" confirmed corrupt, ")
        append(summary.inaccessible)
        append(" inaccessible, ")
        append(summary.unsupported)
        append(" unsupported, ")
        append(summary.incomplete)
        append(" not fully checked.")
        if (summary.skipped > 0) {
            append(" ")
            append(summary.skipped)
            append(" item(s) were beyond the bounded pass and were not examined.")
        }
        if (walkError != null) {
            append(" ")
            append(walkError)
        }
        append(" Nothing was selected, moved, or deleted.")
    }

    fun setArchiveDestination(uri: Uri) {
        if (_state.value.isWorking) return
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }.isSuccess
        _state.value = _state.value.copy(
            archiveDestination = uri,
            archiveStatus = if (persisted) {
                "Archive destination selected with persisted access. Copying is a separate reviewed " +
                    "action; the source is kept."
            } else {
                "Archive destination selected for this session. Copying is a separate reviewed action; " +
                    "the source is kept."
            },
        )
    }

    fun clearArchiveDestination() {
        if (_state.value.isWorking) return
        _state.value = _state.value.copy(
            archiveDestination = null,
            archiveStatus = "Archive destination cleared. No file was copied or deleted.",
        )
    }

    /** Copies the current reviewed selection to the picked SAF tree. */
    fun archiveSelected(onFinished: (copied: Int, failed: Int, error: String?) -> Unit) {
        val selected = _state.value.candidates.filter { it.uriString in _state.value.selectedUris }
        if (selected.isEmpty()) {
            onFinished(0, 0, "Select the files to archive first.")
            return
        }
        val sources = selected.map { candidate ->
            StorageArchivePlanner.ArchiveSource(
                uriString = candidate.uriString,
                displayName = candidate.name,
                sizeBytes = candidate.sizeBytes,
            )
        }
        startArchive(sources, onFinished)
    }

    /** Retries only failed/rolled-back/cancelled copies from the last archive batch. */
    fun retryFailedArchives(onFinished: (copied: Int, failed: Int, error: String?) -> Unit) {
        val retryable = _state.value.archiveItems.filter {
            it.state == StorageArchivePlanner.ArchiveState.PLANNED ||
                it.state == StorageArchivePlanner.ArchiveState.FAILED ||
                it.state == StorageArchivePlanner.ArchiveState.ROLLED_BACK ||
                it.state == StorageArchivePlanner.ArchiveState.CANCELLED
        }
        if (retryable.isEmpty()) {
            onFinished(0, 0, "There is no failed or incomplete archive copy to retry.")
            return
        }
        startArchive(retryable.map { it.source }, onFinished)
    }

    private fun startArchive(
        sources: List<StorageArchivePlanner.ArchiveSource>,
        onFinished: (copied: Int, failed: Int, error: String?) -> Unit,
    ) {
        if (operationJob?.isActive == true) {
            onFinished(0, 0, "Another storage operation is already running.")
            return
        }
        if (_state.value.isScanning) {
            onFinished(0, 0, "Wait for the current scan to finish before archiving files.")
            return
        }
        val destination = _state.value.archiveDestination
        if (destination == null) {
            onFinished(0, 0, "Choose an archive destination folder first.")
            return
        }
        if (sources.isEmpty()) {
            onFinished(0, 0, "No source files were planned for archive.")
            return
        }
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isWorking = true,
                archiveIsWorking = true,
                workLabel = "Copying ${sources.size} file(s); each copy is verified byte-for-byte",
                workCompleted = 0,
                workTotal = sources.size,
                workChecked = null,
                archiveItems = emptyList(),
                archiveStatus = "Copying. Sources are preserved by default.",
            )
            try {
                val outcome = withContext(Dispatchers.IO) {
                    archiveManager.archive(sources, destination) { item ->
                        if (operationGeneration == generation) {
                            val merged = mergeArchiveItem(_state.value.archiveItems, item)
                            _state.value = _state.value.copy(
                                archiveItems = merged,
                                workCompleted = merged.count {
                                    it.state == StorageArchivePlanner.ArchiveState.VERIFIED ||
                                        it.state == StorageArchivePlanner.ArchiveState.FAILED ||
                                        it.state == StorageArchivePlanner.ArchiveState.ROLLED_BACK ||
                                        it.state == StorageArchivePlanner.ArchiveState.CANCELLED
                                },
                            )
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val rejected = outcome.plan.rejected.size
                val status = buildArchiveStatus(outcome, rejected)
                _state.value = _state.value.copy(
                    archiveItems = outcome.items,
                    archiveStatus = status,
                )
                onFinished(
                    outcome.verified,
                    outcome.failed + rejected,
                    outcome.error,
                )
            } catch (cancelled: CancellationException) {
                val items = _state.value.archiveItems
                val verified = items.count { it.state == StorageArchivePlanner.ArchiveState.VERIFIED }
                _state.value = _state.value.copy(
                    archiveStatus = "Archive cancelled. $verified copy/copies remain verified; " +
                        "unverified partial destination files are removed when the provider allows it. " +
                        "No source was deleted.",
                )
                onFinished(
                    verified,
                    items.count { it.state != StorageArchivePlanner.ArchiveState.VERIFIED },
                    "Archive was cancelled before every item was copied.",
                )
                throw cancelled
            } catch (failure: Exception) {
                val items = _state.value.archiveItems
                val verified = items.count { it.state == StorageArchivePlanner.ArchiveState.VERIFIED }
                _state.value = _state.value.copy(
                    archiveStatus = "Archive stopped: ${failure.message ?: "unexpected error"}. " +
                        "$verified verified copy/copies are listed; no source was deleted.",
                )
                onFinished(
                    verified,
                    items.count { it.state != StorageArchivePlanner.ArchiveState.VERIFIED },
                    "The archive stopped: ${failure.message ?: "unexpected error"}.",
                )
            } finally {
                if (operationGeneration == generation) {
                    operationJob = null
                    _state.value = _state.value.copy(
                        isWorking = false,
                        archiveIsWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        workChecked = null,
                    )
                }
            }
        }
    }

    private fun buildArchiveStatus(
        outcome: StorageArchiveManager.ArchiveOutcome,
        rejected: Int,
    ): String = buildString {
        append("Verified ")
        append(outcome.verified)
        append(" of ")
        append(outcome.plan.items.size)
        append(" planned copy/copies. ")
        if (outcome.failed > 0) {
            append(outcome.failed)
            append(" failed and were rolled back where the provider allowed. ")
        }
        if (rejected > 0) {
            append(rejected)
            append(" item(s) were rejected before copying. ")
            outcome.plan.rejected.values.firstOrNull()?.let { reason ->
                append(reason)
                append(" ")
            }
        }
        if (outcome.error != null) {
            append(outcome.error)
            append(" ")
        }
        append("Sources are preserved unless you explicitly delete verified items.")
    }

    /**
     * Explicit second step: deletes sources of this batch only when their
     * destination still re-verifies by byte count and SHA-256.
     */
    fun deleteVerifiedArchivedSources(onFinished: (deleted: Int, failed: Int, error: String?) -> Unit) {
        if (operationJob?.isActive == true) {
            onFinished(0, 0, "Another storage operation is already running.")
            return
        }
        if (_state.value.isScanning) {
            onFinished(0, 0, "Wait for the current scan to finish before deleting sources.")
            return
        }
        val protected = _state.value.protectedFolders
        val verified = _state.value.archiveItems.filter { item ->
            item.canDeleteSource() &&
                !StorageExclusions.isProtected(item.source.uriString, "", protected)
        }
        if (verified.isEmpty()) {
            onFinished(
                0,
                0,
                "No verified archive copy in this batch is eligible for source deletion " +
                    "(unverified or inside a protected folder).",
            )
            return
        }
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isWorking = true,
                archiveIsWorking = true,
                workLabel = "Re-verifying destinations before deleting ${verified.size} source(s)",
                workCompleted = 0,
                workTotal = verified.size,
                workChecked = null,
            )
            var deleted = 0
            var failed = 0
            var lastError: String? = null
            try {
                withContext(Dispatchers.IO) {
                    verified.forEachIndexed { index, item ->
                        currentCoroutineContext().ensureActive()
                        val outcome = archiveManager.deleteVerifiedSource(item)
                        if (outcome.item.state == StorageArchivePlanner.ArchiveState.SOURCE_DELETED) {
                            deleted++
                        } else {
                            failed++
                            lastError = outcome.error
                        }
                        if (operationGeneration == generation) {
                            _state.value = _state.value.copy(
                                archiveItems = mergeArchiveItem(_state.value.archiveItems, outcome.item),
                                workCompleted = index + 1,
                            )
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                _state.value = _state.value.copy(
                    archiveStatus = "Deleted $deleted verified source(s); $failed kept. " +
                        "Destination copies were not removed.",
                )
                onFinished(deleted, failed, lastError)
            } catch (cancelled: CancellationException) {
                _state.value = _state.value.copy(
                    archiveStatus = "Source deletion cancelled after $deleted deletion(s); $failed kept. " +
                        "Every deletion re-verified its destination first.",
                )
                onFinished(deleted, failed, "Source deletion was cancelled.")
                throw cancelled
            } catch (failure: Exception) {
                _state.value = _state.value.copy(
                    archiveStatus = "Source deletion stopped after $deleted deletion(s): " +
                        "${failure.message ?: "unexpected error"}. $failed source(s) were kept.",
                )
                onFinished(deleted, failed, "Source deletion stopped: ${failure.message ?: "unexpected error"}.")
            } finally {
                if (operationGeneration == generation) {
                    operationJob = null
                    _state.value = _state.value.copy(
                        isWorking = false,
                        archiveIsWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        workChecked = null,
                    )
                }
            }
        }
    }

    fun clearArchiveJournal(onFinished: (String) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { archiveJournal.clear() }
            _state.value = _state.value.copy(archiveStatus = "Archive journal cleared. No file was changed.")
            onFinished("Archive journal cleared. No file was changed.")
        }
    }

    private fun mergeArchiveItem(
        items: List<StorageArchivePlanner.PlannedArchive>,
        item: StorageArchivePlanner.PlannedArchive,
    ): List<StorageArchivePlanner.PlannedArchive> {
        val index = items.indexOfFirst {
            it.source.uriString == item.source.uriString &&
                it.destinationName == item.destinationName
        }
        if (index < 0) return items + item
        return items.toMutableList().also { it[index] = item }
    }

    /** Receives Photo Picker URIs. Nothing is selected, deleted, or moved here. */
    fun onQuickCleanPicked(uris: List<Uri>) {
        if (_state.value.quickCleanPendingUris.isNotEmpty()) {
            _state.value = _state.value.copy(
                quickCleanStatus = "A system quick-clean dialog is open. Finish or cancel it first.",
            )
            return
        }
        val distinct = uris.distinctBy { it.toString() }
        val generation = ++quickCleanGeneration
        if (distinct.isEmpty()) {
            _state.value = _state.value.copy(
                quickCleanItems = emptyList(),
                quickCleanStatus = "No media was selected in the system picker.",
                quickCleanPendingUris = emptyList(),
                quickCleanPendingPermanent = false,
            )
            return
        }
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                distinct.map { readQuickCleanItem(it) }
            }
            if (generation != quickCleanGeneration) return@launch
            _state.value = _state.value.copy(
                quickCleanItems = items,
                quickCleanStatus = "Selected ${items.size} item(s) from the system picker. " +
                    "Review them, then use the system consent dialog. Nothing has been changed.",
                quickCleanPendingUris = emptyList(),
                quickCleanPendingPermanent = false,
            )
        }
    }

    private fun readQuickCleanItem(uri: Uri): QuickCleanItem {
        var displayName: String? = null
        var sizeBytes: Long? = null
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        displayName = cursor.getString(nameIndex)
                    }
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        val reported = cursor.getLong(sizeIndex)
                        if (reported >= 0L) sizeBytes = reported
                    }
                }
            }
        }
        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return QuickCleanItem(
            uriString = uri.toString(),
            displayName = displayName ?: uri.lastPathSegment ?: "Selected media",
            sizeBytes = sizeBytes,
            mimeType = mimeType,
        )
    }

    /**
     * Builds a MediaStore consent request for the picked media. Trash is preferred
     * because it is reversible; permanent deletion is a separate explicit choice.
     */
    fun prepareQuickCleanDelete(
        permanent: Boolean = false,
        onReady: (IntentSender?, Int, String?) -> Unit,
    ) {
        if (_state.value.isScanning) {
            onReady(null, 0, "Wait for the current scan to finish before changing picked media.")
            return
        }
        val items = _state.value.quickCleanItems
        if (_state.value.quickCleanPendingUris.isNotEmpty()) {
            onReady(null, 0, "A system quick-clean dialog is already open. Finish or cancel it first.")
            return
        }
        if (items.isEmpty()) {
            onReady(null, 0, "Pick media with the system picker first.")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onReady(
                null,
                0,
                "Android's MediaStore consent dialog needs Android 11 or newer. No file was changed.",
            )
            return
        }
        val uris = items.mapNotNull { runCatching { it.uriString.toUri() }.getOrNull() }
        if (uris.isEmpty()) {
            onReady(null, 0, "The picked media could not be represented as content URIs.")
            return
        }
        val sender = try {
            if (permanent) {
                MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
            } else {
                MediaStore.createTrashRequest(context.contentResolver, uris, true).intentSender
            }
        } catch (security: SecurityException) {
            onReady(
                null,
                0,
                "Android denied the ${if (permanent) "delete" else "trash"} request " +
                    "(${security.message ?: "permission"}). No file was changed.",
            )
            return
        } catch (invalid: IllegalArgumentException) {
            onReady(
                null,
                0,
                "Android rejected the picked media as unsupported for a " +
                    "${if (permanent) "delete" else "trash"} request (${invalid.message ?: "invalid URI"}). " +
                    "Some Photo Picker items need to be removed in the system Photos app. No file was changed.",
            )
            return
        } catch (failure: Exception) {
            onReady(
                null,
                0,
                "Android could not prepare the quick-clean request: " +
                    "${failure.message ?: "unexpected error"}. No file was changed.",
            )
            return
        }
        _state.value = _state.value.copy(
            quickCleanPendingUris = uris.map(Uri::toString),
            quickCleanPendingPermanent = permanent,
            quickCleanStatus = if (permanent) {
                "Permanent deletion confirmation is open. Android requires your consent; " +
                    "this cannot be undone."
            } else {
                "System trash confirmation is open. Android requires your consent."
            },
        )
        onReady(sender, uris.size, null)
    }

    /**
     * Called only with the system dialog result. Acceptance is not treated as a
     * verified deletion: the app has no media permission and says so.
     */
    fun onQuickCleanCompleted(
        accepted: Boolean,
        onFinished: (String) -> Unit = {},
    ) {
        val pending = _state.value.quickCleanPendingUris
        val permanent = _state.value.quickCleanPendingPermanent
        val message = when {
            pending.isEmpty() ->
                "Android returned a quick-clean result, but the staged request state was lost " +
                    "(for example after a process restart). No success is claimed; check the system " +
                    "Photos app and re-pick items if needed."
            accepted ->
                "Android accepted the ${if (permanent) "permanent deletion" else "system trash"} request " +
                    "for ${pending.size} item(s). The app cannot verify the final state without media " +
                    "permissions; check the system Photos app. No other file was touched."
            else ->
                "Quick clean was cancelled or denied by Android. No file was changed."
        }
        _state.value = _state.value.copy(
            quickCleanPendingUris = emptyList(),
            quickCleanPendingPermanent = false,
            quickCleanStatus = message,
        )
        onFinished(message)
    }

    fun clearQuickClean() {
        if (_state.value.quickCleanPendingUris.isNotEmpty()) {
            _state.value = _state.value.copy(
                quickCleanStatus = "A system quick-clean dialog is open. Finish or cancel it first.",
            )
            return
        }
        quickCleanGeneration++
        _state.value = _state.value.copy(
            quickCleanItems = emptyList(),
            quickCleanPendingUris = emptyList(),
            quickCleanPendingPermanent = false,
            quickCleanStatus = "Picker selection cleared. No file was changed.",
        )
    }

    /**
     * Hashes only selected files whose sizes collide. Files with unique sizes are
     * never opened. Exact duplicate groups are reported with progress and cancel;
     * nothing is selected or deleted automatically.
     */
    fun verifySelectedDuplicates(onFinished: (checked: Int, exactGroups: Int, error: String?) -> Unit) {
        if (operationJob?.isActive == true) {
            onFinished(0, 0, "Another storage operation is already running.")
            return
        }
        val selected = _state.value.candidates.distinctBy { it.uriString }
            .filter { it.uriString in _state.value.selectedUris }
        val sameSizeGroups = selected.groupBy { it.sizeBytes }
            .filterValues { it.size > 1 && it.first().sizeBytes > 0L }
        if (sameSizeGroups.isEmpty()) {
            onFinished(0, 0, "Select two or more files of the same non-zero size first.")
            return
        }
        val candidates = sameSizeGroups.values.flatten().distinctBy { it.uriString }
        val entries = candidates.map { DuplicateHasher.Entry(it.uriString, it.sizeBytes) }
        val candidatesById = candidates.associateBy { it.uriString }
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            val digestById = mutableMapOf<String, String>()
            var attempted = 0
            var checked = 0
            _state.value = _state.value.copy(
                isWorking = true,
                workLabel = "Hashing ${entries.size} same-size selected file(s)",
                workCompleted = 0,
                workTotal = entries.size,
                workChecked = 0,
                duplicateCheckStatus = null,
                duplicateGroups = emptyList(),
            )
            fun verifiedGroups() = DuplicateHasher.buildGroups(entries, digestById)
                .mapNotNull { group ->
                    val members = group.ids.mapNotNull(candidatesById::get)
                    if (members.size <= 1) {
                        null
                    } else {
                        VerifiedDuplicateGroup(group.digest, group.sizeBytes, members)
                    }
                }

            fun publish(status: String) {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        duplicateGroups = verifiedGroups(),
                        duplicateCheckStatus = status,
                    )
                }
            }

            try {
                withContext(Dispatchers.IO) {
                    entries.forEach { entry ->
                        currentCoroutineContext().ensureActive()
                        val digest = hashCandidate(entry.id)
                        currentCoroutineContext().ensureActive()
                        attempted++
                        if (digest != null) {
                            checked++
                            digestById[entry.id] = digest
                        }
                        if (operationGeneration == generation) {
                            _state.value = _state.value.copy(
                                workCompleted = attempted,
                                workChecked = checked,
                            )
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val groups = verifiedGroups()
                publish(
                    "Hashed $checked of ${entries.size} selected same-size file(s); " +
                        "${groups.size} exact duplicate group(s) verified. Nothing was selected or deleted.",
                )
                val error = if (checked == 0) {
                    "None of the selected files could be read for hashing."
                } else {
                    null
                }
                onFinished(checked, groups.size, error)
            } catch (cancelled: CancellationException) {
                val groups = verifiedGroups()
                publish(
                    "Cancelled after hashing $checked of ${entries.size} selected same-size file(s); " +
                        "${groups.size} verified group(s) are shown for files already read. Nothing was selected or deleted.",
                )
                onFinished(checked, groups.size, "Hashing was cancelled before all files were checked.")
                throw cancelled
            } catch (failure: Exception) {
                val groups = verifiedGroups()
                publish(
                    "Partial result: hashed $checked of ${entries.size} selected same-size file(s); " +
                        "${groups.size} verified group(s). Nothing was selected or deleted.",
                )
                onFinished(
                    checked,
                    groups.size,
                    "Hashing stopped after $checked file(s): ${failure.message ?: "unexpected error"}.",
                )
            } finally {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        isWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        workChecked = null,
                    )
                }
            }
        }
    }

    /** Reads GPS tags from selected image candidates; it never edits files. */
    fun inspectSelectedImageMetadata(onFinished: (checked: Int, gpsTagged: Int, error: String?) -> Unit) {
        if (operationJob?.isActive == true) {
            onFinished(0, 0, "Another storage operation is already running.")
            return
        }
        val selected = _state.value.candidates.filter {
            it.uriString in _state.value.selectedUris &&
                it.name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
        }
        if (selected.isEmpty()) {
            _state.value = _state.value.copy(
                privacyFindings = emptyList(),
                privacyCheckStatus = null,
                privacyCheckError = "Select one or more image candidates first.",
            )
            onFinished(0, 0, "Select one or more image candidates first.")
            return
        }
        val generation = ++operationGeneration
        operationJob = viewModelScope.launch {
            var checked = 0
            val findings = mutableListOf<StoragePrivacyFinding>()
            _state.value = _state.value.copy(
                isWorking = true,
                workLabel = "Inspecting selected image EXIF",
                workCompleted = 0,
                workTotal = selected.size,
                workChecked = 0,
                privacyFindings = emptyList(),
                privacyCheckStatus = null,
                privacyCheckError = null,
            )
            try {
                withContext(Dispatchers.IO) {
                    selected.forEachIndexed { index, candidate ->
                        currentCoroutineContext().ensureActive()
                        val hasGps = inspectCandidateExif(candidate.uriString)
                        currentCoroutineContext().ensureActive()
                        if (hasGps != null) {
                            checked++
                            if (hasGps) findings += StoragePrivacyFinding(candidate.name, candidate.relativePath)
                        }
                        if (operationGeneration == generation) {
                            _state.value = _state.value.copy(
                                privacyFindings = findings.toList(),
                                workCompleted = index + 1,
                                workChecked = checked,
                            )
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val review = StorageMetadataReview.complete(selected.size, checked, findings.size)
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        privacyCheckStatus = review.summary,
                        privacyCheckError = review.error,
                        privacyFindings = findings.toList(),
                    )
                }
                onFinished(checked, findings.size, review.error)
            } catch (cancelled: CancellationException) {
                val review = StorageMetadataReview.cancelled(selected.size, checked, findings.size)
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        privacyCheckStatus = review.summary,
                        privacyCheckError = review.error,
                        privacyFindings = findings.toList(),
                    )
                }
                onFinished(checked, findings.size, review.error)
                throw cancelled
            } catch (failure: Exception) {
                val review = StorageMetadataReview.failed(
                    selected = selected.size,
                    checked = checked,
                    gpsTagged = findings.size,
                    message = failure.message,
                )
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        privacyCheckStatus = review.summary,
                        privacyCheckError = review.error,
                        privacyFindings = findings.toList(),
                    )
                }
                onFinished(checked, findings.size, review.error)
            } finally {
                if (operationGeneration == generation) {
                    _state.value = _state.value.copy(
                        isWorking = false,
                        workLabel = null,
                        workCompleted = 0,
                        workTotal = 0,
                        workChecked = null,
                    )
                }
            }
        }
    }

    private suspend fun inspectCandidateExif(uriString: String): Boolean? {
        val coroutineContext = currentCoroutineContext()
        coroutineContext.ensureActive()
        return try {
            val input = if (uriString.startsWith("/")) {
                File(uriString).inputStream()
            } else {
                context.contentResolver.openInputStream(uriString.toUri())
            } ?: return null
            input.use { source ->
                val cancellableInput = object : java.io.FilterInputStream(source) {
                    override fun read(): Int {
                        coroutineContext.ensureActive()
                        val value = super.read()
                        coroutineContext.ensureActive()
                        return value
                    }

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        coroutineContext.ensureActive()
                        val value = super.read(buffer, offset, length)
                        coroutineContext.ensureActive()
                        return value
                    }

                    override fun skip(count: Long): Long {
                        coroutineContext.ensureActive()
                        val value = super.skip(count)
                        coroutineContext.ensureActive()
                        return value
                    }
                }
                val exif = ExifGpsInspector.hasGpsCoordinates(cancellableInput)
                coroutineContext.ensureActive()
                exif
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun hashCandidate(uriString: String): String? {
        val digest = try {
            MessageDigest.getInstance("SHA-256")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        return try {
            currentCoroutineContext().ensureActive()
            if (uriString.startsWith("/")) {
                File(uriString).inputStream().use { input -> digest.updateStream(input) }
            } else {
                val input = context.contentResolver.openInputStream(uriString.toUri()) ?: return null
                input.use { digest.updateStream(it) }
            }
            currentCoroutineContext().ensureActive()
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun MessageDigest.updateStream(input: java.io.InputStream) {
        val coroutineContext = currentCoroutineContext()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            coroutineContext.ensureActive()
            if (read <= 0) break
            update(buffer, 0, read)
        }
    }

    fun prepareRestore(onReady: (IntentSender?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onReady(null, "System trash restore requires Android 11 or newer.")
            return
        }
        val candidates = _state.value.recentlyTrashedUris
        if (candidates.isEmpty()) {
            onReady(null, "No recent trash request is available to restore.")
            return
        }
        val plan = StorageTrashPlanner.planRestore(candidates)
        if (plan.eligible.isEmpty()) {
            onReady(
                null,
                plan.unsupportedReasons.values.firstOrNull()
                    ?: "None of the recent items can be restored through MediaStore.",
            )
            return
        }
        viewModelScope.launch {
            val states = withContext(Dispatchers.IO) { queryTrashStates(plan.eligible) }
            val outcome = StorageTrashPlanner.assessRestore(states)
            val verified = outcome.restorable
            if (verified.isEmpty()) {
                val details = buildList {
                    if (outcome.alreadyRestored.isNotEmpty()) {
                        add(
                            "${outcome.alreadyRestored.size} item(s) are no longer in the system trash; " +
                                "Android may have emptied or already restored them.",
                        )
                    }
                    if (outcome.unavailable.isNotEmpty()) {
                        add(
                            "${outcome.unavailable.size} item(s) are no longer in the system trash " +
                                "(expired, emptied, or removed).",
                        )
                    }
                    if (outcome.unknown.isNotEmpty()) {
                        add(
                            "${outcome.unknown.size} item(s) could not be verified and were left unchanged.",
                        )
                    }
                    if (plan.unsupported.isNotEmpty()) {
                        add(
                            "${plan.unsupported.size} recent item(s) come from providers that cannot be restored " +
                                "through MediaStore.",
                        )
                    }
                }.joinToString(" ")
                onReady(
                    null,
                    "Nothing could be restored. " + details.ifBlank { "No item is verifiable in the system trash." },
                )
                return@launch
            }
            val uris = verified.mapNotNull { value -> runCatching { value.toUri() }.getOrNull() }
            if (uris.isEmpty()) {
                onReady(null, "No recent item could be represented as a MediaStore URI. Nothing was changed.")
                return@launch
            }
            val sender = try {
                // The public SDK has no MediaStore.createRestoreRequest (verified
                // against the platform 37 android.jar). Android documents
                // createTrashRequest(..., false) as the restore request; it stages
                // the same user-confirmed PendingIntent.
                MediaStore.createTrashRequest(context.contentResolver, uris, false).intentSender
            } catch (security: SecurityException) {
                onReady(
                    null,
                    "Android denied the restore request (${security.message ?: "permission"}). " +
                        "Trash state was not changed.",
                )
                return@launch
            } catch (invalid: IllegalArgumentException) {
                onReady(
                    null,
                    "Android rejected the restore request as invalid or conflicted " +
                        "(${invalid.message ?: "invalid URI"}). Items may have been emptied, replaced, or " +
                        "already restored by another app. Nothing was changed.",
                )
                return@launch
            } catch (failure: Exception) {
                onReady(
                    null,
                    "Android could not prepare this restore request: ${failure.message ?: "unexpected error"}. " +
                        "Trash state was not changed.",
                )
                return@launch
            }
            _state.value = _state.value.copy(
                pendingRestoreUris = uris.map(Uri::toString),
            )
            val unrepresentable = verified.size - uris.size
            val parts = buildList {
                if (plan.unsupported.isNotEmpty()) {
                    add(
                        "${plan.unsupported.size} item(s) cannot be restored through MediaStore and were " +
                            "left unchanged; they are still listed.",
                    )
                }
                if (outcome.alreadyRestored.isNotEmpty()) {
                    add(
                        "${outcome.alreadyRestored.size} item(s) are no longer in the system trash " +
                            "(Android may have emptied or already restored them) and were left unchanged.",
                    )
                }
                if (outcome.unavailable.isNotEmpty()) {
                    add(
                        "${outcome.unavailable.size} item(s) are no longer in the system trash " +
                            "(expired, emptied, or removed) and cannot be restored.",
                    )
                }
                if (outcome.unknown.isNotEmpty()) {
                    add(
                        "${outcome.unknown.size} item(s) could not be verified in the system trash and were left unchanged.",
                    )
                }
                if (unrepresentable > 0) {
                    add("$unrepresentable item(s) could not be represented as MediaStore URIs and were left unchanged.")
                }
            }
            onReady(
                sender,
                if (parts.isNotEmpty()) {
                    "Restore covers ${uris.size} of ${candidates.size} recent item(s). " +
                        parts.joinToString(" ")
                } else {
                    null
                },
            )
        }
    }

    /**
     * Called only after Android returns RESULT_OK from the staged system dialog.
     * The dialog's acceptance is not treated as proof: each item is re-read from
     * MediaStore so a partial batch, a system-lagged trash write, an expired entry,
     * or an item restored elsewhere is reported instead of assumed.
     */
    fun onTrashCompleted(
        restoring: Boolean = false,
        onFinished: (notice: String?, partial: Boolean) -> Unit = { _, _ -> },
    ) {
        val pendingTrash = if (restoring) emptyList() else _state.value.pendingTrashUris
        val pendingRestore = if (restoring) _state.value.pendingRestoreUris else emptyList()
        val mediaByOriginal = if (restoring) emptyMap() else pendingTrashMediaByOriginal
        if (pendingTrash.isEmpty() && pendingRestore.isEmpty()) {
            // The process was recreated before the result arrived; nothing was kept
            // to verify, so no success may be claimed.
            onFinished(
                "Android returned a result after the app was restarted, so the staged request was lost. " +
                    "No change is reported; refresh the scan to confirm the current state.",
                false,
            )
            return
        }
        val previousTrash = _state.value.recentlyTrashedUris
        val stagedNotice = _state.value.trashNotice
        val acceptedAt = System.currentTimeMillis()
        if (!restoring) {
            pendingTrash.forEach { trashGrace[it] = acceptedAt }
        }
        viewModelScope.launch {
            val states = withContext(Dispatchers.IO) {
                queryTrashStates(if (restoring) pendingRestore else pendingTrash)
            }
            var notice: String? = null
            var partial = false
            val nextTrash: List<String>
            if (restoring) {
                val outcome = StorageTrashPlanner.assessRestore(states)
                val restored = outcome.alreadyRestored
                val unavailable = outcome.unavailable
                val stillTrashed = outcome.restorable
                val unknown = outcome.unknown
                val total = pendingRestore.size
                nextTrash = previousTrash.filterNot { it in restored.toSet() || it in unavailable.toSet() }
                partial = stillTrashed.isNotEmpty() || unknown.isNotEmpty()
                val parts = buildList {
                    if (restored.isNotEmpty()) {
                        add("${restored.size} of $total item(s) left the system trash; verify the files are intact.")
                    }
                    if (stillTrashed.isNotEmpty()) {
                        add("${stillTrashed.size} item(s) are still in the system trash and stay listed.")
                    }
                    if (unavailable.isNotEmpty()) {
                        add(
                            "${unavailable.size} item(s) were no longer available " +
                                "(expired or emptied by Android) and were removed from the recent list.",
                        )
                    }
                    if (unknown.isNotEmpty()) {
                        add("${unknown.size} item(s) could not be verified and stay listed.")
                    }
                }.joinToString(" ")
                notice = parts.ifBlank { null }
                if (stillTrashed.isNotEmpty() || unknown.isNotEmpty()) {
                    scheduleTrashRecheck()
                }
            } else {
                val outcome = StorageTrashPlanner.assessTrash(states)
                val confirmed = outcome.confirmed.toSet()
                val confirmedOriginals = mediaByOriginal
                    .filterValues { it.toString() in confirmed }
                    .keys
                nextTrash = (pendingTrash + previousTrash).distinct()
                partial = outcome.pending.isNotEmpty() || outcome.unavailable.isNotEmpty()
                val parts = buildList {
                    if (stagedNotice != null) add(stagedNotice)
                    if (outcome.confirmed.isNotEmpty()) {
                        add("${outcome.confirmed.size} of ${pendingTrash.size} requested item(s) are confirmed in the system trash.")
                    }
                    if (outcome.pending.isNotEmpty()) {
                        add(
                            "${outcome.pending.size} item(s) are not visible in the system trash yet; " +
                                "Android can lag and they remain selected.",
                        )
                    }
                    if (outcome.unavailable.isNotEmpty()) {
                        add(
                            "${outcome.unavailable.size} item(s) are no longer available and remain selected " +
                                "for review; they were not reported as deleted.",
                        )
                    }
                }.joinToString(" ")
                notice = parts.ifBlank { null }
                _state.value = _state.value.copy(
                    selectedUris = _state.value.selectedUris - confirmedOriginals,
                )
                if (outcome.pending.isNotEmpty() || outcome.unavailable.isNotEmpty()) {
                    scheduleTrashRecheck()
                }
            }
            settingsRepository.setStorageTrashUris(nextTrash)
            pendingTrashMediaByOriginal = emptyMap()
            deletionAuthorization = null
            _state.value = _state.value.copy(
                pendingTrashUris = emptyList(),
                pendingTrashOriginalUris = emptySet(),
                pendingRestoreUris = emptyList(),
                recentlyTrashedUris = nextTrash,
                trashNotice = notice,
                dryRun = null,
            )
            onFinished(notice, partial)
            rescanCurrentMode()
        }
    }

    /**
     * MediaStore can report the accepted batch before the trash rows are visible.
     * One bounded re-read reconciles the list without ever claiming success.
     */
    private fun scheduleTrashRecheck() {
        viewModelScope.launch {
            delay(TRASH_RECHECK_DELAY_MS)
            refreshRememberedTrash()
        }
    }

    /** A cancelled or denied system dialog changed nothing; drop the staged request state. */
    fun clearPendingTrash() {
        pendingTrashMediaByOriginal = emptyMap()
        _state.value = _state.value.copy(
            pendingTrashUris = emptyList(),
            pendingTrashOriginalUris = emptySet(),
            pendingRestoreUris = emptyList(),
        )
    }

    @Suppress("DEPRECATION")
    private fun resolveMediaUris(items: List<String>): Map<String, Uri> {
        val resolved = linkedMapOf<String, Uri>()
        items.forEach { item ->
            if (item.startsWith("content://media/")) {
                resolved[item] = item.toUri()
                return@forEach
            }
            if (!item.startsWith("/")) return@forEach
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            runCatching {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(item),
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        resolved[item] = ContentUris.withAppendedId(collection, cursor.getLong(0))
                    }
                }
            }
        }
        return resolved
    }

    private fun isAllFilesAccessGranted(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    private data class FoundFile(
        val uriString: String,
        val name: String,
        val relativePath: String,
        val sizeBytes: Long,
        val modifiedMillis: Long,
    )

    private data class ScanResult(
        val storage: StorageInfo?,
        val candidates: List<StorageCandidate>,
        val nomediaPresent: Boolean?,
        val truncated: Boolean,
        val error: String?,
    )

    private companion object {
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "tif", "tiff", "heic", "heif", "webp")
        const val MAX_DEPTH = 12
        const val MAX_FILES = 20_000
        const val MAX_VISITED = 40_000
        const val PROGRESS_ENTRY_INTERVAL = 250
        /** One bounded media pass; the UI always reports what was skipped. */
        const val MAX_MEDIA_INSPECTION_ITEMS = 200
        /** dHash Hamming distance kept deliberately tight; SIMILAR is never "identical". */
        const val SIMILARITY_HAMMING_THRESHOLD = 10
        const val LARGE_FILE_BYTES = 100L * 1024L * 1024L
        const val TRASH_GRACE_MS = 2L * 60L * 1000L
        const val TRASH_RECHECK_DELAY_MS = 4_000L
    }
}
