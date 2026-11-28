package com.privatefix.app.features.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W4: first-run ordering, one-prompt-at-a-time access selection, denial recovery and
 * the no-upload promise are pure decisions, so they are covered without a device.
 */
class PermissionPromptPolicyTest {

    @Test
    fun orientationRunsBeforeTheSetupChecklist() {
        assertEquals(
            OnboardingPrompt.TOUR,
            PermissionPromptPolicy.nextOnboardingPrompt(
                tourCompleted = false,
                setupChecklistDismissed = false,
            ),
        )
    }

    @Test
    fun checklistAppearsOnlyAfterTheTour() {
        assertEquals(
            OnboardingPrompt.CHECKLIST,
            PermissionPromptPolicy.nextOnboardingPrompt(
                tourCompleted = true,
                setupChecklistDismissed = false,
            ),
        )
    }

    @Test
    fun finishedOnboardingShowsNoPrompt() {
        assertEquals(
            OnboardingPrompt.NONE,
            PermissionPromptPolicy.nextOnboardingPrompt(
                tourCompleted = true,
                setupChecklistDismissed = true,
            ),
        )
    }

    @Test
    fun onlyOneMissingAccessIsSelectedAtATime() {
        assertEquals(
            AccessNeed.NOTIFICATIONS,
            PermissionPromptPolicy.firstMissingAccess(
                notificationsGranted = false,
                batteryOptimizationIgnored = false,
            ),
        )
        assertEquals(
            AccessNeed.BATTERY_OPTIMIZATION,
            PermissionPromptPolicy.firstMissingAccess(
                notificationsGranted = true,
                batteryOptimizationIgnored = false,
            ),
        )
        assertNull(
            PermissionPromptPolicy.firstMissingAccess(
                notificationsGranted = true,
                batteryOptimizationIgnored = true,
            ),
        )
    }

    @Test
    fun deniedNotificationStaysRecoverableUntilGrantedElsewhere() {
        // Denied notifications keep the first slot even when battery is already exempt;
        // nothing is skipped or silently marked done.
        assertEquals(
            AccessNeed.NOTIFICATIONS,
            PermissionPromptPolicy.firstMissingAccess(
                notificationsGranted = false,
                batteryOptimizationIgnored = true,
            ),
        )
        // Once Android settings grants it, the next missing item becomes available.
        assertEquals(
            AccessNeed.BATTERY_OPTIMIZATION,
            PermissionPromptPolicy.firstMissingAccess(
                notificationsGranted = true,
                batteryOptimizationIgnored = false,
            ),
        )
    }

    @Test
    fun monitorToggleExplainsBatteryOptimizationOnlyWhenNeeded() {
        // First emission restores existing state and must not prompt at launch.
        assertFalse(
            PermissionPromptPolicy.shouldExplainBatteryOptimizationOnMonitorChange(
                monitorWasEnabled = null,
                monitorEnabled = true,
                batteryOptimizationIgnored = false,
                promptAlreadyShown = false,
            ),
        )
        // User turns monitoring on: explain once.
        assertTrue(
            PermissionPromptPolicy.shouldExplainBatteryOptimizationOnMonitorChange(
                monitorWasEnabled = false,
                monitorEnabled = true,
                batteryOptimizationIgnored = false,
                promptAlreadyShown = false,
            ),
        )
        // Already exempt, already explained, or still off: no prompt.
        assertFalse(
            PermissionPromptPolicy.shouldExplainBatteryOptimizationOnMonitorChange(
                monitorWasEnabled = false,
                monitorEnabled = true,
                batteryOptimizationIgnored = true,
                promptAlreadyShown = false,
            ),
        )
        assertFalse(
            PermissionPromptPolicy.shouldExplainBatteryOptimizationOnMonitorChange(
                monitorWasEnabled = false,
                monitorEnabled = true,
                batteryOptimizationIgnored = false,
                promptAlreadyShown = true,
            ),
        )
        assertFalse(
            PermissionPromptPolicy.shouldExplainBatteryOptimizationOnMonitorChange(
                monitorWasEnabled = true,
                monitorEnabled = false,
                batteryOptimizationIgnored = false,
                promptAlreadyShown = false,
            ),
        )
    }

    @Test
    fun rationaleNeverStacksOnAnotherDialog() {
        assertFalse(PermissionPromptPolicy.canPresentRationale(true, false))
        assertFalse(PermissionPromptPolicy.canPresentRationale(false, true))
        assertFalse(PermissionPromptPolicy.canPresentRationale(true, true))
        assertTrue(PermissionPromptPolicy.canPresentRationale(false, false))
    }

    @Test
    fun everyRationaleKeepsNoUploadAndDenialCopy() {
        val rationales = listOf(
            PermissionPromptPolicy.rationale(AccessNeed.NOTIFICATIONS),
            PermissionPromptPolicy.rationale(AccessNeed.BATTERY_OPTIMIZATION),
            PermissionPromptPolicy.allFilesRationale,
        )
        rationales.forEach { rationale ->
            val body = rationale.body.lowercase()
            assertTrue(
                "${rationale.title} must keep the no-upload promise",
                body.contains("uploaded"),
            )
            assertTrue(
                "${rationale.title} must say access can be changed later",
                body.contains("later"),
            )
        }
        val denialCopy = rationales.joinToString(" ") { it.body.lowercase() }
        assertTrue(denialCopy.contains("decline"))
        assertTrue(denialCopy.contains("reverse") || denialCopy.contains("revoke"))
    }

    @Test
    fun rationaleAddsNoAdministrativeOrAccessibilityAccess() {
        val copy = listOf(
            PermissionPromptPolicy.rationale(AccessNeed.NOTIFICATIONS),
            PermissionPromptPolicy.rationale(AccessNeed.BATTERY_OPTIMIZATION),
            PermissionPromptPolicy.allFilesRationale,
        ).joinToString(" ") { "${it.title} ${it.body}" }.lowercase()
        listOf("accessibility", "device administrator", "vpn").forEach { forbidden ->
            assertFalse("rationale must not mention $forbidden", copy.contains(forbidden))
        }
    }

    @Test
    fun storageRationalePointsToScopedFolderAccess() {
        val body = PermissionPromptPolicy.allFilesRationale.body.lowercase()
        assertTrue(body.contains("folder access"))
        assertTrue(body.contains("scan"))
    }
}
