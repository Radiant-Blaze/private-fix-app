package com.privatefix.app.core.media

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.privatefix.app.domain.media.MediaIntegrityClassifier
import com.privatefix.app.domain.media.MediaIntegrityEvidence
import com.privatefix.app.domain.media.MediaIntegrityResult
import com.privatefix.app.domain.media.MediaKind
import com.privatefix.app.domain.media.MediaKinds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Bounded, cancellable integrity probe for images and videos.
 *
 * Images use two passes: bounds decode for header validity, then a small sampled
 * decode. The bitmap is recycled immediately. Videos use MediaMetadataRetriever and
 * only claim VERIFIED when the container actually yielded metadata. A provider that
 * refuses access is INACCESSIBLE, never corrupt.
 */
class MediaIntegrityProber(private val context: Context) {

    data class Batch(
        val results: List<MediaIntegrityResult>,
        val skipped: Int,
    )

    private val resolver = context.contentResolver

    suspend fun examine(item: MediaPoolItem): MediaIntegrityResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val kind = MediaKinds.kindOf(item.displayName, mimeTypeOf(item.uriString))
        val evidence = when {
            item.sizeBytes <= 0L -> MediaIntegrityEvidence(kind = kind, sizeBytes = item.sizeBytes)
            kind == MediaKind.IMAGE -> probeImage(item)
            kind == MediaKind.VIDEO -> probeVideo(item)
            else -> MediaIntegrityEvidence(
                kind = MediaKind.OTHER,
                sizeBytes = item.sizeBytes,
                unsupportedReason = "This file is not an image or video the integrity check inspects.",
            )
        }
        MediaIntegrityClassifier.classify(
            itemId = item.uriString,
            displayName = item.displayName,
            evidence = evidence,
        )
    }

    /**
     * Examines at most [limit] items. Items beyond the bound and any cancellation
     * are reported as partial work, never as verified files.
     */
    suspend fun examineBatch(
        items: List<MediaPoolItem>,
        limit: Int = DEFAULT_LIMIT,
        onProgress: suspend (done: Int, total: Int, result: MediaIntegrityResult) -> Unit =
            { _, _, _ -> },
    ): Batch = withContext(Dispatchers.IO) {
        val bounded = items.take(limit.coerceAtLeast(0))
        val results = mutableListOf<MediaIntegrityResult>()
        for ((index, item) in bounded.withIndex()) {
            currentCoroutineContext().ensureActive()
            val result = try {
                examine(item)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                MediaIntegrityClassifier.classify(
                    itemId = item.uriString,
                    displayName = item.displayName,
                    evidence = MediaIntegrityEvidence(
                        kind = MediaKinds.kindOf(item.displayName),
                        sizeBytes = item.sizeBytes,
                        examined = false,
                    ),
                )
            }
            results += result
            onProgress(index + 1, bounded.size, result)
        }
        currentCoroutineContext().ensureActive()
        Batch(results = results.toList(), skipped = (items.size - bounded.size).coerceAtLeast(0))
    }

    private fun probeImage(item: MediaPoolItem): MediaIntegrityEvidence {
        if (!MediaKinds.isProbablyDecodableImage(item.displayName, Build.VERSION.SDK_INT)) {
            return MediaIntegrityEvidence(
                kind = MediaKind.IMAGE,
                sizeBytes = item.sizeBytes,
                unsupportedReason = "This platform does not advertise decode support for the image format " +
                    "\"${MediaKinds.extensionOf(item.displayName)}\".",
            )
        }
        val uri = Uri.parse(item.uriString)
        val readable = runCatching {
            resolver.openInputStream(uri)?.use { true } ?: false
        }.getOrElse { failure ->
            if (failure is SecurityException) return readFailure(item, MediaKind.IMAGE)
            if (failure is FileNotFoundException || failure is IOException) {
                return readFailure(item, MediaKind.IMAGE)
            }
            return readFailure(item, MediaKind.IMAGE)
        }
        if (!readable) return readFailure(item, MediaKind.IMAGE)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsDecoded = try {
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            return readFailure(item, MediaKind.IMAGE)
        } catch (_: OutOfMemoryError) {
            return MediaIntegrityEvidence(
                kind = MediaKind.IMAGE,
                sizeBytes = item.sizeBytes,
                examined = false,
            )
        } catch (_: Exception) {
            true
        }
        if (!boundsDecoded || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return MediaIntegrityEvidence(
                kind = MediaKind.IMAGE,
                sizeBytes = item.sizeBytes,
                headerValid = false,
            )
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
        }
        val bitmap = try {
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            return readFailure(item, MediaKind.IMAGE)
        } catch (_: OutOfMemoryError) {
            return MediaIntegrityEvidence(
                kind = MediaKind.IMAGE,
                sizeBytes = item.sizeBytes,
                headerValid = true,
                examined = false,
            )
        } catch (_: Exception) {
            null
        }
        return try {
            MediaIntegrityEvidence(
                kind = MediaKind.IMAGE,
                sizeBytes = item.sizeBytes,
                headerValid = true,
                decodeSucceeded = bitmap != null,
            )
        } finally {
            bitmap?.recycle()
        }
    }

    private fun probeVideo(item: MediaPoolItem): MediaIntegrityEvidence {
        val uri = Uri.parse(item.uriString)
        val descriptor = try {
            resolver.openAssetFileDescriptor(uri, "r")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            return readFailure(item, MediaKind.VIDEO)
        } catch (_: FileNotFoundException) {
            return readFailure(item, MediaKind.VIDEO)
        } catch (_: IOException) {
            return readFailure(item, MediaKind.VIDEO)
        } catch (_: Exception) {
            return readFailure(item, MediaKind.VIDEO)
        } ?: return readFailure(item, MediaKind.VIDEO)

        val retriever = MediaMetadataRetriever()
        return try {
            if (descriptor.declaredLength >= 0L) {
                retriever.setDataSource(
                    descriptor.fileDescriptor,
                    descriptor.startOffset,
                    descriptor.declaredLength,
                )
            } else {
                // Unknown-length descriptors have no safe offset contract; the
                // content-URI overload lets the provider resolve its own stream.
                retriever.setDataSource(context, uri)
            }
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val metadataReadable =
                duration?.toLongOrNull()?.let { it > 0L } == true ||
                    (width != null && width > 0) ||
                    (height != null && height > 0) ||
                    !mime.isNullOrBlank() ||
                    hasVideo.equals("yes", ignoreCase = true)
            MediaIntegrityEvidence(
                kind = MediaKind.VIDEO,
                sizeBytes = item.sizeBytes,
                videoMetadataReadable = metadataReadable,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            readFailure(item, MediaKind.VIDEO)
        } catch (_: IllegalArgumentException) {
            MediaIntegrityEvidence(
                kind = MediaKind.VIDEO,
                sizeBytes = item.sizeBytes,
                videoMetadataReadable = false,
            )
        } catch (_: IOException) {
            MediaIntegrityEvidence(
                kind = MediaKind.VIDEO,
                sizeBytes = item.sizeBytes,
                videoMetadataReadable = false,
            )
        } catch (_: RuntimeException) {
            MediaIntegrityEvidence(
                kind = MediaKind.VIDEO,
                sizeBytes = item.sizeBytes,
                videoMetadataReadable = false,
            )
        } finally {
            runCatching { retriever.release() }
            runCatching { descriptor.close() }
        }
    }

    private fun readFailure(item: MediaPoolItem, kind: MediaKind) = MediaIntegrityEvidence(
        kind = kind,
        sizeBytes = item.sizeBytes,
        readFailure = true,
    )

    private fun mimeTypeOf(uriString: String): String? = runCatching {
        resolver.getType(Uri.parse(uriString))
    }.getOrNull()

    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        var largest = maxOf(width, height)
        while (largest / 2 >= MAX_DECODE_EDGE) {
            largest /= 2
            sample *= 2
        }
        return sample
    }

    companion object {
        const val DEFAULT_LIMIT = 200
        private const val MAX_DECODE_EDGE = 512
    }
}
