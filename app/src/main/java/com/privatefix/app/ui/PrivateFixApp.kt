package com.privatefix.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.models.AutoBackupInterval
import com.privatefix.app.data.models.NotificationFocus
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsViewModel
import com.privatefix.app.features.health.SystemAuditViewModel
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.navigation.PrivateFixBottomBar
import com.privatefix.app.ui.navigation.PrivateFixNavHost
import com.privatefix.app.ui.navigation.PrivateFixRail
import com.privatefix.app.ui.components.LocalSnackbarHostState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateFixApp(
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
    quietHoursEnabled: Boolean,
    quietHoursStartMinutes: Int,
    quietHoursEndMinutes: Int,
    onQuietHoursChange: (Boolean, Int, Int) -> Unit,
    backgroundHistoryEnabled: Boolean,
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
    initialDestination: String? = null,
    onInitialDestinationConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    androidx.compose.runtime.LaunchedEffect(initialDestination) {
        val route = initialDestination ?: return@LaunchedEffect
        if (Destination.fromRoute(route) != null) {
            navController.navigate(route) {
                launchSingleTop = true
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            }
            onInitialDestinationConsumed()
        }
    }
    val diagnosticsViewModel: DeviceDiagnosticsViewModel = viewModel()
    val auditViewModel: SystemAuditViewModel = viewModel()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = Destination.fromRoute(backStackEntry?.destination?.route)
        ?: Destination.Overview
    val isSecondary = !currentDestination.isPrimary
    val snackbarHostState = remember { SnackbarHostState() }
    val widthClass = rememberWindowWidthClass()
    // The shell's navigation chrome is present on every destination: compact uses
    // the bottom bar, medium/expanded keeps the rail. Secondary screens keep their
    // own back arrow; selecting a primary item leaves the detail flow.
    val showRail = widthClass != WindowWidthClass.Compact
    val showBottomBar = widthClass == WindowWidthClass.Compact
    val contentWidth = widthClass.maxContentWidth()

    val navigateTo: (Destination) -> Unit = { destination ->
        // Primary tabs always open their own root screen. Restoring a saved back
        // stack here used to reopen whatever was pushed on top of the tab (for
        // example Settings from Storage Care), so a tab tap could land on
        // Settings instead of the tab itself.
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id)
            launchSingleTop = true
        }
    }

    CompositionLocalProvider(LocalSnackbarHostState provides snackbarHostState) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (isSecondary) "" else "Phone Monitor",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                    navigationIcon = {
                        if (isSecondary) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                )
                            }
                        }
                    },
                    actions = {
                        if (!isSecondary) {
                            IconButton(
                                onClick = {
                                    navController.navigate(Destination.Settings.route) {
                                        launchSingleTop = true
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Settings",
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    PrivateFixBottomBar(
                        current = currentDestination,
                        onNavigate = navigateTo,
                    )
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showRail) {
                    PrivateFixRail(
                        current = currentDestination,
                        onNavigate = navigateTo,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val widthModifier = if (contentWidth == Dp.Unspecified) {
                        Modifier
                    } else {
                        Modifier.widthIn(max = contentWidth)
                    }
                    PrivateFixNavHost(
                        navController = navController,
                        diagnosticsViewModel = diagnosticsViewModel,
                        auditViewModel = auditViewModel,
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
                        quietHoursEnabled = quietHoursEnabled,
                        quietHoursStartMinutes = quietHoursStartMinutes,
                        quietHoursEndMinutes = quietHoursEndMinutes,
                        onQuietHoursChange = onQuietHoursChange,
                        backgroundHistoryEnabled = backgroundHistoryEnabled,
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
                        onExportBackup = onExportBackup,
                        onImportBackup = onImportBackup,
                        modifier = widthModifier.fillMaxHeight(),
                    )
                }
            }
        }
    }
}
