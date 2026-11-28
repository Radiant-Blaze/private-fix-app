package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.StorageSafety
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageClassifierTest {

    private val now = 10_000_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private fun file(
        name: String,
        path: String,
        size: Long,
        modified: Long = 0L,
    ) = StorageClassifier.FileInfo(
        uriString = "content://test/$path",
        name = name,
        relativePath = path,
        sizeBytes = size,
        modifiedMillis = modified,
    )

    @Test
    fun nomediaIsNeverACandidate() {
        val candidates = StorageClassifier.classify(
            listOf(file(".nomedia", "Downloads/.nomedia", 0)),
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun nestedNomediaIsExcluded() {
        val candidates = StorageClassifier.classify(
            listOf(file("x.tmp", "Downloads/sub/.nomedia/x.tmp", 10)),
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun tempExtensionAloneIsNotProofOfSafety() {
        val candidates = StorageClassifier.classify(
            listOf(file("update.tmp", "Downloads/update.tmp", 10)),
        )
        assertEquals(StorageSafety.REVIEW, candidates.single().safety)
        assertTrue(CandidateReason.TEMP_FILE in candidates.single().reasons)
    }

    @Test
    fun uppercaseAndPartialExtensionsAreClassified() {
        val candidates = StorageClassifier.classify(
            listOf(
                file("UPDATE.TMP", "Downloads/UPDATE.TMP", 10),
                file("movie.part", "Downloads/movie.part", 10),
            ),
        )
        assertEquals(2, candidates.size)
        assertTrue(
            candidates.all {
                CandidateReason.TEMP_FILE in it.reasons ||
                    CandidateReason.INCOMPLETE_DOWNLOAD in it.reasons
            },
        )
        assertTrue(candidates.all { it.safety == StorageSafety.REVIEW })
    }

    @Test
    fun mihonAndLargeFilesRequireReview() {
        val candidates = StorageClassifier.classify(
            listOf(
                file("chapter.cbz", "Mihon/downloads/chapter.cbz", 200L * 1024L * 1024L),
                file("duplicate.bin", "Downloads/duplicate.bin", 5),
                file("duplicate.bin", "Downloads/other/duplicate.bin", 5),
            ),
        )
        val mihon = candidates.first { it.name == "chapter.cbz" }
        assertEquals(StorageSafety.REVIEW, mihon.safety)
        assertTrue(CandidateReason.MIHON_MANAGED in mihon.reasons)
        assertTrue(CandidateReason.LARGE_FILE in mihon.reasons)
        assertTrue(
            candidates.filter { it.name == "duplicate.bin" }.all {
                it.safety == StorageSafety.REVIEW &&
                    CandidateReason.DUPLICATE_CANDIDATE in it.reasons
            },
        )
    }

    @Test
    fun configurableThresholdsChangeLargeAndOldClassification() {
        val candidate = StorageClassifier.classify(
            listOf(
                StorageClassifier.FileInfo(
                    uriString = "content://test/old.bin",
                    name = "old.bin",
                    relativePath = "Downloads/old.bin",
                    sizeBytes = 60L * 1024L * 1024L,
                    modifiedMillis = 1L,
                ),
            ),
            thresholds = StorageClassifier.Thresholds(
                largeFileBytes = 50L * 1024L * 1024L,
                oldFileDays = 1,
            ),
            nowMillis = 3L * 24L * 60L * 60L * 1000L,
        ).single()
        assertTrue(CandidateReason.LARGE_FILE in candidate.reasons)
        assertTrue(CandidateReason.OLD_FILE in candidate.reasons)
    }

    @Test
    fun zeroByteIsReviewNotSafe() {
        val candidate = StorageClassifier.classify(
            listOf(file("empty.dat", "Downloads/empty.dat", 0)),
        ).single()
        assertEquals(StorageSafety.REVIEW, candidate.safety)
        assertFalse(CandidateReason.TEMP_FILE in candidate.reasons)
    }

    @Test
    fun filesWithoutEvidenceAreDropped() {
        val candidates = StorageClassifier.classify(
            listOf(file("notes.bin", "Documents/notes.bin", 10)),
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun everyClassifiedCandidateStaysInReview() {
        val candidates = StorageClassifier.classify(
            listOf(
                file("a.tmp", "Downloads/a.tmp", 10),
                file("b.part", "Downloads/b.part", 10),
                file("zero.dat", "Downloads/zero.dat", 0),
                file("big.bin", "Documents/big.bin", 200L * 1024L * 1024L, modified = now),
                file("dup.bin", "Downloads/dup1.bin", 50),
                file("dup.bin", "Downloads/dup2.bin", 50),
                file("chapter.cbz", "Mihon/chapter.cbz", 10),
                file("wa.jpg", "WhatsApp/Media/wa.jpg", 10),
                file("tg.jpg", "Telegram/tg.jpg", 10),
                file("pic.jpg", "DCIM/pic.jpg", 10),
                file("old.bin", "Documents/old.bin", 10, modified = now - 200 * day),
            ),
            nowMillis = now,
        )
        assertEquals(11, candidates.size)
        assertTrue(candidates.all { it.safety == StorageSafety.REVIEW })
        assertTrue(
            candidates.all {
                val evidence = StorageClassifier.explain(it, candidates, nowMillis = now)
                evidence.candidate === it && evidence.lines.map { line -> line.reason } == it.reasons
            },
        )
    }

    // --- explain evidence --------------------------------------------------

    @Test
    fun explainReportsLargeFileThresholdInBinaryUnits() {
        val candidates = StorageClassifier.classify(
            listOf(file("video.mp4", "Movies/video.mp4", 100L * 1024L * 1024L, modified = now)),
            nowMillis = now,
        )
        val evidence = StorageClassifier.explain(candidates.single(), candidates, nowMillis = now)
        val large = evidence.lines.single { it.reason == CandidateReason.LARGE_FILE }
        assertEquals(
            "Size is 100.0 MiB; the configured large-file threshold is 100.0 MiB.",
            large.detail,
        )
        assertEquals(
            listOf(CandidateReason.LARGE_FILE, CandidateReason.PERSONAL_MEDIA),
            evidence.lines.map { it.reason },
        )
    }

    @Test
    fun explainUsesCustomThresholdValues() {
        val thresholds = StorageClassifier.Thresholds(largeFileBytes = 50L * 1024L * 1024L)
        val candidates = StorageClassifier.classify(
            listOf(file("video.bin", "Documents/video.bin", 60L * 1024L * 1024L, modified = now)),
            thresholds = thresholds,
            nowMillis = now,
        )
        val line = StorageClassifier.explain(candidates.single(), candidates, thresholds, now)
            .lines.single()
        assertEquals(
            "Size is 60.0 MiB; the configured large-file threshold is 50.0 MiB.",
            line.detail,
        )
    }

    @Test
    fun explainZeroByteShowsMeasuredSizeAndThreshold() {
        val thresholds = StorageClassifier.Thresholds(zeroByteThresholdBytes = 8L)
        val candidates = StorageClassifier.classify(
            listOf(file("small.dat", "Documents/small.dat", 5)),
            thresholds = thresholds,
            nowMillis = now,
        )
        val line = StorageClassifier.explain(candidates.single(), candidates, thresholds, now)
            .lines.single()
        assertEquals("Size is 5 B; the configured zero-byte threshold is ≤ 8 B.", line.detail)
    }

    @Test
    fun explainOldFileShowsMeasuredAgeAndThreshold() {
        val candidates = StorageClassifier.classify(
            listOf(file("old.bin", "Documents/old.bin", 10, modified = now - 95 * day)),
            nowMillis = now,
        )
        val line = StorageClassifier.explain(candidates.single(), candidates, nowMillis = now)
            .lines.single { it.reason == CandidateReason.OLD_FILE }
        assertEquals(
            "Last modified 95 day(s) ago; the configured old-file threshold is 90 day(s).",
            line.detail,
        )
    }

    @Test
    fun explainOldFileWithoutTimestampIsHonest() {
        val candidate = StorageCandidate(
            uriString = "content://test/stale",
            name = "old.bin",
            relativePath = "Documents/old.bin",
            sizeBytes = 10,
            modifiedMillis = 0L,
            reasons = listOf(CandidateReason.OLD_FILE),
        )
        val evidence = StorageClassifier.explain(candidate, listOf(candidate))
        assertEquals(
            "Modification time is unavailable, so the age label cannot be confirmed right now.",
            evidence.lines.single().detail,
        )
        assertTrue(evidence.duplicatePeers.isEmpty())
    }

    @Test
    fun explainDuplicateCountsOnlyOtherCandidatesWithSameNameAndSize() {
        val candidates = StorageClassifier.classify(
            listOf(
                file("dup.bin", "Downloads/a/dup.bin", 50),
                file("dup.bin", "Downloads/b/dup.bin", 50),
            ),
        )
        val first = candidates.first { it.relativePath == "Downloads/a/dup.bin" }
        val evidence = StorageClassifier.explain(first, candidates)
        assertEquals(listOf("Downloads/b/dup.bin"), evidence.duplicatePeers)
        assertEquals(
            "Same name and size as 1 other candidate(s). " +
                "Content equality is not verified until hashes are compared.",
            evidence.lines.single { it.reason == CandidateReason.DUPLICATE_CANDIDATE }.detail,
        )
        assertEquals(
            "Same name and size as 0 other candidate(s). " +
                "Content equality is not verified until hashes are compared.",
            StorageClassifier.explain(first, listOf(first))
                .lines.single().detail,
        )
    }

    @Test
    fun explainFlagsLabelsThatNoLongerMatchTheCurrentName() {
        val candidate = StorageCandidate(
            uriString = "content://test/renamed",
            name = "renamed.bin",
            relativePath = "Downloads/renamed.bin",
            sizeBytes = 10,
            modifiedMillis = 0L,
            reasons = listOf(CandidateReason.TEMP_FILE, CandidateReason.INCOMPLETE_DOWNLOAD),
        )
        val evidence = StorageClassifier.explain(candidate, listOf(candidate))
        assertEquals(
            listOf(CandidateReason.TEMP_FILE, CandidateReason.INCOMPLETE_DOWNLOAD),
            evidence.lines.map { it.reason },
        )
        assertEquals(
            "Labeled temporary by an earlier scan; the current name no longer matches " +
                "a temporary extension.",
            evidence.lines[0].detail,
        )
        assertEquals(
            "Labeled an incomplete download by an earlier scan; the current name no longer matches.",
            evidence.lines[1].detail,
        )
    }
}
