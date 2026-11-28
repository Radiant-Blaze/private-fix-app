package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate

/**
 * Bounded slice of the scan result that the Storage Care list is allowed to
 * compose. Large scans can hold up to 20,000 candidates; building one lazy item
 * per candidate would create thousands of item slots and path-key strings even
 * though only a screenful is visible. The window keeps composition and key
 * allocation proportional to what the user asked to see.
 */
data class StorageCandidateWindow(
    val items: List<StorageCandidate>,
    val visibleTotal: Int,
    val pageSize: Int,
) {
    val hasMore: Boolean
        get() = items.size < visibleTotal
}

object StorageCandidateWindows {

    /** Rows added by one "Show more" action. */
    const val PAGE_SIZE = 150

    /**
     * Filters by [reason] and returns at most [limit] rows while still counting
     * every match in a single pass. The input list is never copied in full.
     */
    fun window(
        candidates: List<StorageCandidate>,
        reason: CandidateReason?,
        limit: Int = PAGE_SIZE,
    ): StorageCandidateWindow {
        val cap = limit.coerceAtLeast(1)
        val first = ArrayList<StorageCandidate>(minOf(candidates.size, cap))
        var visible = 0
        candidates.forEach { candidate ->
            if (reason == null || reason in candidate.reasons) {
                visible++
                if (first.size < cap) first += candidate
            }
        }
        return StorageCandidateWindow(
            items = first,
            visibleTotal = visible,
            pageSize = cap,
        )
    }

    /** Next limit after "Show more"; never exceeds the filtered total. */
    fun nextLimit(current: Int, visibleTotal: Int, pageSize: Int = PAGE_SIZE): Int =
        (current + pageSize).coerceAtMost(visibleTotal.coerceAtLeast(pageSize))

    /** Limit reset when the filter or scan changes. */
    fun initialLimit(pageSize: Int = PAGE_SIZE): Int = pageSize.coerceAtLeast(1)
}
