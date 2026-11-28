package com.privatefix.app.core.audit

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.privatefix.app.data.models.AutoAuditInterval
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Periodic background audit. The worker re-checks the persisted setting on every
 * run: an import or a missed settings write can never leave it auditing after the
 * user chose Off. A manual audit inside the current interval also suppresses this
 * run, so both entry points share one report budget.
 */
class AuditWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = SettingsRepository(applicationContext)
        val interval = runCatching { settings.autoAuditInterval.first() }
            .getOrDefault(AutoAuditInterval.OFF)
        if (!AuditSchedulePolicy.isEnabled(interval)) {
            AuditScheduler.cancel(applicationContext)
            return Result.success()
        }
        val lastRun = runCatching { settings.lastAuditRunMillis.first() }.getOrDefault(0L)
        if (!AuditSchedulePolicy.shouldRun(interval, lastRun)) {
            return Result.success()
        }
        return try {
            AuditRunner(applicationContext).run()
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // One retry covers a transient read failure. After that, skip this
            // period and let the next periodic run try again; a permanent failure
            // must not disable the whole schedule.
            if (runAttemptCount < 1) Result.retry() else Result.success()
        }
    }
}
