package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 97: a 25,000-candidate scan must expose only one bounded window to the
 * Compose list. The helper counts every match in one pass but never copies the
 * full filtered list, and "Show more" grows the bound without jumping to the end.
 */
class StorageCandidateWindowTest {

    private fun candidates(count: Int): List<StorageCandidate> = List(count) { index ->
        StorageCandidate(
            uriString = "content://test/file-$index",
            name = "file-$index.bin",
            relativePath = "Download/file-$index.bin",
            sizeBytes = 1_024L + index,
            modifiedMillis = 1_000L + index,
            reasons = if (index % 2 == 0) {
                listOf(CandidateReason.LARGE_FILE)
            } else {
                listOf(CandidateReason.OLD_FILE)
            },
        )
    }

    @Test
    fun largeScanReturnsOnlyTheFirstBoundedWindow() {
        val all = candidates(25_000)
        val window = StorageCandidateWindows.window(all, reason = null)

        assertEquals(StorageCandidateWindows.PAGE_SIZE, window.items.size)
        assertEquals(25_000, window.visibleTotal)
        assertTrue(window.hasMore)
        assertEquals("smallest file first, scan order preserved", all.first(), window.items.first())
    }

    @Test
    fun reasonFilterCountsEveryMatchButCopiesOnlyTheWindow() {
        val all = candidates(25_000)
        val window = StorageCandidateWindows.window(all, CandidateReason.LARGE_FILE)

        assertEquals(StorageCandidateWindows.PAGE_SIZE, window.items.size)
        assertEquals(12_500, window.visibleTotal)
        assertTrue(window.items.all { CandidateReason.LARGE_FILE in it.reasons })
    }

    @Test
    fun showMoreGrowsToTheNextBoundAndStopsAtTheTotal() {
        assertEquals(300, StorageCandidateWindows.nextLimit(150, visibleTotal = 25_000))
        assertEquals(170, StorageCandidateWindows.nextLimit(150, visibleTotal = 170))
        assertEquals(150, StorageCandidateWindows.nextLimit(150, visibleTotal = 10))
        assertEquals(150, StorageCandidateWindows.initialLimit())
    }

    @Test
    fun smallResultHasNoMorePage() {
        val window = StorageCandidateWindows.window(candidates(3), reason = null)
        assertEquals(3, window.items.size)
        assertEquals(3, window.visibleTotal)
        assertFalse(window.hasMore)
    }
}
