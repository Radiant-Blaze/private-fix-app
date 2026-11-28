package com.privatefix.app.data.repositories

import java.util.Calendar

/** Calendar-month retention, so "12 months" is a real date shift rather than 365 days. */
object RetentionPolicy {

    const val DEFAULT_MONTHS = 12
    val SELECTABLE_MONTHS = listOf(6, 12, 24, 36)

    fun cutoffMillis(nowMillis: Long, months: Int): Long {
        require(months > 0) { "Retention months must be positive" }
        return Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.MONTH, -months)
        }.timeInMillis
    }
}
