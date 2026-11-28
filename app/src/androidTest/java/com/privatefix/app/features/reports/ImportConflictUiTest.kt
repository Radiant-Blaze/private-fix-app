package com.privatefix.app.features.reports

import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.MainActivity
import com.privatefix.app.data.backup.BackupBundle
import com.privatefix.app.data.backup.CsvBackup
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.data.local.PhoneMonitorDao
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.features.settings.SettingsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 124: the plaintext CSV import preview in the production app shell displays
 * detected duplicate and conflict counts before the user confirms a restore.
 *
 * The preview is driven through the public [SettingsViewModel.previewImport] API with
 * a MediaStore-backed CSV, and the assertion is on the real Compose dialog rendered by
 * [MainActivity]. The QA-package database is disposable and cleared around the case.
 */
@RunWith(AndroidJUnit4::class)
class ImportConflictUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dao: PhoneMonitorDao
    private var publishedUri: Uri? = null

    @Before
    fun setUp() = runBlocking {
        dao = PhoneMonitorDatabase.get(context).dao()
        clearHistory()
    }

    @After
    fun tearDown() = runBlocking {
        rule.runOnUiThread {
            runCatching {
                ViewModelProvider(rule.activity)[SettingsViewModel::class.java].cancelImport()
            }
        }
        publishedUri?.let { uri ->
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
        publishedUri = null
        clearHistory()
    }

    @Test
    fun plaintextPreviewDisplaysDuplicateAndConflictCounts() {
        rule.waitForIdle()
        dismissBlockingDialogs()
        runBlocking {
            clearHistory()
            seedExistingHistory()
        }

        val csv = CsvBackup.encode(importBundle())
        val uri = publishCsv("phone_monitor_backup_conflict_qa.csv", csv)
        publishedUri = uri

        lateinit var viewModel: SettingsViewModel
        rule.runOnUiThread {
            viewModel = ViewModelProvider(rule.activity)[SettingsViewModel::class.java]
            viewModel.cancelImport()
            viewModel.previewImport(uri)
        }

        rule.waitUntil(20_000) {
            viewModel.importPreview.value != null
        }
        val previewState = viewModel.importPreview.value
        assertNotNull(
            "plaintext preview failed: ${viewModel.backupMessage.value}",
            previewState,
        )

        // Counts verified at the repository/VM seam before asserting the rendered text.
        assertEquals(4, previewState!!.preview.duplicates)
        assertEquals(2, previewState.preview.conflicts)
        assertEquals(1, previewState.preview.samples)
        assertEquals(1, previewState.preview.reports)
        assertEquals(1, previewState.preview.archivedReports)

        rule.waitForIdle()
        rule.onNodeWithText("Review backup").assertIsDisplayed()
        rule.onNodeWithText("Duplicates skipped: 4 · conflicts skipped: 2").assertIsDisplayed()

        // Previewing stays side-effect free: nothing is imported until Restore.
        runBlocking {
            assertEquals(1, dao.countBatterySamples())
            assertEquals(1, dao.allReports().size)
            assertEquals(1, dao.allMaintenanceActions().size)
            assertEquals(1, dao.countArchivedReports())
            assertEquals("Original", dao.allReports().single().title)
        }

        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
    }

    private suspend fun seedExistingHistory() {
        dao.insertBatterySample(sample(1_000L, 50))
        dao.insertReport(report(2_000L, "Original"))
        dao.insertMaintenanceAction(action(3_000L, "storage.scan"))
        dao.insertArchivedReports(
            listOf(
                ArchivedDiagnosticReportEntity(
                    originalId = 500L,
                    createdAtMillis = 4_000L,
                    title = "Archived report",
                    overallStatus = "OK",
                    reportJson = "{}",
                    reportText = "archived",
                    archivedAtMillis = 5_000L,
                ),
            ),
        )
    }

    /**
     * Same shape as the importer preview test: one duplicate and one conflict for
     * samples, reports, actions and archived reports, plus a settings row.
     */
    private fun importBundle() = BackupBundle(
        samples = listOf(sample(1_000L, 90), sample(1_001L, 91)),
        sessions = emptyList(),
        capacities = emptyList(),
        settings = mapOf("theme_mode" to "DARK"),
        reports = listOf(
            report(2_000L, "Original"),
            report(2_000L, "Different"),
            report(2_001L, "Fresh"),
        ),
        maintenanceActions = listOf(
            action(3_000L, "storage.scan"),
            action(3_000L, "storage.scan").copy(title = "Conflicting scan"),
        ),
        archivedReports = listOf(
            ArchivedDiagnosticReportEntity(
                originalId = 500L,
                createdAtMillis = 4_000L,
                title = "Archived report",
                overallStatus = "OK",
                reportJson = "{}",
                reportText = "archived",
                archivedAtMillis = 5_000L,
            ),
            ArchivedDiagnosticReportEntity(
                originalId = 501L,
                createdAtMillis = 4_100L,
                title = "Fresh archived report",
                overallStatus = "OK",
                reportJson = "{}",
                reportText = "fresh",
                archivedAtMillis = 5_100L,
            ),
        ),
    )

    private fun publishCsv(name: String, csv: String): Uri {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                "${Environment.DIRECTORY_DOCUMENTS}/PhoneMonitor/",
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("Could not create the QA backup file")
        resolver.openOutputStream(uri)?.use { output ->
            output.write(csv.toByteArray(Charsets.UTF_8))
        } ?: error("Could not write the QA backup file")
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null,
            null,
        )
        return uri
    }

    /** Dismisses the first-run checklist, tour or a stale restore preview. */
    private fun dismissBlockingDialogs() {
        listOf("Done", "Skip", "Cancel").forEach { label ->
            val matches = rule.onAllNodesWithText(label).fetchSemanticsNodes()
            if (matches.isNotEmpty()) {
                runCatching {
                    rule.onAllNodesWithText(label)[0].performClick()
                    rule.waitForIdle()
                }
            }
        }
    }

    private suspend fun clearHistory() {
        dao.clearBatterySamples()
        dao.clearBatteryStatsBuckets()
        dao.clearSessions()
        dao.clearCapacitySamples()
        dao.clearReports()
        dao.clearMaintenanceActions()
        dao.deleteAllArchivedReports()
        dao.deleteAllArchivedMaintenanceActions()
    }

    private fun sample(timestampMillis: Long, percentage: Int) = BatterySampleEntity(
        timestampMillis = timestampMillis,
        percentage = percentage,
        currentMicroAmps = 100_000,
        voltageMillivolts = 4_000,
        temperatureCelsius = 30f,
        powerWatts = 0.4,
    )

    private fun report(timestampMillis: Long, title: String) = DiagnosticReportEntity(
        createdAtMillis = timestampMillis,
        title = title,
        overallStatus = "OK",
        reportJson = "{}",
        reportText = title,
    )

    private fun action(timestampMillis: Long, actionId: String) = MaintenanceActionEntity(
        performedAtMillis = timestampMillis,
        actionId = actionId,
        title = "Scan",
        detail = "detail",
        result = "completed",
    )
}
