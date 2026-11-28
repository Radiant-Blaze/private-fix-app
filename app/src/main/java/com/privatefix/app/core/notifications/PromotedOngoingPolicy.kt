package com.privatefix.app.core.notifications

/**
 * Why the ongoing monitor can or cannot request an Android 16 Live Update chip.
 *
 * Official requirements (https://developer.android.com/develop/ui/views/notifications/live-update):
 * - standard / BigText / Call / Progress / Metric style, with no custom content view;
 * - `POST_PROMOTED_NOTIFICATIONS` declared in the manifest;
 * - promotion requested with `EXTRA_REQUEST_PROMOTED_ONGOING` (API 36.1) or
 *   `NotificationCompat.Builder#setRequestPromotedOngoing`;
 * - ongoing, a content title, not a group summary, not colorized;
 * - channel importance above `IMPORTANCE_MIN`.
 */
enum class PromotedOngoingAvailability {
    /** All documented runtime gates pass; a standard-style promoted card may be posted. */
    AVAILABLE,
    /** Below API 36, or API 36.0 which cannot accept a promotion request. */
    UNSUPPORTED_PLATFORM,
    /** The user disabled notifications for the app. */
    NOTIFICATIONS_DISABLED,
    /** `POST_PROMOTED_NOTIFICATIONS` is not granted (for example, an install that skipped it). */
    PROMOTED_PERMISSION_MISSING,
    /** Android reports that the user disabled Live Updates for this app. */
    USER_DISABLED,
    /** The channel is blocked or at the minimum importance the platform excludes. */
    CHANNEL_INELIGIBLE,
}

/**
 * Pure promotion eligibility. Keeping it free of Android calls lets the API-level chain
 * (26..35, 36.0, 36.1, 37) be exercised by JVM tests; the service supplies the real values.
 */
object PromotedOngoingPolicy {

    const val PERMISSION = "android.permission.POST_PROMOTED_NOTIFICATIONS"

    /**
     * `Notification.Builder#setRequestPromotedOngoing` and
     * `Notification.EXTRA_REQUEST_PROMOTED_ONGOING` were added in API 36.1 (Android 16 QPR1);
     * `canPostPromotedNotifications` and `setShortCriticalText` exist from API 36.0.
     */
    const val MIN_API_LEVEL = 36

    /**
     * Encoded full SDK levels, read from the compile-SDK `Build.VERSION_CODES_FULL`
     * constants: 36.0 = 3,600,000 and 36.1 = 3,600,001 (`BAKLAVA_1`). The framework
     * documents the encoding as an implementation detail, so the guard compares against
     * the 36.0 base and treats every later minor release as request-capable.
     */
    const val API_LEVEL_36_FULL = 3_600_000
    const val API_LEVEL_36_1_FULL = 3_600_001

    /**
     * Public extra documented in the Live Updates guide. The string is used instead of the
     * API 36.1 constant so the extra can be attached by code that also runs on API 36.0.
     */
    const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    /** Recommended chip text is at most seven characters. */
    const val MAX_CHIP_TEXT_LENGTH = 7

    fun supportsPromotionRequest(sdkInt: Int, sdkIntFull: Int): Boolean =
        sdkInt >= MIN_API_LEVEL && sdkIntFull > API_LEVEL_36_FULL

    fun availability(
        supportsPromotionRequest: Boolean,
        notificationsEnabled: Boolean,
        promotedPermissionGranted: Boolean,
        canPostPromoted: Boolean,
        channelImportanceEligible: Boolean,
    ): PromotedOngoingAvailability = when {
        !supportsPromotionRequest -> PromotedOngoingAvailability.UNSUPPORTED_PLATFORM
        !notificationsEnabled -> PromotedOngoingAvailability.NOTIFICATIONS_DISABLED
        !promotedPermissionGranted -> PromotedOngoingAvailability.PROMOTED_PERMISSION_MISSING
        !canPostPromoted -> PromotedOngoingAvailability.USER_DISABLED
        !channelImportanceEligible -> PromotedOngoingAvailability.CHANNEL_INELIGIBLE
        else -> PromotedOngoingAvailability.AVAILABLE
    }
}
