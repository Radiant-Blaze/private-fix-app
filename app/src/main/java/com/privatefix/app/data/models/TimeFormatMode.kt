package com.privatefix.app.data.models

/**
 * User preference for displayed clock times. [SYSTEM] follows the device's own
 * 12/24-hour setting; the explicit options override it for this app only.
 * Exports (CSV, reports, backup file names) keep their fixed machine-readable
 * format so a preference change cannot alter stored data.
 */
enum class TimeFormatMode(val label: String) {
    SYSTEM("System default"),
    HOUR_12("12-hour"),
    HOUR_24("24-hour"),
}
