package com.privatefix.app.data.repositories

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.Preferences
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.SettingsSnapshot
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.models.StorageScanInterval
import com.privatefix.app.data.models.StorageSpaceSample
import com.privatefix.app.data.models.TimeFormatMode
import com.privatefix.app.domain.StorageExclusions
import com.privatefix.app.domain.StorageFilter
import com.privatefix.app.domain.StoragePreset
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.DiagnosticThresholds
import com.privatefix.app.domain.diagnostics.FindingAcknowledgment
import com.privatefix.app.domain.diagnostics.IgnoredFinding
import com.privatefix.app.domain.diagnostics.acknowledgeFinding as captureFindingAcknowledgment
import com.privatefix.app.domain.diagnostics.ignoreFinding as captureIgnoredFinding
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "phone_monitor_settings")

/**
 * In-app notification categories. Every value is a pure preference key: delivery is
 * gated in [com.privatefix.app.core.notifications.NotificationCenter] and nothing is
 * uploaded. Unknown names read as enabled so older installs keep current behavior.
 */
enum class NotificationChannelKind(val key: String, val label: String, val description: String) {
    AUDIT("audit", "Audit results", "Audit complete and findings that need review."),
    CHARGING("charging", "Charging sessions", "A saved charging session."),
    TEMPERATURE("temperature", "Battery temperature", "Battery sensor crossed the advisory temperature."),
    BATTERY_ALERTS("battery_alerts", "Battery alerts", "Low battery, charging complete, and your battery-level alert."),
    MONTHLY_BATTERY("monthly_battery", "Monthly battery summary", "A new monthly summary is ready."),
    MONITOR("monitor", "Monitor status", "The optional foreground monitor was stopped."),
    STORAGE_SCAN("storage_scan", "Scheduled storage scan", "A background scan found files to review. Nothing is deleted."),
}

/** Upper bound shared by the store and the Settings history card. */
const val NOTIFICATION_HISTORY_LIMIT = 40

/** One bounded, local-only entry in the optional in-app notification history. */
data class NotificationHistoryRecord(
    val timestampMillis: Long,
    val channel: NotificationChannelKind,
    val title: String,
    val text: String,
)

/** Upper bound for named Storage Care filter presets kept in DataStore. */
const val STORAGE_FILTER_PRESET_LIMIT = 20

/** Upper bound for persisted finding acknowledgments kept in DataStore. */
const val FINDING_ACKNOWLEDGMENT_LIMIT = 100

/** Upper bound for persisted ignored findings kept in DataStore. */
const val FINDING_IGNORE_LIMIT = 100

/**
 * A named Storage Care category/review-preset combination persisted in DataStore.
 * It only narrows or selects candidates for review; it never deletes anything.
 */
data class StorageFilterPreset(
    val id: String,
    val name: String,
    val reason: CandidateReason?,
    val preset: StoragePreset?,
) {
    /** Mirror of Storage Care's session filter so callers can apply the preset directly. */
    fun toFilter(): StorageFilter = StorageFilter(reason = reason, preset = preset)
}

class SettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val themeMode: Flow<ThemeMode> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            preferences[THEME_MODE]
                ?.let { stored -> ThemeMode.entries.firstOrNull { it.name == stored } }
                ?: ThemeMode.SYSTEM
        }

    val dynamicColor: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[DYNAMIC_COLOR] ?: false }

    val timeFormatMode: Flow<TimeFormatMode> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            preferences[TIME_FORMAT_MODE]
                ?.let { stored -> TimeFormatMode.entries.firstOrNull { it.name == stored } }
                ?: TimeFormatMode.SYSTEM
        }

    val storageTreeUri: Flow<String?> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[STORAGE_TREE_URI] }

    val pendingFullScan: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[PENDING_FULL_SCAN] ?: false }

    val notificationsEnabled: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[NOTIFICATIONS_ENABLED] ?: false }

    val persistentBatteryNotificationEnabled: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[PERSISTENT_BATTERY_NOTIFICATION] ?: false }

    val notificationPermissionPrompted: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[NOTIFICATION_PERMISSION_PROMPTED] ?: false }

    val notificationFocus: Flow<NotificationFocus> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            preferences[NOTIFICATION_FOCUS]
                ?.let { stored -> NotificationFocus.entries.firstOrNull { it.name == stored } }
                ?: NotificationFocus.BATTERY
        }

    val monitorHeartbeatMillis: Flow<Long> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[MONITOR_HEARTBEAT_MILLIS] ?: 0L }

    val monitorStopReason: Flow<String?> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[MONITOR_STOP_REASON] }

    val autoBackupInterval: Flow<AutoBackupInterval> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            preferences[AUTO_BACKUP_INTERVAL]
                ?.let { stored -> AutoBackupInterval.entries.firstOrNull { it.name == stored } }
                ?: AutoBackupInterval.DAILY
        }

    val retentionMonths: Flow<Int> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> (preferences[RETENTION_MONTHS] ?: 12L).toInt() }

    val lastBackupExportMillis: Flow<Long> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[LAST_BACKUP_EXPORT_MILLIS] ?: 0L }

    val storageLargeFileMb: Flow<Int> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> (preferences[STORAGE_LARGE_FILE_MB] ?: 100L).toInt() }

    val storageOldFileDays: Flow<Int> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> (preferences[STORAGE_OLD_FILE_DAYS] ?: 90L).toInt() }
    val storageZeroByteThresholdKb: Flow<Int> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> (preferences[STORAGE_ZERO_BYTE_THRESHOLD_KB] ?: 0L).toInt() }

    /** Persistent protected folders/exclusions; never deleted from and never scanned into results. */
    val storageProtectedFolders: Flow<List<String>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            decodeStringList(preferences[STORAGE_PROTECTED_FOLDERS], StorageExclusions.LIMIT)
        }

    val storageScheduledScanInterval: Flow<StorageScanInterval> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            preferences[STORAGE_SCHEDULED_SCAN_INTERVAL]
                ?.let { stored -> StorageScanInterval.entries.firstOrNull { it.name == stored } }
                ?: StorageScanInterval.OFF
        }

    /** Last completed Storage Care scan, manual or scheduled; suppresses duplicate notifications. */
    val lastStorageScanMillis: Flow<Long> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[LAST_STORAGE_SCAN_MILLIS] ?: 0L }

    val storageTrashUris: Flow<List<String>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decodeStringList(preferences[STORAGE_TRASH_URIS]) }

    val storageSpaceSamples: Flow<List<StorageSpaceSample>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decodeStorageSpaceSamples(preferences[STORAGE_SPACE_SAMPLES]) }

    val storageFilterPresets: Flow<List<StorageFilterPreset>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decodeStorageFilterPresets(preferences[STORAGE_FILTER_PRESETS]) }

    val pendingStorageFilterPresetId: Flow<String?> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[PENDING_STORAGE_FILTER_PRESET_ID] }

    /** Validated filter of the last applied preset, or null when none is pending. */
    val appliedStorageFilter: Flow<StorageFilter?> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            val id = preferences[PENDING_STORAGE_FILTER_PRESET_ID] ?: return@map null
            decodeStorageFilterPresets(preferences[STORAGE_FILTER_PRESETS])
                .firstOrNull { it.id == id }
                ?.toFilter()
        }

    val acknowledgedFindings: Flow<List<FindingAcknowledgment>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decodeAcknowledgedFindings(preferences[ACKNOWLEDGED_FINDINGS]) }

    /** Findings the user chose to hide; callers must still compare the observed fingerprint. */
    val ignoredFindings: Flow<List<IgnoredFinding>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decodeIgnoredFindings(preferences[IGNORED_FINDINGS]) }

    val rawRetentionDays: Flow<Int> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> (preferences[RAW_RETENTION_DAYS] ?: 7L).toInt() }

    val backgroundHistoryEnabled: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[BACKGROUND_HISTORY_ENABLED] ?: false }

    val batteryOptimizationPromptShown: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[BATTERY_OPTIM_PROMPT_SHOWN] ?: false }

    val autoAuditInterval: Flow<AutoAuditInterval> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            preferences[AUTO_AUDIT_INTERVAL]
                ?.let { stored -> AutoAuditInterval.entries.firstOrNull { it.name == stored } }
                ?: AutoAuditInterval.OFF
        }

    val lastAuditRunMillis: Flow<Long> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[LAST_AUDIT_RUN_MILLIS] ?: 0L }

    val dismissedBackupFile: Flow<String?> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[DISMISSED_BACKUP_FILE] }

    val setupChecklistDismissed: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[SETUP_CHECKLIST_DISMISSED] ?: false }

    val manualRestoreOfferDismissed: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[MANUAL_RESTORE_OFFER_DISMISSED] ?: false }

    val amoledDark: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[AMOLED_DARK] ?: false }

    val highContrast: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[HIGH_CONTRAST] ?: false }

    val reducedMotion: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[REDUCED_MOTION] ?: false }

    val colorBlindSafeStatus: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[COLOR_BLIND_SAFE_STATUS] ?: true }

    val tourCompleted: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[TOUR_COMPLETED] ?: false }

    val notificationChannels: Flow<Map<NotificationChannelKind, Boolean>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            NotificationChannelKind.entries.associateWith { kind ->
                preferences[channelPreferenceKey(kind)] ?: true
            }
        }

    val notificationHistoryEnabled: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[NOTIFICATION_HISTORY_ENABLED] ?: false }

    val notificationHistory: Flow<List<NotificationHistoryRecord>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decodeNotificationHistory(preferences[NOTIFICATION_HISTORY]) }

    val snoozeUntilMillis: Flow<Long> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[SNOOZE_UNTIL_MILLIS] ?: 0L }

    val batteryAlertLevelPercent: Flow<Int> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> (preferences[BATTERY_ALERT_LEVEL_PERCENT] ?: 0L).toInt() }

    val quietHourExceptions: Flow<Set<String>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            val raw = preferences[QUIET_HOUR_EXCEPTIONS]
            val parsed = decodeStringSet(raw)
                .filter { it in QUIET_HOUR_EXCEPTION_KEYS }
                .toSet()
            // Absent key keeps the previous behavior; an explicit empty value means
            // the user turned every exception off.
            if (raw == null) DEFAULT_QUIET_HOUR_EXCEPTIONS else parsed
        }

    /**
     * Single read used by the activity. One collector means one DataStore emission
     * and one recomposition wave at startup instead of six.
     */
    val settings: Flow<SettingsSnapshot> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences ->
            SettingsSnapshot(
                themeMode = preferences[THEME_MODE]
                    ?.let { stored -> ThemeMode.entries.firstOrNull { it.name == stored } }
                    ?: ThemeMode.SYSTEM,
                dynamicColor = preferences[DYNAMIC_COLOR] ?: false,
                notificationsEnabled = preferences[NOTIFICATIONS_ENABLED] ?: false,
                persistentBatteryNotificationEnabled =
                    preferences[PERSISTENT_BATTERY_NOTIFICATION] ?: false,
                notificationPermissionPrompted =
                    preferences[NOTIFICATION_PERMISSION_PROMPTED] ?: false,
                notificationFocus = preferences[NOTIFICATION_FOCUS]
                    ?.let { stored -> NotificationFocus.entries.firstOrNull { it.name == stored } }
                    ?: NotificationFocus.BATTERY,
                quietHoursEnabled = preferences[QUIET_HOURS_ENABLED] ?: false,
                quietHoursStartMinutes =
                    (preferences[QUIET_HOURS_START_MINUTES] ?: (22L * 60L)).toInt(),
                quietHoursEndMinutes =
                    (preferences[QUIET_HOURS_END_MINUTES] ?: (7L * 60L)).toInt(),
                storageZeroByteThresholdKb =
                    (preferences[STORAGE_ZERO_BYTE_THRESHOLD_KB] ?: 0L).toInt(),
                storageLargeFileMb = (preferences[STORAGE_LARGE_FILE_MB] ?: 100L).toInt(),
                storageOldFileDays = (preferences[STORAGE_OLD_FILE_DAYS] ?: 90L).toInt(),
                backgroundHistoryEnabled = preferences[BACKGROUND_HISTORY_ENABLED] ?: false,
                rawRetentionDays = (preferences[RAW_RETENTION_DAYS] ?: 7L).toInt(),
                batteryOptimizationPromptShown = preferences[BATTERY_OPTIM_PROMPT_SHOWN] ?: false,
                autoAuditInterval = preferences[AUTO_AUDIT_INTERVAL]
                    ?.let { stored -> AutoAuditInterval.entries.firstOrNull { it.name == stored } }
                    ?: AutoAuditInterval.OFF,
                setupChecklistDismissed = preferences[SETUP_CHECKLIST_DISMISSED] ?: false,
                autoBackupInterval = preferences[AUTO_BACKUP_INTERVAL]
                    ?.let { stored -> AutoBackupInterval.entries.firstOrNull { it.name == stored } }
                    ?: AutoBackupInterval.DAILY,
                diagnosticThresholds = readDiagnosticThresholds(preferences),
                loaded = true,
            )
        }

    suspend fun setSetupChecklistDismissed(dismissed: Boolean) {
        dataStore.edit { preferences ->
            preferences[SETUP_CHECKLIST_DISMISSED] = dismissed
        }
    }

    suspend fun setAmoledDark(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[AMOLED_DARK] = enabled }
    }

    suspend fun setHighContrast(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[HIGH_CONTRAST] = enabled }
    }

    suspend fun setReducedMotion(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[REDUCED_MOTION] = enabled }
    }

    suspend fun setColorBlindSafeStatus(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[COLOR_BLIND_SAFE_STATUS] = enabled }
    }

    suspend fun setTourCompleted(completed: Boolean) {
        dataStore.edit { preferences -> preferences[TOUR_COMPLETED] = completed }
    }

    suspend fun setNotificationChannelEnabled(
        kind: NotificationChannelKind,
        enabled: Boolean,
    ) {
        dataStore.edit { preferences -> preferences[channelPreferenceKey(kind)] = enabled }
    }

    suspend fun setNotificationHistoryEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[NOTIFICATION_HISTORY_ENABLED] = enabled
            // Turning the opt-in off removes the entries instead of keeping stale data.
            if (!enabled) preferences.remove(NOTIFICATION_HISTORY)
        }
    }

    suspend fun clearNotificationHistory() {
        dataStore.edit { preferences -> preferences.remove(NOTIFICATION_HISTORY) }
    }

    /** Appends one entry only while the opt-in is on, dropping the oldest past the cap. */
    suspend fun appendNotificationHistory(record: NotificationHistoryRecord) {
        if (record.title.isBlank() || record.timestampMillis <= 0L) return
        dataStore.edit { preferences ->
            if (preferences[NOTIFICATION_HISTORY_ENABLED] != true) return@edit
            val entries = decodeNotificationHistory(preferences[NOTIFICATION_HISTORY])
                .toMutableList()
            if (entries.any { it.timestampMillis == record.timestampMillis && it.title == record.title }) {
                return@edit
            }
            entries += record
            while (entries.size > NOTIFICATION_HISTORY_LIMIT) entries.removeAt(0)
            preferences[NOTIFICATION_HISTORY] = encodeNotificationHistory(entries)
        }
    }

    suspend fun setSnoozeUntil(millis: Long) {
        dataStore.edit { preferences ->
            if (millis <= System.currentTimeMillis()) preferences.remove(SNOOZE_UNTIL_MILLIS)
            else preferences[SNOOZE_UNTIL_MILLIS] = millis
        }
    }

    suspend fun clearSnooze() {
        dataStore.edit { preferences -> preferences.remove(SNOOZE_UNTIL_MILLIS) }
    }

    /** Zero disables the alert; otherwise only 5% steps in 5..50 are accepted. */
    suspend fun setBatteryAlertLevelPercent(percent: Int) {
        if (percent != 0 && percent !in 5..50) return
        if (percent != 0 && percent % 5 != 0) return
        dataStore.edit { preferences ->
            preferences[BATTERY_ALERT_LEVEL_PERCENT] = percent.toLong()
        }
    }

    suspend fun setQuietHourExceptions(keys: Set<String>) {
        val cleaned = keys.filter { it in QUIET_HOUR_EXCEPTION_KEYS }.toSet()
        dataStore.edit { preferences ->
            preferences[QUIET_HOUR_EXCEPTIONS] = cleaned.joinToString(",")
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun setPendingFullScan(pending: Boolean) {
        dataStore.edit { preferences ->
            preferences[PENDING_FULL_SCAN] = pending
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setPersistentBatteryNotificationEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PERSISTENT_BATTERY_NOTIFICATION] = enabled
        }
    }

    suspend fun markNotificationPermissionPrompted() {
        dataStore.edit { preferences ->
            preferences[NOTIFICATION_PERMISSION_PROMPTED] = true
        }
    }

    suspend fun setNotificationFocus(focus: NotificationFocus) {
        dataStore.edit { preferences ->
            preferences[NOTIFICATION_FOCUS] = focus.name
        }
    }

    suspend fun setQuietHours(enabled: Boolean, startMinute: Int, endMinute: Int) {
        if (
            startMinute !in 0 until 1440 ||
            endMinute !in 0 until 1440 ||
            startMinute == endMinute
        ) return
        dataStore.edit { preferences ->
            preferences[QUIET_HOURS_ENABLED] = enabled
            preferences[QUIET_HOURS_START_MINUTES] = startMinute.toLong()
            preferences[QUIET_HOURS_END_MINUTES] = endMinute.toLong()
        }
    }

    suspend fun setStorageLargeFileMb(megabytes: Int) {
        if (megabytes !in setOf(50, 100, 250, 500)) return
        dataStore.edit { preferences -> preferences[STORAGE_LARGE_FILE_MB] = megabytes.toLong() }
    }

    suspend fun setStorageZeroByteThresholdKb(kilobytes: Int) {
        if (kilobytes !in setOf(0, 1, 10)) return
        dataStore.edit { preferences ->
            preferences[STORAGE_ZERO_BYTE_THRESHOLD_KB] = kilobytes.toLong()
        }
    }



    suspend fun setTimeFormatMode(mode: TimeFormatMode) {
        dataStore.edit { preferences -> preferences[TIME_FORMAT_MODE] = mode.name }
    }

    suspend fun setStorageOldFileDays(days: Int) {
        if (days !in setOf(30, 90, 180, 365)) return
        dataStore.edit { preferences -> preferences[STORAGE_OLD_FILE_DAYS] = days.toLong() }
    }

    /**
     * Adds one protected folder/path. Returns false for blank, duplicate or
     * over-limit values so the UI can explain the rejection.
     */
    suspend fun addStorageProtectedFolder(value: String): Boolean {
        val normalized = StorageExclusions.normalize(value) ?: return false
        var added = false
        dataStore.edit { preferences ->
            val existing = decodeStringList(
                preferences[STORAGE_PROTECTED_FOLDERS],
                StorageExclusions.LIMIT,
            )
            if (existing.size >= StorageExclusions.LIMIT) return@edit
            if (existing.any { it.equals(normalized, ignoreCase = true) }) return@edit
            preferences[STORAGE_PROTECTED_FOLDERS] =
                JSONArray(existing + normalized).toString()
            added = true
        }
        return added
    }

    suspend fun removeStorageProtectedFolder(value: String) {
        val normalized = StorageExclusions.normalize(value) ?: return
        dataStore.edit { preferences ->
            val remaining = decodeStringList(
                preferences[STORAGE_PROTECTED_FOLDERS],
                StorageExclusions.LIMIT,
            ).filterNot { it.equals(normalized, ignoreCase = true) }
            if (remaining.isEmpty()) {
                preferences.remove(STORAGE_PROTECTED_FOLDERS)
            } else {
                preferences[STORAGE_PROTECTED_FOLDERS] = JSONArray(remaining).toString()
            }
        }
    }

    suspend fun setStorageScheduledScanInterval(interval: StorageScanInterval) {
        dataStore.edit { preferences ->
            if (interval == StorageScanInterval.OFF) {
                preferences.remove(STORAGE_SCHEDULED_SCAN_INTERVAL)
            } else {
                preferences[STORAGE_SCHEDULED_SCAN_INTERVAL] = interval.name
            }
        }
    }

    suspend fun setLastStorageScanMillis(millis: Long) {
        dataStore.edit { preferences -> preferences[LAST_STORAGE_SCAN_MILLIS] = millis }
    }

    suspend fun setStorageTrashUris(uris: List<String>) {
        val cleaned = uris.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .toList()
            .takeLast(MAX_TRASH_URIS)
        dataStore.edit { preferences -> preferences[STORAGE_TRASH_URIS] = JSONArray(cleaned).toString() }
    }

    /**
     * Saves a named preset, replacing a preset with the same name (case-insensitive) and
     * keeping its id. Rejects blank names, empty filters and a full preset list.
     */
    suspend fun saveStorageFilterPreset(
        name: String,
        reason: CandidateReason?,
        preset: StoragePreset?,
    ): Boolean {
        val cleanedName = name.trim().take(MAX_PRESET_NAME_LENGTH)
        if (cleanedName.isEmpty() || (reason == null && preset == null)) return false
        var saved = false
        dataStore.edit { preferences ->
            val existing = decodeStorageFilterPresets(preferences[STORAGE_FILTER_PRESETS]).toMutableList()
            val index = existing.indexOfFirst { it.name.equals(cleanedName, ignoreCase = true) }
            if (index < 0 && existing.size >= STORAGE_FILTER_PRESET_LIMIT) return@edit
            val record = if (index >= 0) {
                existing[index].copy(name = cleanedName, reason = reason, preset = preset)
            } else {
                StorageFilterPreset(
                    id = newPresetId(existing),
                    name = cleanedName,
                    reason = reason,
                    preset = preset,
                )
            }
            if (index >= 0) existing[index] = record else existing += record
            preferences[STORAGE_FILTER_PRESETS] = encodeStorageFilterPresets(existing)
            saved = true
        }
        return saved
    }

    suspend fun deleteStorageFilterPreset(id: String) {
        dataStore.edit { preferences ->
            val remaining = decodeStorageFilterPresets(preferences[STORAGE_FILTER_PRESETS])
                .filterNot { it.id == id }
            if (remaining.isEmpty()) {
                preferences.remove(STORAGE_FILTER_PRESETS)
            } else {
                preferences[STORAGE_FILTER_PRESETS] = encodeStorageFilterPresets(remaining)
            }
            if (preferences[PENDING_STORAGE_FILTER_PRESET_ID] == id) {
                preferences.remove(PENDING_STORAGE_FILTER_PRESET_ID)
            }
        }
    }

    suspend fun clearStorageFilterPresets() {
        dataStore.edit { preferences ->
            preferences.remove(STORAGE_FILTER_PRESETS)
            preferences.remove(PENDING_STORAGE_FILTER_PRESET_ID)
        }
    }

    /** Marks a stored preset for Storage Care to consume; no file is touched here. */
    suspend fun applyStorageFilterPreset(id: String) {
        dataStore.edit { preferences ->
            val exists = decodeStorageFilterPresets(preferences[STORAGE_FILTER_PRESETS])
                .any { it.id == id }
            if (exists) preferences[PENDING_STORAGE_FILTER_PRESET_ID] = id
        }
    }

    suspend fun clearAppliedStorageFilterPreset() {
        dataStore.edit { preferences -> preferences.remove(PENDING_STORAGE_FILTER_PRESET_ID) }
    }

    /**
     * Stores the observed snapshot of a finding. Re-acknowledging the same check replaces
     * the previous snapshot and timestamp instead of adding a duplicate.
     */
    suspend fun acknowledgeFinding(
        check: DiagnosticCheck,
        acknowledgedAtMillis: Long = System.currentTimeMillis(),
    ) {
        if (check.id.isBlank() || acknowledgedAtMillis <= 0L) return
        val record = captureFindingAcknowledgment(check, acknowledgedAtMillis)
        dataStore.edit { preferences ->
            val records = decodeAcknowledgedFindings(preferences[ACKNOWLEDGED_FINDINGS])
                .filterNot { it.checkId == record.checkId } + record
            preferences[ACKNOWLEDGED_FINDINGS] = encodeAcknowledgedFindings(
                records.sortedBy { it.acknowledgedAtMillis }.takeLast(FINDING_ACKNOWLEDGMENT_LIMIT),
            )
        }
    }

    suspend fun unacknowledgeFinding(checkId: String) {
        dataStore.edit { preferences ->
            val remaining = decodeAcknowledgedFindings(preferences[ACKNOWLEDGED_FINDINGS])
                .filterNot { it.checkId == checkId }
            if (remaining.isEmpty()) {
                preferences.remove(ACKNOWLEDGED_FINDINGS)
            } else {
                preferences[ACKNOWLEDGED_FINDINGS] = encodeAcknowledgedFindings(remaining)
            }
        }
    }

    suspend fun clearAcknowledgedFindings() {
        dataStore.edit { preferences -> preferences.remove(ACKNOWLEDGED_FINDINGS) }
    }

    /**
     * Stores the observed snapshot of an ignored finding. Re-ignoring the same check replaces
     * the previous snapshot and timestamp instead of adding a duplicate.
     */
    suspend fun ignoreFinding(
        check: DiagnosticCheck,
        ignoredAtMillis: Long = System.currentTimeMillis(),
    ) {
        if (check.id.isBlank() || ignoredAtMillis <= 0L) return
        val record = captureIgnoredFinding(check, ignoredAtMillis)
        dataStore.edit { preferences ->
            val records = decodeIgnoredFindings(preferences[IGNORED_FINDINGS])
                .filterNot { it.checkId == record.checkId } + record
            preferences[IGNORED_FINDINGS] = encodeIgnoredFindings(
                records.sortedBy { it.ignoredAtMillis }.takeLast(FINDING_IGNORE_LIMIT),
            )
        }
    }

    suspend fun unignoreFinding(checkId: String) {
        dataStore.edit { preferences ->
            val remaining = decodeIgnoredFindings(preferences[IGNORED_FINDINGS])
                .filterNot { it.checkId == checkId }
            if (remaining.isEmpty()) {
                preferences.remove(IGNORED_FINDINGS)
            } else {
                preferences[IGNORED_FINDINGS] = encodeIgnoredFindings(remaining)
            }
        }
    }

    suspend fun clearIgnoredFindings() {
        dataStore.edit { preferences -> preferences.remove(IGNORED_FINDINGS) }
    }

    /** Keeps a short local-only rolling history without a database migration or filesystem walk. */
    suspend fun recordStorageSpaceSample(sample: StorageSpaceSample): List<StorageSpaceSample> {
        var result = emptyList<StorageSpaceSample>()
        dataStore.edit { preferences ->
            val samples = decodeStorageSpaceSamples(preferences[STORAGE_SPACE_SAMPLES]).toMutableList()
            val previous = samples.lastOrNull()
            if (sample.timestampMillis > 0L && sample.availableBytes >= 0L &&
                (previous == null || sample.timestampMillis - previous.timestampMillis >= MIN_SPACE_SAMPLE_INTERVAL_MILLIS)
            ) {
                samples += sample
                while (samples.size > MAX_SPACE_SAMPLES) samples.removeAt(0)
                preferences[STORAGE_SPACE_SAMPLES] = JSONArray().apply {
                    samples.forEach { put(JSONObject().put("time", it.timestampMillis).put("free", it.availableBytes)) }
                }.toString()
            }
            result = samples
        }
        return result
    }


    suspend fun setStorageTreeUri(uri: String?) {
        dataStore.edit { preferences ->
            if (uri == null) {
                preferences.remove(STORAGE_TREE_URI)
            } else {
                preferences[STORAGE_TREE_URI] = uri
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { preferences ->
            preferences[THEME_MODE] = mode.name
        }
    }

    suspend fun setMonitorHeartbeat(millis: Long) {
        dataStore.edit { preferences ->
            // A stop action disables monitoring before zeroing the heartbeat.
            // Late service writes must not re-enable a nonzero heartbeat.
            if (millis == 0L || preferences[PERSISTENT_BATTERY_NOTIFICATION] == true) {
                preferences[MONITOR_HEARTBEAT_MILLIS] = millis
            }
        }
    }

    suspend fun setMonitorStopReason(reason: String?) {
        dataStore.edit { preferences ->
            if (reason == null) preferences.remove(MONITOR_STOP_REASON)
            else preferences[MONITOR_STOP_REASON] = reason
        }
    }

    suspend fun setAutoBackupInterval(interval: AutoBackupInterval) {
        dataStore.edit { preferences ->
            preferences[AUTO_BACKUP_INTERVAL] = interval.name
        }
    }

    suspend fun setRetentionMonths(months: Int) {
        if (months <= 0) return
        dataStore.edit { preferences ->
            preferences[RETENTION_MONTHS] = months.toLong()
        }
    }

    suspend fun setLastBackupExportMillis(millis: Long) {
        dataStore.edit { preferences ->
            preferences[LAST_BACKUP_EXPORT_MILLIS] = millis
        }
    }

    suspend fun setRawRetentionDays(days: Int) {
        if (days !in setOf(7, 14, 30)) return
        dataStore.edit { preferences ->
            preferences[RAW_RETENTION_DAYS] = days.toLong()
        }
    }

    suspend fun setBackgroundHistoryEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[BACKGROUND_HISTORY_ENABLED] = enabled
        }
    }

    suspend fun markBatteryOptimizationPromptShown() {
        dataStore.edit { preferences ->
            preferences[BATTERY_OPTIM_PROMPT_SHOWN] = true
        }
    }

    suspend fun setAutoAuditInterval(interval: AutoAuditInterval) {
        dataStore.edit { preferences ->
            preferences[AUTO_AUDIT_INTERVAL] = interval.name
        }
    }

    suspend fun setDiagnosticThresholds(thresholds: DiagnosticThresholds) {
        dataStore.edit { preferences ->
            preferences[BATTERY_TEMPERATURE_WARNING_C] = thresholds.batteryTemperatureWarningC.toLong()
            preferences[BATTERY_TEMPERATURE_CRITICAL_C] = thresholds.batteryTemperatureCriticalC.toLong()
            preferences[STORAGE_WARNING_PERCENT_FREE] = thresholds.storageWarningPercentFree.toLong()
            preferences[STORAGE_CRITICAL_PERCENT_FREE] = thresholds.storageCriticalPercentFree.toLong()
            preferences[SECURITY_PATCH_WARNING_DAYS] = thresholds.securityPatchWarningDays.toLong()
        }
    }


    suspend fun setLastAuditRunMillis(millis: Long) {
        dataStore.edit { preferences ->
            preferences[LAST_AUDIT_RUN_MILLIS] = millis
        }
    }

    suspend fun setManualRestoreOfferDismissed(dismissed: Boolean) {
        dataStore.edit { preferences ->
            preferences[MANUAL_RESTORE_OFFER_DISMISSED] = dismissed
        }
    }

    suspend fun setDismissedBackupFile(name: String?) {
        dataStore.edit { preferences ->
            if (name == null) {
                preferences.remove(DISMISSED_BACKUP_FILE)
            } else {
                preferences[DISMISSED_BACKUP_FILE] = name
            }
        }
    }

    /** Portable preferences written into CSV backups; device-bound values are excluded. */
    suspend fun portableSettings(): Map<String, String> {
        val snapshot = settings.first()
        val retention = retentionMonths.first()
        return mapOf<String, String>(
            THEME_MODE.name to snapshot.themeMode.name,
            DYNAMIC_COLOR.name to snapshot.dynamicColor.toString(),
            NOTIFICATIONS_ENABLED.name to snapshot.notificationsEnabled.toString(),
            PERSISTENT_BATTERY_NOTIFICATION.name to
                snapshot.persistentBatteryNotificationEnabled.toString(),
            NOTIFICATION_FOCUS.name to snapshot.notificationFocus.name,
            BACKGROUND_HISTORY_ENABLED.name to snapshot.backgroundHistoryEnabled.toString(),
            RAW_RETENTION_DAYS.name to snapshot.rawRetentionDays.toString(),
            STORAGE_ZERO_BYTE_THRESHOLD_KB.name to snapshot.storageZeroByteThresholdKb.toString(),
            STORAGE_LARGE_FILE_MB.name to snapshot.storageLargeFileMb.toString(),
            STORAGE_OLD_FILE_DAYS.name to snapshot.storageOldFileDays.toString(),
            QUIET_HOURS_ENABLED.name to snapshot.quietHoursEnabled.toString(),
            QUIET_HOURS_START_MINUTES.name to snapshot.quietHoursStartMinutes.toString(),
            QUIET_HOURS_END_MINUTES.name to snapshot.quietHoursEndMinutes.toString(),
            AUTO_AUDIT_INTERVAL.name to snapshot.autoAuditInterval.name,
            AUTO_BACKUP_INTERVAL.name to snapshot.autoBackupInterval.name,
            RETENTION_MONTHS.name to retention.toString(),
            BATTERY_TEMPERATURE_WARNING_C.name to snapshot.diagnosticThresholds.batteryTemperatureWarningC.toString(),
            BATTERY_TEMPERATURE_CRITICAL_C.name to snapshot.diagnosticThresholds.batteryTemperatureCriticalC.toString(),
            STORAGE_WARNING_PERCENT_FREE.name to snapshot.diagnosticThresholds.storageWarningPercentFree.toString(),
            STORAGE_CRITICAL_PERCENT_FREE.name to snapshot.diagnosticThresholds.storageCriticalPercentFree.toString(),
            SECURITY_PATCH_WARNING_DAYS.name to snapshot.diagnosticThresholds.securityPatchWarningDays.toString(),
            AMOLED_DARK.name to amoledDark.first().toString(),
            HIGH_CONTRAST.name to highContrast.first().toString(),
            REDUCED_MOTION.name to reducedMotion.first().toString(),
            COLOR_BLIND_SAFE_STATUS.name to colorBlindSafeStatus.first().toString(),
            NOTIFICATION_HISTORY_ENABLED.name to notificationHistoryEnabled.first().toString(),
            NOTIFICATION_CHANNELS.name to notificationChannels.first()
                .filterValues { it }
                .keys
                .joinToString(",") { it.key },
            QUIET_HOUR_EXCEPTIONS.name to quietHourExceptions.first().joinToString(","),
            BATTERY_ALERT_LEVEL_PERCENT.name to batteryAlertLevelPercent.first().toString(),
            STORAGE_FILTER_PRESETS.name to encodeStorageFilterPresets(storageFilterPresets.first()),
        )
    }

    /** Applies validated settings from a backup; unknown keys and invalid values are ignored. */
    suspend fun restoreSettings(values: Map<String, String>) {
        if (values.isEmpty()) return
        dataStore.edit { preferences ->
            values[THEME_MODE.name]?.let { stored ->
                ThemeMode.entries.firstOrNull { it.name == stored }
                    ?.let { preferences[THEME_MODE] = it.name }
            }
            values[DYNAMIC_COLOR.name]?.toBooleanStrictOrNull()
                ?.let { preferences[DYNAMIC_COLOR] = it }
            values[NOTIFICATIONS_ENABLED.name]?.toBooleanStrictOrNull()
                ?.let { preferences[NOTIFICATIONS_ENABLED] = it }
            values[PERSISTENT_BATTERY_NOTIFICATION.name]?.toBooleanStrictOrNull()
                ?.let { preferences[PERSISTENT_BATTERY_NOTIFICATION] = it }
            values[NOTIFICATION_FOCUS.name]?.let { stored ->
                NotificationFocus.entries.firstOrNull { it.name == stored }
                    ?.let { preferences[NOTIFICATION_FOCUS] = it.name }
            }
            values[QUIET_HOURS_ENABLED.name]?.toBooleanStrictOrNull()
                ?.let { preferences[QUIET_HOURS_ENABLED] = it }
            values[QUIET_HOURS_START_MINUTES.name]?.toIntOrNull()
                ?.takeIf { it in 0 until 1440 }
                ?.let { preferences[QUIET_HOURS_START_MINUTES] = it.toLong() }
            values[QUIET_HOURS_END_MINUTES.name]?.toIntOrNull()
                ?.takeIf { it in 0 until 1440 }
                ?.let { preferences[QUIET_HOURS_END_MINUTES] = it.toLong() }
            values[BACKGROUND_HISTORY_ENABLED.name]?.toBooleanStrictOrNull()
                ?.let { preferences[BACKGROUND_HISTORY_ENABLED] = it }
            values[RAW_RETENTION_DAYS.name]?.toIntOrNull()
                ?.takeIf { it in setOf(7, 14, 30) }
                ?.let { preferences[RAW_RETENTION_DAYS] = it.toLong() }
            values[STORAGE_ZERO_BYTE_THRESHOLD_KB.name]?.toIntOrNull()
                ?.takeIf { it in setOf(0, 1, 10) }
                ?.let { preferences[STORAGE_ZERO_BYTE_THRESHOLD_KB] = it.toLong() }
            values[STORAGE_LARGE_FILE_MB.name]?.toIntOrNull()
                ?.takeIf { it in setOf(50, 100, 250, 500) }
                ?.let { preferences[STORAGE_LARGE_FILE_MB] = it.toLong() }
            values[STORAGE_OLD_FILE_DAYS.name]?.toIntOrNull()
                ?.takeIf { it in setOf(30, 90, 180, 365) }
                ?.let { preferences[STORAGE_OLD_FILE_DAYS] = it.toLong() }
            values[AMOLED_DARK.name]?.toBooleanStrictOrNull()
                ?.let { preferences[AMOLED_DARK] = it }
            values[HIGH_CONTRAST.name]?.toBooleanStrictOrNull()
                ?.let { preferences[HIGH_CONTRAST] = it }
            values[REDUCED_MOTION.name]?.toBooleanStrictOrNull()
                ?.let { preferences[REDUCED_MOTION] = it }
            values[COLOR_BLIND_SAFE_STATUS.name]?.toBooleanStrictOrNull()
                ?.let { preferences[COLOR_BLIND_SAFE_STATUS] = it }
            values[NOTIFICATION_HISTORY_ENABLED.name]?.toBooleanStrictOrNull()
                ?.let { enabled ->
                    preferences[NOTIFICATION_HISTORY_ENABLED] = enabled
                    if (!enabled) preferences.remove(NOTIFICATION_HISTORY)
                }
            values[NOTIFICATION_CHANNELS.name]?.let { raw ->
                val enabledKinds = raw.split(',')
                    .mapNotNull { key ->
                        NotificationChannelKind.entries.firstOrNull { it.key == key.trim() }
                    }
                    .toSet()
                NotificationChannelKind.entries.forEach { kind ->
                    preferences[channelPreferenceKey(kind)] = kind in enabledKinds
                }
            }
            values[QUIET_HOUR_EXCEPTIONS.name]?.let { raw ->
                preferences[QUIET_HOUR_EXCEPTIONS] = raw.split(',')
                    .map(String::trim)
                    .filter { it in QUIET_HOUR_EXCEPTION_KEYS }
                    .joinToString(",")
            }
            values[BATTERY_ALERT_LEVEL_PERCENT.name]?.toIntOrNull()
                ?.takeIf { it == 0 || (it in 5..50 && it % 5 == 0) }
                ?.let { preferences[BATTERY_ALERT_LEVEL_PERCENT] = it.toLong() }
            val restoredThresholds = runCatching {
                DiagnosticThresholds(
                    batteryTemperatureWarningC = values[BATTERY_TEMPERATURE_WARNING_C.name]!!.toInt(),
                    batteryTemperatureCriticalC = values[BATTERY_TEMPERATURE_CRITICAL_C.name]!!.toInt(),
                    storageWarningPercentFree = values[STORAGE_WARNING_PERCENT_FREE.name]!!.toInt(),
                    storageCriticalPercentFree = values[STORAGE_CRITICAL_PERCENT_FREE.name]!!.toInt(),
                    securityPatchWarningDays = values[SECURITY_PATCH_WARNING_DAYS.name]!!.toInt(),
                )
            }.getOrNull()
            restoredThresholds?.let { thresholds ->
                preferences[BATTERY_TEMPERATURE_WARNING_C] = thresholds.batteryTemperatureWarningC.toLong()
                preferences[BATTERY_TEMPERATURE_CRITICAL_C] = thresholds.batteryTemperatureCriticalC.toLong()
                preferences[STORAGE_WARNING_PERCENT_FREE] = thresholds.storageWarningPercentFree.toLong()
                preferences[STORAGE_CRITICAL_PERCENT_FREE] = thresholds.storageCriticalPercentFree.toLong()
                preferences[SECURITY_PATCH_WARNING_DAYS] = thresholds.securityPatchWarningDays.toLong()
            }
            values[AUTO_AUDIT_INTERVAL.name]?.let { stored ->
                AutoAuditInterval.entries.firstOrNull { it.name == stored }
                    ?.let { preferences[AUTO_AUDIT_INTERVAL] = it.name }
            }
            values[AUTO_BACKUP_INTERVAL.name]?.let { stored ->
                AutoBackupInterval.entries.firstOrNull { it.name == stored }
                    ?.let { preferences[AUTO_BACKUP_INTERVAL] = it.name }
            }
            values[RETENTION_MONTHS.name]?.toIntOrNull()
                ?.takeIf { it > 0 }
                ?.let { preferences[RETENTION_MONTHS] = it.toLong() }
            values[STORAGE_FILTER_PRESETS.name]?.let { raw ->
                val restored = decodeStorageFilterPresets(raw)
                if (restored.isNotEmpty()) {
                    preferences[STORAGE_FILTER_PRESETS] = encodeStorageFilterPresets(restored)
                }
            }
        }
    }

    private fun readDiagnosticThresholds(preferences: Preferences): DiagnosticThresholds {
        val defaults = DiagnosticThresholds()
        return runCatching {
            DiagnosticThresholds(
                batteryTemperatureWarningC = preferences[BATTERY_TEMPERATURE_WARNING_C]
                    ?.takeIf { it in 30L..55L }?.toInt() ?: defaults.batteryTemperatureWarningC,
                batteryTemperatureCriticalC = preferences[BATTERY_TEMPERATURE_CRITICAL_C]
                    ?.takeIf { it in 31L..65L }?.toInt() ?: defaults.batteryTemperatureCriticalC,
                storageWarningPercentFree = preferences[STORAGE_WARNING_PERCENT_FREE]
                    ?.takeIf { it in 5L..50L }?.toInt() ?: defaults.storageWarningPercentFree,
                storageCriticalPercentFree = preferences[STORAGE_CRITICAL_PERCENT_FREE]
                    ?.takeIf { it in 1L..49L }?.toInt() ?: defaults.storageCriticalPercentFree,
                securityPatchWarningDays = preferences[SECURITY_PATCH_WARNING_DAYS]
                    ?.takeIf { it in 90L..730L }?.toInt() ?: defaults.securityPatchWarningDays,
            )
        }.getOrDefault(defaults)
    }


    private fun decodeStringList(raw: String?, limit: Int = MAX_TRASH_URIS): List<String> = runCatching {
        val json = JSONArray(raw ?: return emptyList())
        List(json.length()) { index -> json.getString(index) }
            .filter(String::isNotBlank)
            .distinct()
            .takeLast(limit)
    }.getOrDefault(emptyList())

    private fun decodeStringSet(raw: String?): Set<String> = raw
        ?.split(',')
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.toSet()
        .orEmpty()

    private fun decodeNotificationHistory(raw: String?): List<NotificationHistoryRecord> = runCatching {
        val json = JSONArray(raw ?: return emptyList())
        val records = ArrayList<NotificationHistoryRecord>(json.length())
        for (index in 0 until json.length()) {
            val entry = json.getJSONObject(index)
            val channel = NotificationChannelKind.entries
                .firstOrNull { it.key == entry.optString("channel") }
                ?: continue
            val title = entry.optString("title")
            val timestamp = entry.optLong("time", 0L)
            if (timestamp <= 0L || title.isBlank()) continue
            records += NotificationHistoryRecord(
                timestampMillis = timestamp,
                channel = channel,
                title = title,
                text = entry.optString("text"),
            )
        }
        records.sortedBy { it.timestampMillis }.takeLast(NOTIFICATION_HISTORY_LIMIT)
    }.getOrDefault(emptyList())

    private fun encodeNotificationHistory(entries: List<NotificationHistoryRecord>): String =
        JSONArray().apply {
            entries.takeLast(NOTIFICATION_HISTORY_LIMIT).forEach { entry ->
                put(
                    JSONObject()
                        .put("time", entry.timestampMillis)
                        .put("channel", entry.channel.key)
                        .put("title", entry.title)
                        .put("text", entry.text),
                )
            }
        }.toString()

    private fun decodeStorageSpaceSamples(raw: String?): List<StorageSpaceSample> = runCatching {
        val json = JSONArray(raw ?: return emptyList())
        List(json.length()) { index ->
            val entry = json.getJSONObject(index)
            StorageSpaceSample(entry.getLong("time"), entry.getLong("free"))
        }.filter { it.timestampMillis > 0L && it.availableBytes >= 0L }
            .distinctBy { it.timestampMillis }
            .sortedBy { it.timestampMillis }
            .takeLast(MAX_SPACE_SAMPLES)
    }.getOrDefault(emptyList())

    private fun decodeStorageFilterPresets(raw: String?): List<StorageFilterPreset> = runCatching {
        val json = JSONArray(raw ?: return emptyList())
        val presets = ArrayList<StorageFilterPreset>(json.length())
        for (index in 0 until json.length()) {
            val entry = json.optJSONObject(index) ?: continue
            val id = entry.optString("id").trim()
            val name = entry.optString("name").trim().take(MAX_PRESET_NAME_LENGTH)
            if (id.isEmpty() || name.isEmpty()) continue
            val reason = entry.optString("reason")
                .takeIf(String::isNotEmpty)
                ?.let { stored -> CandidateReason.entries.firstOrNull { it.name == stored } }
            val preset = entry.optString("preset")
                .takeIf(String::isNotEmpty)
                ?.let { stored -> StoragePreset.entries.firstOrNull { it.name == stored } }
            if (reason == null && preset == null) continue
            presets += StorageFilterPreset(id = id, name = name, reason = reason, preset = preset)
        }
        presets.distinctBy { it.id }
            .distinctBy { it.name.lowercase() }
            .takeLast(STORAGE_FILTER_PRESET_LIMIT)
    }.getOrDefault(emptyList())

    private fun encodeStorageFilterPresets(presets: List<StorageFilterPreset>): String =
        JSONArray().apply {
            presets.takeLast(STORAGE_FILTER_PRESET_LIMIT).forEach { preset ->
                put(
                    JSONObject()
                        .put("id", preset.id)
                        .put("name", preset.name)
                        .put("reason", preset.reason?.name ?: "")
                        .put("preset", preset.preset?.name ?: ""),
                )
            }
        }.toString()

    private fun newPresetId(existing: List<StorageFilterPreset>): String {
        val base = "preset-${System.currentTimeMillis()}"
        var candidate = base
        var suffix = 1
        while (existing.any { it.id == candidate }) {
            candidate = "$base-$suffix"
            suffix += 1
        }
        return candidate
    }

    private fun decodeAcknowledgedFindings(raw: String?): List<FindingAcknowledgment> = runCatching {
        val json = JSONArray(raw ?: return emptyList())
        val records = ArrayList<FindingAcknowledgment>(json.length())
        for (index in 0 until json.length()) {
            val entry = json.optJSONObject(index) ?: continue
            val checkId = entry.optString("id").trim()
            val status = CheckStatus.entries
                .firstOrNull { it.name == entry.optString("status") }
                ?: continue
            val timestamp = entry.optLong("time", 0L)
            if (checkId.isEmpty() || timestamp <= 0L) continue
            records += FindingAcknowledgment(
                checkId = checkId,
                observedFingerprint = entry.optString("fingerprint"),
                observedStatus = status,
                observedEvidence = entry.optString("evidence"),
                acknowledgedAtMillis = timestamp,
            )
        }
        records.sortedByDescending { it.acknowledgedAtMillis }
            .distinctBy { it.checkId }
            .sortedBy { it.acknowledgedAtMillis }
            .takeLast(FINDING_ACKNOWLEDGMENT_LIMIT)
    }.getOrDefault(emptyList())

    private fun encodeAcknowledgedFindings(records: List<FindingAcknowledgment>): String =
        JSONArray().apply {
            records.takeLast(FINDING_ACKNOWLEDGMENT_LIMIT).forEach { record ->
                put(
                    JSONObject()
                        .put("id", record.checkId)
                        .put("fingerprint", record.observedFingerprint)
                        .put("status", record.observedStatus.name)
                        .put("evidence", record.observedEvidence)
                        .put("time", record.acknowledgedAtMillis),
                )
            }
        }.toString()

    private fun decodeIgnoredFindings(raw: String?): List<IgnoredFinding> = runCatching {
        val json = JSONArray(raw ?: return emptyList())
        val records = ArrayList<IgnoredFinding>(json.length())
        for (index in 0 until json.length()) {
            val entry = json.optJSONObject(index) ?: continue
            val checkId = entry.optString("id").trim()
            val fingerprint = entry.optString("fingerprint")
            val timestamp = entry.optLong("time", 0L)
            if (checkId.isEmpty() || fingerprint.isEmpty() || timestamp <= 0L) continue
            records += IgnoredFinding(
                checkId = checkId,
                observedFingerprint = fingerprint,
                ignoredAtMillis = timestamp,
            )
        }
        records.sortedByDescending { it.ignoredAtMillis }
            .distinctBy { it.checkId }
            .sortedBy { it.ignoredAtMillis }
            .takeLast(FINDING_IGNORE_LIMIT)
    }.getOrDefault(emptyList())

    private fun encodeIgnoredFindings(records: List<IgnoredFinding>): String =
        JSONArray().apply {
            records.takeLast(FINDING_IGNORE_LIMIT).forEach { record ->
                put(
                    JSONObject()
                        .put("id", record.checkId)
                        .put("fingerprint", record.observedFingerprint)
                        .put("time", record.ignoredAtMillis),
                )
            }
        }.toString()

    private companion object {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val TIME_FORMAT_MODE = stringPreferencesKey("time_format_mode")
        val SETUP_CHECKLIST_DISMISSED = booleanPreferencesKey("setup_checklist_dismissed")
        val PENDING_FULL_SCAN = booleanPreferencesKey("pending_full_scan")
        val STORAGE_TREE_URI = stringPreferencesKey("storage_tree_uri")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val PERSISTENT_BATTERY_NOTIFICATION = booleanPreferencesKey("persistent_battery_notification")
        val NOTIFICATION_PERMISSION_PROMPTED = booleanPreferencesKey("notification_permission_prompted")
        val NOTIFICATION_FOCUS = stringPreferencesKey("notification_focus")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_HOURS_START_MINUTES = longPreferencesKey("quiet_hours_start_minutes")
        val QUIET_HOURS_END_MINUTES = longPreferencesKey("quiet_hours_end_minutes")
        val LAST_BACKUP_EXPORT_MILLIS = longPreferencesKey("last_backup_export_millis")
        val BACKGROUND_HISTORY_ENABLED = booleanPreferencesKey("background_history_enabled")
        val RAW_RETENTION_DAYS = longPreferencesKey("raw_retention_days")
        val STORAGE_LARGE_FILE_MB = longPreferencesKey("storage_large_file_mb")
        val STORAGE_ZERO_BYTE_THRESHOLD_KB = longPreferencesKey("storage_zero_byte_threshold_kb")
        val STORAGE_OLD_FILE_DAYS = longPreferencesKey("storage_old_file_days")
        val STORAGE_PROTECTED_FOLDERS = stringPreferencesKey("storage_protected_folders")
        val STORAGE_SCHEDULED_SCAN_INTERVAL = stringPreferencesKey("storage_scheduled_scan_interval")
        val LAST_STORAGE_SCAN_MILLIS = longPreferencesKey("last_storage_scan_millis")
        val BATTERY_OPTIM_PROMPT_SHOWN = booleanPreferencesKey("battery_optimization_prompt_shown")
        val AUTO_AUDIT_INTERVAL = stringPreferencesKey("auto_audit_interval")
        val AUTO_BACKUP_INTERVAL = stringPreferencesKey("auto_backup_interval")
        val MONITOR_HEARTBEAT_MILLIS = longPreferencesKey("monitor_heartbeat_millis")
        val MONITOR_STOP_REASON = stringPreferencesKey("monitor_stop_reason")
        val RETENTION_MONTHS = longPreferencesKey("retention_months")
        val LAST_AUDIT_RUN_MILLIS = longPreferencesKey("last_audit_run_millis")
        val BATTERY_TEMPERATURE_WARNING_C = longPreferencesKey("battery_temperature_warning_c")
        val BATTERY_TEMPERATURE_CRITICAL_C = longPreferencesKey("battery_temperature_critical_c")
        val STORAGE_WARNING_PERCENT_FREE = longPreferencesKey("diagnostic_storage_warning_percent_free")
        val STORAGE_CRITICAL_PERCENT_FREE = longPreferencesKey("diagnostic_storage_critical_percent_free")
        val SECURITY_PATCH_WARNING_DAYS = longPreferencesKey("security_patch_warning_days")
        val DISMISSED_BACKUP_FILE = stringPreferencesKey("dismissed_backup_file")
        val MANUAL_RESTORE_OFFER_DISMISSED = booleanPreferencesKey("manual_restore_offer_dismissed")
        val STORAGE_TRASH_URIS = stringPreferencesKey("storage_trash_uris")
        val STORAGE_SPACE_SAMPLES = stringPreferencesKey("storage_space_samples")
        val STORAGE_FILTER_PRESETS = stringPreferencesKey("storage_filter_presets")
        val PENDING_STORAGE_FILTER_PRESET_ID = stringPreferencesKey("pending_storage_filter_preset_id")
        val ACKNOWLEDGED_FINDINGS = stringPreferencesKey("acknowledged_findings")
        val IGNORED_FINDINGS = stringPreferencesKey("ignored_findings")
        val AMOLED_DARK = booleanPreferencesKey("amoled_dark")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val COLOR_BLIND_SAFE_STATUS = booleanPreferencesKey("color_blind_safe_status")
        val TOUR_COMPLETED = booleanPreferencesKey("tour_completed")
        val NOTIFICATION_HISTORY_ENABLED = booleanPreferencesKey("notification_history_enabled")
        val NOTIFICATION_HISTORY = stringPreferencesKey("notification_history")
        val NOTIFICATION_CHANNELS = stringPreferencesKey("notification_channels")
        val SNOOZE_UNTIL_MILLIS = longPreferencesKey("snooze_until_millis")
        val BATTERY_ALERT_LEVEL_PERCENT = longPreferencesKey("battery_alert_level_percent")
        val QUIET_HOUR_EXCEPTIONS = stringPreferencesKey("quiet_hour_exceptions")

        /** Quiet-hour exception keys shared with `QuietHoursException`. */
        val QUIET_HOUR_EXCEPTION_KEYS = setOf("temperature", "battery_alerts", "monitor", "audit")
        val DEFAULT_QUIET_HOUR_EXCEPTIONS = setOf("temperature", "monitor")

        fun channelPreferenceKey(kind: NotificationChannelKind) =
            booleanPreferencesKey("notification_channel_${kind.key}")

        const val MAX_TRASH_URIS = 200
        const val MAX_SPACE_SAMPLES = 30
        const val MAX_PRESET_NAME_LENGTH = 40
        const val MIN_SPACE_SAMPLE_INTERVAL_MILLIS = 6L * 60L * 60L * 1000L
    }
}
