package com.privatefix.app.core.utils

import android.media.ExifInterface
import java.io.InputStream

/**
 * Reads only the EXIF GPS tags needed for the storage privacy review. Returns null when
 * the stream is not a readable image, so callers can distinguish "unreadable" from
 * "readable, no GPS" without guessing.
 */
object ExifGpsInspector {

    fun hasGpsCoordinates(input: InputStream): Boolean? = try {
        val stream = input.buffered()
        stream.mark(16)
        val header = ByteArray(12)
        val read = stream.read(header)
        stream.reset()
        if (!looksLikeImage(header, read)) {
            null
        } else {
            val exif = ExifInterface(stream)
            val latitude = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)
            val longitude = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE)
            latitude != null && longitude != null
        }
    } catch (_: Exception) {
        null
    }

    private fun looksLikeImage(header: ByteArray, read: Int): Boolean {
        if (read >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) return true
        if (read >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte()
        ) return true
        if (read >= 12 &&
            header.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) &&
            header.copyOfRange(8, 12).contentEquals("WEBP".toByteArray(Charsets.US_ASCII))
        ) return true
        if (read >= 12 &&
            header.copyOfRange(4, 8).contentEquals("ftyp".toByteArray(Charsets.US_ASCII))
        ) return true
        return false
    }
}
