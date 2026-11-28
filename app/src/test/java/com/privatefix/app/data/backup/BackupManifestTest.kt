package com.privatefix.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class BackupManifestTest {

    private val manifest = BackupManifest(
        schemaVersion = 5,
        createdAtMillis = 123L,
        checksumSha256 = "a".repeat(64),
        rowCount = 42,
        appVersion = "1.1.0",
    )

    private val saltBase64 = Base64.getEncoder()
        .encodeToString(ByteArray(BackupCrypto.SALT_BYTES) { index -> index.toByte() })

    private val encryptedManifest = BackupManifest(
        schemaVersion = 5,
        createdAtMillis = 123L,
        checksumSha256 = "c".repeat(64),
        rowCount = 42,
        appVersion = "1.1.0",
        encryption = BackupCrypto.ENCRYPTION,
        kdfIterations = BackupCrypto.ITERATIONS,
        kdfSaltBase64 = saltBase64,
        hmacSha256 = "d".repeat(64),
    )

    @Test
    fun roundTripsAllFields() {
        val parsed = BackupManifest.parse(manifest.toJson())
        assertNotNull(parsed)
        assertEquals(manifest, parsed)
    }

    @Test
    fun plaintextManifestOmitsEncryptionFieldsAndValidates() {
        val json = manifest.toJson()

        assertFalse(json.contains("encryption"))
        assertFalse(json.contains("kdfIterations"))
        assertFalse(json.contains("kdfSaltBase64"))
        assertFalse(json.contains("hmacSha256"))

        val parsed = BackupManifest.parse(json)
        assertNotNull(parsed)
        assertFalse(parsed!!.isEncrypted)
        assertNull(parsed.validate(currentSchemaVersion = 5))
    }

    @Test
    fun encryptedManifestRoundTripsOptionalFields() {
        val parsed = BackupManifest.parse(encryptedManifest.toJson())

        assertEquals(encryptedManifest, parsed)
        assertTrue(parsed!!.isEncrypted)
        assertEquals(BackupCrypto.ITERATIONS, parsed.kdfIterations)
        assertEquals(saltBase64, parsed.kdfSaltBase64)
        assertEquals("d".repeat(64), parsed.hmacSha256)
        assertNull(parsed.validate(currentSchemaVersion = 5))
    }

    @Test
    fun parsesLegacyManifestWithoutOptionalFields() {
        val legacy = """
            {
              "formatVersion": 1,
              "schemaVersion": 3,
              "createdAtMillis": 123,
              "checksumSha256": "${"b".repeat(64)}",
              "rowCount": 7,
              "appVersion": "0.9.0",
              "futureField": "ignored by older readers"
            }
        """.trimIndent()

        val parsed = BackupManifest.parse(legacy)

        assertNotNull(parsed)
        assertEquals(7, parsed!!.rowCount)
        assertEquals("0.9.0", parsed.appVersion)
        assertNull(parsed.encryption)
        assertNull(parsed.kdfIterations)
        assertNull(parsed.kdfSaltBase64)
        assertNull(parsed.hmacSha256)
        assertFalse(parsed.isEncrypted)
        assertNull(parsed.validate(currentSchemaVersion = 5))
    }

    @Test
    fun legacyManifestMissingCountsUsesSafeDefaults() {
        val legacy = """
            {
              "formatVersion": 1,
              "schemaVersion": 2,
              "createdAtMillis": 9,
              "checksumSha256": "${"e".repeat(64)}"
            }
        """.trimIndent()

        val parsed = BackupManifest.parse(legacy)

        assertNotNull(parsed)
        assertEquals(0, parsed!!.rowCount)
        assertEquals("unknown", parsed.appVersion)
        assertNull(parsed.validate(currentSchemaVersion = 5))
    }

    @Test
    fun blankOptionalEncryptionFieldsParseAsAbsent() {
        val json = """
            {
              "formatVersion": 1,
              "schemaVersion": 5,
              "createdAtMillis": 123,
              "checksumSha256": "${"a".repeat(64)}",
              "rowCount": 1,
              "appVersion": "1.1.0",
              "encryption": "",
              "kdfSaltBase64": "",
              "hmacSha256": ""
            }
        """.trimIndent()

        val parsed = BackupManifest.parse(json)

        assertNotNull(parsed)
        assertNull(parsed!!.encryption)
        assertNull(parsed.kdfSaltBase64)
        assertNull(parsed.hmacSha256)
        assertFalse(parsed.isEncrypted)
        assertNull(parsed.validate(currentSchemaVersion = 5))
    }

    @Test
    fun rejectsNewerSchema() {
        assertEquals(
            "Backup schema 6 is newer than supported schema 5.",
            manifest.copy(schemaVersion = 6).validate(currentSchemaVersion = 5),
        )
    }

    @Test
    fun acceptsCurrentSchemaAndMalformedJsonFailsClosed() {
        assertNull(manifest.validate(currentSchemaVersion = 5))
        assertNull(BackupManifest.parse("not json"))
        assertNull(BackupManifest.parse("""{"formatVersion":1}"""))
    }

    @Test
    fun rejectsMalformedChecksumAndNegativeRowCount() {
        assertEquals(
            "Backup manifest checksum is malformed.",
            manifest.copy(checksumSha256 = "z".repeat(64)).validate(currentSchemaVersion = 5),
        )
        assertEquals(
            "Backup manifest row count is malformed.",
            manifest.copy(rowCount = -1).validate(currentSchemaVersion = 5),
        )
    }

    @Test
    fun rejectsOutOfRangeVersionsAndTimestamps() {
        listOf(0, BackupManifest.FORMAT_VERSION + 1).forEach { version ->
            assertEquals(
                "Backup manifest format is unsupported.",
                manifest.copy(formatVersion = version).validate(currentSchemaVersion = 5),
            )
        }
        assertEquals(
            "Backup schema version is malformed.",
            manifest.copy(schemaVersion = 0).validate(currentSchemaVersion = 5),
        )
        listOf(0L, -1L).forEach { created ->
            assertEquals(
                "Backup creation time is malformed.",
                manifest.copy(createdAtMillis = created).validate(currentSchemaVersion = 5),
            )
        }
    }

    @Test
    fun rejectsEncryptionMetadataOnPlaintextManifest() {
        listOf(
            manifest.copy(kdfIterations = BackupCrypto.ITERATIONS),
            manifest.copy(kdfSaltBase64 = saltBase64),
        ).forEach {
            assertEquals(
                "Backup manifest has inconsistent encryption metadata.",
                it.validate(currentSchemaVersion = 5),
            )
        }
        assertEquals(
            "Backup manifest authentication code is malformed.",
            manifest.copy(hmacSha256 = "not-hex").validate(currentSchemaVersion = 5),
        )
    }

    @Test
    fun rejectsUnsupportedEncryptionAndMissingKeyDerivation() {
        assertEquals(
            "Backup encryption method is unsupported.",
            encryptedManifest.copy(encryption = "AES-128-CBC").validate(currentSchemaVersion = 5),
        )
        assertEquals(
            "Backup key derivation is missing.",
            encryptedManifest.copy(kdfIterations = null).validate(currentSchemaVersion = 5),
        )
        assertEquals(
            "Backup key salt is malformed.",
            encryptedManifest.copy(kdfSaltBase64 = null).validate(currentSchemaVersion = 5),
        )
    }

    @Test
    fun rejectsMalformedKeyDerivationAndSalt() {
        listOf(
            BackupCrypto.MIN_ITERATIONS - 1,
            BackupCrypto.MAX_ITERATIONS + 1,
        ).forEach { iterations ->
            assertEquals(
                "Backup key derivation parameter is malformed.",
                encryptedManifest.copy(kdfIterations = iterations).validate(currentSchemaVersion = 5),
            )
        }
        assertEquals(
            "Backup key salt is malformed.",
            encryptedManifest.copy(kdfSaltBase64 = "not base64!!").validate(currentSchemaVersion = 5),
        )
        val shortSalt = Base64.getEncoder().encodeToString(ByteArray(BackupCrypto.SALT_BYTES - 1))
        assertEquals(
            "Backup key salt is malformed.",
            encryptedManifest.copy(kdfSaltBase64 = shortSalt).validate(currentSchemaVersion = 5),
        )
    }

    @Test
    fun encryptedManifestRequiresWellFormedAuthenticationCode() {
        assertEquals(
            "Encrypted backup is missing its manifest authentication code.",
            encryptedManifest.copy(hmacSha256 = null).validate(currentSchemaVersion = 5),
        )
        assertEquals(
            "Backup manifest authentication code is malformed.",
            encryptedManifest.copy(hmacSha256 = "g".repeat(64)).validate(currentSchemaVersion = 5),
        )
        assertEquals(
            "Backup manifest authentication code is malformed.",
            encryptedManifest.copy(hmacSha256 = "abcd").validate(currentSchemaVersion = 5),
        )
    }

    @Test
    fun hmacPayloadIsStableAndExcludesTheAuthenticationCode() {
        val upperChecksum = encryptedManifest.copy(
            checksumSha256 = encryptedManifest.checksumSha256.uppercase(),
            hmacSha256 = "a".repeat(64),
        )
        val otherHmac = encryptedManifest.copy(hmacSha256 = "b".repeat(64))

        assertEquals(upperChecksum.hmacPayload(), otherHmac.hmacPayload())
        assertTrue(upperChecksum.hmacPayload().startsWith("formatVersion=1\n"))
        assertTrue(upperChecksum.hmacPayload().contains("checksumSha256=${"c".repeat(64)}\n"))
        assertFalse(upperChecksum.hmacPayload().contains("hmacSha256"))

        val plaintextPayload = manifest.hmacPayload()
        assertTrue(plaintextPayload.contains("encryption=none\n"))
        assertTrue(plaintextPayload.contains("kdfIterations=0\n"))
        assertTrue(plaintextPayload.endsWith("kdfSaltBase64=none"))
    }
}
