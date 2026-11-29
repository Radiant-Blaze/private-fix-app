package com.privatefix.app.core.thermal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalTransitionPolicyTest {

    private fun transition(
        timestamp: Long,
        status: Int,
        charging: Boolean? = true,
        temperature: Float? = 37.5f,
        sessionStartedAt: Long? = 500L,
    ) = ThermalTransition(
        timestampMillis = timestamp,
        statusCode = status,
        charging = charging,
        batteryTemperatureCelsius = temperature,
        sessionStartedAtMillis = sessionStartedAt,
    )

    @Test
    fun apiGuardIsTwentyNine() {
        assertFalse(ThermalTransitionPolicy.isSupported(28))
        assertFalse(ThermalTransitionPolicy.isSupported(0))
        assertTrue(ThermalTransitionPolicy.isSupported(29))
        assertTrue(ThermalTransitionPolicy.isSupported(36))
    }

    @Test
    fun onlyActualStatusChangesAreRecorded() {
        assertFalse(ThermalTransitionPolicy.shouldRecord(previousStatusCode = null, nextStatusCode = 0))
        assertFalse(ThermalTransitionPolicy.shouldRecord(previousStatusCode = 2, nextStatusCode = 2))
        assertTrue(ThermalTransitionPolicy.shouldRecord(previousStatusCode = 1, nextStatusCode = 2))
        assertTrue(ThermalTransitionPolicy.shouldRecord(previousStatusCode = 2, nextStatusCode = 0))
    }

    @Test
    fun repeatedStatusAndNonIncreasingTimestampsAreDropped() {
        val existing = listOf(transition(1_000L, 1))

        assertEquals(existing, ThermalTransitionPolicy.append(existing, transition(2_000L, 1)))
        assertEquals(existing, ThermalTransitionPolicy.append(existing, transition(1_000L, 2)))
        assertEquals(existing, ThermalTransitionPolicy.append(existing, transition(500L, 2)))
        assertEquals(
            listOf(transition(1_000L, 1), transition(2_000L, 2)),
            ThermalTransitionPolicy.append(existing, transition(2_000L, 2)),
        )
    }

    @Test
    fun timelineStaysBoundedAndKeepsNewestEntries() {
        var entries = emptyList<ThermalTransition>()
        repeat(10) { index ->
            entries = ThermalTransitionPolicy.append(
                existing = entries,
                next = transition(timestamp = 1_000L + index, status = index % 2),
                maxEntries = 4,
            )
        }
        assertEquals(4, entries.size)
        assertEquals(1_006L, entries.first().timestampMillis)
        assertEquals(1_009L, entries.last().timestampMillis)
    }

    @Test
    fun statusLabelsMatchPlatformCodes() {
        assertEquals(ThermalStatusLevel.NONE, ThermalTransitionPolicy.statusLevel(0))
        assertEquals(ThermalStatusLevel.LIGHT, ThermalTransitionPolicy.statusLevel(1))
        assertEquals(ThermalStatusLevel.MODERATE, ThermalTransitionPolicy.statusLevel(2))
        assertEquals(ThermalStatusLevel.SEVERE, ThermalTransitionPolicy.statusLevel(3))
        assertEquals(ThermalStatusLevel.CRITICAL, ThermalTransitionPolicy.statusLevel(4))
        assertEquals(ThermalStatusLevel.EMERGENCY, ThermalTransitionPolicy.statusLevel(5))
        assertEquals(ThermalStatusLevel.SHUTDOWN, ThermalTransitionPolicy.statusLevel(6))
        assertEquals(ThermalStatusLevel.UNKNOWN, ThermalTransitionPolicy.statusLevel(99))
    }

    @Test
    fun codecRoundTripsNullsAndValues() {
        val entries = listOf(
            transition(1_000L, 0, charging = null, temperature = null, sessionStartedAt = null),
            transition(2_000L, 2, charging = false, temperature = 41.25f, sessionStartedAt = null),
            transition(3_000L, 4, charging = true, temperature = 45.5f, sessionStartedAt = 900L),
        )

        assertEquals(entries, ThermalTransitionCodec.decode(ThermalTransitionCodec.encode(entries)))
    }

    @Test
    fun codecSkipsMalformedLinesAndEmptyValues() {
        assertTrue(ThermalTransitionCodec.decode(null).isEmpty())
        assertTrue(ThermalTransitionCodec.decode("").isEmpty())
        val decoded = ThermalTransitionCodec.decode(
            listOf(
                "not-a-transition",
                "0|1|1|37.5|500|extra",
                "1000|abc|1|37.5|500",
                "-5|1|1|37.5|500",
                "1000|1|maybe|37.5|500",
                "1000|1|1||",
            ).joinToString("\n"),
        )
        assertEquals(1, decoded.size)
        assertEquals(1, decoded.single().statusCode)
        assertNull(decoded.single().batteryTemperatureCelsius)
        assertNull(decoded.single().sessionStartedAtMillis)
    }

    @Test
    fun codecCapsDecodedTimeline() {
        val lines = (1..ThermalTransitionPolicy.MAX_TRANSITIONS + 20).joinToString("\n") { index ->
            "$index|${index % 2}|1|37.5|1"
        }
        val decoded = ThermalTransitionCodec.decode(lines)
        assertEquals(ThermalTransitionPolicy.MAX_TRANSITIONS, decoded.size)
        assertEquals(
            (ThermalTransitionPolicy.MAX_TRANSITIONS + 20).toLong(),
            decoded.last().timestampMillis,
        )
    }
}
