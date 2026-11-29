package com.privatefix.app.core.thermal

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Listens to PowerManager's thermal status while the optional foreground monitor
 * runs (API 29+ only) and saves each transition. The first observed status seeds
 * the baseline, so starting the monitor is not itself recorded as a transition.
 *
 * The listener is registered on the service lifecycle and removed by [stop], which
 * the service calls on every stop path. On API < 29 [start] is a no-op. Nothing
 * here reads or invents a CPU temperature.
 */
class ThermalTimelineRecorder(
    context: Context,
    private val scope: CoroutineScope,
    private val store: ThermalTimelineStore,
    private val readingProvider: () -> ThermalTransitionReading,
) {

    private val appContext = context.applicationContext

    private var registration: ThermalStatusRegistration? = null

    @Volatile
    private var previousStatusCode: Int? = null

    fun start(sdkInt: Int = Build.VERSION.SDK_INT) {
        if (!ThermalTransitionPolicy.isSupported(sdkInt)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (registration != null) return
        val powerManager = appContext.getSystemService(PowerManager::class.java) ?: return
        previousStatusCode = runCatching { powerManager.currentThermalStatus }.getOrNull()
        val created = runCatching {
            ThermalStatusRegistration(powerManager) { statusCode -> onStatusChanged(statusCode) }
        }.getOrNull()
        if (created != null && created.register()) {
            registration = created
        } else {
            previousStatusCode = null
        }
    }

    fun stop() {
        val current = registration ?: return
        registration = null
        previousStatusCode = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            current.unregister()
        }
    }

    private fun onStatusChanged(statusCode: Int) {
        val previous = previousStatusCode
        previousStatusCode = statusCode
        if (!ThermalTransitionPolicy.shouldRecord(previous, statusCode)) return
        scope.launch {
            val reading = runCatching { readingProvider() }.getOrNull()
            runCatching {
                store.append(
                    ThermalTransition(
                        timestampMillis = System.currentTimeMillis(),
                        statusCode = statusCode,
                        charging = reading?.charging,
                        batteryTemperatureCelsius = reading?.batteryTemperatureCelsius,
                        sessionStartedAtMillis = reading?.sessionStartedAtMillis,
                    ),
                )
            }
        }
    }
}

/**
 * API 29+ shell so devices below Android 10 never resolve the platform thermal
 * listener type. Created only behind [ThermalTransitionPolicy.isSupported].
 */
@RequiresApi(Build.VERSION_CODES.Q)
private class ThermalStatusRegistration(
    private val powerManager: PowerManager,
    private val onTransition: (Int) -> Unit,
) : PowerManager.OnThermalStatusChangedListener {

    override fun onThermalStatusChanged(thermalStatus: Int) {
        onTransition(thermalStatus)
    }

    fun register(): Boolean = runCatching {
        powerManager.addThermalStatusListener(this)
    }.isSuccess

    fun unregister() {
        runCatching { powerManager.removeThermalStatusListener(this) }
    }
}
