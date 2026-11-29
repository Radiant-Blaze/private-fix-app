package com.privatefix.app.features.battery

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private const val BATTERY_COACH_STORE = "battery_coach_preferences"

private val Context.batteryCoachDataStore by preferencesDataStore(name = BATTERY_COACH_STORE)

/**
 * Feature-owned settings for the Battery Coach. These keys intentionally live
 * outside the shared SettingsRepository: the coach owns its opt-in reminder and
 * its last-alerted session marker, and the foreground service reads the same
 * store to avoid a duplicate reminder after a process restart.
 *
 * Keys:
 * - `charge_alert_enabled` (Boolean, default false)
 * - `charge_alert_session_started_at` (Long, absent = no session alerted)
 */
class BatteryCoachPreferences(context: Context) {

    private val dataStore = context.applicationContext.batteryCoachDataStore

    val chargeAlertEnabled: Flow<Boolean> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[CHARGE_ALERT_ENABLED] ?: false }

    val lastAlertedSessionStartedAtMillis: Flow<Long?> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[CHARGE_ALERT_SESSION_STARTED_AT] }

    suspend fun setChargeAlertEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[CHARGE_ALERT_ENABLED] = enabled }
    }

    suspend fun setLastAlertedSessionStartedAtMillis(sessionStartedAtMillis: Long?) {
        dataStore.edit { preferences ->
            if (sessionStartedAtMillis == null || sessionStartedAtMillis <= 0L) {
                preferences.remove(CHARGE_ALERT_SESSION_STARTED_AT)
            } else {
                preferences[CHARGE_ALERT_SESSION_STARTED_AT] = sessionStartedAtMillis
            }
        }
    }

    private companion object {
        val CHARGE_ALERT_ENABLED = booleanPreferencesKey("charge_alert_enabled")
        val CHARGE_ALERT_SESSION_STARTED_AT =
            longPreferencesKey("charge_alert_session_started_at")
    }
}
