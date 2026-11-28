package com.privatefix.app.domain.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FindingAcknowledgmentTest {

    @Test
    fun acknowledgmentCapturesStableIdAndObservedSnapshotWithoutChangingCheck() {
        val check = check()
        val acknowledgment = acknowledgeFinding(check, acknowledgedAtMillis = 123L)

        assertEquals("battery.temperature", acknowledgment.checkId)
        assertEquals(CheckStatus.WARNING, acknowledgment.observedStatus)
        assertEquals("42 C", acknowledgment.observedEvidence)
        assertEquals(123L, acknowledgment.acknowledgedAtMillis)
        assertEquals(FindingAcknowledgmentState.ACKNOWLEDGED, classifyAcknowledgment(check, acknowledgment))
        assertEquals(CheckStatus.WARNING, check.status)
        assertEquals("42 C", check.evidence)
    }

    @Test
    fun changedStatusOrEvidenceIsNotHiddenAsAcknowledged() {
        val original = check()
        val acknowledgment = acknowledgeFinding(original, acknowledgedAtMillis = 123L)

        val changedEvidence = original.copy(evidence = "45 C")
        val changedStatus = original.copy(status = CheckStatus.CRITICAL)

        assertEquals(FindingAcknowledgmentState.CHANGED, classifyAcknowledgment(changedEvidence, acknowledgment))
        assertEquals("45 C", changedEvidence.evidence)
        assertEquals(FindingAcknowledgmentState.CHANGED, classifyAcknowledgment(changedStatus, acknowledgment))
        assertEquals(CheckStatus.CRITICAL, changedStatus.status)
    }

    @Test
    fun absentOrDifferentCheckAcknowledgmentIsCurrent() {
        val check = check()
        val acknowledgment = acknowledgeFinding(check, acknowledgedAtMillis = 123L)

        assertEquals(FindingAcknowledgmentState.CURRENT, classifyAcknowledgment(check, null))
        assertEquals(
            FindingAcknowledgmentState.CURRENT,
            classifyAcknowledgment(check.copy(id = "battery.voltage"), acknowledgment),
        )
    }

    @Test
    fun ignoreCapturesTimestampAndOnlyMatchesTheObservedSnapshot() {
        val check = check()
        val ignored = ignoreFinding(check, ignoredAtMillis = 456L)

        assertEquals("battery.temperature", ignored.checkId)
        assertEquals(456L, ignored.ignoredAtMillis)
        assertTrue(isIgnoredFinding(check, ignored))
        assertFalse(isIgnoredFinding(check.copy(status = CheckStatus.CRITICAL), ignored))
        assertFalse(isIgnoredFinding(check.copy(evidence = "45 C"), ignored))
        assertFalse(isIgnoredFinding(check.copy(id = "battery.voltage"), ignored))
        assertFalse(isIgnoredFinding(check, null))
    }

    @Test
    fun changedFindingInvalidatesIgnoreWithoutChangingTheCheck() {
        val original = check()
        val ignored = ignoreFinding(original, ignoredAtMillis = 456L)
        val changed = original.copy(evidence = "48 C")

        assertFalse(isIgnoredFinding(changed, ignored))
        assertEquals("48 C", changed.evidence)
        assertEquals("42 C", original.evidence)
    }

    private fun check() = DiagnosticCheck(
        id = "battery.temperature",
        category = CheckCategory.BATTERY,
        name = "Battery temperature",
        status = CheckStatus.WARNING,
        severity = CheckSeverity.MEDIUM,
        confidence = CheckConfidence.HIGH,
        evidence = "42 C",
        expected = null,
        explanation = "Elevated temperature",
        recommendation = null,
        availability = CheckAvailability.PUBLIC_API,
        timestampMillis = 100L,
    )
}
