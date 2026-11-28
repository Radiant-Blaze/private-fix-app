package com.privatefix.app.features.reports

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import com.privatefix.app.data.backup.BackupBundle
import com.privatefix.app.data.backup.CsvBackup
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DAY_MILLIS = 24L * 60L * 60L * 1_000L

/** Date buckets offered by the archive toolbar. Labels are user-visible contract. */
enum class LegacyDateFilter(val label: String) {
    ALL("All time"),
    LAST_30_DAYS("Last 30 days"),
    LAST_YEAR("Last 12 months"),
    OLDER("Older than 12 months"),
}

/**
 * One immutable snapshot of the archive toolbar. It is the only input to the
 * in-memory filter applied on top of the Room [androidx.paging.PagingSource], so
 * search, date and status semantics are identical for every loaded page.
 */
data class LegacyArchiveFilters(
    val query: String = "",
    val dateFilter: LegacyDateFilter = LegacyDateFilter.ALL,
    val statusFilter: String = "ALL",
    val nowMillis: Long = System.currentTimeMillis(),
)

internal fun ArchivedDiagnosticReportEntity.matches(filters: LegacyArchiveFilters): Boolean {
    val query = filters.query
    val matchesQuery = query.isBlank() ||
        title.contains(query, ignoreCase = true) ||
        overallStatus.contains(query, ignoreCase = true) ||
        reportText.contains(query, ignoreCase = true)
    val cutoff = when (filters.dateFilter) {
        LegacyDateFilter.ALL -> Long.MIN_VALUE
        LegacyDateFilter.LAST_30_DAYS -> filters.nowMillis - 30L * DAY_MILLIS
        LegacyDateFilter.LAST_YEAR, LegacyDateFilter.OLDER -> filters.nowMillis - 365L * DAY_MILLIS
    }
    val matchesDate = when (filters.dateFilter) {
        LegacyDateFilter.ALL -> true
        LegacyDateFilter.LAST_30_DAYS, LegacyDateFilter.LAST_YEAR -> createdAtMillis >= cutoff
        LegacyDateFilter.OLDER -> createdAtMillis < cutoff
    }
    val matchesStatus = filters.statusFilter == "ALL" ||
        overallStatus.equals(filters.statusFilter, ignoreCase = true)
    return matchesQuery && matchesDate && matchesStatus
}

internal fun ArchivedMaintenanceActionEntity.matches(filters: LegacyArchiveFilters): Boolean {
    val query = filters.query
    val matchesQuery = query.isBlank() ||
        title.contains(query, ignoreCase = true) ||
        detail.contains(query, ignoreCase = true) ||
        actionId.contains(query, ignoreCase = true) ||
        result.contains(query, ignoreCase = true)
    val cutoff = when (filters.dateFilter) {
        LegacyDateFilter.ALL -> Long.MIN_VALUE
        LegacyDateFilter.LAST_30_DAYS -> filters.nowMillis - 30L * DAY_MILLIS
        LegacyDateFilter.LAST_YEAR, LegacyDateFilter.OLDER -> filters.nowMillis - 365L * DAY_MILLIS
    }
    val matchesDate = when (filters.dateFilter) {
        LegacyDateFilter.ALL -> true
        LegacyDateFilter.LAST_30_DAYS, LegacyDateFilter.LAST_YEAR -> performedAtMillis >= cutoff
        LegacyDateFilter.OLDER -> performedAtMillis < cutoff
    }
    return matchesQuery && matchesDate
}

data class LegacyHistoryUiState(
    val totalReports: Int = 0,
    val totalActions: Int = 0,
    val isLoading: Boolean = true,
    val error: String? = null,
)

class LegacyHistoryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = HistoryRepository(application.applicationContext)
    private val settings = SettingsRepository(application.applicationContext)
    private val resolver = application.contentResolver

    private val _state = MutableStateFlow(LegacyHistoryUiState())
    val state: StateFlow<LegacyHistoryUiState> = _state.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val retentionMonths: StateFlow<Int> = settings.retentionMonths.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 12,
    )

    private val filters = MutableStateFlow(LegacyArchiveFilters())

    // The Pager is cached once and reused for every filter emission. Changing a
    // filter therefore re-filters already-loaded pages immediately instead of
    // creating a new PagingSource; Room invalidation still refreshes it after
    // archive/restore/delete/clear.
    private val reportPaging = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = PAGE_SIZE,
            enablePlaceholders = false,
        ),
        pagingSourceFactory = repository::archivedReportsPagingSource,
    ).flow.cachedIn(viewModelScope)

    private val actionPaging = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = PAGE_SIZE,
            enablePlaceholders = false,
        ),
        pagingSourceFactory = repository::archivedActionsPagingSource,
    ).flow.cachedIn(viewModelScope)

    val reportPages: Flow<PagingData<ArchivedDiagnosticReportEntity>> =
        filters.flatMapLatest { snapshot ->
            reportPaging.map { data -> data.filter { report -> report.matches(snapshot) } }
        }

    val actionPages: Flow<PagingData<ArchivedMaintenanceActionEntity>> =
        filters.flatMapLatest { snapshot ->
            actionPaging.map { data -> data.filter { action -> action.matches(snapshot) } }
        }

    private var loading = false

    init {
        refresh()
    }

    /** Search text from the archive toolbar. A blank query shows every row. */
    fun setQuery(query: String) {
        filters.update { it.copy(query = query, nowMillis = System.currentTimeMillis()) }
    }

    fun setDateFilter(dateFilter: LegacyDateFilter) {
        filters.update { it.copy(dateFilter = dateFilter, nowMillis = System.currentTimeMillis()) }
    }

    /** [statusFilter] is "ALL" or one of the stored report status names. */
    fun setStatusFilter(statusFilter: String) {
        filters.update { it.copy(statusFilter = statusFilter) }
    }

    /** Restores a saved toolbar in one emission instead of three paging restarts. */
    fun applyFilters(query: String, dateFilter: LegacyDateFilter, statusFilter: String) {
        filters.update {
            it.copy(
                query = query,
                dateFilter = dateFilter,
                statusFilter = statusFilter,
                nowMillis = System.currentTimeMillis(),
            )
        }
    }

    fun refresh() {
        if (loading) return
        loading = true
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            runCatching {
                val months = settings.retentionMonths.first()
                repository.archiveExpiredHistory(months = months)
                loadCounts()
            }.onSuccess { loaded ->
                _state.value = loaded
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = error.message ?: "Could not load legacy history",
                    )
                }
            }
            loading = false
        }
    }

    fun setRetentionMonths(months: Int) {
        if (months !in RETENTION_OPTIONS) return
        viewModelScope.launch {
            settings.setRetentionMonths(months)
            refresh()
            _message.value = "Retention set to $months months"
        }
    }

    fun restoreReport(archiveId: Long) {
        viewModelScope.launch {
            val restored = runCatching { repository.restoreArchivedReport(archiveId) }.getOrNull()
            _message.value = if (restored == null) {
                "Restore failed"
            } else {
                "Report restored to active history"
            }
        }
    }

    fun restoreAction(archiveId: Long) {
        viewModelScope.launch {
            val restored = runCatching { repository.restoreArchivedAction(archiveId) }.getOrNull()
            _message.value = if (restored == null) {
                "Restore failed"
            } else {
                "Repair action restored to active history"
            }
        }
    }

    suspend fun exportCsv(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val reports = repository.allArchivedReports()
            val actions = repository.allArchivedMaintenanceActions()
            val bundle = BackupBundle(
                samples = emptyList(),
                sessions = emptyList(),
                capacities = emptyList(),
                archivedReports = reports,
                archivedMaintenanceActions = actions,
            )
            resolver.openOutputStream(uri)?.use { output ->
                output.writer(Charsets.UTF_8).use { writer -> CsvBackup.write(bundle, writer) }
            } != null
        }.getOrDefault(false)
    }

    fun deleteSelected(reportIds: Set<Long>, actionIds: Set<Long>) {
        viewModelScope.launch {
            val deleted = runCatching {
                repository.deleteArchivedReports(reportIds) +
                    repository.deleteArchivedMaintenanceActions(actionIds)
            }.getOrDefault(0)
            refresh()
            _message.value = "Deleted $deleted archived item(s)"
        }
    }

    fun clearArchive() {
        viewModelScope.launch {
            val deleted = runCatching { repository.clearArchive() }.getOrDefault(0)
            refresh()
            _message.value = "Cleared $deleted archived item(s)"
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private suspend fun loadCounts(): LegacyHistoryUiState = LegacyHistoryUiState(
        totalReports = repository.countArchivedReports(),
        totalActions = repository.countArchivedMaintenanceActions(),
        isLoading = false,
        error = null,
    )

    companion object {
        const val PAGE_SIZE = 50
        val RETENTION_OPTIONS = listOf(6, 12, 24, 36)
    }
}
