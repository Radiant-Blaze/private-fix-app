package com.privatefix.app.domain.batterycoach

/**
 * Optional "charging passed 80%" reminder. The rule is deliberately small:
 *
 * - at most one reminder per charging session;
 * - an observed unplug resets every latch;
 * - the persisted session key stops a duplicate when the monitor restarts in
 *   the middle of a session;
 * - while charging state is unknown-but-plugged, nothing is repeated.
 *
 * The policy is pure so the foreground service and unit tests share one rule.
 */
object ChargeAlertPolicy {

    /** Fixed threshold for v1.4.0; exposed so the copy and the rule cannot drift. */
    const val DEFAULT_THRESHOLD_PERCENT = 80

    private const val MIN_THRESHOLD_PERCENT = 50
    private const val MAX_THRESHOLD_PERCENT = 100

    fun normalizeThreshold(percent: Int): Int =
        percent.coerceIn(MIN_THRESHOLD_PERCENT, MAX_THRESHOLD_PERCENT)

    fun evaluate(input: ChargeAlertInput): ChargeAlertDecision {
        // Unplugged (or discharging) ends the session and clears the latches.
        if (!input.charging) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = false,
                notifiedSessionStartedAtMillis = null,
            )
        }
        // A disabled reminder neither fires nor rewrites the latch: re-enabling in
        // the same session must not produce a second alert.
        if (!input.enabled) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = input.latchedSinceUnplug,
                notifiedSessionStartedAtMillis = input.notifiedSessionStartedAtMillis,
            )
        }
        val percentage = input.percentage
        if (percentage == null) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = input.latchedSinceUnplug,
                notifiedSessionStartedAtMillis = input.notifiedSessionStartedAtMillis,
            )
        }
        val sessionStartedAt = input.sessionStartedAtMillis
        // A known session that already alerted is never repeated, even after a
        // process restart restored the persisted key.
        if (sessionStartedAt != null && sessionStartedAt == input.notifiedSessionStartedAtMillis) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = true,
                notifiedSessionStartedAtMillis = input.notifiedSessionStartedAtMillis,
            )
        }
        if (input.latchedSinceUnplug) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = true,
                notifiedSessionStartedAtMillis = input.notifiedSessionStartedAtMillis,
            )
        }
        // The session tracker has not reported the session yet, but a previous
        // alert key survived: wait one tick instead of risking a duplicate.
        if (sessionStartedAt == null && input.notifiedSessionStartedAtMillis != null) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = input.latchedSinceUnplug,
                notifiedSessionStartedAtMillis = input.notifiedSessionStartedAtMillis,
            )
        }
        if (percentage < normalizeThreshold(input.thresholdPercent)) {
            return ChargeAlertDecision(
                notify = false,
                latchedSinceUnplug = false,
                notifiedSessionStartedAtMillis = input.notifiedSessionStartedAtMillis,
            )
        }
        return ChargeAlertDecision(
            notify = true,
            latchedSinceUnplug = true,
            notifiedSessionStartedAtMillis = sessionStartedAt
                ?: input.notifiedSessionStartedAtMillis,
        )
    }
}

data class ChargeAlertInput(
    val enabled: Boolean,
    val thresholdPercent: Int,
    val charging: Boolean,
    val percentage: Int?,
    val latchedSinceUnplug: Boolean,
    val sessionStartedAtMillis: Long?,
    val notifiedSessionStartedAtMillis: Long?,
)

data class ChargeAlertDecision(
    val notify: Boolean,
    val latchedSinceUnplug: Boolean,
    val notifiedSessionStartedAtMillis: Long?,
)
