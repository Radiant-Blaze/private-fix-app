package com.privatefix.app.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.privatefix.app.data.models.ActiveChargingSession
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.apps.ApplicationsScreen
import com.privatefix.app.features.battery.BatteryLabScreen
import com.privatefix.app.features.dashboard.DashboardScreen
import com.privatefix.app.features.device.DeviceMonitorScreen
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsViewModel
import com.privatefix.app.features.diagnostics.DiagnosticsScreen
import com.privatefix.app.features.health.SystemAuditUiState
import com.privatefix.app.features.health.SystemAuditViewModel
import com.privatefix.app.features.health.SystemHealthScreen
import com.privatefix.app.features.media.MediaScreen
import com.privatefix.app.features.more.MoreScreen
import com.privatefix.app.features.network.NetworkScreen
import com.privatefix.app.features.permissions.PermissionsScreen
import com.privatefix.app.features.privacy.PrivacyWatchScreen
import com.privatefix.app.features.reports.LegacyHistoryScreen
import com.privatefix.app.features.reports.ReportDetailScreen
import com.privatefix.app.features.reports.ReportsScreen
import com.privatefix.app.features.repairs.RepairCenterScreen
import com.privatefix.app.features.security.SecurityScreen
import com.privatefix.app.features.sensors.SensorsScreen
import com.privatefix.app.features.settings.SettingsScreen
import com.privatefix.app.features.storage.StorageCareScreen
import com.privatefix.app.features.timeline.TimelineScreen

@Composable
fun PrivateFixNavHost(
    navController: NavHostController,
    diagnosticsViewModel: DeviceDiagnosticsViewModel,
    auditViewModel: SystemAuditViewModel,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    notificationsEnabled: Boolean,
    onNotificationsChange: (Boolean) -> Unit,
    persistentBatteryNotificationEnabled: Boolean,
    onPersistentBatteryNotificationChange: (Boolean) -> Unit,
    notificationFocus: NotificationFocus,
    onNotificationFocusChange: (NotificationFocus) -> Unit,
    backgroundHistoryEnabled: Boolean,
    quietHoursEnabled: Boolean,
    quietHoursStartMinutes: Int,
    quietHoursEndMinutes: Int,
    onQuietHoursChange: (Boolean, Int, Int) -> Unit,
    onBackgroundHistoryChange: (Boolean) -> Unit,
    rawRetentionDays: Int,
    onRawRetentionDaysChange: (Int) -> Unit,
    batteryOptimizationIgnored: Boolean,
    notificationsGranted: Boolean,
    storageFolderSelected: Boolean,
    allFilesGranted: Boolean,
    onRequestMissingAccess: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    autoAuditInterval: AutoAuditInterval,
    onAutoAuditIntervalChange: (AutoAuditInterval) -> Unit,
    autoBackupInterval: AutoBackupInterval,
    onAutoBackupIntervalChange: (AutoBackupInterval) -> Unit,
    backupMessage: String?,
    onExportBackup: () -> Unit,
    onImportBackup: (Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    diagnosticsViewModel.persistedSampleTracking.collectAsStateWithLifecycle()

    val openDestination: (Destination) -> Unit = { destination ->
        navController.navigate(destination.route) {
            launchSingleTop = true
        }
    }
    val openReport: (Long) -> Unit = { reportId ->
        navController.navigate("report/$reportId")
    }

    NavHost(
        navController = navController,
        startDestination = Destination.Overview.route,
        modifier = modifier,
    ) {
        composable(Destination.Overview.route) {
            val diagnosticsUiState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            val samples by diagnosticsViewModel.batterySamples.collectAsStateWithLifecycle()
            val batteryStats by diagnosticsViewModel.batteryStatsBuckets.collectAsStateWithLifecycle()
            val sessions by diagnosticsViewModel.sessions.collectAsStateWithLifecycle()
            val reports by auditViewModel.reports.collectAsStateWithLifecycle()
            val actions by auditViewModel.maintenanceActions.collectAsStateWithLifecycle()
            DashboardScreen(
                uiState = diagnosticsUiState,
                auditState = auditUiState,
                samples = samples,
                batteryStats = batteryStats,
                sessions = sessions,
                reports = reports,
                actions = actions,
                onRunAudit = {
                    diagnosticsViewModel.refresh()
                    auditViewModel.refresh()
                },
                onNavigate = openDestination,
                onOpenReport = openReport,
            )
        }

        composable(Destination.BatteryLab.route) {
            val diagnosticsUiState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()
            val activeSession by diagnosticsViewModel.sessionTracking.collectAsStateWithLifecycle()
            val samples by diagnosticsViewModel.batterySamples.collectAsStateWithLifecycle()
            val sessions by diagnosticsViewModel.sessions.collectAsStateWithLifecycle()
            val capacitySamples by diagnosticsViewModel.capacitySamples.collectAsStateWithLifecycle()
            val batteryStats by diagnosticsViewModel.batteryStatsBuckets.collectAsStateWithLifecycle()
            val storedSamples by diagnosticsViewModel.storedSamples.collectAsStateWithLifecycle()
            BatteryLabScreen(
                uiState = diagnosticsUiState,
                samples = samples,
                sessions = sessions,
                capacitySamples = capacitySamples,
                batteryStats = batteryStats,
                storedSamples = storedSamples,
                activeSession = activeSession,
                onRefresh = diagnosticsViewModel::refresh,
            )
        }

        composable(Destination.Diagnostics.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            DiagnosticsScreen(
                state = auditUiState,
                onRunAudit = auditViewModel::refresh,
                onNavigate = openDestination,
            )
        }

        composable(Destination.SystemHealth.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            val reports by auditViewModel.reports.collectAsStateWithLifecycle()
            SystemHealthScreen(
                state = auditUiState,
                reports = reports,
                onRunAudit = auditViewModel::refresh,
                onRerunCheck = auditViewModel::rerunCheck,
                onThresholdsChange = auditViewModel::setDiagnosticThresholds,
            )
        }

        composable(Destination.StorageCare.route) {
            StorageCareScreen()
        }

        composable(Destination.More.route) {
            MoreScreen(onNavigate = openDestination)
        }

        composable(Destination.DeviceMonitor.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            val diagnosticsUiState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            DeviceMonitorScreen(
                snapshot = auditUiState.snapshot?.deviceMonitor,
                liveDevice = diagnosticsUiState.device,
                onRefresh = auditViewModel::refresh,
            )
        }

        composable(Destination.Applications.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            ApplicationsScreen(apps = auditUiState.snapshot?.apps.orEmpty())
        }

        composable(Destination.Network.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            NetworkScreen(
                network = auditUiState.snapshot?.network,
                checks = auditUiState.checks,
                onRefresh = auditViewModel::refresh,
            )
        }

        composable(Destination.PrivacyWatch.route) {
            PrivacyWatchScreen()
        }

        composable(Destination.Security.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            SecurityScreen(
                security = auditUiState.snapshot?.security,
                checks = auditUiState.checks,
                onRefresh = auditViewModel::refresh,
            )
        }

        composable(Destination.Sensors.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            SensorsScreen(sensors = auditUiState.snapshot?.sensors.orEmpty())
        }

        composable(Destination.MediaProvider.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { auditViewModel.ensureLoaded() }
            MediaScreen(
                media = auditUiState.snapshot?.media,
                onRefresh = auditViewModel::refresh,
            )
        }

        composable(Destination.Reports.route) {
            val reports by auditViewModel.reports.collectAsStateWithLifecycle()
            ReportsScreen(
                reports = reports,
                onRunAudit = auditViewModel::refresh,
                onOpenReport = openReport,
                onOpenLegacy = { navController.navigate(Destination.LegacyHistory.route) },
            )
        }

        composable(Destination.LegacyHistory.route) {
            LegacyHistoryScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Destination.ReportDetail.route,
            arguments = listOf(navArgument("reportId") { type = NavType.LongType }),
        ) { entry ->
            val reports by auditViewModel.reports.collectAsStateWithLifecycle()
            val reportId = entry.arguments?.getLong("reportId")
            val report = reports.firstOrNull { it.id == reportId }
            ReportDetailScreen(
                report = report,
                onBack = { navController.popBackStack() },
            )
        }

        composable(Destination.Timeline.route) {
            val samples by diagnosticsViewModel.storedSamples.collectAsStateWithLifecycle()
            val sessions by diagnosticsViewModel.sessions.collectAsStateWithLifecycle()
            val reports by auditViewModel.reports.collectAsStateWithLifecycle()
            val actions by auditViewModel.maintenanceActions.collectAsStateWithLifecycle()
            TimelineScreen(
                samples = samples,
                sessions = sessions,
                reports = reports,
                actions = actions,
            )
        }

        composable(Destination.RepairCenter.route) {
            val auditUiState by auditViewModel.state.collectAsStateWithLifecycle()
            val actions by auditViewModel.maintenanceActions.collectAsStateWithLifecycle()
            RepairCenterScreen(
                maintenanceActions = actions,
                checks = auditUiState.checks,
                onRecordAction = auditViewModel::recordMaintenanceAction,
            )
        }

        composable(Destination.Permissions.route) {
            PermissionsScreen(
                notificationsGranted = notificationsGranted,
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                storageFolderSelected = storageFolderSelected,
                allFilesGranted = allFilesGranted,
                onRequestNotifications = onRequestNotifications,
                onOpenBatterySettings = onOpenBatterySettings,
                onOpenStorage = { navController.navigate(Destination.StorageCare.route) },
            )
        }

        composable(Destination.Settings.route) {
            SettingsScreen(
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                dynamicColor = dynamicColor,
                onDynamicColorChange = onDynamicColorChange,
                notificationsEnabled = notificationsEnabled,
                onNotificationsChange = onNotificationsChange,
                persistentBatteryNotificationEnabled = persistentBatteryNotificationEnabled,
                onPersistentBatteryNotificationChange = onPersistentBatteryNotificationChange,
                notificationFocus = notificationFocus,
                onNotificationFocusChange = onNotificationFocusChange,
                backgroundHistoryEnabled = backgroundHistoryEnabled,
                quietHoursEnabled = quietHoursEnabled,
                quietHoursStartMinutes = quietHoursStartMinutes,
                quietHoursEndMinutes = quietHoursEndMinutes,
                onQuietHoursChange = onQuietHoursChange,
                onBackgroundHistoryChange = onBackgroundHistoryChange,
                rawRetentionDays = rawRetentionDays,
                onRawRetentionDaysChange = onRawRetentionDaysChange,
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                notificationsGranted = notificationsGranted,
                storageFolderSelected = storageFolderSelected,
                allFilesGranted = allFilesGranted,
                onRequestMissingAccess = onRequestMissingAccess,
                onRequestNotifications = onRequestNotifications,
                onOpenBatterySettings = onOpenBatterySettings,
                autoAuditInterval = autoAuditInterval,
                onAutoAuditIntervalChange = onAutoAuditIntervalChange,
                autoBackupInterval = autoBackupInterval,
                onAutoBackupIntervalChange = onAutoBackupIntervalChange,
                backupMessage = backupMessage,
                onOpenPermissions = { navController.navigate(Destination.Permissions.route) },
                onExportBackup = onExportBackup,
                onImportBackup = onImportBackup,
                onClearHistory = auditViewModel::clearLocalHistory,
            )
        }
    }
}
