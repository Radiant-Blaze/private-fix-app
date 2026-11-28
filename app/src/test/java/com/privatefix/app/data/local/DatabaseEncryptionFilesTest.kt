package com.privatefix.app.data.local

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.SecureRandom
import kotlin.io.path.createTempDirectory

class DatabaseEncryptionFilesTest {

    @Test
    fun generatedPassphraseIsAsciiAndHighEntropy() {
        val deterministic = SecureRandom().apply { setSeed(42L) }
        val first = DatabaseEncryptionFiles.newPassphrase(deterministic)
        val second = DatabaseEncryptionFiles.newPassphrase(deterministic)

        assertTrue(first.all { it.toInt() in 0x21..0x7E })
        assertFalse(first.contentEquals(second))
        assertEquals(43, first.size)
    }

    @Test
    fun wrappedKeyRoundTripsThroughTheStoredFormat() {
        val wrapped = DatabaseEncryptionFiles.WrappedKey(
            iv = ByteArray(12) { it.toByte() },
            ciphertext = ByteArray(64) { (it * 3).toByte() },
        )

        val decoded = DatabaseEncryptionFiles.decode(DatabaseEncryptionFiles.encode(wrapped))

        assertArrayEquals(wrapped.iv, decoded.iv)
        assertArrayEquals(wrapped.ciphertext, decoded.ciphertext)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownMagicIsRejected() {
        val raw = DatabaseEncryptionFiles.encode(
            DatabaseEncryptionFiles.WrappedKey(ByteArray(12), ByteArray(32) { 1 }),
        )
        raw[0] = 'X'.code.toByte()
        DatabaseEncryptionFiles.decode(raw)
    }

    @Test(expected = IllegalArgumentException::class)
    fun truncatedPayloadIsRejected() {
        val raw = DatabaseEncryptionFiles.encode(
            DatabaseEncryptionFiles.WrappedKey(ByteArray(12), ByteArray(32) { 1 }),
        )
        DatabaseEncryptionFiles.decode(raw.copyOf(10))
    }

    @Test
    fun sqliteHeaderDetectionSeparatesPlaintextFromEncrypted() {
        val directory = createTempDirectory(prefix = "db-encryption").toFile()
        try {
            val plaintext = File(directory, "plain.db")
            plaintext.writeBytes(DatabaseEncryptionFiles.sqliteHeader + ByteArray(100))
            assertTrue(DatabaseEncryptionFiles.hasSqliteHeader(plaintext))

            val encrypted = File(directory, "encrypted.db")
            encrypted.writeBytes(ByteArray(128) { (it * 7).toByte() })
            assertFalse(DatabaseEncryptionFiles.hasSqliteHeader(encrypted))

            val truncated = File(directory, "short.db")
            truncated.writeBytes(ByteArray(4))
            assertFalse(DatabaseEncryptionFiles.hasSqliteHeader(truncated))
        } finally {
            directory.deleteRecursively()
        }
    }
}
