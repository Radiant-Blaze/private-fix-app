package com.privatefix.app.data.models

/**
 * How often WorkManager may run the notify-only storage scan. Off is the default:
 * the scheduled scan is opt-in and never required for manual Storage Care use.
 */
enum class StorageScanInterval(val label: String, val intervalMillis: Long) {
    OFF("Off", 0L),
    DAILY("Daily", 24L * 60L * 60L * 1000L),
    WEEKLY("Weekly", 7L * 24L * 60L * 60L * 1000L),
    MONTHLY("Monthly", 30L * 24L * 60L * 60L * 1000L),
}
