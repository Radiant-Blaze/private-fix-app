package com.privatefix.app.core.storage

import com.privatefix.app.core.audit.AuditScheduler
import com.privatefix.app.data.models.StorageScanInterval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scheduled scan is notify-only; its timing rules stay pure and testable. */
class StorageScanSchedulePolicyTest {

    @Test
    fun onlyOffDisablesScheduledScans() {
        assertFalse(StorageScanSchedulePolicy.isEnabled(StorageScanInterval.OFF))
        assertTrue(StorageScanSchedulePolicy.isEnabled(StorageScanInterval.DAILY))
        assertTrue(StorageScanSchedulePolicy.isEnabled(StorageScanInterval.WEEKLY))
        assertTrue(StorageScanSchedulePolicy.isEnabled(StorageScanInterval.MONTHLY))
    }

    @Test
    fun firstRunAndElapsedIntervalRunButRecentManualScanDoesNot() {
        val now = 1_000_000_000L
        assertTrue(
            "a fresh opt-in has no last-scan stamp",
            StorageScanSchedulePolicy.shouldRun(
                StorageScanInterval.DAILY,
                lastScanMillis = 0L,
                nowMillis = now,
            ),
        )
        assertFalse(
            "a manual scan inside the interval must suppress the scheduled notification",
            StorageScanSchedulePolicy.shouldRun(
                StorageScanInterval.DAILY,
                lastScanMillis = now - StorageScanInterval.DAILY.intervalMillis + 1L,
                nowMillis = now,
            ),
        )
        assertTrue(
            "the interval boundary is inclusive",
            StorageScanSchedulePolicy.shouldRun(
                StorageScanInterval.DAILY,
                lastScanMillis = now - StorageScanInterval.DAILY.intervalMillis,
                nowMillis = now,
            ),
        )
        assertFalse(
            "off never runs even when the last stamp is old",
            StorageScanSchedulePolicy.shouldRun(
                StorageScanInterval.OFF,
                lastScanMillis = 0L,
                nowMillis = now,
            ),
        )
    }

    @Test
    fun repeatIntervalIsThePersistedEnumValue() {
        assertEquals(24L * 60L * 60L * 1000L, StorageScanSchedulePolicy.repeatIntervalMillis(StorageScanInterval.DAILY))
        assertEquals(
            7L * 24L * 60L * 60L * 1000L,
            StorageScanSchedulePolicy.repeatIntervalMillis(StorageScanInterval.WEEKLY),
        )
        assertEquals(
            30L * 24L * 60L * 60L * 1000L,
            StorageScanSchedulePolicy.repeatIntervalMillis(StorageScanInterval.MONTHLY),
        )
    }

    @Test
    fun scheduledScanNeverSharesTheAuditWorkChain() {
        assertNotEquals(AuditScheduler.UNIQUE_WORK_NAME, StorageScanScheduler.UNIQUE_WORK_NAME)
        assertNotEquals(AuditScheduler.WORK_TAG, StorageScanScheduler.WORK_TAG)
    }
}
