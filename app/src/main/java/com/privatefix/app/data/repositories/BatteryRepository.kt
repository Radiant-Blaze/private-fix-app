package com.privatefix.app.data.repositories

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.privatefix.app.data.models.BatteryCapacityLevel
import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.domain.batteryCapabilities
import com.privatefix.app.domain.capacityLevelFromRaw
import com.privatefix.app.domain.shouldReadCapacityLevel
import com.privatefix.app.domain.shouldReadCycleCount
import com.privatefix.app.domain.usableCycleCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Streams ACTION_BATTERY_CHANGED while the UI is collecting. The receiver is
 * unregistered as soon as collection stops, so the app has no background listener.
 */
class BatteryRepository(private val context: Context) {

    private val batteryManager: BatteryManager? =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    /**
     * Instantaneous current from the public BatteryManager property. Unsupported
     * devices return null (or zero), and the UI must then show power as unavailable.
     */
    fun readCurrentNowMicroAmps(): Int? = readCurrentNow(batteryManager)

    /** One-shot sticky read for audit snapshots; no receiver stays registered. */
    fun readBatteryInfo(): BatteryInfo? = runCatching {
        context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )?.toBatteryInfo(batteryManager)
    }.getOrNull()

    @Suppress("UnspecifiedRegisterReceiverFlag")
    fun observeBatteryInfo(): Flow<BatteryInfo> = callbackFlow {
        // The receiver runs on the main thread and each BatteryManager property read is
        // a binder call. Convert off the main thread so battery broadcasts never block
        // the frame being drawn.
        val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                    val snapshot = Intent(intent)
                    workScope.launch {
                        runCatching { trySend(snapshot.toBatteryInfo(batteryManager)) }
                    }
                }
            }
        }

        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val stickyIntent = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }.getOrNull()

        workScope.launch {
            runCatching {
                trySend(stickyIntent?.toBatteryInfo(batteryManager) ?: fallbackReading(batteryManager))
            }
        }

        awaitClose {
            workScope.cancel()
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
        .distinctUntilChanged()
        .catch { emit(BatteryInfo.Unavailable) }

    private fun readCurrentNow(manager: BatteryManager?): Int? = runCatching {
        manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }

    private fun readChargeCounter(manager: BatteryManager?): Long? = runCatching {
        manager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
    }.getOrNull()?.takeIf { it > 10_000L }

    private fun readEnergyCounter(manager: BatteryManager?): Long? = runCatching {
        manager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
    }.getOrNull()?.takeIf { it > 0L }

    /**
     * `EXTRA_CYCLE_COUNT` is public from API 34 but vendor-supplied. Only a present,
     * non-negative extra becomes a value; absence and sentinels stay null.
     */
    private fun readCycleCount(intent: Intent?): Int? {
        if (intent == null || !shouldReadCycleCount(Build.VERSION.SDK_INT)) return null
        if (!intent.hasExtra(BatteryManager.EXTRA_CYCLE_COUNT)) return null
        return usableCycleCount(intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1))
    }

    /** `EXTRA_CAPACITY_LEVEL` is public from API 36; -1 and 0 remain unavailable. */
    private fun readCapacityLevel(intent: Intent?): BatteryCapacityLevel? {
        if (intent == null || !shouldReadCapacityLevel(Build.VERSION.SDK_INT)) return null
        if (!intent.hasExtra(BatteryManager.EXTRA_CAPACITY_LEVEL)) return null
        return capacityLevelFromRaw(intent.getIntExtra(BatteryManager.EXTRA_CAPACITY_LEVEL, -1))
    }

    private fun fallbackReading(manager: BatteryManager?): BatteryInfo {
        val capacity = runCatching {
            manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }.getOrNull()

        return BatteryInfo.Unavailable.copy(
            percentage = capacity?.takeIf { it in 0..100 },
            currentMicroAmps = readCurrentNow(manager),
            chargeCounterMicroAmpHours = readChargeCounter(manager),
            energyCounterNanoWattHours = readEnergyCounter(manager),
            capabilities = batteryCapabilities(
                sdkInt = Build.VERSION.SDK_INT,
                manufacturer = Build.MANUFACTURER,
                cycleCount = null,
                capacityLevel = null,
            ),
        )
    }

    private fun Intent.toBatteryInfo(manager: BatteryManager?): BatteryInfo {
        val level = getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percentage = if (level >= 0 && scale > 0) {
            (level * 100.0 / scale).roundToInt().coerceIn(0, 100)
        } else {
            null
        }

        val temperature = if (hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
            val raw = getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (raw == Int.MIN_VALUE) {
                null
            } else {
                (raw / 10.0).takeIf { it in -30.0..80.0 }
            }
        } else {
            null
        }

        val voltage = if (hasExtra(BatteryManager.EXTRA_VOLTAGE)) {
            getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 }
        } else {
            null
        }

        val status = when (getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> BatteryStatus.CHARGING
            BatteryManager.BATTERY_STATUS_DISCHARGING -> BatteryStatus.DISCHARGING
            BatteryManager.BATTERY_STATUS_FULL -> BatteryStatus.FULL
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BatteryStatus.NOT_CHARGING
            else -> BatteryStatus.UNKNOWN
        }

        val source = if (!hasExtra(BatteryManager.EXTRA_PLUGGED)) {
            ChargingSource.UNKNOWN
        } else {
            when (getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
                0 -> ChargingSource.NONE
                BatteryManager.BATTERY_PLUGGED_AC -> ChargingSource.AC
                BatteryManager.BATTERY_PLUGGED_USB -> ChargingSource.USB
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> ChargingSource.WIRELESS
                else -> ChargingSource.OTHER
            }
        }

        val health = when (getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> BatteryHealth.GOOD
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> BatteryHealth.OVERHEATING
            BatteryManager.BATTERY_HEALTH_DEAD -> BatteryHealth.DEAD
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> BatteryHealth.OVER_VOLTAGE
            BatteryManager.BATTERY_HEALTH_COLD -> BatteryHealth.COLD
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> BatteryHealth.FAILURE
            else -> BatteryHealth.UNKNOWN
        }

        val cycleCount = readCycleCount(this)
        val capacityLevel = readCapacityLevel(this)
        val capabilities = batteryCapabilities(
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            cycleCount = cycleCount,
            capacityLevel = capacityLevel,
        )

        return BatteryInfo(
            percentage = percentage,
            temperatureCelsius = temperature,
            status = status,
            chargingSource = source,
            health = health,
            voltageMillivolts = voltage,
            currentMicroAmps = readCurrentNow(manager),
            chargeCounterMicroAmpHours = readChargeCounter(manager),
            energyCounterNanoWattHours = readEnergyCounter(manager),
            cycleCount = cycleCount.takeIf { capabilities.cycleCount.isAvailable },
            capacityLevel = capacityLevel.takeIf { capabilities.capacityLevel.isAvailable },
            capabilities = capabilities,
        )
    }
}
