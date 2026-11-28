package com.privatefix.app.features.diagnostics

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.ActiveChargingSession
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatterySample
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.DeviceInfo
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.models.ThermalInfo
import com.privatefix.app.data.models.batteryPowerWatts
import com.privatefix.app.data.models.signedBatteryPowerWatts
import com.privatefix.app.core.notifications.NotificationCenter
import com.privatefix.app.core.session.ChargingSessionTracker
import com.privatefix.app.core.session.SessionReading
import com.privatefix.app.data.repositories.BatteryRepository
import com.privatefix.app.data.repositories.DeviceInfoRepository
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.data.repositories.StorageRepository
import com.privatefix.app.data.repositories.ThermalRepository
import com.privatefix.app.domain.DeviceHealthEvaluator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeviceDiagnosticsUiState(
    val battery: BatteryInfo? = null,
    val thermal: ThermalInfo? = null,
    val storage: StorageInfo? = null,
    val device: DeviceInfo? = null,
    val batteryStatus: DiagnosticStatus = DiagnosticStatus.NOT_AVAILABLE,
    val temperatureStatus: DiagnosticStatus = DiagnosticStatus.NOT_AVAILABLE,
    val thermalStatus: DiagnosticStatus = DiagnosticStatus.NOT_AVAILABLE,
    val storageStatus: DiagnosticStatus = DiagnosticStatus.NOT_AVAILABLE,
    val overallStatus: DiagnosticStatus = DiagnosticStatus.NOT_AVAILABLE,
    val findings: List<String> = emptyList(),
    val lastUpdatedEpochMillis: Long? = null,
    val isScanning: Boolean = true,
    val storageError: String? = null,
)

private sealed interface StorageReadResult {
    data object Loading : StorageReadResult
    data class Success(val storage: StorageInfo) : StorageReadResult
    data class Failure(val message: String) : StorageReadResult
}

class DeviceDiagnosticsViewModel(application: Application) : AndroidViewModel(application) {

    private val batteryRepository = BatteryRepository(application.applicationContext)
    private val thermalRepository = ThermalRepository(application.applicationContext)
    private val storageRepository = StorageRepository(application.applicationContext)
    private val deviceInfoRepository = DeviceInfoRepository(application.applicationContext)
    private val historyRepository = HistoryRepository(application.applicationContext)
    private val settingsRepository = SettingsRepository(application.applicationContext)
    private val notificationCenter = NotificationCenter(application.applicationContext)
    private var lowBatteryNotified = false
    private var chargingCompleteNotified = false
    private val sessionTracker = ChargingSessionTracker.get(application.applicationContext)

    private val storageResult = MutableStateFlow<StorageReadResult>(StorageReadResult.Loading)
    private val manualDeviceInfo = MutableStateFlow<DeviceInfo?>(null)
    private val polledDeviceInfo: StateFlow<DeviceInfo?> = flow {
        while (true) {
            emit(
                runCatching {
                    withContext(Dispatchers.IO) { deviceInfoRepository.readDeviceInfo() }
                }.getOrNull(),
            )
            delay(DEVICE_POLL_INTERVAL_MILLIS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val deviceInfo: Flow<DeviceInfo?> =
        combine(polledDeviceInfo, manualDeviceInfo) { polled, manual -> polled ?: manual }
    private val lastUpdated = MutableStateFlow<Long?>(null)

    private val batteryInfo = batteryRepository.observeBatteryInfo()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var refreshJob: Job? = null

    val uiState: StateFlow<DeviceDiagnosticsUiState> = combine(
        batteryInfo,
        thermalRepository.observeThermalInfo(),
        storageResult,
        deviceInfo,
        lastUpdated,
    ) { battery, thermal, storageRead, device, updatedAt ->
        val storage = (storageRead as? StorageReadResult.Success)?.storage
        val assessment = DeviceHealthEvaluator.evaluate(battery, thermal, storage)

        DeviceDiagnosticsUiState(
            battery = battery,
            thermal = thermal,
            storage = storage,
            device = device,
            batteryStatus = assessment.batteryStatus,
            temperatureStatus = assessment.temperatureStatus,
            thermalStatus = thermal?.severity ?: DiagnosticStatus.NOT_AVAILABLE,
            storageStatus = assessment.storageStatus,
            overallStatus = assessment.overallStatus,
            findings = assessment.findings,
            lastUpdatedEpochMillis = updatedAt,
            isScanning = storageRead is StorageReadResult.Loading,
            storageError = (storageRead as? StorageReadResult.Failure)?.message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DeviceDiagnosticsUiState(isScanning = true),
    )

    init {
        refresh()
    }

    /**
     * Sampled once per second only while the trend screen collects it. The current
     * is read on each tick because ACTION_BATTERY_CHANGED does not fire every second.
     */
    val batterySamples: StateFlow<List<BatterySample>> = flow {
        while (true) {
            val info = batteryInfo.value
            if (info != null) {
                val current = withContext(Dispatchers.Default) {
                    batteryRepository.readCurrentNowMicroAmps()
                } ?: info.currentMicroAmps
                emit(
                    BatterySample(
                        timestampMillis = System.currentTimeMillis(),
                        percentage = info.percentage,
                        currentMicroAmps = current,
                        voltageMillivolts = info.voltageMillivolts,
                        temperatureCelsius = info.temperatureCelsius?.toFloat(),
                        powerWatts = signedBatteryPowerWatts(current, info.voltageMillivolts, info.status),
                    ),
                )
            }
            delay(SAMPLE_INTERVAL_MILLIS)
        }
    }
        .scan(emptyList<BatterySample>()) { history, sample ->
            (history + sample).takeLast(MAX_SAMPLES)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val sessions = historyRepository.observeSessions().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val capacitySamples = historyRepository.observeCapacitySamples().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val batteryStatsBuckets = flow {
        // Deferred until the history screen subscribes: opening Room and backfilling
        // buckets no longer happens during app startup.
        historyRepository.ensureBatteryStatsFromRaw()
        emitAll(historyRepository.observeBatteryStatsBuckets())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val storedSamples = settingsRepository.rawRetentionDays
        .flatMapLatest { days ->
            historyRepository.observeBatterySamplesSince(
                System.currentTimeMillis() - days * DAY_MILLIS,
            )
        }
        .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    /**
     * Persists one aggregate battery sample per minute while the app is visible.
     * Retention is seven days; this is not a per-second database log.
     */
    val persistedSampleTracking: StateFlow<Unit> = flow {
        var lastPruneAtMillis = 0L
        while (true) {
            val info = batteryInfo.value
            if (info != null) {
                val current = withContext(Dispatchers.Default) {
                    batteryRepository.readCurrentNowMicroAmps()
                } ?: info.currentMicroAmps
                val now = System.currentTimeMillis()
                val result = historyRepository.insertBatterySampleThrottled(
                    BatterySampleEntity(
                        timestampMillis = now,
                        percentage = info.percentage,
                        currentMicroAmps = current,
                        voltageMillivolts = info.voltageMillivolts,
                        temperatureCelsius = info.temperatureCelsius?.toFloat(),
                        powerWatts = signedBatteryPowerWatts(current, info.voltageMillivolts, info.status),
                    ),
                )
                if (result.newMonth) {
                    val enabled = runCatching { settingsRepository.notificationsEnabled.first() }
                        .getOrDefault(false)
                    if (enabled) {
                        notificationCenter.notifyMonthlyBatterySummary()
                    }
                }
                if (now - lastPruneAtMillis > PRUNE_INTERVAL_MILLIS) {
                    lastPruneAtMillis = now
                    val days = runCatching { settingsRepository.rawRetentionDays.first() }
                        .getOrDefault(7)
                    historyRepository.pruneBatterySamples(now - days * DAY_MILLIS)
                }
            }
            emit(Unit)
            delay(PERSIST_SAMPLE_INTERVAL_MILLIS)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Unit,
    )

    /**
     * Feeds the process-wide tracker every 10 seconds while Battery Lab observes
     * telemetry. The foreground service feeds the same tracker so a session also
     * continues while the UI is closed.
     */
    val sessionTracking: StateFlow<ActiveChargingSession?> = flow {
        while (true) {
            val info = batteryInfo.value
            if (info != null) {
                maybeNotifyBatteryTemperature(info)
                maybeNotifyBatteryAlerts(info)
                val current = withContext(Dispatchers.Default) {
                    batteryRepository.readCurrentNowMicroAmps()
                } ?: info.currentMicroAmps
                sessionTracker.feed(
                    SessionReading(
                        timestampMillis = System.currentTimeMillis(),
                        percentage = info.percentage,
                        currentMicroAmps = current,
                        voltageMillivolts = info.voltageMillivolts,
                        temperatureCelsius = info.temperatureCelsius?.toFloat(),
                        status = info.status,
                        source = info.chargingSource,
                        chargeCounterMicroAmpHours = info.chargeCounterMicroAmpHours,
                        visible = true,
                    ),
                )
            }
            emit(sessionTracker.active.value)
            delay(SESSION_SAMPLE_INTERVAL_MILLIS)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = sessionTracker.active.value,
    )

    private suspend fun maybeNotifyBatteryAlerts(info: BatteryInfo) {
        val enabled = runCatching { settingsRepository.notificationsEnabled.first() }
            .getOrDefault(false)
        if (!enabled) return
        val percentage = info.percentage ?: return
        if (percentage <= 20 && info.status == com.privatefix.app.data.models.BatteryStatus.DISCHARGING) {
            if (!lowBatteryNotified) {
                lowBatteryNotified = true
                notificationCenter.notifyLowBattery(percentage)
            }
        } else if (percentage > 25) {
            lowBatteryNotified = false
        }
        val charging = info.status == com.privatefix.app.data.models.BatteryStatus.FULL ||
            (percentage >= 100 && info.chargingSource != com.privatefix.app.data.models.ChargingSource.NONE)
        if (charging && !chargingCompleteNotified) {
            chargingCompleteNotified = true
            notificationCenter.notifyChargingComplete(percentage)
        } else if (info.chargingSource == com.privatefix.app.data.models.ChargingSource.NONE) {
            chargingCompleteNotified = false
        }
    }

    private suspend fun maybeNotifyBatteryTemperature(info: BatteryInfo) {
        val temperature = info.temperatureCelsius ?: return
        if (temperature < DeviceHealthEvaluator.BATTERY_TEMPERATURE_WARNING_C) return
        val enabled = runCatching { settingsRepository.notificationsEnabled.first() }
            .getOrDefault(false)
        if (enabled) {
            notificationCenter.notifyBatteryTemperature(temperature)
        }
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            storageResult.value = StorageReadResult.Loading

            manualDeviceInfo.value = runCatching {
                withContext(Dispatchers.IO) { deviceInfoRepository.readDeviceInfo() }
            }.getOrNull()

            val storageOutcome = runCatching {
                withContext(Dispatchers.IO) { storageRepository.readStorageInfo() }
            }
            storageResult.value = storageOutcome.fold(
                onSuccess = { StorageReadResult.Success(it) },
                onFailure = { StorageReadResult.Failure("Storage information is unavailable.") },
            )
            lastUpdated.value = System.currentTimeMillis()

            // A refresh snapshot has no observed charge window. Do not record a
            // capacity sample here; session-end samples require a meaningful delta.
        }
    }

    private companion object {
        const val SAMPLE_INTERVAL_MILLIS = 1_000L
        const val DEVICE_POLL_INTERVAL_MILLIS = 2_000L
        const val SESSION_SAMPLE_INTERVAL_MILLIS = 10_000L
        const val PERSIST_SAMPLE_INTERVAL_MILLIS = 60_000L
        const val PRUNE_INTERVAL_MILLIS = 60L * 60L * 1000L
        const val DAY_MILLIS = 24L * 60L * 60L * 1000L
        const val MAX_SAMPLES = 300
    }
}
