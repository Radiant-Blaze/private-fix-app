package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.StorageSafety
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletionManifestTest {

    private fun candidate(
        uri: String,
        name: String = uri.substringAfterLast('/'),
        bytes: Long = 10,
        reasons: List<CandidateReason> = listOf(CandidateReason.TEMP_FILE),
        safety: StorageSafety = StorageSafety.REVIEW,
        path: String = "Downloads/$name",
    ) = StorageCandidate(
        uriString = uri,
        name = name,
        relativePath = path,
        sizeBytes = bytes,
        modifiedMillis = 1,
        reasons = reasons,
        safety = safety,
    )

    @Test
    fun manifestContainsOnlySelectionAndExactTotals() {
        val manifest = DeletionManifest.from(
            candidates = listOf(
                candidate("a", bytes = 5),
                candidate("b", bytes = 10),
                candidate("c", bytes = 20),
            ),
            selectedUris = setOf("a", "c"),
        )
        assertEquals(2, manifest.count)
        assertEquals(25, manifest.totalBytes)
        assertEquals(setOf("a", "c"), manifest.entries.map { it.name }.toSet())
        assertEquals(2, manifest.uncertainCount)
    }

    @Test
    fun entriesAreOrderedByDescendingSizeAndKeepTheirReasons() {
        val manifest = DeletionManifest.from(
            candidates = listOf(
                candidate("a", bytes = 5, reasons = listOf(CandidateReason.ZERO_BYTE)),
                candidate("b", bytes = 90, reasons = listOf(CandidateReason.LARGE_FILE, CandidateReason.OLD_FILE)),
                candidate("c", bytes = 30, reasons = emptyList()),
            ),
            selectedUris = setOf("a", "b", "c"),
        )
        assertEquals(listOf("b", "c", "a"), manifest.entries.map { it.name })
        assertEquals(listOf(90L, 30L, 5L), manifest.entries.map { it.sizeBytes })
        assertEquals(
            listOf(CandidateReason.LARGE_FILE, CandidateReason.OLD_FILE),
            manifest.entries[0].reasons,
        )
    }

    @Test
    fun uncertainCountCountsOnlyReviewSafety() {
        val manifest = DeletionManifest.from(
            candidates = listOf(
                candidate("safe", safety = StorageSafety.SAFE),
                candidate("review", safety = StorageSafety.REVIEW),
            ),
            selectedUris = setOf("safe", "review"),
        )
        assertEquals(1, manifest.uncertainCount)
    }

    @Test
    fun byReasonAggregatesEveryLabelAcrossTheSelection() {
        val manifest = DeletionManifest.from(
            candidates = listOf(
                candidate("a", reasons = listOf(CandidateReason.TEMP_FILE, CandidateReason.LARGE_FILE)),
                candidate("b", reasons = listOf(CandidateReason.TEMP_FILE)),
                candidate("c", reasons = listOf(CandidateReason.TEMP_FILE)),
            ),
            selectedUris = setOf("a", "b"),
        )
        assertEquals(2, manifest.byReason.getValue(CandidateReason.TEMP_FILE))
        assertEquals(1, manifest.byReason.getValue(CandidateReason.LARGE_FILE))
        assertEquals(2, manifest.byReason.size)
    }

    @Test
    fun emptySelectionProducesEmptyManifest() {
        val manifest = DeletionManifest.from(
            candidates = listOf(candidate("a")),
            selectedUris = emptySet(),
        )
        assertEquals(0, manifest.count)
        assertEquals(0, manifest.totalBytes)
        assertTrue(manifest.entries.isEmpty())
        assertTrue(manifest.byReason.isEmpty())
        assertTrue(manifest.previewLines().isEmpty())
    }

    @Test
    fun permanentDeletionAndExifWarningsAreAlwaysPresent() {
        val manifest = DeletionManifest.from(
            candidates = listOf(candidate("a", reasons = listOf(CandidateReason.DUPLICATE_CANDIDATE))),
            selectedUris = setOf("a"),
        )
        assertTrue(manifest.warnings.any { it.contains("EXIF") })
        assertTrue(manifest.warnings.any { it.contains("irreversible") })
        assertTrue(manifest.warnings.any { it.contains("Duplicate") })
    }

    @Test
    fun warningsReflectTheExactSelectionConditions() {
        val localOnly = DeletionManifest.from(
            candidates = listOf(candidate("a", reasons = emptyList())),
            selectedUris = setOf("a"),
        )
        assertEquals(2, localOnly.warnings.size)
        assertTrue(localOnly.warnings.any { it.contains("EXIF") })
        assertTrue(localOnly.warnings.any { it.contains("irreversible") })
        assertFalse(localOnly.warnings.any { it.contains("Duplicate labels") })
        assertFalse(localOnly.warnings.any { it.contains("Provider files") })

        val providerDuplicate = "content://media/external/images/media/7"
        val withProvider = DeletionManifest.from(
            candidates = listOf(
                candidate(
                    uri = providerDuplicate,
                    name = "photo.jpg",
                    reasons = listOf(CandidateReason.DUPLICATE_CANDIDATE),
                ),
            ),
            selectedUris = setOf(providerDuplicate),
        )
        assertEquals(4, withProvider.warnings.size)
        assertTrue(withProvider.warnings[0].startsWith("Duplicate labels"))
        assertTrue(withProvider.warnings[1].startsWith("Provider files"))
        assertTrue(withProvider.warnings.any { it.contains("EXIF") })
        assertTrue(withProvider.warnings.any { it.contains("irreversible") })
    }

    @Test
    fun toTextRecordsExactTotalsAndEverySelectedFile() {
        val manifest = DeletionManifest.from(
            candidates = listOf(
                candidate("a", bytes = 10),
                candidate("b", bytes = 20, reasons = listOf(CandidateReason.DUPLICATE_CANDIDATE)),
            ),
            selectedUris = setOf("a", "b"),
        )
        val text = manifest.toText(exportedAtMillis = 0)

        assertTrue(text.startsWith("PrivateFix — pre-deletion manifest\n"))
        assertTrue(text.contains("Exported: 1970-01-01T00:00:00Z"))
        assertTrue(text.contains("Selected files: 2"))
        assertTrue(text.contains("Selected bytes: 30"))
        assertTrue(text.contains("Uncertain candidates: 2"))
        assertTrue(text.contains("Reasons:"))
        assertTrue(text.contains("  DUPLICATE_CANDIDATE: 1"))
        assertTrue(text.contains("  TEMP_FILE: 1"))
        assertTrue(text.contains("Selected files (the exact deletion input):"))
        // Largest first, with the exact per-file evidence.
        assertTrue(
            text.contains(
                "1. b\n   path: Downloads/b\n   bytes: 20\n   reasons: DUPLICATE_CANDIDATE\n",
            ),
        )
        assertTrue(
            text.contains(
                "2. a\n   path: Downloads/a\n   bytes: 10\n   reasons: TEMP_FILE\n",
            ),
        )
    }

    @Test
    fun toTextOfEmptySelectionStillReportsZeroAndOmitsReasonBlock() {
        val text = DeletionManifest.from(emptyList(), emptySet()).toText(exportedAtMillis = 0)
        assertTrue(text.contains("Selected files: 0"))
        assertTrue(text.contains("Selected bytes: 0"))
        assertTrue(text.contains("Uncertain candidates: 0"))
        assertFalse(text.contains("Reasons:"))
        assertTrue(text.contains("Selected files (the exact deletion input):\n\nWarnings:\n"))
        assertTrue(text.contains("- Photos and documents may contain EXIF/GPS metadata"))
    }

    @Test
    fun toTextMarksFilesWithNoRecordedReason() {
        val text = DeletionManifest.from(
            listOf(candidate("a", reasons = emptyList())),
            setOf("a"),
        ).toText(exportedAtMillis = 0)
        assertTrue(text.contains("   reasons: none recorded"))
    }

    @Test
    fun toTextEscapesLineBreaksInNamesPathsAndWarnings() {
        val manifest = DeletionManifest(
            entries = listOf(
                DeletionManifest.Entry(
                    name = "a\r\nb",
                    relativePath = "p\nq",
                    sizeBytes = 1,
                    reasons = listOf(CandidateReason.TEMP_FILE),
                ),
            ),
            totalBytes = 1,
            uncertainCount = 0,
            byReason = emptyMap(),
            warnings = listOf("warn\r\nline"),
        )
        val text = manifest.toText(exportedAtMillis = 0)

        assertTrue(text.contains("1. a  b"))
        assertTrue(text.contains("   path: p q"))
        assertTrue(text.contains("- warn  line"))
        assertFalse(text.contains("\r"))
        assertEquals(1, text.lines().count { it == "1. a  b" })
        assertEquals(1, text.lines().count { it == "   path: p q" })
    }

    @Test
    fun previewLinesShowNameAndPathWithinLimit() {
        val manifest = DeletionManifest.from(
            candidates = listOf(
                candidate("a", bytes = 30, path = "Downloads/first.tmp"),
                candidate("b", bytes = 20, path = "Downloads/second.tmp"),
                candidate("c", bytes = 10, path = "Downloads/third.tmp"),
            ),
            selectedUris = setOf("a", "b", "c"),
        )
        assertEquals(
            listOf("a · Downloads/first.tmp", "b · Downloads/second.tmp"),
            manifest.previewLines(limit = 2),
        )
        assertEquals(3, manifest.previewLines(limit = 99).size)
    }

    @Test
    fun deletionFailureReasonsKeepStableUserFacingCopy() {
        assertEquals("Cancelled before attempt", DeletionFailureReason.CANCELLED.label)
        assertTrue(DeletionFailureReason.CANCELLED.explanation.contains("never touched"))
        assertEquals(
            DeletionFailureReason.entries.map { it.label }.distinct(),
            DeletionFailureReason.entries.map { it.label },
        )
        assertTrue(DeletionFailureReason.entries.all { it.explanation.isNotBlank() })
    }

    // --- Read-only dry run -------------------------------------------------

    @Test
    fun dryRunReportsBlockedItemsAndExactReclaimableTotals() {
        val candidates = listOf(
            candidate("a", bytes = 10),
            candidate("b", bytes = 30),
            candidate("c", bytes = 20),
        )
        val progress = mutableListOf<Pair<Int, Int>>()
        val probed = mutableListOf<String>()
        val run = deletionDryRun(
            candidates = candidates,
            selectedUris = setOf("a", "b", "c"),
            trashSupported = false,
            onProgress = { done, total -> progress += done to total },
            probe = { probed += it.uriString; if (it.uriString == "b") DeletionFailureReason.PERMISSION_DENIED else null },
        )

        // Probed in the same largest-first order the manifest uses.
        assertEquals(listOf("b", "c", "a"), probed)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        assertEquals(3, run.selectedCount)
        assertEquals(2, run.reclaimableCount)
        assertEquals(30L, run.reclaimableBytes)
        assertEquals(1, run.blockedCount)
        assertEquals(30L, run.blockedBytes)
        assertEquals("b", run.blocked.single().name)
        assertEquals(DeletionFailureReason.PERMISSION_DENIED, run.blocked.single().reason)
        assertEquals(0, run.trashEligibleCount)
        assertEquals(3, run.permanentOnlyCount)
        assertFalse(run.trashSupported)
        assertTrue(run.warnings.any { it.contains("Android 11") })
        assertTrue(run.warnings.any { it.contains("failed the read-only checks") })
        assertTrue(run.warnings.any { it.contains("irreversible") })
    }

    @Test
    fun dryRunCountsOnlySelectedCandidates() {
        val probeUris = mutableListOf<String>()
        val run = deletionDryRun(
            candidates = listOf(
                candidate("selected", bytes = 10),
                candidate("ignored", bytes = 99),
            ),
            selectedUris = setOf("selected"),
            trashSupported = true,
            probe = { probeUris += it.uriString; null },
        )
        assertEquals(listOf("selected"), probeUris)
        assertEquals(1, run.selectedCount)
        assertEquals(10L, run.reclaimableBytes)
        assertEquals(0, run.blockedCount)
    }

    @Test
    fun dryRunSplitsTrashEligibleFromPermanentOnlyItems() {
        val media = "content://media/external/images/media/1"
        val safDocument = "content://com.android.externalstorage.documents/document/primary%3ADoc%2Fx.pdf"
        val run = deletionDryRun(
            candidates = listOf(
                candidate(media, name = "photo.jpg", bytes = 100),
                candidate(safDocument, name = "x.pdf", bytes = 50),
            ),
            selectedUris = setOf(media, safDocument),
            trashSupported = true,
        )

        assertEquals(2, run.reclaimableCount)
        assertEquals(150L, run.reclaimableBytes)
        assertEquals(1, run.trashEligibleCount)
        assertEquals(1, run.permanentOnlyCount)
        assertTrue(run.trashSupported)
        assertTrue(run.warnings.any { it.contains("1 selected item(s) cannot use the system trash") })
        assertTrue(run.warnings.any { it.contains("MediaStore items are counted optimistically") })
        assertFalse(run.warnings.any { it.contains("Android 11") })
    }

    @Test
    fun dryRunWithoutTrashSupportIsAlwaysPermanent() {
        val media = "content://media/external/video/media/9"
        val run = deletionDryRun(
            candidates = listOf(candidate(media, name = "clip.mp4", bytes = 7)),
            selectedUris = setOf(media),
            trashSupported = false,
        )
        assertEquals(0, run.trashEligibleCount)
        assertEquals(1, run.permanentOnlyCount)
        assertTrue(run.warnings.any { it.contains("permanent deletion is the only path") })
        assertFalse(run.warnings.any { it.contains("cannot use the system trash") })
    }

    @Test
    fun dryRunOfEmptySelectionNeverProbes() {
        var probes = 0
        var progressCalls = 0
        val run = deletionDryRun(
            candidates = listOf(candidate("a")),
            selectedUris = emptySet(),
            trashSupported = true,
            onProgress = { _, _ -> progressCalls++ },
            probe = { probes++; null },
        )
        assertEquals(0, probes)
        assertEquals(0, progressCalls)
        assertEquals(0, run.selectedCount)
        assertEquals(0, run.reclaimableCount)
        assertEquals(0L, run.reclaimableBytes)
        assertEquals(0, run.blockedCount)
        assertEquals(0, run.trashEligibleCount)
        assertEquals(0, run.permanentOnlyCount)
        assertTrue(run.blocked.isEmpty())
    }

    @Test
    fun cancelledProbeBlocksTheItemWithoutReclaimingIt() {
        val run = deletionDryRun(
            candidates = listOf(candidate("a", bytes = 12)),
            selectedUris = setOf("a"),
            trashSupported = false,
            probe = { DeletionFailureReason.CANCELLED },
        )
        assertEquals(DeletionFailureReason.CANCELLED, run.blocked.single().reason)
        assertEquals(0L, run.reclaimableBytes)
        assertEquals(12L, run.blockedBytes)
    }
}
