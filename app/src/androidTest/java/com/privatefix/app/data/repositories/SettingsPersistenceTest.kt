package com.privatefix.app.data.repositories

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.domain.StoragePreset
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.isIgnoredFinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies that Storage filter presets and finding acknowledgment/ignore state survive a
 * repository recreation, which is what a process restart does to the DataStore singleton.
 */
@RunWith(AndroidJUnit4::class)
class SettingsPersistenceTest {

    private lateinit var context: Context
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        repository = SettingsRepository(context)
        repository.clearStorageFilterPresets()
        repository.clearAcknowledgedFindings()
        repository.clearIgnoredFindings()
    }

    @After
    fun tearDown() = runBlocking {
        repository.clearStorageFilterPresets()
        repository.clearAcknowledgedFindings()
        repository.clearIgnoredFindings()
    }

    @Test
    fun savedPresetSurvivesRepositoryRecreationAndCanBeApplied() = runBlocking {
        assertTrue(
            repository.saveStorageFilterPreset(
                name = "Large downloads",
                reason = CandidateReason.LARGE_FILE,
                preset = StoragePreset.DOWNLOADS,
            ),
        )

        val recreated = SettingsRepository(context)
        val presets = recreated.storageFilterPresets.first()
        assertEquals(1, presets.size)
        val saved = presets.single()
        assertEquals("Large downloads", saved.name)
        assertEquals(CandidateReason.LARGE_FILE, saved.reason)
        assertEquals(StoragePreset.DOWNLOADS, saved.preset)

        recreated.applyStorageFilterPreset(saved.id)
        val applied = SettingsRepository(context).appliedStorageFilter.first()
        assertNotNull(applied)
        assertEquals(CandidateReason.LARGE_FILE, applied?.reason)
        assertEquals(StoragePreset.DOWNLOADS, applied?.preset)

        recreated.clearAppliedStorageFilterPreset()
        assertEquals(null, SettingsRepository(context).appliedStorageFilter.first())
    }

    @Test
    fun savingTheSameNameReplacesInPlaceAndDeletePersists() = runBlocking {
        repository.saveStorageFilterPreset(
            name = "Review",
            reason = CandidateReason.TEMP_FILE,
            preset = StoragePreset.TEMP_AND_PARTIAL,
        )
        val original = repository.storageFilterPresets.first().single()

        repository.saveStorageFilterPreset(
            name = "review",
            reason = CandidateReason.OLD_FILE,
            preset = StoragePreset.OLD,
        )
        val updated = SettingsRepository(context).storageFilterPresets.first().single()

        assertEquals(original.id, updated.id)
        assertEquals(CandidateReason.OLD_FILE, updated.reason)
        assertEquals(StoragePreset.OLD, updated.preset)

        repository.deleteStorageFilterPreset(updated.id)
        assertTrue(SettingsRepository(context).storageFilterPresets.first().isEmpty())
    }

    @Test
    fun acknowledgmentAndIgnoreRoundTripSurviveRecreation() = runBlocking {
        val check = check()
        val acknowledgmentAt = 1_700_000_000_000L
        val ignoredAt = 1_700_000_001_000L

        repository.acknowledgeFinding(check, acknowledgedAtMillis = acknowledgmentAt)
        repository.ignoreFinding(check, ignoredAtMillis = ignoredAt)

        val recreated = SettingsRepository(context)
        val acknowledgment = recreated.acknowledgedFindings.first().single()
        val ignored = recreated.ignoredFindings.first().single()

        assertEquals(check.id, acknowledgment.checkId)
        assertEquals(acknowledgmentAt, acknowledgment.acknowledgedAtMillis)
        assertEquals(CheckStatus.WARNING, acknowledgment.observedStatus)
        assertEquals(check.id, ignored.checkId)
        assertEquals(ignoredAt, ignored.ignoredAtMillis)
        assertTrue(isIgnoredFinding(check, ignored))
        assertFalse(isIgnoredFinding(check.copy(evidence = "changed"), ignored))

        recreated.unacknowledgeFinding(check.id)
        recreated.unignoreFinding(check.id)
        val afterUndo = SettingsRepository(context)
        assertTrue(afterUndo.acknowledgedFindings.first().isEmpty())
        assertTrue(afterUndo.ignoredFindings.first().isEmpty())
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
