package com.privatefix.app.data.models

/**
 * Whether a resource value was read, partially read, or intentionally unavailable.
 * A null byte count is always "unknown", never zero.
 */
enum class ResourceDataState {
    AVAILABLE,
    PARTIAL,
    PERMISSION_REQUIRED,
    NOT_SUPPORTED,
    ERROR,
}

/** StorageStatsManager values for one Linux UID, in bytes. */
data class AppStorageUsage(
    val appBytes: Long? = null,
    val dataBytes: Long? = null,
    val cacheBytes: Long? = null,
    val externalCacheBytes: Long? = null,
    val state: ResourceDataState = ResourceDataState.ERROR,
    val note: String? = null,
) {
    /** Null unless the three primary components were read, so nothing is invented. */
    val totalBytes: Long?
        get() {
            val app = appBytes ?: return null
            val data = dataBytes ?: return null
            val cache = cacheBytes ?: return null
            return app + data + cache
        }
}

/** NetworkStatsManager bucket totals for one Linux UID and transport. */
data class AppNetworkUsage(
    val wifiBytes: Long? = null,
    val mobileBytes: Long? = null,
    val state: ResourceDataState = ResourceDataState.ERROR,
    val windowDays: Int = 30,
    val note: String? = null,
) {
    /** Null unless both transports were read; a missing transport is not treated as zero. */
    val totalBytes: Long?
        get() {
            val wifi = wifiBytes ?: return null
            val mobile = mobileBytes ?: return null
            return wifi + mobile
        }
}

/** UsageStatsManager foreground/last-used data plus the platform standby bucket. */
data class AppUsageMetrics(
    val lastUsedMillis: Long? = null,
    val foregroundMillis: Long? = null,
    val standbyBucket: Int? = null,
    val standbyBucketPackage: String? = null,
    val state: ResourceDataState = ResourceDataState.ERROR,
    val note: String? = null,
)

/**
 * One launcher-visible Linux UID. Android shares a UID between packages with
 * `sharedUserId`; StorageStatsManager and NetworkStatsManager report per UID,
 * so those counters are UID totals and every package in the group is listed.
 */
data class AppResourceSnapshot(
    val uid: Int,
    val packageNames: List<String>,
    val label: String,
    val storage: AppStorageUsage = AppStorageUsage(),
    val network: AppNetworkUsage = AppNetworkUsage(),
    val usage: AppUsageMetrics = AppUsageMetrics(),
) {
    val primaryPackageName: String get() = packageNames.firstOrNull().orEmpty()
    val isSharedUid: Boolean get() = packageNames.size > 1

    val isPartial: Boolean
        get() = storage.state == ResourceDataState.PARTIAL ||
            network.state == ResourceDataState.PARTIAL ||
            usage.state == ResourceDataState.PARTIAL ||
            storage.state == ResourceDataState.ERROR ||
            network.state == ResourceDataState.ERROR ||
            usage.state == ResourceDataState.ERROR
}

/** Result of one App Insights read; warnings explain unavailable fields. */
data class AppResourceReport(
    val generatedAtMillis: Long,
    val usageAccessGranted: Boolean,
    val windowDays: Int,
    val units: List<AppResourceSnapshot> = emptyList(),
    val warnings: List<String> = emptyList(),
) {
    val partial: Boolean
        get() = warnings.isNotEmpty() || units.any { it.isPartial }

    val sharedUidCount: Int get() = units.count { it.isSharedUid }
}

/** One row of the lightweight network-only report used by the Network screen. */
data class AppNetworkUsageEntry(
    val uid: Int,
    val label: String,
    val packageNames: List<String>,
    val wifiBytes: Long? = null,
    val mobileBytes: Long? = null,
    val state: ResourceDataState = ResourceDataState.ERROR,
    val note: String? = null,
) {
    val primaryPackageName: String get() = packageNames.firstOrNull().orEmpty()
    val isSharedUid: Boolean get() = packageNames.size > 1

    /** Only a known pair is shown as a total; otherwise the transports stay separate. */
    val totalBytes: Long?
        get() {
            val wifi = wifiBytes ?: return null
            val mobile = mobileBytes ?: return null
            return wifi + mobile
        }
}

data class AppNetworkUsageReport(
    val generatedAtMillis: Long,
    val usageAccessGranted: Boolean,
    val windowDays: Int,
    val entries: List<AppNetworkUsageEntry> = emptyList(),
    val warnings: List<String> = emptyList(),
) {
    val partial: Boolean
        get() = warnings.isNotEmpty() || entries.any {
            it.state == ResourceDataState.PARTIAL ||
                it.state == ResourceDataState.ERROR ||
                it.state == ResourceDataState.PERMISSION_REQUIRED
        }
}
