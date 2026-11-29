package com.privatefix.app.core.privacy

/**
 * Outcome of reading EXIF GPS tags from one image. "GPS tags without coordinates"
 * means the file carries GPS metadata that the platform could not convert into a
 * latitude/longitude pair; it is still reported so it can be reviewed.
 */
enum class GpsExtractionStatus(val label: String) {
    PENDING("Not inspected"),
    COORDINATES("GPS coordinates"),
    GPS_TAGS_ONLY("GPS tags without coordinates"),
    NO_GPS("No GPS tags"),
    UNREADABLE("Unreadable EXIF"),
    UNSUPPORTED_FORMAT("Unsupported format"),
    PROVIDER_ERROR("Provider error"),
    CANCELLED("Cancelled"),
}

data class GpsAuditItem(
    val uriString: String,
    val name: String,
    val sizeBytes: Long,
    val status: GpsExtractionStatus,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val detail: String? = null,
) {
    init {
        require(latitude == null || latitude in -90.0..90.0) { "Latitude out of range." }
        require(longitude == null || longitude in -180.0..180.0) { "Longitude out of range." }
    }

    val hasCoordinates: Boolean
        get() = status == GpsExtractionStatus.COORDINATES && latitude != null && longitude != null

    val hasGpsTags: Boolean
        get() = hasCoordinates || status == GpsExtractionStatus.GPS_TAGS_ONLY

    val locationText: String?
        get() {
            val lat = latitude ?: return null
            val lon = longitude ?: return null
            return formatCoordinates(lat, lon)
        }

    val statusText: String
        get() = when (status) {
            GpsExtractionStatus.CANCELLED -> "Inspection cancelled"
            else -> status.label
        }
}

/** Formats coordinates with a fixed precision; used only for the on-screen review. */
fun formatCoordinates(latitude: Double, longitude: Double): String =
    String.format(java.util.Locale.US, "%.6f, %.6f", latitude, longitude)

/**
 * Counts one audit pass. A partial or cancelled pass is explicit so a count is never
 * mistaken for a complete result.
 */
data class GpsAuditSummary(
    val scanned: Int,
    val readable: Int,
    val withCoordinates: Int,
    val gpsTagsOnly: Int,
    val noGps: Int,
    val unreadable: Int,
    val unsupported: Int,
    val providerErrors: Int,
    val pending: Int,
    val truncated: Boolean = false,
    val cancelled: Boolean = false,
) {
    init {
        require(scanned >= 0) { "Scanned count cannot be negative." }
        val classified = readable + unreadable + unsupported + providerErrors + pending
        require(classified <= scanned) { "Classified images cannot exceed scanned images." }
        require(withCoordinates + gpsTagsOnly <= readable) {
            "GPS-tagged images cannot exceed readable images."
        }
    }

    val gpsTagged: Int get() = withCoordinates + gpsTagsOnly

    val summary: String
        get() = buildString {
            append("Inspected $readable of $scanned image(s); ")
            append("$withCoordinates with coordinates")
            if (gpsTagsOnly > 0) append(", $gpsTagsOnly with GPS tags only")
            append(".")
            if (unreadable > 0) append(" $unreadable unreadable.")
            if (unsupported > 0) append(" $unsupported unsupported.")
            if (providerErrors > 0) append(" $providerErrors provider error(s).")
            if (pending > 0) append(" $pending not inspected.")
            if (truncated) append(" The scan stopped at the file limit.")
            if (cancelled) append(" The scan was cancelled before it finished.")
        }

    val error: String?
        get() = when {
            cancelled -> "Image scan was cancelled before every file was inspected."
            scanned == 0 -> "No image files were found in the selected folder."
            readable == 0 -> "None of the scanned images could be read for EXIF GPS tags."
            else -> null
        }

    companion object {
        fun of(
            items: List<GpsAuditItem>,
            truncated: Boolean = false,
            cancelled: Boolean = false,
        ): GpsAuditSummary = GpsAuditSummary(
            scanned = items.size,
            readable = items.count { it.status == GpsExtractionStatus.COORDINATES || it.status == GpsExtractionStatus.GPS_TAGS_ONLY || it.status == GpsExtractionStatus.NO_GPS },
            withCoordinates = items.count { it.status == GpsExtractionStatus.COORDINATES },
            gpsTagsOnly = items.count { it.status == GpsExtractionStatus.GPS_TAGS_ONLY },
            noGps = items.count { it.status == GpsExtractionStatus.NO_GPS },
            unreadable = items.count { it.status == GpsExtractionStatus.UNREADABLE },
            unsupported = items.count { it.status == GpsExtractionStatus.UNSUPPORTED_FORMAT },
            providerErrors = items.count { it.status == GpsExtractionStatus.PROVIDER_ERROR },
            pending = items.count { it.status == GpsExtractionStatus.PENDING || it.status == GpsExtractionStatus.CANCELLED },
            truncated = truncated,
            cancelled = cancelled,
        )
    }
}

/**
 * Converts EXIF GPS rational strings ("48/1,52/1,0/1") to decimal degrees. Kept pure
 * so it is testable without an image and so coordinates never need to leave the device.
 */
object GpsCoordinates {

    fun parse(
        latitude: String?,
        latitudeRef: String?,
        longitude: String?,
        longitudeRef: String?,
    ): Pair<Double, Double>? {
        val lat = parseDegrees(latitude, latitudeRef) ?: return null
        val lon = parseDegrees(longitude, longitudeRef) ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return lat to lon
    }

    fun parseDegrees(value: String?, ref: String?): Double? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > 3) return null
        val degrees = parseRational(parts[0]) ?: return null
        val minutes = parts.getOrNull(1)?.let { parseRational(it) ?: return null } ?: 0.0
        val seconds = parts.getOrNull(2)?.let { parseRational(it) ?: return null } ?: 0.0
        if (minutes !in 0.0..59.999_999 || seconds !in 0.0..59.999_999) return null
        val magnitude = degrees + minutes / 60.0 + seconds / 3600.0
        return when (ref?.trim()?.uppercase()) {
            "S", "W" -> -magnitude
            else -> magnitude
        }
    }

    private fun parseRational(token: String): Double? {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) return null
        if ('/' in cleaned) {
            val numerator = cleaned.substringBefore('/').trim().toDoubleOrNull() ?: return null
            val denominator = cleaned.substringAfter('/').trim().toDoubleOrNull() ?: return null
            if (denominator == 0.0) return null
            return numerator / denominator
        }
        return cleaned.toDoubleOrNull()
    }
}

/** Result of creating a GPS-free copy. Only [GpsStripOutcome.STRIPPED_VERIFIED] is a success claim. */
enum class GpsStripOutcome {
    STRIPPED_VERIFIED,
    NO_GPS_TAGS,
    UNSUPPORTED_FORMAT,
    UNREADABLE_SOURCE,
    OUTPUT_WRITE_FAILED,
    VERIFICATION_FAILED,
    WRITE_FAILED,
    PROVIDER_ERROR,
    CANCELLED,
}

data class GpsStripResult(
    val sourceUri: String,
    val sourceName: String,
    val outputUri: String? = null,
    val outputName: String? = null,
    val outcome: GpsStripOutcome,
    val gpsBefore: Boolean? = null,
    val gpsAfter: Boolean? = null,
    val preservedMetadataCount: Int = 0,
    val checkedMetadataCount: Int = 0,
    val detail: String? = null,
) {
    val verified: Boolean
        get() = outcome == GpsStripOutcome.STRIPPED_VERIFIED && gpsAfter == false

    val message: String
        get() = when (outcome) {
            GpsStripOutcome.STRIPPED_VERIFIED ->
                "The copy was written and re-read: verified GPS tags are absent. Preserved " +
                    "$preservedMetadataCount of $checkedMetadataCount unrelated metadata field(s)."
            GpsStripOutcome.NO_GPS_TAGS ->
                "The source has no GPS tags; no copy was needed."
            GpsStripOutcome.UNSUPPORTED_FORMAT ->
                "This image format is not supported for GPS stripping."
            GpsStripOutcome.UNREADABLE_SOURCE ->
                "The source image could not be read; nothing was changed."
            GpsStripOutcome.OUTPUT_WRITE_FAILED ->
                "The GPS-free copy could not be written. Nothing was changed."
            GpsStripOutcome.VERIFICATION_FAILED ->
                "The copy was written but verification did not prove GPS absence; it is " +
                    "not offered as a verified copy."
            GpsStripOutcome.WRITE_FAILED ->
                "Android could not write the change. The source may be partially modified; " +
                    "the verified copy was kept."
            GpsStripOutcome.PROVIDER_ERROR ->
                "The document provider returned an error. No success is claimed."
            GpsStripOutcome.CANCELLED -> "The operation was cancelled."
        }
}

enum class GpsSourceActionOutcome {
    REPLACED_VERIFIED,
    SOURCE_DELETED,
    NO_VERIFIED_OUTPUT,
    OUTPUT_MISSING,
    WRITE_FAILED,
    VERIFICATION_FAILED,
    PROVIDER_ERROR,
    REFUSED,
    CANCELLED,
    ;

    val message: String
        get() = when (this) {
            REPLACED_VERIFIED ->
                "The original was replaced and then re-read; GPS tags are absent."
            SOURCE_DELETED ->
                "The original was deleted after the verified GPS-free copy was confirmed."
            NO_VERIFIED_OUTPUT ->
                "A verified GPS-free copy is required first. Nothing was changed."
            OUTPUT_MISSING ->
                "The verified copy is no longer accessible. Nothing was changed."
            WRITE_FAILED ->
                "Android could not write the change. The original may be partially modified; " +
                    "the verified copy was kept."
            VERIFICATION_FAILED ->
                "Verification failed, so no success is claimed. The verified copy was kept."
            PROVIDER_ERROR ->
                "The document provider returned an error. No success is claimed."
            REFUSED ->
                "This action is not allowed for the current journal state."
            CANCELLED -> "The operation was cancelled."
        }
}

data class GpsSourceActionResult(
    val sourceUri: String,
    val sourceName: String,
    val outcome: GpsSourceActionOutcome,
    val verified: Boolean = false,
    val detail: String? = null,
) {
    val message: String
        get() = outcome.message
}

/** File-level rules for GPS stripping; pure and independent of the provider. */
object GpsStripSupport {

    /** Formats the platform EXIF writer can rewrite on supported API levels. */
    val STRIP_EXTENSIONS: Set<String> = setOf("jpg", "jpeg", "png", "webp")

    /** Formats worth reading for GPS audit even when rewriting is not supported. */
    val AUDIT_EXTENSIONS: Set<String> = STRIP_EXTENSIONS + setOf(
        "heic", "heif", "tif", "tiff", "avif", "dng",
    )

    private const val MAX_NAME_LENGTH = 120

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun isAuditableImage(name: String): Boolean = extensionOf(name) in AUDIT_EXTENSIONS

    fun canStrip(name: String): Boolean = extensionOf(name) in STRIP_EXTENSIONS

    fun mimeType(name: String): String = when (extensionOf(name)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "tif", "tiff" -> "image/tiff"
        "avif" -> "image/avif"
        "dng" -> "image/x-adobe-dng"
        else -> "application/octet-stream"
    }

    /**
     * Sibling name for the stripped copy. Existing names are compared case-insensitively
     * so a provider that ignores case cannot silently overwrite a file.
     */
    fun outputName(originalName: String, existingNames: Set<String>): String {
        val safe = originalName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .ifBlank { "image.jpg" }
            .take(MAX_NAME_LENGTH)
        val extension = extensionOf(safe).takeIf { it.isNotEmpty() }
        val base = if (extension == null) safe else safe.dropLast(extension.length + 1)
        val suffixBase = (base.ifBlank { "image" } + "_gpsfree").take(MAX_NAME_LENGTH)
        val existing = existingNames.map { it.lowercase() }.toSet()
        var candidate = if (extension == null) suffixBase else "$suffixBase.$extension"
        var index = 2
        while (candidate.lowercase() in existing) {
            candidate = if (extension == null) "$suffixBase-$index" else "$suffixBase-$index.$extension"
            index++
        }
        return candidate
    }
}
