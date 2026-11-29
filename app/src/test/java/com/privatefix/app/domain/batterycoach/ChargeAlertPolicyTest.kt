package com.privatefix.app.domain.batterycoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeAlertPolicyTest {

    private fun input(
        percentage: Int?,
        charging: Boolean = true,
        enabled: Boolean = true,
        latched: Boolean = false,
        sessionStartedAt: Long? = 1_000L,
        notifiedSession: Long? = null,
        threshold: Int = ChargeAlertPolicy.DEFAULT_THRESHOLD_PERCENT,
    ) = ChargeAlertInput(
        enabled = enabled,
        thresholdPercent = threshold,
        charging = charging,
        percentage = percentage,
        latchedSinceUnplug = latched,
        sessionStartedAtMillis = sessionStartedAt,
        notifiedSessionStartedAtMillis = notifiedSession,
    )

    @Test
    fun firesAtOrAboveThresholdOnlyOnce() {
        val first = ChargeAlertPolicy.evaluate(input(percentage = 80))
        assertTrue(first.notify)
        assertTrue(first.latchedSinceUnplug)
        assertEquals(1_000L, first.notifiedSessionStartedAtMillis)

        val second = ChargeAlertPolicy.evaluate(
            input(
                percentage = 85,
                latched = first.latchedSinceUnplug,
                notifiedSession = first.notifiedSessionStartedAtMillis,
            ),
        )
        assertFalse(second.notify)
        assertTrue(second.latchedSinceUnplug)
    }

    @Test
    fun belowThresholdDoesNotFire() {
        val decision = ChargeAlertPolicy.evaluate(input(percentage = 79))
        assertFalse(decision.notify)
        assertFalse(decision.latchedSinceUnplug)
    }

    @Test
    fun unplugResetsLatchAndSessionKey() {
        val afterUnplug = ChargeAlertPolicy.evaluate(
            input(
                percentage = 85,
                charging = false,
                latched = true,
                notifiedSession = 1_000L,
            ),
        )
        assertFalse(afterUnplug.notify)
        assertFalse(afterUnplug.latchedSinceUnplug)
        assertNull(afterUnplug.notifiedSessionStartedAtMillis)

        val nextSession = ChargeAlertPolicy.evaluate(
            input(
                percentage = 81,
                sessionStartedAt = 2_000L,
                latched = afterUnplug.latchedSinceUnplug,
                notifiedSession = afterUnplug.notifiedSessionStartedAtMillis,
            ),
        )
        assertTrue(nextSession.notify)
        assertEquals(2_000L, nextSession.notifiedSessionStartedAtMillis)
    }

    @Test
    fun disabledNeverFiresAndKeepsLatch() {
        val decision = ChargeAlertPolicy.evaluate(input(percentage = 90, enabled = false))
        assertFalse(decision.notify)
        assertFalse(decision.latchedSinceUnplug)
    }

    @Test
    fun missingPercentageDoesNotFire() {
        assertFalse(ChargeAlertPolicy.evaluate(input(percentage = null)).notify)
    }

    @Test
    fun persistedSessionKeyBlocksDuplicateAfterMonitorRestart() {
        val decision = ChargeAlertPolicy.evaluate(
            input(
                percentage = 95,
                latched = false,
                notifiedSession = 1_000L,
            ),
        )
        assertFalse(decision.notify)
        assertTrue(decision.latchedSinceUnplug)
    }

    @Test
    fun unknownSessionWithPersistedKeyWaitsInsteadOfDuplicating() {
        val waiting = ChargeAlertPolicy.evaluate(
            input(
                percentage = 95,
                sessionStartedAt = null,
                notifiedSession = 1_000L,
            ),
        )
        assertFalse(waiting.notify)
        assertFalse(waiting.latchedSinceUnplug)
        assertEquals(1_000L, waiting.notifiedSessionStartedAtMillis)

        // Once the tracker reports a different session, the reminder can fire.
        val nextSession = ChargeAlertPolicy.evaluate(
            input(
                percentage = 95,
                sessionStartedAt = 2_000L,
                notifiedSession = waiting.notifiedSessionStartedAtMillis,
            ),
        )
        assertTrue(nextSession.notify)
        assertEquals(2_000L, nextSession.notifiedSessionStartedAtMillis)
    }

    @Test
    fun thresholdIsClampedToSafeRange() {
        assertEquals(50, ChargeAlertPolicy.normalizeThreshold(0))
        assertEquals(50, ChargeAlertPolicy.normalizeThreshold(49))
        assertEquals(80, ChargeAlertPolicy.normalizeThreshold(80))
        assertEquals(100, ChargeAlertPolicy.normalizeThreshold(180))
    }
}
