package com.privatefix.app.domain

import com.privatefix.app.data.models.StorageCandidate
import java.net.URLDecoder

/**
 * Persistent protected folders. An entry is either a SAF tree/document URI, an
 * absolute shared-storage path, or a path relative to a scan root. Matching always
 * errs toward protection: a file that might live under an entry is treated as
 * protected, hidden from results and counts, and every delete path refuses it.
 *
 * Kept free of Android types so the rules are pinned by JVM tests.
 */
object StorageExclusions {

    /** Upper bound for persisted entries; the store also trims to this. */
    const val LIMIT = 50

    /** Tree/document URIs are compared by provider authority and document id. */
    fun isProtected(
        uriString: String,
        relativePath: String,
        exclusions: List<String>,
    ): Boolean = exclusions.any { entry -> matches(uriString, relativePath, entry) }

    fun filterCandidates(
        candidates: List<StorageCandidate>,
        exclusions: List<String>,
    ): List<StorageCandidate> {
        if (exclusions.isEmpty()) return candidates
        return candidates.filterNot { isProtected(it.uriString, it.relativePath, exclusions) }
    }

    /** Trims, normalizes separators and rejects blank values. */
    fun normalize(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return when {
            value.startsWith("content://", ignoreCase = true) -> value.trimEnd('/')
            value.startsWith("/") -> collapseSlashes(value.replace('\\', '/'))
                .trimEnd('/')
                .ifEmpty { null }
            else -> collapseSlashes(
                value
                    .replace('\\', '/')
                    .removePrefix("./")
                    .trim('/'),
            ).ifEmpty { null }
        }
    }

    /** Human label for a stored entry, decoded for SAF document ids when possible. */
    fun label(value: String): String {
        if (!value.startsWith("content://", ignoreCase = true)) return value
        val raw = value.trimEnd('/').substringAfterLast('/')
        val decoded = decode(raw)
        val withoutVolume = decoded.substringAfter(':', decoded)
        return withoutVolume.ifBlank { decoded }.replace('/', ' ').trim().ifBlank { decoded }
    }

    fun isBlankOrDuplicate(value: String, existing: List<String>): Boolean {
        val normalized = normalize(value) ?: return true
        return existing.any { it.equals(normalized, ignoreCase = true) }
    }

    private fun collapseSlashes(value: String): String {
        if (!value.contains("//")) return value
        val builder = StringBuilder(value.length)
        var previousSlash = false
        value.forEach { character ->
            if (character == '/') {
                if (!previousSlash) builder.append(character)
                previousSlash = true
            } else {
                builder.append(character)
                previousSlash = false
            }
        }
        return builder.toString()
    }

    private fun matches(uriString: String, relativePath: String, entry: String): Boolean {
        val normalizedEntry = normalize(entry) ?: return false
        if (normalizedEntry.startsWith("content://", ignoreCase = true)) {
            return matchesDocumentTree(uriString, normalizedEntry)
        }
        if (normalizedEntry.startsWith("/")) {
            val candidatePath = uriString.trim()
            return pathEqualsOrUnder(candidatePath, normalizedEntry) ||
                pathEqualsOrUnder(relativePath, normalizedEntry)
        }
        // A relative entry may match anywhere below the scan root; the root's display
        // name differs between folder and whole-device scans, so compare path segments.
        return containsSegments(relativePath, normalizedEntry) ||
            containsSegments(uriString, normalizedEntry)
    }

    private fun matchesDocumentTree(uriString: String, entry: String): Boolean {
        val candidate = uriString.trim()
        if (candidate == entry) return true
        if (!candidate.startsWith("content://", ignoreCase = true)) return false
        if (!authorityOf(candidate).equals(authorityOf(entry), ignoreCase = true)) return false
        val treeId = documentId(entry) ?: return false
        val candidateId = documentId(candidate) ?: return false
        return candidateId == treeId || candidateId.startsWith("$treeId/")
    }

    /** True when [candidate] is [entry] or lives under it, with path-segment boundaries. */
    private fun pathEqualsOrUnder(candidate: String, entry: String): Boolean {
        if (!candidate.startsWith("/")) return false
        val normalizedCandidate = candidate.replace('\\', '/').trimEnd('/')
        val normalizedEntry = entry.trimEnd('/')
        if (normalizedCandidate.equals(normalizedEntry, ignoreCase = true)) return true
        return normalizedCandidate.startsWith("$normalizedEntry/", ignoreCase = true)
    }

    /** True when [entry] appears as a contiguous path-segment run inside [candidate]. */
    private fun containsSegments(candidate: String, entry: String): Boolean {
        val path = "/" + candidate.replace('\\', '/').trim('/') + "/"
        val target = entry.trim('/')
        if (target.isEmpty()) return false
        return path.contains("/$target/", ignoreCase = true)
    }

    private fun authorityOf(uri: String): String? =
        uri.trim()
            .removePrefix("content://")
            .substringBefore('/')
            .takeIf { it.isNotBlank() }

    /**
     * Decoded document id for a Storage Access Framework URI. Both tree and document
     * URIs carry the same provider-specific id, so comparing decoded ids keeps a
     * protected tree authoritative for every document below it.
     */
    private fun documentId(uri: String): String? {
        val trimmed = uri.trim().trimEnd('/')
        val marker = when {
            trimmed.contains("/tree/") -> "/tree/"
            trimmed.contains("/document/") -> "/document/"
            else -> return null
        }
        val raw = trimmed.substringAfter(marker, "").substringBefore('/')
        if (raw.isEmpty()) return null
        return decode(raw)
    }

    private fun decode(value: String): String = runCatching {
        // Document ids are percent-encoded; a literal '+' is a valid file-name
        // character, so it must not be read as a space.
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(value)
}
