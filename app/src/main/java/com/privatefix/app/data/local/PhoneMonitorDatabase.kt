package com.privatefix.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        ChargingSessionEntity::class,
        BatteryCapacitySampleEntity::class,
        DiagnosticReportEntity::class,
        MaintenanceActionEntity::class,
        BatterySampleEntity::class,
        BatteryStatsBucketEntity::class,
        ArchivedDiagnosticReportEntity::class,
        ArchivedMaintenanceActionEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class PhoneMonitorDatabase : RoomDatabase() {

    abstract fun dao(): PhoneMonitorDao

    companion object {
        const val SCHEMA_VERSION = 5
        @Volatile
        private var instance: PhoneMonitorDatabase? = null

        fun get(context: Context): PhoneMonitorDatabase {
            return instance ?: synchronized(this) {
                instance ?: run {
                    // SQLCipher's native core must be loaded before any keying or
                    // sqlcipher_export call, including plaintext migration.
                    System.loadLibrary("sqlcipher")
                    val passphrase = DatabaseEncryption.forApp(context).passphraseForOpen()
                    val builder = Room.databaseBuilder(
                        context.applicationContext,
                        PhoneMonitorDatabase::class.java,
                        DatabaseEncryption.DEFAULT_DATABASE_NAME,
                    )
                        .addMigrations(*MIGRATIONS)
                        // Never wipe local history on a schema change. Add an explicit
                        // Migration for every future version bump.
                    if (passphrase != null) {
                        builder.openHelperFactory(SupportOpenHelperFactory(passphrase))
                    }
                    builder.build().also { instance = it }
                }
            }
        }

        val MIGRATIONS: Array<Migration> by lazy {
            arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS battery_samples (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMillis INTEGER NOT NULL,
                        percentage INTEGER,
                        currentMicroAmps INTEGER,
                        voltageMillivolts INTEGER,
                        temperatureCelsius REAL,
                        powerWatts REAL
                    )
                    """.trimIndent(),
                )
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS battery_stats_buckets (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        granularity TEXT NOT NULL,
                        bucketStartMillis INTEGER NOT NULL,
                        sampleCount INTEGER NOT NULL,
                        percentageCount INTEGER NOT NULL,
                        avgPercentage REAL,
                        minPercentage INTEGER,
                        maxPercentage INTEGER,
                        currentCount INTEGER NOT NULL,
                        avgCurrentMicroAmps REAL,
                        minCurrentMicroAmps INTEGER,
                        maxCurrentMicroAmps INTEGER,
                        voltageCount INTEGER NOT NULL,
                        avgVoltageMillivolts REAL,
                        minVoltageMillivolts INTEGER,
                        maxVoltageMillivolts INTEGER,
                        temperatureCount INTEGER NOT NULL,
                        avgTemperatureCelsius REAL,
                        minTemperatureCelsius REAL,
                        maxTemperatureCelsius REAL,
                        powerCount INTEGER NOT NULL,
                        avgPowerWatts REAL,
                        maxPowerWatts REAL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "index_battery_stats_buckets_granularity_bucketStartMillis " +
                        "ON battery_stats_buckets (granularity, bucketStartMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_battery_stats_buckets_bucketStartMillis " +
                        "ON battery_stats_buckets (bucketStartMillis)",
                )
            }
        }

        /**
         * Adds timestamp indexes used by the "since"/"before" range queries and the
         * ORDER BY ... LIMIT lists. Without them every prune and history read scans
         * the whole table.
         */
        /**
         * Archive tables are additive: active history is untouched until the
         * transactional archival pass copies and removes eligible rows.
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS archived_diagnostic_reports (
                        archiveId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        originalId INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        overallStatus TEXT NOT NULL,
                        reportJson TEXT NOT NULL,
                        reportText TEXT NOT NULL,
                        archivedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_archived_diagnostic_reports_originalId " +
                        "ON archived_diagnostic_reports (originalId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_archived_diagnostic_reports_createdAtMillis " +
                        "ON archived_diagnostic_reports (createdAtMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_archived_diagnostic_reports_archivedAtMillis " +
                        "ON archived_diagnostic_reports (archivedAtMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_archived_diagnostic_reports_overallStatus " +
                        "ON archived_diagnostic_reports (overallStatus)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS archived_maintenance_actions (
                        archiveId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        originalId INTEGER NOT NULL,
                        performedAtMillis INTEGER NOT NULL,
                        actionId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        detail TEXT NOT NULL,
                        result TEXT NOT NULL,
                        archivedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_archived_maintenance_actions_originalId " +
                        "ON archived_maintenance_actions (originalId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_archived_maintenance_actions_performedAtMillis " +
                        "ON archived_maintenance_actions (performedAtMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_archived_maintenance_actions_archivedAtMillis " +
                        "ON archived_maintenance_actions (archivedAtMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_archived_maintenance_actions_actionId " +
                        "ON archived_maintenance_actions (actionId)",
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_battery_samples_timestampMillis " +
                        "ON battery_samples (timestampMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_charging_sessions_startedAtMillis " +
                        "ON charging_sessions (startedAtMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_battery_capacity_samples_timestampMillis " +
                        "ON battery_capacity_samples (timestampMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_diagnostic_reports_createdAtMillis " +
                        "ON diagnostic_reports (createdAtMillis)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_maintenance_actions_performedAtMillis " +
                        "ON maintenance_actions (performedAtMillis)",
                )
            }
        }
    }
}
