package com.privatefix.app.features.health

import android.app.ActivityManager
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatefix.app.core.audit.AuditHistory
import com.privatefix.app.core.audit.AuditNotifier
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.repositories.AuditRepository
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.data.repositories.ThermalRepository
import com.privatefix.app.domain.AuditCheckChange
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.GeneratedReport
import com.privatefix.app.domain.ReportGenerator
import com.privatefix.app.domain.diffReportChanges
import com.privatefix.app.domain.diffReports
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.ConnectivityTransportEntry
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.DiagnosticEngine
import com.privatefix.app.domain.diagnostics.DiagnosticThresholds
import com.privatefix.app.domain.diagnostics.PartialAuditState
import com.privatefix.app.domain.diagnostics.RamPressureSample
import com.privatefix.app.domain.diagnostics.StorageIoBenchmark
import com.privatefix.app.domain.diagnostics.ThermalHistoryEntry
import com.privatefix.app.domain.partialAuditJson
import com.privatefix.app.domain.toDigest
import com.privatefix.app.domain.toPartialAuditState
import com.privatefix.app.domain.isPartialAuditRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SystemAuditUiState(
    val snapshot: AuditSnapshot? = null,
    val checks: List<DiagnosticCheck> = emptyList(),
    val isRunning: Boolean = false,
    val lastRunMillis: Long? = null,
    val error: String? = null,
    val diagnosticThresholdsLoaded: Boolean = false,
    val diagnosticThresholds: DiagnosticThresholds = DiagnosticThresholds(),
    val auditProfile: AuditProfile = AuditProfile.FULL,
    val partialAudit: PartialAuditState? = null,
    val diff: AuditDiff? = null,
    val diffChanges: List<AuditCheckChange> = emptyList(),
    val previousRunMillis: Long? = null,
    val thermalHistory: List<ThermalHistoryEntry> = emptyList(),
    val ramTrend: List<RamPressureSample> = emptyList(),
    val transportLog: List<ConnectivityTransportEntry> = emptyList(),
    val storageBenchmark: StorageIoBenchmark? = null,
    // Navigation owns only this state object, so the screen receives the VM actions here.
    val onRunAudit: (AuditProfile) -> Unit = {},
    val onResumePartial: () -> Unit = {},
    val onDismissPartial: () -> Unit = {},
)

class SystemAuditViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val auditRepository = AuditRepository(appContext)
    private val historyRepository = HistoryRepository(appContext)
    private val settingsRepository = SettingsRepository(appContext)
    private val thermalRepository = ThermalRepository(appContext)
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var engine = DiagnosticEngine()

    private val _state = MutableStateFlow(
        SystemAuditUiState(
            onRunAudit = { profile -> startAudit(profile) },
            onResumePartial = { resumePartialAudit() },
            onDismissPartial = { dismissPartialAudit() },
        ),
    )
    val state: StateFlow<SystemAuditUiState> = _state.asStateFlow()

    val reports = historyRepository.observeReports().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val maintenanceActions = historyRepository.observeMaintenanceActions().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private var auditJob: Job? = null
    private val thresholdSaveMutex = Mutex()
    private var thresholdSaveJob: Job? = null
    private var thresholdsEdited = false
    private val diagnosticThresholdsReady = kotlinx.coroutines.CompletableDeferred<Unit>()

    init {
        // Idempotent, off-main-thread retention pass. It never deletes data: rows
        // move to the legacy archive so the active screens stay fast.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val months = settingsRepository.retentionMonths.first()
                historyRepository.archiveExpiredHistory(months = months)
            }
        }
    }

    init {
        viewModelScope.launch {
            val thresholds = runCatching { settingsRepository.settings.first().diagnosticThresholds }
                .getOrDefault(DiagnosticThresholds())
            if (!thresholdsEdited) {
                engine = DiagnosticEngine(thresholds)
                _state.update {
                    it.copy(
                        diagnosticThresholds = thresholds,
                        diagnosticThresholdsLoaded = true,
                    )
                }
            }
            diagnosticThresholdsReady.complete(Unit)
        }
    }

    init {
        observeThermalHistory()
        sampleRamPressureLoop()
        registerConnectivityLog()
        viewModelScope.launch { refreshResumableAudit() }
    }

    fun setDiagnosticThresholds(thresholds: DiagnosticThresholds) {
        if (!diagnosticThresholdsReady.isCompleted) return
        thresholdsEdited = true
        engine = DiagnosticEngine(thresholds)
        _state.update { it.copy(diagnosticThresholds = thresholds) }
        thresholdSaveJob = viewModelScope.launch {
            thresholdSaveMutex.withLock {
                settingsRepository.setDiagnosticThresholds(thresholds)
            }
        }
    }

    fun ensureLoaded() {
        if (_state.value.snapshot != null || auditJob?.isActive == true) return
        viewModelScope.launch {
            if (_state.value.partialAudit != null) return@launch
            val interval = runCatching { settingsRepository.autoAuditInterval.first() }
                .getOrDefault(AutoAuditInterval.OFF)
            if (interval == AutoAuditInterval.OFF) return@launch
            val lastRun = runCatching { settingsRepository.lastAuditRunMillis.first() }
                .getOrDefault(0L)
            if (System.currentTimeMillis() - lastRun >= interval.intervalMillis) {
                refresh()
            }
        }
    }

    /** Runs the currently selected profile. Defaults to Full on a fresh install. */
    fun refresh() {
        startAudit(_state.value.auditProfile)
    }

    private fun startAudit(profile: AuditProfile) {
        runAudit(profile, resumeFrom = null)
    }

    private fun resumePartialAudit() {
        val partial = _state.value.partialAudit ?: return
        runAudit(partial.profile, resumeFrom = partial)
    }

    private fun dismissPartialAudit() {
        val partial = _state.value.partialAudit ?: return
        viewModelScope.launch { markPartialDiscarded(partial) }
    }

    private fun runAudit(profile: AuditProfile, resumeFrom: PartialAuditState?) {
        if (auditJob?.isActive == true) return
        val partialToDiscard = if (resumeFrom == null) _state.value.partialAudit else null
        auditJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isRunning = true,
                    error = null,
                    auditProfile = profile,
                    storageBenchmark = null,
                    partialAudit = null,
                    checks = resumeFrom?.checks ?: it.checks,
                    lastRunMillis = resumeFrom?.startedAtMillis ?: it.lastRunMillis,
                )
            }
            diagnosticThresholdsReady.await()
            thresholdSaveJob?.join()

            val thresholds = runCatching { settingsRepository.settings.first().diagnosticThresholds }
                .getOrDefault(_state.value.diagnosticThresholds)
            val auditEngine = DiagnosticEngine(thresholds)
            engine = auditEngine

            partialToDiscard?.let { markPartialDiscarded(it) }
            val previousRun = AuditHistory.loadPreviousCompletedRun(
                history = historyRepository,
                excludeReportId = resumeFrom?.reportId,
            )
            val startedAt = resumeFrom?.startedAtMillis ?: System.currentTimeMillis()
            val completedCategories = resumeFrom?.completedCategories.orEmpty().toMutableSet()
            val collectedChecks = resumeFrom?.checks.orEmpty()
                .distinctBy { it.id }
                .toMutableList()
            var reportId = resumeFrom?.reportId

            if (reportId == null) {
                reportId = runCatching { historyRepository.insertReport(partialReportEntity(startedAt, profile)) }
                    .getOrNull()
            }

            try {
                val snapshot = withContext(Dispatchers.IO) { auditRepository.collect() }
                val pendingCategories = CheckCategory.entries.filter { category ->
                    category in profile.categories && category !in completedCategories
                }

                for (category in pendingCategories) {
                    val categoryChecks = withContext(Dispatchers.Default) {
                        auditEngine.evaluate(snapshot, setOf(category))
                    }
                    collectedChecks += categoryChecks
                    completedCategories += category
                    val savedPartial = persistPartial(
                        reportId = reportId,
                        startedAtMillis = startedAt,
                        profile = profile,
                        completedCategories = completedCategories,
                        checks = collectedChecks,
                        phase = "in_progress",
                    )
                    reportId = savedPartial?.reportId ?: reportId
                    _state.update {
                        it.copy(
                            checks = collectedChecks.toList(),
                            lastRunMillis = startedAt,
                        )
                    }
                }

                var storageBenchmark: StorageIoBenchmark? = null
                if (profile.includesStorageBenchmark) {
                    storageBenchmark = withContext(Dispatchers.IO) {
                        auditRepository.runStorageIoBenchmark()
                    }
                    _state.update { it.copy(storageBenchmark = storageBenchmark) }
                }

                val checks = collectedChecks.distinctBy { it.id }
                val report = ReportGenerator.generate(
                    snapshot = snapshot,
                    checks = checks,
                    createdAtMillis = System.currentTimeMillis(),
                    profile = profile,
                    scopeCategories = profile.categories,
                )
                persistFinalReport(reportId, report)

                val currentEntity = DiagnosticReportEntity(
                    createdAtMillis = report.createdAtMillis,
                    title = report.title,
                    overallStatus = report.overallStatus.name,
                    reportJson = report.json,
                    reportText = report.text,
                )
                val currentDigest = currentEntity.toDigest()
                val diff: AuditDiff? = if (previousRun != null && currentDigest != null) {
                    diffReports(previousRun.digest, currentDigest)
                } else {
                    null
                }
                val diffChanges: List<AuditCheckChange> =
                    if (previousRun != null && currentDigest != null) {
                        diffReportChanges(previousRun.digest, currentDigest)
                    } else {
                        emptyList()
                    }

                _state.update {
                    it.copy(
                        snapshot = snapshot,
                        checks = checks,
                        isRunning = false,
                        lastRunMillis = report.createdAtMillis,
                        error = null,
                        diagnosticThresholdsLoaded = true,
                        auditProfile = profile,
                        partialAudit = null,
                        diff = diff,
                        diffChanges = diffChanges,
                        previousRunMillis = previousRun?.timestampMillis,
                        storageBenchmark = storageBenchmark,
                    )
                }
                runCatching { settingsRepository.setLastAuditRunMillis(report.createdAtMillis) }
                AuditNotifier.notifyIfWorsened(
                    context = appContext,
                    checks = checks,
                    diff = diff,
                    hadPreviousRun = previousRun != null,
                )
            } catch (cancelled: CancellationException) {
                val persisted = withContext(NonCancellable) {
                    persistPartial(
                        reportId = reportId,
                        startedAtMillis = startedAt,
                        profile = profile,
                        completedCategories = completedCategories,
                        checks = collectedChecks,
                        phase = "cancelled",
                    )
                }
                _state.update {
                    it.copy(
                        isRunning = false,
                        error = "Audit cancelled; progress was saved and can be resumed.",
                        partialAudit = persisted ?: it.partialAudit,
                    )
                }
                throw cancelled
            } catch (error: Throwable) {
                val persisted = withContext(NonCancellable) {
                    persistPartial(
                        reportId = reportId,
                        startedAtMillis = startedAt,
                        profile = profile,
                        completedCategories = completedCategories,
                        checks = collectedChecks,
                        phase = "failed",
                    )
                }
                _state.update {
                    it.copy(
                        isRunning = false,
                        error = error.message ?: "Audit failed; partial progress was saved",
                        partialAudit = persisted ?: it.partialAudit,
                    )
                }
            }
        }
    }

    fun rerunCheck(checkId: String) {
        val snapshot = _state.value.snapshot ?: return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.Default) {
                engine.evaluateOne(snapshot, checkId)
            } ?: return@launch
            _state.update { current ->
                current.copy(
                    checks = current.checks.map { check ->
                        if (check.id == checkId) updated else check
                    },
                )
            }
        }
    }

    fun recordMaintenanceAction(actionId: String, title: String, detail: String, result: String) {
        viewModelScope.launch {
            historyRepository.insertMaintenanceAction(
                MaintenanceActionEntity(
                    performedAtMillis = System.currentTimeMillis(),
                    actionId = actionId,
                    title = title,
                    detail = detail,
                    result = result,
                ),
            )
        }
    }

    fun clearLocalHistory() {
        viewModelScope.launch {
            historyRepository.clearSessions()
            historyRepository.clearCapacitySamples()
            historyRepository.clearReports()
            historyRepository.clearMaintenanceActions()
            historyRepository.clearBatterySamples()
            historyRepository.clearBatteryStats()
            _state.update {
                it.copy(
                    snapshot = null,
                    checks = emptyList(),
                    isRunning = false,
                    lastRunMillis = null,
                    error = null,
                    partialAudit = null,
                    diff = null,
                    diffChanges = emptyList(),
                    previousRunMillis = null,
                    storageBenchmark = null,
                )
            }
        }
    }

    override fun onCleared() {
        networkCallback?.let { callback ->
            connectivityManager?.let { manager ->
                runCatching { manager.unregisterNetworkCallback(callback) }
            }
        }
        networkCallback = null
        super.onCleared()
    }

    // ---- Live passive observations -------------------------------------------------

    private fun observeThermalHistory() {
        viewModelScope.launch {
            thermalRepository.observeThermalInfo().collect { info ->
                val entry = ThermalHistoryEntry(
                    timestampMillis = System.currentTimeMillis(),
                    level = info.level,
                    severity = info.severity,
                    isSupported = info.isSupported,
                )
                _state.update { current ->
                    val last = current.thermalHistory.lastOrNull()
                    if (last != null && last.level == entry.level &&
                        last.isSupported == entry.isSupported
                    ) {
                        current
                    } else {
                        current.copy(
                            thermalHistory = (current.thermalHistory + entry)
                                .takeLast(MAX_THERMAL_ENTRIES),
                        )
                    }
                }
            }
        }
    }

    private fun sampleRamPressureLoop() {
        viewModelScope.launch {
            while (isActive) {
                sampleRamPressure()
                delay(RAM_SAMPLE_INTERVAL_MILLIS)
            }
        }
    }

    private fun sampleRamPressure() {
        val activityManager = appContext.getSystemService(ActivityManager::class.java) ?: return
        val memoryInfo = ActivityManager.MemoryInfo()
        runCatching { activityManager.getMemoryInfo(memoryInfo) }.onSuccess {
            if (memoryInfo.totalMem <= 0L) return@onSuccess
            val sample = RamPressureSample(
                timestampMillis = System.currentTimeMillis(),
                availableBytes = memoryInfo.availMem,
                totalBytes = memoryInfo.totalMem,
                lowMemory = memoryInfo.lowMemory,
                thresholdBytes = memoryInfo.threshold,
            )
            _state.update { current ->
                current.copy(
                    ramTrend = (current.ramTrend + sample).takeLast(MAX_RAM_SAMPLES),
                )
            }
        }
    }

    private fun registerConnectivityLog() {
        val manager = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                recordConnectivity(manager, network, "Network available", capabilities = null)
            }

            override fun onLost(network: Network) {
                recordConnectivity(manager, network, "Network lost", capabilities = null)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                recordConnectivity(
                    manager,
                    network,
                    "Capabilities changed",
                    capabilities = networkCapabilities,
                )
            }
        }
        if (runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess) {
            networkCallback = callback
            recordConnectivity(manager, manager.activeNetwork, "Current network", capabilities = null)
        }
    }

    private fun recordConnectivity(
        manager: ConnectivityManager,
        network: Network?,
        cause: String,
        capabilities: NetworkCapabilities?,
    ) {
        val caps = capabilities ?: network?.let { active ->
            runCatching { manager.getNetworkCapabilities(active) }.getOrNull()
        }
        val transports = buildList {
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) add("Wi-Fi")
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("Cellular")
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("Ethernet")
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) add("VPN")
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true) add("Bluetooth")
        }
        val entry = ConnectivityTransportEntry(
            timestampMillis = System.currentTimeMillis(),
            transports = transports,
            validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                ?.let { notMetered -> !notMetered },
            vpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            cause = cause,
        )
        _state.update { current ->
            val last = current.transportLog.lastOrNull()
            val unchanged = last != null &&
                last.transports == entry.transports &&
                last.validated == entry.validated &&
                last.metered == entry.metered &&
                last.vpnActive == entry.vpnActive &&
                last.cause == entry.cause
            if (unchanged) {
                current
            } else {
                current.copy(
                    transportLog = (current.transportLog + entry)
                        .takeLast(MAX_TRANSPORT_ENTRIES),
                )
            }
        }
    }

    // ---- Persistence helpers ------------------------------------------------------

    private fun isPartialReport(report: DiagnosticReportEntity): Boolean =
        report.isPartialAuditRecord()

    private fun partialReportEntity(
        startedAtMillis: Long,
        profile: AuditProfile,
    ): DiagnosticReportEntity = DiagnosticReportEntity(
        createdAtMillis = startedAtMillis,
        title = "Phone Monitor audit · in progress",
        overallStatus = CheckStatus.UNKNOWN.name,
        reportJson = partialAuditJson(
            startedAtMillis = startedAtMillis,
            profile = profile,
            completedCategories = emptySet(),
            checks = emptyList(),
            phase = "in_progress",
        ),
        reportText = "Audit in progress. Missing categories and evidence are not inferred.",
    )

    private suspend fun persistPartial(
        reportId: Long?,
        startedAtMillis: Long,
        profile: AuditProfile,
        completedCategories: Set<CheckCategory>,
        checks: List<DiagnosticCheck>,
        phase: String,
    ): PartialAuditState? {
        val title = if (phase == "in_progress") {
            "Phone Monitor audit · in progress"
        } else {
            "Phone Monitor audit · partial"
        }
        val uniqueChecks = checks.distinctBy { it.id }
        val entity = DiagnosticReportEntity(
            id = reportId ?: 0L,
            createdAtMillis = startedAtMillis,
            title = title,
            overallStatus = CheckStatus.UNKNOWN.name,
            reportJson = partialAuditJson(
                startedAtMillis = startedAtMillis,
                profile = profile,
                completedCategories = completedCategories,
                checks = uniqueChecks,
                phase = phase,
            ),
            reportText = buildString {
                append("Partial ${profile.label.lowercase()} audit. ")
                append("${uniqueChecks.size} checks collected across ")
                append("${completedCategories.size} categories. ")
                append(
                    when (phase) {
                        "cancelled" -> "The audit was cancelled."
                        "failed" -> "The audit failed before completion."
                        else -> "The audit is still in progress."
                    },
                )
                append(" Resume to collect the remaining categories; unavailable evidence is never inferred.")
            },
        )
        val savedId = if (reportId != null) {
            val updated = runCatching { historyRepository.updateReport(entity) }.getOrDefault(0)
            if (updated > 0) reportId else runCatching {
                historyRepository.insertReport(entity.copy(id = 0L))
            }.getOrNull()
        } else {
            runCatching { historyRepository.insertReport(entity.copy(id = 0L)) }.getOrNull()
        } ?: return null

        return PartialAuditState(
            reportId = savedId,
            startedAtMillis = startedAtMillis,
            profile = profile,
            completedCategories = completedCategories,
            checks = uniqueChecks,
            phase = phase,
        )
    }

    private suspend fun persistFinalReport(reportId: Long?, report: GeneratedReport) {
        val entity = DiagnosticReportEntity(
            id = reportId ?: 0L,
            createdAtMillis = report.createdAtMillis,
            title = report.title,
            overallStatus = report.overallStatus.name,
            reportJson = report.json,
            reportText = report.text,
        )
        if (reportId != null) {
            val updated = runCatching { historyRepository.updateReport(entity) }.getOrDefault(0)
            if (updated > 0) return
        }
        runCatching { historyRepository.insertReport(entity.copy(id = 0L)) }
    }

    private suspend fun markPartialDiscarded(partial: PartialAuditState) {
        runCatching {
            historyRepository.reportById(partial.reportId)?.let { current ->
                historyRepository.updateReport(
                    current.copy(
                        title = "Phone Monitor audit · discarded partial",
                        reportJson = partialAuditJson(
                            startedAtMillis = partial.startedAtMillis,
                            profile = partial.profile,
                            completedCategories = partial.completedCategories,
                            checks = partial.checks,
                            phase = "discarded",
                        ),
                        reportText = "Partial audit discarded. Collected evidence remains in history but is no longer resumable.",
                    ),
                )
            }
        }
        _state.update { current ->
            if (current.partialAudit?.reportId == partial.reportId) {
                current.copy(partialAudit = null)
            } else {
                current
            }
        }
    }

    private suspend fun refreshResumableAudit() {
        if (auditJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val candidate = runCatching {
            val reports = historyRepository.allReports()
            val latestCompletedMillis = reports
                .filterNot { report -> isPartialReport(report) }
                .maxOfOrNull { report -> report.createdAtMillis }
            reports.asSequence()
                .mapNotNull { report -> report.toPartialAuditState() }
                .filter { partial ->
                    partial.isResumable &&
                        now - partial.startedAtMillis <= RESUME_WINDOW_MILLIS &&
                        (latestCompletedMillis == null ||
                            partial.startedAtMillis > latestCompletedMillis)
                }
                .maxByOrNull { partial -> partial.startedAtMillis }
        }.getOrNull()
        _state.update { current ->
            if (current.isRunning) current else current.copy(partialAudit = candidate)
        }
    }

    private suspend fun notifyIfWorsened(
        checks: List<DiagnosticCheck>,
        diff: AuditDiff?,
        hadPreviousRun: Boolean,
    ) {
        AuditNotifier.notifyIfWorsened(appContext, checks, diff, hadPreviousRun)
    }

    private companion object {
        const val MAX_THERMAL_ENTRIES = 40
        const val MAX_RAM_SAMPLES = 40
        const val MAX_TRANSPORT_ENTRIES = 40
        const val RAM_SAMPLE_INTERVAL_MILLIS = 15_000L
        const val RESUME_WINDOW_MILLIS = 7L * 24L * 60L * 60L * 1000L
    }
}
