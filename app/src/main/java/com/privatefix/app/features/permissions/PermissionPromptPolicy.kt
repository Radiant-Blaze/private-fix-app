package com.privatefix.app.features.permissions

/**
 * A missing access that the central first-run flow can explain. Each need maps to an
 * Android screen; the app never asks for Accessibility, device-administrator or VPN.
 */
enum class AccessNeed {
    NOTIFICATIONS,
    BATTERY_OPTIMIZATION,
}

/** At most one first-run dialog is shown, and never at the same time as another. */
enum class OnboardingPrompt {
    TOUR,
    CHECKLIST,
    NONE,
}

data class PermissionRationale(
    val title: String,
    val body: String,
    val confirmLabel: String = "Continue",
    val dismissLabel: String = "Not now",
)

/**
 * Pure decisions for contextual permissions. Kept free of Android and Compose so the
 * ordering, denial recovery and no-upload copy can be unit-tested on the JVM.
 */
object PermissionPromptPolicy {

    /**
     * Orientation runs before the optional setup list. Both are first-run only and the
     * caller must keep them mutually exclusive.
     */
    fun nextOnboardingPrompt(
        tourCompleted: Boolean,
        setupChecklistDismissed: Boolean,
    ): OnboardingPrompt = when {
        !tourCompleted -> OnboardingPrompt.TOUR
        !setupChecklistDismissed -> OnboardingPrompt.CHECKLIST
        else -> OnboardingPrompt.NONE
    }

    /**
     * Picks at most one missing access so two Android screens can never be launched
     * together. Already-granted access is skipped, which makes a denial recoverable:
     * the missing item stays available until the user grants it elsewhere.
     */
    fun firstMissingAccess(
        notificationsGranted: Boolean,
        batteryOptimizationIgnored: Boolean,
    ): AccessNeed? = when {
        !notificationsGranted -> AccessNeed.NOTIFICATIONS
        !batteryOptimizationIgnored -> AccessNeed.BATTERY_OPTIMIZATION
        else -> null
    }

    /**
     * A rationale is only worth showing while a modal prompt is not already on screen,
     * so the tour/checklist/backup preview and access explanation never stack.
     */
    fun canPresentRationale(
        onboardingVisible: Boolean,
        otherDialogVisible: Boolean,
    ): Boolean = !onboardingVisible && !otherDialogVisible

    /**
     * Enabling the monitor is the point of use for the Doze explanation. A null
     * previous value is the first emission (state restored from disk), which never
     * prompts; the explanation also waits until monitoring is actually on.
     */
    fun shouldExplainBatteryOptimizationOnMonitorChange(
        monitorWasEnabled: Boolean?,
        monitorEnabled: Boolean,
        batteryOptimizationIgnored: Boolean,
        promptAlreadyShown: Boolean,
    ): Boolean = monitorWasEnabled == false &&
        monitorEnabled &&
        !batteryOptimizationIgnored &&
        !promptAlreadyShown

    fun rationale(need: AccessNeed): PermissionRationale = when (need) {
        AccessNeed.NOTIFICATIONS -> PermissionRationale(
            title = "Allow notifications?",
            body = "Android shows its notification prompt next. Alerts are local; nothing is " +
                "uploaded. If you decline, alerts stay off and you can enable them later in " +
                "Android settings or Permission center.",
        )
        AccessNeed.BATTERY_OPTIMIZATION -> PermissionRationale(
            title = "Battery optimisation",
            body = "Android's app info screen opens next. Open Battery usage there and choose " +
                "unrestricted only if you want monitoring to keep running while the screen is " +
                "off. Nothing is uploaded, and nothing changes unless you confirm in Android " +
                "settings; you can reverse it later.",
        )
    }

    /**
     * Storage rationale lives with Storage Care and Permission center: folder access is
     * scoped and all-files is only for whole-volume scans. Neither is requested at launch.
     */
    val allFilesRationale: PermissionRationale = PermissionRationale(
        title = "All-files access",
        body = "Android's all-files access screen opens next. It is only for whole-volume " +
            "scans; folder access and every other feature keep working without it. Nothing " +
            "is scanned or uploaded until you start a scan, and you can revoke it later in " +
            "Android settings.",
    )
}
