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
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.PhoneMonitorDao
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Device tests for BackupRepository's MediaStore rotation, journal recovery, and
 * plaintext/encrypted compatibility.
 *
 * The repository has no injectable content resolver, so this test substitutes the
 * platform MediaStore with an in-memory [ContentProvider] wrapped by
 * [ContentResolver.wrap]. The real shared `Documents/PhoneMonitor` folder is never
 * read, written, or rotated: every backup artifact lives in the debug QA package's
 * cache and is deleted in `close()`.
 */
@RunWith(AndroidJUnit4::class)
class BackupRecoveryTest {

    private lateinit var baseContext: Context
    private lateinit var provider: InMemoryMediaProvider
    private lateinit var repository: BackupRepository
    private lateinit var database: PhoneMonitorDatabase
    private lateinit var dao: PhoneMonitorDao

    @Before
    fun setUp() {
        baseContext = InstrumentationRegistry.getInstrumentation().targetContext
        database = PhoneMonitorDatabase.get(baseContext)
        dao = database.dao()
        runBlocking { clearHistory() }
        deleteJournal()

        provider = InMemoryMediaProvider(baseContext)
        val isolatedContext = object : ContextWrapper(baseContext) {
            override fun getApplicationContext(): Context = this
            override fun getContentResolver(): ContentResolver = provider.resolver
        }
        repository = BackupRepository(isolatedContext)
    }

    @After
    fun tearDown() {
        runBlocking { clearHistory() }
        deleteJournal()
        provider.close()
    }

    @Test
    fun legacyPlaintextCsvWithoutSidecarsPreviewsAndImports() = runBlocking {
        val bundle = BackupBundle(
            samples = listOf(sample(11_111L, 50)),
            sessions = emptyList(),
            capacities = emptyList(),
        )
        val uri = provider.seed(
            "phone_monitor_backup_20260101_010101.csv",
            CsvBackup.encode(bundle).toByteArray(Charsets.UTF_8),
        )

        val preview = repository.preview(uri).getOrThrow()

        assertFalse(preview.encrypted)
        assertNull("a backup without sidecars predates checksums", preview.checksumVerified)
        assertEquals(1, preview.preview.samples)
        assertEquals(0, dao.countBatterySamples())

        val counts = repository.import(uri).getOrThrow()

        assertEquals(1, counts.samples)
        assertEquals(1, dao.countBatterySamples())
        assertEquals(11_111L, dao.allBatterySamples().single().timestampMillis)
    }

    @Test
    fun encryptedBackupPreviewsAndImportsTheSameRowsAsPlaintext() = runBlocking {
        val bundle = BackupBundle(
            samples = listOf(sample(22_222L, 60), sample(22_223L, 61)),
            sessions = emptyList(),
            capacities = emptyList(),
            reports = listOf(
                DiagnosticReportEntity(
                    createdAtMillis = 22_300L,
                    title = "Encrypted report",
                    overallStatus = "OK",
                    reportJson = "{}",
                    reportText = "body",
                ),
            ),
        )
        val plaintext = CsvBackup.encode(bundle).toByteArray(Charsets.UTF_8)
        val passphrase = "correct-horse-battery".toCharArray()
        val envelope = BackupCrypto.encrypt(plaintext, passphrase.copyOf(), BackupCrypto.MIN_ITERATIONS)
        val bytes = envelope.text.toByteArray(Charsets.UTF_8)
        val name = "phone_monitor_backup_20260101_020202.pmenc"
        val checksum = sha256Hex(bytes)

        provider.seed(name, bytes)
        provider.seed("$name.sha256", "$checksum  $name\n".toByteArray(Charsets.UTF_8))
        val manifest = BackupCrypto.authenticate(
            BackupManifest(
                schemaVersion = 5,
                createdAtMillis = 1_700_000_000_000L,
                checksumSha256 = checksum,
                rowCount = bundle.rowCount,
                appVersion = "test",
                encryption = BackupCrypto.ENCRYPTION,
                kdfIterations = envelope.iterations,
                kdfSaltBase64 = envelope.saltBase64,
            ),
            passphrase.copyOf(),
        )
        provider.seed("$name.manifest.json", manifest.toJson().toByteArray(Charsets.UTF_8))
        val uri = provider.uriFor(name)!!

        val preview = repository.preview(uri, passphrase.copyOf()).getOrThrow()

        assertTrue(preview.encrypted)
        assertEquals(true, preview.authenticated)
        assertEquals(2, preview.preview.samples)
        assertEquals(1, preview.preview.reports)
        assertEquals(0, dao.countBatterySamples())

        val wrongPassphrase = repository.preview(uri, "wrong-passphrase".toCharArray())
        assertTrue("a wrong passphrase must fail closed", wrongPassphrase.isFailure)
        assertEquals(0, dao.countBatterySamples())

        val counts = repository.import(uri, passphrase.copyOf()).getOrThrow()

        assertEquals(2, counts.samples)
        assertEquals(1, counts.reports)
        assertEquals(2, dao.countBatterySamples())
        assertEquals(1, dao.allReports().size)
    }

    @Test
    fun rotationKeepsTheNewestBackupEvenWhenItsNameSortsOldest() = runBlocking {
        // Seven complete, lexicographically newer backups (clock-skew artifact).
        val future = (1..7).map { "phone_monitor_backup_29990101_%06d".format(it) }
        future.forEach { seedCompleteBackup(it) }
        dao.insertBatterySample(sample(33_333L, 70))

        val result = repository.export()

        assertTrue("export failed: ${result.exceptionOrNull()}", result.isSuccess)
        val newName = provider.nameOf(result.getOrThrow())
        assertNotNull(newName)
        assertTrue(provider.exists(newName!!))
        assertTrue(provider.exists("$newName.sha256"))
        assertTrue(provider.exists("$newName.manifest.json"))

        val primaries = provider.names().filter { it.endsWith(".csv") || it.endsWith(".pmenc") }
        assertEquals(7, primaries.size)
        assertTrue("the newly published backup must be protected", newName in primaries)
        // With the new set protected, the smallest pre-existing name is the one pruned.
        assertFalse("surviving primaries: $primaries", provider.exists("${future.first()}.csv"))
    }

    @Test
    fun failedRotationStillLeavesTheNewAndOldBackupsRestorable() = runBlocking {
        val future = (1..7).map { "phone_monitor_backup_29990101_%06d".format(it) }
        future.forEach { seedCompleteBackup(it) }
        val expired = future.first()
        provider.failDeleteNames += "$expired.csv.sha256"
        dao.insertBatterySample(sample(44_444L, 80))

        val result = repository.export()

        assertTrue("export must surface the rotation failure; result=$result names=${provider.names()}", result.isFailure)
        val failure = result.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(
            "unexpected failure: $failure",
            failure!!.message!!.contains("newest backup is intact"),
        )

        val seededPrimaries = future.map { "$it.csv" }.toSet()
        val newName = provider.names()
            .first { (it.endsWith(".csv") || it.endsWith(".pmenc")) && it !in seededPrimaries }
        assertTrue(provider.exists(newName))
        assertTrue(provider.exists("$newName.sha256"))
        assertTrue(provider.exists("$newName.manifest.json"))

        // The old set whose sidecar delete failed is untouched and still restorable.
        assertTrue(provider.exists("$expired.csv"))
        assertTrue(provider.exists("$expired.csv.sha256"))
        assertTrue(provider.exists("$expired.csv.manifest.json"))
    }

    @Test
    fun restoreJournalRecoveryIsIdempotent() = runBlocking {
        val settings = SettingsRepository(baseContext)
        val previous = settings.themeMode.first()
        writeJournal(mapOf("theme_mode" to ThemeMode.DARK.name))
        try {
            val first = repository.recoverInterruptedRestore()

            assertNotNull(first)
            assertTrue(first!!.settingsApplied)
            assertEquals(123L, first.createdAtMillis)
            assertFalse("a completed recovery must clear its journal", journalFile().exists())
            assertEquals(ThemeMode.DARK, settings.themeMode.first())

            assertNull(
                "recovery of an already-cleared journal must be a no-op",
                repository.recoverInterruptedRestore(),
            )
        } finally {
            settings.restoreSettings(mapOf("theme_mode" to previous.name))
            deleteJournal()
        }
    }

    @Test
    fun pendingJournalBlocksANewImport() = runBlocking {
        val settings = SettingsRepository(baseContext)
        // Materialise the DataStore directory before revoking write access.
        settings.restoreSettings(mapOf("theme_mode" to ThemeMode.SYSTEM.name))
        writeJournal(mapOf("theme_mode" to ThemeMode.DARK.name))
        val dataStoreDirectory = File(baseContext.filesDir, "datastore")
        assertTrue("settings DataStore directory is missing", dataStoreDirectory.isDirectory)
        val wasWritable = dataStoreDirectory.canWrite()
        assertTrue(
            "could not inject a settings write failure: setWritable(false) was refused",
            dataStoreDirectory.setWritable(false),
        )
        try {
            val recovery = repository.recoverInterruptedRestore()

            assertNotNull(recovery)
            assertFalse("the preference write must fail while the store is read-only", recovery!!.settingsApplied)
            assertTrue("an unfinished journal must be kept", journalFile().exists())

            val csv = CsvBackup.encode(
                BackupBundle(
                    samples = listOf(sample(55_555L, 90)),
                    sessions = emptyList(),
                    capacities = emptyList(),
                ),
            ).toByteArray(Charsets.UTF_8)
            val uri = provider.seed("phone_monitor_backup_20260101_030303.csv", csv)

            val result = repository.import(uri)

            assertTrue("a pending journal must block a new import", result.isFailure)
            assertTrue(
                "unexpected failure: ${result.exceptionOrNull()}",
                result.exceptionOrNull()!!.message!!.contains("waiting for its preferences"),
            )
            assertEquals("the blocked import must not write rows", 0, dao.countBatterySamples())
        } finally {
            dataStoreDirectory.setWritable(true)
            if (wasWritable) dataStoreDirectory.setWritable(true)
        }

        val recovery = repository.recoverInterruptedRestore()

        assertNotNull(recovery)
        assertTrue(recovery!!.settingsApplied)
        assertFalse(journalFile().exists())
    }

    private fun seedCompleteBackup(nameBase: String) {
        val bytes = "legacy backup $nameBase".toByteArray(Charsets.UTF_8)
        provider.seed("$nameBase.csv", bytes)
        provider.seed("$nameBase.csv.sha256", "0".repeat(64).toByteArray(Charsets.UTF_8))
        provider.seed("$nameBase.csv.manifest.json", "{}".toByteArray(Charsets.UTF_8))
    }

    private fun writeJournal(appliedSettings: Map<String, String>) {
        val settingsJson = JSONObject()
        appliedSettings.forEach { (key, value) -> settingsJson.put(key, value) }
        val payload = JSONObject()
            .put("createdAtMillis", 123L)
            .put("appliedSettings", settingsJson)
            .toString()
        journalFile().writeText(payload, Charsets.UTF_8)
    }

    private fun journalFile() = File(baseContext.filesDir, "restore_journal.json")

    private fun deleteJournal() {
        File(baseContext.filesDir, "restore_journal.json").delete()
        File(baseContext.filesDir, "restore_journal.json.tmp").delete()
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

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Minimal MediaStore stand-in: rows are names under `Documents/PhoneMonitor/`, and
     * file contents live in the cache directory. Only the query/insert/update/delete/
     * openFile shapes used by [BackupRepository] are implemented.
     */
    private class InMemoryMediaProvider(private val context: Context) : ContentProvider() {

        private class Entry(
            val id: Long,
            val name: String,
            val relativePath: String,
            val mimeType: String,
            val file: File,
        )

        private val entries = ConcurrentHashMap<Long, Entry>()
        private val nextId = AtomicLong(1L)
        val failDeleteNames = mutableSetOf<String>()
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

        fun seed(
            name: String,
            bytes: ByteArray,
            relativePath: String = DOCUMENTS_ROOT,
        ): Uri {
            val id = nextId.getAndIncrement()
            val file = File(context.cacheDir, "pmtest_seed_${id}_$name").apply { writeBytes(bytes) }
            entries[id] = Entry(id, name, relativePath, mimeTypeFor(name), file)
            return ContentUris.withAppendedId(COLLECTION, id)
        }

        fun uriFor(name: String): Uri? =
            entries.values.firstOrNull { it.name == name }
                ?.let { ContentUris.withAppendedId(COLLECTION, it.id) }

        fun nameOf(uri: Uri): String? = entryFor(uri)?.name

        fun names(): List<String> = entries.values.map { it.name }

        fun exists(name: String): Boolean = entries.values.any { it.name == name }

        fun close() {
            entries.values.forEach { it.file.delete() }
            entries.clear()
            failDeleteNames.clear()
        }

        override fun onCreate(): Boolean = true

        override fun getType(uri: Uri): String = entryFor(uri)?.mimeType ?: "application/octet-stream"

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
                ?: throw IllegalArgumentException("DISPLAY_NAME is required")
            val relativePath = (values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH) ?: DOCUMENTS_ROOT)
                .let { if (it.endsWith("/")) it else "$it/" }
            val mimeType = values.getAsString(MediaStore.MediaColumns.MIME_TYPE) ?: mimeTypeFor(name)
            val id = nextId.getAndIncrement()
            val file = File(context.cacheDir, "pmtest_${id}_$name").apply { createNewFile() }
            entries[id] = Entry(id, name, relativePath, mimeType, file)
            return ContentUris.withAppendedId(COLLECTION, id)
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = if (entryFor(uri) != null) 1 else 0

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = idOf(uri) ?: run {
                val count = entries.size
                entries.values.forEach { it.file.delete() }
                entries.clear()
                return count
            }
            val entry = entries[id] ?: return 0
            if (entry.name in failDeleteNames) {
                throw IllegalStateException("injected delete failure for ${entry.name}")
            }
            entries.remove(id)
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
            const val AUTHORITY = "com.privatefix.app.qa.testmedia"
            val COLLECTION: Uri = Uri.parse("content://$AUTHORITY/files")
            const val DOCUMENTS_ROOT = "Documents/PhoneMonitor/"
        }
    }
}
