package com.privatefix.app.features.storage

import android.content.IntentSender
import android.net.Uri
import android.os.Build
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.domain.DeletionFailureReason
import com.privatefix.app.domain.StorageTrashPlanner
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Batch 1 items 6, 7 and 8: revoked SAF access, trash-unsupported reporting and restore
 * validation.
 *
 * A real SAF picker grant cannot be created or released without user interaction, so the
 * revoked-grant case seeds the exact persisted-state shape Android reports after a grant
 * is lost (tree URI present, no matching persisted permission) and then exercises the
 * public `onResumed`, dry-run and delete entry points. The trash/restore cases use only
 * surgical, read-only MediaStore queries and never launch a system confirmation dialog.
 */
@RunWith(AndroidJUnit4::class)
class StorageRevocationTest {

    private lateinit var viewModel: StorageCareViewModel

    private val treeUri =
        Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADownload%2F${StorageTestSupport.DISPOSABLE_FOLDER}")
    private val documentUri =
        "content://com.android.externalstorage.documents/document/" +
            "primary%3ADownload%2F${StorageTestSupport.DISPOSABLE_FOLDER}%2Frevoked.txt"

    @Before
    fun setUp() {
        viewModel = StorageTestSupport.newViewModel()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) {
            runCatching { viewModel.viewModelScope.cancel() }
        }
    }

    @Test
    fun revokedSafGrantIsDetectedAndNoDeletionCanReportSuccess() {
        Assume.assumeTrue(
            "This device already holds a persisted grant for the disposable tree; " +
                "the revoked-grant fixture must start without one.",
            !hasPersistedGrant(treeUri),
        )

        val candidate = StorageTestSupport.uriCandidate(documentUri, "revoked.txt")

        // Public resume path must re-check the persisted grants and report the loss.
        StorageTestSupport.runOnMain {
            StorageTestSupport.seed(viewModel, listOf(candidate)) { state ->
                state.copy(
                    treeUri = treeUri,
                    scanMode = StorageScanMode.FOLDER,
                    selectedUris = setOf(candidate.uriString),
                    folderAccessLost = false,
                    folderAccessWarning = null,
                )
            }
            viewModel.onResumed()
        }
        assertTrue(
            "A missing persisted SAF grant was not detected on resume",
            StorageTestSupport.awaitUntil { viewModel.state.value.folderAccessLost },
        )
        val warning = viewModel.state.value.folderAccessWarning
        assertNotNull("Revoked folder access must surface a warning", warning)
        assertTrue(
            "The warning must tell the user access was revoked, was: $warning",
            warning!!.contains("revoked", ignoreCase = true),
        )

        // The read-only pre-flight must attribute the block to the revoked grant.
        StorageTestSupport.runOnMain { viewModel.runDeletionDryRun() }
        assertTrue(
            "Dry run did not finish",
            StorageTestSupport.awaitUntil {
                viewModel.state.value.dryRun != null && !viewModel.state.value.isWorking
            },
        )
        val dryRun = viewModel.state.value.dryRun!!
        assertEquals(1, dryRun.selectedCount)
        assertEquals(0, dryRun.reclaimableCount)
        assertEquals(1, dryRun.blockedCount)
        assertEquals(DeletionFailureReason.ACCESS_REVOKED, dryRun.blocked.single().reason)

        // Even with a completed dry run, the destructive entry point must refuse and must
        // not fabricate per-file success for files it cannot reach.
        StorageTestSupport.runOnMain { viewModel.deleteSelected { _, _ -> } }
        assertTrue(
            "Deletion did not report a refusal",
            StorageTestSupport.awaitUntil { viewModel.state.value.error != null },
        )
        val error = viewModel.state.value.error!!
        assertTrue(
            "Deletion refusal must mention the revoked write access, was: $error",
            error.contains("revoked", ignoreCase = true),
        )
        assertTrue(
            "No file may be reported as deleted when the grant is gone",
            viewModel.state.value.deletionResults.none { it.succeeded },
        )
        assertTrue(
            "No per-file result may be fabricated before the batch is refused",
            viewModel.state.value.deletionResults.isEmpty(),
        )
        assertTrue(
            "The selected item must still be selected after the refusal",
            documentUri in viewModel.state.value.selectedUris,
        )
    }

    @Test
    fun unsupportedTrashItemsStaySelectedAndAreReported() {
        Assume.assumeTrue("System trash requires Android 11+", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)

        val candidates = listOf(
            StorageTestSupport.uriCandidate(documentUri, "trash-saf.txt"),
            StorageTestSupport.uriCandidate(
                "content://com.example.otherprovider/document/trash-other.txt",
                "trash-other.txt",
            ),
        )
        var sender: IntentSender? = null
        var count = -1
        var message: String? = null
        StorageTestSupport.runOnMain {
            StorageTestSupport.seed(viewModel, candidates) { state ->
                state.copy(selectedUris = candidates.map { it.uriString }.toSet())
            }
            viewModel.prepareTrash { pending, requested, notice ->
                sender = pending
                count = requested
                message = notice
            }
        }

        assertNull("No trash request may be prepared when nothing is eligible", sender)
        assertEquals(0, count)
        assertNotNull("Unsupported trash items must be reported", message)
        assertTrue(
            "The report must explain that the trash cannot be used, was: $message",
            message!!.contains("None of the selected items can use the system trash", ignoreCase = true),
        )
        assertEquals(
            "Unsupported items must stay selected",
            candidates.map { it.uriString }.toSet(),
            viewModel.state.value.selectedUris,
        )
        assertTrue(
            "No pending trash URI may exist for unsupported items",
            viewModel.state.value.pendingTrashUris.isEmpty(),
        )
        assertEquals("Candidates must not be dropped", 2, viewModel.state.value.candidates.size)
    }

    @Test
    fun mixedTrashPlanReportsUnsupportedItemsInsteadOfDroppingThem() {
        val media = "content://media/external/images/media/999999999"
        val saf = documentUri

        val plan = StorageTrashPlanner.plan(listOf(media, saf))

        assertEquals(listOf(media), plan.eligible)
        assertEquals(listOf(saf), plan.unsupported)
        assertTrue("A partial plan must require permanent deletion", plan.requiresPermanentDeletion)
        assertFalse("A partial plan cannot be requested as a whole", plan.canRequest)
        assertNotNull("The unsupported item must carry a reason", plan.reasonFor(saf))
    }

    @Test
    fun restoreValidatesTrashedStateBeforeRequestingAnything() {
        Assume.assumeTrue("System trash requires Android 11+", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)

        val untrashedMedia = "content://media/external/images/media/999999999"
        val foreign = documentUri

        val plan = StorageTrashPlanner.planRestore(listOf(untrashedMedia, foreign))
        assertEquals(listOf(untrashedMedia), plan.eligible)
        assertEquals(listOf(foreign), plan.unsupported)
        assertNotNull(plan.reasonFor(foreign))

        var sender: IntentSender? = null
        var message: String? = null
        var called = false
        StorageTestSupport.runOnMain {
            StorageTestSupport.seed(viewModel, emptyList()) { state ->
                state.copy(
                    recentlyTrashedUris = listOf(untrashedMedia, foreign),
                    pendingRestoreUris = emptyList(),
                )
            }
            viewModel.prepareRestore { pending, notice ->
                sender = pending
                message = notice
                called = true
            }
        }
        assertTrue("Restore preparation did not answer", StorageTestSupport.awaitUntil { called })

        assertNull("No restore request may be prepared for items not verified as trashed", sender)
        assertNotNull("Restore validation must explain the refusal", message)
        val notice = message!!
        assertTrue(
            "Restore must report that nothing could be restored, was: $notice",
            notice.startsWith("Nothing could be restored."),
        )
        assertTrue(
            "Restore must account for the item whose trash state is not verified, was: $notice",
            notice.contains("no longer in the system trash") ||
                notice.contains("could not be verified"),
        )
        assertTrue(
            "Restore must report that provider items cannot be restored, was: $notice",
            notice.contains("cannot be restored through MediaStore"),
        )
        assertTrue(
            "No pending restore URI may be recorded for a refused restore",
            viewModel.state.value.pendingRestoreUris.isEmpty(),
        )
    }

    private fun hasPersistedGrant(uri: Uri): Boolean =
        StorageTestSupport.app.contentResolver.persistedUriPermissions.any { permission ->
            permission.uri.authority == uri.authority &&
                permission.uri.path?.trimEnd('/') == uri.path?.trimEnd('/') &&
                permission.isWritePermission
        }
}
