package com.privatefix.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "charging_sessions",
    indices = [Index(value = ["startedAtMillis"])],
)
data class ChargingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val startPercentage: Int?,
    val endPercentage: Int?,
    val durationMillis: Long,
    val source: String,
    val averageCurrentMicroAmps: Int?,
    val minVoltageMillivolts: Int?,
    val maxVoltageMillivolts: Int?,
    val averageVoltageMillivolts: Int?,
    val minTemperatureCelsius: Float?,
    val maxTemperatureCelsius: Float?,
    val averagePowerWatts: Float?,
    val peakPowerWatts: Float?,
    val observedOnly: Boolean,
)

@Entity(
    tableName = "battery_capacity_samples",
    indices = [Index(value = ["timestampMillis"])],
)
data class BatteryCapacitySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val percentage: Int,
    val chargeCounterMicroAmpHours: Long,
    val estimatedFullCapacityMah: Float,
    val method: String,
)

@Entity(
    tableName = "diagnostic_reports",
    indices = [Index(value = ["createdAtMillis"])],
)
data class DiagnosticReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMillis: Long,
    val title: String,
    val overallStatus: String,
    val reportJson: String,
    val reportText: String,
)

@Entity(
    tableName = "maintenance_actions",
    indices = [Index(value = ["performedAtMillis"])],
)
data class MaintenanceActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val performedAtMillis: Long,
    val actionId: String,
    val title: String,
    val detail: String,
    val result: String,
)

@Entity(
    tableName = "battery_samples",
    indices = [Index(value = ["timestampMillis"])],
)
data class BatterySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val percentage: Int?,
    val currentMicroAmps: Int?,
    val voltageMillivolts: Int?,
    val temperatureCelsius: Float?,
    val powerWatts: Double?,
)

@Entity(
    tableName = "battery_stats_buckets",
    indices = [
        Index(value = ["granularity", "bucketStartMillis"], unique = true),
        Index(value = ["bucketStartMillis"]),
    ],
)
data class BatteryStatsBucketEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val granularity: String,
    val bucketStartMillis: Long,
    val sampleCount: Int,
    val percentageCount: Int,
    val avgPercentage: Double?,
    val minPercentage: Int?,
    val maxPercentage: Int?,
    val currentCount: Int,
    val avgCurrentMicroAmps: Double?,
    val minCurrentMicroAmps: Int?,
    val maxCurrentMicroAmps: Int?,
    val voltageCount: Int,
    val avgVoltageMillivolts: Double?,
    val minVoltageMillivolts: Int?,
    val maxVoltageMillivolts: Int?,
    val temperatureCount: Int,
    val avgTemperatureCelsius: Double?,
    val minTemperatureCelsius: Double?,
    val maxTemperatureCelsius: Double?,
    val powerCount: Int,
    val avgPowerWatts: Double?,
    val maxPowerWatts: Double?,
)

/**
 * Reports moved out of the active table after the retention window. The archive
 * keeps the original row id so duplicates can never be archived twice.
 */
@Entity(
    tableName = "archived_diagnostic_reports",
    indices = [
        Index(value = ["originalId"], unique = true),
        Index(value = ["createdAtMillis"]),
        Index(value = ["archivedAtMillis"]),
        Index(value = ["overallStatus"]),
    ],
)
data class ArchivedDiagnosticReportEntity(
    @PrimaryKey(autoGenerate = true) val archiveId: Long = 0,
    val originalId: Long,
    val createdAtMillis: Long,
    val title: String,
    val overallStatus: String,
    val reportJson: String,
    val reportText: String,
    val archivedAtMillis: Long,
)

@Entity(
    tableName = "archived_maintenance_actions",
    indices = [
        Index(value = ["originalId"], unique = true),
        Index(value = ["performedAtMillis"]),
        Index(value = ["archivedAtMillis"]),
        Index(value = ["actionId"]),
    ],
)
data class ArchivedMaintenanceActionEntity(
    @PrimaryKey(autoGenerate = true) val archiveId: Long = 0,
    val originalId: Long,
    val performedAtMillis: Long,
    val actionId: String,
    val title: String,
    val detail: String,
    val result: String,
    val archivedAtMillis: Long,
)
