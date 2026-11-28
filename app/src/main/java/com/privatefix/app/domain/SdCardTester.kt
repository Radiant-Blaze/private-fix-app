package com.privatefix.app.domain

import android.content.Context
import android.os.StatFs
import android.os.storage.StorageManager
import com.privatefix.app.data.models.SdCardTestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Read/write sample inside this app's own external-files directory on a removable
 * volume. It never writes to the user's shared files and never tests the whole card.
 */
class SdCardTester(private val context: Context) {

    suspend fun test(): List<SdCardTestResult> = withContext(Dispatchers.IO) {
        val appDirs = runCatching {
            context.getExternalFilesDirs(null).filterNotNull()
        }.getOrDefault(emptyList())

        if (appDirs.size <= 1) return@withContext emptyList()

        appDirs.drop(1).mapNotNull { dir ->
            runCatching { testVolume(dir) }.getOrNull()
        }
    }

    private fun testVolume(appDir: File): SdCardTestResult {
        val root = File(appDir.absolutePath.substringBefore("/Android/"))
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val uuid = appDir.absolutePath.split('/').getOrNull(2)
        val volume = storageManager?.storageVolumes?.firstOrNull { it.uuid == uuid }
        val label = runCatching {
            volume?.getDescription(context)?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "Removable storage"

        val (totalBytes, availableBytes) = runCatching {
            val stat = StatFs(root.absolutePath)
            stat.totalBytes to stat.availableBytes
        }.getOrDefault(0L to 0L)

        if (!appDir.exists() && !appDir.mkdirs()) {
            return SdCardTestResult(
                label = label,
                totalBytes = totalBytes,
                availableBytes = availableBytes,
                writeMegabytesPerSecond = null,
                readMegabytesPerSecond = null,
                verified = false,
                error = "App storage directory on the card is not writable.",
            )
        }

        val testFile = File(appDir, "phone_monitor_sd_test_${UUID.randomUUID()}.bin")
        val payload = ByteArray(TEST_BYTES) { index -> (index % 251).toByte() }

        val writeStart = System.nanoTime()
        val written = runCatching {
            FileOutputStream(testFile).use { stream ->
                stream.write(payload)
                stream.flush()
                stream.fd.sync()
            }
            true
        }.getOrDefault(false)
        val writeNanos = System.nanoTime() - writeStart

        if (!written) {
            runCatching { testFile.delete() }
            return SdCardTestResult(
                label = label,
                totalBytes = totalBytes,
                availableBytes = availableBytes,
                writeMegabytesPerSecond = null,
                readMegabytesPerSecond = null,
                verified = false,
                error = "Write sample failed.",
            )
        }

        val readStart = System.nanoTime()
        val readPayload = runCatching {
            FileInputStream(testFile).use { stream -> stream.readBytes() }
        }.getOrNull()
        val readNanos = System.nanoTime() - readStart

        val verified = readPayload != null && readPayload.contentEquals(payload)
        runCatching { testFile.delete() }

        val writeMbps = (TEST_BYTES / 1_000_000.0) / (writeNanos / 1_000_000_000.0).coerceAtLeast(0.001)
        val readMbps = (TEST_BYTES / 1_000_000.0) / (readNanos / 1_000_000_000.0).coerceAtLeast(0.001)

        return SdCardTestResult(
            label = label,
            totalBytes = totalBytes,
            availableBytes = availableBytes,
            writeMegabytesPerSecond = writeMbps.takeIf { verified },
            readMegabytesPerSecond = readMbps.takeIf { verified },
            verified = verified,
            error = if (verified) null else "Read-back verification failed.",
        )
    }

    private companion object {
        const val TEST_BYTES = 256 * 1024
    }
}
