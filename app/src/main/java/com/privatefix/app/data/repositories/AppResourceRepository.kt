package com.privatefix.app.data.repositories

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.storage.StorageManager
import com.privatefix.app.core.usage.UsageAccess
import com.privatefix.app.data.models.AppNetworkUsage
import com.privatefix.app.data.models.AppNetworkUsageEntry
import com.privatefix.app.data.models.AppNetworkUsageReport
import com.privatefix.app.data.models.AppResourceReport
import com.privatefix.app.data.models.AppResourceSnapshot
import com.privatefix.app.data.models.AppStorageUsage
import com.privatefix.app.data.models.AppUsageMetrics
import com.privatefix.app.data.models.ResourceDataState
import com.privatefix.app.domain.appinsights.AppResourceAggregation
import com.privatefix.app.domain.appinsights.AppUidGroup
import com.privatefix.app.domain.appinsights.DAY_MILLIS
import com.privatefix.app.domain.appinsights.LauncherPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Reads per-UID storage, network and usage counters with the platform managers.
 * Every count is either measured or null with an explicit state; nothing is
 * estimated. All manager calls run on Dispatchers.IO and the loops cooperate with
 * coroutine cancellation.
 */
class AppResourceRepository(context: Context) {

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val storageStatsManager: StorageStatsManager? by lazy {
        appContext.getSystemService(StorageStatsManager::class.java)
    }
    private val networkStatsManager: NetworkStatsManager? by lazy {
        appContext.getSystemService(NetworkStatsManager::class.java)
    }
    private val usageStatsManager: UsageStatsManager? by lazy {
        appContext.getSystemService(UsageStatsManager::class.java)
    }

    suspend fun readReport(
        windowDays: Int = DEFAULT_WINDOW_DAYS,
        nowMillis: Long = System.currentTimeMillis(),
    ): AppResourceReport = withContext(Dispatchers.IO) {
        val days = windowDays.coerceIn(1, MAX_WINDOW_DAYS)
        val windowEnd = nowMillis
        val windowStart = windowEnd - days * DAY_MILLIS

        if (!UsageAccess.isGranted(appContext)) {
            return@withContext AppResourceReport(
                generatedAtMillis = windowEnd,
                usageAccessGranted = false,
                windowDays = days,
                warnings = listOf(USAGE_ACCESS_WARNING),
            )
        }

        val warnings = mutableListOf<String>()
        val packages = launcherPackages()
        if (packages.isEmpty()) {
            warnings += "No launcher-visible packages were returned. The app does not request " +
                "QUERY_ALL_PACKAGES, so only packages matched by the launcher query are listed."
        }

        val usageRead = readUsage(windowStart, windowEnd)
        usageRead.errorNote?.let(warnings::add)

        val groups = AppResourceAggregation.groupByUid(packages)
        val units = ArrayList<AppResourceSnapshot>(groups.size)
        for (group in groups) {
            currentCoroutineContext().ensureActive()
            val storage = readStorage(group.uid)
            val network = readNetwork(group.uid, windowStart, windowEnd, days)
            val usage = readUsageMetrics(group, usageRead)
            units += AppResourceSnapshot(
                uid = group.uid,
                packageNames = group.packageNames,
                label = group.label,
                storage = storage,
                network = network,
                usage = usage,
            )
        }

        AppResourceReport(
            generatedAtMillis = windowEnd,
            usageAccessGranted = true,
            windowDays = days,
            units = units,
            warnings = warnings,
        )
    }

    suspend fun readNetworkUsageReport(
        windowDays: Int = DEFAULT_NETWORK_WINDOW_DAYS,
        nowMillis: Long = System.currentTimeMillis(),
    ): AppNetworkUsageReport = withContext(Dispatchers.IO) {
        val days = windowDays.coerceIn(1, MAX_WINDOW_DAYS)
        val windowEnd = nowMillis
        val windowStart = windowEnd - days * DAY_MILLIS

        if (!UsageAccess.isGranted(appContext)) {
            return@withContext AppNetworkUsageReport(
                generatedAtMillis = windowEnd,
                usageAccessGranted = false,
                windowDays = days,
                warnings = listOf(USAGE_ACCESS_WARNING),
            )
        }

        val warnings = mutableListOf<String>()
        val packages = launcherPackages()
        if (packages.isEmpty()) {
            warnings += "No launcher-visible packages were returned for the network report."
        }
        val groups = AppResourceAggregation.groupByUid(packages)
        val entries = ArrayList<AppNetworkUsageEntry>(groups.size)
        for (group in groups) {
            currentCoroutineContext().ensureActive()
            val network = readNetwork(group.uid, windowStart, windowEnd, days)
            entries += AppNetworkUsageEntry(
                uid = group.uid,
                label = group.label,
                packageNames = group.packageNames,
                wifiBytes = network.wifiBytes,
                mobileBytes = network.mobileBytes,
                state = network.state,
                note = network.note,
            )
            if (network.note != null) {
                warnings += "${group.label}: ${network.note}"
            }
        }

        AppNetworkUsageReport(
            generatedAtMillis = windowEnd,
            usageAccessGranted = true,
            windowDays = days,
            entries = entries,
            warnings = warnings.distinct(),
        )
    }

    /**
     * Launcher-visible packages only. Android returns only packages this app may see
     * through the existing launcher `<queries>` declaration; no package-wide query
     * permission is added.
     */
    @Suppress("DEPRECATION")
    private fun launcherPackages(): List<LauncherPackage> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            packageManager.queryIntentActivities(launcherIntent, 0)
        }.getOrDefault(emptyList())

        return resolved.mapNotNull { resolveInfo ->
            val applicationInfo: ApplicationInfo =
                resolveInfo.activityInfo?.applicationInfo ?: return@mapNotNull null
            val packageName = applicationInfo.packageName
            if (packageName.isBlank()) return@mapNotNull null
            val label = runCatching { applicationInfo.loadLabel(packageManager).toString() }
                .getOrDefault("")
                .ifBlank { packageName }
            LauncherPackage(
                packageName = packageName,
                label = label,
                uid = applicationInfo.uid,
            )
        }.distinctBy { it.packageName }
    }

    private fun readStorage(uid: Int): AppStorageUsage {
        val manager = storageStatsManager ?: return AppStorageUsage(
            state = ResourceDataState.NOT_SUPPORTED,
            note = "Storage statistics service is unavailable.",
        )
        return try {
            val stats = manager.queryStatsForUid(StorageManager.UUID_DEFAULT, uid)
            AppStorageUsage(
                appBytes = stats.appBytes,
                dataBytes = stats.dataBytes,
                cacheBytes = stats.cacheBytes,
                externalCacheBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    stats.externalCacheBytes
                } else {
                    null
                },
                state = ResourceDataState.AVAILABLE,
            )
        } catch (e: SecurityException) {
            AppStorageUsage(
                state = ResourceDataState.PERMISSION_REQUIRED,
                note = "Usage Access is required to read another app's storage statistics.",
            )
        } catch (e: IOException) {
            AppStorageUsage(
                state = ResourceDataState.ERROR,
                note = "Storage statistics were not available for this UID.",
            )
        } catch (e: RuntimeException) {
            AppStorageUsage(
                state = ResourceDataState.ERROR,
                note = "Storage statistics could not be read for this UID.",
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun readNetwork(
        uid: Int,
        windowStart: Long,
        windowEnd: Long,
        windowDays: Int,
    ): AppNetworkUsage {
        val wifi = readTransport(ConnectivityManager.TYPE_WIFI, uid, windowStart, windowEnd)
        val mobile = readTransport(ConnectivityManager.TYPE_MOBILE, uid, windowStart, windowEnd)

        val wifiBytes = (wifi as? TransportRead.Available)?.bytes
        val mobileBytes = (mobile as? TransportRead.Available)?.bytes
        val failures = listOfNotNull(
            (wifi as? TransportRead.Failure),
            (mobile as? TransportRead.Failure),
        )
        val state = when {
            failures.isEmpty() -> ResourceDataState.AVAILABLE
            wifiBytes != null || mobileBytes != null -> ResourceDataState.PARTIAL
            failures.any { it.permissionRelated } -> ResourceDataState.PERMISSION_REQUIRED
            else -> ResourceDataState.ERROR
        }
        return AppNetworkUsage(
            wifiBytes = wifiBytes,
            mobileBytes = mobileBytes,
            state = state,
            windowDays = windowDays,
            note = failures.map { it.note }.distinct().joinToString(" ").ifBlank { null },
        )
    }

    @Suppress("DEPRECATION")
    private fun readTransport(
        networkType: Int,
        uid: Int,
        windowStart: Long,
        windowEnd: Long,
    ): TransportRead {
        val manager = networkStatsManager ?: return TransportRead.Failure(
            permissionRelated = false,
            note = "Network statistics service is unavailable.",
        )
        return try {
            val buckets = manager.queryDetailsForUid(
                networkType,
                null,
                windowStart,
                windowEnd,
                uid,
            )
            var total = 0L
            try {
                val bucket = NetworkStats.Bucket()
                while (buckets.getNextBucket(bucket)) {
                    total += bucket.rxBytes + bucket.txBytes
                }
            } finally {
                runCatching { buckets.close() }
            }
            TransportRead.Available(total)
        } catch (e: SecurityException) {
            TransportRead.Failure(
                permissionRelated = true,
                note = "Usage Access is required to read network statistics.",
            )
        } catch (e: IllegalArgumentException) {
            TransportRead.Failure(
                permissionRelated = false,
                note = if (networkType == ConnectivityManager.TYPE_MOBILE) {
                    "Mobile traffic is not exposed on this device without a subscription identifier."
                } else {
                    "This network transport is not supported on this device."
                },
            )
        } catch (e: RuntimeException) {
            TransportRead.Failure(
                permissionRelated = false,
                note = "Network statistics could not be read for this UID.",
            )
        }
    }

    private fun readUsage(windowStart: Long, windowEnd: Long): UsageRead {
        val manager = usageStatsManager ?: return UsageRead(
            byPackage = null,
            errorNote = "Usage statistics service is unavailable.",
        )
        return try {
            val stats: List<UsageStats> = manager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                windowStart,
                windowEnd,
            ).orEmpty()
            UsageRead(byPackage = aggregateUsage(stats), errorNote = null)
        } catch (e: SecurityException) {
            UsageRead(byPackage = null, errorNote = USAGE_ACCESS_WARNING)
        } catch (e: RuntimeException) {
            UsageRead(byPackage = null, errorNote = "Usage statistics could not be read.")
        }
    }

    /**
     * INTERVAL_DAILY can return several buckets for the same package over a long
     * window; last-used is the newest timestamp and foreground time is summed.
     */
    private fun aggregateUsage(stats: List<UsageStats>): Map<String, PackageUsage> {
        val totals = HashMap<String, MutableUsage>()
        for (stat in stats) {
            val packageName = stat.packageName
            if (packageName.isBlank()) continue
            val accumulator = totals.getOrPut(packageName) { MutableUsage() }
            val lastUsed = stat.lastTimeUsed
            if (lastUsed > 0L) {
                accumulator.lastUsedMillis = maxOf(accumulator.lastUsedMillis ?: 0L, lastUsed)
            }
            accumulator.foregroundMillis += stat.totalTimeInForeground.coerceAtLeast(0L)
        }
        return totals.mapValues { (_, value) ->
            PackageUsage(
                lastUsedMillis = value.lastUsedMillis,
                foregroundMillis = value.foregroundMillis,
            )
        }
    }

    private fun readUsageMetrics(group: AppUidGroup, read: UsageRead): AppUsageMetrics {
        val standby = readStandby(group)
        val byPackage = read.byPackage
        if (byPackage == null) {
            return AppUsageMetrics(
                standbyBucket = standby.bucket,
                standbyBucketPackage = standby.packageName,
                state = if (read.errorNote == USAGE_ACCESS_WARNING) {
                    ResourceDataState.PERMISSION_REQUIRED
                } else {
                    ResourceDataState.ERROR
                },
                note = listOfNotNull(read.errorNote, standby.note).joinToString(" ").ifBlank { null },
            )
        }

        val records = group.packages.mapNotNull { byPackage[it.packageName] }
        val lastUsed = records.mapNotNull { it.lastUsedMillis }.maxOrNull()
        val foreground = if (records.isEmpty()) null else records.sumOf { it.foregroundMillis }
        val notes = buildList {
            if (group.isSharedUid) {
                add(
                    "Foreground time is summed across ${group.packages.size} packages " +
                        "sharing UID ${group.uid}.",
                )
            }
            if (records.isEmpty()) {
                add("No usage was recorded for the selected window.")
            }
            standby.note?.let { note -> add(note) }
        }
        return AppUsageMetrics(
            lastUsedMillis = lastUsed,
            foregroundMillis = foreground,
            standbyBucket = standby.bucket,
            standbyBucketPackage = standby.packageName,
            state = ResourceDataState.AVAILABLE,
            note = notes.joinToString(" ").ifBlank { null },
        )
    }

    private fun readStandby(group: AppUidGroup): StandbyRead {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return StandbyRead(
                bucket = null,
                packageName = null,
                note = "Standby buckets require Android 9 or newer.",
            )
        }
        val manager = usageStatsManager ?: return StandbyRead(
            bucket = null,
            packageName = null,
            note = "Standby bucket is unavailable.",
        )

        val ownPackage = group.packages.firstOrNull { it.packageName == appContext.packageName }
            ?: return StandbyRead(
                bucket = null,
                packageName = null,
                note = "Per-app standby buckets are not public API; only this app's bucket " +
                    "can be shown.",
            )
        return try {
            StandbyRead(
                bucket = manager.getAppStandbyBucket().takeIf { it > 0 },
                packageName = ownPackage.packageName,
                note = null,
            )
        } catch (e: SecurityException) {
            StandbyRead(
                bucket = null,
                packageName = null,
                note = "Standby bucket is not available without Usage Access.",
            )
        } catch (e: RuntimeException) {
            StandbyRead(
                bucket = null,
                packageName = null,
                note = "Standby bucket could not be read.",
            )
        }
    }

    private sealed interface TransportRead {
        data class Available(val bytes: Long) : TransportRead
        data class Failure(val permissionRelated: Boolean, val note: String) : TransportRead
    }

    private data class PackageUsage(
        val lastUsedMillis: Long?,
        val foregroundMillis: Long,
    )

    private class MutableUsage {
        var lastUsedMillis: Long? = null
        var foregroundMillis: Long = 0L
    }

    private data class UsageRead(
        val byPackage: Map<String, PackageUsage>?,
        val errorNote: String?,
    )

    private data class StandbyRead(
        val bucket: Int?,
        val packageName: String?,
        val note: String?,
    )

    companion object {
        const val DEFAULT_WINDOW_DAYS = 90
        const val DEFAULT_NETWORK_WINDOW_DAYS = 30
        const val MAX_WINDOW_DAYS = 365
        private const val USAGE_ACCESS_WARNING =
            "Usage Access is not granted, so no per-app storage, traffic or usage data was read."
    }
}
