package com.privatefix.app.data.models

enum class AutoAuditInterval(val label: String, val intervalMillis: Long) {
    OFF("Off", 0L),
    DAILY("Daily", 24L * 60L * 60L * 1000L),
    WEEKLY("Weekly", 7L * 24L * 60L * 60L * 1000L),
    MONTHLY("Monthly", 30L * 24L * 60L * 60L * 1000L),
}
