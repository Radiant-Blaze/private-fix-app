package com.privatefix.app.core.privacy

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Creates and verifies GPS-free copies using the platform EXIF writer.
 *
 * Guarantees:
 * - The original is never modified by [createStrippedCopy]; a separate output document
 *   is written only after the stripped temporary copy has been re-read.
 * - A success result requires a fresh read of the output document showing no GPS tags.
 * - Coordinates are never logged or persisted.
 */
class GpsStripEngine(private val context: Context) {

    suspend fun createStrippedCopy(
        source: Uri,
        sourceName: String,
        output: Uri,
        outputName: String,
    ): GpsStripResult = withContext(Dispatchers.IO) {
        if (!GpsStripSupport.canStrip(sourceName)) {
            return@withContext failure(
                source = source,
                name = sourceName,
                outcome = GpsStripOutcome.UNSUPPORTED_FORMAT,
            )
        }
        var temp: File? = null
        try {
            temp = File.createTempFile("gps-strip-", ".tmp", context.cacheDir)
            if (!copyUriToFile(source, temp)) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.PROVIDER_ERROR,
                    detail = "The source document could not be read.",
                )
            }
            currentCoroutineContext().ensureActive()

            val before = inspectFile(temp) ?: return@withContext failure(
                source = source,
                name = sourceName,
                outcome = GpsStripOutcome.UNREADABLE_SOURCE,
            )
            if (!before.hasGpsTags) {
                val outcome = when (before.status) {
                    GpsExtractionStatus.NO_GPS -> GpsStripOutcome.NO_GPS_TAGS
                    GpsExtractionStatus.UNSUPPORTED_FORMAT -> GpsStripOutcome.UNSUPPORTED_FORMAT
                    else -> GpsStripOutcome.UNREADABLE_SOURCE
                }
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = outcome,
                    detail = before.detail,
                )
            }

            val exif = try {
                ExifInterface(temp.absolutePath)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.UNREADABLE_SOURCE,
                )
            }
            val metadataBefore = snapshotNonGpsMetadata(exif)
            removeGpsTags(exif)
            try {
                exif.saveAttributes()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: UnsupportedOperationException) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.WRITE_FAILED,
                    detail = "The platform EXIF writer does not support this image format.",
                )
            } catch (_: Exception) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.WRITE_FAILED,
                )
            }
            currentCoroutineContext().ensureActive()

            val after = inspectFile(temp)
            if (after == null || !after.isConfirmedNoGps) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.VERIFICATION_FAILED,
                    gpsBefore = before.hasGpsTags,
                    gpsAfter = after?.hasGpsTags,
                    detail = "GPS absence could not be confirmed in the stripped temporary copy.",
                )
            }
            val metadataAfter = readNonGpsMetadata(temp)
            val preserved = if (metadataAfter == null) {
                0
            } else {
                metadataBefore.count { (tag, value) -> metadataAfter[tag] == value }
            }

            if (!copyFileToUri(temp, output)) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.OUTPUT_WRITE_FAILED,
                    output = output,
                    outputName = outputName,
                )
            }
            currentCoroutineContext().ensureActive()

            val writtenBytes = countBytes(output)
            if (writtenBytes == null || writtenBytes != temp.length()) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.VERIFICATION_FAILED,
                    output = output,
                    outputName = outputName,
                    gpsBefore = true,
                    detail = "The written copy does not match the verified stripped image size.",
                )
            }

            val outputCheck = inspectUri(output)
            if (outputCheck == null || !outputCheck.isConfirmedNoGps) {
                return@withContext failure(
                    source = source,
                    name = sourceName,
                    outcome = GpsStripOutcome.VERIFICATION_FAILED,
                    output = output,
                    outputName = outputName,
                    gpsBefore = true,
                    gpsAfter = outputCheck?.hasGpsTags,
                    detail = if (outputCheck == null) {
                        "The written copy could not be re-opened for verification."
                    } else if (outputCheck.hasGpsTags) {
                        "The written copy still contains GPS tags."
                    } else {
                        "The written copy could not be parsed to confirm GPS absence."
                    },
                )
            }
            GpsStripResult(
                sourceUri = source.toString(),
                sourceName = sourceName,
                outputUri = output.toString(),
                outputName = outputName,
                outcome = GpsStripOutcome.STRIPPED_VERIFIED,
                gpsBefore = true,
                gpsAfter = false,
                preservedMetadataCount = preserved,
                checkedMetadataCount = metadataBefore.size,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure(
                source = source,
                name = sourceName,
                outcome = GpsStripOutcome.PROVIDER_ERROR,
                detail = "The document operation failed unexpectedly.",
            )
        } finally {
            runCatching { temp?.delete() }
        }
    }

    /**
     * Copies a previously verified GPS-free document back into the source document.
     * The source is re-read afterwards; a failure is reported without claiming success.
     * The verified copy is kept either way.
     */
    suspend fun replaceSourceWithCopy(
        source: Uri,
        sourceName: String,
        verifiedCopy: Uri,
    ): GpsSourceActionResult = withContext(Dispatchers.IO) {
        val copyCheck = inspectUri(verifiedCopy)
            ?: return@withContext GpsSourceActionResult(
                sourceUri = source.toString(),
                sourceName = sourceName,
                outcome = GpsSourceActionOutcome.OUTPUT_MISSING,
            )
        if (!copyCheck.isConfirmedNoGps) {
            return@withContext GpsSourceActionResult(
                sourceUri = source.toString(),
                sourceName = sourceName,
                outcome = GpsSourceActionOutcome.NO_VERIFIED_OUTPUT,
                detail = if (copyCheck.hasGpsTags) {
                    "The selected copy still contains GPS tags."
                } else {
                    "The selected copy could not be parsed to confirm GPS absence."
                },
            )
        }
        try {
            val written = copyUriToUri(verifiedCopy, source)
            if (!written) {
                return@withContext GpsSourceActionResult(
                    sourceUri = source.toString(),
                    sourceName = sourceName,
                    outcome = GpsSourceActionOutcome.WRITE_FAILED,
                )
            }
            currentCoroutineContext().ensureActive()
            val recheck = inspectUri(source)
            if (recheck != null && recheck.isConfirmedNoGps) {
                GpsSourceActionResult(
                    sourceUri = source.toString(),
                    sourceName = sourceName,
                    outcome = GpsSourceActionOutcome.REPLACED_VERIFIED,
                    verified = true,
                )
            } else {
                GpsSourceActionResult(
                    sourceUri = source.toString(),
                    sourceName = sourceName,
                    outcome = GpsSourceActionOutcome.VERIFICATION_FAILED,
                    detail = recheck?.detail,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            GpsSourceActionResult(
                sourceUri = source.toString(),
                sourceName = sourceName,
                outcome = GpsSourceActionOutcome.PROVIDER_ERROR,
            )
        }
    }

    /** Reads a document's GPS tags; null means the document could not be opened. */
    fun inspectUri(uri: Uri): GpsInspection? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            GpsExifReader.inspectStream(input)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /** Deletes only the exact SAF document URI supplied by the caller. */
    fun deleteDocument(uri: Uri): Boolean = try {
        if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } else {
            context.contentResolver.delete(uri, null, null) > 0
        }
    } catch (_: Exception) {
        false
    }

    private fun inspectFile(file: File): GpsInspection? = try {
        GpsExifReader.inspectFile(ExifInterface(file.absolutePath))
    } catch (_: Exception) {
        null
    }

    private fun readNonGpsMetadata(file: File): Map<String, String>? = try {
        snapshotNonGpsMetadata(ExifInterface(file.absolutePath))
    } catch (_: Exception) {
        null
    }

    private fun snapshotNonGpsMetadata(exif: ExifInterface): Map<String, String> = buildMap {
        NON_GPS_METADATA_TAGS.forEach { tag ->
            exif.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { value -> put(tag, value) }
        }
    }

    private fun removeGpsTags(exif: ExifInterface) {
        GpsExifReader.GPS_TAGS.forEach { tag ->
            runCatching { exif.setAttribute(tag, null) }
        }
    }

    private suspend fun copyUriToFile(uri: Uri, target: File): Boolean {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return false
            input.use { source ->
                FileOutputStream(target).use { sink -> copyBounded(source, sink) }
            }
            target.length() > 0
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun copyFileToUri(file: File, uri: Uri): Boolean {
        return try {
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: return false
            output.use { sink -> FileInputStream(file).use { source -> copyBounded(source, sink) } }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun copyUriToUri(from: Uri, to: Uri): Boolean {
        return try {
            val input = context.contentResolver.openInputStream(from) ?: return false
            val output = context.contentResolver.openOutputStream(to, "wt") ?: return false
            input.use { source -> output.use { sink -> copyBounded(source, sink) } }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun countBytes(uri: Uri): Long? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) throw IllegalStateException("Image too large.")
                }
                total
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun copyBounded(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_IMAGE_BYTES) {
                throw IllegalStateException("The image exceeds the supported size limit.")
            }
            output.write(buffer, 0, read)
        }
    }

    private fun failure(
        source: Uri,
        name: String,
        outcome: GpsStripOutcome,
        output: Uri? = null,
        outputName: String? = null,
        gpsBefore: Boolean? = null,
        gpsAfter: Boolean? = null,
        detail: String? = null,
    ) = GpsStripResult(
        sourceUri = source.toString(),
        sourceName = name,
        outputUri = output?.toString(),
        outputName = outputName,
        outcome = outcome,
        gpsBefore = gpsBefore,
        gpsAfter = gpsAfter,
        detail = detail,
    )

    private companion object {
        const val MAX_IMAGE_BYTES = 64L * 1024L * 1024L

        val NON_GPS_METADATA_TAGS = listOf(
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.TAG_IMAGE_DESCRIPTION,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_WHITE_BALANCE,
        )
    }
}
