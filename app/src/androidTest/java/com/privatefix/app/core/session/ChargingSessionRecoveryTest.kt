package com.privatefix.app.core.session

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.ActiveChargingSession
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.repositories.HistoryRepository
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device tests for the charging-session state machine: accumulation across readings,
 * source transitions, observed-only confidence, checkpoint/restore and the recovery
 * path after a process restart.
 *
 * Runs against the disposable QA database and SharedPreferences of
 * `com.privatefix.app.qa`; the release install is never instrumented.
 *
 * AndroidJUnitRunner executes in the target app process, so a test cannot literally
 * kill that process and keep reporting. A restart is simulated the only way a restart
 * can be observed from inside the process: the singleton's in-memory instance is
 * cleared ([simulateProcessDeath]) while the real checkpoint in the app's private
 * SharedPreferences file and the Room rows survive, exactly as they would after
 * `am kill` / process reclamation. The replacement tracker then loads state through
 * the production `get()`/`fromCheckpoint` path.
 */
@RunWith(AndroidJUnit4::class)
class ChargingSessionRecoveryTest {

    private lateinit var context: Context
    private lateinit var history: HistoryRepository
    private lateinit var preferences: SharedPreferences

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(
            "instrumentation must target the disposable QA package",
            "com.privatefix.app.qa",
            context.packageName,
        )
        history = HistoryRepository(context)
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        simulateProcessDeath()
        preferences.edit().clear().commit()
        runBlocking {
            history.clearSessions()
            history.clearCapacitySamples()
        }
    }

    @After
    fun tearDown() {
        simulateProcessDeath()
        preferences.edit().clear().commit()
        runBlocking {
            history.clearSessions()
            history.clearCapacitySamples()
        }
    }

    // 38: start/end accumulation, statistics and observed-only confidence.
    @Test
    fun sessionAccumulatesFromFirstToLastReading() {
        val tracker = ChargingSessionTracker.get(context)
        val start = System.currentTimeMillis() - 120_000

        tracker.feed(reading(start, percentage = 20, source = ChargingSource.AC))
        val active = awaitActive(tracker, "first sample") { it?.sampleCount == 1 }
        assertEquals(start, active.startedAtMillis)
        assertEquals(20, active.startPercentage ?: -1)
        assertEquals(ChargingSource.AC, active.source)
        assertFalse(active.observedOnly)

        tracker.feed(
            reading(
                start + 10_000,
                percentage = 21,
                source = ChargingSource.AC,
                current = -400_000,
                voltage = 4_100,
                temperature = 32f,
            ),
        )
        awaitActive(tracker, "second sample") { it?.sampleCount == 2 }

        // Unplug closes the session: the closing reading supplies the end time/percentage.
        tracker.feed(
            reading(
                start + 20_000,
                percentage = 22,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )

        val row = awaitSessionCount(1).single()
        assertEquals(start, row.startedAtMillis)
        assertEquals(start + 20_000, row.endedAtMillis)
        assertEquals(20, row.startPercentage ?: -1)
        assertEquals(22, row.endPercentage ?: -1)
        assertEquals(20_000L, row.durationMillis)
        assertEquals(ChargingSource.AC.name, row.source)
        assertFalse(row.observedOnly)
        assertEquals(-500_000, row.averageCurrentMicroAmps ?: Int.MIN_VALUE)
        assertEquals(4_000, row.minVoltageMillivolts ?: -1)
        assertEquals(4_100, row.maxVoltageMillivolts ?: -1)
        assertEquals(4_050, row.averageVoltageMillivolts ?: -1)
        assertEquals(30f, row.minTemperatureCelsius ?: Float.NaN, 0.001f)
        assertEquals(32f, row.maxTemperatureCelsius ?: Float.NaN, 0.001f)
        assertEquals(2.02f, row.averagePowerWatts ?: Float.NaN, 0.001f)
        assertEquals(2.4f, row.peakPowerWatts ?: Float.NaN, 0.001f)

        awaitCondition("active session cleared after unplug") { tracker.active.value == null }
        awaitCondition("checkpoint removed after the session was persisted") {
            checkpointRaw() == null
        }
    }

    // 38: a power-source change closes the old session and opens a new one.
    @Test
    fun sourceChangeClosesOutgoingSessionAndKeepsEachSource() {
        val tracker = ChargingSessionTracker.get(context)
        val start = System.currentTimeMillis() - 60_000

        tracker.feed(reading(start, percentage = 20, source = ChargingSource.AC))
        awaitActive(tracker, "AC session") { it?.sampleCount == 1 }

        tracker.feed(reading(start + 10_000, percentage = 21, source = ChargingSource.USB))
        val acRow = awaitSessionCount(1).single()
        assertEquals(start, acRow.startedAtMillis)
        // The AC session has no later sample, so it closes at its own last observation.
        assertEquals(start, acRow.endedAtMillis)
        assertEquals(0L, acRow.durationMillis)
        assertEquals(20, acRow.startPercentage ?: -1)
        assertEquals(20, acRow.endPercentage ?: -1)
        assertEquals(ChargingSource.AC.name, acRow.source)

        val usb = awaitActive(tracker, "USB session") { it?.source == ChargingSource.USB }
        assertEquals(start + 10_000, usb.startedAtMillis)
        assertEquals(21, usb.startPercentage ?: -1)
        assertEquals(1, usb.sampleCount)

        val usbCheckpoint = awaitCheckpoint("checkpoint rewritten for the USB session") {
            it.getString("source") == ChargingSource.USB.name &&
                it.getLong("startedAtMillis") == start + 10_000
        }
        assertEquals(21, usbCheckpoint.optInt("startPercentage"))

        tracker.feed(
            reading(
                start + 20_000,
                percentage = 22,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )

        val rows = awaitSessionCount(2)
        val usbRow = rows.single { it.source == ChargingSource.USB.name }
        assertEquals(start + 10_000, usbRow.startedAtMillis)
        assertEquals(start + 20_000, usbRow.endedAtMillis)
        assertEquals(21, usbRow.startPercentage ?: -1)
        assertEquals(22, usbRow.endPercentage ?: -1)
        assertEquals(10_000L, usbRow.durationMillis)
        assertEquals("each session must keep the source observed during it", 1, rows.count { it.source == ChargingSource.AC.name })
    }

    // 38: observed-only is decided by the visibility of the first reading.
    @Test
    fun observedOnlySessionKeepsItsConfidenceFlag() {
        val tracker = ChargingSessionTracker.get(context)
        val start = System.currentTimeMillis() - 40_000

        // Background service feed: no diagnostics UI collector is visible.
        tracker.feed(reading(start, percentage = 30, source = ChargingSource.AC, visible = false))
        assertTrue(awaitActive(tracker, "background session") { it?.sampleCount == 1 }.observedOnly)

        // A later foreground reading must not upgrade the session's confidence.
        tracker.feed(reading(start + 10_000, percentage = 31, source = ChargingSource.AC, visible = true))
        assertTrue(awaitActive(tracker, "second sample") { it?.sampleCount == 2 }.observedOnly)

        tracker.feed(
            reading(
                start + 20_000,
                percentage = 32,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )

        val row = awaitSessionCount(1).single()
        assertTrue("observed-only sessions must be labelled in history", row.observedOnly)
        assertEquals(ChargingSource.AC.name, row.source)
        assertEquals(30, row.startPercentage ?: -1)
        assertEquals(32, row.endPercentage ?: -1)
    }

    // 39 + 121: the checkpoint written before a restart restores the live session.
    @Test
    fun checkpointRestoresSessionAcrossRestart() {
        val trackerBefore = ChargingSessionTracker.get(context)
        val start = System.currentTimeMillis() - 20L * 60L * 1_000L

        trackerBefore.feed(reading(start, percentage = 20, source = ChargingSource.AC))
        awaitActive(trackerBefore, "first sample before restart") { it?.sampleCount == 1 }
        // The tracker writes its checkpoint at most every 5 minutes, so sample twice
        // across that boundary: the on-disk snapshot must then hold both samples.
        trackerBefore.feed(
            reading(
                start + 6L * 60L * 1_000L,
                percentage = 21,
                source = ChargingSource.AC,
                current = -400_000,
                voltage = 4_100,
                temperature = 32f,
            ),
        )
        awaitActive(trackerBefore, "two samples before restart") { it?.sampleCount == 2 }

        val checkpointRaw = checkpointRaw()
        assertNotNull("a live session must leave a checkpoint on disk", checkpointRaw)
        val checkpoint = JSONObject(checkpointRaw!!)
        assertEquals(start, checkpoint.getLong("startedAtMillis"))
        assertEquals(ChargingSource.AC.name, checkpoint.getString("source"))
        assertEquals(2, checkpoint.getInt("sampleCount"))
        assertEquals(start + 6L * 60L * 1_000L, checkpoint.getLong("lastTimestamp"))

        // Process death: all in-memory tracker state is gone; disk state remains.
        simulateProcessDeath()
        val trackerAfter = ChargingSessionTracker.get(context)
        assertNull("a restarted tracker starts with no in-memory session", trackerAfter.active.value)

        // First reading after the restart resumes the same session from the checkpoint.
        trackerAfter.feed(
            reading(
                start + 6L * 60L * 1_000L + 10_000,
                percentage = 22,
                source = ChargingSource.AC,
                current = -500_000,
                voltage = 4_100,
                temperature = 31f,
            ),
        )
        val restored = awaitActive(trackerAfter, "restored session") { it?.sampleCount == 3 }
        assertEquals("the session start must survive the restart", start, restored.startedAtMillis)
        assertEquals(20, restored.startPercentage ?: -1)
        assertEquals(ChargingSource.AC, restored.source)
        assertFalse(restored.observedOnly)

        trackerAfter.feed(
            reading(
                start + 6L * 60L * 1_000L + 20_000,
                percentage = 23,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )

        val row = awaitSessionCount(1).single()
        assertEquals(start, row.startedAtMillis)
        assertEquals(start + 6L * 60L * 1_000L + 20_000, row.endedAtMillis)
        assertEquals(6L * 60L * 1_000L + 20_000, row.durationMillis)
        assertEquals(20, row.startPercentage ?: -1)
        assertEquals(23, row.endPercentage ?: -1)
        assertEquals(ChargingSource.AC.name, row.source)
        assertFalse(row.observedOnly)
        // Statistics from the pre-restart samples are included, not just post-restart ones.
        assertEquals(-500_000, row.averageCurrentMicroAmps ?: Int.MIN_VALUE)
        assertEquals(4_000, row.minVoltageMillivolts ?: -1)
        assertEquals(4_100, row.maxVoltageMillivolts ?: -1)
        assertEquals(4_066, row.averageVoltageMillivolts ?: -1)
        assertEquals(2.03f, row.averagePowerWatts ?: Float.NaN, 0.001f)
        assertEquals(2.4f, row.peakPowerWatts ?: Float.NaN, 0.001f)
        awaitCondition("checkpoint removed after the recovered session was persisted") {
            checkpointRaw() == null
        }
    }

    // 39: a checkpoint older than the recovery window is closed as its own session.
    @Test
    fun staleCheckpointClosesOldSessionAndStartsNew() {
        val start = System.currentTimeMillis() - 26L * 60L * 60L * 1_000L
        val lastSampleAt = start + 6L * 60L * 1_000L
        val trackerBefore = ChargingSessionTracker.get(context)
        trackerBefore.feed(reading(start, percentage = 20, source = ChargingSource.AC))
        awaitActive(trackerBefore, "first sample before the gap") { it?.sampleCount == 1 }
        // Cross the 5 minute checkpoint interval so the snapshot holds both samples.
        trackerBefore.feed(reading(lastSampleAt, percentage = 21, source = ChargingSource.AC))
        awaitActive(trackerBefore, "samples before the gap") { it?.sampleCount == 2 }
        assertEquals(2, JSONObject(checkpointRaw()!!).getInt("sampleCount"))

        simulateProcessDeath()
        val trackerAfter = ChargingSessionTracker.get(context)
        // 25 h after the stale session started, i.e. past the 24 h recovery gap.
        val resumedAt = start + 25L * 60L * 60L * 1_000L
        trackerAfter.feed(reading(resumedAt, percentage = 40, source = ChargingSource.AC))

        val staleRow = awaitSessionCount(1).single()
        assertEquals(start, staleRow.startedAtMillis)
        assertEquals(lastSampleAt, staleRow.endedAtMillis)
        assertEquals(6L * 60L * 1_000L, staleRow.durationMillis)
        assertEquals(21, staleRow.endPercentage ?: -1)
        assertEquals(ChargingSource.AC.name, staleRow.source)

        val fresh = awaitActive(trackerAfter, "new session after the stale gap") {
            it?.startedAtMillis == resumedAt
        }
        assertEquals(40, fresh.startPercentage ?: -1)
        assertEquals(1, fresh.sampleCount)

        val rewritten = awaitCheckpoint("checkpoint rewritten for the new session") {
            it.getLong("startedAtMillis") == resumedAt
        }
        assertEquals(40, rewritten.optInt("startPercentage"))

        trackerAfter.feed(
            reading(
                resumedAt + 10_000,
                percentage = 41,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )
        val rows = awaitSessionCount(2)
        val newRow = rows.single { it.startedAtMillis == resumedAt }
        assertEquals(resumedAt + 10_000, newRow.endedAtMillis)
        assertEquals(10_000L, newRow.durationMillis)
        assertEquals(41, newRow.endPercentage ?: -1)
    }

    // 40: a crash after the Room insert but before the checkpoint clear must not
    // duplicate the session on the next start, and the committed row must keep its
    // source and observed-only confidence.
    @Test
    fun crashBetweenInsertAndCheckpointClearDoesNotDuplicateSession() {
        val tracker = ChargingSessionTracker.get(context)
        val start = System.currentTimeMillis() - 120_000
        tracker.feed(reading(start, percentage = 20, source = ChargingSource.AC, visible = false))
        awaitActive(tracker, "first sample before the crash") { it?.sampleCount == 1 }
        tracker.feed(reading(start + 10_000, percentage = 21, source = ChargingSource.AC, visible = false))
        awaitActive(tracker, "samples before the crash") { it?.sampleCount == 2 }

        val checkpointRaw = checkpointRaw()
        assertNotNull("precondition: the live session is checkpointed", checkpointRaw)

        // Complete the session normally: this is the Room insert.
        tracker.feed(
            reading(
                start + 20_000,
                percentage = 22,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )
        val committed = awaitSessionCount(1).single()
        awaitCondition("precondition: the checkpoint was cleared after the insert") {
            checkpointRaw() == null
        }
        assertEquals(ChargingSource.AC.name, committed.source)
        assertTrue(committed.observedOnly)

        // Crash window: the insert above is durable, but the checkpoint clear never
        // reached disk (process died in between). Restore the pre-clear checkpoint.
        preferences.edit().putString(CHECKPOINT_KEY, checkpointRaw).commit()
        simulateProcessDeath()

        // Next process start while the device is still unplugged replays the session.
        val restarted = ChargingSessionTracker.get(context)
        restarted.feed(
            reading(
                start + 30_000,
                percentage = 22,
                source = ChargingSource.NONE,
                status = BatteryStatus.DISCHARGING,
                current = null,
                voltage = null,
                temperature = null,
            ),
        )
        awaitCondition("replayed session settled") { checkpointRaw() == null }

        val rows = sessions().filter { it.startedAtMillis == start }
        // Source and confidence must be preserved whatever the outcome of the replay.
        assertTrue(
            "the committed session must keep its charging source and observed-only flag",
            rows.isNotEmpty() && rows.all { it.source == ChargingSource.AC.name && it.observedOnly },
        )
        assertEquals(
            "a crash between the Room insert and the checkpoint clear must not record the session twice",
            1,
            rows.size,
        )
    }

    private fun reading(
        timestampMillis: Long,
        percentage: Int?,
        source: ChargingSource,
        status: BatteryStatus =
            if (source == ChargingSource.NONE) BatteryStatus.DISCHARGING else BatteryStatus.CHARGING,
        current: Int? = -600_000,
        voltage: Int? = 4_000,
        temperature: Float? = 30f,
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

    private fun sessions(): List<ChargingSessionEntity> = runBlocking { history.allSessions() }

    private fun checkpointRaw(): String? = preferences.getString(CHECKPOINT_KEY, null)

    private fun awaitSessionCount(expected: Int, timeoutMillis: Long = 8_000): List<ChargingSessionEntity> =
        await("$expected persisted charging session(s)", timeoutMillis) {
            history.allSessions().takeIf { it.size == expected }
        }

    private fun awaitActive(
        tracker: ChargingSessionTracker,
        message: String,
        timeoutMillis: Long = 8_000,
        predicate: (ActiveChargingSession?) -> Boolean,
    ): ActiveChargingSession =
        await("active session: $message", timeoutMillis) {
            tracker.active.value?.takeIf(predicate)
        }

    private fun awaitCheckpoint(
        message: String,
        timeoutMillis: Long = 8_000,
        predicate: (JSONObject) -> Boolean,
    ): JSONObject =
        await("checkpoint: $message", timeoutMillis) {
            val raw = checkpointRaw() ?: return@await null
            JSONObject(raw).takeIf(predicate)
        }

    private fun awaitCondition(
        message: String,
        timeoutMillis: Long = 8_000,
        condition: suspend () -> Boolean,
    ) {
        await("condition: $message", timeoutMillis) { if (condition()) Unit else null }
    }

    private fun <T : Any> await(
        message: String,
        timeoutMillis: Long,
        block: suspend () -> T?,
    ): T =
        try {
            runBlocking {
                withTimeout(timeoutMillis) {
                    var value = block()
                    while (value == null) {
                        delay(20)
                        value = block()
                    }
                    value!!
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw AssertionError("Timed out after $timeoutMillis ms waiting for $message", timeout)
        }

    /**
     * Emulates a process death for [ChargingSessionTracker]: the singleton reference is
     * dropped, so every in-memory field (accumulator, checkpointLoaded,
     * lastCheckpointWriteMillis) is unreachable, while the SharedPreferences file and
     * the database stay on disk.
     */
    private fun simulateProcessDeath() {
        val instanceField = ChargingSessionTracker::class.java.getDeclaredField("instance")
        instanceField.isAccessible = true
        instanceField.set(null, null)
    }

    private companion object {
        // The production checkpoint location; asserted here as the real on-disk path
        // rather than a test-only stand-in.
        private const val PREFERENCES_NAME = "charging_session_recovery"
        private const val CHECKPOINT_KEY = "active_session_checkpoint"
    }
}
