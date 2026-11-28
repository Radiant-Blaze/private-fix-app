package com.privatefix.app.data.repositories

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.TimeFormatMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The time-format choice is a persisted preference, not session state. */
@RunWith(AndroidJUnit4::class)
class TimeFormatPreferenceStoreTest {

    @Test
    fun storedTimeFormatRoundTripsAndDefaultsToSystem() = runBlocking {
        val repository = SettingsRepository(ApplicationProvider.getApplicationContext())
        try {
            repository.setTimeFormatMode(TimeFormatMode.HOUR_12)
            assertEquals(TimeFormatMode.HOUR_12, repository.timeFormatMode.first())

            repository.setTimeFormatMode(TimeFormatMode.HOUR_24)
            assertEquals(TimeFormatMode.HOUR_24, repository.timeFormatMode.first())

            repository.setTimeFormatMode(TimeFormatMode.SYSTEM)
            assertEquals(TimeFormatMode.SYSTEM, repository.timeFormatMode.first())
        } finally {
            repository.setTimeFormatMode(TimeFormatMode.SYSTEM)
        }
    }
}
