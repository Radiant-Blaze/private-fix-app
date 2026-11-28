package com.privatefix.app.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.annotation.SuppressLint
import android.net.Uri
import com.privatefix.app.data.local.PhoneMonitorDatabase
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.RetentionPolicy
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.io.StringReader
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes a CSV snapshot to shared storage (Documents/PhoneMonitor), which survives
 * app uninstalls, and restores from a user-picked CSV.
 *
 * Two formats share the same CSV payload: a plaintext `.csv` written by the
 * automatic snapshot and the settings screen, and an opt-in passphrase `.pmenc`
 * envelope (AES-256-GCM) written only from the reports screen. Both carry a
 * SHA-256 checksum sidecar; the encrypted format additionally carries a
 * passphrase-derived HMAC that authenticates the manifest itself.
 */
class BackupRepository(context: Context) {

    private val context = context.applicationContext
    private val history = HistoryRepository(this.context)
    private val settings = SettingsRepository(this.context)
    private val fileNameFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    suspend fun export(): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                error("Backup export needs Android 10 or newer")
            }
            recoverInterruptedRestore()
            val now = System.currentTimeMillis()
            // Archiving is transactional; propagate failures and never publish an
            // incomplete snapshot after the archive pass failed.
            history.archiveExpiredHistory(months = settings.retentionMonths.first())
            val bundle = history.exportBackup().copy(settings = settings.portableSettings())
            if (bundle.rowCount == 0) {
                error("Nothing to back up yet")
            }
            val name = "phone_monitor_backup_${fileNameFormat.format(Date(now))}.csv"
            val digest = MessageDigest.getInstance("SHA-256")
            val createdArtifacts = mutableListOf<Uri>()
            var backupUri: Uri? = null
            try {
                val uri = writeToDocuments(name, createdArtifacts) { output ->
                    val digestOutput = java.security.DigestOutputStream(output, digest)
                    digestOutput.writer(Charsets.UTF_8).use { writer -> CsvBackup.write(bundle, writer) }
                }
                val checksum = digest.digest().joinToString("") { "%02x".format(it) }
                writeChecksumSidecar(name, checksum, createdArtifacts)
                val manifest = BackupManifest(
                    schemaVersion = CURRENT_SCHEMA_VERSION,
                    createdAtMillis = now,
                    checksumSha256 = checksum,
                    rowCount = bundle.rowCount,
                    appVersion = appVersion(),
                )
                writeManifestSidecar(name, manifest, createdArtifacts)
                publishDocuments(createdArtifacts, primaryUri = uri)
                backupUri = uri
                uri
            } catch (failure: Throwable) {
                rollbackCreatedArtifacts(createdArtifacts, failure)
                throw failure
            }
            val savedUri = backupUri ?: error("Backup export produced no file")
            // The new artifact set was published above, so rotation can only remove
            // older entries. The new files are protected explicitly: a timestamp that
            // sorts below a clock-skewed older backup must never be deleted. A failed
            // rotation keeps the complete new set and is reported truthfully.
            val rotationFailure = runCatching {
                rotateBackups(protectedNames = setOf(name))
            }.exceptionOrNull()
            settings.setLastBackupExportMillis(System.currentTimeMillis())
            if (rotationFailure != null) {
                throw IllegalStateException(
                    "Backup saved, but older backups could not be pruned. The newest backup is intact.",
                    rotationFailure,
                )
            }
            savedUri
        }
    }

    /**
     * Writes a passphrase-encrypted copy of the same CSV payload. The record format
     * is unchanged, so an encrypted backup of an older app restores after decrypt.
     * The passphrase is wiped from [passphrase] when this returns.
     */
    suspend fun exportEncrypted(passphrase: CharArray): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                if (passphrase.size < BackupCrypto.MIN_PASSPHRASE_LENGTH) {
                    error(
                        "Use at least ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters for the backup passphrase.",
                    )
                }
                if (passphrase.size > BackupCrypto.MAX_PASSPHRASE_LENGTH) {
                    error("The backup passphrase is too long.")
                }
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    error("Encrypted backup export needs Android 10 or newer")
                }
                recoverInterruptedRestore()
                val now = System.currentTimeMillis()
                history.archiveExpiredHistory(months = settings.retentionMonths.first())
                val bundle = history.exportBackup().copy(settings = settings.portableSettings())
                if (bundle.rowCount == 0) error("Nothing to back up yet")
                if (bundle.rowCount > MAX_ENCRYPTED_ROWS) {
                    error("History is too large for an encrypted backup; use the CSV export instead.")
                }

                val csv = java.io.StringWriter().also { writer ->
                    CsvBackup.write(bundle, writer)
                }.toString().toByteArray(Charsets.UTF_8)
                try {
                    if (csv.size > MAX_ENCRYPTED_BYTES) {
                        error("History is too large for an encrypted backup; use the CSV export instead.")
                    }
                    val envelope = BackupCrypto.encrypt(csv, passphrase)
                    val bytes = envelope.text.toByteArray(Charsets.UTF_8)
                    val checksum = sha256Hex(bytes)
                    val name = "phone_monitor_backup_${fileNameFormat.format(Date(now))}.pmenc"
                    val manifest = BackupCrypto.authenticate(
                        BackupManifest(
                            schemaVersion = CURRENT_SCHEMA_VERSION,
                            createdAtMillis = now,
                            checksumSha256 = checksum,
                            rowCount = bundle.rowCount,
                            appVersion = appVersion(),
                            encryption = BackupCrypto.ENCRYPTION,
                            kdfIterations = envelope.iterations,
                            kdfSaltBase64 = envelope.saltBase64,
                        ),
                        passphrase,
                    )

                    val createdArtifacts = mutableListOf<Uri>()
                    var encryptedUri: Uri? = null
                    try {
                        val uri = writeToDocuments(
                            fileName = name,
                            createdArtifacts = createdArtifacts,
                            mimeType = "application/octet-stream",
                        ) { output -> output.write(bytes) }
                        writeChecksumSidecar(name, checksum, createdArtifacts)
                        writeManifestSidecar(name, manifest, createdArtifacts)
                        publishDocuments(createdArtifacts, primaryUri = uri)
                        encryptedUri = uri
                    } catch (failure: Throwable) {
                        rollbackCreatedArtifacts(createdArtifacts, failure)
                        throw failure
                    }
                    val savedUri = encryptedUri ?: error("Encrypted backup produced no file")
                    // Mirror the plaintext path: publish first, protect the new set,
                    // and surface a rotation failure without deleting the new backup.
                    val rotationFailure = runCatching {
                        rotateBackups(protectedNames = setOf(name))
                    }.exceptionOrNull()
                    settings.setLastBackupExportMillis(System.currentTimeMillis())
                    if (rotationFailure != null) {
                        throw IllegalStateException(
                            "Backup saved, but older backups could not be pruned. The newest backup is intact.",
                            rotationFailure,
                        )
                    }
                    savedUri
                } finally {
                    csv.fill(0)
                }
            } finally {
                passphrase.fill('\u0000')
            }
        }
    }

    /** Silent daily snapshot so a reinstall can always be restored from storage. */
    suspend fun autoExportIfDue() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val last = settings.lastBackupExportMillis.first()
            // 0 means the user has never exported a snapshot: do not write history to
            // shared storage without that explicit action.
            if (last <= 0L) return
            val interval = settings.autoBackupInterval.first()
            if (System.currentTimeMillis() - last < interval.intervalMillis) return
            export()
        }
    }

    suspend fun hasLocalHistory(): Boolean = withContext(Dispatchers.IO) {
        runCatching { history.hasAnyHistory() }.getOrDefault(false)
    }

    data class BackupCandidate(val uri: Uri, val displayName: String)

    data class PreviewResult(
        val preview: BackupPreview,
        val checksumVerified: Boolean?,
        /** True when the file is a passphrase envelope rather than a plaintext CSV. */
        val encrypted: Boolean = false,
        /** null when the backup carries no passphrase-derived authentication code. */
        val authenticated: Boolean? = null,
    )

    /** Newest CSV in Documents/PhoneMonitor, if one exists. */
    suspend fun latestBackup(): BackupCandidate? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null
        runCatching {
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
            )
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf(
                "$DOCUMENTS_ROOT/",
                "phone_monitor_backup_%.csv",
            )
            context.contentResolver.query(
                collection,
                projection,
                selection,
                args,
                "${MediaStore.MediaColumns.DISPLAY_NAME} DESC",
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val id = cursor.getLong(0)
                val name = cursor.getString(1) ?: return@use null
                if (!name.startsWith("phone_monitor_backup_")) return@use null
                BackupCandidate(
                    uri = ContentUris.withAppendedId(collection, id),
                    displayName = name,
                )
            }
        }.getOrNull()
    }

    suspend fun preview(uri: Uri): Result<PreviewResult> = withContext(Dispatchers.IO) {
        runCatching {
            recoverInterruptedRestore()
            if (isEncryptedFile(uri)) {
                error(ENCRYPTED_NEEDS_PASSPHRASE)
            }
            val manifest = verifyManifest(uri)
            val verified = verifyChecksum(uri, manifest)
            if (verified == false) error("Backup checksum mismatch. The file may be damaged or modified.")
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open the selected file")
            val preview = input.use { stream ->
                BufferedReader(InputStreamReader(limited(stream), Charsets.UTF_8)).use { reader ->
                    history.previewBackupStream(reader)
                }
            }
            PreviewResult(
                preview = preview,
                checksumVerified = verified,
                encrypted = false,
                authenticated = null,
            )
        }
    }

    /** Reads the passphrase envelope and counts restorable rows; writes nothing. */
    suspend fun preview(uri: Uri, passphrase: CharArray): Result<PreviewResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                recoverInterruptedRestore()
                try {
                    val bytes = readAllBytes(uri)
                    val manifest = requireEncryptedManifest(uri)
                    verifyEncryptedAuthentication(uri, bytes, manifest, passphrase)
                    val plaintext = decryptBackup(bytes, passphrase)
                    val preview = try {
                        BufferedReader(StringReader(plaintext.toString(Charsets.UTF_8))).use { reader ->
                            history.previewBackupStream(reader)
                        }
                    } finally {
                        plaintext.fill(0)
                    }
                    PreviewResult(
                        preview = preview,
                        checksumVerified = true,
                        encrypted = true,
                        authenticated = true,
                    )
                } finally {
                    passphrase.fill('\u0000')
                }
            }
        }

    suspend fun import(uri: Uri): Result<ImportCounts> = withContext(Dispatchers.IO) {
        runCatching {
            recoverPendingRestore()
            if (isEncryptedFile(uri)) {
                error(ENCRYPTED_NEEDS_PASSPHRASE)
            }
            val manifest = verifyManifest(uri)
            if (verifyChecksum(uri, manifest) == false) {
                error("Backup checksum mismatch. The file may be damaged or modified.")
            }
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open the selected file")
            input.use { stream ->
                BufferedReader(InputStreamReader(limited(stream), Charsets.UTF_8)).use { reader ->
                    restoreFromReader(reader)
                }
            }
        }
    }

    /** Restores a passphrase-encrypted backup after authenticating its manifest. */
    suspend fun import(uri: Uri, passphrase: CharArray): Result<ImportCounts> =
        withContext(Dispatchers.IO) {
            runCatching {
                recoverPendingRestore()
                try {
                    val bytes = readAllBytes(uri)
                    val manifest = requireEncryptedManifest(uri)
                    verifyEncryptedAuthentication(uri, bytes, manifest, passphrase)
                    val plaintext = decryptBackup(bytes, passphrase)
                    try {
                        BufferedReader(StringReader(plaintext.toString(Charsets.UTF_8))).use { reader ->
                            restoreFromReader(reader)
                        }
                    } finally {
                        plaintext.fill(0)
                    }
                } finally {
                    passphrase.fill('\u0000')
                }
            }
        }

    data class RestoreRecovery(
        val settingsApplied: Boolean,
        val createdAtMillis: Long,
    )

    /**
     * Completes a restore that stopped after the Room commit but before preferences
     * were written. Room rows are transactional; DataStore is a separate store, so
     * this journal closes that window without claiming cross-store atomicity.
     * Idempotent, local, and safe to call before any backup action.
     */
    suspend fun recoverInterruptedRestore(): RestoreRecovery? = withContext(Dispatchers.IO) {
        val journal = RestoreJournal(context)
        val record = journal.read() ?: return@withContext null
        val applied = runCatching { settings.restoreSettings(record.appliedSettings) }
        if (applied.isSuccess) journal.clear()
        RestoreRecovery(
            settingsApplied = applied.isSuccess,
            createdAtMillis = record.createdAtMillis,
        )
    }

    /**
     * Runs journal recovery before a backup action. When a previous restore's
     * preferences still cannot be applied, abort instead of overwriting that
     * journal with a new one; the rows from the earlier restore stay committed and
     * the error says so.
     */
    private suspend fun recoverPendingRestore() {
        val recovery = recoverInterruptedRestore() ?: return
        if (!recovery.settingsApplied) {
            error(
                "An earlier restore is waiting for its preferences to be applied. " +
                    "Retry once settings can be written; its history rows are already restored.",
            )
        }
    }

    /**
     * Imports one CSV stream into Room atomically, then applies preferences with a
     * write-ahead journal. This is intentionally not a transaction across stores:
     * Room and DataStore commit separately. The journal is written after the Room
     * commit and before the preference write, so a process death in that window can
     * finish the preference step on the next backup action. A death between the Room
     * commit and the journal write cannot be recovered; preferences then stay
     * unapplied and the restored rows remain. Failures are reported truthfully
     * instead of pretending the two stores changed atomically.
     */
    private suspend fun restoreFromReader(reader: Reader): ImportCounts {
        val previousSettings = settings.portableSettings()
        val result = history.importBackupStream(reader)
        if (result.settings.isEmpty()) {
            if (result.counts.imported == 0) error("No readable backup rows in this file")
            return result.counts
        }
        val journal = RestoreJournal(context)
        try {
            journal.write(result.settings)
        } catch (failure: Throwable) {
            // The rows are already committed; without the journal a crash could not
            // ever apply the preferences, so the outcome must not be described as a
            // clean import failure.
            throw IllegalStateException(
                "History rows were restored, but preferences were not applied because the " +
                    "restore journal could not be written. The restored rows remain in place.",
                failure,
            )
        }
        return try {
            settings.restoreSettings(result.settings)
            journal.clear()
            result.counts.copy(settingsApplied = true)
        } catch (failure: Throwable) {
            val rollback = runCatching { settings.restoreSettings(previousSettings) }
            if (rollback.isFailure) {
                failure.addSuppressed(
                    IllegalStateException(
                        "Could not restore the previous preferences",
                        rollback.exceptionOrNull(),
                    ),
                )
            } else {
                journal.clear()
            }
            throw IllegalStateException(
                "History rows were restored, but preferences could not be applied" +
                    if (rollback.isSuccess) "; the previous preferences were kept." else ".",
                failure,
            )
        }
    }

    private fun isEncryptedFile(uri: Uri): Boolean {
        if (displayName(uri)?.endsWith(".pmenc", ignoreCase = true) == true) return true
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val header = ByteArray(32)
                val read = stream.read(header)
                read > 0 && BackupCrypto.isEncryptedEnvelope(header, read)
            } ?: false
        }.getOrDefault(false)
    }

    private fun requireEncryptedManifest(uri: Uri): BackupManifest {
        val manifest = verifyManifest(uri)
            ?: error("An encrypted backup needs its .manifest.json sidecar to authenticate.")
        if (!manifest.isEncrypted) error("This file is not a passphrase-encrypted backup.")
        return manifest
    }

    private fun verifyEncryptedAuthentication(
        uri: Uri,
        bytes: ByteArray,
        manifest: BackupManifest,
        passphrase: CharArray,
    ) {
        if (!BackupCrypto.verifyManifestHmac(manifest, passphrase)) {
            error("Passphrase is wrong, or the backup manifest was modified.")
        }
        val actual = sha256Hex(bytes)
        if (!actual.equals(manifest.checksumSha256, ignoreCase = true)) {
            error("Backup checksum mismatch. The file may be damaged or modified.")
        }
        readChecksumSidecar(uri)?.let { sidecar ->
            if (sidecar != actual) {
                error("Backup checksum mismatch. The file may be damaged or modified.")
            }
        }
    }

    private fun decryptBackup(bytes: ByteArray, passphrase: CharArray): ByteArray {
        if (!BackupCrypto.isEncryptedEnvelope(bytes)) {
            error("This file is not a passphrase-encrypted backup.")
        }
        return BackupCrypto.decrypt(String(bytes, Charsets.UTF_8), passphrase)
    }

    private fun readAllBytes(uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: error("Could not open the selected file")
        return input.use { stream ->
            val limited = SizeLimitedInputStream(
                stream,
                MAX_ENCRYPTED_ENVELOPE_BYTES,
                "Encrypted backup file is larger than 32 MB",
            )
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = limited.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun readChecksumSidecar(csvUri: Uri): String? {
        val name = displayName(csvUri) ?: return null
        val path = relativePath(csvUri) ?: return null
        val sidecar = findSidecar("$name.sha256", path) ?: return null
        return context.contentResolver.openInputStream(sidecar)?.use { stream ->
            val buffer = ByteArray(256)
            val length = stream.read(buffer)
            if (length <= 0) {
                null
            } else {
                String(buffer, 0, length, Charsets.UTF_8).trim().substringBefore(' ').lowercase()
                    .takeIf { CHECKSUM_PATTERN.matches(it) }
            }
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "unknown"

    // Callers export/exportEncrypted guard API 29 before reaching these writers.
    @SuppressLint("NewApi")
    private fun writeChecksumSidecar(
        name: String,
        checksum: String,
        createdArtifacts: MutableList<Uri>,
    ) {
        writeToDocuments(
            fileName = "$name.sha256",
            createdArtifacts = createdArtifacts,
            mimeType = "application/octet-stream",
        ) { output ->
            output.write("$checksum  $name\n".toByteArray(Charsets.UTF_8))
        }
    }

    @SuppressLint("NewApi")
    private fun writeManifestSidecar(
        name: String,
        manifest: BackupManifest,
        createdArtifacts: MutableList<Uri>,
    ) {
        writeToDocuments(
            fileName = "$name.manifest.json",
            createdArtifacts = createdArtifacts,
            mimeType = "application/json",
        ) { output ->
            output.write(manifest.toJson().toByteArray(Charsets.UTF_8))
        }
    }

    /**
     * Returns true when the sidecar checksum matches, false on mismatch, and null
     * when the backup predates checksums. Missing/malformed sidecars are not trusted.
     */
    private fun verifyChecksum(csvUri: Uri, manifest: BackupManifest?): Boolean? {
        val name = displayName(csvUri) ?: return null
        val path = relativePath(csvUri) ?: return null
        val sidecar = findSidecar("$name.sha256", path)
        val expectedSidecar = sidecar?.let { sidecarUri ->
            val text = context.contentResolver.openInputStream(sidecarUri)?.use { stream ->
                val buffer = ByteArray(256)
                val length = stream.read(buffer)
                if (length <= 0) null else String(buffer, 0, length, Charsets.UTF_8)
            } ?: return false
            text.trim().substringBefore(' ').lowercase()
                .takeIf { CHECKSUM_PATTERN.matches(it) } ?: return false
        }
        val expectedManifest = manifest?.checksumSha256?.lowercase()
        if (expectedSidecar == null && expectedManifest == null) return null
        if (expectedSidecar != null && expectedManifest != null && expectedSidecar != expectedManifest) {
            return false
        }
        val actual = runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(csvUri)?.use { source ->
                val input = limited(source)
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            } ?: return@runCatching null
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull() ?: return false
        return (expectedSidecar == null || expectedSidecar == actual) &&
            (expectedManifest == null || expectedManifest == actual)
    }

    private fun verifyManifest(csvUri: Uri): BackupManifest? {
        val name = displayName(csvUri) ?: return null
        val path = relativePath(csvUri) ?: return null
        val manifestUri = findSidecar("$name.manifest.json", path) ?: return null
        val manifest = context.contentResolver.openInputStream(manifestUri)?.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (true) {
                val length = stream.read(buffer)
                if (length < 0) break
                if (output.size() + length > MAX_MANIFEST_BYTES) {
                    error("Backup manifest is too large.")
                }
                output.write(buffer, 0, length)
            }
            BackupManifest.parse(output.toByteArray().toString(Charsets.UTF_8))
                ?: error("Backup manifest is malformed.")
        } ?: error("Could not read backup manifest.")
        manifest.validate(CURRENT_SCHEMA_VERSION)?.let { error(it) }
        return manifest
    }

    /**
     * Removes backups beyond [keep], oldest first. [protectedNames] are the primary
     * files published by the current export: they are never deletion candidates,
     * even when their timestamp sorts below an older file written with a skewed
     * clock. At least one backup is always kept. Sidecars are removed before the
     * primary file, so a partial failure leaves a still-restorable file rather than
     * an orphaned sidecar and no restore point.
     */
    private fun rotateBackups(
        keep: Int = MAX_BACKUP_FILES,
        protectedNames: Set<String> = emptySet(),
    ) {
        val keepCount = keep.coerceAtLeast(1)
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
            "(${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?)"
        val args = arrayOf(
            "$DOCUMENTS_ROOT/",
            "phone_monitor_backup_%.csv",
            "phone_monitor_backup_%.pmenc",
        )
        val backups = mutableListOf<Pair<Long, String>>()
        val cursor = context.contentResolver.query(
            collection,
            projection,
            selection,
            args,
            "${MediaStore.MediaColumns.DISPLAY_NAME} DESC",
        ) ?: error("Could not list existing backups for rotation")
        cursor.use {
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                backups += cursor.getLong(0) to name
            }
        }
        // Do not trust provider ordering: the keep/delete decision must be stable.
        val ordered = backups.sortedByDescending { it.second }
        val protectedCount = ordered.count { it.second in protectedNames }
        var slotsForOlder = (keepCount - protectedCount).coerceAtLeast(0)
        val expired = mutableListOf<Pair<Long, String>>()
        ordered.forEach { entry ->
            if (entry.second in protectedNames) return@forEach
            if (slotsForOlder > 0) {
                slotsForOlder--
            } else {
                expired += entry
            }
        }
        expired.forEach { (id, name) ->
            listOf("$name.sha256", "$name.manifest.json").forEach { sidecar ->
                findSidecar(sidecar, "$DOCUMENTS_ROOT/")?.let { uri ->
                    val sidecarDeleted = context.contentResolver.delete(uri, null, null)
                    check(sidecarDeleted > 0) {
                        "Could not remove an expired backup sidecar during rotation"
                    }
                }
            }
            val deleted = context.contentResolver.delete(
                ContentUris.withAppendedId(collection, id),
                null,
                null,
            )
            check(deleted > 0) { "Could not remove an expired backup during rotation" }
        }
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(
            uri,
            arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun relativePath(uri: Uri): String? =
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.RELATIVE_PATH),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun findSidecar(name: String, path: String): Uri? {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val cursor = context.contentResolver.query(
             collection,
             projection,
             "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
             arrayOf(name, path),
             "${MediaStore.MediaColumns._ID} DESC",
        ) ?: error("Could not find backup sidecar during rotation")
        return cursor.use {
             if (cursor.moveToFirst()) {
                 ContentUris.withAppendedId(collection, cursor.getLong(0))
             } else {
                 null
             }
         }
     }

    /**
     * The parser streams, so memory stays bounded independently of file size. A
     * 64 MB ceiling still protects against selecting an unrelated huge file.
     */
    private fun limited(stream: InputStream): InputStream =
        SizeLimitedInputStream(stream, MAX_BACKUP_BYTES, "Backup file is larger than 64 MB")

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun writeToDocuments(
        fileName: String,
        createdArtifacts: MutableList<Uri>,
        mimeType: String = "text/csv",
        relativePath: String = DOCUMENTS_ROOT,
        write: (java.io.OutputStream) -> Unit,
    ): Uri {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("Could not create the backup file")
        createdArtifacts += uri
        resolver.openOutputStream(uri)?.use(write)
            ?: error("Could not write the backup file")
        return uri
    }

    private fun publishDocuments(artifacts: List<Uri>, primaryUri: Uri) {
        check(artifacts.contains(primaryUri)) { "Backup CSV was not created" }
        val resolver = context.contentResolver
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        fun publish(uri: Uri) {
            check(resolver.update(uri, values, null, null) > 0) {
                "Could not publish a backup file"
            }
        }
        artifacts.forEach { if (it != primaryUri) publish(it) }
        publish(primaryUri)
    }

    private fun rollbackCreatedArtifacts(artifacts: List<Uri>, failure: Throwable) {
        artifacts.asReversed().forEach { uri ->
            runCatching { context.contentResolver.delete(uri, null, null) }
                .onFailure(failure::addSuppressed)
                .onSuccess { deleted ->
                    if (deleted <= 0) {
                        failure.addSuppressed(
                            IllegalStateException("Could not remove an incomplete backup artifact"),
                        )
                    }
                }
        }
    }

    private companion object {
        const val MAX_BACKUP_BYTES = 64L * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 16 * 1024
        const val MAX_BACKUP_FILES = 7
        const val MAX_ENCRYPTED_BYTES = 16 * 1024 * 1024
        const val MAX_ENCRYPTED_ENVELOPE_BYTES = 32L * 1024 * 1024
        const val MAX_ENCRYPTED_ROWS = 250_000
        const val ENCRYPTED_NEEDS_PASSPHRASE =
            "This backup is passphrase-encrypted. Restore it from the encrypted backup panel and enter the passphrase."
        const val CURRENT_SCHEMA_VERSION = PhoneMonitorDatabase.SCHEMA_VERSION
        val CHECKSUM_PATTERN = Regex("[0-9a-f]{64}")
        val DOCUMENTS_ROOT get() = "${Environment.DIRECTORY_DOCUMENTS}/PhoneMonitor"
    }
}

/**
 * Write-ahead note for a restore that spans two stores. It records the preference
 * values being applied so a crash between the Room commit and the DataStore write
 * can be completed on the next backup action. The in-process rollback uses the
 * pre-restore snapshot the repository holds in memory. Room and DataStore are
 * separate commit domains, so this note narrows but cannot eliminate the crash
 * window: there is no atomic commit across both stores.
 */
private class RestoreJournal(context: Context) {

    data class Record(
        val createdAtMillis: Long,
        val appliedSettings: Map<String, String>,
    )

    private val directory = context.applicationContext.filesDir
    private val file = File(directory, FILE_NAME)
    private val temporary = File(directory, "$FILE_NAME.tmp")

    fun read(): Record? {
        if (!file.isFile) return null
        // A transient read failure must not discard a valid pending journal; only a
        // successfully read but malformed payload is cleared.
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val record = runCatching {
            val json = JSONObject(text)
            Record(
                createdAtMillis = json.getLong("createdAtMillis"),
                appliedSettings = readSettings(json.optJSONObject("appliedSettings")),
            )
        }.getOrNull()
        if (record == null) clear()
        return record
    }

    fun write(appliedSettings: Map<String, String>) {
        val payload = JSONObject()
            .put("createdAtMillis", System.currentTimeMillis())
            .put("appliedSettings", toJson(appliedSettings))
            .toString()
        temporary.writeText(payload, Charsets.UTF_8)
        if (!temporary.renameTo(file)) {
            temporary.delete()
            file.writeText(payload, Charsets.UTF_8)
        }
    }

    fun clear() {
        runCatching { file.delete() }
        runCatching { temporary.delete() }
    }

    private fun toJson(values: Map<String, String>): JSONObject = JSONObject().apply {
        values.forEach { (key, value) -> put(key, value) }
    }

    private fun readSettings(json: JSONObject?): Map<String, String> {
        if (json == null) return emptyMap()
        val result = mutableMapOf<String, String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = json.optString(key)
        }
        return result
    }

    private companion object {
        const val FILE_NAME = "restore_journal.json"
    }
}


internal class SizeLimitedInputStream(
    input: InputStream,
    private val maxBytes: Long,
    private val tooLargeMessage: String,
) : FilterInputStream(input) {
    private var total = 0L

    init {
        require(maxBytes >= 0L)
    }

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) count(1)
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return super.read(buffer, offset, length)
        if (total > maxBytes) error(tooLargeMessage)
        val remaining = maxBytes - total
        val boundedLength = if (remaining >= length.toLong()) length else (remaining + 1).toInt()
        val read = super.read(buffer, offset, boundedLength)
        if (read > 0) count(read.toLong())
        return read
    }

    override fun skip(n: Long): Long {
        if (n <= 0L) return 0L
        val buffer = ByteArray(minOf(8 * 1024L, n).toInt())
        var skipped = 0L
        while (skipped < n) {
            val read = read(buffer, 0, minOf(buffer.size.toLong(), n - skipped).toInt())
            if (read <= 0) break
            skipped += read
        }
        return skipped
    }

    private fun count(bytes: Long) {
        total += bytes
        if (total > maxBytes) error(tooLargeMessage)
    }
}