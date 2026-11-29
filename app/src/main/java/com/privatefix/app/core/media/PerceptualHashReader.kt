package com.privatefix.app.core.media

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import com.privatefix.app.domain.media.MediaKinds
import com.privatefix.app.domain.media.PerceptualHash
import com.privatefix.app.domain.media.dHashFromArgb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Reads one image at a time, downsamples it below [MAX_DECODE_EDGE] and releases the
 * bitmap immediately after extracting pixels. Nothing decoded survives the call, so
 * a long review can never retain the library in memory.
 */
class PerceptualHashReader(private val context: Context) {

    suspend fun hash(item: MediaPoolItem): PerceptualHash? = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        if (item.sizeBytes <= 0L) return@withContext null
        if (!MediaKinds.isProbablyDecodableImage(item.displayName, Build.VERSION.SDK_INT)) {
            return@withContext null
        }
        val uri = runCatching { android.net.Uri.parse(item.uriString) }.getOrNull()
            ?: return@withContext null
        val resolver = context.contentResolver

        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsOpened = resolver.openInputStream(uri)
                ?: return@withContext null
            boundsOpened.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            currentCoroutineContext().ensureActive()
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
            }
            val bitmap = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: return@withContext null

            try {
                currentCoroutineContext().ensureActive()
                val width = bitmap.width
                val height = bitmap.height
                if (width <= 0 || height <= 0) return@withContext null
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                dHashFromArgb(pixels, width, height)
            } finally {
                bitmap.recycle()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            Log.w(TAG, "Skipping perceptual hash: bitmap decode ran out of memory.")
            null
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        var largest = maxOf(width, height)
        while (largest / 2 >= MAX_DECODE_EDGE) {
            largest /= 2
            sample *= 2
        }
        return sample
    }

    private companion object {
        const val TAG = "PerceptualHashReader"
        const val MAX_DECODE_EDGE = 64
    }
}
