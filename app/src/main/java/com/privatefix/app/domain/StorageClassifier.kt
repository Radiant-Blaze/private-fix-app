package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.StorageSafety
import java.util.Locale

/**
 * Deterministic candidate classification with conservative safety labels.
 * `.nomedia` is never offered as a cleanup candidate.
 */
object StorageClassifier {

    data class EvidenceLine(val reason: CandidateReason, val detail: String)

    /** "Why flagged" evidence: measured values, not a promise that a file is unwanted. */
    data class CandidateEvidence(
        val candidate: StorageCandidate,
        val lines: List<EvidenceLine>,
        val duplicatePeers: List<String>,
    )

    data class FileInfo(
        val uriString: String,
        val name: String,
        val relativePath: String,
        val sizeBytes: Long,
        val modifiedMillis: Long,
    )

    data class Thresholds(
        val largeFileBytes: Long = 100L * 1024L * 1024L,
        val oldFileDays: Int = 90,
        val zeroByteThresholdBytes: Long = 0L,
    )

    fun classify(
        files: List<FileInfo>,
        thresholds: Thresholds = Thresholds(),
        nowMillis: Long = System.currentTimeMillis(),
    ): List<StorageCandidate> {
        val visible = files.filterNot { file ->
            file.name.equals(".nomedia", ignoreCase = true) ||
                file.relativePath.split('/').any { it.equals(".nomedia", ignoreCase = true) }
        }
        val duplicateKeys = visible
            .groupBy { it.name.lowercase() to it.sizeBytes }
            .filterValues { it.size > 1 }
            .keys

        return visible.map { file ->
            val lower = file.name.lowercase()
            val reasons = buildList {
                if (lower.endsWith(".tmp") || lower.endsWith(".temp")) {
                    add(CandidateReason.TEMP_FILE)
                }
                if (lower.endsWith(".part") || lower.endsWith(".crdownload") ||
                    lower.endsWith(".download") || lower.endsWith(".partial")
                ) {
                    add(CandidateReason.INCOMPLETE_DOWNLOAD)
                }
                if (file.sizeBytes <= thresholds.zeroByteThresholdBytes.coerceAtLeast(0L)) {
                    add(CandidateReason.ZERO_BYTE)
                }
                if (file.sizeBytes >= thresholds.largeFileBytes) add(CandidateReason.LARGE_FILE)
                if (file.modifiedMillis > 0L &&
                    nowMillis - file.modifiedMillis >= thresholds.oldFileDays.coerceAtLeast(1) * DAY_MILLIS
                ) {
                    add(CandidateReason.OLD_FILE)
                }
                if ((file.name.lowercase() to file.sizeBytes) in duplicateKeys) {
                    add(CandidateReason.DUPLICATE_CANDIDATE)
                }
                if (file.relativePath.split('/').any { it.equals("mihon", ignoreCase = true) }) {
                    add(CandidateReason.MIHON_MANAGED)
                }
                val path = "/${file.relativePath.lowercase()}/"
                if ("/whatsapp/" in path) add(CandidateReason.WHATSAPP_MEDIA)
                if ("/telegram/" in path) add(CandidateReason.TELEGRAM_MEDIA)
                if (listOf("/dcim/", "/pictures/", "/movies/").any(path::contains)) {
                    add(CandidateReason.PERSONAL_MEDIA)
                }
            }
            // SAF/all-files cannot prove ownership or intent. Extensions are hints only;
            // every candidate remains REVIEW until the user makes an explicit decision.
            val safe = false
            StorageCandidate(
                uriString = file.uriString,
                name = file.name,
                relativePath = file.relativePath,
                sizeBytes = file.sizeBytes,
                modifiedMillis = file.modifiedMillis,
                reasons = reasons,
                safety = if (safe) StorageSafety.SAFE else StorageSafety.REVIEW,
            )
        }
            .filter { it.reasons.isNotEmpty() }
            .sortedByDescending { it.sizeBytes }
    }

    /**
     * Explains every label attached to a candidate with the values that triggered it.
     * The text is deliberately non-committal: labels are heuristics, not proof.
     */
    fun explain(
        candidate: StorageCandidate,
        allCandidates: List<StorageCandidate>,
        thresholds: Thresholds = Thresholds(),
        nowMillis: Long = System.currentTimeMillis(),
    ): CandidateEvidence {
        val lower = candidate.name.lowercase(Locale.US)
        val duplicatePeers = allCandidates
            .filter { other ->
                other.uriString != candidate.uriString &&
                    other.name.equals(candidate.name, ignoreCase = true) &&
                    other.sizeBytes == candidate.sizeBytes
            }
            .map { it.relativePath }
        val lines = candidate.reasons.map { reason ->
            EvidenceLine(reason, detailFor(reason, candidate, lower, duplicatePeers.size, thresholds, nowMillis))
        }
        return CandidateEvidence(candidate = candidate, lines = lines, duplicatePeers = duplicatePeers)
    }

    private fun detailFor(
        reason: CandidateReason,
        candidate: StorageCandidate,
        lowerName: String,
        duplicatePeerCount: Int,
        thresholds: Thresholds,
        nowMillis: Long,
    ): String = when (reason) {
        CandidateReason.TEMP_FILE ->
            if (lowerName.endsWith(".tmp") || lowerName.endsWith(".temp")) {
                "Name ends with .tmp or .temp. The extension is only a hint that the file may be temporary."
            } else {
                "Labeled temporary by an earlier scan; the current name no longer matches a temporary extension."
            }
        CandidateReason.INCOMPLETE_DOWNLOAD ->
            if (lowerName.endsWith(".part") || lowerName.endsWith(".crdownload") ||
                lowerName.endsWith(".download") || lowerName.endsWith(".partial")
            ) {
                "Name matches a partial-download extension (.part, .crdownload, .download, .partial)."
            } else {
                "Labeled an incomplete download by an earlier scan; the current name no longer matches."
            }
        CandidateReason.ZERO_BYTE ->
            "Size is ${candidate.sizeBytes} B; the configured zero-byte threshold is " +
                "≤ ${thresholds.zeroByteThresholdBytes.coerceAtLeast(0L)} B."
        CandidateReason.LARGE_FILE ->
            "Size is ${humanBytes(candidate.sizeBytes)}; the configured large-file threshold is " +
                "${humanBytes(thresholds.largeFileBytes.coerceAtLeast(0L))}."
        CandidateReason.OLD_FILE ->
            if (candidate.modifiedMillis <= 0L) {
                "Modification time is unavailable, so the age label cannot be confirmed right now."
            } else {
                val days = ((nowMillis - candidate.modifiedMillis) / DAY_MILLIS).coerceAtLeast(0L)
                "Last modified $days day(s) ago; the configured old-file threshold is " +
                    "${thresholds.oldFileDays.coerceAtLeast(1)} day(s)."
            }
        CandidateReason.DUPLICATE_CANDIDATE ->
            "Same name and size as $duplicatePeerCount other candidate(s). Content equality is not " +
                "verified until hashes are compared."
        CandidateReason.MIHON_MANAGED ->
            "Path contains a folder named 'mihon'; its downloads may be managed by that app."
        CandidateReason.WHATSAPP_MEDIA ->
            "Path contains a WhatsApp media folder."
        CandidateReason.TELEGRAM_MEDIA ->
            "Path contains a Telegram media folder."
        CandidateReason.PERSONAL_MEDIA ->
            "Path is under DCIM, Pictures, or Movies, which usually hold personal media."
    }

    private fun humanBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L ->
            String.format(Locale.US, "%.1f GiB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L ->
            String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L ->
            String.format(Locale.US, "%.0f KiB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
}
