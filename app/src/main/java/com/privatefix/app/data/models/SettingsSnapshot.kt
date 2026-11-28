package com.privatefix.app.data.models

/**
 * One snapshot of every user preference read by the UI. Collecting one flow keeps
 * startup to a single DataStore read instead of one per preference.
 */
data class SettingsSnapshot(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val persistentBatteryNotificationEnabled: Boolean = false,
    val notificationPermissionPrompted: Boolean = false,
    val notificationFocus: NotificationFocus = NotificationFocus.BATTERY,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartMinutes: Int = 22 * 60,
    val quietHoursEndMinutes: Int = 7 * 60,
    val backgroundHistoryEnabled: Boolean = false,
    val rawRetentionDays: Int = 7,
    val storageZeroByteThresholdKb: Int = 0,
    val storageLargeFileMb: Int = 100,
    val storageOldFileDays: Int = 90,
    val batteryOptimizationPromptShown: Boolean = false,
    val autoAuditInterval: AutoAuditInterval = AutoAuditInterval.OFF,
    val setupChecklistDismissed: Boolean = false,
    val autoBackupInterval: AutoBackupInterval = AutoBackupInterval.DAILY,
    val diagnosticThresholds: com.privatefix.app.domain.diagnostics.DiagnosticThresholds =
        com.privatefix.app.domain.diagnostics.DiagnosticThresholds(),
    /** False until the first DataStore emission; prevents setup UI flashing at launch. */
    val loaded: Boolean = false,
)
