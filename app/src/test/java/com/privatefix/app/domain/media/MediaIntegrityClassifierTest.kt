package com.privatefix.app.domain.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaIntegrityClassifierTest {

    private fun imageEvidence(
        sizeBytes: Long = 1024,
        headerValid: Boolean? = true,
        decodeSucceeded: Boolean? = true,
        readFailure: Boolean = false,
        unsupportedReason: String? = null,
        examined: Boolean = true,
    ) = MediaIntegrityEvidence(
        kind = MediaKind.IMAGE,
        sizeBytes = sizeBytes,
        examined = examined,
        headerValid = headerValid,
        decodeSucceeded = decodeSucceeded,
        readFailure = readFailure,
        unsupportedReason = unsupportedReason,
    )

    private fun status(evidence: MediaIntegrityEvidence): MediaIntegrityStatus =
        MediaIntegrityClassifier.statusOf(evidence)

    @Test
    fun zeroByteFileIsConfirmedCorrupt() {
        assertEquals(
            MediaIntegrityStatus.CONFIRMED_CORRUPT,
            status(imageEvidence(sizeBytes = 0L)),
        )
        assertEquals(
            MediaIntegrityStatus.INCOMPLETE,
            status(imageEvidence(sizeBytes = -1L)),
        )
    }

    @Test
    fun invalidHeaderIsConfirmedCorrupt() {
        assertEquals(
            MediaIntegrityStatus.CONFIRMED_CORRUPT,
            status(imageEvidence(headerValid = false, decodeSucceeded = null)),
        )
    }

    @Test
    fun failedSampledDecodeIsConfirmedCorrupt() {
        assertEquals(
            MediaIntegrityStatus.CONFIRMED_CORRUPT,
            status(imageEvidence(headerValid = true, decodeSucceeded = false)),
        )
    }

    @Test
    fun unreadableProviderIsInaccessibleNotCorrupt() {
        assertEquals(
            MediaIntegrityStatus.INACCESSIBLE,
            status(imageEvidence(readFailure = true, headerValid = null, decodeSucceeded = null)),
        )
    }

    @Test
    fun unsupportedFormatIsReportedSeparately() {
        assertEquals(
            MediaIntegrityStatus.UNSUPPORTED,
            status(
                imageEvidence(
                    headerValid = null,
                    decodeSucceeded = null,
                    unsupportedReason = "No decoder for this format.",
                ),
            ),
        )
    }

    @Test
    fun unexaminedItemsAreIncomplete() {
        assertEquals(
            MediaIntegrityStatus.INCOMPLETE,
            status(imageEvidence(examined = false, headerValid = null, decodeSucceeded = null)),
        )
    }

    @Test
    fun successfullyDecodedImageIsVerified() {
        assertEquals(MediaIntegrityStatus.VERIFIED, status(imageEvidence()))
    }

    @Test
    fun partiallyMeasuredImageIsIncomplete() {
        assertEquals(
            MediaIntegrityStatus.INCOMPLETE,
            status(imageEvidence(headerValid = true, decodeSucceeded = null)),
        )
    }

    @Test
    fun videoWithoutMetadataIsConfirmedCorrupt() {
        val evidence = MediaIntegrityEvidence(
            kind = MediaKind.VIDEO,
            sizeBytes = 4096,
            videoMetadataReadable = false,
        )
        assertEquals(MediaIntegrityStatus.CONFIRMED_CORRUPT, status(evidence))
    }

    @Test
    fun readableVideoContainerIsVerified() {
        val evidence = MediaIntegrityEvidence(
            kind = MediaKind.VIDEO,
            sizeBytes = 4096,
            videoMetadataReadable = true,
        )
        assertEquals(MediaIntegrityStatus.VERIFIED, status(evidence))
    }

    @Test
    fun otherMediaKindsAreUnsupported() {
        val evidence = MediaIntegrityEvidence(
            kind = MediaKind.OTHER,
            sizeBytes = 4096,
        )
        assertEquals(MediaIntegrityStatus.UNSUPPORTED, status(evidence))
    }

    @Test
    fun detailsDoNotClaimVerificationForPartialWork() {
        val result = MediaIntegrityClassifier.classify(
            itemId = "content://media/1",
            displayName = "photo.jpg",
            evidence = imageEvidence(headerValid = true, decodeSucceeded = null),
        )
        assertEquals(MediaIntegrityStatus.INCOMPLETE, result.status)
        assertTrue(result.detail.contains("no conclusion", ignoreCase = true))
    }

    @Test
    fun summaryCountsEveryStatus() {
        val results = listOf(
            MediaIntegrityClassifier.classify("1", "a.jpg", imageEvidence()),
            MediaIntegrityClassifier.classify("2", "b.jpg", imageEvidence(sizeBytes = 0)),
            MediaIntegrityClassifier.classify(
                "3",
                "c.jpg",
                imageEvidence(readFailure = true, headerValid = null, decodeSucceeded = null),
            ),
            MediaIntegrityClassifier.classify(
                "4",
                "d.xyz",
                MediaIntegrityEvidence(kind = MediaKind.OTHER, sizeBytes = 10),
            ),
            MediaIntegrityClassifier.classify(
                "5",
                "e.jpg",
                imageEvidence(examined = false, headerValid = null, decodeSucceeded = null),
            ),
        )

        val summary = MediaIntegritySummary.from(results, skipped = 7)
        assertEquals(5, summary.examined)
        assertEquals(7, summary.skipped)
        assertEquals(1, summary.verified)
        assertEquals(1, summary.corrupt)
        assertEquals(1, summary.inaccessible)
        assertEquals(1, summary.unsupported)
        assertEquals(1, summary.incomplete)
        assertTrue(summary.withFindings)
    }

    @Test
    fun mediaKindDetectionUsesMimeThenExtension() {
        assertEquals(MediaKind.IMAGE, MediaKinds.kindOf("no-extension", "image/webp"))
        assertEquals(MediaKind.VIDEO, MediaKinds.kindOf("clip.bin", "video/mp4"))
        assertEquals(MediaKind.IMAGE, MediaKinds.kindOf("photo.HEIC"))
        assertEquals(MediaKind.VIDEO, MediaKinds.kindOf("clip.MKV"))
        assertEquals(MediaKind.OTHER, MediaKinds.kindOf("document.pdf"))
        assertFalse(MediaKinds.isMedia("document.pdf"))
        assertTrue(MediaKinds.isMedia("clip.mp4"))
    }

    @Test
    fun heifSupportFollowsPlatformLevel() {
        assertFalse(MediaKinds.isProbablyDecodableImage("photo.heic", sdkInt = 27))
        assertTrue(MediaKinds.isProbablyDecodableImage("photo.heic", sdkInt = 28))
        assertTrue(MediaKinds.isProbablyDecodableImage("photo.jpeg", sdkInt = 26))
        assertFalse(MediaKinds.isProbablyDecodableImage("scan.tiff", sdkInt = 33))
    }
}
