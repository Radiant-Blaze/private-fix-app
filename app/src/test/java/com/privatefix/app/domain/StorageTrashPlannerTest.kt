package com.privatefix.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageTrashPlannerTest {

    private val safReason =
        "Storage Access Framework document URIs cannot be moved to the system trash by MediaStore; " +
            "permanent deletion is the only path for this item."
    private val otherProviderReason =
        "This provider is not MediaStore, so the system trash cannot be requested; " +
            "permanent deletion is the only path for this item."
    private val unrecognizedReason =
        "Unrecognized URI; only MediaStore items and absolute shared-storage paths can use the system trash."
    private val restoreReason =
        "Only MediaStore items can be restored from the system trash; this item uses another source."

    @Test
    fun systemTrashGateMatchesMediaStoreAvailability() {
        assertFalse(StorageTrashPlanner.supportsSystemTrash(29))
        assertTrue(StorageTrashPlanner.supportsSystemTrash(30))
        assertTrue(StorageTrashPlanner.supportsSystemTrash(34))
        assertEquals(30, StorageTrashPlanner.SYSTEM_TRASH_MIN_SDK)
    }

    @Test
    fun mediaStoreAndAbsolutePathsAreEligible() {
        val plan = StorageTrashPlanner.plan(
            listOf("content://media/external/images/media/1", "/storage/emulated/0/Download/a.tmp"),
        )
        assertEquals(2, plan.eligible.size)
        assertTrue(plan.unsupported.isEmpty())
        assertTrue(plan.canRequest)
        assertFalse(plan.requiresPermanentDeletion)
        assertTrue(plan.unsupportedReasons.isEmpty())
    }

    @Test
    fun safDocumentUriIsNotAssumedTrashable() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3ADownload"
        val plan = StorageTrashPlanner.plan(listOf(uri))
        assertFalse(plan.canRequest)
        assertTrue(plan.requiresPermanentDeletion)
        assertEquals(1, plan.unsupported.size)
        assertEquals(uri, plan.unsupported.single())
        assertEquals(safReason, plan.reasonFor(uri))
        assertEquals(safReason, plan.unsupportedReasons.getValue(uri))
    }

    @Test
    fun arbitraryContentProviderExplainsWhyPermanentDeletionIsRequired() {
        val uri = "content://other.provider/file/2"
        val plan = StorageTrashPlanner.plan(listOf(uri))
        assertEquals(otherProviderReason, plan.reasonFor(uri))
        assertTrue(plan.requiresPermanentDeletion)
        assertFalse(plan.canRequest)
    }

    @Test
    fun relativePathIsUnrecognized() {
        val uri = "Download/relative.tmp"
        val plan = StorageTrashPlanner.plan(listOf(uri))
        assertEquals(unrecognizedReason, plan.reasonFor(uri))
        assertEquals(1, plan.unsupported.size)
    }

    @Test
    fun blankItemIsReportedRatherThanSilentlyTrashable() {
        val plan = StorageTrashPlanner.plan(listOf("   "))
        assertEquals("", plan.unsupported.single())
        assertEquals(unrecognizedReason, plan.reasonFor(""))
        assertTrue(plan.eligible.isEmpty())
    }

    @Test
    fun mixedSelectionDoesNotSilentlyDropUnsupportedItems() {
        val plan = StorageTrashPlanner.plan(
            listOf("content://media/external/images/media/1", "content://other.provider/file/2"),
        )
        assertFalse(plan.canRequest)
        assertTrue(plan.requiresPermanentDeletion)
        assertEquals(1, plan.eligible.size)
        assertEquals(1, plan.unsupported.size)
        assertNull(plan.reasonFor("content://media/external/images/media/1"))
    }

    @Test
    fun emptySelectionCannotBeRequestedOrPermanent() {
        val plan = StorageTrashPlanner.plan(emptyList())
        assertFalse(plan.canRequest)
        assertFalse(plan.requiresPermanentDeletion)
        assertTrue(plan.eligible.isEmpty())
        assertTrue(plan.unsupported.isEmpty())
    }

    @Test
    fun eligibleUrisAreTrimmedBeforePlanning() {
        val plan = StorageTrashPlanner.plan(
            listOf("  content://media/external/images/media/9  ", "/storage/emulated/0/Download/a.tmp "),
        )
        assertEquals(
            listOf("content://media/external/images/media/9", "/storage/emulated/0/Download/a.tmp"),
            plan.eligible,
        )
        assertTrue(plan.canRequest)
    }

    @Test
    fun restoreAcceptsOnlyMediaStoreItems() {
        val media = "content://media/external/images/media/1"
        val plan = StorageTrashPlanner.planRestore(listOf(media))
        assertEquals(listOf(media), plan.eligible)
        assertTrue(plan.canRequest)
        assertFalse(plan.requiresPermanentDeletion)
        assertNull(plan.reasonFor(media))
    }

    @Test
    fun restoreRejectsPathsThatTrashWouldAccept() {
        val path = "/storage/emulated/0/Download/a.tmp"
        val plan = StorageTrashPlanner.planRestore(listOf(path))
        assertEquals(listOf(path), plan.unsupported)
        assertEquals(restoreReason, plan.reasonFor(path))
        assertFalse(plan.canRequest)
        assertTrue(plan.eligible.isEmpty())
    }

    @Test
    fun restoreRejectsSafAndOtherProvidersWithTheSameHonestReason() {
        val saf = "content://com.android.externalstorage.documents/tree/primary%3ADownload"
        val other = "content://other.provider/file/2"
        val plan = StorageTrashPlanner.planRestore(listOf(saf, other))
        assertEquals(2, plan.unsupported.size)
        assertEquals(restoreReason, plan.reasonFor(saf))
        assertEquals(restoreReason, plan.reasonFor(other))
        assertFalse(plan.canRequest)
        // An unrestorable item still needs the permanent path if the user removes it.
        assertTrue(plan.requiresPermanentDeletion)
    }

    @Test
    fun restoreSplitsPartialSubsetsWithoutDroppingItems() {
        val media = "content://media/external/video/media/7"
        val provider = "content://other.provider/file/8"
        val plan = StorageTrashPlanner.planRestore(listOf(media, provider))
        assertEquals(listOf(media), plan.eligible)
        assertEquals(listOf(provider), plan.unsupported)
        assertFalse(plan.canRequest)
        assertEquals(restoreReason, plan.reasonFor(provider))
    }

    @Test
    fun emptyRestoreCannotBeRequested() {
        val plan = StorageTrashPlanner.planRestore(emptyList())
        assertFalse(plan.canRequest)
        assertFalse(plan.requiresPermanentDeletion)
        assertTrue(plan.unsupported.isEmpty())
    }
}
