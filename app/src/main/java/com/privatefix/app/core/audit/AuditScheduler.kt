package com.privatefix.app.core.audit

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.privatefix.app.data.models.AutoAuditInterval
import java.util.concurrent.TimeUnit

/**
 * Pure schedule rules. Kept free of Android types so a JVM test can pin the
 * off/last-run behavior without starting WorkManager.
 */
object AuditSchedulePolicy {

    fun isEnabled(interval: AutoAuditInterval): Boolean =
        interval != AutoAuditInterval.OFF

    /**
     * True when a periodic run should perform an audit. A manual audit that ran
     * inside the current interval suppresses the scheduled one, so the two paths
     * cannot produce duplicate reports.
     */
    fun shouldRun(
        interval: AutoAuditInterval,
        lastAuditRunMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!isEnabled(interval)) return false
        if (lastAuditRunMillis <= 0L) return true
        return nowMillis - lastAuditRunMillis >= interval.intervalMillis
    }

    fun repeatIntervalMillis(interval: AutoAuditInterval): Long = interval.intervalMillis
}

/**
 * Owns the single unique periodic audit request. UPDATE keeps one row in
 * WorkManager's database, so repeated app starts and repeated settings writes
 * never enqueue duplicate background audits.
 */
object AuditScheduler {

    const val UNIQUE_WORK_NAME = "privatefix-scheduled-audit"
    const val WORK_TAG = "audit"

    fun periodicRequest(interval: AutoAuditInterval): PeriodicWorkRequest {
        require(AuditSchedulePolicy.isEnabled(interval)) {
            "Off is not a valid WorkManager periodic interval"
        }
        return PeriodicWorkRequestBuilder<AuditWorker>(
            AuditSchedulePolicy.repeatIntervalMillis(interval),
            TimeUnit.MILLISECONDS,
        )
            // An audit walks packages and storage metadata; skip it while Android
            // reports a low battery rather than competing with the user's device.
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            // Retry once with exponential growth; the next period remains the
            // fallback for a persistent environment failure.
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(WORK_TAG)
            .build()
    }

    /**
     * Applies [interval] to WorkManager. Off cancels the unique work; any other
     * value updates the existing periodic request in place (same unique name),
     * which preserves the schedule instead of creating a second worker chain.
     */
    fun sync(context: Context, interval: AutoAuditInterval) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!AuditSchedulePolicy.isEnabled(interval)) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodicRequest(interval),
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
