package com.privatefix.app.data.local

import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a device/emulator. Kept out of the release-install path deliberately:
 * executing instrumentation replaces the app under test and could disturb local data.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    // Room's versioned schema fixtures are packaged from app/schemas as test assets.

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PhoneMonitorDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrate1To5PreservesAndCreatesTables() {
        migrateAndAssert(TEST_DB, 1, 5, PhoneMonitorDatabase.MIGRATIONS)
    }

    @Test
    fun migrateEachStepIncrementally() {
        (1 until 5).forEach { version ->
            val databaseName = "phone_monitor_migration_step_$version.db"
            val migration = PhoneMonitorDatabase.MIGRATIONS.first { it.endVersion == version + 1 }
            migrateAndAssert(databaseName, version, version + 1, arrayOf(migration))
        }
    }

    private fun migrateAndAssert(
        databaseName: String,
        startVersion: Int,
        targetVersion: Int,
        migrations: Array<Migration>,
    ) {
        try {
            val database = helper.createDatabase(databaseName, startVersion)
            try {
                seedRows(database, startVersion)
            } finally {
                database.close()
            }

            val migratedDatabase = helper.runMigrationsAndValidate(
                databaseName,
                targetVersion,
                true,
                *migrations,
            )
            try {
                assertPreservedRows(migratedDatabase, startVersion)
                if (targetVersion >= 5) {
                    assertArchivedTablesStartEmpty(migratedDatabase)
                }
                assertMigrationObjects(migratedDatabase, targetVersion)
            } finally {
                migratedDatabase.close()
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(databaseName)
        }
    }

    private fun seedRows(database: SupportSQLiteDatabase, version: Int) {
        database.execSQL(
            """INSERT INTO charging_sessions
                (id, startedAtMillis, endedAtMillis, startPercentage, endPercentage, durationMillis,
                 source, averageCurrentMicroAmps, minVoltageMillivolts, maxVoltageMillivolts,
                 averageVoltageMillivolts, minTemperatureCelsius, maxTemperatureCelsius,
                 averagePowerWatts, peakPowerWatts, observedOnly)
                VALUES (101, 1001, 1002, 23, 24, 1000, 'migration-test-charge', -500,
                        3900, 4100, 4000, 24.5, 25.0, 4.0, 5.0, 1)""",
        )
        database.execSQL(
            """INSERT INTO battery_capacity_samples
                (id, timestampMillis, percentage, chargeCounterMicroAmpHours,
                 estimatedFullCapacityMah, method)
                VALUES (102, 2001, 55, 123456, 4200.5, 'migration-test-capacity')""",
        )
        database.execSQL(
            """INSERT INTO diagnostic_reports
                (id, createdAtMillis, title, overallStatus, reportJson, reportText)
                VALUES (103, 3001, 'migration-test-report', 'OK', '{"status":"ok"}', 'retained')""",
        )
        database.execSQL(
            """INSERT INTO maintenance_actions
                (id, performedAtMillis, actionId, title, detail, result)
                VALUES (104, 4001, 'migration-test-action', 'Test action', 'Retain this row', 'done')""",
        )

        if (version >= 2) {
            database.execSQL(
                """INSERT INTO battery_samples
                    (id, timestampMillis, percentage, currentMicroAmps, voltageMillivolts,
                     temperatureCelsius, powerWatts)
                    VALUES (105, 5001, 81, -700, 4020, 26.5, 2.8)""",
            )
        }
        if (version >= 3) {
            database.execSQL(
                """INSERT INTO battery_stats_buckets
                    (id, granularity, bucketStartMillis, sampleCount, percentageCount, avgPercentage,
                     minPercentage, maxPercentage, currentCount, avgCurrentMicroAmps,
                     minCurrentMicroAmps, maxCurrentMicroAmps, voltageCount, avgVoltageMillivolts,
                     minVoltageMillivolts, maxVoltageMillivolts, temperatureCount,
                     avgTemperatureCelsius, minTemperatureCelsius, maxTemperatureCelsius,
                     powerCount, avgPowerWatts, maxPowerWatts)
                    VALUES (106, 'hour', 6001, 2, 2, 80.5, 80, 81, 2, -700.0, -710, -690,
                            2, 4020.0, 4010, 4030, 2, 26.5, 26.0, 27.0, 2, 2.8, 3.0)""",
            )
        }
    }

    private fun assertPreservedRows(database: SupportSQLiteDatabase, startVersion: Int) {
        assertStoredValue(database, "charging_sessions", 101, "source", "migration-test-charge")
        assertStoredValue(database, "battery_capacity_samples", 102, "method", "migration-test-capacity")
        assertStoredValue(database, "diagnostic_reports", 103, "title", "migration-test-report")
        assertStoredValue(database, "maintenance_actions", 104, "actionId", "migration-test-action")
        if (startVersion >= 2) {
            assertStoredValue(database, "battery_samples", 105, "percentage", "81")
        }
        if (startVersion >= 3) {
            assertStoredValue(database, "battery_stats_buckets", 106, "granularity", "hour")
        }
    }

    private fun assertStoredValue(
        database: SupportSQLiteDatabase,
        table: String,
        id: Int,
        column: String,
        expectedValue: String,
    ) {
        val cursor = database.query("SELECT $column FROM $table WHERE id = $id")
        try {
            assertTrue("Expected retained row $id in $table", cursor.moveToFirst())
            assertEquals(expectedValue, cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    /**
     * Migration 5 adds archive tables but must not move or delete active history: the
     * archival pass is an explicit later transaction. A migration that copied rows here
     * would silently change what the user sees.
     */
    private fun assertArchivedTablesStartEmpty(database: SupportSQLiteDatabase) {
        listOf("archived_diagnostic_reports", "archived_maintenance_actions").forEach { table ->
            val cursor = database.query("SELECT COUNT(*) FROM $table")
            try {
                assertTrue("Expected a count row from $table", cursor.moveToFirst())
                assertEquals("$table must stay empty during migration", 0, cursor.getInt(0))
            } finally {
                cursor.close()
            }
        }
    }

    private fun assertMigrationObjects(database: SupportSQLiteDatabase, version: Int) {
        if (version >= 2) assertSchemaObject(database, "table", "battery_samples")
        if (version >= 3) {
            assertSchemaObject(database, "table", "battery_stats_buckets")
            assertSchemaObject(database, "index", "index_battery_stats_buckets_granularity_bucketStartMillis")
            assertSchemaObject(database, "index", "index_battery_stats_buckets_bucketStartMillis")
        }
        if (version >= 4) {
            listOf(
                "index_battery_samples_timestampMillis",
                "index_charging_sessions_startedAtMillis",
                "index_battery_capacity_samples_timestampMillis",
                "index_diagnostic_reports_createdAtMillis",
                "index_maintenance_actions_performedAtMillis",
            ).forEach { assertSchemaObject(database, "index", it) }
        }
        if (version >= 5) {
            assertSchemaObject(database, "table", "archived_diagnostic_reports")
            assertSchemaObject(database, "table", "archived_maintenance_actions")
            listOf(
                "index_archived_diagnostic_reports_originalId",
                "index_archived_diagnostic_reports_createdAtMillis",
                "index_archived_diagnostic_reports_archivedAtMillis",
                "index_archived_diagnostic_reports_overallStatus",
                "index_archived_maintenance_actions_originalId",
                "index_archived_maintenance_actions_performedAtMillis",
                "index_archived_maintenance_actions_archivedAtMillis",
                "index_archived_maintenance_actions_actionId",
            ).forEach { assertSchemaObject(database, "index", it) }
        }
    }

    private fun assertSchemaObject(database: SupportSQLiteDatabase, type: String, name: String) {
        val cursor = database.query(
            "SELECT name FROM sqlite_master WHERE type = ? AND name = ?",
            arrayOf(type, name),
        )
        try {
            assertTrue("Expected $type $name after migration", cursor.moveToFirst())
        } finally {
            cursor.close()
        }
    }

    private companion object {
        const val TEST_DB = "phone_monitor_migration_test.db"
    }
}
