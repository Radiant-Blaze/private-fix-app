package com.privatefix.app.features.network

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatefix.app.core.usage.AppInsightsPreferences
import com.privatefix.app.core.usage.UsageAccess
import com.privatefix.app.data.models.AppNetworkUsageReport
import com.privatefix.app.data.repositories.AppResourceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NetworkUsageUiState(
    val enabled: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val report: AppNetworkUsageReport? = null,
    val error: String? = null,
)

/**
 * Network-only companion to App Insights. It obeys the same opt-in and Usage Access
 * gate and never queries on the main thread.
 */
class NetworkUsageViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = AppResourceRepository(appContext)
    private val preferences = AppInsightsPreferences(appContext)

    private val _state = MutableStateFlow(
        NetworkUsageUiState(
            enabled = preferences.isEnabled(),
            usageAccessGranted = preferences.isEnabled() && UsageAccess.isGranted(appContext),
        ),
    )
    val state: StateFlow<NetworkUsageUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        refresh()
    }

    fun onResumed() {
        val enabled = preferences.isEnabled()
        val granted = enabled && UsageAccess.isGranted(appContext)
        val previouslyGranted = _state.value.usageAccessGranted
        if (!enabled || !granted) {
            loadJob?.cancel()
            loadJob = null
            _state.update {
                it.copy(
                    enabled = enabled,
                    usageAccessGranted = granted,
                    loading = false,
                    loaded = false,
                    report = null,
                    error = null,
                )
            }
            return
        }
        _state.update { it.copy(enabled = true, usageAccessGranted = true) }
        val current = _state.value
        if (!previouslyGranted || (!current.loaded && !current.loading)) {
            refresh()
        }
    }

    fun refresh() {
        val enabled = preferences.isEnabled()
        val granted = enabled && UsageAccess.isGranted(appContext)
        if (!enabled || !granted) {
            loadJob?.cancel()
            loadJob = null
            _state.update {
                it.copy(
                    enabled = enabled,
                    usageAccessGranted = granted,
                    loading = false,
                    loaded = false,
                    report = null,
                    error = null,
                )
            }
            return
        }

        loadJob?.cancel()
        _state.update {
            it.copy(
                enabled = true,
                usageAccessGranted = true,
                loading = true,
                error = null,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val report = repository.readNetworkUsageReport(windowDays = NETWORK_WINDOW_DAYS)
                _state.update {
                    it.copy(loading = false, loaded = true, report = report, error = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update {
                    it.copy(
                        loading = false,
                        loaded = true,
                        error = failure.message ?: "Per-app traffic could not be read.",
                    )
                }
            }
        }
    }

    fun openUsageAccessSettings(): Boolean = UsageAccess.openSettings(appContext)

    companion object {
        const val NETWORK_WINDOW_DAYS = AppResourceRepository.DEFAULT_NETWORK_WINDOW_DAYS
    }
}
