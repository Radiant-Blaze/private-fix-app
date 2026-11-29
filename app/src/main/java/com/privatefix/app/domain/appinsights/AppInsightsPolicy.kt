package com.privatefix.app.domain.appinsights

import com.privatefix.app.data.models.AppResourceSnapshot
import java.util.Locale

const val DAY_MILLIS = 24L * 60L * 60L * 1000L

/** The three review horizons for "not used recently". */
enum class AppUsageWindow(val days: Int, val label: String) {
    THIRTY(30, "30 days"),
    SIXTY(60, "60 days"),
    NINETY(90, "90 days"),
    ;

    val millis: Long get() = days * DAY_MILLIS
}

enum class AppInsightsFilter(val label: String) {
    ALL("All"),
    UNUSED_30("Unused 30d"),
    UNUSED_60("Unused 60d"),
    UNUSED_90("Unused 90d"),
    SHARED_UID("Shared UID"),
    USAGE_UNKNOWN("Usage unknown"),
    ;

    val window: AppUsageWindow?
        get() = when (this) {
            UNUSED_30 -> AppUsageWindow.THIRTY
            UNUSED_60 -> AppUsageWindow.SIXTY
            UNUSED_90 -> AppUsageWindow.NINETY
            else -> null
        }
}

enum class AppInsightsSort(val label: String) {
    CACHE("Cache size"),
    DATA("Data size"),
    LAST_USED("Last used (oldest)"),
    STANDBY("Standby (rare first)"),
    NAME("Name"),
}

data class AppUnusedWindowSummary(
    val window: AppUsageWindow,
    val appCount: Int,
    val knownCacheBytes: Long,
    val cacheUnknownCount: Int,
)

/**
 * Pure filtering, sorting and ranking for App Insights. Missing values are never
 * counted as zero or as "unused"; rows with unknown usage are exposed separately.
 */
object AppInsightsPolicy {

    private val nameOrder: Comparator<AppResourceSnapshot> = compareBy<AppResourceSnapshot>(
        { it.label.lowercase(Locale.ROOT) },
        { it.primaryPackageName },
    )

    fun isUnused(
        snapshot: AppResourceSnapshot,
        nowMillis: Long,
        window: AppUsageWindow,
    ): Boolean {
        val lastUsed = snapshot.usage.lastUsedMillis ?: return false
        if (lastUsed <= 0L) return false
        if (lastUsed > nowMillis) return false
        return nowMillis - lastUsed >= window.millis
    }

    fun filter(
        snapshots: List<AppResourceSnapshot>,
        filter: AppInsightsFilter,
        nowMillis: Long,
    ): List<AppResourceSnapshot> = when (filter) {
        AppInsightsFilter.ALL -> snapshots
        AppInsightsFilter.SHARED_UID -> snapshots.filter { it.isSharedUid }
        AppInsightsFilter.USAGE_UNKNOWN -> snapshots.filter { it.usage.lastUsedMillis == null }
        else -> {
            val window = filter.window
            if (window == null) snapshots else snapshots.filter { isUnused(it, nowMillis, window) }
        }
    }

    fun sort(
        snapshots: List<AppResourceSnapshot>,
        sort: AppInsightsSort,
    ): List<AppResourceSnapshot> = when (sort) {
        AppInsightsSort.CACHE -> snapshots.sortedWith(
            compareBy<AppResourceSnapshot> { it.storage.cacheBytes == null }
                .thenByDescending { it.storage.cacheBytes ?: Long.MIN_VALUE }
                .then(nameOrder),
        )

        AppInsightsSort.DATA -> snapshots.sortedWith(
            compareBy<AppResourceSnapshot> { it.storage.dataBytes == null }
                .thenByDescending { it.storage.dataBytes ?: Long.MIN_VALUE }
                .then(nameOrder),
        )

        AppInsightsSort.LAST_USED -> snapshots.sortedWith(
            compareBy<AppResourceSnapshot> { it.usage.lastUsedMillis == null }
                .thenBy { it.usage.lastUsedMillis ?: Long.MAX_VALUE }
                .then(nameOrder),
        )

        AppInsightsSort.STANDBY -> snapshots.sortedWith(
            compareBy<AppResourceSnapshot> { it.usage.standbyBucket == null }
                .thenByDescending { it.usage.standbyBucket ?: Int.MIN_VALUE }
                .then(nameOrder),
        )

        AppInsightsSort.NAME -> snapshots.sortedWith(nameOrder)
    }

    /** Most-neglected apps first; rows without a last-used timestamp are excluded. */
    fun rankUnused(
        snapshots: List<AppResourceSnapshot>,
        nowMillis: Long,
        window: AppUsageWindow,
    ): List<AppResourceSnapshot> = snapshots
        .filter { isUnused(it, nowMillis, window) }
        .sortedWith(
            compareBy<AppResourceSnapshot> { it.usage.lastUsedMillis ?: Long.MAX_VALUE }
                .then(nameOrder),
        )

    fun summarizeUnused(
        snapshots: List<AppResourceSnapshot>,
        nowMillis: Long,
    ): List<AppUnusedWindowSummary> = AppUsageWindow.entries.map { window ->
        val unused = snapshots.filter { isUnused(it, nowMillis, window) }
        AppUnusedWindowSummary(
            window = window,
            appCount = unused.size,
            knownCacheBytes = unused.sumOf { it.storage.cacheBytes ?: 0L },
            cacheUnknownCount = unused.count { it.storage.cacheBytes == null },
        )
    }

    fun knownCacheBytes(snapshots: List<AppResourceSnapshot>): Long =
        snapshots.sumOf { it.storage.cacheBytes ?: 0L }

    fun knownDataBytes(snapshots: List<AppResourceSnapshot>): Long =
        snapshots.sumOf { it.storage.dataBytes ?: 0L }

    fun unknownCacheCount(snapshots: List<AppResourceSnapshot>): Int =
        snapshots.count { it.storage.cacheBytes == null }

    fun unknownUsageCount(snapshots: List<AppResourceSnapshot>): Int =
        snapshots.count { it.usage.lastUsedMillis == null }
}
