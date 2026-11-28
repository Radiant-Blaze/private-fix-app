package com.privatefix.app.core.storage

import android.content.Context
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.privatefix.app.core.notifications.NotificationCenter
import com.privatefix.app.data.models.StorageScanInterval
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.data.repositories.StorageScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Periodic, notify-only storage scan. It walks the selected SAF tree, applies the
 * persisted thresholds and protected folders, and posts a local notification with
 * the removable count. It has no delete path: the user must open Storage Care,
 * review the list and confirm any action there.
 *
 * The worker re-checks the persisted setting on every run, so an import or a
 * missed settings write can never leave it scanning after the user chose Off.
 */
class StorageScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = SettingsRepository(applicationContext)
        val interval = runCatching { settings.storageScheduledScanInterval.first() }
            .getOrDefault(StorageScanInterval.OFF)
        if (!StorageScanSchedulePolicy.isEnabled(interval)) {
            StorageScanScheduler.cancel(applicationContext)
            return Result.success()
        }
        val treeUri = runCatching { settings.storageTreeUri.first() }.getOrNull()
        if (treeUri.isNullOrBlank()) {
            // No folder grant: there is nothing this notify-only scan may read.
            return Result.success()
        }
        val lastScan = runCatching { settings.lastStorageScanMillis.first() }.getOrDefault(0L)
        if (!StorageScanSchedulePolicy.shouldRun(interval, lastScan)) {
            return Result.success()
        }
        val thresholds = runCatching {
            StorageScanner.Thresholds(
                largeFileBytes = settings.storageLargeFileMb.first().toLong() * 1024L * 1024L,
                oldFileDays = settings.storageOldFileDays.first(),
                zeroByteThresholdBytes = settings.storageZeroByteThresholdKb.first().toLong() * 1024L,
            )
        }.getOrElse {
            StorageScanner.Thresholds(
                largeFileBytes = 100L * 1024L * 1024L,
                oldFileDays = 90,
                zeroByteThresholdBytes = 0L,
            )
        }
        val exclusions = runCatching { settings.storageProtectedFolders.first() }
            .getOrDefault(emptyList())
        return try {
            val result = StorageScanner(applicationContext).scanTree(
                treeUri = treeUri.toUri(),
                thresholds = thresholds,
                exclusions = exclusions,
            )
            if (result.error != null) {
                // One retry covers a transient provider read failure. After that,
                // skip this period and let the next periodic run try again.
                return if (runAttemptCount < 1) Result.retry() else Result.success()
            }
            runCatching { settings.setLastStorageScanMillis(System.currentTimeMillis()) }
            NotificationCenter(applicationContext).notifyScheduledScan(result.candidates.size)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            if (runAttemptCount < 1) Result.retry() else Result.success()
        }
    }
}
