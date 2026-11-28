package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate

/** Review presets select candidates; they never delete anything by themselves. */
enum class StoragePreset(val label: String) {
    TEMP_AND_PARTIAL("Temp + partial"),
    LARGE("Large"),
    ZERO_BYTE("Zero-byte"),
    OLD("Old"),
    DUPLICATES("Duplicates"),
    SCREENSHOTS("Screenshots"),
    APKS("APKs"),
    DOWNLOADS("Downloads"),
}

object StoragePresets {
    fun matches(candidate: StorageCandidate, preset: StoragePreset): Boolean = when (preset) {
        StoragePreset.TEMP_AND_PARTIAL -> candidate.reasons.any {
            it == CandidateReason.TEMP_FILE || it == CandidateReason.INCOMPLETE_DOWNLOAD
        }
        StoragePreset.LARGE -> CandidateReason.LARGE_FILE in candidate.reasons
        StoragePreset.ZERO_BYTE -> CandidateReason.ZERO_BYTE in candidate.reasons
        StoragePreset.OLD -> CandidateReason.OLD_FILE in candidate.reasons
        StoragePreset.DUPLICATES -> CandidateReason.DUPLICATE_CANDIDATE in candidate.reasons
        StoragePreset.SCREENSHOTS -> candidate.name.startsWith("screenshot", true) ||
            candidate.relativePath.contains("screenshot", true)
        StoragePreset.APKS -> candidate.name.endsWith(".apk", true)
        StoragePreset.DOWNLOADS -> candidate.relativePath.contains("download", true)
    }

    fun select(candidates: List<StorageCandidate>, preset: StoragePreset): Set<String> =
        candidates.filter { matches(it, preset) }.map { it.uriString }.toSet()
}

/**
 * A named combination of the category filter and a review preset. It only
 * narrows or selects candidates for review; it never deletes anything.
 */
data class StorageFilter(
    val reason: CandidateReason? = null,
    val preset: StoragePreset? = null,
) {
    fun matches(candidate: StorageCandidate): Boolean {
        if (reason != null && reason !in candidate.reasons) return false
        val activePreset = preset ?: return true
        return StoragePresets.matches(candidate, activePreset)
    }

    fun select(candidates: List<StorageCandidate>): Set<String> =
        candidates.filter(::matches).map { it.uriString }.toSet()
}
