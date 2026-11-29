package com.privatefix.app.features.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageArchivePlannerTest {

    private fun source(name: String, size: Long = 1024, uri: String = "content://media/1/$name") =
        StorageArchivePlanner.ArchiveSource(uriString = uri, displayName = name, sizeBytes = size)

    @Test
    fun uniqueNameAvoidsOverwritingAndCaseInsensitiveCollisions() {
        assertEquals("photo.jpg", StorageArchivePlanner.uniqueName("photo.jpg", emptySet()))
        assertEquals(
            "photo (1).jpg",
            StorageArchivePlanner.uniqueName("photo.jpg", setOf("PHOTO.JPG")),
        )
        assertEquals(
            "photo (2).jpg",
            StorageArchivePlanner.uniqueName("photo.jpg", setOf("photo.jpg", "Photo (1).JPG")),
        )
        assertEquals(
            "README (1)",
            StorageArchivePlanner.uniqueName("README", setOf("readme")),
        )
    }

    @Test
    fun displayNamesAreSanitisedForProviders() {
        assertEquals("a_b_c", StorageArchivePlanner.sanitizeDisplayName("a/b\\c"))
        assertEquals("archived-file", StorageArchivePlanner.sanitizeDisplayName("   "))
        assertEquals("name", StorageArchivePlanner.sanitizeDisplayName("name..."))
        assertEquals(
            StorageArchivePlanner.MAX_DISPLAY_NAME_LENGTH,
            StorageArchivePlanner.sanitizeDisplayName("x".repeat(500)).length,
        )
    }

    @Test
    fun planDeduplicatesNamesAndKeepsExtension() {
        val plan = StorageArchivePlanner.plan(
            sources = listOf(source("photo.jpg", uri = "content://media/1"), source("photo.jpg", uri = "content://media/2")),
            existingDestinationNames = listOf("photo.jpg"),
        )

        assertEquals(2, plan.items.size)
        assertEquals("photo (1).jpg", plan.items[0].destinationName)
        assertEquals("photo (2).jpg", plan.items[1].destinationName)
        assertTrue(plan.rejected.isEmpty())
    }

    @Test
    fun planRejectsUnsupportedEmptyAndNamelessSources() {
        val plan = StorageArchivePlanner.plan(
            sources = listOf(
                source("relative.jpg", uri = "Download/relative.jpg"),
                source("empty.jpg", size = 0L),
                source("   ", uri = "content://media/blank"),
                source("ok.jpg"),
            ),
            existingDestinationNames = emptyList(),
        )

        assertEquals(1, plan.items.size)
        assertEquals("ok.jpg", plan.items.single().destinationName)
        assertEquals(3, plan.rejected.size)
        assertTrue(plan.rejected.keys.contains("Download/relative.jpg"))
        assertTrue(plan.rejected.keys.contains("content://media/1/empty.jpg"))
        assertTrue(plan.rejected.keys.contains("content://media/blank"))
    }

    @Test
    fun planRemovesDuplicateSourcesAndBoundsTheBatch() {
        val plan = StorageArchivePlanner.plan(
            sources = listOf(
                source("a.jpg", uri = "content://media/same"),
                source("a-again.jpg", uri = "content://media/same"),
                source("b.jpg", uri = "content://media/b"),
                source("c.jpg", uri = "content://media/c"),
            ),
            existingDestinationNames = emptyList(),
            maxItems = 2,
        )

        assertEquals(2, plan.items.size)
        assertEquals(1, plan.duplicatesRemoved)
        assertEquals(1, plan.truncatedCount)
        assertEquals(1, plan.rejected.size)
    }

    @Test
    fun absolutePathsAreAcceptedButOtherSchemesAreNot() {
        val plan = StorageArchivePlanner.plan(
            sources = listOf(
                source("absolute.jpg", uri = "/storage/emulated/0/DCIM/absolute.jpg"),
                source("file.jpg", uri = "file:///storage/emulated/0/file.jpg"),
            ),
            existingDestinationNames = emptyList(),
        )

        assertEquals(1, plan.items.size)
        assertTrue(plan.rejected.values.single().contains("content://"))
    }

    @Test
    fun stateMachinePreventsSkippingVerification() {
        val planned = StorageArchivePlanner.PlannedArchive(
            source = source("photo.jpg", size = 10),
            destinationName = "photo.jpg",
        )

        assertTrue(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.PLANNED,
                StorageArchivePlanner.ArchiveState.COPYING,
            ),
        )
        assertFalse(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.COPYING,
                StorageArchivePlanner.ArchiveState.VERIFIED,
            ),
        )
        assertFalse(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.PLANNED,
                StorageArchivePlanner.ArchiveState.VERIFIED,
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            StorageArchivePlanner.advance(planned, StorageArchivePlanner.ArchiveState.VERIFIED)
        }
    }

    @Test
    fun verifiedRequiresBytesAndDigestToAgree() {
        val planned = StorageArchivePlanner.PlannedArchive(
            source = source("photo.jpg", size = 10),
            destinationName = "photo.jpg",
        )
        var item = StorageArchivePlanner.advance(planned, StorageArchivePlanner.ArchiveState.COPYING)
        item = StorageArchivePlanner.advance(
            item,
            StorageArchivePlanner.ArchiveState.COPIED,
            destinationUri = "content://dest/1",
            bytesWritten = 10,
            sourceDigest = "abc",
        )
        assertFalse(item.verified)
        assertFalse(item.canDeleteSource())

        item = StorageArchivePlanner.advance(
            item,
            StorageArchivePlanner.ArchiveState.VERIFIED,
            verifiedBytes = 10,
            verifiedDigest = "abc",
        )
        assertTrue(item.verified)
        assertTrue(item.canDeleteSource())

        val mismatch = item.copy(verifiedBytes = 9)
        assertFalse(mismatch.verified)
        assertFalse(mismatch.canDeleteSource())

        val digestMismatch = item.copy(verifiedDigest = "def")
        assertFalse(digestMismatch.verified)
    }

    @Test
    fun failedCopyRollsBackAndCannotBeVerified() {
        val planned = StorageArchivePlanner.PlannedArchive(
            source = source("photo.jpg", size = 10),
            destinationName = "photo.jpg",
        )
        var item = StorageArchivePlanner.advance(planned, StorageArchivePlanner.ArchiveState.COPYING)
        item = StorageArchivePlanner.advance(
            item,
            StorageArchivePlanner.ArchiveState.FAILED,
            error = "provider rejected the write",
        )
        item = StorageArchivePlanner.advance(item, StorageArchivePlanner.ArchiveState.ROLLED_BACK)
        assertEquals(StorageArchivePlanner.ArchiveState.ROLLED_BACK, item.state)
        assertFalse(item.verified)
        assertFalse(item.canDeleteSource())
        assertFalse(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.ROLLED_BACK,
                StorageArchivePlanner.ArchiveState.VERIFIED,
            ),
        )
    }

    @Test
    fun sourceDeletionIsOnlyReachableFromVerified() {
        assertTrue(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.VERIFIED,
                StorageArchivePlanner.ArchiveState.SOURCE_DELETE_FAILED,
            ),
        )
        assertTrue(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.VERIFIED,
                StorageArchivePlanner.ArchiveState.SOURCE_DELETED,
            ),
        )
        assertFalse(
            StorageArchivePlanner.canTransition(
                StorageArchivePlanner.ArchiveState.COPIED,
                StorageArchivePlanner.ArchiveState.SOURCE_DELETED,
            ),
        )
    }

    @Test
    fun failedSourceDeletionCanBeRetriedButStillRequiresEvidence() {
        val planned = StorageArchivePlanner.PlannedArchive(
            source = source("photo.jpg", size = 10),
            destinationName = "photo.jpg",
        )
        var item = StorageArchivePlanner.advance(planned, StorageArchivePlanner.ArchiveState.COPYING)
        item = StorageArchivePlanner.advance(
            item,
            StorageArchivePlanner.ArchiveState.COPIED,
            destinationUri = "content://dest/1",
            bytesWritten = 10,
            sourceDigest = "abc",
        )
        item = StorageArchivePlanner.advance(
            item,
            StorageArchivePlanner.ArchiveState.VERIFIED,
            verifiedBytes = 10,
            verifiedDigest = "abc",
        )
        item = StorageArchivePlanner.advance(
            item,
            StorageArchivePlanner.ArchiveState.SOURCE_DELETE_FAILED,
            error = "provider denied delete",
        )

        assertTrue(item.canDeleteSource())
        assertFalse(item.verified)
        assertEquals(
            StorageArchivePlanner.ArchiveState.SOURCE_DELETED,
            StorageArchivePlanner.advance(
                item,
                StorageArchivePlanner.ArchiveState.SOURCE_DELETED,
            ).state,
        )

        val digestLost = item.copy(verifiedDigest = "other")
        assertFalse(digestLost.canDeleteSource())
    }

    @Test
    fun verificationMatchRequiresSameDigestAndSize() {
        assertTrue(
            StorageArchivePlanner.verificationMatches(10, "abc", 10, "abc"),
        )
        assertFalse(
            StorageArchivePlanner.verificationMatches(10, "abc", 11, "abc"),
        )
        assertFalse(
            StorageArchivePlanner.verificationMatches(10, "abc", 10, "def"),
        )
        assertFalse(
            StorageArchivePlanner.verificationMatches(10, null, 10, null),
        )
    }

    @Test
    fun journalCodecRoundTripsAwkwardValues() {
        val entry = StorageArchivePlanner.ArchiveJournalEntry(
            sourceUri = "content://media/1/photo\tname.jpg",
            destinationUri = "content://com.android.externalstorage.documents/document/primary%3AArchive",
            displayName = "photo (1).jpg",
            state = StorageArchivePlanner.ArchiveState.FAILED,
            bytesWritten = 42,
            sourceSizeBytes = 100,
            sourceDigest = "abc123",
            verifiedDigest = null,
            updatedAtMillis = 1_700_000_000_000,
            error = "line one\nline two\twith tab\\and slash",
        )

        val text = StorageArchivePlanner.JournalCodec.encode(listOf(entry))
        val decoded = StorageArchivePlanner.JournalCodec.decode(text)

        assertEquals(1, decoded.size)
        assertEquals(entry, decoded.single())
    }

    @Test
    fun journalCodecSkipsMalformedRecords() {
        val good = StorageArchivePlanner.ArchiveJournalEntry(
            sourceUri = "content://media/1",
            destinationUri = null,
            displayName = "a.jpg",
            state = StorageArchivePlanner.ArchiveState.PLANNED,
            bytesWritten = 0,
            sourceSizeBytes = 10,
            sourceDigest = null,
            verifiedDigest = null,
            updatedAtMillis = 1,
            error = null,
        )
        val text = "not-enough-fields\n" + StorageArchivePlanner.JournalCodec.encode(listOf(good))
        val decoded = StorageArchivePlanner.JournalCodec.decode(text)
        assertEquals(listOf(good), decoded)
        assertNull(decoded.single().destinationUri)
        assertNotNull(decoded.single().sourceUri)
    }
}
