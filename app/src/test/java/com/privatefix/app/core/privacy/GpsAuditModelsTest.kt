package com.privatefix.app.core.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsAuditModelsTest {

    @Test
    fun dmsCoordinatesUseTheReferenceHemisphere() {
        val pair = GpsCoordinates.parse(
            latitude = "37/1,25/1,30/1",
            latitudeRef = "N",
            longitude = "122/1,10/1,0/1",
            longitudeRef = "W",
        )

        assertEquals(37.425, pair?.first ?: -1.0, 0.000_001)
        assertEquals(-122.166_666, pair?.second ?: 0.0, 0.000_01)
    }

    @Test
    fun decimalCoordinatesAndSouthRefAreSupported() {
        assertEquals(-33.5, GpsCoordinates.parseDegrees("33.5", "S") ?: 0.0, 0.000_001)
        assertEquals(151.25, GpsCoordinates.parseDegrees("151,15,0", "E") ?: 0.0, 0.000_001)
    }

    @Test
    fun invalidRationalsAndRangesAreRejected() {
        assertNull(GpsCoordinates.parseDegrees("37/1,75/1,0/1", "N"))
        assertNull(GpsCoordinates.parseDegrees("1/0,0/1,0/1", "N"))
        assertNull(GpsCoordinates.parseDegrees("not-a-number", "N"))
        assertNull(
            GpsCoordinates.parse(
                latitude = "91/1,0/1,0/1",
                latitudeRef = "N",
                longitude = "0/1,0/1,0/1",
                longitudeRef = "E",
            ),
        )
    }

    @Test
    fun coordinateFormattingIsLocaleIndependent() {
        assertEquals("37.425000, -122.166667", formatCoordinates(37.425, -122.1666666))
    }

    @Test
    fun auditItemOnlyClaimsCoordinatesWhenBothArePresent() {
        val item = GpsAuditItem(
            uriString = "content://doc/1",
            name = "photo.jpg",
            sizeBytes = 10,
            status = GpsExtractionStatus.COORDINATES,
            latitude = 1.0,
            longitude = 2.0,
        )
        assertTrue(item.hasCoordinates)
        assertTrue(item.hasGpsTags)
        assertEquals("1.000000, 2.000000", item.locationText)

        val tagsOnly = item.copy(
            status = GpsExtractionStatus.GPS_TAGS_ONLY,
            latitude = null,
            longitude = null,
        )
        assertFalse(tagsOnly.hasCoordinates)
        assertTrue(tagsOnly.hasGpsTags)
        assertNull(tagsOnly.locationText)
    }

    @Test
    fun outOfRangeCoordinateIsRejected() {
        var failed = false
        try {
            GpsAuditItem(
                uriString = "content://doc/1",
                name = "photo.jpg",
                sizeBytes = 1,
                status = GpsExtractionStatus.COORDINATES,
                latitude = 100.0,
                longitude = 0.0,
            )
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun summaryCountsStatusesAndExplainsPartialRuns() {
        val items = listOf(
            GpsAuditItem("u1", "a.jpg", 1, GpsExtractionStatus.COORDINATES, 1.0, 1.0),
            GpsAuditItem("u2", "b.jpg", 1, GpsExtractionStatus.GPS_TAGS_ONLY),
            GpsAuditItem("u3", "c.jpg", 1, GpsExtractionStatus.NO_GPS),
            GpsAuditItem("u4", "d.jpg", 1, GpsExtractionStatus.UNREADABLE),
            GpsAuditItem("u5", "e.heic", 1, GpsExtractionStatus.UNSUPPORTED_FORMAT),
            GpsAuditItem("u6", "f.jpg", 1, GpsExtractionStatus.PROVIDER_ERROR),
            GpsAuditItem("u7", "g.jpg", 1, GpsExtractionStatus.PENDING),
        )

        val summary = GpsAuditSummary.of(items, truncated = true, cancelled = true)

        assertEquals(7, summary.scanned)
        assertEquals(3, summary.readable)
        assertEquals(1, summary.withCoordinates)
        assertEquals(1, summary.gpsTagsOnly)
        assertEquals(2, summary.gpsTagged)
        assertEquals(1, summary.noGps)
        assertEquals(1, summary.unreadable)
        assertEquals(1, summary.unsupported)
        assertEquals(1, summary.providerErrors)
        assertEquals(1, summary.pending)
        assertTrue(summary.summary.contains("file limit"))
        assertTrue(summary.summary.contains("cancelled"))
        assertEquals("Image scan was cancelled before every file was inspected.", summary.error)
    }

    @Test
    fun emptyScanHasAnExplicitError() {
        val summary = GpsAuditSummary.of(emptyList())

        assertEquals(0, summary.scanned)
        assertEquals("No image files were found in the selected folder.", summary.error)
    }

    @Test
    fun stripSupportOnlyAllowsRewritableFormats() {
        assertTrue(GpsStripSupport.canStrip("photo.JPG"))
        assertTrue(GpsStripSupport.canStrip("photo.png"))
        assertTrue(GpsStripSupport.canStrip("photo.webp"))
        assertFalse(GpsStripSupport.canStrip("photo.heic"))
        assertFalse(GpsStripSupport.canStrip("photo.tiff"))
        assertTrue(GpsStripSupport.isAuditableImage("photo.heic"))
        assertFalse(GpsStripSupport.isAuditableImage("notes.txt"))
        assertEquals("image/jpeg", GpsStripSupport.mimeType("photo.jpeg"))
        assertEquals("image/heic", GpsStripSupport.mimeType("photo.HEIC"))
    }

    @Test
    fun outputNameAvoidsExistingNamesCaseInsensitively() {
        assertEquals(
            "holiday_gpsfree.jpg",
            GpsStripSupport.outputName("holiday.jpg", emptySet()),
        )
        assertEquals(
            "holiday_gpsfree-2.jpg",
            GpsStripSupport.outputName("holiday.jpg", setOf("HOLIDAY_GPSFREE.JPG")),
        )
        assertEquals(
            "holiday_gpsfree-3.jpg",
            GpsStripSupport.outputName(
                "holiday.jpg",
                setOf("holiday_gpsfree.jpg", "holiday_gpsfree-2.jpg"),
            ),
        )
        assertEquals(
            "image_gpsfree",
            GpsStripSupport.outputName("image", emptySet()),
        )
    }

    @Test
    fun stripResultOnlyClaimsSuccessAfterVerification() {
        val verified = GpsStripResult(
            sourceUri = "content://doc/1",
            sourceName = "photo.jpg",
            outputUri = "content://doc/2",
            outputName = "photo_gpsfree.jpg",
            outcome = GpsStripOutcome.STRIPPED_VERIFIED,
            gpsBefore = true,
            gpsAfter = false,
            preservedMetadataCount = 2,
            checkedMetadataCount = 3,
        )
        assertTrue(verified.verified)
        assertTrue(verified.message.contains("verified GPS tags are absent"))
        assertTrue(verified.message.contains("2 of 3 unrelated metadata"))

        val unverified = verified.copy(outcome = GpsStripOutcome.VERIFICATION_FAILED, gpsAfter = true)
        assertFalse(unverified.verified)
        assertTrue(unverified.message.contains("not offered"))
    }
}
