package com.privatefix.app.features.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatefix.app.data.backup.BackupPreview
import com.privatefix.app.data.backup.BackupRepository
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.SettingsSnapshot
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.repositories.NotificationChannelKind
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.core.audit.AuditScheduler
import com.privatefix.app.core.utils.TimeFormatPreferences
import com.privatefix.app.core.notifications.NotificationQuietHoursPolicy
import com.privatefix.app.core.notifications.QuietHoursException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application.applicationContext)
    private val backupRepository = BackupRepository(application.applicationContext)

    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage: StateFlow<String?> = _backupMessage.asStateFlow()

    data class PreviewState(
        val uri: Uri,
        val preview: BackupPreview,
        val checksumVerified: Boolean?,
    )

    private val _importPreview = MutableStateFlow<PreviewState?>(null)
    val importPreview: StateFlow<PreviewState?> = _importPreview.asStateFlow()

    private val _pendingBackup = MutableStateFlow<BackupRepository.BackupCandidate?>(null)
    val pendingBackup: StateFlow<BackupRepository.BackupCandidate?> = _pendingBackup.asStateFlow()

    private val _manualRestoreOffer = MutableStateFlow(false)
    val manualRestoreOffer: StateFlow<Boolean> = _manualRestoreOffer.asStateFlow()

    val storageTreeSelected: StateFlow<Boolean> = repository.storageTreeUri
        .map { !it.isNullOrBlank() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val settings: StateFlow<SettingsSnapshot> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsSnapshot(),
    )

    val amoledDark: StateFlow<Boolean> = repository.amoledDark.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val highContrast: StateFlow<Boolean> = repository.highContrast.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val reducedMotion: StateFlow<Boolean> = repository.reducedMotion.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val colorBlindSafeStatus: StateFlow<Boolean> = repository.colorBlindSafeStatus.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = true,
    )

    val tourCompleted: StateFlow<Boolean> = repository.tourCompleted.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val notificationChannels: StateFlow<Map<NotificationChannelKind, Boolean>> =
        repository.notificationChannels.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap(),
        )

    val quietHourExceptions: StateFlow<Set<String>> = repository.quietHourExceptions.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QuietHoursException.defaults,
    )

    val snoozeUntilMillis: StateFlow<Long> = repository.snoozeUntilMillis.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 0L,
    )

    init {
        // Best-effort daily snapshot so a reinstall can be restored from shared storage.
        viewModelScope.launch {
            runCatching { backupRepository.autoExportIfDue() }
        }
        // One process-wide clock format for every displayed timestamp.
        viewModelScope.launch {
            repository.timeFormatMode.collect { mode ->
                TimeFormatPreferences.configure(getApplication<Application>(), mode)
            }
        }
    }

    fun exportBackup() {
        viewModelScope.launch {
            val result = backupRepository.export()
            _backupMessage.value = result.fold(
                onSuccess = { "Backup saved to Documents/PhoneMonitor" },
                onFailure = { it.message ?: "Backup failed" },
            )
        }
    }

    /** Read-only preview used by the Settings import action. */
    fun previewImport(uri: Uri) {
        // Drop any earlier preview so a failed read can never be confirmed later.
        _importPreview.value = null
        viewModelScope.launch {
            _backupMessage.value = "Reading backup…"
            backupRepository.preview(uri).fold(
                onSuccess = { preview ->
                    if (preview.preview.total == 0) {
                        _backupMessage.value = "No readable backup rows"
                    } else {
                        _importPreview.value = PreviewState(uri, preview.preview, preview.checksumVerified)
                        _backupMessage.value = null
                    }
                },
                onFailure = { _backupMessage.value = it.message ?: "Backup preview failed" },
            )
        }
    }

    fun confirmImport() {
        val pending = _importPreview.value ?: return
        _importPreview.value = null
        importBackup(pending.uri)
    }

    fun cancelImport() {
        _importPreview.value = null
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val result = backupRepository.import(uri)
            _manualRestoreOffer.value = false
            repository.setManualRestoreOfferDismissed(true)
            _backupMessage.value = result.fold(
                onSuccess = { counts ->
                    buildString {
                        append(
                            if (counts.imported > 0) "Restored ${counts.imported} rows"
                            else "No history rows",
                        )
                        if (counts.settingsApplied) append(" · settings applied")
                        if (counts.conflicts > 0) append(" · ${counts.conflicts} conflicts skipped")
                        if (counts.skipped > 0) append(" · ${counts.skipped} skipped")
                    }
                },
                onFailure = { it.message ?: "Import failed" },
            )
        }
    }

    /** Offers the newest backup file when this install has no local history yet. */
    fun checkForBackupOnFreshInstall() {
        viewModelScope.launch {
            // On normal launches the setup checklist is already dismissed; skip Room
            // counts and the MediaStore query entirely.
            val setupDismissed = runCatching { repository.setupChecklistDismissed.first() }
                .getOrDefault(false)
            if (setupDismissed) return@launch
            if (backupRepository.hasLocalHistory()) return@launch
            val candidate = backupRepository.latestBackup()
            if (candidate == null) {
                // Scoped storage hides the backup folder after a reinstall, so offer the
                // system file picker instead of querying Documents silently.
                val offered = runCatching { repository.manualRestoreOfferDismissed.first() }
                    .getOrDefault(false)
                if (!offered) _manualRestoreOffer.value = true
                return@launch
            }
            val dismissed = runCatching { repository.dismissedBackupFile.first() }.getOrNull()
            if (candidate.displayName == dismissed) return@launch
            _pendingBackup.value = candidate
        }
    }

    fun dismissManualRestoreOffer() {
        _manualRestoreOffer.value = false
        viewModelScope.launch { repository.setManualRestoreOfferDismissed(true) }
    }

    fun dismissBackupPrompt() {
        val candidate = _pendingBackup.value ?: return
        _pendingBackup.value = null
        viewModelScope.launch { repository.setDismissedBackupFile(candidate.displayName) }
    }

    fun restorePendingBackup() {
        val candidate = _pendingBackup.value ?: return
        _pendingBackup.value = null
        // Show the same read-only preview/confirm step as the file picker so the
        // auto-detected backup cannot be restored without seeing duplicates and
        // conflicts first.
        previewImport(candidate.uri)
    }

    fun markSetupChecklistDismissed() {
        viewModelScope.launch { repository.setSetupChecklistDismissed(true) }
    }

    fun markTourCompleted() {
        viewModelScope.launch { repository.setTourCompleted(true) }
    }

    fun setAmoledDark(enabled: Boolean) {
        viewModelScope.launch { repository.setAmoledDark(enabled) }
    }

    fun setHighContrast(enabled: Boolean) {
        viewModelScope.launch { repository.setHighContrast(enabled) }
    }

    fun setReducedMotion(enabled: Boolean) {
        viewModelScope.launch { repository.setReducedMotion(enabled) }
    }

    fun snoozeNotifications(hours: Long = 1L) {
        val until = System.currentTimeMillis() + hours.coerceIn(1L, 24L) * 60L * 60L * 1000L
        NotificationQuietHoursPolicy.configureSnooze(until)
        viewModelScope.launch { repository.setSnoozeUntil(until) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            repository.setDynamicColor(enabled)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotificationsEnabled(enabled)
        }
    }

    fun setPersistentBatteryNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setPersistentBatteryNotificationEnabled(enabled)
        }
    }

    fun markNotificationPermissionPrompted() {
        viewModelScope.launch {
            repository.markNotificationPermissionPrompted()
        }
    }

    fun setRawRetentionDays(days: Int) {
        viewModelScope.launch { repository.setRawRetentionDays(days) }
    }
    fun setQuietHours(enabled: Boolean, startMinute: Int, endMinute: Int) {
        viewModelScope.launch { repository.setQuietHours(enabled, startMinute, endMinute) }
    }
    fun setStorageZeroByteThresholdKb(kilobytes: Int) {
        viewModelScope.launch { repository.setStorageZeroByteThresholdKb(kilobytes) }
    }


    fun setBackgroundHistoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setBackgroundHistoryEnabled(enabled)
        }
    }

    fun markBatteryOptimizationPromptShown() {
        viewModelScope.launch {
            repository.markBatteryOptimizationPromptShown()
        }
    }

    fun setAutoAuditInterval(interval: AutoAuditInterval) {
        viewModelScope.launch {
            repository.setAutoAuditInterval(interval)
            // Keep WorkManager in step even when the settings screen is the only
            // entry point in this process; the unique name makes this idempotent.
            AuditScheduler.sync(getApplication<Application>(), interval)
        }
    }

    fun setAutoBackupInterval(interval: AutoBackupInterval) {
        viewModelScope.launch {
            repository.setAutoBackupInterval(interval)
        }
    }

    fun setNotificationFocus(focus: NotificationFocus) {
        viewModelScope.launch {
            repository.setNotificationFocus(focus)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            repository.setThemeMode(mode)
        }
    }
}
