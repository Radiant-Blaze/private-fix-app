package com.privatefix.app.domain

import java.io.File
import java.security.MessageDigest

/**
 * Size-first duplicate verification. Unique sizes never reach the hash callback,
 * and files are streamed so large media is not loaded into memory.
 */
object DuplicateHasher {

    data class Entry(val id: String, val sizeBytes: Long)

    /** A verified group: every member produced the same SHA-256 digest and byte size. */
    data class DuplicateGroup(
        val digest: String,
        val sizeBytes: Long,
        val ids: List<String>,
    )

    suspend fun findExactDuplicates(
        entries: List<Entry>,
        hash: suspend (Entry) -> String?,
    ): Map<String, List<String>> =
        findDuplicateGroups(entries, hash).associate { it.digest to it.ids }

    /**
     * Hashes only size collisions and returns verified groups. The callback is
     * invoked once per attempted entry so callers can show progress and cancel.
     */
    suspend fun findDuplicateGroups(
        entries: List<Entry>,
        hash: suspend (Entry) -> String?,
        onHashed: suspend (entry: Entry, hashed: Boolean) -> Unit = { _, _ -> },
    ): List<DuplicateGroup> {
        val groups = mutableListOf<DuplicateGroup>()
        entries.groupBy { it.sizeBytes }
            .filterValues { group -> group.size > 1 && group.first().sizeBytes > 0L }
            .values
            .forEach { group ->
                val byDigest = mutableMapOf<String, MutableList<String>>()
                group.forEach { entry ->
                    val digest = hash(entry)
                    onHashed(entry, digest != null)
                    if (digest != null) {
                        byDigest.getOrPut(digest) { mutableListOf() }.add(entry.id)
                    }
                }
                byDigest.forEach { (digest, ids) ->
                    if (ids.size > 1) {
                        groups += DuplicateGroup(
                            digest = digest,
                            sizeBytes = group.first().sizeBytes,
                            ids = ids.toList(),
                        )
                    }
                }
            }
        return groups.sortedByDescending { it.sizeBytes }
    }

    /**
     * Pure grouping step reused by the UI when hashing is cancelled part-way:
     * known digests still produce honest groups for the files already read.
     */
    fun buildGroups(
        entries: List<Entry>,
        digestById: Map<String, String>,
    ): List<DuplicateGroup> {
        val entriesById = entries.associateBy { it.id }
        val byDigest = mutableMapOf<String, MutableList<String>>()
        digestById.forEach { (id, digest) ->
            if (id in entriesById) byDigest.getOrPut(digest) { mutableListOf() }.add(id)
        }
        return byDigest.mapNotNull { (digest, ids) ->
            if (ids.size <= 1) return@mapNotNull null
            val size = entriesById.getValue(ids.first()).sizeBytes
            DuplicateGroup(digest = digest, sizeBytes = size, ids = ids.toList())
        }.sortedByDescending { it.sizeBytes }
    }

    fun hashFile(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
