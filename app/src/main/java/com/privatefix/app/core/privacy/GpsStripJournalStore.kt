package com.privatefix.app.core.privacy

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.gpsStripJournalDataStore by preferencesDataStore(name = "gps_strip_journal")

/**
 * Feature-owned journal for GPS strip actions. It is separate from settings and from the
 * Room schema; a corrupt value reads as an empty journal and never blocks the feature.
 */
class GpsStripJournalStore(private val context: Context) {

    val entries: Flow<List<GpsStripJournalEntry>> = context.gpsStripJournalDataStore.data
        .catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }
        .map { preferences -> GpsStripJournalCodec.decode(preferences[ENTRIES_KEY]) }

    suspend fun append(entry: GpsStripJournalEntry) {
        context.gpsStripJournalDataStore.edit { preferences ->
            val current = GpsStripJournalCodec.decode(preferences[ENTRIES_KEY])
            preferences[ENTRIES_KEY] = GpsStripJournalCodec.encode(current + entry)
        }
    }

    suspend fun clear() {
        context.gpsStripJournalDataStore.edit { preferences ->
            preferences.remove(ENTRIES_KEY)
        }
    }

    private companion object {
        val ENTRIES_KEY = stringPreferencesKey("entries")
    }
}
