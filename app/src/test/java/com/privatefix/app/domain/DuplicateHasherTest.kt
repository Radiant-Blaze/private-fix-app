package com.privatefix.app.domain

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateHasherTest {

    @Test
    fun uniqueSizesAreNeverHashed() = runBlocking {
        var hashes = 0
        val duplicates = DuplicateHasher.findExactDuplicates(
            listOf(
                DuplicateHasher.Entry("a", 1),
                DuplicateHasher.Entry("b", 2),
            ),
        ) {
            hashes++
            it.id
        }
        assertEquals(0, hashes)
        assertTrue(duplicates.isEmpty())
    }

    @Test
    fun onlySizeCollisionsReachTheHashCallback() = runBlocking {
        val attempted = mutableListOf<String>()
        val groups = DuplicateHasher.findDuplicateGroups(
            listOf(
                DuplicateHasher.Entry("unique-1", 1),
                DuplicateHasher.Entry("collision-1", 3),
                DuplicateHasher.Entry("unique-2", 2),
                DuplicateHasher.Entry("collision-2", 3),
            ),
            hash = { entry ->
                attempted += entry.id
                "digest-${entry.id}"
            },
        )
        assertEquals(listOf("collision-1", "collision-2"), attempted)
        assertTrue(groups.isEmpty())
    }

    @Test
    fun sameSizeDifferentContentIsNotADuplicate() = runBlocking {
        val content = mapOf("a" to "one", "b" to "two", "c" to "one")
        val duplicates = DuplicateHasher.findExactDuplicates(
            listOf(
                DuplicateHasher.Entry("a", 3),
                DuplicateHasher.Entry("b", 3),
                DuplicateHasher.Entry("c", 3),
            ),
        ) { content[it.id] }
        assertEquals(listOf("a", "c"), duplicates.values.single().sorted())
        assertEquals(1, duplicates.size)
    }

    @Test
    fun zeroByteGroupNeverHashes() = runBlocking {
        var hashes = 0
        val duplicates = DuplicateHasher.findExactDuplicates(
            listOf(DuplicateHasher.Entry("a", 0), DuplicateHasher.Entry("b", 0)),
        ) {
            hashes++
            "same"
        }
        assertEquals(0, hashes)
        assertTrue(duplicates.isEmpty())
    }

    @Test
    fun multipleGroupsAreOrderedByDescendingSize() = runBlocking {
        val digests = mapOf(
            "small-a" to "small-digest",
            "small-b" to "small-digest",
            "big-a" to "big-digest",
            "big-b" to "big-digest",
            "big-c" to "big-digest",
            "medium-a" to "medium-digest",
            "medium-b" to "medium-digest",
        )
        val groups = DuplicateHasher.findDuplicateGroups(
            listOf(
                DuplicateHasher.Entry("small-a", 5),
                DuplicateHasher.Entry("small-b", 5),
                DuplicateHasher.Entry("big-a", 90),
                DuplicateHasher.Entry("big-b", 90),
                DuplicateHasher.Entry("big-c", 90),
                DuplicateHasher.Entry("medium-a", 20),
                DuplicateHasher.Entry("medium-b", 20),
            ),
            hash = { digests.getValue(it.id) },
        )

        assertEquals(listOf(90L, 20L, 5L), groups.map { it.sizeBytes })
        assertEquals(listOf("big-a", "big-b", "big-c"), groups[0].ids)
        assertEquals("big-digest", groups[0].digest)
        assertEquals(listOf("medium-a", "medium-b"), groups[1].ids)
        assertEquals(listOf("small-a", "small-b"), groups[2].ids)
    }

    @Test
    fun equalSizeGroupsKeepStableDigestOrder() = runBlocking {
        val digests = mapOf("a" to "X", "b" to "X", "c" to "Y", "d" to "Y")
        val groups = DuplicateHasher.findDuplicateGroups(
            listOf(
                DuplicateHasher.Entry("a", 10),
                DuplicateHasher.Entry("b", 10),
                DuplicateHasher.Entry("c", 10),
                DuplicateHasher.Entry("d", 10),
            ),
            hash = { digests.getValue(it.id) },
        )

        // Both verified groups share a byte size; the stable sort must not reorder them.
        assertEquals(listOf("X", "Y"), groups.map { it.digest })
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), groups.map { it.ids })
        assertTrue(groups.all { it.sizeBytes == 10L })
    }

    @Test
    fun everyMemberOfAVerifiedGroupIsReportedWithNoImplicitWinner() = runBlocking {
        val groups = DuplicateHasher.findDuplicateGroups(
            listOf(
                DuplicateHasher.Entry("one", 7),
                DuplicateHasher.Entry("two", 7),
                DuplicateHasher.Entry("three", 7),
            ),
            hash = { "same" },
        )

        val group = groups.single()
        assertEquals(listOf("one", "two", "three"), group.ids)
        assertTrue(groups.none { it.ids.size <= 1 })
    }

    @Test
    fun unreadableEntriesReportHashedFalseAndAreExcluded() = runBlocking {
        val callbacks = mutableListOf<String>()
        val groups = DuplicateHasher.findDuplicateGroups(
            listOf(DuplicateHasher.Entry("readable", 4), DuplicateHasher.Entry("broken", 4)),
            hash = { if (it.id == "broken") null else "digest" },
            onHashed = { entry, hashed -> callbacks += "${entry.id}:$hashed" },
        )
        assertEquals(listOf("readable:true", "broken:false"), callbacks)
        assertTrue(groups.isEmpty())
    }

    @Test
    fun findExactDuplicatesMapsEachDigestToAllIds() = runBlocking {
        val digests = mapOf("a" to "X", "b" to "X", "c" to "Y", "d" to "Y", "e" to "Z")
        val duplicates = DuplicateHasher.findExactDuplicates(
            listOf(
                DuplicateHasher.Entry("a", 4),
                DuplicateHasher.Entry("b", 4),
                DuplicateHasher.Entry("c", 4),
                DuplicateHasher.Entry("d", 4),
                DuplicateHasher.Entry("e", 4),
            ),
            hash = { digests.getValue(it.id) },
        )
        assertEquals(setOf("X", "Y"), duplicates.keys)
        assertEquals(listOf("a", "b"), duplicates.getValue("X"))
        assertEquals(listOf("c", "d"), duplicates.getValue("Y"))
    }

    @Test
    fun buildGroupsIgnoresUnknownIdsAndSingletonDigests() {
        val groups = DuplicateHasher.buildGroups(
            entries = listOf(
                DuplicateHasher.Entry("a", 10),
                DuplicateHasher.Entry("b", 10),
                DuplicateHasher.Entry("c", 20),
                DuplicateHasher.Entry("d", 30),
                DuplicateHasher.Entry("e", 30),
            ),
            digestById = mapOf(
                "a" to "X",
                "b" to "X",
                "c" to "solo",
                "ghost" to "X",
                "d" to "Y",
                "e" to "Y",
            ),
        )
        // Largest verified group first; within a digest, ids keep their input order.
        assertEquals(listOf("Y", "X"), groups.map { it.digest })
        assertEquals(listOf(30L, 10L), groups.map { it.sizeBytes })
        assertEquals(listOf("d", "e"), groups[0].ids)
        assertEquals(listOf("a", "b"), groups[1].ids)
        assertTrue(groups.none { "ghost" in it.ids })
        assertTrue(groups.none { it.digest == "solo" })
    }

    @Test
    fun buildGroupsWithNoVerifiedDigestsIsEmpty() {
        assertTrue(
            DuplicateHasher.buildGroups(
                listOf(DuplicateHasher.Entry("a", 1), DuplicateHasher.Entry("b", 1)),
                emptyMap(),
            ).isEmpty(),
        )
    }

    @Test
    fun hashFileMatchesStandardSha256AndMissingFileIsNull() {
        val file = File.createTempFile("privatefix-duplicate-hash", ".bin")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                DuplicateHasher.hashFile(file),
            )
        } finally {
            file.delete()
        }
        assertNull(DuplicateHasher.hashFile(File(file, "missing")))
    }
}
