package com.privatefix.app.domain

/**
 * Outcome of a read-only EXIF review of selected storage candidates. It only reports
 * what could be read; it never edits, moves or deletes a file.
 */
data class StorageMetadataReview(
    val selected: Int,
    val checked: Int,
    val gpsTagged: Int,
    val cancelled: Boolean = false,
    val failureMessage: String? = null,
) {
    init {
        require(selected >= 0 && checked >= 0 && gpsTagged >= 0) {
            "Metadata review counts cannot be negative."
        }
        require(checked <= selected) { "Checked images cannot exceed the selection." }
        require(gpsTagged <= checked) { "GPS-tagged images cannot exceed checked images." }
    }

    val unreadable: Int get() = (selected - checked).coerceAtLeast(0)

    /**
     * User-facing status. A partial run is explicit so a count is never mistaken for a
     * complete result after cancellation or a read failure.
     */
    val summary: String
        get() = when {
            failureMessage != null ->
                "Partial result: checked $checked of $selected selected image(s); " +
                    "GPS coordinates found in $gpsTagged checked image(s)."
            cancelled ->
                "Cancelled after checking $checked of $selected selected image(s); " +
                    "GPS coordinates found in $gpsTagged checked image(s)."
            else ->
                "Checked $checked of $selected selected image(s); " +
                    "GPS coordinates found in $gpsTagged."
        }

    /** Error text for the UI, or null when the review is usable as-is. */
    val error: String?
        get() = when {
            failureMessage != null ->
                "EXIF inspection stopped after checking $checked image(s): " +
                    failureMessage.ifBlank { "unexpected error" } + "."
            cancelled -> "EXIF inspection was cancelled before all images were checked."
            checked == 0 -> "None of the selected images could be read for EXIF inspection."
            else -> null
        }

    companion object {
        fun complete(selected: Int, checked: Int, gpsTagged: Int) =
            StorageMetadataReview(selected, checked, gpsTagged)

        fun failed(selected: Int, checked: Int, gpsTagged: Int, message: String?) =
            StorageMetadataReview(
                selected = selected,
                checked = checked,
                gpsTagged = gpsTagged,
                failureMessage = message,
            )

        fun cancelled(selected: Int, checked: Int, gpsTagged: Int) =
            StorageMetadataReview(
                selected = selected,
                checked = checked,
                gpsTagged = gpsTagged,
                cancelled = true,
            )
    }
}
