package com.privatefix.app.core.notifications

/**
 * Pure decision table for restarting the optional foreground monitor after the
 * device or app process environment restarts. Keeping this free of Android
 * imports lets JVM tests cover every action and gate.
 */
object MonitorBootPolicy {
    const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
    const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    const val ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON"
    const val ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"

    val handledActions: Set<String> = setOf(
        ACTION_BOOT_COMPLETED,
        ACTION_QUICKBOOT_POWERON,
        ACTION_HTC_QUICKBOOT_POWERON,
        ACTION_MY_PACKAGE_REPLACED,
    )

    fun isHandledAction(action: String?): Boolean = action in handledActions

    /**
     * Restart only when the user had the monitor enabled and notifications can
     * still be posted; a disabled monitor must stay disabled across restarts.
     */
    fun shouldStart(action: String?, monitorEnabled: Boolean, canPostNotifications: Boolean): Boolean =
        isHandledAction(action) && monitorEnabled && canPostNotifications
}
