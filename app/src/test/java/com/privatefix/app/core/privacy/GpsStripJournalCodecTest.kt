package com.privatefix.app.core.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsStripJournalCodecTest {

    private fun entry(
        id: String,
        sourceUri: String = "content://doc/source",
        action: GpsJournalAction = GpsJournalAction.COPY,
        verified: Boolean = true,
        outputUri: String? = "content://doc/output",
    ) = GpsStripJournalEntry(
        id = id,
        timestampMillis = 10L,
        sourceName = "photo.jpg",
        sourceUri = sourceUri,
        outputName = "photo_gpsfree.jpg",
        outputUri = outputUri,
        action = action,
        verified = verified,
        note = null,
    )

    @Test
    fun roundTripKeepsEntriesAndNulls() {
        val decoded = GpsStripJournalCodec.decode(
            GpsStripJournalCodec.encode(listOf(entry("a"), entry("b", outputUri = null))),
        )

        assertEquals(2, decoded.size)
        assertEquals("a", decoded[0].id)
        assertEquals("photo_gpsfree.jpg", decoded[0].outputName)
        assertEquals(GpsJournalAction.COPY, decoded[0].action)
        assertTrue(decoded[0].verified)
        assertNull(decoded[1].outputUri)
    }

    @Test
    fun malformedOrOversizedPayloadIsAnEmptyJournal() {
        assertTrue(GpsStripJournalCodec.decode("nope").isEmpty())
        assertTrue(GpsStripJournalCodec.decode("").isEmpty())
        assertTrue(
            GpsStripJournalCodec.decode("x".repeat(GpsStripJournalCodec.MAX_JSON_CHARS + 1))
                .isEmpty(),
        )
    }

    @Test
    fun entriesAreBounded() {
        val entries = (0 until GpsStripJournalCodec.MAX_ENTRIES + 20).map { index ->
            entry("id-$index")
        }

        val decoded = GpsStripJournalCodec.decode(GpsStripJournalCodec.encode(entries))

        assertEquals(GpsStripJournalCodec.MAX_ENTRIES, decoded.size)
        assertEquals("id-20", decoded.first().id)
        assertEquals("id-79", decoded.last().id)
    }

    @Test
    fun rolledBackCopiesAreNotOfferedAsVerifiedCopies() {
        val copy = entry("copy")
        val rolledBack = entry(
            "rollback",
            action = GpsJournalAction.ROLLBACK_OUTPUT,
            verified = false,
        )

        assertTrue(GpsStripJournal.verifiedCopies(listOf(copy)).isNotEmpty())
        assertTrue(GpsStripJournal.canRollbackOutput(listOf(copy), copy))

        val afterRollback = listOf(copy, rolledBack)
        assertTrue(GpsStripJournal.verifiedCopies(afterRollback).isEmpty())
        assertFalse(GpsStripJournal.canRollbackOutput(afterRollback, copy))
    }

    @Test
    fun copiedOutputCannotBeRolledBackAfterSourceDeletionOrReplacement() {
        val copy = entry("copy")
        val deleted = entry("delete", action = GpsJournalAction.DELETE_SOURCE, verified = true)
        val replaced = entry("replace", action = GpsJournalAction.REPLACE_SOURCE, verified = true)

        assertFalse(GpsStripJournal.canRollbackOutput(listOf(copy, deleted), copy))
        assertFalse(GpsStripJournal.canRollbackOutput(listOf(copy, replaced), copy))
    }

    @Test
    fun verifiedCopyFindsTheLatestCopyForASource() {
        val first = entry("first")
        val second = entry("second")

        val found = GpsStripJournal.verifiedCopy(listOf(first, second), first.sourceUri)

        assertEquals("second", found?.id)
    }
}
