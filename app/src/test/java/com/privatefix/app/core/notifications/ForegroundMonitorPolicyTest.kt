package com.privatefix.app.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 73: the documented time-limit matrix and the app-side allowance timer.
 * No test pretends that `specialUse` receives `Service.onTimeout`; the timer only
 * trips for the types Android documents a limit for.
 */
class ForegroundMonitorPolicyTest {

    @Test
    fun onlyDataSyncAndMediaProcessingShareTheSixHourLimit() {
        assertEquals(
            ForegroundMonitorPolicy.SIX_HOURS_MILLIS,
            ForegroundMonitorPolicy.documentedTimeLimitMillis(MonitorServiceType.DATA_SYNC),
        )
        assertEquals(
            ForegroundMonitorPolicy.SIX_HOURS_MILLIS,
            ForegroundMonitorPolicy.documentedTimeLimitMillis(MonitorServiceType.MEDIA_PROCESSING),
        )
        assertTrue(ForegroundMonitorPolicy.expectsPlatformTimeout(MonitorServiceType.DATA_SYNC))
    }

    @Test
    fun shortServiceHasTheThreeMinuteLimit() {
        assertEquals(
            ForegroundMonitorPolicy.SHORT_SERVICE_LIMIT_MILLIS,
            ForegroundMonitorPolicy.documentedTimeLimitMillis(MonitorServiceType.SHORT_SERVICE),
        )
        assertEquals(180_000L, ForegroundMonitorPolicy.SHORT_SERVICE_LIMIT_MILLIS)
    }

    @Test
    fun specialUseHasNoDocumentedLimit() {
        assertNull(ForegroundMonitorPolicy.documentedTimeLimitMillis(MonitorServiceType.SPECIAL_USE))
        assertNull(ForegroundMonitorPolicy.documentedTimeLimitMillis(MonitorServiceType.OTHER))
        assertFalse(ForegroundMonitorPolicy.expectsPlatformTimeout(MonitorServiceType.SPECIAL_USE))
    }

    @Test
    fun timeoutReasonDoesNotClaimADocumentedLimitForSpecialUse() {
        val special = ForegroundMonitorPolicy.timeoutStopReason(MonitorServiceType.SPECIAL_USE)
        val dataSync = ForegroundMonitorPolicy.timeoutStopReason(MonitorServiceType.DATA_SYNC)
        assertTrue(special.contains("no documented time limit"))
        assertTrue(dataSync.contains("time limit"))
        assertFalse(special == dataSync)
    }

    @Test
    fun allowanceTimerNeverTripsForSpecialUse() {
        var now = 0L
        val guard = ForegroundRuntimeAllowance(MonitorServiceType.SPECIAL_USE) { now }

        now = ForegroundMonitorPolicy.SIX_HOURS_MILLIS
        assertFalse(guard.exceeded())
        now = 30L * 24L * 60L * 60L * 1_000L
        assertFalse(guard.exceeded())
    }

    @Test
    fun allowanceTimerTripsAtTheDocumentedDataSyncLimit() {
        var now = 0L
        val guard = ForegroundRuntimeAllowance(MonitorServiceType.DATA_SYNC) { now }

        now = ForegroundMonitorPolicy.SIX_HOURS_MILLIS - 1
        assertFalse(guard.exceeded())
        assertEquals(ForegroundMonitorPolicy.SIX_HOURS_MILLIS - 1, guard.elapsedMillis())

        now = ForegroundMonitorPolicy.SIX_HOURS_MILLIS
        assertTrue(guard.exceeded())
    }

    @Test
    fun allowanceTimerTripsAtTheShortServiceLimit() {
        var now = 0L
        val guard = ForegroundRuntimeAllowance(MonitorServiceType.SHORT_SERVICE) { now }

        now = ForegroundMonitorPolicy.SHORT_SERVICE_LIMIT_MILLIS
        assertTrue(guard.exceeded())
    }

    @Test
    fun elapsedTimeNeverGoesNegative() {
        var now = 1_000L
        val guard = ForegroundRuntimeAllowance(MonitorServiceType.DATA_SYNC) { now }
        now = 500L
        assertEquals(0L, guard.elapsedMillis())
    }

    @Test
    fun allowanceReasonNamesTheServiceType() {
        assertEquals(
            "The foreground monitor reached Android's documented time limit for DATA_SYNC.",
            ForegroundMonitorPolicy.allowanceStopReason(MonitorServiceType.DATA_SYNC),
        )
    }
}
