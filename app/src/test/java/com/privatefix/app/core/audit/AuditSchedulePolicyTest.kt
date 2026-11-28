package com.privatefix.app.core.audit

import com.privatefix.app.data.models.AutoAuditInterval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Item 51: scheduling decisions stay pure and testable without WorkManager. */
class AuditSchedulePolicyTest {

    @Test
    fun onlyOffDisablesScheduledAudits() {
        assertFalse(AuditSchedulePolicy.isEnabled(AutoAuditInterval.OFF))
        assertTrue(AuditSchedulePolicy.isEnabled(AutoAuditInterval.DAILY))
        assertTrue(AuditSchedulePolicy.isEnabled(AutoAuditInterval.WEEKLY))
        assertTrue(AuditSchedulePolicy.isEnabled(AutoAuditInterval.MONTHLY))
    }

    @Test
    fun firstRunAndElapsedIntervalRunButRecentManualAuditDoesNot() {
        val now = 1_000_000_000L
        assertTrue(
            "a fresh install has no last-run stamp",
            AuditSchedulePolicy.shouldRun(AutoAuditInterval.DAILY, lastAuditRunMillis = 0L, nowMillis = now),
        )
        assertFalse(
            "a manual audit inside the interval must suppress the scheduled one",
            AuditSchedulePolicy.shouldRun(
                AutoAuditInterval.DAILY,
                lastAuditRunMillis = now - AutoAuditInterval.DAILY.intervalMillis + 1L,
                nowMillis = now,
            ),
        )
        assertTrue(
            "the interval boundary is inclusive",
            AuditSchedulePolicy.shouldRun(
                AutoAuditInterval.DAILY,
                lastAuditRunMillis = now - AutoAuditInterval.DAILY.intervalMillis,
                nowMillis = now,
            ),
        )
        assertFalse(
            "off never runs even when the last stamp is old",
            AuditSchedulePolicy.shouldRun(AutoAuditInterval.OFF, lastAuditRunMillis = 0L, nowMillis = now),
        )
    }

    @Test
    fun repeatIntervalIsThePersistedEnumValue() {
        assertEquals(24L * 60L * 60L * 1000L, AuditSchedulePolicy.repeatIntervalMillis(AutoAuditInterval.DAILY))
        assertEquals(7L * 24L * 60L * 60L * 1000L, AuditSchedulePolicy.repeatIntervalMillis(AutoAuditInterval.WEEKLY))
        assertEquals(30L * 24L * 60L * 60L * 1000L, AuditSchedulePolicy.repeatIntervalMillis(AutoAuditInterval.MONTHLY))
    }
}
