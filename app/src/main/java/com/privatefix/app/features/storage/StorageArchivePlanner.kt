package com.privatefix.app.features.storage

import java.util.Locale

/**
 * Pure archive planning and transaction-state rules for the v1.3 Storage Guardian.
 *
 * Copying is always a copy: this feature never assumes a provider supports rename
 * or move. Verification requires the destination byte count and SHA-256 digest to
 * match the source digest computed while copying. Deleting a source is a separate
 * explicit step that is only valid after that verification.
 */
object StorageArchivePlanner {

    const val DEFAULT_MAX_BATCH = 50
    const val MAX_DISPLAY_NAME_LENGTH = 200

    data class ArchiveSource(
        val uriString: String,
        val displayName: String,
        val sizeBytes: Long,
    )

    enum class ArchiveState {
        PLANNED,
        COPYING,
        /** Bytes were written and the source digest is known; destination not verified yet. */
        COPIED,
        /** Destination byte count and SHA-256 matched the source. */
        VERIFIED,
        FAILED,
        ROLLED_BACK,
        CANCELLED,
        SOURCE_DELETED,
        SOURCE_DELETE_FAILED,
    }

    data class PlannedArchive(
        val source: ArchiveSource,
        val destinationName: String,
        val destinationUri: String? = null,
        val state: ArchiveState = ArchiveState.PLANNED,
        val bytesWritten: Long = 0L,
        val sourceDigest: String? = null,
        val verifiedBytes: Long = 0L,
        val verifiedDigest: String? = null,
        val error: String? = null,
    ) {
        /**
         * True only when the recorded byte count and digest agree for this exact
         * item. State is checked separately by [verified].
         */
        val verificationEvidenceMatches: Boolean
            get() = sourceDigest != null &&
                verifiedDigest != null &&
                sourceDigest == verifiedDigest &&
                verifiedBytes == source.sizeBytes &&
                bytesWritten == source.sizeBytes

        /** True only for a completed verification of this exact item. */
        val verified: Boolean
            get() = state == ArchiveState.VERIFIED && verificationEvidenceMatches

        /**
         * Source deletion gate. It is intentionally stricter than [verified]: the
         * destination URI must also be recorded so a later action can re-verify it.
         * A previously failed deletion can be retried because the verified evidence
         * is still intact and the destination is re-read before every attempt.
         */
        fun canDeleteSource(): Boolean = verificationEvidenceMatches &&
            (state == ArchiveState.VERIFIED || state == ArchiveState.SOURCE_DELETE_FAILED) &&
            !destinationUri.isNullOrBlank()
    }

    data class ArchivePlan(
        val items: List<PlannedArchive>,
        val rejected: Map<String, String> = emptyMap(),
        val duplicatesRemoved: Int = 0,
        val truncatedCount: Int = 0,
    )

    /**
     * Resolves duplicate provider names without overwriting anything. The first
     * "photo.jpg" stays as-is; later copies become "photo (1).jpg", "photo (2).jpg".
     */
    fun uniqueName(desired: String, taken: Set<String>): String {
        val sanitized = sanitizeDisplayName(desired)
        val lowerTaken = taken.map { it.lowercase(Locale.US) }.toSet()
        if (sanitized.lowercase(Locale.US) !in lowerTaken) return sanitized

        val dot = sanitized.lastIndexOf('.')
        val stem = if (dot > 0) sanitized.substring(0, dot) else sanitized
        val extension = if (dot > 0) sanitized.substring(dot) else ""
        val attempts = lowerTaken.size + 2
        for (index in 1..attempts) {
            val candidate = "$stem ($index)$extension"
            if (candidate.lowercase(Locale.US) !in lowerTaken) return candidate
        }
        return "$stem (${attempts + 1})$extension"
    }

    /** SAF providers reject path separators and NUL in display names. */
    fun sanitizeDisplayName(desired: String): String {
        val cleaned = desired.map { character ->
            when (character) {
                '/', '\\', '\u0000' -> '_'
                else -> character
            }
        }.joinToString("").trim().trimEnd('.')
        val base = cleaned.ifBlank { "archived-file" }
        return base.take(MAX_DISPLAY_NAME_LENGTH)
    }

    /**
     * Builds the copy batch. Sources are validated, de-duplicated, bounded, and
     * named against the destination's existing children and the batch itself.
     */
    fun plan(
        sources: List<ArchiveSource>,
        existingDestinationNames: Collection<String>,
        maxItems: Int = DEFAULT_MAX_BATCH,
    ): ArchivePlan {
        val limit = maxItems.coerceAtLeast(0)
        val rejected = linkedMapOf<String, String>()
        val taken = existingDestinationNames
            .map { it.lowercase(Locale.US) }
            .toMutableSet()
        val accepted = mutableListOf<PlannedArchive>()
        val seenSources = mutableSetOf<String>()
        var duplicates = 0
        var truncated = 0

        sources.forEachIndexed { index, source ->
            when {
                accepted.size >= limit -> {
                    truncated++
                    rejected["${source.uriString}#$index"] =
                        "Batch is bounded to $limit source(s); this item was not planned."
                }
                !supportsSource(source.uriString) -> {
                    rejected[source.uriString] =
                        "Only content:// URIs and absolute shared-storage paths can be archived."
                }
                !seenSources.add(source.uriString) -> {
                    duplicates++
                }
                source.sizeBytes <= 0L -> {
                    rejected[source.uriString] =
                        "Source is empty or reports no readable size; there is nothing to archive."
                }
                source.displayName.isBlank() -> {
                    rejected[source.uriString] = "Source has no display name to use at the destination."
                }
                else -> {
                    val name = uniqueName(source.displayName, taken)
                    taken += name.lowercase(Locale.US)
                    accepted += PlannedArchive(source = source, destinationName = name)
                }
            }
        }
        return ArchivePlan(
            items = accepted,
            rejected = rejected,
            duplicatesRemoved = duplicates,
            truncatedCount = truncated,
        )
    }

    fun supportsSource(uriString: String): Boolean {
        val trimmed = uriString.trim()
        return trimmed.startsWith("content://") || trimmed.startsWith("/")
    }

    /** Legal state transitions; everything else is rejected so a failed copy cannot look verified. */
    fun canTransition(from: ArchiveState, to: ArchiveState): Boolean {
        if (from == to) return true
        return when (from) {
            ArchiveState.PLANNED -> to == ArchiveState.COPYING ||
                to == ArchiveState.FAILED ||
                to == ArchiveState.CANCELLED
            ArchiveState.COPYING -> to == ArchiveState.COPIED ||
                to == ArchiveState.FAILED ||
                to == ArchiveState.CANCELLED
            ArchiveState.COPIED -> to == ArchiveState.VERIFIED ||
                to == ArchiveState.FAILED ||
                to == ArchiveState.CANCELLED ||
                to == ArchiveState.ROLLED_BACK
            ArchiveState.VERIFIED -> to == ArchiveState.SOURCE_DELETED ||
                to == ArchiveState.SOURCE_DELETE_FAILED
            ArchiveState.FAILED -> to == ArchiveState.ROLLED_BACK
            ArchiveState.CANCELLED -> to == ArchiveState.ROLLED_BACK
            ArchiveState.SOURCE_DELETE_FAILED -> to == ArchiveState.SOURCE_DELETED
            ArchiveState.ROLLED_BACK,
            ArchiveState.SOURCE_DELETED,
            -> false
        }
    }

    /**
     * Returns the advanced item or throws when the transition would invent success.
     * Callers should only pass measured values.
     */
    fun advance(
        item: PlannedArchive,
        next: ArchiveState,
        error: String? = when (next) {
            ArchiveState.VERIFIED, ArchiveState.SOURCE_DELETED -> null
            else -> item.error
        },
        destinationUri: String? = item.destinationUri,
        bytesWritten: Long = item.bytesWritten,
        sourceDigest: String? = item.sourceDigest,
        verifiedBytes: Long = item.verifiedBytes,
        verifiedDigest: String? = item.verifiedDigest,
    ): PlannedArchive {
        require(canTransition(item.state, next)) {
            "Invalid archive transition ${item.state} -> $next for ${item.source.uriString}"
        }
        return item.copy(
            state = next,
            error = error,
            destinationUri = destinationUri,
            bytesWritten = bytesWritten,
            sourceDigest = sourceDigest,
            verifiedBytes = verifiedBytes,
            verifiedDigest = verifiedDigest,
        )
    }

    /** True only when the measured destination evidence matches the source. */
    fun verificationMatches(
        sourceSizeBytes: Long,
        sourceDigest: String?,
        destinationBytes: Long,
        destinationDigest: String?,
    ): Boolean = sourceDigest != null &&
        destinationDigest != null &&
        sourceDigest == destinationDigest &&
        sourceSizeBytes == destinationBytes

    data class ArchiveJournalEntry(
        val sourceUri: String,
        val destinationUri: String?,
        val displayName: String,
        val state: ArchiveState,
        val bytesWritten: Long,
        val sourceSizeBytes: Long,
        val sourceDigest: String?,
        val verifiedDigest: String?,
        val updatedAtMillis: Long,
        val error: String?,
    ) {
        companion object {
            fun from(item: PlannedArchive, nowMillis: Long = System.currentTimeMillis()) =
                ArchiveJournalEntry(
                    sourceUri = item.source.uriString,
                    destinationUri = item.destinationUri,
                    displayName = item.destinationName,
                    state = item.state,
                    bytesWritten = item.bytesWritten,
                    sourceSizeBytes = item.source.sizeBytes,
                    sourceDigest = item.sourceDigest,
                    verifiedDigest = item.verifiedDigest,
                    updatedAtMillis = nowMillis,
                    error = item.error,
                )
        }
    }

    /**
     * Line/tab codec for the feature-owned journal. Escapes tabs, newlines and
     * backslashes so provider error text can never corrupt the record layout.
     */
    object JournalCodec {
        private const val FIELD_COUNT = 10
        private const val RECORD_SEPARATOR = '\n'
        private const val FIELD_SEPARATOR = '\t'

        fun encode(entries: List<ArchiveJournalEntry>): String =
            entries.joinToString(RECORD_SEPARATOR.toString()) { entry ->
                listOf(
                    entry.sourceUri,
                    entry.destinationUri.orEmpty(),
                    entry.displayName,
                    entry.state.name,
                    entry.bytesWritten.toString(),
                    entry.sourceSizeBytes.toString(),
                    entry.sourceDigest.orEmpty(),
                    entry.verifiedDigest.orEmpty(),
                    entry.updatedAtMillis.toString(),
                    entry.error.orEmpty(),
                ).joinToString(FIELD_SEPARATOR.toString()) { escape(it) }
            }

        fun decode(text: String): List<ArchiveJournalEntry> {
            if (text.isBlank()) return emptyList()
            return text.split(RECORD_SEPARATOR).mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val fields = line.split(FIELD_SEPARATOR).map(::unescape)
                if (fields.size < FIELD_COUNT) return@mapNotNull null
                val state = runCatching { ArchiveState.valueOf(fields[3]) }.getOrNull()
                    ?: return@mapNotNull null
                ArchiveJournalEntry(
                    sourceUri = fields[0],
                    destinationUri = fields[1].ifBlank { null },
                    displayName = fields[2],
                    state = state,
                    bytesWritten = fields[4].toLongOrNull() ?: 0L,
                    sourceSizeBytes = fields[5].toLongOrNull() ?: 0L,
                    sourceDigest = fields[6].ifBlank { null },
                    verifiedDigest = fields[7].ifBlank { null },
                    updatedAtMillis = fields[8].toLongOrNull() ?: 0L,
                    error = fields[9].ifBlank { null },
                )
            }
        }

        private fun escape(value: String): String = buildString(value.length) {
            value.forEach { character ->
                when (character) {
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(character)
                }
            }
        }

        private fun unescape(value: String): String {
            val output = StringBuilder(value.length)
            var index = 0
            while (index < value.length) {
                val character = value[index]
                if (character == '\\' && index + 1 < value.length) {
                    when (value[index + 1]) {
                        '\\' -> output.append('\\')
                        't' -> output.append('\t')
                        'n' -> output.append('\n')
                        'r' -> output.append('\r')
                        else -> output.append(value[index + 1])
                    }
                    index += 2
                } else {
                    output.append(character)
                    index++
                }
            }
            return output.toString()
        }
    }
}
