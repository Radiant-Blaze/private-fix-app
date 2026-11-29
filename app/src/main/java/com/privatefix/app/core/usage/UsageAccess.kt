package com.privatefix.app.core.usage

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * App Ops state for the optional PACKAGE_USAGE_STATS special access. Only the
 * platform's recorded mode is read here; no usage statistics query runs on the
 * caller's thread.
 */
enum class UsageAccessState {
    GRANTED,
    DENIED,
    NOT_SET,
    UNKNOWN,
}

object UsageAccess {

    private const val PACKAGE_NAME_EXTRA = "android.intent.extra.PACKAGE_NAME"

    fun state(context: Context): UsageAccessState {
        val appOps = context.applicationContext.getSystemService(AppOpsManager::class.java)
            ?: return UsageAccessState.UNKNOWN
        val mode = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
        }.getOrNull()
        return stateForMode(mode)
    }

    fun isGranted(context: Context): Boolean = state(context) == UsageAccessState.GRANTED

    /**
     * Pure mapping kept separate so the mode rules are testable without a device.
     * MODE_DEFAULT means the user has never decided, not that access was granted.
     */
    fun stateForMode(mode: Int?): UsageAccessState = when (mode) {
        AppOpsManager.MODE_ALLOWED -> UsageAccessState.GRANTED
        AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> UsageAccessState.DENIED
        AppOpsManager.MODE_DEFAULT -> UsageAccessState.NOT_SET
        else -> UsageAccessState.UNKNOWN
    }

    /**
     * Opens the system Usage Access list. The platform owns the grant, so this app
     * can only take the user there; it can never grant or revoke the access itself.
     */
    fun openSettings(context: Context): Boolean {
        val usageIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            putExtra(PACKAGE_NAME_EXTRA, context.packageName)
        }
        val opened = runCatching { context.startActivity(usageIntent) }.isSuccess
        if (opened) return true

        val fallback = Intent(Settings.ACTION_SETTINGS).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching { context.startActivity(fallback) }.isSuccess
    }
}
