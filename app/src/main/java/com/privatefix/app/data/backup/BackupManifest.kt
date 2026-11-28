package com.privatefix.app.data.backup

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Sidecar metadata for a backup file.
 *
 * The SHA-256 checksum detects accidental corruption but is not authentication:
 * anyone able to change the backup can replace the checksum too. Passphrase
 * backups therefore also carry an HMAC-SHA256 over the manifest fields and the
 * checksum, keyed from the passphrase. That HMAC is separate from the checksum
 * and fails closed when the passphrase is wrong or the manifest was edited.
 */
data class BackupManifest(
    val formatVersion: Int = FORMAT_VERSION,
    val schemaVersion: Int,
    val createdAtMillis: Long,
    val checksumSha256: String,
    val rowCount: Int,
    val appVersion: String,
    /** Encryption method for the payload, or null for a plaintext CSV backup. */
    val encryption: String? = null,
    val kdfIterations: Int? = null,
    val kdfSaltBase64: String? = null,
    /** HMAC-SHA256 over [hmacPayload], present only for passphrase backups. */
    val hmacSha256: String? = null,
) {
    val isEncrypted: Boolean get() = encryption != null

    fun toJson(): String = JSONObject().apply {
        put("formatVersion", formatVersion)
        put("schemaVersion", schemaVersion)
        put("createdAtMillis", createdAtMillis)
        put("checksumSha256", checksumSha256)
        put("rowCount", rowCount)
        put("appVersion", appVersion)
        encryption?.let { put("encryption", it) }
        kdfIterations?.let { put("kdfIterations", it) }
        kdfSaltBase64?.let { put("kdfSaltBase64", it) }
        hmacSha256?.let { put("hmacSha256", it) }
    }.toString()

    /**
     * Deterministic, line-delimited message so authentication does not depend on
     * JSON key ordering. The HMAC field itself is excluded.
     */
    fun hmacPayload(): String = buildString {
        append("formatVersion=").append(formatVersion).append('\n')
        append("schemaVersion=").append(schemaVersion).append('\n')
        append("createdAtMillis=").append(createdAtMillis).append('\n')
        append("checksumSha256=").append(checksumSha256.lowercase()).append('\n')
        append("rowCount=").append(rowCount).append('\n')
        append("appVersion=").append(appVersion).append('\n')
        append("encryption=").append(encryption ?: "none").append('\n')
        append("kdfIterations=").append(kdfIterations ?: 0).append('\n')
        append("kdfSaltBase64=").append(kdfSaltBase64 ?: "none")
    }

    fun validate(currentSchemaVersion: Int): String? {
        if (formatVersion < 1 || formatVersion > FORMAT_VERSION) {
            return "Backup manifest format is unsupported."
        }
        if (schemaVersion < 1) return "Backup schema version is malformed."
        if (schemaVersion > currentSchemaVersion) {
            return "Backup schema $schemaVersion is newer than supported schema $currentSchemaVersion."
        }
        if (createdAtMillis <= 0L) return "Backup creation time is malformed."
        if (!isHex(checksumSha256)) {
            return "Backup manifest checksum is malformed."
        }
        if (rowCount < 0) return "Backup manifest row count is malformed."
        if (encryption == null) {
            if (kdfIterations != null || kdfSaltBase64 != null) {
                return "Backup manifest has inconsistent encryption metadata."
            }
            if (hmacSha256 != null && !isHex(hmacSha256)) {
                return "Backup manifest authentication code is malformed."
            }
        } else {
            if (encryption != BackupCrypto.ENCRYPTION) {
                return "Backup encryption method is unsupported."
            }
            val iterations = kdfIterations ?: return "Backup key derivation is missing."
            if (iterations !in BackupCrypto.MIN_ITERATIONS..BackupCrypto.MAX_ITERATIONS) {
                return "Backup key derivation parameter is malformed."
            }
            val salt = kdfSaltBase64?.let { encoded ->
                runCatching { Base64.getDecoder().decode(encoded) }.getOrNull()
            } ?: return "Backup key salt is malformed."
            if (salt.size < BackupCrypto.SALT_BYTES) return "Backup key salt is malformed."
            if (hmacSha256 == null) {
                return "Encrypted backup is missing its manifest authentication code."
            }
            if (!isHex(hmacSha256)) return "Backup manifest authentication code is malformed."
        }
        return null
    }

    private fun isHex(value: String): Boolean =
        value.length == 64 && value.all { character ->
            character in '0'..'9' || character in 'a'..'f' || character in 'A'..'F'
        }

    companion object {
        const val FORMAT_VERSION = 1

        fun parse(json: String): BackupManifest? = runCatching {
            val value = JSONObject(json)
            BackupManifest(
                formatVersion = value.getInt("formatVersion"),
                schemaVersion = value.getInt("schemaVersion"),
                createdAtMillis = value.getLong("createdAtMillis"),
                checksumSha256 = value.getString("checksumSha256"),
                rowCount = value.optInt("rowCount", 0),
                appVersion = value.optString("appVersion", "unknown"),
                encryption = value.optString("encryption").takeIf { it.isNotBlank() },
                kdfIterations = if (value.has("kdfIterations")) {
                    value.optInt("kdfIterations")
                } else {
                    null
                },
                kdfSaltBase64 = value.optString("kdfSaltBase64").takeIf { it.isNotBlank() },
                hmacSha256 = value.optString("hmacSha256").takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }
}

/**
 * Passphrase-based backup protection built only on framework APIs.
 *
 * Keys are derived with PBKDF2-HMAC-SHA256 and split into an AES-256-GCM key and
 * an HMAC-SHA256 key. AES-GCM authenticates the payload; the HMAC authenticates
 * the manifest (including the payload checksum). Both are needed to restore, so a
 * modified manifest or a wrong passphrase fails before anything is written.
 */
object BackupCrypto {

    const val ENCRYPTION = "AES-256-GCM"
    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_PASSPHRASE_LENGTH = 256
    const val SALT_BYTES = 16
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 1_000_000
    const val ITERATIONS = 210_000

    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val DERIVED_KEY_BYTES = 64
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val ENVELOPE_MAGIC = "PHONE_MONITOR_BACKUP"
    private const val ENVELOPE_VERSION = 1
    private const val ENVELOPE_DELIMITER = "-----"

    data class EncryptedBackup(
        val text: String,
        val iterations: Int,
        val saltBase64: String,
    )

    private class DerivedKeys(val encryption: ByteArray, val authentication: ByteArray) {
        fun clear() {
            encryption.fill(0)
            authentication.fill(0)
        }
    }

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

    /** True when the first bytes identify a passphrase envelope (not a CSV). */
    fun isEncryptedEnvelope(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length < ENVELOPE_MAGIC.length) return false
        val prefix = String(bytes, 0, ENVELOPE_MAGIC.length, Charsets.US_ASCII)
        return prefix == ENVELOPE_MAGIC
    }

    fun encrypt(
        plaintext: ByteArray,
        passphrase: CharArray,
        iterations: Int = ITERATIONS,
    ): EncryptedBackup {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Use at least $MIN_PASSPHRASE_LENGTH characters for the backup passphrase."
        }
        require(passphrase.size <= MAX_PASSPHRASE_LENGTH) {
            "The backup passphrase is too long."
        }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Unsupported key derivation." }

        val salt = newSalt()
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val keys = deriveKeys(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keys.encryption, "AES"),
                GCMParameterSpec(TAG_BITS, iv),
            )
            val ciphertext = cipher.doFinal(plaintext)
            val text = buildString(ciphertext.size / 3 * 4 + 256) {
                append(ENVELOPE_MAGIC).append('\n')
                append("formatVersion=").append(ENVELOPE_VERSION).append('\n')
                append("cipher=").append(ENCRYPTION).append('\n')
                append("kdf=").append(KDF_ALGORITHM).append('\n')
                append("iterations=").append(iterations).append('\n')
                append("salt=").append(Base64.getEncoder().encodeToString(salt)).append('\n')
                append("iv=").append(Base64.getEncoder().encodeToString(iv)).append('\n')
                append(ENVELOPE_DELIMITER).append('\n')
                append(Base64.getEncoder().encodeToString(ciphertext))
            }
            return EncryptedBackup(
                text = text,
                iterations = iterations,
                saltBase64 = Base64.getEncoder().encodeToString(salt),
            )
        } finally {
            keys.clear()
            salt.fill(0)
            iv.fill(0)
        }
    }

    fun decrypt(envelope: String, passphrase: CharArray): ByteArray {
        val headerEnd = envelope.indexOf(ENVELOPE_DELIMITER)
        if (headerEnd < 0) throw IllegalStateException("This is not a Phone Monitor encrypted backup.")
        val headerLines = envelope.substring(0, headerEnd).trim().lines()
        if (headerLines.firstOrNull()?.trim() != ENVELOPE_MAGIC) {
            throw IllegalStateException("This is not a Phone Monitor encrypted backup.")
        }
        val header = headerLines.mapNotNull { line ->
            val index = line.indexOf('=')
            if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
        }.toMap()
        val version = header["formatVersion"]?.toIntOrNull()
        if (version != ENVELOPE_VERSION) {
            throw IllegalStateException("This encrypted backup version is not supported.")
        }
        if (header["cipher"] != ENCRYPTION) {
            throw IllegalStateException("This backup encryption method is not supported.")
        }
        if (header["kdf"] != KDF_ALGORITHM) {
            throw IllegalStateException("This backup key derivation is not supported.")
        }
        val iterations = header["iterations"]?.toIntOrNull()
            ?: throw IllegalStateException("Encrypted backup header is malformed.")
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) {
            throw IllegalStateException("Encrypted backup key derivation is malformed.")
        }
        val salt = header["salt"]?.let { decodeBase64(it) }
            ?: throw IllegalStateException("Encrypted backup key salt is malformed.")
        if (salt.size < SALT_BYTES) throw IllegalStateException("Encrypted backup key salt is malformed.")
        val iv = header["iv"]?.let { decodeBase64(it) }
            ?: throw IllegalStateException("Encrypted backup nonce is malformed.")
        if (iv.size != IV_BYTES) throw IllegalStateException("Encrypted backup nonce is malformed.")
        val body = envelope.substring(headerEnd + ENVELOPE_DELIMITER.length)
            .filterNot { it.isWhitespace() }
        val ciphertext = decodeBase64(body)
            ?: throw IllegalStateException("Encrypted backup payload is malformed.")

        val keys = deriveKeys(passphrase, salt, iterations)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keys.encryption, "AES"),
                GCMParameterSpec(TAG_BITS, iv),
            )
            try {
                cipher.doFinal(ciphertext)
            } catch (failure: Exception) {
                throw IllegalStateException(
                    "Passphrase is wrong, or the encrypted backup is damaged.",
                    failure,
                )
            }
        } finally {
            keys.clear()
            salt.fill(0)
            iv.fill(0)
        }
    }

    /** Returns a copy of [manifest] carrying its passphrase-derived HMAC. */
    fun authenticate(manifest: BackupManifest, passphrase: CharArray): BackupManifest {
        val salt = manifest.kdfSaltBase64?.let { decodeBase64(it) }
            ?: throw IllegalStateException("Encrypted backup manifest has no key salt.")
        val iterations = manifest.kdfIterations
            ?: throw IllegalStateException("Encrypted backup manifest has no key derivation.")
        val keys = deriveKeys(passphrase, salt, iterations)
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(keys.authentication, "HmacSHA256"))
            val hmac = mac.doFinal(manifest.hmacPayload().toByteArray(Charsets.UTF_8))
            manifest.copy(hmacSha256 = hmac.toHex())
        } finally {
            keys.clear()
            salt.fill(0)
        }
    }

    fun verifyManifestHmac(manifest: BackupManifest, passphrase: CharArray): Boolean {
        val expected = manifest.hmacSha256 ?: return false
        if (expected.length != 64) return false
        val salt = manifest.kdfSaltBase64?.let { decodeBase64(it) } ?: return false
        val iterations = manifest.kdfIterations ?: return false
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) return false
        val keys = deriveKeys(passphrase, salt, iterations)
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(keys.authentication, "HmacSHA256"))
            val actual = mac.doFinal(manifest.hmacPayload().toByteArray(Charsets.UTF_8))
            MessageDigest.isEqual(actual, decodeHex(expected) ?: return false)
        } catch (failure: Exception) {
            false
        } finally {
            keys.clear()
            salt.fill(0)
        }
    }

    private fun deriveKeys(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int,
    ): DerivedKeys {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Unsupported key derivation." }
        val spec = PBEKeySpec(passphrase, salt, iterations, DERIVED_KEY_BYTES * 8)
        try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
            val encoded = factory.generateSecret(spec).encoded
            require(encoded.size == DERIVED_KEY_BYTES) { "Key derivation produced an unexpected length." }
            return DerivedKeys(
                encryption = encoded.copyOfRange(0, 32),
                authentication = encoded.copyOfRange(32, 64),
            )
        } finally {
            spec.clearPassword()
        }
    }

    private fun decodeBase64(value: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(value) }.getOrNull()

    private fun decodeHex(value: String): ByteArray? {
        if (value.length % 2 != 0) return null
        return runCatching {
            ByteArray(value.length / 2) { index ->
                value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
