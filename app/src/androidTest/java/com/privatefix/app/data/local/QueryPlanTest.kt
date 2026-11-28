package com.privatefix.app.data.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 93: verify the hot local-history queries use their declared indexes.
 * These are structural query-plan checks, not timing benchmarks.
 */
@RunWith(AndroidJUnit4::class)
class QueryPlanTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun historyQueriesUseIndexes() {
        val db = PhoneMonitorDatabase.get(context).openHelper.writableDatabase
        assertUsesIndex(
            db,
            "SELECT * FROM diagnostic_reports ORDER BY createdAtMillis DESC LIMIT 50",
            "diagnostic_reports",
        )
        assertUsesIndex(
            db,
            "SELECT * FROM battery_samples WHERE timestampMillis >= 0 ORDER BY timestampMillis LIMIT 500",
            "battery_samples",
        )
        assertUsesIndex(
            db,
            "SELECT * FROM charging_sessions ORDER BY startedAtMillis DESC LIMIT 50",
            "charging_sessions",
        )
        assertUsesIndex(
            db,
            "SELECT * FROM maintenance_actions ORDER BY performedAtMillis DESC LIMIT 50",
            "maintenance_actions",
        )
    }

    private fun assertUsesIndex(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        sql: String,
        table: String,
    ) {
        val details = db.query("EXPLAIN QUERY PLAN $sql").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val index = cursor.getColumnIndex("detail")
                    if (index >= 0) add(cursor.getString(index))
                }
            }
        }
        val plan = details.joinToString(" | ")
        assertTrue(
            "Expected an index-backed plan for $table, saw: $plan",
            details.any { it.contains("USING INDEX", ignoreCase = true) },
        )
    }
}
