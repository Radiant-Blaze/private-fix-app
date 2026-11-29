package com.privatefix.app.domain.appinsights

import java.util.Locale

/** A launcher-visible package and the Linux UID it runs under. */
data class LauncherPackage(
    val packageName: String,
    val label: String,
    val uid: Int,
)

/**
 * Packages that share a UID also share StorageStatsManager and NetworkStatsManager
 * counters. Grouping before querying avoids duplicate reads and makes the UID-wide
 * nature of the numbers explicit in the UI.
 */
data class AppUidGroup(
    val uid: Int,
    val packages: List<LauncherPackage>,
) {
    val label: String get() = packages.first().label
    val packageNames: List<String> get() = packages.map { it.packageName }
    val isSharedUid: Boolean get() = packages.size > 1
}

object AppResourceAggregation {

    fun groupByUid(packages: List<LauncherPackage>): List<AppUidGroup> = packages
        .distinctBy { it.packageName }
        .groupBy { it.uid }
        .map { (uid, group) ->
            AppUidGroup(
                uid = uid,
                packages = group.sortedWith(
                    compareBy<LauncherPackage>(
                        { it.label.lowercase(Locale.ROOT) },
                        { it.packageName },
                    ),
                ),
            )
        }
        .sortedWith(
            compareBy<AppUidGroup>(
                { it.label.lowercase(Locale.ROOT) },
                { it.uid },
            ),
        )
}
