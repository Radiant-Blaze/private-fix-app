package com.privatefix.app.data.backup

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.PhoneMonitorDao
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Item 107: secure temporary export/rollback.
 *
 * The real [BackupRepository] export path is pointed at an in-memory MediaStore
 * provider through [ContentResolver.wrap]. The provider can fail the Nth write so the
 * test can observe the exact rollback contract: a failure after the CSV, checksum, or
 * manifest artifact has been inserted/deleted must leave no inserted row behind, must
 * leave no pending (`IS_PENDING=1`) row behind, and must be surfaced as a failed
 * [Result]. No artifact ever reaches the real `Documents/PhoneMonitor` folder.
 */
@RunWith(AndroidJUnit4::class)
class ExportFailureRollbackTest {

    private lateinit var baseContext: Context
    private lateinit var isolatedContext: Context
    private lateinit var provider: FailingMediaProvider
    private lateinit var repository: BackupRepository
    private lateinit var database: PhoneMonitorDatabase
    private lateinit var dao: PhoneMonitorDao
    private lateinit var settings: SettingsRepository
    private var previousLastExportMillis = 0L

    @Before
    fun setUp() {
        baseContext = InstrumentationRegistry.getInstrumentation().targetContext
        database = PhoneMonitorDatabase.get(baseContext)
        dao = database.dao()
        provider = FailingMediaProvider(baseContext)
        isolatedContext = object : ContextWrapper(baseContext) {
            override fun getApplicationContext(): Context = this
            override fun getContentResolver(): ContentResolver = provider.resolver
        }
        // The repository and this assertion both use the same isolated context so the
        // DataStore delegate resolves to one instance for the shared settings file.
        settings = SettingsRepository(isolatedContext)
        repository = BackupRepository(isolatedContext)
        runBlocking {
            clearHistory()
            previousLastExportMillis = settings.lastBackupExportMillis.first()
            settings.setLastBackupExportMillis(0L)
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            clearHistory()
            settings.setLastBackupExportMillis(previousLastExportMillis)
        }
        provider.close()
    }

    @Test
    fun writeFailureOnTheFirstArtifactLeavesNoRowAndReportsFailure() = runBlocking {
        dao.insertBatterySample(sample(1_000L, 40))
        provider.failWriteCall = 1

        val result = repository.export()

        assertTrue("export must report the injected failure", result.isFailure)
        assertInjectedWriteFailure(result)
        assertEquals("no artifact may survive a failed first write", emptyList<String>(), provider.names())
        assertEquals("no pending row may survive a failed first write", emptyList<String>(), provider.pendingNames())
        assertEquals("the CSV insert must be rolled back", 1, provider.deleteCalls.get())
        assertEquals(0L, settings.lastBackupExportMillis.first())
    }

    @Test
    fun writeFailureOnTheChecksumSidecarDeletesTheCsvAndReportsFailure() = runBlocking {
        dao.insertBatterySample(sample(2_000L, 41))
        provider.failWriteCall = 2

        val result = repository.export()

        assertTrue("export must report the injected failure", result.isFailure)
        assertInjectedWriteFailure(result)
        assertEquals(
            "the CSV and partial checksum row must both be deleted",
            emptyList<String>(),
            provider.names(),
        )
        assertEquals("no pending row may remain after rollback", emptyList<String>(), provider.pendingNames())
        assertEquals("CSV and checksum rows must be deleted", 2, provider.deleteCalls.get())
        assertEquals(0L, settings.lastBackupExportMillis.first())
    }

    @Test
    fun writeFailureOnTheManifestDeletesBothPreviouslyWrittenArtifacts() = runBlocking {
        dao.insertBatterySample(sample(3_000L, 42))
        provider.failWriteCall = 3

        val result = repository.export()

        assertTrue("export must report the injected failure", result.isFailure)
        assertInjectedWriteFailure(result)
        assertFalse("a published backup must not be reported", result.isSuccess)
        assertEquals(
            "the CSV, checksum and manifest rows must all be deleted",
            emptyList<String>(),
            provider.names(),
        )
        assertEquals("no pending row may remain after rollback", emptyList<String>(), provider.pendingNames())
        assertEquals("all three inserted rows must be deleted", 3, provider.deleteCalls.get())
        assertEquals("a failed export must not advance the export timestamp", 0L, settings.lastBackupExportMillis.first())
    }

    private fun assertInjectedWriteFailure(result: Result<*>) {
        val failure = result.exceptionOrNull()
        assertTrue("expected a failure cause, got success", failure != null)
        val messages = generateSequence(failure) { it.cause }.mapNotNull { it.message }.toList()
        assertTrue(
            "the injected provider failure must reach the caller, saw $messages",
            messages.any { it.contains("injected write failure") },
        )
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

    /**
     * Minimal MediaStore stand-in with injectable `openFile` failures. Rows are names
     * under `Documents/PhoneMonitor/`; bytes live in the QA package cache and are
     * deleted in [close]. `pendingNames()` exposes the `IS_PENDING=1` rows so an
     * escaped artifact cannot hide behind an empty file.
     */
    private class FailingMediaProvider(private val context: Context) : ContentProvider() {

        private class Entry(
            val id: Long,
            val name: String,
            val relativePath: String,
            val mimeType: String,
            val file: File,
            @Volatile var pending: Boolean,
        )

        private val entries = ConcurrentHashMap<Long, Entry>()
        private val nextId = AtomicLong(1L)
        private val writeCalls = AtomicInteger(0)
        val deleteCalls = AtomicInteger(0)
        @Volatile var failWriteCall: Int = 0
        val resolver: ContentResolver

        init {
            attachInfo(
                context,
                ProviderInfo().apply {
                    authority = AUTHORITY
                    applicationInfo = context.applicationInfo
                },
            )
            resolver = ContentResolver.wrap(this)
        }

        fun names(): List<String> = entries.values.map { it.name }.sorted()

        fun pendingNames(): List<String> = entries.values.filter { it.pending }.map { it.name }.sorted()

        fun close() {
            entries.values.forEach { it.file.delete() }
            entries.clear()
        }

        override fun onCreate(): Boolean = true

        override fun getType(uri: Uri): String = entryFor(uri)?.mimeType ?: "application/octet-stream"

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
                ?: throw IllegalArgumentException("DISPLAY_NAME is required")
            val relativePath = (values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH) ?: DOCUMENTS_ROOT)
                .let { if (it.endsWith("/")) it else "$it/" }
            val mimeType = values.getAsString(MediaStore.MediaColumns.MIME_TYPE) ?: mimeTypeFor(name)
            val pending = values.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 1
            val id = nextId.getAndIncrement()
            val file = File(context.cacheDir, "pm107_${id}_$name").apply { createNewFile() }
            entries[id] = Entry(id, name, relativePath, mimeType, file, pending)
            return ContentUris.withAppendedId(COLLECTION, id)
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            val entry = entryFor(uri) ?: return 0
            values?.let { changed ->
                if (changed.containsKey(MediaStore.MediaColumns.IS_PENDING)) {
                    entry.pending = changed.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 1
                }
            }
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCalls.incrementAndGet()
            val id = idOf(uri) ?: run {
                val count = entries.size
                entries.values.forEach { it.file.delete() }
                entries.clear()
                return count
            }
            val entry = entries.remove(id) ?: return 0
            entry.file.delete()
            return 1
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val columns = projection?.toList() ?: listOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
            val cursor = MatrixCursor(columns.toTypedArray())
            val id = idOf(uri)
            var rows: List<Entry> = if (id != null) listOfNotNull(entries[id]) else entries.values.toList()
            if (id == null && !selection.isNullOrBlank()) {
                val args = selectionArgs ?: emptyArray()
                rows = rows.filter { matches(it, selection, args) }
            }
            if (!sortOrder.isNullOrBlank()) {
                rows = if (sortOrder.contains("DESC", ignoreCase = true)) {
                    rows.sortedByDescending { it.name }
                } else {
                    rows.sortedBy { it.name }
                }
            }
            rows.forEach { entry ->
                cursor.addRow(
                    columns.map { column ->
                        when (column) {
                            MediaStore.MediaColumns._ID -> entry.id
                            MediaStore.MediaColumns.DISPLAY_NAME -> entry.name
                            MediaStore.MediaColumns.RELATIVE_PATH -> entry.relativePath
                            MediaStore.MediaColumns.MIME_TYPE -> entry.mimeType
                            MediaStore.MediaColumns.SIZE -> entry.file.length()
                            MediaStore.MediaColumns.IS_PENDING -> if (entry.pending) 1 else 0
                            else -> null
                        }
                    },
                )
            }
            return cursor
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            queryArgs: Bundle?,
            cancellationSignal: CancellationSignal?,
        ): Cursor = query(
            uri,
            projection,
            queryArgs?.getString(ContentResolver.QUERY_ARG_SQL_SELECTION),
            queryArgs?.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS),
            queryArgs?.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER),
        )

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val entry = entryFor(uri) ?: throw FileNotFoundException("No test media entry for $uri")
            if (mode.contains('w') || mode.contains('a')) {
                val call = writeCalls.incrementAndGet()
                val injected = failWriteCall
                if (injected > 0 && call == injected) {
                    throw IOException("injected write failure #$call for ${entry.name}")
                }
            }
            val flags = when {
                mode.contains('w') -> ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE or
                    ParcelFileDescriptor.MODE_WRITE_ONLY
                mode.contains('a') -> ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_APPEND or
                    ParcelFileDescriptor.MODE_WRITE_ONLY
                else -> ParcelFileDescriptor.MODE_READ_ONLY
            }
            return ParcelFileDescriptor.open(entry.file, flags)
        }

        private fun entryFor(uri: Uri): Entry? = idOf(uri)?.let { entries[it] }

        private fun idOf(uri: Uri): Long? {
            val last = uri.lastPathSegment ?: return null
            if (last == COLLECTION.lastPathSegment) return null
            return last.toLongOrNull()
        }

        private fun matches(entry: Entry, selection: String, args: Array<out String>): Boolean {
            val normalized = selection.replace(Regex("\\s+"), " ").trim()
            val name = MediaStore.MediaColumns.DISPLAY_NAME
            val path = MediaStore.MediaColumns.RELATIVE_PATH
            return when {
                normalized.contains("$name = ?") && normalized.contains("$path = ?") ->
                    args.size >= 2 && entry.name == args[0] && entry.relativePath == args[1]
                normalized.contains(" OR ") && normalized.contains("$path = ?") ->
                    args.size >= 3 &&
                        entry.relativePath == args[0] &&
                        (like(entry.name, args[1]) || like(entry.name, args[2]))
                normalized.contains("$name LIKE ?") && normalized.contains("$path = ?") ->
                    args.size >= 2 && entry.relativePath == args[0] && like(entry.name, args[1])
                else -> true
            }
        }

        private fun like(value: String, pattern: String): Boolean {
            val regex = buildString {
                append('^')
                pattern.forEach { character ->
                    when (character) {
                        '%' -> append(".*")
                        '_' -> append('.')
                        else -> append(Regex.escape(character.toString()))
                    }
                }
                append('$')
            }
            return Regex(regex).matches(value)
        }

        private fun mimeTypeFor(name: String): String = when {
            name.endsWith(".csv") -> "text/csv"
            name.endsWith(".json") -> "application/json"
            else -> "application/octet-stream"
        }

        private companion object {
            const val AUTHORITY = "com.privatefix.app.qa.export107"
            val COLLECTION: Uri = Uri.parse("content://$AUTHORITY/files")
            const val DOCUMENTS_ROOT = "Documents/PhoneMonitor/"
        }
    }
}
