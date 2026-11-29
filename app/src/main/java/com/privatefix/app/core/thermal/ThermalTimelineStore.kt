package com.privatefix.app.core.thermal

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private const val THERMAL_TIMELINE_STORE = "battery_coach_thermal"

private val Context.thermalTimelineDataStore by preferencesDataStore(
    name = THERMAL_TIMELINE_STORE,
)

/**
 * Feature-owned, bounded thermal timeline for the Battery Coach. It stores only
 * transitions observed by the optional foreground monitor; no other component
 * writes here. Runtime is capped by [ThermalTransitionPolicy.MAX_TRANSITIONS].
 */
class ThermalTimelineStore(context: Context) {

    private val dataStore = context.applicationContext.thermalTimelineDataStore

    val transitions: Flow<List<ThermalTransition>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> ThermalTransitionCodec.decode(preferences[TRANSITIONS]) }

    suspend fun append(transition: ThermalTransition) {
        dataStore.edit { preferences ->
            val existing = ThermalTransitionCodec.decode(preferences[TRANSITIONS])
            preferences[TRANSITIONS] = ThermalTransitionCodec.encode(
                ThermalTransitionPolicy.append(existing, transition),
            )
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(TRANSITIONS) }
    }

    private companion object {
        val TRANSITIONS = stringPreferencesKey("thermal_transitions_v1")
    }
}
