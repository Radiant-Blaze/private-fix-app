package com.privatefix.app.domain.appinsights

import com.privatefix.app.data.models.AppNetworkUsage
import com.privatefix.app.data.models.AppResourceSnapshot
import com.privatefix.app.data.models.AppStorageUsage
import com.privatefix.app.data.models.AppUsageMetrics
import com.privatefix.app.data.models.ResourceDataState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppInsightsPolicyTest {

    private val now = 2_000_000_000_000L

    private fun snapshot(
        uid: Int = 10_000,
        packageName: String = "com.example.app",
        label: String = "Example",
        cache: Long? = 10L,
        data: Long? = 100L,
        lastUsed: Long? = null,
        standby: Int? = null,
        wifi: Long? = 0L,
        mobile: Long? = 0L,
        packages: List<String> = listOf(packageName),
        storageState: ResourceDataState = ResourceDataState.AVAILABLE,
        usageState: ResourceDataState = ResourceDataState.AVAILABLE,
    ): AppResourceSnapshot = AppResourceSnapshot(
        uid = uid,
        packageNames = packages,
        label = label,
        storage = AppStorageUsage(
            appBytes = 1L,
            dataBytes = data,
            cacheBytes = cache,
            state = storageState,
        ),
        network = AppNetworkUsage(
            wifiBytes = wifi,
            mobileBytes = mobile,
            state = ResourceDataState.AVAILABLE,
        ),
        usage = AppUsageMetrics(
            lastUsedMillis = lastUsed,
            standbyBucket = standby,
            state = usageState,
        ),
    )

    @Test
    fun thirtyDayBoundaryIsInclusive() {
        val exactlyThirty = snapshot(lastUsed = now - 30 * DAY_MILLIS)
        val oneMillisecondInside = snapshot(lastUsed = now - 30 * DAY_MILLIS + 1L)

        assertTrue(AppInsightsPolicy.isUnused(exactlyThirty, now, AppUsageWindow.THIRTY))
        assertFalse(AppInsightsPolicy.isUnused(oneMillisecondInside, now, AppUsageWindow.THIRTY))
        assertFalse(AppInsightsPolicy.isUnused(exactlyThirty, now, AppUsageWindow.SIXTY))
    }

    @Test
    fun sixtyAndNinetyDayBoundariesUseTheirOwnCutoffs() {
        val exactlySixty = snapshot(lastUsed = now - 60 * DAY_MILLIS)
        val exactlyNinety = snapshot(lastUsed = now - 90 * DAY_MILLIS)
        val justInsideNinety = snapshot(lastUsed = now - 90 * DAY_MILLIS + 1L)

        assertTrue(AppInsightsPolicy.isUnused(exactlySixty, now, AppUsageWindow.THIRTY))
        assertTrue(AppInsightsPolicy.isUnused(exactlySixty, now, AppUsageWindow.SIXTY))
        assertFalse(AppInsightsPolicy.isUnused(exactlySixty, now, AppUsageWindow.NINETY))

        assertFalse(AppInsightsPolicy.isUnused(justInsideNinety, now, AppUsageWindow.NINETY))
        assertTrue(AppInsightsPolicy.isUnused(exactlyNinety, now, AppUsageWindow.NINETY))
    }

    @Test
    fun missingUsageIsNeverClaimedAsUnused() {
        val unknown = snapshot(lastUsed = null)
        val zero = snapshot(lastUsed = 0L)
        val future = snapshot(lastUsed = now + DAY_MILLIS)
        val all = listOf(unknown, zero, future)

        AppUsageWindow.entries.forEach { window ->
            assertFalse(AppInsightsPolicy.isUnused(unknown, now, window))
            assertFalse(AppInsightsPolicy.isUnused(zero, now, window))
            assertFalse(AppInsightsPolicy.isUnused(future, now, window))
            assertTrue(AppInsightsPolicy.filter(all, unusedFilter(window), now).isEmpty())
        }

        assertEquals(listOf(unknown), AppInsightsPolicy.filter(all, AppInsightsFilter.USAGE_UNKNOWN, now))
        assertEquals(1, AppInsightsPolicy.unknownUsageCount(all))
    }

    @Test
    fun unusedFilterSelectsOnlyTheRequestedWindow() {
        val stale45 = snapshot(uid = 1, lastUsed = now - 45 * DAY_MILLIS)
        val stale75 = snapshot(uid = 2, lastUsed = now - 75 * DAY_MILLIS)
        val fresh = snapshot(uid = 3, lastUsed = now - 5 * DAY_MILLIS)
        val all = listOf(stale45, stale75, fresh)

        assertEquals(
            listOf(stale45, stale75),
            AppInsightsPolicy.filter(all, AppInsightsFilter.UNUSED_30, now),
        )
        assertEquals(
            listOf(stale75),
            AppInsightsPolicy.filter(all, AppInsightsFilter.UNUSED_60, now),
        )
        assertTrue(AppInsightsPolicy.filter(all, AppInsightsFilter.UNUSED_90, now).isEmpty())
    }

    @Test
    fun cacheAndDataSortsKeepUnknownValuesLast() {
        val small = snapshot(uid = 1, label = "Small", cache = 10L, data = 1_000L)
        val large = snapshot(uid = 2, label = "Large", cache = 900L, data = 50L)
        val unknown = snapshot(
            uid = 3,
            label = "Unknown",
            cache = null,
            data = null,
            storageState = ResourceDataState.ERROR,
        )

        assertEquals(
            listOf(large, small, unknown),
            AppInsightsPolicy.sort(listOf(small, unknown, large), AppInsightsSort.CACHE),
        )
        assertEquals(
            listOf(small, large, unknown),
            AppInsightsPolicy.sort(listOf(small, unknown, large), AppInsightsSort.DATA),
        )
    }

    @Test
    fun lastUsedSortIsOldestFirstAndUnknownLast() {
        val recent = snapshot(uid = 1, lastUsed = now - DAY_MILLIS)
        val oldest = snapshot(uid = 2, lastUsed = now - 40 * DAY_MILLIS)
        val unknown = snapshot(uid = 3, lastUsed = null)

        assertEquals(
            listOf(oldest, recent, unknown),
            AppInsightsPolicy.sort(listOf(recent, unknown, oldest), AppInsightsSort.LAST_USED),
        )
    }

    @Test
    fun standbySortPutsRareBucketsFirstAndUnknownLast() {
        val active = snapshot(uid = 1, standby = 10)
        val rare = snapshot(uid = 2, standby = 40)
        val workingSet = snapshot(uid = 3, standby = 20)
        val unknown = snapshot(uid = 4, standby = null)

        assertEquals(
            listOf(rare, workingSet, active, unknown),
            AppInsightsPolicy.sort(
                listOf(active, unknown, rare, workingSet),
                AppInsightsSort.STANDBY,
            ),
        )
    }

    @Test
    fun summariesCountEachWindowAndOnlyKnownCache() {
        val stale45 = snapshot(uid = 1, cache = 100L, lastUsed = now - 45 * DAY_MILLIS)
        val stale75 = snapshot(uid = 2, cache = 200L, lastUsed = now - 75 * DAY_MILLIS)
        val stale40UnknownCache = snapshot(
            uid = 3,
            cache = null,
            lastUsed = now - 40 * DAY_MILLIS,
            storageState = ResourceDataState.ERROR,
        )
        val fresh = snapshot(uid = 4, cache = 300L, lastUsed = now - 10 * DAY_MILLIS)
        val unknown = snapshot(uid = 5, cache = 400L, lastUsed = null)

        val summaries = AppInsightsPolicy.summarizeUnused(
            listOf(stale45, stale75, stale40UnknownCache, fresh, unknown),
            now,
        ).associateBy { it.window }

        assertEquals(3, summaries.getValue(AppUsageWindow.THIRTY).appCount)
        assertEquals(300L, summaries.getValue(AppUsageWindow.THIRTY).knownCacheBytes)
        assertEquals(1, summaries.getValue(AppUsageWindow.THIRTY).cacheUnknownCount)

        assertEquals(1, summaries.getValue(AppUsageWindow.SIXTY).appCount)
        assertEquals(200L, summaries.getValue(AppUsageWindow.SIXTY).knownCacheBytes)

        assertEquals(0, summaries.getValue(AppUsageWindow.NINETY).appCount)
    }

    @Test
    fun rankUnusedPlacesMostNeglectedFirstAndExcludesUnknown() {
        val stale45 = snapshot(uid = 1, label = "A", lastUsed = now - 45 * DAY_MILLIS)
        val stale70 = snapshot(uid = 2, label = "B", lastUsed = now - 70 * DAY_MILLIS)
        val unknown = snapshot(uid = 3, label = "C", lastUsed = null)
        val fresh = snapshot(uid = 4, label = "D", lastUsed = now - DAY_MILLIS)

        assertEquals(
            listOf(stale70, stale45),
            AppInsightsPolicy.rankUnused(
                listOf(stale45, unknown, stale70, fresh),
                now,
                AppUsageWindow.THIRTY,
            ),
        )
    }

    @Test
    fun missingByteCountsStayNullInsteadOfBecomingZero() {
        val missing = snapshot(
            cache = null,
            data = null,
            wifi = null,
            mobile = 512L,
        )

        assertNull(missing.storage.totalBytes)
        assertNull(missing.network.totalBytes)
        assertEquals(0L, AppInsightsPolicy.knownCacheBytes(listOf(missing)))
        assertEquals(1, AppInsightsPolicy.unknownCacheCount(listOf(missing)))
    }

    private fun unusedFilter(window: AppUsageWindow): AppInsightsFilter = when (window) {
        AppUsageWindow.THIRTY -> AppInsightsFilter.UNUSED_30
        AppUsageWindow.SIXTY -> AppInsightsFilter.UNUSED_60
        AppUsageWindow.NINETY -> AppInsightsFilter.UNUSED_90
    }
}
