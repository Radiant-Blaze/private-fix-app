package com.privatefix.app.domain

import com.privatefix.app.data.models.StorageCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageExclusionsTest {

    private val tree = "content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FPrivate"
    private val child =
        "content://com.android.externalstorage.documents/document/primary%3ADCIM%2FPrivate%2Fphoto.jpg"
    private val sibling =
        "content://com.android.externalstorage.documents/document/primary%3ADCIM%2FPublic%2Fphoto.jpg"

    @Test
    fun normalizationTrimsSeparatorsAndRejectsBlankValues() {
        assertEquals("DCIM/Private", StorageExclusions.normalize("  DCIM/Private/  "))
        assertEquals("DCIM/Private", StorageExclusions.normalize("./DCIM//Private"))
        assertEquals("/storage/emulated/0/DCIM", StorageExclusions.normalize("/storage/emulated/0/DCIM/"))
        assertEquals(tree, StorageExclusions.normalize("$tree/"))
        assertNull(StorageExclusions.normalize("   "))
        assertNull(StorageExclusions.normalize("/"))
    }

    @Test
    fun protectedTreeCoversEveryDocumentBelowItButNotSiblings() {
        assertTrue(StorageExclusions.isProtected(child, "Private/photo.jpg", listOf(tree)))
        assertFalse(StorageExclusions.isProtected(sibling, "Public/photo.jpg", listOf(tree)))
    }

    @Test
    fun treeMatchingRespectsAuthorityAndDecodesDocumentIds() {
        val otherAuthority = tree.replace(
            "com.android.externalstorage.documents",
            "com.example.other.documents",
        )
        assertFalse(StorageExclusions.isProtected(child, "Private/photo.jpg", listOf(otherAuthority)))
        // Encoded and decoded forms of the same tree must both protect the file.
        val decodedTree = "content://com.android.externalstorage.documents/tree/primary:DCIM/Private"
        assertTrue(StorageExclusions.isProtected(child, "Private/photo.jpg", listOf(decodedTree)))
    }

    @Test
    fun absolutePathMatchesExactFolderAndChildrenOnly() {
        val root = "/storage/emulated/0/DCIM/Private"
        assertTrue(
            StorageExclusions.isProtected(
                "/storage/emulated/0/DCIM/Private/photo.jpg",
                "Shared storage 1/DCIM/Private/photo.jpg",
                listOf(root),
            ),
        )
        assertTrue(
            StorageExclusions.isProtected(
                "/storage/emulated/0/DCIM/Private",
                "Shared storage 1/DCIM/Private",
                listOf(root),
            ),
        )
        assertFalse(
            StorageExclusions.isProtected(
                "/storage/emulated/0/DCIM/Privated/photo.jpg",
                "Shared storage 1/DCIM/Privated/photo.jpg",
                listOf(root),
            ),
        )
    }

    @Test
    fun relativePathMatchesAtAnyDepthWithSegmentBoundaries() {
        val entry = "DCIM/Private"
        assertTrue(
            StorageExclusions.isProtected(
                "content://com.android.externalstorage.documents/document/primary%3ADCIM%2FPrivate%2Fa.jpg",
                "Selected folder/DCIM/Private/a.jpg",
                listOf(entry),
            ),
        )
        assertFalse(
            StorageExclusions.isProtected(
                "content://com.android.externalstorage.documents/document/primary%3ADCIM%2FPrivated%2Fa.jpg",
                "Selected folder/DCIM/Privated/a.jpg",
                listOf(entry),
            ),
        )
        // The scan-root display name differs between modes; the segment run still matches.
        assertTrue(
            StorageExclusions.isProtected(
                "/storage/emulated/0/DCIM/Private/a.jpg",
                "External storage 1/DCIM/Private/a.jpg",
                listOf(entry),
            ),
        )
    }

    @Test
    fun matchingIsCaseInsensitiveSoProtectionNeverSlips() {
        assertTrue(
            StorageExclusions.isProtected(
                "/storage/emulated/0/dcim/private/a.jpg",
                "Shared storage 1/dcim/private/a.jpg",
                listOf("/storage/emulated/0/DCIM/Private"),
            ),
        )
    }

    @Test
    fun filterCandidatesRemovesOnlyProtectedRows() {
        val candidates = listOf(
            candidate("/storage/emulated/0/DCIM/Private/a.jpg", "Shared storage 1/DCIM/Private/a.jpg"),
            candidate("/storage/emulated/0/DCIM/Public/b.jpg", "Shared storage 1/DCIM/Public/b.jpg"),
        )
        val filtered = StorageExclusions.filterCandidates(
            candidates,
            listOf("/storage/emulated/0/DCIM/Private"),
        )
        assertEquals(listOf(candidates[1]), filtered)
        assertEquals(candidates, StorageExclusions.filterCandidates(candidates, emptyList()))
    }

    @Test
    fun labelDecodesSafDocumentIdsForDisplay() {
        assertEquals("DCIM Private", StorageExclusions.label(tree))
        assertEquals("/storage/emulated/0/DCIM", StorageExclusions.label("/storage/emulated/0/DCIM"))
    }

    @Test
    fun duplicateDetectionIgnoresCaseAndTrailingSeparators() {
        val existing = listOf("/storage/emulated/0/DCIM/Private")
        assertTrue(StorageExclusions.isBlankOrDuplicate("/storage/emulated/0/DCIM/Private/", existing))
        assertTrue(StorageExclusions.isBlankOrDuplicate("   ", existing))
        assertFalse(StorageExclusions.isBlankOrDuplicate("/storage/emulated/0/DCIM/Public", existing))
    }

    private fun candidate(uri: String, path: String) = StorageCandidate(
        uriString = uri,
        name = uri.substringAfterLast('/'),
        relativePath = path,
        sizeBytes = 1L,
        modifiedMillis = 0L,
        reasons = emptyList(),
    )
}
