package com.privatefix.app.data.repositories

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.ThermalInfo
import com.privatefix.app.data.models.ThermalLevel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/**
 * Exposes PowerManager's platform thermal status (API 29+). This is not a
 * temperature reading and must never be presented as CPU/SoC temperature.
 */
class ThermalRepository(private val context: Context) {

    fun observeThermalInfo(): Flow<ThermalInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return flowOf(ThermalInfo.Unsupported)
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return flowOf(ThermalInfo.Unsupported)
        return observeSupportedThermalInfo(powerManager)
    }

    fun readThermalInfo(): ThermalInfo {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ThermalInfo.Unsupported
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return ThermalInfo.Unsupported
        return runCatching { thermalInfo(powerManager.currentThermalStatus) }
            .getOrDefault(ThermalInfo.Unsupported)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun observeSupportedThermalInfo(powerManager: PowerManager): Flow<ThermalInfo> = callbackFlow {
        trySend(thermalInfo(powerManager.currentThermalStatus))

        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            trySend(thermalInfo(status))
        }
        val registered = runCatching {
            powerManager.addThermalStatusListener(listener)
        }.isSuccess

        if (!registered) {
            trySend(ThermalInfo.Unsupported)
        }

        awaitClose {
            if (registered) {
                runCatching { powerManager.removeThermalStatusListener(listener) }
            }
        }
    }
        .distinctUntilChanged()
        .catch { emit(ThermalInfo.Unsupported) }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun thermalInfo(status: Int): ThermalInfo = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> ThermalInfo(
            level = ThermalLevel.NORMAL,
            severity = DiagnosticStatus.NORMAL,
            isSupported = true,
            platformStatusCode = status,
        )

        PowerManager.THERMAL_STATUS_LIGHT -> ThermalInfo(
            level = ThermalLevel.MODERATE,
            severity = DiagnosticStatus.NORMAL,
            isSupported = true,
            platformStatusCode = status,
        )

        PowerManager.THERMAL_STATUS_MODERATE -> ThermalInfo(
            level = ThermalLevel.ELEVATED,
            severity = DiagnosticStatus.WARNING,
            isSupported = true,
            platformStatusCode = status,
        )

        PowerManager.THERMAL_STATUS_SEVERE -> ThermalInfo(
            level = ThermalLevel.SEVERE,
            severity = DiagnosticStatus.WARNING,
            isSupported = true,
            platformStatusCode = status,
        )

        else -> ThermalInfo(
            level = ThermalLevel.CRITICAL,
            severity = DiagnosticStatus.CRITICAL,
            isSupported = true,
            platformStatusCode = status,
        )
    }
}
