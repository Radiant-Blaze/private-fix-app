package com.privatefix.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StorageMetadataReviewTest {

    @Test
    fun completeReviewReportsCheckedSelectionAndGpsCount() {
        val review = StorageMetadataReview.complete(selected = 4, checked = 4, gpsTagged = 2)

        assertEquals("Checked 4 of 4 selected image(s); GPS coordinates found in 2.", review.summary)
        assertNull(review.error)
        assertEquals(0, review.unreadable)
    }

    @Test
    fun unreadableImagesAreCountedButDoNotFailTheWholeReview() {
        val review = StorageMetadataReview.complete(selected = 5, checked = 3, gpsTagged = 1)

        assertEquals(2, review.unreadable)
        assertEquals("Checked 3 of 5 selected image(s); GPS coordinates found in 1.", review.summary)
        assertNull(review.error)
    }

    @Test
    fun zeroReadableImagesReportAnErrorInsteadOfAnEmptySuccess() {
        val review = StorageMetadataReview.complete(selected = 2, checked = 0, gpsTagged = 0)

        assertEquals(
            "None of the selected images could be read for EXIF inspection.",
            review.error,
        )
        assertEquals("Checked 0 of 2 selected image(s); GPS coordinates found in 0.", review.summary)
    }

    @Test
    fun cancellationKeepsPartialCountsAndIsExplicit() {
        val review = StorageMetadataReview.cancelled(selected = 6, checked = 2, gpsTagged = 1)

        assertEquals(
            "Cancelled after checking 2 of 6 selected image(s); GPS coordinates found in 1 checked image(s).",
            review.summary,
        )
        assertEquals(
            "EXIF inspection was cancelled before all images were checked.",
            review.error,
        )
    }

    @Test
    fun failureSummaryNamesTheStopPointWithoutClaimingCompletion() {
        val review = StorageMetadataReview.failed(
            selected = 6,
            checked = 3,
            gpsTagged = 2,
            message = "Permission denied",
        )

        assertEquals(
            "Partial result: checked 3 of 6 selected image(s); GPS coordinates found in 2 checked image(s).",
            review.summary,
        )
        assertEquals(
            "EXIF inspection stopped after checking 3 image(s): Permission denied.",
            review.error,
        )
    }

    @Test
    fun blankFailureMessageGetsAStableFallback() {
        val review = StorageMetadataReview.failed(selected = 1, checked = 0, gpsTagged = 0, message = "")

        assertEquals(
            "EXIF inspection stopped after checking 0 image(s): unexpected error.",
            review.error,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun gpsCountCannotExceedCheckedCount() {
        StorageMetadataReview(selected = 1, checked = 0, gpsTagged = 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun checkedCountCannotExceedSelection() {
        StorageMetadataReview(selected = 1, checked = 2, gpsTagged = 0)
    }
}
