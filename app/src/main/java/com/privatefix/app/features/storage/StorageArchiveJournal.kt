package com.privatefix.app.features.storage

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Feature-owned archive journal. It deliberately uses its own DataStore file so
 * Storage Care does not have to extend the shared SettingsRepository.
 *
 * The journal is an audit trail, not a source of truth: deleting a source still
 * re-verifies the destination first.
 */
private val Context.storageArchiveJournalStore by preferencesDataStore(
    name = "storage_archive_journal",
)

class StorageArchiveJournal(context: Context) {

    private val dataStore = context.applicationContext.storageArchiveJournalStore

    val entries: Flow<List<StorageArchivePlanner.ArchiveJournalEntry>> =
        dataStore.data
            .catch { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                emit(androidx.datastore.preferences.core.emptyPreferences())
            }
            .map { preferences ->
                StorageArchivePlanner.JournalCodec.decode(
                    preferences[ENTRIES_KEY].orEmpty(),
                ).takeLast(MAX_ENTRIES)
            }

    suspend fun record(entry: StorageArchivePlanner.ArchiveJournalEntry) {
        dataStore.edit { preferences ->
            val current = StorageArchivePlanner.JournalCodec.decode(
                preferences[ENTRIES_KEY].orEmpty(),
            )
            val next = (current.filterNot {
                it.sourceUri == entry.sourceUri &&
                    it.destinationUri == entry.destinationUri
            } + entry).takeLast(MAX_ENTRIES)
            preferences[ENTRIES_KEY] = StorageArchivePlanner.JournalCodec.encode(next)
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(ENTRIES_KEY) }
    }

    private companion object {
        val ENTRIES_KEY = stringPreferencesKey("entries")
        const val MAX_ENTRIES = 100
    }
}
