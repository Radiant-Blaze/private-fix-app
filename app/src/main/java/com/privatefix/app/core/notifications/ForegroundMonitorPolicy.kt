package com.privatefix.app.core.notifications

import android.content.pm.ServiceInfo

/**
 * Foreground-service types used by this app, kept separate from [android.content.pm.ServiceInfo]
 * so the documented time-limit matrix is a pure, unit-testable table.
 *
 * Official rules (https://developer.android.com/develop/background-work/services/fgs/timeout):
 * - `dataSync` and `mediaProcessing`: six hours in a 24-hour window, per app and shared by type.
 * - `shortService`: about three minutes, not sticky.
 * - `specialUse`: no documented platform time limit and therefore no [android.app.Service.onTimeout] delivery.
 *
 * The battery monitor is declared `specialUse`; the table below exists so the app never invents
 * a timeout for it and so the guard still behaves correctly if a future service uses a limited type.
 */
enum class MonitorServiceType {
    SPECIAL_USE,
    DATA_SYNC,
    MEDIA_PROCESSING,
    SHORT_SERVICE,
    OTHER,
}

object ForegroundMonitorPolicy {

    const val SIX_HOURS_MILLIS = 6L * 60L * 60L * 1_000L
    const val SHORT_SERVICE_LIMIT_MILLIS = 3L * 60L * 1_000L

    /**
     * Returns the documented platform allowance, or null when Android does not document one.
     * A null result means the app must not schedule its own "timeout": doing so would stop a
     * valid monitor early and would misrepresent a platform event that cannot occur.
     */
    fun documentedTimeLimitMillis(type: MonitorServiceType): Long? = when (type) {
        MonitorServiceType.DATA_SYNC,
        MonitorServiceType.MEDIA_PROCESSING,
        -> SIX_HOURS_MILLIS
        MonitorServiceType.SHORT_SERVICE -> SHORT_SERVICE_LIMIT_MILLIS
        MonitorServiceType.SPECIAL_USE,
        MonitorServiceType.OTHER,
        -> null
    }

    fun expectsPlatformTimeout(type: MonitorServiceType): Boolean =
        documentedTimeLimitMillis(type) != null

    /**
     * Maps the framework's `foregroundServiceType` mask (delivered by
     * [android.app.Service.onTimeout]) to the policy enum. Unrecognised masks are treated as
     * [MonitorServiceType.OTHER], which also has no documented time limit.
     */
    fun monitorTypeFor(foregroundServiceType: Int): MonitorServiceType = when (foregroundServiceType) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC -> MonitorServiceType.DATA_SYNC
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING -> MonitorServiceType.MEDIA_PROCESSING
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE -> MonitorServiceType.SHORT_SERVICE
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE -> MonitorServiceType.SPECIAL_USE
        else -> MonitorServiceType.OTHER
    }

    /**
     * Stop reason for a real [android.app.Service.onTimeout] callback. `specialUse` keeps a distinct,
     * accurate message instead of pretending a documented limit expired.
     */
    fun timeoutStopReason(type: MonitorServiceType): String =
        if (documentedTimeLimitMillis(type) != null) {
            "Android stopped the foreground monitor after its time limit."
        } else {
            "Android reported a foreground timeout for a service type with no documented " +
                "time limit; the monitor was stopped."
        }

    /** Stop reason emitted by [ForegroundRuntimeAllowance] for a time-limited service type. */
    fun allowanceStopReason(type: MonitorServiceType): String =
        "The foreground monitor reached Android's documented time limit for ${type.name}."
}

/**
 * App-side allowance guard. It is a real timer rather than a synthetic `onTimeout`:
 * - for `dataSync` / `mediaProcessing` / `shortService` it reports when the documented
 *   allowance has elapsed, so the service can stop itself cleanly before the platform kills it;
 * - for `specialUse` it never reports a timeout, because Android documents none.
 *
 * The clock is injectable so the transition can be unit-tested without waiting hours.
 */
class ForegroundRuntimeAllowance(
    private val type: MonitorServiceType,
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private val startedAtMillis: Long = clock()

    fun elapsedMillis(): Long = (clock() - startedAtMillis).coerceAtLeast(0L)

    fun exceeded(): Boolean =
        ForegroundMonitorPolicy.documentedTimeLimitMillis(type)?.let { elapsedMillis() >= it } ?: false
}
