package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate

/** Aggregate view over the current preview, not a filesystem measurement. */
data class StorageBreakdown(
    val byReason: Map<CandidateReason, Bucket>,
    val byFolder: Map<String, Bucket>,
    val byType: Map<String, Bucket>,
    val byAge: Map<String, Bucket>,
) {
    data class Bucket(val count: Int, val bytes: Long)

    companion object {
        fun from(
            candidates: List<StorageCandidate>,
            nowMillis: Long = System.currentTimeMillis(),
        ): StorageBreakdown {
            fun bucket(group: (StorageCandidate) -> String): Map<String, Bucket> =
                candidates.groupBy(group).mapValues { (_, list) ->
                    Bucket(list.size, list.sumOf { it.sizeBytes })
                }
            return StorageBreakdown(
                byReason = candidates
                    .flatMap { candidate -> candidate.reasons.map { it to candidate } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, list) -> Bucket(list.size, list.sumOf { it.sizeBytes }) },
                byFolder = bucket { candidate ->
                    candidate.relativePath.substringBeforeLast('/', "(root)").ifBlank { "(root)" }
                },
                byType = bucket { candidate ->
                    val name = candidate.name
                    val dot = name.lastIndexOf('.')
                    if (dot > 0 && dot < name.lastIndex) name.substring(dot + 1).lowercase() else "(none)"
                },
                byAge = bucket { candidate ->
                    when {
                        candidate.modifiedMillis <= 0L -> "Unknown"
                        nowMillis - candidate.modifiedMillis >= 365L * 24 * 60 * 60 * 1000 -> "Over 1 year"
                        nowMillis - candidate.modifiedMillis >= 90L * 24 * 60 * 60 * 1000 -> "90–365 days"
                        nowMillis - candidate.modifiedMillis >= 30L * 24 * 60 * 60 * 1000 -> "30–90 days"
                        else -> "Under 30 days"
                    }
                },
            )
        }
    }
}

/**
 * A normalized rectangle (0f..1f on both axes) for a simple folder treemap.
 * Tiles are derived from the current candidate set only; they are not a disk map.
 */
data class TreemapTile(
    val label: String,
    val bytes: Long,
    val count: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

private data class TreemapSegment(
    val label: String,
    val bytes: Long,
    val count: Int,
    val weight: Double,
)

/**
 * Builds a proportional treemap of the largest candidate folders. Beyond `limit`
 * folders the remainder is folded into one "Other folders" tile so labels stay
 * readable. When every folder is zero-byte, tile areas fall back to file counts.
 */
fun StorageBreakdown.treemap(limit: Int = 8): List<TreemapTile> {
    if (byFolder.isEmpty()) return emptyList()
    val sorted = byFolder.entries.sortedByDescending { it.value.bytes }
    val head = sorted.take(limit.coerceAtLeast(1))
    val tail = sorted.drop(head.size)
    val segments = buildList {
        head.forEach { (label, bucket) ->
            add(
                TreemapSegment(
                    label = label,
                    bytes = bucket.bytes,
                    count = bucket.count,
                    weight = if (bucket.bytes > 0L) bucket.bytes.toDouble() else bucket.count.toDouble(),
                ),
            )
        }
        if (tail.isNotEmpty()) {
            val bytes = tail.sumOf { it.value.bytes }
            val count = tail.sumOf { it.value.count }
            add(
                TreemapSegment(
                    label = "Other folders (${tail.size})",
                    bytes = bytes,
                    count = count,
                    weight = if (bytes > 0L) bytes.toDouble() else count.toDouble(),
                ),
            )
        }
    }.filter { it.count > 0 && it.weight > 0.0 }
    if (segments.isEmpty()) return emptyList()
    val output = mutableListOf<TreemapTile>()
    layoutTreemap(segments, 0f, 0f, 1f, 1f, output)
    return output
}

private fun layoutTreemap(
    items: List<TreemapSegment>,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    output: MutableList<TreemapTile>,
) {
    if (items.isEmpty()) return
    if (items.size == 1) {
        val item = items.first()
        output += TreemapTile(item.label, item.bytes, item.count, left, top, right, bottom)
        return
    }
    val totalWeight = items.sumOf { it.weight }
    if (totalWeight <= 0.0) return
    var accumulated = 0.0
    var splitIndex = 1
    var bestDistance = Double.MAX_VALUE
    for (index in 0 until items.size - 1) {
        accumulated += items[index].weight
        val distance = kotlin.math.abs(accumulated - totalWeight / 2.0)
        if (distance < bestDistance) {
            bestDistance = distance
            splitIndex = index + 1
        }
    }
    val first = items.take(splitIndex)
    val second = items.drop(splitIndex)
    val firstWeight = first.sumOf { it.weight }
    val ratio = (firstWeight / totalWeight).coerceIn(0.02, 0.98).toFloat()
    val width = right - left
    val height = bottom - top
    if (width >= height) {
        val middle = left + width * ratio
        layoutTreemap(first, left, top, middle, bottom, output)
        layoutTreemap(second, middle, top, right, bottom, output)
    } else {
        val middle = top + height * ratio
        layoutTreemap(first, left, top, right, middle, output)
        layoutTreemap(second, left, middle, right, bottom, output)
    }
}

/**
 * Difference between the current candidate list and the previously completed scan
 * held in memory. Nothing is persisted, so this resets when the app process ends.
 */
data class ScanDiff(
    val previousCount: Int,
    val currentCount: Int,
    val addedCount: Int,
    val addedBytes: Long,
    val removedCount: Int,
    val removedBytes: Long,
    val sizeChangedCount: Int,
    val sizeDeltaBytes: Long,
) {
    val hasChanges: Boolean
        get() = addedCount > 0 || removedCount > 0 || sizeChangedCount > 0

    companion object {
        fun between(previous: List<StorageCandidate>, current: List<StorageCandidate>): ScanDiff {
            val previousByUri = previous.associateBy { it.uriString }
            val currentByUri = current.associateBy { it.uriString }
            val added = currentByUri.keys - previousByUri.keys
            val removed = previousByUri.keys - currentByUri.keys
            val common = currentByUri.keys intersect previousByUri.keys
            var sizeChanged = 0
            var sizeDelta = 0L
            common.forEach { uri ->
                val before = previousByUri.getValue(uri).sizeBytes
                val after = currentByUri.getValue(uri).sizeBytes
                if (before != after) {
                    sizeChanged++
                    sizeDelta += after - before
                }
            }
            return ScanDiff(
                previousCount = previous.size,
                currentCount = current.size,
                addedCount = added.size,
                addedBytes = added.sumOf { currentByUri.getValue(it).sizeBytes },
                removedCount = removed.size,
                removedBytes = removed.sumOf { previousByUri.getValue(it).sizeBytes },
                sizeChangedCount = sizeChanged,
                sizeDeltaBytes = sizeDelta,
            )
        }
    }
}

