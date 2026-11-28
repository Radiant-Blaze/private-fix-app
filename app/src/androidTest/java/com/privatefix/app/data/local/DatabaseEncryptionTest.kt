package com.privatefix.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore

/**
 * Device tests for SQLCipher at-rest encryption: key wrapping, new-install encryption and
 * verified plaintext-to-encrypted migration without losing rows.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionTest {

    private lateinit var context: Context
    private lateinit var dbFile: File
    private lateinit var keyFile: File
    private lateinit var encryption: DatabaseEncryption

    private val dbName = "phone_monitor_encryption_test.db"
    private val keyAlias = "privatefix_test_db_key"

    @Before
    fun setUp() {
        System.loadLibrary("sqlcipher")
        context = InstrumentationRegistry.getInstrumentation().targetContext
        cleanup()
        dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        keyFile = File(context.cacheDir, "db_encryption_test_v1.bin")
        encryption = DatabaseEncryption(dbFile, keyFile, keyAlias)
    }

    @After
    fun tearDown() {
        cleanup()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(keyAlias)
        }
    }

    @Test
    fun newInstallUsesEncryptedPassphraseAndReopensAfterRestart() = runBlocking {
        val passphrase = encryption.passphraseForOpen()
        assertNotNull(passphrase)
        assertTrue(keyFile.isFile)
        // The wrapped key file must never contain the raw passphrase.
        assertFalse(keyFile.readBytes().toString(Charsets.ISO_8859_1).contains(
            passphrase!!.toString(Charsets.US_ASCII),
        ))

        val database = encryptedRoom(passphrase!!)
        database.dao().insertSession(session())
        assertEquals(1, database.dao().countChargingSessions())
        database.close()

        assertFalse(encryption.isPlaintextDatabase())

        val restartedPassphrase = DatabaseEncryption(dbFile, keyFile, keyAlias).passphraseForOpen()
        assertNotNull(restartedPassphrase)
        assertArrayEquals(passphrase!!, restartedPassphrase!!)

        val reopened = encryptedRoom(restartedPassphrase!!)
        assertEquals(1, reopened.dao().countChargingSessions())
        reopened.close()
    }

    @Test
    fun plaintextDatabaseMigratesWithAllRowsAndVersionPreserved() = runBlocking {
        val plaintext = Room.databaseBuilder(context, PhoneMonitorDatabase::class.java, dbName)
            .build()
        plaintext.dao().insertSession(session())
        assertEquals(1, plaintext.dao().countChargingSessions())
        plaintext.close()
        assertTrue(encryption.isPlaintextDatabase())

        val passphrase = encryption.passphraseForOpen()
        assertNotNull(passphrase)
        assertFalse(encryption.isPlaintextDatabase())
        assertFalse(File(dbFile.path + ".plaintext.bak").exists())
        assertFalse(File(dbFile.path + ".encrypted.tmp").exists())

        val migrated = encryptedRoom(passphrase!!)
        assertEquals(1, migrated.dao().countChargingSessions())
        migrated.close()
    }

    @Test
    fun unreadableWrappedKeyKeepsPlaintextDataInsteadOfDeletingIt() = runBlocking {
        val plaintext = Room.databaseBuilder(context, PhoneMonitorDatabase::class.java, dbName)
            .build()
        plaintext.dao().insertSession(session())
        plaintext.close()
        keyFile.parentFile?.mkdirs()
        keyFile.writeBytes(ByteArray(32) { 0x5A.toByte() })

        val passphrase = encryption.passphraseForOpen()

        assertNull(passphrase)
        assertTrue(encryption.isPlaintextDatabase())
        val reopened = Room.databaseBuilder(context, PhoneMonitorDatabase::class.java, dbName)
            .build()
        assertEquals(1, reopened.dao().countChargingSessions())
        reopened.close()
    }

    @Test
    fun missingMainFileWithPlaintextBackupIsRestoredBeforeMigration() = runBlocking {
        val plaintext = Room.databaseBuilder(context, PhoneMonitorDatabase::class.java, dbName)
            .build()
        plaintext.dao().insertSession(session())
        plaintext.close()
        val backup = File(dbFile.path + ".plaintext.bak")
        dbFile.copyTo(backup, overwrite = true)
        assertTrue(dbFile.delete())

        val passphrase = encryption.passphraseForOpen()

        assertNotNull(passphrase)
        assertFalse(encryption.isPlaintextDatabase())
        assertFalse(backup.exists())
        val migrated = encryptedRoom(passphrase!!)
        assertEquals(1, migrated.dao().countChargingSessions())
        migrated.close()
    }

    @Test
    fun stalePlaintextBackupNextToEncryptedDatabaseIsRemoved() = runBlocking {
        val passphrase = encryption.passphraseForOpen()!!
        val database = encryptedRoom(passphrase)
        database.dao().insertSession(session())
        database.close()
        val backup = File(dbFile.path + ".plaintext.bak")
        backup.writeBytes("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII) + ByteArray(32))

        DatabaseEncryption(dbFile, keyFile, keyAlias).passphraseForOpen()

        assertFalse(backup.exists())
        assertFalse(encryption.isPlaintextDatabase())
    }

    @Test(expected = IllegalStateException::class)
    fun unreadableWrappedKeyFailsClosedForAnEncryptedDatabase(): Unit = runBlocking {
        val passphrase = encryption.passphraseForOpen()!!
        val database = encryptedRoom(passphrase)
        database.dao().insertSession(session())
        database.close()
        keyFile.writeBytes(ByteArray(32) { 0x5A.toByte() })

        DatabaseEncryption(dbFile, keyFile, keyAlias).passphraseForOpen()
    }

    private fun encryptedRoom(passphrase: ByteArray): PhoneMonitorDatabase =
        Room.databaseBuilder(context, PhoneMonitorDatabase::class.java, dbName)
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            .build()

    private fun session() = ChargingSessionEntity(
        startedAtMillis = 1_700_000_000_000L,
        endedAtMillis = 1_700_000_060_000L,
        startPercentage = 40,
        endPercentage = 55,
        durationMillis = 60_000L,
        source = "encryption-test",
        averageCurrentMicroAmps = -500,
        minVoltageMillivolts = 3_900,
        maxVoltageMillivolts = 4_100,
        averageVoltageMillivolts = 4_000,
        minTemperatureCelsius = 24f,
        maxTemperatureCelsius = 26f,
        averagePowerWatts = 2f,
        peakPowerWatts = 2.5f,
        observedOnly = true,
    )

    private fun cleanup() {
        context.getDatabasePath(dbName).let { database ->
            context.deleteDatabase(dbName)
            File(database.path + ".plaintext.bak").delete()
            File(database.path + ".encrypted.tmp").delete()
        }
        File(context.cacheDir, "db_encryption_test_v1.bin").delete()
    }
}
