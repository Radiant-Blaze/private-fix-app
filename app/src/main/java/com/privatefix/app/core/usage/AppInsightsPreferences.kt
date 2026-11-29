package com.privatefix.app.core.usage

import android.content.Context

/**
 * Local opt-in for App Insights. Kept in its own preferences file rather than the
 * shared settings store so the feature remains self-contained. Collection stays
 * disabled until the user explicitly enables it and grants Usage Access.
 */
class AppInsightsPreferences(context: Context) {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    companion object {
        const val PREFERENCES_NAME = "app_insights_preferences"
        const val KEY_ENABLED = "opt_in_enabled"
    }
}
