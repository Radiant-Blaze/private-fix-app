package com.privatefix.app.features.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Copy-only archive writer for a user-picked SAF destination tree.
 *
 * Every batch item is copied, hashed while copying, and re-read from the
 * destination before it can be marked VERIFIED. A partial destination document is
 * deleted on failure or cancellation. Nothing here moves or renames a provider
 * document, and nothing deletes a source automatically.
 */
class StorageArchiveManager(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val journalStore = StorageArchiveJournal(appContext)

    data class ArchiveOutcome(
        val plan: StorageArchivePlanner.ArchivePlan,
        val items: List<StorageArchivePlanner.PlannedArchive>,
        val verified: Int,
        val failed: Int,
        val error: String? = null,
    )

    data class SourceDeleteOutcome(
        val item: StorageArchivePlanner.PlannedArchive,
        val error: String? = null,
    )

    suspend fun archive(
        sources: List<StorageArchivePlanner.ArchiveSource>,
        destinationTreeUri: Uri,
        onItem: suspend (StorageArchivePlanner.PlannedArchive) -> Unit = {},
    ): ArchiveOutcome = withContext(Dispatchers.IO) {
        if (!runCatching { DocumentsContract.isTreeUri(destinationTreeUri) }.getOrDefault(false)) {
            return@withContext ArchiveOutcome(
                plan = StorageArchivePlanner.ArchivePlan(emptyList()),
                items = emptyList(),
                verified = 0,
                failed = 0,
                error = "The destination is not a SAF document tree. Pick the folder again.",
            )
        }
        val existingNames = try {
            listChildNames(destinationTreeUri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return@withContext ArchiveOutcome(
                plan = StorageArchivePlanner.ArchivePlan(emptyList()),
                items = emptyList(),
                verified = 0,
                failed = 0,
                error = "Could not list the destination folder: " +
                    (failure.message ?: "provider error") + ". No file was copied.",
            )
        }

        val plan = StorageArchivePlanner.plan(sources, existingNames)
        plan.items.forEach { planned -> onItem(planned) }

        val finished = mutableListOf<StorageArchivePlanner.PlannedArchive>()
        var verifiedCount = 0
        var failedCount = 0
        for (planned in plan.items) {
            currentCoroutineContext().ensureActive()
            val result = copyOne(planned, destinationTreeUri, onItem)
            finished += result
            if (result.state == StorageArchivePlanner.ArchiveState.VERIFIED) {
                verifiedCount++
            } else {
                failedCount++
            }
        }
        ArchiveOutcome(
            plan = plan.copy(items = finished),
            items = finished,
            verified = verifiedCount,
            failed = failedCount,
        )
    }

    /**
     * Deletes one source only after re-reading the destination and the source,
     * confirming both still match the archived byte count and SHA-256 digest. Any
     * doubt keeps the source.
     */
    suspend fun deleteVerifiedSource(
        item: StorageArchivePlanner.PlannedArchive,
    ): SourceDeleteOutcome = withContext(Dispatchers.IO) {
        if (!item.canDeleteSource()) {
            return@withContext SourceDeleteOutcome(
                item = item,
                error = "Source deletion is only available after a verified byte/digest match.",
            )
        }
        val destinationUri = item.destinationUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: return@withContext failDelete(item, "Destination URI is missing; source kept.")
        val destination = measure(destinationUri)
            ?: return@withContext failDelete(
                item,
                "The destination copy could not be re-read; source kept.",
            )
        val matches = StorageArchivePlanner.verificationMatches(
            sourceSizeBytes = item.source.sizeBytes,
            sourceDigest = item.sourceDigest,
            destinationBytes = destination.bytes,
            destinationDigest = destination.digest,
        )
        if (!matches) {
            return@withContext failDelete(
                item,
                "Destination re-verification failed (byte count or SHA-256 mismatch); source kept.",
            )
        }
        val currentSource = measureSource(item.source.uriString)
        val sourceUnchanged = currentSource != null &&
            StorageArchivePlanner.verificationMatches(
                sourceSizeBytes = item.source.sizeBytes,
                sourceDigest = item.sourceDigest,
                destinationBytes = currentSource.bytes,
                destinationDigest = currentSource.digest,
            )
        if (!sourceUnchanged) {
            return@withContext failDelete(
                item,
                "The source changed or could not be re-read since it was archived; source kept. " +
                    "Archive it again before deleting.",
            )
        }

        val deleted = try {
            deleteSource(item.source.uriString)
        } catch (failure: Exception) {
            return@withContext failDelete(
                item,
                "The source could not be deleted: ${failure.message ?: "provider error"}. " +
                    "The destination copy is kept.",
            )
        }
        if (!deleted) {
            return@withContext failDelete(
                item,
                "The source provider did not delete the file. Source kept; destination kept.",
            )
        }
        val updated = runCatching {
            StorageArchivePlanner.advance(item, StorageArchivePlanner.ArchiveState.SOURCE_DELETED)
        }.getOrElse { failure ->
            return@withContext SourceDeleteOutcome(item = item, error = failure.message)
        }
        journal(updated)
        SourceDeleteOutcome(item = updated)
    }

    private suspend fun copyOne(
        planned: StorageArchivePlanner.PlannedArchive,
        destinationTreeUri: Uri,
        onItem: suspend (StorageArchivePlanner.PlannedArchive) -> Unit,
    ): StorageArchivePlanner.PlannedArchive {
        var current = runCatching {
            StorageArchivePlanner.advance(planned, StorageArchivePlanner.ArchiveState.COPYING)
        }.getOrElse { return planned }
        onItem(current)

        var destinationUri: Uri? = null
        try {
            val treeDocument = DocumentsContract.buildDocumentUriUsingTree(
                destinationTreeUri,
                DocumentsContract.getTreeDocumentId(destinationTreeUri),
            )
            val sourceUri = Uri.parse(planned.source.uriString)
            val mimeType = runCatching { resolver.getType(sourceUri) }.getOrNull()
                ?: mimeTypeForName(planned.destinationName)
            val created = DocumentsContract.createDocument(
                resolver,
                treeDocument,
                mimeType,
                planned.destinationName,
            ) ?: throw IOException("The destination provider did not create a document.")
            destinationUri = created
            current = StorageArchivePlanner.advance(
                current,
                StorageArchivePlanner.ArchiveState.COPYING,
                destinationUri = created.toString(),
            )
            onItem(current)

            var copiedBytes = 0L
            val sourceDigest: String
            val digest = MessageDigest.getInstance("SHA-256")
            openSource(sourceUri).use { input ->
                val output = resolver.openOutputStream(created, "w")
                    ?: throw IOException("The destination provider did not open the new document for writing.")
                output.use { destination ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var zeroReads = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) {
                            zeroReads++
                            if (zeroReads >= MAX_ZERO_READS) {
                                throw IOException("The source stream stalled; the copy is not verified.")
                            }
                            continue
                        }
                        zeroReads = 0
                        digest.update(buffer, 0, read)
                        destination.write(buffer, 0, read)
                        copiedBytes += read
                    }
                    destination.flush()
                }
            }
            if (copiedBytes != planned.source.sizeBytes) {
                throw IOException(
                    "Source size changed while copying: expected ${planned.source.sizeBytes} bytes " +
                        "but read $copiedBytes. The copy is not verified.",
                )
            }
            sourceDigest = digest.digest().joinToString("") { "%02x".format(it) }
            current = StorageArchivePlanner.advance(
                current,
                StorageArchivePlanner.ArchiveState.COPIED,
                destinationUri = created.toString(),
                bytesWritten = copiedBytes,
                sourceDigest = sourceDigest,
            )
            onItem(current)

            currentCoroutineContext().ensureActive()
            val measured = measure(created)
            val matches = measured != null && StorageArchivePlanner.verificationMatches(
                sourceSizeBytes = planned.source.sizeBytes,
                sourceDigest = sourceDigest,
                destinationBytes = measured.bytes,
                destinationDigest = measured.digest,
            )
            if (!matches) {
                throw VerificationException(
                    "Destination verification failed: expected ${planned.source.sizeBytes} bytes " +
                        "with the source SHA-256; the copy did not match. The partial copy is removed " +
                    "when the provider allows it.",
                )
            }
            val verified = StorageArchivePlanner.advance(
                current,
                StorageArchivePlanner.ArchiveState.VERIFIED,
                verifiedBytes = measured!!.bytes,
                verifiedDigest = measured.digest,
                error = null,
            )
            journal(verified)
            onItem(verified)
            return verified
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                var next = runCatching {
                    StorageArchivePlanner.advance(
                        current,
                        StorageArchivePlanner.ArchiveState.CANCELLED,
                        error = "Cancelled before verification completed.",
                    )
                }.getOrDefault(current)
                val partialDestination = destinationUri
                if (partialDestination != null) {
                    if (rollback(partialDestination)) {
                        next = runCatching {
                            StorageArchivePlanner.advance(next, StorageArchivePlanner.ArchiveState.ROLLED_BACK)
                        }.getOrDefault(next)
                    } else {
                        next = next.copy(
                            error = (next.error ?: "Cancelled before verification completed.") +
                                " A partial destination copy may remain.",
                        )
                    }
                }
                journal(next)
                onItem(next)
            }
            throw cancelled
        } catch (failure: Exception) {
            var next = runCatching {
                StorageArchivePlanner.advance(
                    current,
                    StorageArchivePlanner.ArchiveState.FAILED,
                    error = failure.message ?: "Archive copy failed.",
                )
            }.getOrDefault(current)
            val partialDestination = destinationUri
            if (partialDestination != null) {
                if (rollback(partialDestination)) {
                    next = runCatching {
                        StorageArchivePlanner.advance(next, StorageArchivePlanner.ArchiveState.ROLLED_BACK)
                    }.getOrDefault(next)
                } else {
                    next = next.copy(
                        error = (next.error ?: "Archive copy failed.") +
                            " A partial destination copy may remain.",
                    )
                }
            }
            journal(next)
            onItem(next)
            return next
        }
    }

    private suspend fun journal(item: StorageArchivePlanner.PlannedArchive) {
        try {
            journalStore.record(StorageArchivePlanner.ArchiveJournalEntry.from(item))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The journal is an audit trail; a write failure must not turn a
            // verified copy into a destructive action.
        }
    }

    private fun listChildNames(treeUri: Uri): Set<String> {
        val childUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val names = linkedSetOf<String>()
        resolver.query(
            childUri,
            arrayOf(Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            val index = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
            if (index < 0) return@use
            while (cursor.moveToNext() && names.size < MAX_DESTINATION_ENTRIES) {
                cursor.getString(index)?.let(names::add)
            }
        }
        return names
    }

    private fun openSource(uri: Uri): InputStream {
        val uriString = uri.toString()
        if (uriString.startsWith("/")) {
            return FileInputStream(File(uriString))
        }
        return resolver.openInputStream(uri)
            ?: throw IOException("The source provider did not open the file for reading.")
    }

    private suspend fun measure(uri: Uri): Measurement? =
        measureStream { resolver.openInputStream(uri) }

    private suspend fun measureSource(uriString: String): Measurement? =
        measureStream { openSource(Uri.parse(uriString)) }

    private suspend fun measureStream(open: () -> InputStream?): Measurement? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var bytes = 0L
            val stream = open() ?: return null
            stream.use { input ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                var zeroReads = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) {
                        zeroReads++
                        if (zeroReads >= MAX_ZERO_READS) {
                            throw IOException("The stream stalled while verifying.")
                        }
                        continue
                    }
                    zeroReads = 0
                    digest.update(buffer, 0, read)
                    bytes += read
                }
            }
            Measurement(bytes = bytes, digest = digest.digest().joinToString("") { "%02x".format(it) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun rollback(uri: Uri): Boolean = runCatching {
        DocumentsContract.deleteDocument(resolver, uri)
    }.getOrDefault(false)

    private fun deleteSource(sourceUri: String): Boolean {
        if (sourceUri.startsWith("/")) {
            val file = File(sourceUri)
            if (!file.isFile) return false
            return file.delete()
        }
        val uri = Uri.parse(sourceUri)
        return when {
            uri.scheme != ContentResolver.SCHEME_CONTENT -> false
            uri.authority == "com.android.externalstorage.documents" ->
                DocumentsContract.deleteDocument(resolver, uri)
            uri.authority == "media" ->
                throw UnsupportedOperationException(
                    "MediaStore sources need Android's own delete/trash consent dialog; " +
                        "this archive path cannot delete them silently.",
                )
            else -> throw UnsupportedOperationException(
                "This provider does not support document deletion from the app; source kept.",
            )
        }
    }

    private suspend fun failDelete(
        item: StorageArchivePlanner.PlannedArchive,
        message: String,
    ): SourceDeleteOutcome {
        val failed = runCatching {
            StorageArchivePlanner.advance(
                item,
                StorageArchivePlanner.ArchiveState.SOURCE_DELETE_FAILED,
                error = message,
            )
        }.getOrDefault(item.copy(state = StorageArchivePlanner.ArchiveState.SOURCE_DELETE_FAILED, error = message))
        try {
            journalStore.record(StorageArchivePlanner.ArchiveJournalEntry.from(failed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the source when journaling fails; the error is still returned.
        }
        return SourceDeleteOutcome(item = failed, error = message)
    }

    private data class Measurement(val bytes: Long, val digest: String)

    private class VerificationException(message: String) : IOException(message)

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val MAX_ZERO_READS = 64
        const val MAX_DESTINATION_ENTRIES = 5_000

        fun mimeTypeForName(name: String): String {
            val extension = name.substringAfterLast('.', "").lowercase()
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?.let { return it }
            return when (extension) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "heic", "heif" -> "image/heic"
                "tif", "tiff" -> "image/tiff"
                "mp4", "m4v" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "3gp" -> "video/3gpp"
                "mov" -> "video/quicktime"
                else -> "application/octet-stream"
            }
        }
    }
}
