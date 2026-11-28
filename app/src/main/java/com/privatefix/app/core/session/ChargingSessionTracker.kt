package com.privatefix.app.core.session

import android.content.Context
import com.privatefix.app.core.notifications.NotificationCenter
import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.ActiveChargingSession
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.signedBatteryPowerWatts
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.estimateFullChargeCapacityMah
import com.privatefix.app.domain.hasUsableChargeWindow
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SessionReading(
    val timestampMillis: Long,
    val percentage: Int?,
    val currentMicroAmps: Int?,
    val voltageMillivolts: Int?,
    val temperatureCelsius: Float?,
    val status: BatteryStatus,
    val source: ChargingSource,
    val chargeCounterMicroAmpHours: Long?,
    val visible: Boolean,
)

/**
 * One process-wide charging-session recorder. The Activity collector and the
 * foreground service feed the same accumulator, preventing duplicate session rows
 * and allowing sessions to survive while the UI is closed.
 */
class ChargingSessionTracker private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val repository = HistoryRepository(appContext)
    private val settings = SettingsRepository(appContext)
    private val notifications = NotificationCenter(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val recoveryPreferences = appContext.getSharedPreferences(RECOVERY_PREFERENCES, Context.MODE_PRIVATE)
    private var checkpointLoaded = false
    private var lastCheckpointWriteMillis = 0L
    private var accumulator: Accumulator? = null
    private val _active = MutableStateFlow<ActiveChargingSession?>(null)
    val active: StateFlow<ActiveChargingSession?> = _active.asStateFlow()

    fun feed(reading: SessionReading) {
        scope.launch {
            mutex.withLock {
                if (!checkpointLoaded) {
                    val checkpoint = recoveryPreferences.getString(RECOVERY_KEY, null)
                    accumulator = checkpoint?.let(Accumulator::fromCheckpoint)
                    if (checkpoint != null && accumulator == null) clearCheckpoint()
                    lastCheckpointWriteMillis = accumulator?.lastTimestamp ?: 0L
                    checkpointLoaded = true
                }

                val powered = reading.source != ChargingSource.NONE &&
                    reading.source != ChargingSource.UNKNOWN
                var current = accumulator
                val stale = current != null &&
                    reading.timestampMillis - current.lastTimestamp > MAX_RECOVERY_GAP_MILLIS
                val sourceChanged = powered && current != null && current.source != reading.source
                if (current != null && (stale || sourceChanged)) {
                    val saved = runCatching { persist(current, reading = null) }.isSuccess
                    if (!saved) {
                        _active.value = current.toUi()
                        return@withLock
                    }
                    clearCheckpoint()
                    accumulator = null
                    _active.value = null
                    current = null
                }

                if (powered) {
                    val activeAccumulator = current ?: Accumulator(
                        startedAtMillis = reading.timestampMillis,
                        startPercentage = reading.percentage,
                        source = reading.source,
                        observedOnly = !reading.visible,
                    ).also { accumulator = it }
                    if (activeAccumulator.add(reading)) {
                        saveCheckpointIfDue(activeAccumulator, reading.timestampMillis)
                    }
                    _active.value = activeAccumulator.toUi()
                } else if (current != null) {
                    if (runCatching { persist(current, reading) }.isSuccess) {
                        accumulator = null
                        _active.value = null
                        clearCheckpoint()
                    } else {
                        _active.value = current.toUi()
                    }
                }
            }
        }
    }

    private fun saveCheckpointIfDue(accumulator: Accumulator, nowMillis: Long) {
        if (nowMillis - lastCheckpointWriteMillis < CHECKPOINT_INTERVAL_MILLIS) return
        val saved = recoveryPreferences.edit()
            .putString(RECOVERY_KEY, accumulator.toCheckpoint())
            .commit()
        if (saved) lastCheckpointWriteMillis = nowMillis
    }

    private fun clearCheckpoint() {
        recoveryPreferences.edit().remove(RECOVERY_KEY).commit()
        lastCheckpointWriteMillis = 0L
    }

    private suspend fun persist(accumulator: Accumulator, reading: SessionReading?) {
        val endedAtMillis = reading?.timestampMillis ?: accumulator.lastTimestamp
        val endPercentage = reading?.percentage ?: accumulator.lastPercentage
        val completed = accumulator.toEntity(endedAtMillis, endPercentage)
        repository.insertSessionIfAbsent(completed)
        if (reading == null) return

        val startPercentage = accumulator.startPercentage
        val capacity = estimateFullChargeCapacityMah(
            com.privatefix.app.data.models.BatteryInfo(
                percentage = reading.percentage,
                temperatureCelsius = reading.temperatureCelsius?.toDouble(),
                status = reading.status,
                chargingSource = reading.source,
                health = com.privatefix.app.data.models.BatteryHealth.UNKNOWN,
                voltageMillivolts = reading.voltageMillivolts,
                currentMicroAmps = reading.currentMicroAmps,
                chargeCounterMicroAmpHours = reading.chargeCounterMicroAmpHours,
                energyCounterNanoWattHours = null,
            ),
        )
        val percentage = reading.percentage
        val counter = reading.chargeCounterMicroAmpHours
        if (percentage != null && counter != null && capacity != null &&
            hasUsableChargeWindow(startPercentage, percentage)
        ) {
            repository.insertCapacitySample(
                BatteryCapacitySampleEntity(
                    timestampMillis = reading.timestampMillis,
                    percentage = percentage,
                    chargeCounterMicroAmpHours = counter,
                    estimatedFullCapacityMah = capacity,
                    method = "charge_counter_at_session_end",
                ),
            )
        }
        if (runCatching { settings.notificationsEnabled.first() }.getOrDefault(false)) {
            notifications.notifyChargingSession(completed.durationMillis)
        }
    }

    private class Accumulator(
        val startedAtMillis: Long,
        val startPercentage: Int?,
        val source: ChargingSource,
        val observedOnly: Boolean,
    ) {
        private var sampleCount = 0
        private var currentSum = 0L
        private var currentCount = 0
        private var minVoltage = Int.MAX_VALUE
        private var maxVoltage = Int.MIN_VALUE
        private var voltageSum = 0L
        private var voltageCount = 0
        private var minTemperature = Float.MAX_VALUE
        private var maxTemperature = -Float.MAX_VALUE
        private var temperatureCount = 0
        private var powerSum = 0.0
        private var powerCount = 0
        private var peakPower = 0f
        var lastTimestamp: Long = 0L
            private set
        var lastPercentage: Int? = null
            private set

        fun add(reading: SessionReading): Boolean {
            if (lastTimestamp > 0 && reading.timestampMillis - lastTimestamp < SAMPLE_INTERVAL_MILLIS) return false
            lastTimestamp = reading.timestampMillis
            lastPercentage = reading.percentage
            sampleCount++
            reading.currentMicroAmps?.let { currentSum += it; currentCount++ }
            reading.voltageMillivolts?.let {
                minVoltage = minOf(minVoltage, it); maxVoltage = maxOf(maxVoltage, it)
                voltageSum += it; voltageCount++
            }
            reading.temperatureCelsius?.let {
                minTemperature = minOf(minTemperature, it)
                maxTemperature = maxOf(maxTemperature, it)
                temperatureCount++
            }
            signedBatteryPowerWatts(reading.currentMicroAmps, reading.voltageMillivolts, reading.status)?.let {
                powerSum += it
                powerCount++
                peakPower = maxOf(peakPower, it.toFloat())
            }
            return true
        }

        fun toUi() = ActiveChargingSession(
            startedAtMillis = startedAtMillis,
            startPercentage = startPercentage,
            source = source,
            observedOnly = observedOnly,
            sampleCount = sampleCount,
            averagePowerWatts = if (powerCount > 0) (powerSum / powerCount).toFloat() else null,
            maximumTemperatureCelsius = if (temperatureCount > 0) maxTemperature else null,
        )

        fun toEntity(endedAtMillis: Long, endPercentage: Int?) = ChargingSessionEntity(
            startedAtMillis = startedAtMillis,
            endedAtMillis = endedAtMillis,
            startPercentage = startPercentage,
            endPercentage = endPercentage,
            durationMillis = (endedAtMillis - startedAtMillis).coerceAtLeast(0L),
            source = source.name,
            averageCurrentMicroAmps = if (currentCount > 0) (currentSum / currentCount).toInt() else null,
            minVoltageMillivolts = if (voltageCount > 0) minVoltage else null,
            maxVoltageMillivolts = if (voltageCount > 0) maxVoltage else null,
            averageVoltageMillivolts = if (voltageCount > 0) (voltageSum / voltageCount).toInt() else null,
            minTemperatureCelsius = if (temperatureCount > 0) minTemperature else null,
            maxTemperatureCelsius = if (temperatureCount > 0) maxTemperature else null,
            averagePowerWatts = if (powerCount > 0) (powerSum / powerCount).toFloat() else null,
            peakPowerWatts = if (powerCount > 0) peakPower else null,
            observedOnly = observedOnly,
        )

        fun toCheckpoint(): String = JSONObject().apply {
            put("startedAtMillis", startedAtMillis)
            put("startPercentage", startPercentage ?: JSONObject.NULL)
            put("source", source.name)
            put("observedOnly", observedOnly)
            put("sampleCount", sampleCount)
            put("currentSum", currentSum)
            put("currentCount", currentCount)
            put("minVoltage", minVoltage)
            put("maxVoltage", maxVoltage)
            put("voltageSum", voltageSum)
            put("voltageCount", voltageCount)
            put("minTemperature", minTemperature.takeIf { temperatureCount > 0 } ?: JSONObject.NULL)
            put("maxTemperature", maxTemperature.takeIf { temperatureCount > 0 } ?: JSONObject.NULL)
            put("temperatureCount", temperatureCount)
            put("powerSum", powerSum)
            put("powerCount", powerCount)
            put("peakPower", peakPower)
            put("lastTimestamp", lastTimestamp)
            put("lastPercentage", lastPercentage ?: JSONObject.NULL)
        }.toString()

        companion object {
            fun fromCheckpoint(serialized: String): Accumulator? = runCatching {
                val json = JSONObject(serialized)
                val source = ChargingSource.valueOf(json.getString("source"))
                require(source != ChargingSource.NONE && source != ChargingSource.UNKNOWN)
                val session = Accumulator(
                    startedAtMillis = json.getLong("startedAtMillis"),
                    startPercentage = json.optIntOrNull("startPercentage"),
                    source = source,
                    observedOnly = json.optBoolean("observedOnly"),
                )
                session.sampleCount = json.getInt("sampleCount").coerceAtLeast(0)
                session.currentSum = json.getLong("currentSum")
                session.currentCount = json.getInt("currentCount").coerceAtLeast(0)
                session.minVoltage = json.getInt("minVoltage")
                session.maxVoltage = json.getInt("maxVoltage")
                session.voltageSum = json.getLong("voltageSum")
                session.voltageCount = json.getInt("voltageCount").coerceAtLeast(0)
                session.temperatureCount = json.getInt("temperatureCount").coerceAtLeast(0)
                if (session.temperatureCount > 0) {
                    session.minTemperature = json.getDouble("minTemperature").toFloat()
                    session.maxTemperature = json.getDouble("maxTemperature").toFloat()
                }
                session.powerSum = json.getDouble("powerSum")
                session.powerCount = json.getInt("powerCount").coerceAtLeast(0)
                session.peakPower = json.getDouble("peakPower").toFloat()
                session.lastTimestamp = json.getLong("lastTimestamp")
                session.lastPercentage = json.optIntOrNull("lastPercentage")
                require(session.startedAtMillis > 0 && session.lastTimestamp >= session.startedAtMillis)
                session
            }.getOrNull()
        }
    }


    companion object {
        private const val RECOVERY_PREFERENCES = "charging_session_recovery"
        private const val RECOVERY_KEY = "active_session_checkpoint"
        private const val CHECKPOINT_INTERVAL_MILLIS = 5L * 60L * 1000L
        private const val MAX_RECOVERY_GAP_MILLIS = 24L * 60L * 60L * 1000L
        private const val SAMPLE_INTERVAL_MILLIS = 4_000L

        @Volatile
        private var instance: ChargingSessionTracker? = null

        fun get(context: Context): ChargingSessionTracker =
            instance ?: synchronized(this) {
                instance ?: ChargingSessionTracker(context).also { instance = it }
            }
    }

}

private fun JSONObject.optIntOrNull(name: String): Int? =
    if (isNull(name) || !has(name)) null else optInt(name)

/** Process-level foreground flag used to mark sessions observed in the background. */
object AppVisibility {
    @Volatile
    var foregroundCount: Int = 0
    val isVisible: Boolean get() = foregroundCount > 0
}
