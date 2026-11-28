package com.privatefix.app.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * SQLCipher at-rest encryption for the Room database.
 *
 * A random passphrase is generated once, wrapped with an AES-256-GCM key held by the
 * Android Keystore, and only the wrapped bytes are written to disk. The raw passphrase
 * never leaves the process and is never logged.
 *
 * Existing plaintext databases are converted with SQLCipher's `sqlcipher_export`, then
 * verified (integrity check, schema table count and `user_version`) before the files are
 * swapped. If conversion fails, the plaintext database is left untouched and the caller
 * may open it unencrypted for that launch; the next launch retries the conversion.
 */
class DatabaseEncryption(
    private val databaseFile: File,
    private val keyFile: File,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) {

    /**
     * Returns the passphrase Room/SQLCipher must use, or null when this launch must fall
     * back to the untouched plaintext database because conversion failed.
     *
     * @throws IllegalStateException when an encrypted database exists but its wrapped key
     * cannot be read (for example after a Keystore reset). The database is never deleted.
     */
    fun passphraseForOpen(): ByteArray? {
        recoverInterruptedMigration()
        val exists = databaseFile.isFile && databaseFile.length() > 0
        val plaintext = exists && DatabaseEncryptionFiles.hasSqliteHeader(databaseFile)
        val encrypted = exists && !plaintext
        // A key without a database protects nothing, so a stale/corrupt file is removed
        // rather than blocking a fresh encrypted install.
        if (!exists && keyFile.exists()) keyFile.delete()
        if (encrypted && !keyFile.isFile) {
            throw IllegalStateException(
                "An encrypted database exists but its wrapped key file is missing. " +
                    "The database was left untouched; restoring app data is required.",
            )
        }

        val passphrase = try {
            WrappedPassphraseStore(keyFile, keyAlias).loadOrCreate()
        } catch (failure: Exception) {
            if (encrypted) {
                throw IllegalStateException(
                    "The database encryption key cannot be read. The encrypted database " +
                        "was left untouched; restoring the Keystore key or app data is required.",
                    failure,
                )
            }
            Log.e(TAG, "Could not prepare the database encryption key; keeping plaintext data.", failure)
            // The key protects nothing while the database is plaintext. Removing an
            // unreadable wrapped key lets the next launch generate a fresh one.
            runCatching { keyFile.delete() }
            return null
        }

        if (!plaintext) return passphrase

        return try {
            migratePlaintext(passphrase)
            passphrase
        } catch (failure: Exception) {
            // Never delete user data: the original file is intact and the next launch retries.
            // Only the exception type is logged: a SQLCipher error may echo the ATTACH
            // statement, which contains the passphrase.
            Log.e(
                TAG,
                "Plaintext database encryption failed (${failure.javaClass.simpleName}); " +
                    "keeping plaintext data.",
            )
            cleanupFailedMigration()
            null
        }
    }

    /** Test/repair hook: true when the main database file is still unencrypted SQLite. */
    fun isPlaintextDatabase(): Boolean =
        databaseFile.isFile && DatabaseEncryptionFiles.hasSqliteHeader(databaseFile)

    private fun migratePlaintext(passphrase: ByteArray) {
        require(DatabaseEncryptionFiles.hasSqliteHeader(databaseFile)) {
            "Only a plaintext SQLite database can be migrated."
        }
        val temp = tempFile()
        val backup = backupFile()
        temp.delete()
        backup.delete()

        var sourceVersion = 0L
        var sourceTableCount = -1
        try {
            val source = SQLiteDatabase.openDatabase(
                databaseFile.absolutePath,
                null as String?,
                null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY,
                null,
            )
            try {
                source.checkpoint()
                sourceVersion = source.queryLong("PRAGMA user_version")
                sourceTableCount = source.queryLong(
                    "SELECT count(*) FROM sqlite_master WHERE type='table' " +
                        "AND name NOT LIKE 'sqlite_%'",
                ).toInt()
                source.rawExecSQL(
                    "ATTACH DATABASE ${sqlLiteral(temp.absolutePath)} AS encrypted " +
                        "KEY ${sqlLiteral(String(passphrase, Charsets.UTF_8))}",
                )
                try {
                    source.rawExecSQL("SELECT sqlcipher_export('encrypted')")
                } finally {
                    source.rawExecSQL("DETACH DATABASE encrypted")
                }
            } finally {
                source.close()
            }

            verifyEncryptedDatabase(temp, passphrase, sourceVersion.toInt(), sourceTableCount)
        } catch (failure: Exception) {
            temp.delete()
            throw failure
        }

        // WAL/SHM of the plaintext database are stale after the checkpoint. They must not
        // survive next to the encrypted main file, or SQLCipher would try to read them.
        deleteSidecarFiles(databaseFile)

        if (!databaseFile.renameTo(backup)) {
            temp.delete()
            throw IllegalStateException("Could not move the plaintext database aside.")
        }
        if (!temp.renameTo(databaseFile)) {
            // Put the original back; the wrapped key stays valid for the next attempt.
            backup.renameTo(databaseFile)
            temp.delete()
            throw IllegalStateException("Could not install the encrypted database.")
        }
        // Verification already passed; the plaintext copy must not linger.
        backup.delete()
        Log.i(TAG, "Database encrypted with SQLCipher; verified $sourceTableCount table(s).")
    }

    private fun verifyEncryptedDatabase(
        file: File,
        passphrase: ByteArray,
        expectedVersion: Int,
        expectedTableCount: Int,
    ) {
        val database = SQLiteDatabase.openDatabase(
            file.absolutePath,
            passphrase,
            null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY,
            null,
        )
        try {
            // sqlcipher_export copies tables and the Room identity hash but not necessarily
            // PRAGMA user_version, which Room uses to select migrations.
            database.rawExecSQL("PRAGMA user_version = $expectedVersion")
            database.checkpoint()
            val integrity = database.queryString("PRAGMA integrity_check")
            check(integrity.equals("ok", ignoreCase = true)) {
                "Encrypted database integrity check returned: $integrity"
            }
            val version = database.queryLong("PRAGMA user_version").toInt()
            check(version == expectedVersion) {
                "Encrypted database schema version mismatch."
            }
            val tables = database.queryLong(
                "SELECT count(*) FROM sqlite_master WHERE type='table' " +
                    "AND name NOT LIKE 'sqlite_%'",
            ).toInt()
            check(tables == expectedTableCount) {
                "Encrypted database table count mismatch."
            }
        } finally {
            database.close()
        }
    }

    private fun recoverInterruptedMigration() {
        val temp = tempFile()
        val backup = backupFile()
        if (!databaseFile.exists()) {
            when {
                temp.exists() -> temp.renameTo(databaseFile)
                backup.exists() -> backup.renameTo(databaseFile)
            }
        }
        if (databaseFile.exists() && backup.exists() &&
            !DatabaseEncryptionFiles.hasSqliteHeader(databaseFile)
        ) {
            // Previous swap completed; remove the plaintext copy.
            backup.delete()
        }
        if (databaseFile.exists() && temp.exists()) temp.delete()
        if (databaseFile.exists() && DatabaseEncryptionFiles.hasSqliteHeader(databaseFile)) {
            // A rollback may leave an encrypted temporary file; it must not be picked up later.
            temp.delete()
        }
    }

    private fun cleanupFailedMigration() {
        tempFile().delete()
        val backup = backupFile()
        if (!databaseFile.exists() && backup.exists()) {
            backup.renameTo(databaseFile)
        }
        if (databaseFile.exists() && backup.exists() &&
            DatabaseEncryptionFiles.hasSqliteHeader(databaseFile)
        ) {
            backup.delete()
        }
    }

    private fun tempFile(): File = File(databaseFile.parentFile, databaseFile.name + ".encrypted.tmp")

    private fun backupFile(): File = File(databaseFile.parentFile, databaseFile.name + ".plaintext.bak")

    private fun deleteSidecarFiles(database: File) {
        File(database.path + "-wal").delete()
        File(database.path + "-shm").delete()
        File(database.path + "-journal").delete()
    }

    private fun SQLiteDatabase.checkpoint() {
        val cursor = rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null)
        try {
            cursor.moveToFirst()
        } finally {
            cursor.close()
        }
    }

    private fun SQLiteDatabase.queryLong(sql: String): Long {
        val cursor = rawQuery(sql, null)
        return try {
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        } finally {
            cursor.close()
        }
    }

    private fun SQLiteDatabase.queryString(sql: String): String {
        val cursor = rawQuery(sql, null)
        return try {
            if (cursor.moveToFirst()) cursor.getString(0) ?: "" else ""
        } finally {
            cursor.close()
        }
    }

    private fun sqlLiteral(value: String): String = "'" + value.replace("'", "''") + "'"

    companion object {
        const val DEFAULT_DATABASE_NAME = "phone_monitor.db"
        const val DEFAULT_KEY_ALIAS = "privatefix_db_key_v1"
        private const val KEY_FILE_NAME = "db_encryption_v1.bin"
        private const val TAG = "DatabaseEncryption"

        fun forApp(context: android.content.Context): DatabaseEncryption = DatabaseEncryption(
            databaseFile = context.getDatabasePath(DEFAULT_DATABASE_NAME),
            keyFile = File(context.noBackupFilesDir, KEY_FILE_NAME),
        )
    }
}

/**
 * Reads or creates the wrapped database passphrase. The Keystore key is AES-256-GCM and
 * never exported; the on-disk format stores only the IV and ciphertext.
 */
internal class WrappedPassphraseStore(
    private val file: File,
    private val alias: String,
) {
    fun loadOrCreate(): ByteArray {
        if (file.exists()) {
            val record = DatabaseEncryptionFiles.decode(file.readBytes())
            return unwrap(record.iv, record.ciphertext)
        }
        val passphrase = DatabaseEncryptionFiles.newPassphrase()
        val wrapped = wrap(passphrase)
        write(wrapped)
        return passphrase
    }

    private fun wrap(passphrase: ByteArray): DatabaseEncryptionFiles.WrappedKey {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ciphertext = cipher.doFinal(passphrase)
        return DatabaseEncryptionFiles.WrappedKey(iv = cipher.iv, ciphertext = ciphertext)
    }

    private fun unwrap(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun write(wrapped: DatabaseEncryptionFiles.WrappedKey) {
        file.parentFile?.mkdirs()
        val atomicFile = AtomicFile(file)
        val output = atomicFile.startWrite()
        try {
            output.write(DatabaseEncryptionFiles.encode(wrapped))
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (failure: Exception) {
            atomicFile.failWrite(output)
            throw failure
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}

/** Pure file-format helpers shared by production code and plain JVM tests. */
internal object DatabaseEncryptionFiles {

    private val MAGIC = byteArrayOf(
        'P'.code.toByte(),
        'F'.code.toByte(),
        'D'.code.toByte(),
        'B'.code.toByte(),
        'K'.code.toByte(),
        'E'.code.toByte(),
        'Y'.code.toByte(),
        1,
    )
    private const val MIN_IV_BYTES = 12
    private const val MAX_IV_BYTES = 32
    private const val PASSPHRASE_BYTES = 32
    private const val MAX_WRAPPED_BYTES = 4096
    private const val MIN_CIPHERTEXT_BYTES = 17

    val sqliteHeader: ByteArray = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    data class WrappedKey(val iv: ByteArray, val ciphertext: ByteArray)

    /** Random 256-bit passphrase encoded as ASCII so it is safe in an SQLCipher KEY literal. */
    fun newPassphrase(random: SecureRandom = SecureRandom()): ByteArray {
        val bytes = ByteArray(PASSPHRASE_BYTES)
        random.nextBytes(bytes)
        return Base64.getEncoder().withoutPadding().encodeToString(bytes).toByteArray(Charsets.US_ASCII)
    }

    fun encode(wrapped: WrappedKey): ByteArray {
        require(wrapped.iv.size in MIN_IV_BYTES..MAX_IV_BYTES) { "Invalid IV length." }
        require(wrapped.ciphertext.isNotEmpty()) { "Wrapped key is empty." }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.write(MAGIC)
            output.writeInt(wrapped.iv.size)
            output.write(wrapped.iv)
            output.write(wrapped.ciphertext)
        }
        return bytes.toByteArray()
    }

    fun decode(raw: ByteArray): WrappedKey = try {
        DataInputStream(ByteArrayInputStream(raw)).use { input ->
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Unknown wrapped key format." }
            val ivLength = input.readInt()
            require(ivLength in MIN_IV_BYTES..MAX_IV_BYTES) { "Invalid wrapped key IV length." }
            val iv = ByteArray(ivLength)
            input.readFully(iv)
            val remaining = input.available()
            require(remaining in MIN_CIPHERTEXT_BYTES..MAX_WRAPPED_BYTES) {
                "Invalid wrapped key length."
            }
            val ciphertext = ByteArray(remaining)
            input.readFully(ciphertext)
            WrappedKey(iv, ciphertext)
        }
    } catch (failure: IllegalArgumentException) {
        throw failure
    } catch (failure: Exception) {
        throw IllegalArgumentException("Invalid wrapped key payload.", failure)
    }

    fun hasSqliteHeader(file: File): Boolean {
        if (!file.isFile || file.length() < sqliteHeader.size) return false
        return file.inputStream().use { input ->
            val header = ByteArray(sqliteHeader.size)
            var read = 0
            while (read < header.size) {
                val count = input.read(header, read, header.size - read)
                if (count < 0) return false
                read += count
            }
            header.contentEquals(sqliteHeader)
        }
    }
}
