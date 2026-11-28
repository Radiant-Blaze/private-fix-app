package com.privatefix.app.core.storage

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.privatefix.app.data.models.StorageScanInterval
import java.util.concurrent.TimeUnit

/**
 * Pure schedule rules. Kept free of Android types so a JVM test can pin the
 * off/last-run behavior without starting WorkManager.
 */
object StorageScanSchedulePolicy {

    fun isEnabled(interval: StorageScanInterval): Boolean =
        interval != StorageScanInterval.OFF

    /**
     * True when a periodic run should scan. A manual scan inside the current
     * interval suppresses the scheduled notification, so both paths cannot post
     * duplicate review prompts for the same window.
     */
    fun shouldRun(
        interval: StorageScanInterval,
        lastScanMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!isEnabled(interval)) return false
        if (lastScanMillis <= 0L) return true
        return nowMillis - lastScanMillis >= interval.intervalMillis
    }

    fun repeatIntervalMillis(interval: StorageScanInterval): Long = interval.intervalMillis
}

/**
 * Owns the single unique periodic storage-scan request. The work name and tag are
 * distinct from the audit scheduler, so the two periodic chains can never replace
 * or cancel each other. UPDATE keeps one row in WorkManager's database, so
 * repeated app starts and repeated settings writes never enqueue duplicates.
 */
object StorageScanScheduler {

    const val UNIQUE_WORK_NAME = "privatefix-scheduled-storage-scan"
    const val WORK_TAG = "storage_scan"

    fun periodicRequest(interval: StorageScanInterval): PeriodicWorkRequest {
        require(StorageScanSchedulePolicy.isEnabled(interval)) {
            "Off is not a valid WorkManager periodic interval"
        }
        return PeriodicWorkRequestBuilder<StorageScanWorker>(
            StorageScanSchedulePolicy.repeatIntervalMillis(interval),
            TimeUnit.MILLISECONDS,
        )
            // The scan walks a user-selected tree; skip it while Android reports a
            // low battery or low storage rather than competing with the device.
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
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
    fun sync(context: Context, interval: StorageScanInterval) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!StorageScanSchedulePolicy.isEnabled(interval)) {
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
