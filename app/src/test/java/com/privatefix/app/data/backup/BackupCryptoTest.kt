package com.privatefix.app.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * JVM tests for the passphrase envelope and the manifest HMAC. Both layers must
 * reject tampering and a wrong passphrase: removing the AES-GCM tag check or the
 * HMAC comparison makes these tests fail instead of returning garbage or true.
 */
class BackupCryptoTest {

    private val passphrase = "correct-horse-battery".toCharArray()
    private val plaintext =
        "timestamp,battery_percent\n1700000000000,83\n".toByteArray(Charsets.UTF_8)

    private fun password() = passphrase.copyOf()

    private fun encryptText(iterations: Int = BackupCrypto.MIN_ITERATIONS): String =
        BackupCrypto.encrypt(plaintext, password(), iterations).text

    private fun headerValue(envelope: String, key: String): String =
        envelope.lines().first { it.startsWith("$key=") }.substringAfter('=')

    private fun withHeaderValue(envelope: String, key: String, value: String): String =
        envelope.lines().joinToString("\n") { line ->
            if (line.startsWith("$key=")) "$key=$value" else line
        }

    private fun bodyOf(envelope: String): String {
        val delimiter = envelope.indexOf(DELIMITER)
        require(delimiter >= 0)
        return envelope.substring(delimiter + DELIMITER.length).filterNot { it.isWhitespace() }
    }

    /**
     * Flips one byte inside the decoded payload, counted from the end, so a tag
     * mutation and a ciphertext mutation can be distinguished.
     */
    private fun mutatePayload(envelope: String, indexFromEnd: Int): String {
        val delimiter = envelope.indexOf(DELIMITER)
        val header = envelope.substring(0, delimiter + DELIMITER.length)
        val bytes = Base64.getDecoder().decode(bodyOf(envelope))
        val index = bytes.size - 1 - indexFromEnd
        bytes[index] = (bytes[index].toInt() xor 0x01).toByte()
        return "$header\n${Base64.getEncoder().encodeToString(bytes)}"
    }

    private fun encryptedManifest(): BackupManifest {
        val salt = BackupCrypto.newSalt()
        return BackupManifest(
            schemaVersion = 5,
            createdAtMillis = 123L,
            checksumSha256 = "a".repeat(64),
            rowCount = 2,
            appVersion = "1.1.0",
            encryption = BackupCrypto.ENCRYPTION,
            kdfIterations = BackupCrypto.MIN_ITERATIONS,
            kdfSaltBase64 = Base64.getEncoder().encodeToString(salt),
        )
    }

    @Test
    fun roundTripDecryptsOriginalBytesWithoutLeakingPlaintext() {
        val envelope = BackupCrypto.encrypt(plaintext, password(), BackupCrypto.MIN_ITERATIONS)

        assertTrue(BackupCrypto.isEncryptedEnvelope(envelope.text.toByteArray(Charsets.UTF_8)))
        assertTrue(envelope.text.startsWith("PHONE_MONITOR_BACKUP\n"))
        assertTrue(envelope.text.contains("cipher=${BackupCrypto.ENCRYPTION}"))
        assertFalse(envelope.text.contains("battery_percent"))
        assertEquals(BackupCrypto.MIN_ITERATIONS, envelope.iterations)
        assertEquals(
            BackupCrypto.SALT_BYTES,
            Base64.getDecoder().decode(envelope.saltBase64).size,
        )

        assertArrayEquals(plaintext, BackupCrypto.decrypt(envelope.text, password()))
    }

    @Test
    fun eachEncryptionUsesFreshSaltAndNonce() {
        val first = BackupCrypto.encrypt(plaintext, password(), BackupCrypto.MIN_ITERATIONS)
        val second = BackupCrypto.encrypt(plaintext, password(), BackupCrypto.MIN_ITERATIONS)

        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(bodyOf(first.text), bodyOf(second.text))
        assertArrayEquals(plaintext, BackupCrypto.decrypt(first.text, password()))
        assertArrayEquals(plaintext, BackupCrypto.decrypt(second.text, password()))
    }

    @Test
    fun wrongPassphraseFailsClosedAndCorrectPassphraseStillWorks() {
        val envelope = encryptText()

        val failure = assertThrows(IllegalStateException::class.java) {
            BackupCrypto.decrypt(envelope, "wrong-horse-battery".toCharArray())
        }
        assertTrue(failure.message.orEmpty().contains("Passphrase is wrong"))

        assertArrayEquals(plaintext, BackupCrypto.decrypt(envelope, password()))
    }

    @Test
    fun tamperedCiphertextFailsAuthentication() {
        val envelope = encryptText()

        val failure = assertThrows(IllegalStateException::class.java) {
            BackupCrypto.decrypt(mutatePayload(envelope, indexFromEnd = 24), password())
        }
        assertTrue(failure.message.orEmpty().contains("Passphrase is wrong"))
    }

    @Test
    fun tamperedAuthenticationTagFails() {
        val envelope = encryptText()

        assertThrows(IllegalStateException::class.java) {
            BackupCrypto.decrypt(mutatePayload(envelope, indexFromEnd = 0), password())
        }
    }

    @Test
    fun tamperedNonceOrSaltFailsAuthentication() {
        val envelope = encryptText()

        val ivLine = envelope.lines().first { it.startsWith("iv=") }
        val iv = Base64.getDecoder().decode(ivLine.substringAfter('='))
        iv[0] = (iv[0].toInt() xor 0x01).toByte()
        val tamperedIv = envelope.replace(
            ivLine,
            "iv=${Base64.getEncoder().encodeToString(iv)}",
        )
        assertThrows(IllegalStateException::class.java) {
            BackupCrypto.decrypt(tamperedIv, password())
        }

        val salt = Base64.getDecoder().decode(headerValue(envelope, "salt"))
        salt[0] = (salt[0].toInt() xor 0x01).toByte()
        val tamperedSalt = withHeaderValue(
            envelope,
            "salt",
            Base64.getEncoder().encodeToString(salt),
        )
        assertThrows(IllegalStateException::class.java) {
            BackupCrypto.decrypt(tamperedSalt, password())
        }
    }

    @Test
    fun truncatedPayloadFailsClosed() {
        val envelope = encryptText()
        val delimiter = envelope.indexOf(DELIMITER)
        val header = envelope.substring(0, delimiter + DELIMITER.length)
        val bytes = Base64.getDecoder().decode(bodyOf(envelope))
        val truncated = Base64.getEncoder().encodeToString(bytes.copyOf(bytes.size - 20))

        assertThrows(IllegalStateException::class.java) {
            BackupCrypto.decrypt("$header\n$truncated", password())
        }
    }

    @Test
    fun unsupportedOrMalformedHeadersFailClosed() {
        val envelope = encryptText()
        val cases = linkedMapOf(
            "not an envelope" to "timestamp,battery_percent\n1700000000000,83\n",
            "bare delimiter" to DELIMITER,
            "unsupported version" to envelope.replace("formatVersion=1", "formatVersion=2"),
            "unsupported cipher" to envelope.replace(
                "cipher=${BackupCrypto.ENCRYPTION}",
                "cipher=AES-128-CBC",
            ),
            "unsupported kdf" to envelope.replace(
                "kdf=PBKDF2WithHmacSHA256",
                "kdf=PBKDF2WithHmacSHA1",
            ),
            "iterations below minimum" to envelope.replace(
                "iterations=${BackupCrypto.MIN_ITERATIONS}",
                "iterations=${BackupCrypto.MIN_ITERATIONS - 1}",
            ),
            "iterations not a number" to withHeaderValue(envelope, "iterations", "many"),
            "salt not base64" to withHeaderValue(envelope, "salt", "not base64!!"),
            "salt too short" to withHeaderValue(
                envelope,
                "salt",
                Base64.getEncoder().encodeToString(ByteArray(BackupCrypto.SALT_BYTES - 1)),
            ),
            "nonce too short" to withHeaderValue(
                envelope,
                "iv",
                Base64.getEncoder().encodeToString(ByteArray(8)),
            ),
            "payload not base64" to envelope.substringBefore(DELIMITER) + DELIMITER + "\n@@@@",
        )

        cases.forEach { (label, value) ->
            assertThrows(label, IllegalStateException::class.java) {
                BackupCrypto.decrypt(value, password())
            }
        }
    }

    @Test
    fun passphraseLengthAndIterationBoundsAreEnforced() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(plaintext, "short".toCharArray(), BackupCrypto.MIN_ITERATIONS)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(
                plaintext,
                CharArray(BackupCrypto.MAX_PASSPHRASE_LENGTH + 1) { 'x' },
                BackupCrypto.MIN_ITERATIONS,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(plaintext, password(), BackupCrypto.MIN_ITERATIONS - 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(plaintext, password(), BackupCrypto.MAX_ITERATIONS + 1)
        }
    }

    @Test
    fun envelopeDetectionDistinguishesCsvFromEncryptedPayload() {
        assertFalse(BackupCrypto.isEncryptedEnvelope(plaintext))
        assertFalse(BackupCrypto.isEncryptedEnvelope("PHONE_MON".toByteArray(Charsets.US_ASCII)))
        assertTrue(BackupCrypto.isEncryptedEnvelope(encryptText().toByteArray(Charsets.US_ASCII)))

        val longer = "PHONE_MONITOR_BACKUP_TRAILING".toByteArray(Charsets.US_ASCII)
        assertTrue(
            BackupCrypto.isEncryptedEnvelope(
                longer,
                "PHONE_MONITOR_BACKUP".length,
            ),
        )
        assertFalse(BackupCrypto.isEncryptedEnvelope(longer, "PHONE_MON".length))
    }

    @Test
    fun authenticateProducesDeterministicVerifiableHmac() {
        val manifest = encryptedManifest()
        val authenticated = BackupCrypto.authenticate(manifest, password())

        assertEquals(authenticated, BackupCrypto.authenticate(manifest, password()))
        assertEquals(64, authenticated.hmacSha256?.length)
        assertTrue(authenticated.hmacSha256.orEmpty().matches(Regex("[0-9a-f]{64}")))
        assertTrue(BackupCrypto.verifyManifestHmac(authenticated, password()))
    }

    @Test
    fun wrongPassphraseOrEditedManifestFailsHmacVerification() {
        val authenticated = BackupCrypto.authenticate(encryptedManifest(), password())

        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated,
                "wrong-horse-battery".toCharArray(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(checksumSha256 = "b".repeat(64)),
                password(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(authenticated.copy(rowCount = 3), password()),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(createdAtMillis = authenticated.createdAtMillis + 1),
                password(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(appVersion = "9.9.9"),
                password(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(hmacSha256 = "0".repeat(64)),
                password(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(hmacSha256 = null),
                password(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(hmacSha256 = "abcd"),
                password(),
            ),
        )

        // Checksum case is normalised, so the same payload still authenticates.
        assertTrue(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(checksumSha256 = authenticated.checksumSha256.uppercase()),
                password(),
            ),
        )
    }

    @Test
    fun changingKeyDerivationWithoutThePassphraseFailsHmacVerification() {
        val authenticated = BackupCrypto.authenticate(encryptedManifest(), password())
        val otherSalt = Base64.getEncoder().encodeToString(BackupCrypto.newSalt())

        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(kdfSaltBase64 = otherSalt),
                password(),
            ),
        )
        assertFalse(
            BackupCrypto.verifyManifestHmac(
                authenticated.copy(kdfIterations = BackupCrypto.MIN_ITERATIONS + 1),
                password(),
            ),
        )
    }

    @Test
    fun authenticatingManifestWithoutKeyMetadataFailsClosed() {
        val plaintextManifest = BackupManifest(
            schemaVersion = 5,
            createdAtMillis = 123L,
            checksumSha256 = "a".repeat(64),
            rowCount = 2,
            appVersion = "1.1.0",
        )

        assertThrows(IllegalStateException::class.java) {
            BackupCrypto.authenticate(plaintextManifest, password())
        }
        assertThrows(IllegalStateException::class.java) {
            BackupCrypto.authenticate(
                encryptedManifest().copy(kdfIterations = null),
                password(),
            )
        }
        assertFalse(BackupCrypto.verifyManifestHmac(plaintextManifest, password()))
    }

    private companion object {
        const val DELIMITER = "-----"
    }
}
