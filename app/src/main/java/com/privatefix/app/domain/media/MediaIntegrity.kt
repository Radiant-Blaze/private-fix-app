package com.privatefix.app.domain.media

import java.util.Locale

/** Media families the integrity check knows how to inspect. */
enum class MediaKind {
    IMAGE,
    VIDEO,
    OTHER,
}

/**
 * Result vocabulary for a media integrity check. The names are intentionally
 * cautious: only decoder/container evidence can produce CONFIRMED_CORRUPT, a
 * provider failure produces INACCESSIBLE, and bounded or cancelled work produces
 * INCOMPLETE rather than pretending the file was checked.
 */
enum class MediaIntegrityStatus(val label: String) {
    CONFIRMED_CORRUPT("Corrupt (confirmed)"),
    INACCESSIBLE("Inaccessible"),
    UNSUPPORTED("Unsupported"),
    VERIFIED("Readable"),
    INCOMPLETE("Not fully checked"),
}

/**
 * Evidence gathered for one item. Every signal is nullable because "not measured"
 * and "measured and failed" lead to different conclusions.
 */
data class MediaIntegrityEvidence(
    val kind: MediaKind,
    val sizeBytes: Long,
    val examined: Boolean = true,
    val unsupportedReason: String? = null,
    val readFailure: Boolean = false,
    val headerValid: Boolean? = null,
    val decodeSucceeded: Boolean? = null,
    val videoMetadataReadable: Boolean? = null,
)

data class MediaIntegrityResult(
    val itemId: String,
    val displayName: String?,
    val kind: MediaKind,
    val status: MediaIntegrityStatus,
    val detail: String,
    val sizeBytes: Long,
)

object MediaIntegrityClassifier {

    fun classify(
        itemId: String,
        displayName: String?,
        evidence: MediaIntegrityEvidence,
    ): MediaIntegrityResult = MediaIntegrityResult(
        itemId = itemId,
        displayName = displayName,
        kind = evidence.kind,
        status = statusOf(evidence),
        detail = detailOf(evidence),
        sizeBytes = evidence.sizeBytes,
    )

    fun statusOf(evidence: MediaIntegrityEvidence): MediaIntegrityStatus {
        if (!evidence.examined) return MediaIntegrityStatus.INCOMPLETE
        if (evidence.sizeBytes < 0L) return MediaIntegrityStatus.INCOMPLETE
        if (evidence.sizeBytes == 0L) return MediaIntegrityStatus.CONFIRMED_CORRUPT
        if (evidence.unsupportedReason != null) return MediaIntegrityStatus.UNSUPPORTED
        if (evidence.readFailure) return MediaIntegrityStatus.INACCESSIBLE
        return when (evidence.kind) {
            MediaKind.IMAGE -> when {
                evidence.headerValid == false -> MediaIntegrityStatus.CONFIRMED_CORRUPT
                evidence.decodeSucceeded == false -> MediaIntegrityStatus.CONFIRMED_CORRUPT
                evidence.headerValid == true && evidence.decodeSucceeded == true ->
                    MediaIntegrityStatus.VERIFIED
                else -> MediaIntegrityStatus.INCOMPLETE
            }
            MediaKind.VIDEO -> when (evidence.videoMetadataReadable) {
                false -> MediaIntegrityStatus.CONFIRMED_CORRUPT
                true -> MediaIntegrityStatus.VERIFIED
                null -> MediaIntegrityStatus.INCOMPLETE
            }
            MediaKind.OTHER -> MediaIntegrityStatus.UNSUPPORTED
        }
    }

    fun detailOf(evidence: MediaIntegrityEvidence): String {
        if (!evidence.examined) {
            return "Not examined within the current bounded check; no conclusion is claimed."
        }
        if (evidence.sizeBytes < 0L) {
            return "The file size is unknown, so a zero-byte conclusion cannot be claimed."
        }
        if (evidence.sizeBytes == 0L) {
            return "File reports 0 bytes; no media payload was found."
        }
        evidence.unsupportedReason?.let { return it }
        if (evidence.readFailure) {
            return "The provider refused or failed to open this item, so its content was not checked."
        }
        return when (evidence.kind) {
            MediaKind.IMAGE -> when {
                evidence.headerValid == false ->
                    "The image bounds could not be decoded; the header is invalid or truncated."
                evidence.decodeSucceeded == false ->
                    "Bounds were readable but a sampled decode failed; the image is invalid or truncated."
                evidence.headerValid == true && evidence.decodeSucceeded == true ->
                    "The image header decoded and a downscaled sample bitmap was produced."
                else -> "The image was only partially inspected; no conclusion is claimed."
            }
            MediaKind.VIDEO -> when (evidence.videoMetadataReadable) {
                false ->
                    "The video container was opened but required metadata (duration or frame size) " +
                        "was missing; the file is corrupt or its codec is unsupported."
                true -> "The video container metadata was readable."
                null -> "The video was only partially inspected; no conclusion is claimed."
            }
            MediaKind.OTHER -> "This file is not an image or video supported by the integrity check."
        }
    }
}

/** Pure kind/extension detection shared by the prober, walker, scanner and UI. */
object MediaKinds {

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "tif", "tiff",
    )

    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "m4v", "mkv", "webm", "3gp", "3g2", "mov", "avi", "ts", "mts", "m2ts",
        "mpg", "mpeg", "wmv", "flv", "ogv",
    )

    fun extensionOf(name: String?): String =
        name.orEmpty().substringAfterLast('.', "").lowercase(Locale.US)

    fun kindOf(name: String?, mimeType: String? = null): MediaKind {
        val mime = mimeType?.lowercase(Locale.US).orEmpty()
        if (mime.startsWith("image/")) return MediaKind.IMAGE
        if (mime.startsWith("video/")) return MediaKind.VIDEO
        val extension = extensionOf(name)
        return when (extension) {
            in IMAGE_EXTENSIONS -> MediaKind.IMAGE
            in VIDEO_EXTENSIONS -> MediaKind.VIDEO
            else -> MediaKind.OTHER
        }
    }

    fun isSupportedImage(name: String?): Boolean = kindOf(name) == MediaKind.IMAGE

    fun isMedia(name: String?): Boolean = kindOf(name) != MediaKind.OTHER

    /**
     * HEIF decoding is platform-dependent below API 28. The caller passes the
     * device API level so the classifier does not promise support it lacks.
     */
    fun isProbablyDecodableImage(name: String?, sdkInt: Int): Boolean {
        val extension = extensionOf(name)
        if (extension !in IMAGE_EXTENSIONS) return false
        if (extension in setOf("heic", "heif")) return sdkInt >= 28
        // TIFF decoder availability varies across OEMs; report UNSUPPORTED instead
        // of calling a valid TIFF "confirmed corrupt" when no decoder exists.
        if (extension in setOf("tif", "tiff")) return false
        return true
    }
}

/** Counts for one bounded integrity pass. */
data class MediaIntegritySummary(
    val examined: Int,
    val skipped: Int,
    val corrupt: Int,
    val inaccessible: Int,
    val unsupported: Int,
    val verified: Int,
    val incomplete: Int,
) {
    val withFindings: Boolean
        get() = corrupt + inaccessible + unsupported + incomplete > 0

    companion object {
        fun from(results: List<MediaIntegrityResult>, skipped: Int = 0): MediaIntegritySummary =
            MediaIntegritySummary(
                examined = results.size,
                skipped = skipped.coerceAtLeast(0),
                corrupt = results.count { it.status == MediaIntegrityStatus.CONFIRMED_CORRUPT },
                inaccessible = results.count { it.status == MediaIntegrityStatus.INACCESSIBLE },
                unsupported = results.count { it.status == MediaIntegrityStatus.UNSUPPORTED },
                verified = results.count { it.status == MediaIntegrityStatus.VERIFIED },
                incomplete = results.count { it.status == MediaIntegrityStatus.INCOMPLETE },
            )
    }
}
