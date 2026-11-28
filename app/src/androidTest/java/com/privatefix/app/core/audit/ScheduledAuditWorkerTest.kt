package com.privatefix.app.core.audit

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.repositories.SettingsRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 51: exercises the real WorkManager scheduling path with work-testing.
 * The worker's audit body is not run here (a full audit is an instrumentation
 * concern); the disabled and recently-audited branches are executed for real so
 * the "no duplicate background work" contract is covered.
 */
@RunWith(AndroidJUnit4::class)
class ScheduledAuditWorkerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setMinimumLoggingLevel(Log.DEBUG)
                .build(),
        )
        WorkManager.getInstance(context)
            .cancelUniqueWork(AuditScheduler.UNIQUE_WORK_NAME)
            .result
            .get(10, TimeUnit.SECONDS)
        settings = SettingsRepository(context)
        settings.setAutoAuditInterval(AutoAuditInterval.OFF)
        settings.setLastAuditRunMillis(0L)
    }

    @After
    fun tearDown() = runBlocking {
        WorkManager.getInstance(context)
            .cancelUniqueWork(AuditScheduler.UNIQUE_WORK_NAME)
            .result
            .get(10, TimeUnit.SECONDS)
        settings.setAutoAuditInterval(AutoAuditInterval.OFF)
        settings.setLastAuditRunMillis(0L)
    }

    @Test
    fun repeatedSyncKeepsOneUniquePeriodicWorkAndOffCancelsIt() {
        AuditScheduler.sync(context, AutoAuditInterval.DAILY)
        AuditScheduler.sync(context, AutoAuditInterval.DAILY)
        AuditScheduler.sync(context, AutoAuditInterval.WEEKLY)

        val workManager = WorkManager.getInstance(context)
        val infos = workManager
            .getWorkInfosForUniqueWork(AuditScheduler.UNIQUE_WORK_NAME)
            .get(10, TimeUnit.SECONDS)
        assertEquals("a unique name must never create duplicate chains", 1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
        assertTrue(
            "the tag is used by diagnostics and debugging",
            infos.single().tags.contains(AuditScheduler.WORK_TAG),
        )
        assertTrue(
            "the audit must not compete with a low battery",
            infos.single().constraints.requiresBatteryNotLow(),
        )

        AuditScheduler.sync(context, AutoAuditInterval.OFF)
        val after = workManager
            .getWorkInfosForUniqueWork(AuditScheduler.UNIQUE_WORK_NAME)
            .get(10, TimeUnit.SECONDS)
        assertTrue(
            "turning the setting off must leave no enqueued periodic audit",
            after.none { it.state == WorkInfo.State.ENQUEUED },
        )
    }

    @Test
    fun workerSucceedsWithoutAuditingWhenSettingIsOff() = runBlocking {
        val reportsBefore = PhoneMonitorDatabase.get(context).dao().allReports().size
        val result = TestListenableWorkerBuilder<AuditWorker>(context).build().doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(reportsBefore, PhoneMonitorDatabase.get(context).dao().allReports().size)
    }

    @Test
    fun manualAuditInsideIntervalSuppressesScheduledRun() = runBlocking {
        settings.setAutoAuditInterval(AutoAuditInterval.DAILY)
        val now = System.currentTimeMillis()
        settings.setLastAuditRunMillis(now)
        val reportsBefore = PhoneMonitorDatabase.get(context).dao().allReports().size

        val result = TestListenableWorkerBuilder<AuditWorker>(context).build().doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(
            "a scheduled run must not duplicate a recent manual audit",
            reportsBefore,
            PhoneMonitorDatabase.get(context).dao().allReports().size,
        )
        assertEquals(now, settings.lastAuditRunMillis.first())
    }
}
