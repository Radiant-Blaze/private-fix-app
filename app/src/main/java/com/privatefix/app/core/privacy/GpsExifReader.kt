package com.privatefix.app.core.privacy

import android.media.ExifInterface
import java.io.IOException
import java.io.InputStream

/** Read-only EXIF GPS result for one image. Coordinates stay in memory only. */
data class GpsInspection(
    val status: GpsExtractionStatus,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val detail: String? = null,
) {
    val hasGpsTags: Boolean
        get() = status == GpsExtractionStatus.COORDINATES ||
            status == GpsExtractionStatus.GPS_TAGS_ONLY

    /**
     * Only a fresh read that parsed the image and found no GPS tags proves absence.
     * An unreadable or unsupported file is not a removal.
     */
    val isConfirmedNoGps: Boolean
        get() = status == GpsExtractionStatus.NO_GPS
}

/**
 * Thin wrapper over the platform [ExifInterface]. It never writes and never logs a
 * coordinate. A null return from [inspectStream] means the provider failed, which is
 * different from a readable image without GPS tags.
 */
object GpsExifReader {

    fun inspectStream(input: InputStream): GpsInspection? = try {
        inspectExif(ExifInterface(input))
    } catch (_: IOException) {
        GpsInspection(GpsExtractionStatus.UNREADABLE, detail = "The image EXIF could not be parsed.")
    } catch (_: UnsupportedOperationException) {
        GpsInspection(GpsExtractionStatus.UNSUPPORTED_FORMAT, detail = "EXIF is not supported for this format.")
    } catch (_: Exception) {
        GpsInspection(GpsExtractionStatus.UNREADABLE, detail = "The image EXIF could not be parsed.")
    }

    fun inspectFile(exif: ExifInterface): GpsInspection = inspectExif(exif)

    private fun inspectExif(exif: ExifInterface): GpsInspection {
        val latitudeTag = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)
        val longitudeTag = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE)
        val latitudeRef = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF)
        val longitudeRef = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF)
        val hasAnyGpsTag = GPS_TAGS.any { tag -> exif.getAttribute(tag) != null }
        if (!hasAnyGpsTag) {
            return GpsInspection(GpsExtractionStatus.NO_GPS)
        }

        val parsed = GpsCoordinates.parse(latitudeTag, latitudeRef, longitudeTag, longitudeRef)
            ?: readPlatformLatLong(exif)
        return if (parsed == null) {
            GpsInspection(
                status = GpsExtractionStatus.GPS_TAGS_ONLY,
                detail = "GPS tags are present but a latitude/longitude pair could not be formed.",
            )
        } else {
            GpsInspection(
                status = GpsExtractionStatus.COORDINATES,
                latitude = parsed.first,
                longitude = parsed.second,
            )
        }
    }

    private fun readPlatformLatLong(exif: ExifInterface): Pair<Double, Double>? {
        val values = FloatArray(2)
        val parsed = runCatching { exif.getLatLong(values) }.getOrDefault(false)
        if (!parsed) return null
        val latitude = values[0].toDouble()
        val longitude = values[1].toDouble()
        if (latitude.isNaN() || longitude.isNaN()) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return latitude to longitude
    }

    /**
     * Every GPS IFD tag the platform reader exposes. Audit presence and strip removal use
     * this one list, and every strip result is confirmed by a fresh read with it.
     */
    val GPS_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_STATUS,
        ExifInterface.TAG_GPS_MEASURE_MODE,
        ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_SATELLITES,
        ExifInterface.TAG_GPS_DOP,
    )
}
