package com.privatefix.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Update
import androidx.room.Query
import androidx.paging.PagingSource
import kotlinx.coroutines.flow.Flow

@Dao
interface PhoneMonitorDao {

    @Insert
    suspend fun insertSession(session: ChargingSessionEntity): Long

    @Query("SELECT * FROM charging_sessions ORDER BY startedAtMillis DESC LIMIT :limit")
    fun observeSessions(limit: Int = 50): Flow<List<ChargingSessionEntity>>

    @Query("SELECT * FROM charging_sessions ORDER BY startedAtMillis DESC")
    suspend fun allSessions(): List<ChargingSessionEntity>

    @Query("DELETE FROM charging_sessions")
    suspend fun clearSessions()

    @Insert
    suspend fun insertCapacitySample(sample: BatteryCapacitySampleEntity)

    @Query("SELECT * FROM battery_capacity_samples ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeCapacitySamples(limit: Int = 120): Flow<List<BatteryCapacitySampleEntity>>

    @Query("SELECT * FROM battery_capacity_samples ORDER BY timestampMillis DESC LIMIT 1")
    suspend fun latestCapacitySample(): BatteryCapacitySampleEntity?

    @Query("DELETE FROM battery_capacity_samples")
    suspend fun clearCapacitySamples()

    @Insert
    suspend fun insertReport(report: DiagnosticReportEntity): Long

    @Update
    suspend fun updateReport(report: DiagnosticReportEntity): Int

    @Query("SELECT * FROM diagnostic_reports ORDER BY createdAtMillis DESC LIMIT :limit")
    fun observeReports(limit: Int = 50): Flow<List<DiagnosticReportEntity>>

    @Query("SELECT * FROM diagnostic_reports ORDER BY createdAtMillis ASC")
    suspend fun allReports(): List<DiagnosticReportEntity>

    @Query("SELECT * FROM diagnostic_reports WHERE id = :id LIMIT 1")
    suspend fun reportById(id: Long): DiagnosticReportEntity?

    @Query("SELECT * FROM diagnostic_reports WHERE createdAtMillis < :cutoffMillis ORDER BY createdAtMillis ASC")
    suspend fun reportsOlderThan(cutoffMillis: Long): List<DiagnosticReportEntity>

    @Query("SELECT * FROM diagnostic_reports WHERE createdAtMillis = :timestampMillis ORDER BY id ASC LIMIT 1")
    suspend fun reportByTimestamp(timestampMillis: Long): DiagnosticReportEntity?

    @Query("DELETE FROM diagnostic_reports")
    suspend fun clearReports()

    @Query("DELETE FROM diagnostic_reports WHERE createdAtMillis < :cutoffMillis")
    suspend fun deleteReportsOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM diagnostic_reports WHERE id = :id")
    suspend fun deleteReportById(id: Long): Int

    @Insert
    suspend fun insertMaintenanceAction(action: MaintenanceActionEntity): Long

    @Query("SELECT * FROM maintenance_actions ORDER BY performedAtMillis DESC LIMIT :limit")
    fun observeMaintenanceActions(limit: Int = 50): Flow<List<MaintenanceActionEntity>>

    @Query("SELECT * FROM maintenance_actions ORDER BY performedAtMillis ASC")
    suspend fun allMaintenanceActions(): List<MaintenanceActionEntity>

    @Query("SELECT * FROM maintenance_actions WHERE performedAtMillis < :cutoffMillis ORDER BY performedAtMillis ASC")
    suspend fun maintenanceActionsOlderThan(cutoffMillis: Long): List<MaintenanceActionEntity>

    @Query("SELECT * FROM maintenance_actions WHERE id = :id LIMIT 1")
    suspend fun maintenanceActionById(id: Long): MaintenanceActionEntity?

    @Query(
        "SELECT * FROM maintenance_actions WHERE performedAtMillis = :performedAtMillis " +
            "AND actionId = :actionId ORDER BY id ASC LIMIT 1",
    )
    suspend fun maintenanceActionByKey(performedAtMillis: Long, actionId: String): MaintenanceActionEntity?

    @Query("DELETE FROM maintenance_actions WHERE performedAtMillis < :cutoffMillis")
    suspend fun deleteMaintenanceActionsOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM maintenance_actions WHERE id = :id")
    suspend fun deleteMaintenanceActionById(id: Long): Int

    @Query("DELETE FROM maintenance_actions")
    suspend fun clearMaintenanceActions()

    @Insert
    suspend fun insertBatterySample(sample: BatterySampleEntity)

    @Query("SELECT MAX(timestampMillis) FROM battery_samples")
    suspend fun latestBatterySampleTimestamp(): Long?

    @Query("SELECT COUNT(*) FROM battery_samples")
    suspend fun countBatterySamples(): Int

    @Query("SELECT COUNT(*) FROM charging_sessions")
    suspend fun countChargingSessions(): Int

    @Query("SELECT * FROM battery_samples WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis ASC")
    fun observeBatterySamplesSince(sinceMillis: Long): Flow<List<BatterySampleEntity>>

    @Query("DELETE FROM battery_samples WHERE timestampMillis < :beforeMillis")
    suspend fun deleteBatterySamplesBefore(beforeMillis: Long)

    @Query("DELETE FROM battery_samples")
    suspend fun clearBatterySamples()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBatteryStatsBucket(bucket: BatteryStatsBucketEntity): Long

    @Query(
        "SELECT * FROM battery_stats_buckets " +
            "WHERE granularity = :granularity AND bucketStartMillis = :bucketStartMillis LIMIT 1",
    )
    suspend fun findBatteryStatsBucket(
        granularity: String,
        bucketStartMillis: Long,
    ): BatteryStatsBucketEntity?

    @Query("SELECT * FROM battery_stats_buckets ORDER BY bucketStartMillis ASC")
    fun observeBatteryStatsBuckets(): Flow<List<BatteryStatsBucketEntity>>

    @Query("SELECT COUNT(*) FROM battery_stats_buckets")
    suspend fun countBatteryStatsBuckets(): Int

    @Query(
        "SELECT * FROM battery_samples WHERE timestampMillis >= :sinceMillis " +
            "ORDER BY timestampMillis ASC",
    )
    suspend fun batterySamplesSince(sinceMillis: Long): List<BatterySampleEntity>

    @Query(
        "DELETE FROM battery_stats_buckets " +
            "WHERE granularity IN ('HOUR', 'DAY') AND bucketStartMillis < :beforeMillis",
    )
    suspend fun deleteBatteryStatsHourDayBefore(beforeMillis: Long)

    @Query(
        "DELETE FROM battery_stats_buckets " +
            "WHERE granularity = 'WEEK' AND bucketStartMillis < :beforeMillis",
    )
    suspend fun deleteBatteryStatsWeekBefore(beforeMillis: Long)

    @Query("DELETE FROM battery_stats_buckets")
    suspend fun clearBatteryStatsBuckets()

    // --- Legacy archive ---------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArchivedReports(reports: List<ArchivedDiagnosticReportEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArchivedMaintenanceActions(
        actions: List<ArchivedMaintenanceActionEntity>,
    ): List<Long>

    @Query(
        "SELECT * FROM archived_diagnostic_reports ORDER BY createdAtMillis DESC " +
            "LIMIT :limit OFFSET :offset",
    )
    suspend fun archivedReportsPage(limit: Int, offset: Int): List<ArchivedDiagnosticReportEntity>

    /**
     * Paging 3 source for the legacy archive. Room invalidates it whenever any
     * archived report changes, so restore/delete/clear refresh the visible page
     * without an explicit reload. Filtering happens in the presentation layer so
     * the exact search/date/status semantics stay identical to the prior UI.
     */
    @Query("SELECT * FROM archived_diagnostic_reports ORDER BY createdAtMillis DESC")
    fun archivedReportsPagingSource(): PagingSource<Int, ArchivedDiagnosticReportEntity>

    @Query("SELECT * FROM archived_maintenance_actions ORDER BY performedAtMillis DESC")
    fun archivedMaintenanceActionsPagingSource():
        PagingSource<Int, ArchivedMaintenanceActionEntity>

    @Query(
        "SELECT * FROM archived_maintenance_actions ORDER BY performedAtMillis DESC " +
            "LIMIT :limit OFFSET :offset",
    )
    suspend fun archivedMaintenanceActionsPage(
        limit: Int,
        offset: Int,
    ): List<ArchivedMaintenanceActionEntity>

    @Query("SELECT * FROM archived_diagnostic_reports ORDER BY createdAtMillis ASC")
    suspend fun allArchivedReports(): List<ArchivedDiagnosticReportEntity>

    @Query("SELECT * FROM archived_maintenance_actions ORDER BY performedAtMillis ASC")
    suspend fun allArchivedMaintenanceActions(): List<ArchivedMaintenanceActionEntity>

    @Query("SELECT * FROM archived_diagnostic_reports WHERE archiveId = :archiveId LIMIT 1")
    suspend fun archivedReportById(archiveId: Long): ArchivedDiagnosticReportEntity?

    @Query("SELECT * FROM archived_maintenance_actions WHERE archiveId = :archiveId LIMIT 1")
    suspend fun archivedMaintenanceActionById(archiveId: Long): ArchivedMaintenanceActionEntity?

    @Query("SELECT originalId FROM archived_diagnostic_reports")
    suspend fun archivedReportOriginalIds(): List<Long>

    @Query("SELECT createdAtMillis FROM archived_diagnostic_reports")
    suspend fun archivedReportTimestamps(): List<Long>

    @Query("SELECT originalId FROM archived_maintenance_actions")
    suspend fun archivedMaintenanceOriginalIds(): List<Long>

    @Query("SELECT performedAtMillis || '|' || actionId FROM archived_maintenance_actions")
    suspend fun archivedMaintenanceKeys(): List<String>

    @Query("DELETE FROM archived_diagnostic_reports WHERE archiveId IN (:ids)")
    suspend fun deleteArchivedReports(ids: List<Long>): Int

    @Query("DELETE FROM archived_maintenance_actions WHERE archiveId IN (:ids)")
    suspend fun deleteArchivedMaintenanceActions(ids: List<Long>): Int

    @Query("DELETE FROM archived_diagnostic_reports")
    suspend fun deleteAllArchivedReports(): Int

    @Query("DELETE FROM archived_maintenance_actions")
    suspend fun deleteAllArchivedMaintenanceActions(): Int

    @Query("SELECT COUNT(*) FROM archived_diagnostic_reports")
    suspend fun countArchivedReports(): Int

    @Query("SELECT COUNT(*) FROM archived_maintenance_actions")
    suspend fun countArchivedMaintenanceActions(): Int

    // --- Backup / restore -------------------------------------------------

    @Query("SELECT * FROM battery_samples ORDER BY timestampMillis ASC")
    suspend fun allBatterySamples(): List<BatterySampleEntity>

    @Query("SELECT * FROM battery_capacity_samples ORDER BY timestampMillis ASC")
    suspend fun allCapacitySamples(): List<BatteryCapacitySampleEntity>

    @Query("SELECT timestampMillis FROM battery_samples")
    suspend fun batterySampleTimestamps(): List<Long>

    @Query("SELECT startedAtMillis FROM charging_sessions")
    suspend fun sessionStartTimestamps(): List<Long>

    @Query("SELECT timestampMillis FROM battery_capacity_samples")
    suspend fun capacityTimestamps(): List<Long>

    @Insert
    suspend fun insertBatterySamples(samples: List<BatterySampleEntity>)

    @Insert
    suspend fun insertSessions(sessions: List<ChargingSessionEntity>)

    @Insert
    suspend fun insertCapacitySamples(samples: List<BatteryCapacitySampleEntity>)
}
