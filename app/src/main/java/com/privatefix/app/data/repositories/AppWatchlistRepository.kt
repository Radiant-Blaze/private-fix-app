package com.privatefix.app.data.repositories

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.privatefix.app.domain.privacy.AppBaseline
import com.privatefix.app.domain.privacy.AppBaselineCodec
import com.privatefix.app.domain.privacy.AppMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.appWatchlistDataStore by preferencesDataStore(name = "app_watchlist")

/**
 * Feature-owned baseline store for Privacy Watch. It keeps two bounded JSON snapshots:
 * the acknowledged baseline and the baseline it replaced ("previous"). No Room schema
 * change is involved and only install metadata is stored, never app contents.
 */
class AppWatchlistRepository(private val context: Context) {

    val baseline: Flow<AppBaseline?> = context.appWatchlistDataStore.data
        .catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }
        .map { preferences -> AppBaselineCodec.decode(preferences[BASELINE_KEY]) }

    val previous: Flow<AppBaseline?> = context.appWatchlistDataStore.data
        .catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }
        .map { preferences -> AppBaselineCodec.decode(preferences[PREVIOUS_KEY]) }

    suspend fun loadBaseline(): AppBaseline? = baseline.first()

    suspend fun loadPrevious(): AppBaseline? = previous.first()

    /**
     * Promotes [apps] to the new baseline. The previous acknowledged baseline is kept
     * for comparison and is only replaced when there was one.
     */
    suspend fun acknowledge(
        apps: List<AppMetadata>,
        capturedAtMillis: Long = System.currentTimeMillis(),
    ): AppBaseline {
        val bounded = AppBaselineCodec.bound(capturedAtMillis, apps)
        context.appWatchlistDataStore.edit { preferences ->
            val existing = preferences[BASELINE_KEY]
            if (existing != null && AppBaselineCodec.decode(existing) != null) {
                preferences[PREVIOUS_KEY] = existing
            }
            preferences[BASELINE_KEY] = AppBaselineCodec.encode(bounded)
        }
        return bounded
    }

    suspend fun clear() {
        context.appWatchlistDataStore.edit { preferences ->
            preferences.remove(BASELINE_KEY)
            preferences.remove(PREVIOUS_KEY)
        }
    }

    private companion object {
        val BASELINE_KEY = stringPreferencesKey("baseline")
        val PREVIOUS_KEY = stringPreferencesKey("previous")
    }
}
