package com.privatefix.app.features.storage

import android.app.Application
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.DeletionFailureReason
import com.privatefix.app.domain.FileDeletionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Batch 1 items 4 and 5: destructive storage paths.
 *
 * All files are created inside `/sdcard/Download/PMTestBatch1` and removed afterwards. No
 * personal file is selected. The tests drive the real [StorageCareViewModel] pipeline
 * (dry run -> authorized delete -> per-file outcomes -> failed-only retry); only the
 * candidate list is seeded directly so the test does not depend on a whole-volume scan.
 */
@RunWith(AndroidJUnit4::class)
class StorageDeleteSafetyTest {

    private lateinit var directory: File
    private lateinit var viewModel: StorageCareViewModel

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "MANAGE_EXTERNAL_STORAGE could not be granted to the QA package; destructive " +
                "device tests need access to the disposable Download folder.",
            StorageTestSupport.ensureAllFilesAccess(),
        )
        directory = StorageTestSupport.disposableDirectory()
        directory.deleteRecursively()
        assertTrue("Could not create the disposable test directory", directory.mkdirs())
        viewModel = StorageTestSupport.newViewModel()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) {
            runCatching { viewModel.viewModelScope.cancel() }
        }
        if (::directory.isInitialized) {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cancellationBeforeFirstDeleteLeavesEveryFileIntactAndReportsOnlyCancelled() {
        val files = (1..3).map { StorageTestSupport.writeFile(directory, "cancel-before-$it.bin") }
        val candidates = files.map(StorageTestSupport::candidate)
        seedAndAuthorize(candidates)

        // A StateFlow collector is too late: the operation coroutine has already dispatched
        // its first file by the time a collector resumes. Hook the state write itself so
        // cancellation lands inside the "Deleting" state update, before the first attempt.
        val restoreHook = StorageTestSupport.hookStateWrites(viewModel) { state ->
            state.isWorking && state.workLabel?.startsWith("Deleting") == true
        }
        try {
            StorageTestSupport.runOnMain { viewModel.deleteSelected { _, _ -> } }
            assertTrue(
                "Deletion did not stop after cancellation",
                StorageTestSupport.awaitUntil { viewModel.state.value.deletionCancelled && !viewModel.state.value.isWorking },
            )
        } finally {
            restoreHook()
        }

        val results = viewModel.state.value.deletionResults
        assertEquals("Every candidate must receive exactly one outcome", files.size, results.size)
        assertTrue(
            "Cancellation before the first attempt must mark every file CANCELLED",
            results.all { it.reasonCode == DeletionFailureReason.CANCELLED && !it.succeeded },
        )
        assertTrue(
            "A deletion cancelled before the first attempt must not remove any candidate",
            files.all { it.exists() && it.length() > 0L },
        )
        assertFalse(viewModel.state.value.deletionResults.any { it.succeeded })
    }

    @Test
    fun cancellationAfterFirstDeleteRecordsItsRealOutcomeAndCancelsOnlyTheRest() {
        val files = (1..4).map { StorageTestSupport.writeFile(directory, "cancel-after-$it.bin") }
        val candidates = files.map(StorageTestSupport::candidate)
        seedAndAuthorize(candidates)

        // Cancel only once the first per-file outcome has been published, so the started
        // file must carry that real outcome rather than a synthetic "untouched" label.
        val canceller = StorageTestSupport.cancelOperationWhen(viewModel) { state ->
            state.isWorking &&
                state.workLabel?.startsWith("Deleting") == true &&
                state.workCompleted >= 1 &&
                state.deletionResults.isNotEmpty()
        }
        try {
            StorageTestSupport.runOnMain { viewModel.deleteSelected { _, _ -> } }
            assertTrue(
                "Deletion did not stop after the first outcome",
                StorageTestSupport.awaitUntil { viewModel.state.value.deletionCancelled && !viewModel.state.value.isWorking },
            )
        } finally {
            canceller.cancel()
        }

        val results = viewModel.state.value.deletionResults
        assertEquals("Every candidate must receive exactly one outcome", files.size, results.size)
        val started = results.single { it.uriString == files.first().absolutePath }
        assertTrue("The started file's delete must actually succeed", started.succeeded)
        assertNull("A success carries no failure code", started.reasonCode)
        assertFalse("The started file was really deleted", files.first().exists())

        val untouched = results.filter { it.uriString != files.first().absolutePath }
        assertEquals(3, untouched.size)
        assertTrue(
            "Files never attempted must be reported CANCELLED",
            untouched.all { it.reasonCode == DeletionFailureReason.CANCELLED && !it.succeeded },
        )
        assertTrue(
            "Files never attempted must still exist",
            files.drop(1).all { it.exists() },
        )
    }

    @Test
    fun providerRejectionMapsToTheExplicitProviderRejectedReason() {
        val rejected = StorageTestSupport.uriCandidate(
            uri = "content://media/external/file/999999999",
            name = "provider-rejected.bin",
        )
        val result = StorageTestSupport.deleteCandidateWithReason(viewModel, rejected)

        assertFalse("A provider that deletes no rows must never be reported as success", result.succeeded)
        assertEquals(
            "A zero-row provider delete must map to PROVIDER_REJECTED",
            DeletionFailureReason.PROVIDER_REJECTED,
            result.reasonCode,
        )
        assertNotNull("Provider rejection must explain what happened", result.detail)
        assertTrue(
            "Provider rejection detail must say the file was left in place",
            result.detail!!.contains("left in place", ignoreCase = true) ||
                result.detail!!.contains("deleted no rows", ignoreCase = true),
        )
    }

    @Test
    fun failedOnlyRetryNeverTouchesAFileThatAlreadySucceeded() {
        val succeeds = StorageTestSupport.writeFile(directory, "retry-success.bin")
        val fails = StorageTestSupport.writeFile(directory, "retry-failure.bin")
        val candidates = listOf(StorageTestSupport.candidate(succeeds), StorageTestSupport.candidate(fails))
        seedAndAuthorize(candidates)

        // The failure is a file that disappeared after the dry run: the real pipeline maps
        // it to NOT_FOUND while the sibling delete succeeds.
        assertTrue("Could not remove the failure fixture", fails.delete())
        StorageTestSupport.runOnMain { viewModel.deleteSelected { _, _ -> } }
        assertTrue(
            "First deletion batch did not finish",
            StorageTestSupport.awaitUntil { !viewModel.state.value.isWorking && viewModel.state.value.deletionResults.size == 2 },
        )

        val firstBatch = viewModel.state.value.deletionResults
        val succeeded = firstBatch.single { it.uriString == succeeds.absolutePath }
        assertTrue("The healthy file must be deleted", succeeded.succeeded)
        val failed = firstBatch.single { it.uriString == fails.absolutePath }
        assertEquals(DeletionFailureReason.NOT_FOUND, failed.reasonCode)
        assertFalse(failed.succeeded)

        // Recreate a file at the successful path. If failed-only retry touched successes,
        // this new file would be deleted by the retry.
        val regenerated = StorageTestSupport.writeFile(directory, succeeds.name, bytes = 7)
        StorageTestSupport.runOnMain { viewModel.retryFailedDeletions { _, _ -> } }
        assertTrue(
            "Retry did not finish",
            StorageTestSupport.awaitUntil { !viewModel.state.value.isWorking && viewModel.state.value.deletionResults.size == 1 },
        )

        val retry = viewModel.state.value.deletionResults
        assertEquals("Retry must target exactly one failed file", 1, retry.size)
        assertEquals("Retry must target only the failed URI", fails.absolutePath, retry.single().uriString)
        assertFalse("The still-missing file must fail again", retry.single().succeeded)
        assertEquals(DeletionFailureReason.NOT_FOUND, retry.single().reasonCode)
        assertTrue("Failed-only retry touched a previously successful path", regenerated.exists())
    }

    @Test
    fun protectedFolderBlocksDryRunAndLeavesTheFileUntouched() {
        val file = StorageTestSupport.writeFile(directory, "protected-file.bin")
        val candidate = StorageTestSupport.candidate(file)
        val entry = "Download/${StorageTestSupport.DISPOSABLE_FOLDER}"
        val settings = SettingsRepository(StorageTestSupport.app)
        runBlocking { settings.addStorageProtectedFolder(entry) }
        try {
            assertTrue(
                "Protection did not reach the view model",
                StorageTestSupport.awaitUntil { entry in viewModel.state.value.protectedFolders },
            )
            StorageTestSupport.runOnMain {
                // Seeded directly so this exercises the deletion guard, not the scan filter.
                StorageTestSupport.seed(viewModel, listOf(candidate))
                viewModel.replaceSelection(listOf(candidate.uriString))
                viewModel.runDeletionDryRun()
            }
            assertTrue(
                "A protected selection must stop at the dry run",
                StorageTestSupport.awaitUntil { viewModel.state.value.error != null },
            )
            assertNull("A protected selection must not be authorized", viewModel.state.value.dryRun)
            assertTrue("The protected file must still exist", file.exists() && file.length() > 0L)
        } finally {
            runBlocking { settings.removeStorageProtectedFolder(entry) }
        }
    }

    private fun seedAndAuthorize(candidates: List<StorageCandidate>) {
        StorageTestSupport.runOnMain {
            // Seeding and starting the dry run in one main-thread task keeps background
            // preference collectors from replacing the seeded state in between.
            StorageTestSupport.seed(viewModel, candidates)
            viewModel.replaceSelection(candidates.map { it.uriString })
            viewModel.runDeletionDryRun()
        }
        assertTrue(
            "Read-only dry run did not authorize the exact selection",
            StorageTestSupport.awaitUntil {
                viewModel.state.value.dryRun != null && !viewModel.state.value.isWorking
            },
        )
        assertNull("Dry run failed instead of authorizing", viewModel.state.value.error)
    }
}

/**
 * Shared device-test helpers for the storage safety tests. Lives in this owned test file
 * so both Batch 1 storage classes can use the same disposable-folder and state-seeding
 * mechanics without production changes.
 */
internal object StorageTestSupport {

    const val DISPOSABLE_FOLDER = "PMTestBatch1"

    val app: Application get() = ApplicationProvider.getApplicationContext()

    fun ensureAllFilesAccess(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (Environment.isExternalStorageManager()) return true
        val packageName = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        runShellCommand("appops set $packageName MANAGE_EXTERNAL_STORAGE allow")
        return awaitUntil(5_000) { Environment.isExternalStorageManager() }
    }

    fun runShellCommand(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            .use { it.readBytes().toString(Charsets.UTF_8) }
    }

    @Suppress("DEPRECATION")
    fun disposableDirectory(): File {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(downloads, DISPOSABLE_FOLDER)
    }

    fun writeFile(directory: File, name: String, bytes: Int = 64): File =
        File(directory, name).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(bytes) { 'x'.code.toByte() })
        }

    fun candidate(
        file: File,
        reasons: List<CandidateReason> = listOf(CandidateReason.TEMP_FILE),
    ): StorageCandidate = StorageCandidate(
        uriString = file.absolutePath,
        name = file.name,
        relativePath = "Download/$DISPOSABLE_FOLDER/${file.name}",
        sizeBytes = file.length(),
        modifiedMillis = file.lastModified(),
        reasons = reasons,
    )

    fun uriCandidate(uri: String, name: String = uri.substringAfterLast('/')): StorageCandidate =
        StorageCandidate(
            uriString = uri,
            name = name,
            relativePath = name,
            sizeBytes = 16,
            modifiedMillis = 0L,
            reasons = emptyList(),
        )

    /** Clear persisted storage selection so an old folder cannot hijack a test's state. */
    fun newViewModel(): StorageCareViewModel {
        val settings = SettingsRepository(app)
        runBlocking {
            settings.setStorageTreeUri(null)
            settings.setPendingFullScan(false)
            // A protection left behind by another test must not block its deletion.
            settings.storageProtectedFolders.first().forEach { entry ->
                settings.removeStorageProtectedFolder(entry)
            }
        }
        return StorageCareViewModel(app)
    }

    /**
     * Seeds the candidate list without invoking a whole-volume scan. Deletion, dry-run,
     * retry and grant handling all run through the real ViewModel code afterwards.
     */
    fun seed(
        viewModel: StorageCareViewModel,
        candidates: List<StorageCandidate>,
        transform: (StorageCareUiState) -> StorageCareUiState = { it },
    ) {
        val field = StorageCareViewModel::class.java.getDeclaredField("_state")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val state = field.get(viewModel) as MutableStateFlow<StorageCareUiState>
        state.value = transform(
            state.value.copy(
                candidates = candidates,
                selectedUris = emptySet(),
                treeUri = null,
                scanMode = StorageScanMode.FOLDER,
                error = null,
                dryRun = null,
                deletionResults = emptyList(),
                deletionCancelled = false,
                isWorking = false,
                isScanning = false,
            ),
        )
    }

    fun deleteCandidateWithReason(
        viewModel: StorageCareViewModel,
        candidate: StorageCandidate,
    ): FileDeletionResult {
        val method = StorageCareViewModel::class.java.getDeclaredMethod(
            "deleteCandidateWithReason",
            StorageCandidate::class.java,
        )
        method.isAccessible = true
        return method.invoke(viewModel, candidate) as FileDeletionResult
    }

    /**
     * Cancels every child of the ViewModel scope as soon as [predicate] sees the target
     * state. Collecting on [Dispatchers.Unconfined] means the cancellation executes inside
     * the StateFlow setter on the operation's own thread, which makes both the
     * before-first-attempt and after-first-outcome cancellation points deterministic.
     */
    fun cancelOperationWhen(
        viewModel: StorageCareViewModel,
        predicate: (StorageCareUiState) -> Boolean,
    ): Job {
        val fired = AtomicBoolean(false)
        return CoroutineScope(Dispatchers.Unconfined).launch {
            viewModel.state.collect { state ->
                if (!fired.get() && predicate(state)) {
                    if (fired.compareAndSet(false, true)) {
                        viewModel.viewModelScope.coroutineContext[Job]?.cancel()
                    }
                }
            }
        }
    }

    /**
     * Replaces the ViewModel's private state holder with a thin delegating wrapper that
     * runs [predicate] synchronously inside the `value` setter. A normal StateFlow
     * collector resumes only after the operation coroutine has already dispatched its
     * first file, so this is the only way to hit the pre-first-attempt cancellation
     * branch without changing production code.
     *
     * The wrapper delegates to the original flow, so the public `state` flow and every
     * ViewModel state write stay fully observable. Returns a restore function.
     */
    fun hookStateWrites(
        viewModel: StorageCareViewModel,
        predicate: (StorageCareUiState) -> Boolean,
    ): () -> Unit {
        val field = StorageCareViewModel::class.java.getDeclaredField("_state")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val original = field.get(viewModel) as MutableStateFlow<StorageCareUiState>
        val fired = AtomicBoolean(false)
        val hooked = HookedStateFlow(original) { state ->
            if (!fired.get() && predicate(state)) {
                if (fired.compareAndSet(false, true)) {
                    viewModel.viewModelScope.coroutineContext[Job]?.cancel()
                }
            }
        }
        field.set(viewModel, hooked)
        return {
            runCatching { field.set(viewModel, original) }
            Unit
        }
    }

    fun awaitUntil(timeoutMillis: Long = 10_000, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            Thread.sleep(10)
        }
        return predicate()
    }

    fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }
}

/** Delegates every state operation to the ViewModel's real flow; only `value` is hooked. */
private class HookedStateFlow<T>(
    private val delegate: MutableStateFlow<T>,
    private val onSet: (T) -> Unit,
) : MutableStateFlow<T> by delegate {
    override var value: T
        get() = delegate.value
        set(value) {
            delegate.value = value
            onSet(value)
        }
}
