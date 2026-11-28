package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import java.time.Instant

/**
 * Pre-deletion evidence. It is deliberately built from the exact selection, not
 * from the preview list, so every file shown in the confirmation was requested.
 */
data class DeletionManifest(
    val entries: List<Entry>,
    val totalBytes: Long,
    val uncertainCount: Int,
    val byReason: Map<CandidateReason, Int>,
    val warnings: List<String>,
) {
    data class Entry(
        val name: String,
        val relativePath: String,
        val sizeBytes: Long,
        val reasons: List<CandidateReason>,
    )

    val count: Int get() = entries.size

    fun previewLines(limit: Int = 12): List<String> =
        entries.take(limit).map { "${it.name} · ${it.relativePath}" }

    /**
     * Plain-text manifest exported before a deletion. The export itself never
     * deletes or moves a file; it only records what the user is about to approve.
     */
    fun toText(exportedAtMillis: Long = System.currentTimeMillis()): String = buildString {
        appendLine("PrivateFix — pre-deletion manifest")
        appendLine("Exported: ${Instant.ofEpochMilli(exportedAtMillis)}")
        appendLine("Mode: review only. Exporting this file did not delete or move anything.")
        appendLine("Selected files: $count")
        appendLine("Selected bytes: $totalBytes")
        appendLine("Uncertain candidates: $uncertainCount")
        if (byReason.isNotEmpty()) {
            appendLine("Reasons:")
            byReason.entries.sortedByDescending { it.value }.forEach { (reason, amount) ->
                appendLine("  ${reason.name}: $amount")
            }
        }
        appendLine()
        appendLine("Selected files (the exact deletion input):")
        entries.forEachIndexed { index, entry ->
            appendLine("${index + 1}. ${lineSafe(entry.name)}")
            appendLine("   path: ${lineSafe(entry.relativePath)}")
            appendLine("   bytes: ${entry.sizeBytes}")
            appendLine(
                "   reasons: " + entry.reasons.joinToString(", ") { it.name }
                    .ifBlank { "none recorded" },
            )
        }
        appendLine()
        appendLine("Warnings:")
        warnings.forEach { warning -> appendLine("- ${lineSafe(warning)}") }
    }

    companion object {
        fun from(
            candidates: List<StorageCandidate>,
            selectedUris: Set<String>,
        ): DeletionManifest {
            val selected = candidates
                .filter { it.uriString in selectedUris }
                .sortedByDescending { it.sizeBytes }
            val reasonCounts = selected
                .flatMap { it.reasons }
                .groupingBy { it }
                .eachCount()
            val warnings = buildList {
                if (selected.any { CandidateReason.DUPLICATE_CANDIDATE in it.reasons }) {
                    add("Duplicate labels are candidates, not proof. Verify exact copies before deleting.")
                }
                if (selected.any { it.uriString.startsWith("content://") }) {
                    add("Provider files may be read-only or protected; failures are reported after execution.")
                }
                add("Photos and documents may contain EXIF/GPS metadata; deletion does not remove copies elsewhere.")
                add("Permanent deletion is irreversible. System trash is available only for supported MediaStore items on Android 11 or newer.")
            }
            return DeletionManifest(
                entries = selected.map {
                    Entry(
                        name = it.name,
                        relativePath = it.relativePath,
                        sizeBytes = it.sizeBytes,
                        reasons = it.reasons,
                    )
                },
                totalBytes = selected.sumOf { it.sizeBytes },
                uncertainCount = selected.count { it.safety == com.privatefix.app.data.models.StorageSafety.REVIEW },
                byReason = reasonCounts,
                warnings = warnings,
            )
        }

        private fun lineSafe(value: String): String =
            value.replace("\r", " ").replace("\n", " ")
    }
}

/** Stable failure codes surfaced after a deletion attempt; `null` means success. */
enum class DeletionFailureReason(val label: String, val explanation: String) {
    PERMISSION_DENIED(
        "Permission denied",
        "Android or the provider denied write access. Re-grant folder access before retrying.",
    ),
    ACCESS_REVOKED(
        "Folder access revoked",
        "The persisted Storage Access Framework grant is gone. Reselect the folder to restore access; this file was not touched.",
    ),
    INVALID_URI(
        "Invalid file reference",
        "The stored URI or path could not be interpreted. The file was not touched.",
    ),
    READ_ONLY(
        "Read-only location",
        "The file or its parent folder is not writable by this app.",
    ),
    NOT_FOUND(
        "File no longer exists",
        "The file disappeared or was moved by another app after the scan.",
    ),
    PROVIDER_REJECTED(
        "Provider rejected the request",
        "The document provider refused deletion; the file was left untouched.",
    ),
    OUTSIDE_SCOPE(
        "Outside the granted scope",
        "The resolved path is outside the shared-storage roots this app may modify.",
    ),
    CANCELLED(
        "Cancelled before attempt",
        "You cancelled the batch; this file was never touched.",
    ),
    UNKNOWN(
        "Unknown failure",
        "The filesystem or provider failed without a more specific reason.",
    ),
}

/** One per-file outcome. Success carries no reason code; failures always do. */
data class FileDeletionResult(
    val uriString: String,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val succeeded: Boolean,
    val reasonCode: DeletionFailureReason? = null,
    val detail: String? = null,
)

/**
 * Read-only pre-flight for a permanent deletion. It never deletes anything; it
 * reports which files look deletable, which are blocked, and how much space the
 * attempt could reclaim if every non-blocked file deleted successfully.
 */
data class DeletionDryRun(
    val selectedCount: Int,
    val reclaimableCount: Int,
    val reclaimableBytes: Long,
    val blocked: List<Blocked>,
    val trashEligibleCount: Int,
    val permanentOnlyCount: Int,
    val trashSupported: Boolean,
    val warnings: List<String>,
) {
    data class Blocked(
        val name: String,
        val relativePath: String,
        val sizeBytes: Long,
        val reason: DeletionFailureReason,
    )

    val blockedCount: Int get() = blocked.size
    val blockedBytes: Long get() = blocked.sumOf { it.sizeBytes }
}

fun deletionDryRun(
    candidates: List<StorageCandidate>,
    selectedUris: Set<String>,
    trashSupported: Boolean,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    probe: (StorageCandidate) -> DeletionFailureReason? = { null },
): DeletionDryRun {
    val selected = candidates
        .filter { it.uriString in selectedUris }
        .sortedByDescending { it.sizeBytes }
    val blocked = mutableListOf<DeletionDryRun.Blocked>()
    var reclaimableCount = 0
    var reclaimableBytes = 0L
    selected.forEachIndexed { index, candidate ->
        val reason = probe(candidate)
        if (reason == null) {
            reclaimableCount++
            reclaimableBytes += candidate.sizeBytes
        } else {
            blocked += DeletionDryRun.Blocked(
                name = candidate.name,
                relativePath = candidate.relativePath,
                sizeBytes = candidate.sizeBytes,
                reason = reason,
            )
        }
        onProgress(index + 1, selected.size)
    }
    val trashPlan = StorageTrashPlanner.plan(selected.map { it.uriString })
    val trashEligible = if (trashSupported) trashPlan.eligible.size else 0
    val warnings = buildList {
        add("Permanent deletion is irreversible. The system trash is not a backup and can be emptied by Android or other apps.")
        if (!trashSupported) {
            add("System trash requires Android 11 or newer; on this device permanent deletion is the only path.")
        }
        if (trashSupported && trashPlan.unsupported.isNotEmpty()) {
            add(
                "${trashPlan.unsupported.size} selected item(s) cannot use the system trash because only " +
                    "MediaStore items are supported. Permanent deletion is the only path for them.",
            )
        }
        if (blocked.isNotEmpty()) {
            add(
                "${blocked.size} item(s) failed the read-only checks and are excluded from the reclaim " +
                    "estimate. Deletion would likely fail for them.",
            )
        }
        if (selected.any { it.uriString.startsWith("content://media/") }) {
            add(
                "MediaStore items are counted optimistically: Android may require an extra confirmation " +
                    "and can still refuse permanent deletion.",
            )
        }
        add("The reclaim estimate assumes every non-blocked file deletes successfully; the filesystem may still refuse.")
    }
    return DeletionDryRun(
        selectedCount = selected.size,
        reclaimableCount = reclaimableCount,
        reclaimableBytes = reclaimableBytes,
        blocked = blocked,
        trashEligibleCount = trashEligible,
        permanentOnlyCount = selected.size - trashEligible,
        trashSupported = trashSupported,
        warnings = warnings,
    )
}
