package com.privatefix.app.core.session

import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.ActiveChargingSession
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

/**
 * JVM-level contract tests for the charging-session accumulator and its on-disk
 * checkpoint.
 *
 * `ChargingSessionTracker`'s constructor needs an Android `Context`, so the surrounding
 * feed/save/clear flow is exercised on device in `ChargingSessionRecoveryTest`. The
 * accumulator and the checkpoint codec are context-free, but the tracker keeps them
 * private; this suite reaches them reflectively instead of adding a test-only
 * production seam. That also pins the serialized checkpoint format: a field rename
 * would silently discard every in-flight session after a process restart, so the
 * round trip is worth asserting explicitly.
 */
class ChargingSessionTrackerTest {

    @Test
    fun checkpointRoundTripPreservesAccumulatedStatistics() {
        val start = 1_700_000_000_000L
        val accumulator = newAccumulator(
            startedAtMillis = start,
            startPercentage = 20,
            source = ChargingSource.AC,
            observedOnly = true,
        )
        assertTrue(add(accumulator, reading(start, percentage = 20)))
        assertTrue(add(accumulator, reading(start + 10_000, percentage = 21, current = -400_000, voltage = 4_100, temperature = 32f)))

        val checkpoint = toCheckpoint(accumulator)
        val restored = fromCheckpoint(checkpoint)
        assertNotNull("a well-formed checkpoint must be restored", restored)

        // The restore carries the last observation forward so the next feed can still
        // detect a stale session or a source change.
        assertEquals(start + 10_000, lastTimestamp(restored!!))
        assertEquals(21, lastPercentage(restored) ?: -1)

        val entity = toEntity(restored, endedAtMillis = start + 20_000, endPercentage = 22)
        assertEquals(start, entity.startedAtMillis)
        assertEquals(20, entity.startPercentage ?: -1)
        assertEquals(22, entity.endPercentage ?: -1)
        assertEquals(20_000L, entity.durationMillis)
        assertEquals(ChargingSource.AC.name, entity.source)
        assertTrue("observed-only confidence must survive the checkpoint", entity.observedOnly)
        assertEquals(-500_000, entity.averageCurrentMicroAmps ?: Int.MIN_VALUE)
        assertEquals(4_000, entity.minVoltageMillivolts ?: -1)
        assertEquals(4_100, entity.maxVoltageMillivolts ?: -1)
        assertEquals(4_050, entity.averageVoltageMillivolts ?: -1)
        assertEquals(30f, entity.minTemperatureCelsius!!, 0.001f)
        assertEquals(32f, entity.maxTemperatureCelsius!!, 0.001f)
        assertEquals(2.02f, entity.averagePowerWatts!!, 0.001f)
        assertEquals(2.4f, entity.peakPowerWatts!!, 0.001f)

        val ui = toUi(restored)
        assertEquals(2, ui.sampleCount)
        assertEquals(ChargingSource.AC, ui.source)
        assertTrue(ui.observedOnly)
        assertEquals(2.02f, ui.averagePowerWatts!!, 0.001f)
        assertEquals(32f, ui.maximumTemperatureCelsius!!, 0.001f)
    }

    @Test
    fun checkpointRestoresNullStartPercentageAndStartTime() {
        val start = 1_700_000_500_000L
        val accumulator = newAccumulator(start, startPercentage = null, source = ChargingSource.USB, observedOnly = false)
        assertTrue(add(accumulator, reading(start, percentage = null)))

        val restored = fromCheckpoint(toCheckpoint(accumulator))!!
        // A reading can omit the percentage; the session still needs a usable start.
        val entity = toEntity(restored, endedAtMillis = start, endPercentage = null)
        assertNull(entity.startPercentage)
        assertNull(entity.endPercentage)
        assertEquals(start, entity.startedAtMillis)
        assertEquals(0L, entity.durationMillis)
        assertEquals(ChargingSource.USB.name, entity.source)
        assertFalse(entity.observedOnly)
    }

    @Test
    fun observedOnlyIsFixedAtSessionStartNoMatterHowSamplesArrive() {
        // The flag marks a session the app saw without a visible diagnostics collector.
        // Later foreground samples must not retroactively upgrade its confidence.
        val start = 1_700_001_000_000L
        val background = newAccumulator(start, 40, ChargingSource.WIRELESS, observedOnly = true)
        add(background, reading(start, percentage = 40, visible = true))
        add(background, reading(start + 10_000, percentage = 41, visible = true))
        assertTrue(toEntity(background, start + 20_000, 42).observedOnly)

        val foreground = newAccumulator(start, 40, ChargingSource.WIRELESS, observedOnly = false)
        add(foreground, reading(start, percentage = 40, visible = false))
        assertFalse(toEntity(foreground, start + 10_000, 41).observedOnly)
    }

    @Test
    fun checkpointRejectsCorruptOrUnsupportedPayloads() {
        assertNull(fromCheckpoint(""))
        assertNull(fromCheckpoint("{not json"))
        assertNull(fromCheckpoint("[]"))

        // A session checkpoint is only meaningful for a real power source.
        assertNull(fromCheckpoint(validCheckpointJson().put("source", ChargingSource.NONE.name).toString()))
        assertNull(fromCheckpoint(validCheckpointJson().put("source", ChargingSource.UNKNOWN.name).toString()))
        // An unknown enum value would come from a downgrade; treat it as corrupt.
        assertNull(fromCheckpoint(validCheckpointJson().put("source", "SOLAR").toString()))
        // The checkpoint must be internally consistent: the last sample cannot predate the start.
        assertNull(fromCheckpoint(validCheckpointJson().put("lastTimestamp", 999L).toString()))
        assertNull(fromCheckpoint(validCheckpointJson().apply { remove("startedAtMillis") }.toString()))
        assertNull(fromCheckpoint(validCheckpointJson().put("startedAtMillis", 0L).toString()))
    }

    @Test
    fun samplesInsideTheThrottleWindowDoNotInflateTheSession() {
        val start = 1_700_002_000_000L
        val accumulator = newAccumulator(start, 10, ChargingSource.AC, observedOnly = false)
        assertTrue(add(accumulator, reading(start, percentage = 10)))

        // Devices emit ACTION_BATTERY_CHANGED far more often than the 4 s sampling floor.
        assertFalse(add(accumulator, reading(start + 3_999, percentage = 11, current = -1_000_000)))
        assertEquals("the rejected sample must not move the session cursor", start, lastTimestamp(accumulator))
        assertEquals(10, lastPercentage(accumulator) ?: -1)

        assertTrue(add(accumulator, reading(start + 4_000, percentage = 11)))
        assertEquals(start + 4_000, lastTimestamp(accumulator))
        assertEquals(2, toUi(accumulator).sampleCount)
    }

    @Test
    fun entityNeverReportsNegativeDuration() {
        val start = 1_700_003_000_000L
        val accumulator = newAccumulator(start, 50, ChargingSource.AC, observedOnly = false)
        add(accumulator, reading(start, percentage = 50))
        // A clock correction can move the closing reading before the start.
        assertEquals(0, toEntity(accumulator, start - 5_000, 49).durationMillis)
    }

    // The checkpoint carries these values; malformed payloads are rejected rather than
    // restored into a half-initialized accumulator.
    private fun validCheckpointJson(): JSONObject = JSONObject()
        .put("startedAtMillis", 1_700_004_000_000L)
        .put("startPercentage", 30)
        .put("source", ChargingSource.AC.name)
        .put("observedOnly", false)
        .put("sampleCount", 1)
        .put("currentSum", -500_000L)
        .put("currentCount", 1)
        .put("minVoltage", 4_000)
        .put("maxVoltage", 4_000)
        .put("voltageSum", 4_000L)
        .put("voltageCount", 1)
        .put("minTemperature", 30.0)
        .put("maxTemperature", 30.0)
        .put("temperatureCount", 1)
        .put("powerSum", 2.0)
        .put("powerCount", 1)
        .put("peakPower", 2.0)
        .put("lastTimestamp", 1_700_004_010_000L)
        .put("lastPercentage", 31)

    private fun reading(
        timestampMillis: Long,
        percentage: Int?,
        current: Int? = -600_000,
        voltage: Int? = 4_000,
        temperature: Float? = 30f,
        status: BatteryStatus = BatteryStatus.CHARGING,
        source: ChargingSource = ChargingSource.AC,
        visible: Boolean = true,
    ) = SessionReading(
        timestampMillis = timestampMillis,
        percentage = percentage,
        currentMicroAmps = current,
        voltageMillivolts = voltage,
        temperatureCelsius = temperature,
        status = status,
        source = source,
        chargeCounterMicroAmpHours = null,
        visible = visible,
    )

    private fun newAccumulator(
        startedAtMillis: Long,
        startPercentage: Int?,
        source: ChargingSource,
        observedOnly: Boolean,
    ): Any = ACCUMULATOR_CONSTRUCTOR.newInstance(startedAtMillis, startPercentage, source, observedOnly)

    private fun add(accumulator: Any, reading: SessionReading): Boolean =
        ADD_METHOD.invoke(accumulator, reading) as Boolean

    private fun toCheckpoint(accumulator: Any): String =
        TO_CHECKPOINT_METHOD.invoke(accumulator) as String

    private fun fromCheckpoint(serialized: String): Any? = FROM_CHECKPOINT_METHOD.invoke(COMPANION, serialized)

    private fun toEntity(accumulator: Any, endedAtMillis: Long, endPercentage: Int?): ChargingSessionEntity =
        TO_ENTITY_METHOD.invoke(accumulator, endedAtMillis, endPercentage) as ChargingSessionEntity

    private fun toUi(accumulator: Any): ActiveChargingSession =
        TO_UI_METHOD.invoke(accumulator) as ActiveChargingSession

    private fun lastTimestamp(accumulator: Any): Long =
        LAST_TIMESTAMP_METHOD.invoke(accumulator) as Long

    private fun lastPercentage(accumulator: Any): Int? =
        LAST_PERCENTAGE_METHOD.invoke(accumulator) as Int?

    private companion object {
        private const val ACCUMULATOR_CLASS_NAME =
            "com.privatefix.app.core.session.ChargingSessionTracker\$Accumulator"

        private val ACCUMULATOR_CLASS: Class<*> = Class.forName(ACCUMULATOR_CLASS_NAME)
        private val ACCUMULATOR_CONSTRUCTOR = ACCUMULATOR_CLASS.getDeclaredConstructor(
            Long::class.javaPrimitiveType,
            Integer::class.java,
            ChargingSource::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }

        private val COMPANION: Any = requireNotNull(
            ACCUMULATOR_CLASS.getDeclaredField("Companion").apply { isAccessible = true }.get(null),
        )

        private val FROM_CHECKPOINT_METHOD: Method =
            COMPANION.javaClass.getDeclaredMethod("fromCheckpoint", String::class.java).apply {
                isAccessible = true
            }

        private val ADD_METHOD: Method =
            ACCUMULATOR_CLASS.getDeclaredMethod("add", SessionReading::class.java).apply {
                isAccessible = true
            }

        private val TO_CHECKPOINT_METHOD: Method =
            ACCUMULATOR_CLASS.getDeclaredMethod("toCheckpoint").apply { isAccessible = true }

        private val TO_ENTITY_METHOD: Method = ACCUMULATOR_CLASS.getDeclaredMethod(
            "toEntity",
            Long::class.javaPrimitiveType,
            Integer::class.java,
        ).apply { isAccessible = true }

        private val TO_UI_METHOD: Method =
            ACCUMULATOR_CLASS.getDeclaredMethod("toUi").apply { isAccessible = true }

        private val LAST_TIMESTAMP_METHOD: Method =
            ACCUMULATOR_CLASS.getDeclaredMethod("getLastTimestamp").apply { isAccessible = true }

        private val LAST_PERCENTAGE_METHOD: Method =
            ACCUMULATOR_CLASS.getDeclaredMethod("getLastPercentage").apply { isAccessible = true }
    }
}
