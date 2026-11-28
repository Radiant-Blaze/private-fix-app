package com.privatefix.app.data.models

enum class AutoBackupInterval(
    val label: String,
    val intervalMillis: Long,
) {
    DAILY("Daily", 24L * 60L * 60L * 1000L),
    WEEKLY("Weekly", 7L * 24L * 60L * 60L * 1000L),
    MONTHLY("Monthly", 30L * 24L * 60L * 60L * 1000L),
}
