package com.privatefix.app.core.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Restores the user-enabled foreground battery monitor after reboot or an app
 * update. Android invokes this receiver only for the declared system broadcasts;
 * the persisted setting remains the source of truth, so an explicitly stopped
 * monitor is never resurrected.
 */
class MonitorBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (!MonitorBootPolicy.isHandledAction(action)) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext)
                val monitorEnabled = withTimeoutOrNull(BOOT_SETTINGS_TIMEOUT_MS) {
                    settings.persistentBatteryNotificationEnabled.first()
                } ?: false
                if (
                    MonitorBootPolicy.shouldStart(
                        action = action,
                        monitorEnabled = monitorEnabled,
                        canPostNotifications = BatteryNotificationService.canPost(appContext),
                    )
                ) {
                    BatteryNotificationService.start(appContext)
                }
            } catch (_: Exception) {
                // A boot broadcast must never crash the app process; the user can
                // still restart monitoring from Phone Monitor.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val BOOT_SETTINGS_TIMEOUT_MS = 10_000L
    }
}
