package com.privatefix.app.domain.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptualHashTest {

    private fun descendingRows(width: Int = 9, height: Int = 8): IntArray =
        IntArray(width * height) { index ->
            (width - 1 - (index % width)) * 10
        }

    private fun checkerboard(width: Int = 9, height: Int = 8): IntArray =
        IntArray(width * height) { index ->
            val x = index % width
            if (x % 2 == 0) 255 else 0
        }

    private fun flat(value: Int, width: Int = 9, height: Int = 8): IntArray =
        IntArray(width * height) { value }

    @Test
    fun identicalPixelGridsProduceDistanceZero() {
        val pixels = descendingRows()
        val first = dHashFromLuma(pixels, 9, 8)
        val second = dHashFromLuma(pixels, 9, 8)

        assertNotNull(first)
        assertNotNull(second)
        assertEquals(0, first!!.distanceTo(second!!))
        assertEquals("ffffffffffffffff", first!!.hex)
    }

    @Test
    fun downscaledCopiesOfTheSamePatternAgree() {
        val small = dHashFromLuma(descendingRows(9, 8), 9, 8)
        val large = dHashFromLuma(descendingRows(36, 32), 36, 32)

        assertNotNull(small)
        assertNotNull(large)
        assertEquals(0, small!!.distanceTo(large!!))
    }

    @Test
    fun oppositePatternsDifferInEveryBit() {
        val first = dHashFromLuma(checkerboard(), 9, 8)!!
        val second = dHashFromLuma(
            IntArray(9 * 8) { index -> if ((index % 9) % 2 == 0) 0 else 255 },
            9,
            8,
        )!!
        assertEquals(64, first.distanceTo(second))
    }

    @Test
    fun flatImageIsStableAndDifferentFromCheckerboard() {
        val flatHash = dHashFromLuma(flat(128), 9, 8)!!
        val checker = dHashFromLuma(checkerboard(), 9, 8)!!
        assertEquals(0L, flatHash.bits)
        assertTrue(flatHash.distanceTo(checker) > 0)
    }

    @Test
    fun argbUsesLuminanceAndIgnoresAlpha() {
        val red = IntArray(9 * 8) { 0xFFFF0000.toInt() }
        val dimRed = IntArray(9 * 8) { 0x80FF0000.toInt() }
        val redHash = dHashFromArgb(red, 9, 8)
        val dimHash = dHashFromArgb(dimRed, 9, 8)
        assertNotNull(redHash)
        assertEquals(redHash!!.bits, dimHash!!.bits)
    }

    @Test
    fun invalidDimensionsAreRejected() {
        assertNull(dHashFromLuma(IntArray(0), 0, 0))
        assertNull(dHashFromLuma(IntArray(4), 3, 3))
        assertNull(dHashFromLuma(IntArray(9 * 8), 9, 8, hashWidth = 1))
        assertNull(dHashFromArgb(IntArray(2), 2, 2))
    }

    @Test
    fun groupsOnlyIncludeVisuallyCloseMembers() {
        val items = listOf(
            HashedMedia("b.jpg", PerceptualHash(0b1L), 500),
            HashedMedia("a.jpg", PerceptualHash(0L), 500),
            HashedMedia("far.jpg", PerceptualHash(0xFFFFL), 500),
        )

        val groups = groupSimilarMedia(items, maxDistance = 1)

        assertEquals(1, groups.size)
        assertEquals(listOf("a.jpg", "b.jpg"), groups.single().ids)
        assertEquals(1, groups.single().maxDistance)
        assertFalse(groups.single().isVisuallyEqual)
    }

    @Test
    fun completeLinkagePreventsTransitiveChaining() {
        val items = listOf(
            HashedMedia("a", PerceptualHash(0L), 10),
            HashedMedia("b", PerceptualHash(0b1L), 10),
            HashedMedia("c", PerceptualHash(0b11L), 10),
        )

        // a-b distance 1, b-c distance 1, but a-c distance 2. With a threshold of
        // 1 the third item cannot join the first cluster.
        val groups = groupSimilarMedia(items, maxDistance = 1)

        assertEquals(1, groups.size)
        assertEquals(listOf("a", "b"), groups.single().ids)
    }

    @Test
    fun groupingIsDeterministicAcrossInputOrder() {
        val items = listOf(
            HashedMedia("a", PerceptualHash(0L), 10),
            HashedMedia("b", PerceptualHash(0L), 10),
            HashedMedia("c", PerceptualHash(0xFFFFL), 20),
            HashedMedia("d", PerceptualHash(0xFFFFL), 20),
        )

        val forward = groupSimilarMedia(items, maxDistance = 0)
        val reversed = groupSimilarMedia(items.reversed(), maxDistance = 0)

        assertEquals(forward, reversed)
        assertEquals(2, forward.size)
    }

    @Test
    fun identicalHashesAreStillOnlyVisuallyEqual() {
        val group = groupSimilarMedia(
            listOf(
                HashedMedia("one", PerceptualHash(0L), 1),
                HashedMedia("two", PerceptualHash(0L), 1),
            ),
            maxDistance = 0,
        ).single()

        assertTrue(group.isVisuallyEqual)
        // The API deliberately exposes no "identical" property: only SHA-256 can
        // establish byte identity.
        assertEquals(0, group.maxDistance)
    }

    @Test
    fun duplicateIdsAreCountedOnce() {
        val groups = groupSimilarMedia(
            listOf(
                HashedMedia("same", PerceptualHash(0L), 1),
                HashedMedia("same", PerceptualHash(0L), 1),
                HashedMedia("other", PerceptualHash(0L), 1),
            ),
            maxDistance = 0,
        )
        assertEquals(listOf("other", "same"), groups.single().ids)
    }

    @Test
    fun invalidThresholdIsRejected() {
        val items = listOf(HashedMedia("a", PerceptualHash(0L), 1))
        val failure = runCatching { groupSimilarMedia(items, maxDistance = 65) }
        assertTrue(failure.isFailure)
    }

    @Test
    fun similarityHelperRejectsOutOfRangeValues() {
        assertTrue(isWithinSimilarity(5, 10))
        assertFalse(isWithinSimilarity(11, 10))
        assertFalse(isWithinSimilarity(-1, 10))
        assertFalse(isWithinSimilarity(5, 65))
    }
}
