package com.privatefix.app.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 71 API guards. These are JVM tests because the promotion gate is a pure function
 * of SDK/full-SDK level and runtime booleans; the notification body itself is covered by
 * BatteryNotificationLayoutTest on a device.
 */
class PromotedOngoingPolicyTest {

    @Test
    fun promotionRequestIsUnsupportedBeforeApi36() {
        assertFalse(PromotedOngoingPolicy.supportsPromotionRequest(26, 2_600_000))
        assertFalse(PromotedOngoingPolicy.supportsPromotionRequest(34, 3_400_000))
        assertFalse(PromotedOngoingPolicy.supportsPromotionRequest(35, 3_500_000))
    }

    @Test
    fun api36PointZeroCannotRequestPromotion() {
        // canPostPromotedNotifications/setShortCriticalText exist on 36.0, but
        // setRequestPromotedOngoing and EXTRA_REQUEST_PROMOTED_ONGOING are 36.1.
        assertFalse(
            PromotedOngoingPolicy.supportsPromotionRequest(
                36,
                PromotedOngoingPolicy.API_LEVEL_36_FULL,
            ),
        )
    }

    @Test
    fun api36PointOneAndLaterCanRequestPromotion() {
        assertTrue(
            PromotedOngoingPolicy.supportsPromotionRequest(
                36,
                PromotedOngoingPolicy.API_LEVEL_36_1_FULL,
            ),
        )
        assertTrue(PromotedOngoingPolicy.supportsPromotionRequest(37, 3_700_000))
    }

    @Test
    fun platformGateWinsBeforeRuntimeGates() {
        assertEquals(
            PromotedOngoingAvailability.UNSUPPORTED_PLATFORM,
            evaluate(Gates(supportsPromotionRequest = false)),
        )
    }

    @Test
    fun eachDeniedGateFallsBackForItsOwnReason() {
        assertEquals(
            PromotedOngoingAvailability.NOTIFICATIONS_DISABLED,
            evaluate(Gates(notificationsEnabled = false)),
        )
        assertEquals(
            PromotedOngoingAvailability.PROMOTED_PERMISSION_MISSING,
            evaluate(Gates(promotedPermissionGranted = false)),
        )
        assertEquals(
            PromotedOngoingAvailability.USER_DISABLED,
            evaluate(Gates(canPostPromoted = false)),
        )
        assertEquals(
            PromotedOngoingAvailability.CHANNEL_INELIGIBLE,
            evaluate(Gates(channelImportanceEligible = false)),
        )
    }

    @Test
    fun allGatesPassingIsAvailable() {
        assertEquals(PromotedOngoingAvailability.AVAILABLE, evaluate(Gates()))
    }

    @Test
    fun permissionAndExtraNamesMatchTheDocumentedPlatformContracts() {
        assertEquals(
            "android.permission.POST_PROMOTED_NOTIFICATIONS",
            PromotedOngoingPolicy.PERMISSION,
        )
        assertEquals(
            "android.requestPromotedOngoing",
            PromotedOngoingPolicy.EXTRA_REQUEST_PROMOTED_ONGOING,
        )
        assertEquals(7, PromotedOngoingPolicy.MAX_CHIP_TEXT_LENGTH)
    }

    private fun evaluate(gates: Gates): PromotedOngoingAvailability =
        PromotedOngoingPolicy.availability(
            supportsPromotionRequest = gates.supportsPromotionRequest,
            notificationsEnabled = gates.notificationsEnabled,
            promotedPermissionGranted = gates.promotedPermissionGranted,
            canPostPromoted = gates.canPostPromoted,
            channelImportanceEligible = gates.channelImportanceEligible,
        )

    private data class Gates(
        val supportsPromotionRequest: Boolean = true,
        val notificationsEnabled: Boolean = true,
        val promotedPermissionGranted: Boolean = true,
        val canPostPromoted: Boolean = true,
        val channelImportanceEligible: Boolean = true,
    )
}
