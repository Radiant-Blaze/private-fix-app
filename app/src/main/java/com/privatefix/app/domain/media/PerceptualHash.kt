package com.privatefix.app.domain.media

/**
 * 64-bit difference hash (dHash) of a media item's downscaled luminance.
 *
 * The hash is a *similarity* signal only. It is deliberately not comparable to a
 * SHA-256 digest: two different files can share a perceptual hash, so a group of
 * matching hashes is never described as "identical".
 */
@JvmInline
value class PerceptualHash(val bits: Long) {

    /** Number of differing bits, 0..64. */
    fun distanceTo(other: PerceptualHash): Int = java.lang.Long.bitCount(bits xor other.bits)

    val hex: String
        get() = bits.toULong().toString(16).padStart(16, '0')
}

/** One hashed item. The id is the URI string so callers can map back to their model. */
data class HashedMedia(
    val id: String,
    val hash: PerceptualHash,
    val sizeBytes: Long = 0L,
)

/**
 * A group whose members are visually close. [maxDistance] is the largest pairwise
 * Hamming distance inside the group, so the caller can show how loose the match is.
 * Even a distance of 0 is only "visually equal", never byte-identical.
 */
data class SimilarMediaGroup(
    val ids: List<String>,
    val maxDistance: Int,
    val meanDistance: Double,
) {
    val isVisuallyEqual: Boolean get() = maxDistance == 0
}

const val DEFAULT_SIMILARITY_DISTANCE = 10

/**
 * Computes dHash from a luminance grid. Every target cell averages the source area
 * it covers, which tolerates arbitrary input sizes without requiring a Bitmap.
 */
fun dHashFromLuma(
    luma: IntArray,
    width: Int,
    height: Int,
    hashWidth: Int = 9,
    hashHeight: Int = 8,
): PerceptualHash? {
    if (width <= 0 || height <= 0 || hashWidth < 2 || hashHeight < 1) return null
    if ((hashWidth - 1).toLong() * hashHeight > 64L) return null
    if (luma.size.toLong() < width.toLong() * height.toLong()) return null

    val cells = IntArray(hashWidth * hashHeight)
    for (cy in 0 until hashHeight) {
        val yStart = ((cy.toLong() * height) / hashHeight).toInt().coerceIn(0, height - 1)
        val yEnd = ((((cy + 1).toLong() * height) / hashHeight).toInt())
            .coerceIn(yStart + 1, height)
        for (cx in 0 until hashWidth) {
            val xStart = ((cx.toLong() * width) / hashWidth).toInt().coerceIn(0, width - 1)
            val xEnd = ((((cx + 1).toLong() * width) / hashWidth).toInt())
                .coerceIn(xStart + 1, width)
            var sum = 0L
            var count = 0
            for (y in yStart until yEnd) {
                val row = y * width
                for (x in xStart until xEnd) {
                    sum += luma[row + x].toLong()
                    count++
                }
            }
            cells[cy * hashWidth + cx] =
                if (count == 0) luma[yStart * width + xStart] else (sum / count).toInt()
        }
    }

    var bits = 0L
    var bitIndex = 0
    for (row in 0 until hashHeight) {
        for (column in 0 until hashWidth - 1) {
            val left = cells[row * hashWidth + column]
            val right = cells[row * hashWidth + column + 1]
            if (left > right) bits = bits or (1L shl bitIndex)
            bitIndex++
        }
    }
    return PerceptualHash(bits)
}

/** Computes dHash from packed ARGB pixels using BT.601 luminance. */
fun dHashFromArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
    hashWidth: Int = 9,
    hashHeight: Int = 8,
): PerceptualHash? {
    if (width <= 0 || height <= 0) return null
    if (pixels.size.toLong() < width.toLong() * height.toLong()) return null
    val luma = IntArray(width * height)
    for (index in luma.indices) {
        val pixel = pixels[index]
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        luma[index] = (299 * red + 587 * green + 114 * blue) / 1000
    }
    return dHashFromLuma(luma, width, height, hashWidth, hashHeight)
}

/**
 * Greedy complete-linkage grouping: an item joins an existing cluster only when it
 * is within [maxDistance] of *every* member, which bounds the group's diameter and
 * avoids transitive chains that would otherwise merge unrelated photos.
 *
 * Input order is normalised (size desc, then id) so the same set produces the same
 * groups regardless of the order the caller discovered the files in.
 */
fun groupSimilarMedia(
    items: List<HashedMedia>,
    maxDistance: Int = DEFAULT_SIMILARITY_DISTANCE,
    minGroupSize: Int = 2,
): List<SimilarMediaGroup> {
    require(maxDistance in 0..64) { "Hamming threshold must be within 0..64" }
    if (minGroupSize < 2) return emptyList()

    val ordered = items.distinctBy { it.id }
        .sortedWith(compareByDescending<HashedMedia> { it.sizeBytes }.thenBy { it.id })
    val clusters = mutableListOf<MutableList<HashedMedia>>()
    ordered.forEach { item ->
        val target = clusters.firstOrNull { cluster ->
            cluster.all { member -> member.hash.distanceTo(item.hash) <= maxDistance }
        }
        if (target != null) {
            target.add(item)
        } else {
            clusters += mutableListOf(item)
        }
    }

    return clusters.filter { it.size >= minGroupSize }
        .map { cluster ->
            var largest = 0
            var sum = 0L
            var pairs = 0
            for (first in cluster.indices) {
                for (second in first + 1 until cluster.size) {
                    val distance = cluster[first].hash.distanceTo(cluster[second].hash)
                    largest = maxOf(largest, distance)
                    sum += distance
                    pairs++
                }
            }
            SimilarMediaGroup(
                ids = cluster.map { it.id }.sorted(),
                maxDistance = largest,
                meanDistance = if (pairs == 0) 0.0 else sum.toDouble() / pairs,
            )
        }
        .sortedWith(
            compareByDescending<SimilarMediaGroup> { it.ids.size }
                .thenBy { it.ids.firstOrNull().orEmpty() },
        )
}

/** Small helper used by tests and the UI to explain a numeric distance. */
fun isWithinSimilarity(distance: Int, threshold: Int = DEFAULT_SIMILARITY_DISTANCE): Boolean =
    threshold in 0..64 && distance in 0..threshold
