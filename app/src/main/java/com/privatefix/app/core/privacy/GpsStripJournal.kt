package com.privatefix.app.core.privacy

import org.json.JSONArray
import org.json.JSONObject

enum class GpsJournalAction {
    COPY,
    REPLACE_SOURCE,
    DELETE_SOURCE,
    ROLLBACK_OUTPUT,
}

/**
 * One feature-owned record of a GPS operation. It stores names and document URIs only;
 * it never stores coordinates, file contents or EXIF values.
 */
data class GpsStripJournalEntry(
    val id: String,
    val timestampMillis: Long,
    val sourceName: String,
    val sourceUri: String,
    val outputName: String? = null,
    val outputUri: String? = null,
    val action: GpsJournalAction,
    val verified: Boolean,
    val note: String? = null,
) {
    val sourceKey: String get() = sourceUri
}

/**
 * Bounded JSON codec for the journal. Entries are kept newest-last and an oversized or
 * malformed value decodes to an empty list rather than crashing the feature.
 */
object GpsStripJournalCodec {

    const val MAX_ENTRIES = 60
    const val MAX_JSON_CHARS = 400_000

    fun encode(entries: List<GpsStripJournalEntry>): String {
        val bounded = entries
            .filter { it.id.isNotBlank() && it.sourceUri.isNotBlank() }
            .takeLast(MAX_ENTRIES)
        return JSONObject()
            .put("entries", JSONArray().apply {
                bounded.forEach { entry ->
                    put(
                        JSONObject()
                            .put("id", entry.id)
                            .put("timestampMillis", entry.timestampMillis)
                            .put("sourceName", entry.sourceName)
                            .put("sourceUri", entry.sourceUri)
                            .put("action", entry.action.name)
                            .put("verified", entry.verified)
                            .apply {
                                putNullable("outputName", entry.outputName)
                                putNullable("outputUri", entry.outputUri)
                                putNullable("note", entry.note)
                            },
                    )
                }
            })
            .toString()
    }

    fun decode(raw: String?): List<GpsStripJournalEntry> {
        val value = raw?.takeIf { it.isNotBlank() } ?: return emptyList()
        if (value.length > MAX_JSON_CHARS) return emptyList()
        return runCatching {
            val array = JSONObject(value).optJSONArray("entries") ?: JSONArray()
            buildList {
                val start = maxOf(0, array.length() - MAX_ENTRIES)
                for (index in start until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id").trim()
                    val sourceUri = item.optString("sourceUri").trim()
                    if (id.isEmpty() || sourceUri.isEmpty()) continue
                    val action = runCatching {
                        GpsJournalAction.valueOf(item.optString("action"))
                    }.getOrDefault(GpsJournalAction.COPY)
                    add(
                        GpsStripJournalEntry(
                            id = id,
                            timestampMillis = item.optLong("timestampMillis", 0L).coerceAtLeast(0L),
                            sourceName = item.optString("sourceName", "image"),
                            sourceUri = sourceUri,
                            outputName = item.optNullableString("outputName"),
                            outputUri = item.optNullableString("outputUri"),
                            action = action,
                            verified = item.optBoolean("verified", false),
                            note = item.optNullableString("note"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun JSONObject.putNullable(key: String, value: String?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() }
    }
}

/** Journal helpers that are pure and therefore unit-tested. */
object GpsStripJournal {

    /** A verified GPS-free copy that still exists in the journal for this source. */
    fun verifiedCopy(entries: List<GpsStripJournalEntry>, sourceUri: String): GpsStripJournalEntry? =
        verifiedCopies(entries).firstOrNull { it.sourceUri == sourceUri }

    /**
     * Refuses to roll back a copy when the source was replaced or deleted: the copy may be
     * the only GPS-free version of the image.
     */
    fun canRollbackOutput(entries: List<GpsStripJournalEntry>, entry: GpsStripJournalEntry): Boolean {
        if (entry.action != GpsJournalAction.COPY || !entry.verified || entry.outputUri == null) {
            return false
        }
        if (entries.any {
                it.action == GpsJournalAction.ROLLBACK_OUTPUT && it.outputUri == entry.outputUri
            }
        ) {
            return false
        }
        val sourceChanged = entries.any {
            it.sourceUri == entry.sourceUri &&
                (it.action == GpsJournalAction.REPLACE_SOURCE || it.action == GpsJournalAction.DELETE_SOURCE)
        }
        return !sourceChanged
    }

    /** Verified GPS-free copies that were not rolled back, newest first. */
    fun verifiedCopies(entries: List<GpsStripJournalEntry>): List<GpsStripJournalEntry> {
        val rolledBack = entries
            .filter { it.action == GpsJournalAction.ROLLBACK_OUTPUT }
            .mapNotNull { it.outputUri }
            .toSet()
        return entries
            .filter {
                it.action == GpsJournalAction.COPY &&
                    it.verified &&
                    it.outputUri != null &&
                    it.outputUri !in rolledBack
            }
            .asReversed()
    }
}
