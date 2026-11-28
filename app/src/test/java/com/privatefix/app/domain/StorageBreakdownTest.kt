package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.StorageSafety
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageBreakdownTest {

    private val now = 2_000_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private fun file(
        path: String,
        bytes: Long,
        ageDays: Long,
        reason: CandidateReason = CandidateReason.TEMP_FILE,
        name: String = path.substringAfterLast('/'),
    ) = StorageCandidate(
        uriString = path,
        name = name,
        relativePath = path,
        sizeBytes = bytes,
        modifiedMillis = now - ageDays * day,
        reasons = listOf(reason),
        safety = StorageSafety.REVIEW,
    )

    @Test
    fun groupsByReasonFolderTypeAndAge() {
        val breakdown = StorageBreakdown.from(
            listOf(
                file("Download/a.tmp", 10, 1),
                file("Download/sub/b.pdf", 20, 40),
                file("Pictures/c.jpg", 30, 200),
            ),
            nowMillis = now,
        )
        assertEquals(3, breakdown.byReason.getValue(CandidateReason.TEMP_FILE).count)
        assertEquals(10, breakdown.byFolder.getValue("Download").bytes)
        assertEquals(20, breakdown.byFolder.getValue("Download/sub").bytes)
        assertEquals(1, breakdown.byType.getValue("pdf").count)
        assertEquals(1, breakdown.byAge.getValue("30–90 days").count)
        assertEquals(1, breakdown.byAge.getValue("90–365 days").count)
    }

    @Test
    fun unknownTimestampIsNotTreatedAsOld() {
        val unknown = file("Download/x.tmp", 5, 0).copy(modifiedMillis = 0)
        val breakdown = StorageBreakdown.from(listOf(unknown), nowMillis = now)
        assertEquals(1, breakdown.byAge.getValue("Unknown").count)
        assertTrue(breakdown.byAge.keys.none { it.contains("year") })
    }

    @Test
    fun candidateWithSeveralReasonsCountsInEveryReasonBucket() {
        val breakdown = StorageBreakdown.from(
            listOf(
                file("Download/big.tmp", 40, 1).copy(
                    reasons = listOf(CandidateReason.TEMP_FILE, CandidateReason.LARGE_FILE),
                ),
                file("Download/small.tmp", 10, 1),
            ),
            nowMillis = now,
        )
        assertEquals(50L, breakdown.byReason.getValue(CandidateReason.TEMP_FILE).bytes)
        assertEquals(2, breakdown.byReason.getValue(CandidateReason.TEMP_FILE).count)
        assertEquals(1, breakdown.byReason.getValue(CandidateReason.LARGE_FILE).count)
        assertEquals(40L, breakdown.byReason.getValue(CandidateReason.LARGE_FILE).bytes)
    }

    @Test
    fun folderAndTypeFallbacksAreStable() {
        val breakdown = StorageBreakdown.from(
            listOf(
                file("loose.tmp", 1, 1),
                file("Download/README", 1, 1, name = "README"),
                file("Download/.hidden", 1, 1, name = ".hidden"),
                file("Download/archive.tar.gz", 1, 1, name = "archive.tar.gz"),
                file("Download/UPPER.PDF", 1, 1, name = "UPPER.PDF"),
                file("Download/trailing.", 1, 1, name = "trailing."),
            ),
            nowMillis = now,
        )
        assertEquals(1, breakdown.byFolder.getValue("(root)").count)
        assertEquals(5, breakdown.byFolder.getValue("Download").count)
        assertEquals(3, breakdown.byType.getValue("(none)").count) // README, .hidden, trailing.
        assertEquals(1, breakdown.byType.getValue("gz").count)
        assertEquals(1, breakdown.byType.getValue("pdf").count)
    }

    @Test
    fun ageBucketsRespectExactBoundaries() {
        val breakdown = StorageBreakdown.from(
            listOf(
                file("a.tmp", 1, 29),
                file("b.tmp", 1, 30),
                file("c.tmp", 1, 89),
                file("d.tmp", 1, 90),
                file("e.tmp", 1, 364),
                file("f.tmp", 1, 365),
            ),
            nowMillis = now,
        )
        assertEquals(1, breakdown.byAge.getValue("Under 30 days").count)
        assertEquals(2, breakdown.byAge.getValue("30–90 days").count)
        assertEquals(2, breakdown.byAge.getValue("90–365 days").count)
        assertEquals(1, breakdown.byAge.getValue("Over 1 year").count)
    }

    // --- Treemap -----------------------------------------------------------

    private fun breakdown(folders: Map<String, StorageBreakdown.Bucket>) = StorageBreakdown(
        byReason = emptyMap(),
        byFolder = folders,
        byType = emptyMap(),
        byAge = emptyMap(),
    )

    private fun List<TreemapTile>.area(): Double =
        sumOf { ((it.right - it.left) * (it.bottom - it.top)).toDouble() }

    @Test
    fun emptyBreakdownHasNoTreemap() {
        assertTrue(StorageBreakdown.from(emptyList(), nowMillis = now).treemap().isEmpty())
        assertTrue(breakdown(emptyMap()).treemap().isEmpty())
    }

    @Test
    fun treemapProportionsFollowFolderBytes() {
        val tiles = breakdown(
            mapOf(
                "Download" to StorageBreakdown.Bucket(count = 3, bytes = 30),
                "Pictures" to StorageBreakdown.Bucket(count = 1, bytes = 10),
            ),
        ).treemap()

        assertEquals(listOf("Download", "Pictures"), tiles.map { it.label })
        assertEquals(3, tiles[0].count)
        assertEquals(30L, tiles[0].bytes)
        assertEquals(0f, tiles[0].left, 1e-5f)
        assertEquals(0f, tiles[0].top, 1e-5f)
        assertEquals(0.75f, tiles[0].right - tiles[0].left, 1e-5f)
        assertEquals(0.25f, tiles[1].right - tiles[1].left, 1e-5f)
        assertEquals(0.75f, tiles[1].left, 1e-5f)
        assertEquals(1.0, tiles.area(), 1e-5)
    }

    @Test
    fun equallySizedFoldersSplitTheCanvasEvenly() {
        val tiles = breakdown(
            mapOf(
                "A" to StorageBreakdown.Bucket(count = 1, bytes = 10),
                "B" to StorageBreakdown.Bucket(count = 1, bytes = 10),
            ),
        ).treemap()
        assertEquals(0.5f, tiles[0].right - tiles[0].left, 1e-5f)
        assertEquals(0.5f, tiles[1].right - tiles[1].left, 1e-5f)
        assertEquals(1.0, tiles.area(), 1e-5)
    }

    @Test
    fun singleFolderFillsTheWholeCanvas() {
        val tile = breakdown(
            mapOf("Only" to StorageBreakdown.Bucket(count = 2, bytes = 100)),
        ).treemap().single()
        assertEquals(TreemapTile("Only", 100, 2, 0f, 0f, 1f, 1f), tile)
    }

    @Test
    fun zeroByteFoldersFallBackToFileCounts() {
        val tiles = breakdown(
            mapOf(
                "ManyEmpty" to StorageBreakdown.Bucket(count = 3, bytes = 0),
                "OneEmpty" to StorageBreakdown.Bucket(count = 1, bytes = 0),
            ),
        ).treemap()

        assertEquals(listOf("ManyEmpty", "OneEmpty"), tiles.map { it.label })
        assertEquals(0.75f, tiles[0].right - tiles[0].left, 1e-5f)
        assertEquals(0.25f, tiles[1].right - tiles[1].left, 1e-5f)
        assertTrue(tiles.all { it.bytes == 0L })
        assertEquals(1.0, tiles.area(), 1e-5)
    }

    @Test
    fun singleZeroByteFolderStillRenders() {
        val tile = breakdown(
            mapOf("Empty" to StorageBreakdown.Bucket(count = 1, bytes = 0)),
        ).treemap().single()
        assertEquals(TreemapTile("Empty", 0, 1, 0f, 0f, 1f, 1f), tile)
    }

    @Test
    fun zeroCountBucketIsDropped() {
        assertTrue(
            breakdown(mapOf("Ghost" to StorageBreakdown.Bucket(count = 0, bytes = 0)))
                .treemap()
                .isEmpty(),
        )
    }

    @Test
    fun foldersBeyondLimitAreFoldedIntoOneOtherTile() {
        val folders = mapOf(
            "A" to StorageBreakdown.Bucket(count = 1, bytes = 50),
            "B" to StorageBreakdown.Bucket(count = 1, bytes = 30),
            "C" to StorageBreakdown.Bucket(count = 2, bytes = 15),
            "D" to StorageBreakdown.Bucket(count = 3, bytes = 5),
        )
        val tiles = breakdown(folders).treemap(limit = 2)

        assertEquals(listOf("A", "B", "Other folders (2)"), tiles.map { it.label })
        assertEquals(20L, tiles[2].bytes)
        assertEquals(5, tiles[2].count)
        assertEquals(1.0, tiles.area(), 1e-5)
        assertTrue(
            tiles.all {
                it.left >= 0f && it.top >= 0f &&
                    it.right <= 1f + 1e-5f && it.bottom <= 1f + 1e-5f &&
                    it.left < it.right && it.top < it.bottom
            },
        )
    }

    @Test
    fun limitAboveFolderCountAddsNoOtherTile() {
        val tiles = breakdown(
            mapOf(
                "A" to StorageBreakdown.Bucket(count = 1, bytes = 10),
                "B" to StorageBreakdown.Bucket(count = 1, bytes = 5),
            ),
        ).treemap(limit = 10)
        assertEquals(listOf("A", "B"), tiles.map { it.label })
    }

    @Test
    fun nonPositiveLimitStillShowsLargestFolderAndFold() {
        val tiles = breakdown(
            mapOf(
                "A" to StorageBreakdown.Bucket(count = 1, bytes = 10),
                "B" to StorageBreakdown.Bucket(count = 1, bytes = 5),
                "C" to StorageBreakdown.Bucket(count = 1, bytes = 1),
            ),
        ).treemap(limit = 0)
        assertEquals(listOf("A", "Other folders (2)"), tiles.map { it.label })
        assertEquals(6L, tiles[1].bytes)
    }
}
