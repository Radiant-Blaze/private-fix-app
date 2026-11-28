package com.privatefix.app.data.backup

import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import java.io.Reader
import java.io.StringReader
import java.io.StringWriter
import java.io.Writer

/** Everything needed to rebuild the local history after a reinstall. */
data class BackupBundle(
    val samples: List<BatterySampleEntity>,
    val sessions: List<ChargingSessionEntity>,
    val capacities: List<BatteryCapacitySampleEntity>,
    /** Portable settings rows: preference key to serialized value. */
    val settings: Map<String, String> = emptyMap(),
    val reports: List<DiagnosticReportEntity> = emptyList(),
    val maintenanceActions: List<MaintenanceActionEntity> = emptyList(),
    val archivedReports: List<ArchivedDiagnosticReportEntity> = emptyList(),
    val archivedMaintenanceActions: List<ArchivedMaintenanceActionEntity> = emptyList(),
) {
    val isEmpty: Boolean
        get() = samples.isEmpty() && sessions.isEmpty() && capacities.isEmpty() &&
            settings.isEmpty() && reports.isEmpty() && maintenanceActions.isEmpty() &&
            archivedReports.isEmpty() && archivedMaintenanceActions.isEmpty()

    val rowCount: Int
        get() = samples.size + sessions.size + capacities.size + reports.size +
            maintenanceActions.size + archivedReports.size + archivedMaintenanceActions.size
}

data class ImportCounts(
    val samples: Int,
    val sessions: Int,
    val capacities: Int,
    val skipped: Int,
    val settingsApplied: Boolean = false,
    val reports: Int = 0,
    val maintenanceActions: Int = 0,
    val archivedReports: Int = 0,
    val archivedMaintenanceActions: Int = 0,
    /** Same identity as an existing row but different content; skipped, never overwritten. */
    val conflicts: Int = 0,
) {
    val imported: Int
        get() = samples + sessions + capacities + reports + maintenanceActions +
            archivedReports + archivedMaintenanceActions
}

data class BackupPreview(
    val samples: Int = 0,
    val sessions: Int = 0,
    val capacities: Int = 0,
    val reports: Int = 0,
    val actions: Int = 0,
    val archivedReports: Int = 0,
    val archivedActions: Int = 0,
    val settings: Int = 0,
    val malformed: Int = 0,
    val duplicates: Int = 0,
    /** Rows whose identity already exists with different content; these are skipped. */
    val conflicts: Int = 0,
) {
    val total: Int
        get() = samples + sessions + capacities + reports + actions +
            archivedReports + archivedActions + settings
    val newRows: Int get() = (total - duplicates - conflicts).coerceAtLeast(0)
}

/** One parsed CSV row. Used by the bounded-memory import path. */
sealed interface CsvRecord {
    data class Sample(val entity: BatterySampleEntity) : CsvRecord
    data class Session(val entity: ChargingSessionEntity) : CsvRecord
    data class Capacity(val entity: BatteryCapacitySampleEntity) : CsvRecord
    data class Setting(val key: String, val value: String) : CsvRecord
    data class Report(val entity: DiagnosticReportEntity) : CsvRecord
    data class Action(val entity: MaintenanceActionEntity) : CsvRecord
    data class ArchivedReport(val entity: ArchivedDiagnosticReportEntity) : CsvRecord
    data class ArchivedAction(val entity: ArchivedMaintenanceActionEntity) : CsvRecord
}

/**
 * Single-file CSV backup with a streaming reader/writer. The first 35 columns are
 * unchanged from version 1; archival columns are appended so older backups and
 * older app builds remain readable.
 */
private const val CSV_EOF = -1
private const val CSV_NONE = -2
private const val CSV_BOM = 0xFEFF

object CsvBackup {

    private const val VERSION = 1
    private const val TYPE_SAMPLE = "sample"
    private const val TYPE_SESSION = "session"
    private const val TYPE_CAPACITY = "capacity"
    private const val TYPE_SETTING = "setting"
    private const val TYPE_REPORT = "report"
    private const val TYPE_ACTION = "action"
    private const val TYPE_ARCHIVED_REPORT = "archived_report"
    private const val TYPE_ARCHIVED_ACTION = "archived_action"

    const val HEADER: String =
        "version,type,timestamp_millis,ended_millis,percentage,current_microamps," +
            "voltage_millivolts,temperature_celsius,power_watts,start_percentage,end_percentage," +
            "duration_millis,source,average_current_microamps,min_voltage_millivolts," +
            "max_voltage_millivolts,average_voltage_millivolts,min_temperature_celsius," +
            "max_temperature_celsius,average_power_watts,peak_power_watts,observed_only," +
            "charge_counter_microamphours,estimated_full_capacity_mah,method," +
            "settings_key,settings_value," +
            "report_title,report_overall,report_json,report_text," +
            "action_id,action_title,action_detail,action_result," +
            "original_id,archived_at_millis"

    fun encode(bundle: BackupBundle): String {
        val writer = StringWriter()
        write(bundle, writer)
        return writer.toString()
    }

    fun write(bundle: BackupBundle, target: Writer) {
        val writer = target.buffered()
        writer.appendLine(HEADER)
        bundle.samples.sortedBy { it.timestampMillis }.forEach { sample ->
            writer.appendLine(
                row(
                    TYPE_SAMPLE,
                    sample.timestampMillis,
                    percentage = sample.percentage,
                    currentMicroAmps = sample.currentMicroAmps,
                    voltageMillivolts = sample.voltageMillivolts,
                    temperatureCelsius = sample.temperatureCelsius,
                    powerWatts = sample.powerWatts,
                ),
            )
        }
        bundle.sessions.sortedBy { it.startedAtMillis }.forEach { session ->
            writer.appendLine(
                row(
                    TYPE_SESSION,
                    session.startedAtMillis,
                    endedMillis = session.endedAtMillis,
                    startPercentage = session.startPercentage,
                    endPercentage = session.endPercentage,
                    durationMillis = session.durationMillis,
                    source = session.source,
                    averageCurrentMicroAmps = session.averageCurrentMicroAmps,
                    minVoltageMillivolts = session.minVoltageMillivolts,
                    maxVoltageMillivolts = session.maxVoltageMillivolts,
                    averageVoltageMillivolts = session.averageVoltageMillivolts,
                    minTemperatureCelsius = session.minTemperatureCelsius,
                    maxTemperatureCelsius = session.maxTemperatureCelsius,
                    averagePowerWatts = session.averagePowerWatts,
                    peakPowerWatts = session.peakPowerWatts,
                    observedOnly = session.observedOnly,
                ),
            )
        }
        bundle.capacities.sortedBy { it.timestampMillis }.forEach { capacity ->
            writer.appendLine(
                row(
                    TYPE_CAPACITY,
                    capacity.timestampMillis,
                    percentage = capacity.percentage,
                    chargeCounterMicroAmpHours = capacity.chargeCounterMicroAmpHours,
                    estimatedFullCapacityMah = capacity.estimatedFullCapacityMah,
                    method = capacity.method,
                ),
            )
        }
        bundle.settings.toSortedMap().forEach { (key, value) ->
            writer.appendLine(settingRow(key, value))
        }
        bundle.reports.sortedBy { it.createdAtMillis }.forEach { report ->
            writer.appendLine(
                reportRow(TYPE_REPORT, report, originalId = null, archivedAtMillis = null),
            )
        }
        bundle.maintenanceActions.sortedBy { it.performedAtMillis }.forEach { action ->
            writer.appendLine(
                actionRow(TYPE_ACTION, action, originalId = null, archivedAtMillis = null),
            )
        }
        bundle.archivedReports.sortedBy { it.createdAtMillis }.forEach { report ->
            writer.appendLine(
                reportRow(
                    TYPE_ARCHIVED_REPORT,
                    DiagnosticReportEntity(
                        id = report.originalId,
                        createdAtMillis = report.createdAtMillis,
                        title = report.title,
                        overallStatus = report.overallStatus,
                        reportJson = report.reportJson,
                        reportText = report.reportText,
                    ),
                    originalId = report.originalId,
                    archivedAtMillis = report.archivedAtMillis,
                ),
            )
        }
        bundle.archivedMaintenanceActions.sortedBy { it.performedAtMillis }.forEach { action ->
            writer.appendLine(
                actionRow(
                    TYPE_ARCHIVED_ACTION,
                    MaintenanceActionEntity(
                        id = action.originalId,
                        performedAtMillis = action.performedAtMillis,
                        actionId = action.actionId,
                        title = action.title,
                        detail = action.detail,
                        result = action.result,
                    ),
                    originalId = action.originalId,
                    archivedAtMillis = action.archivedAtMillis,
                ),
            )
        }
        writer.flush()
    }

    /** Convenience wrapper retained for tests and small in-memory files. */
    fun decode(text: String): Pair<BackupBundle, Int> {
        val samples = mutableListOf<BatterySampleEntity>()
        val sessions = mutableListOf<ChargingSessionEntity>()
        val capacities = mutableListOf<BatteryCapacitySampleEntity>()
        val settings = mutableMapOf<String, String>()
        val reports = mutableListOf<DiagnosticReportEntity>()
        val actions = mutableListOf<MaintenanceActionEntity>()
        val archivedReports = mutableListOf<ArchivedDiagnosticReportEntity>()
        val archivedActions = mutableListOf<ArchivedMaintenanceActionEntity>()
        val skipped = forEachRecord(StringReader(text)) { record ->
            when (record) {
                is CsvRecord.Sample -> samples += record.entity
                is CsvRecord.Session -> sessions += record.entity
                is CsvRecord.Capacity -> capacities += record.entity
                is CsvRecord.Setting -> settings[record.key] = record.value
                is CsvRecord.Report -> reports += record.entity
                is CsvRecord.Action -> actions += record.entity
                is CsvRecord.ArchivedReport -> archivedReports += record.entity
                is CsvRecord.ArchivedAction -> archivedActions += record.entity
            }
        }
        return BackupBundle(
            samples = samples,
            sessions = sessions,
            capacities = capacities,
            settings = settings,
            reports = reports,
            maintenanceActions = actions,
            archivedReports = archivedReports,
            archivedMaintenanceActions = archivedActions,
        ) to skipped
    }

    /** Counts a backup without touching the database. */
    fun inspect(reader: Reader): BackupPreview {
        var samples = 0
        var sessions = 0
        var capacities = 0
        var reports = 0
        var actions = 0
        var archivedReports = 0
        var archivedActions = 0
        var settings = 0
        val malformed = forEachRecord(reader) { record ->
            when (record) {
                is CsvRecord.Sample -> samples++
                is CsvRecord.Session -> sessions++
                is CsvRecord.Capacity -> capacities++
                is CsvRecord.Report -> reports++
                is CsvRecord.Action -> actions++
                is CsvRecord.ArchivedReport -> archivedReports++
                is CsvRecord.ArchivedAction -> archivedActions++
                is CsvRecord.Setting -> settings++
            }
        }
        return BackupPreview(
            samples = samples,
            sessions = sessions,
            capacities = capacities,
            reports = reports,
            actions = actions,
            archivedReports = archivedReports,
            archivedActions = archivedActions,
            settings = settings,
            malformed = malformed,
        )
    }

    /**
     * Streams one record at a time without materialising the file. Malformed rows
     * are skipped and counted; I/O errors propagate so the caller can roll back.
     */
    fun forEachRecord(reader: Reader, onRecord: (CsvRecord) -> Unit): Int {
        val records = CsvRecordReader(reader)
        var skipped = 0
        var first = true
        while (true) {
            val fields = records.next() ?: break
            if (fields.size == 1 && fields[0].isBlank()) continue
            if (first) {
                first = false
                if (fields.firstOrNull()?.trim()?.startsWith("version") == true) continue
            }
            val record = parse(fields)
            if (record == null) skipped++ else onRecord(record)
        }
        return skipped
    }

    /** Suspending variant so a transaction can flush batches while the stream is read. */
    suspend fun forEachRecordSuspend(
        reader: Reader,
        onRecord: suspend (CsvRecord) -> Unit,
    ): Int {
        val records = CsvRecordReader(reader)
        var skipped = 0
        var first = true
        while (true) {
            val fields = records.next() ?: break
            if (fields.size == 1 && fields[0].isBlank()) continue
            if (first) {
                first = false
                if (fields.firstOrNull()?.trim()?.startsWith("version") == true) continue
            }
            val record = parse(fields)
            if (record == null) skipped++ else onRecord(record)
        }
        return skipped
    }

    private fun parse(fields: List<String>): CsvRecord? {
        if (fields.size < 4) return null
        if (fields[0].trim().toIntOrNull() != VERSION) return null
        return when (fields.getOrNull(1)?.trim()) {
            TYPE_SAMPLE -> {
                val timestamp = fields.long(2)
                if (timestamp == null || timestamp <= 0) return null
                CsvRecord.Sample(
                    BatterySampleEntity(
                        timestampMillis = timestamp,
                        percentage = fields.int(4),
                        currentMicroAmps = fields.int(5),
                        voltageMillivolts = fields.int(6),
                        temperatureCelsius = fields.float(7),
                        powerWatts = fields.double(8),
                    ),
                )
            }
            TYPE_SESSION -> {
                val started = fields.long(2)
                val ended = fields.long(3)
                if (started == null || started <= 0 || ended == null || ended < started) return null
                CsvRecord.Session(
                    ChargingSessionEntity(
                        startedAtMillis = started,
                        endedAtMillis = ended,
                        startPercentage = fields.int(9),
                        endPercentage = fields.int(10),
                        durationMillis = fields.long(11) ?: (ended - started),
                        source = fields.getOrNull(12).orEmpty().ifBlank { "Unknown" },
                        averageCurrentMicroAmps = fields.int(13),
                        minVoltageMillivolts = fields.int(14),
                        maxVoltageMillivolts = fields.int(15),
                        averageVoltageMillivolts = fields.int(16),
                        minTemperatureCelsius = fields.float(17),
                        maxTemperatureCelsius = fields.float(18),
                        averagePowerWatts = fields.float(19),
                        peakPowerWatts = fields.float(20),
                        observedOnly = fields.getOrNull(21)?.toBooleanStrictOrNull() ?: false,
                    ),
                )
            }
            TYPE_CAPACITY -> {
                val timestamp = fields.long(2)
                val capacityMah = fields.float(23)
                val percentage = fields.int(4)
                if (timestamp == null || timestamp <= 0 || capacityMah == null || percentage == null) {
                    return null
                }
                CsvRecord.Capacity(
                    BatteryCapacitySampleEntity(
                        timestampMillis = timestamp,
                        percentage = percentage,
                        chargeCounterMicroAmpHours = fields.long(22) ?: 0L,
                        estimatedFullCapacityMah = capacityMah,
                        method = fields.getOrNull(24).orEmpty().ifBlank { "imported" },
                    ),
                )
            }
            TYPE_SETTING -> {
                val key = fields.getOrNull(25)?.trim().orEmpty()
                if (key.isBlank()) return null
                CsvRecord.Setting(key, fields.getOrNull(26).orEmpty())
            }
            TYPE_REPORT, TYPE_ARCHIVED_REPORT -> {
                val created = fields.long(2)
                val json = fields.getOrNull(29).orEmpty()
                if (created == null || created <= 0 || json.isBlank()) return null
                val originalId = if (fields.getOrNull(1) == TYPE_ARCHIVED_REPORT) {
                    fields.long(35)?.takeIf { it > 0 } ?: return null
                } else {
                    null
                }
                val archivedAt = if (originalId != null) {
                    fields.long(36)?.takeIf { it > 0 } ?: return null
                } else {
                    null
                }
                val report = DiagnosticReportEntity(
                    id = originalId ?: 0,
                    createdAtMillis = created,
                    title = fields.getOrNull(27).orEmpty().ifBlank { "Restored report" },
                    overallStatus = fields.getOrNull(28).orEmpty().ifBlank { "UNKNOWN" },
                    reportJson = json,
                    reportText = fields.getOrNull(30).orEmpty().fromOneLine(),
                )
                if (originalId != null && archivedAt != null) {
                    CsvRecord.ArchivedReport(
                        ArchivedDiagnosticReportEntity(
                            originalId = originalId,
                            createdAtMillis = report.createdAtMillis,
                            title = report.title,
                            overallStatus = report.overallStatus,
                            reportJson = report.reportJson,
                            reportText = report.reportText,
                            archivedAtMillis = archivedAt,
                        ),
                    )
                } else {
                    CsvRecord.Report(report.copy(id = 0))
                }
            }
            TYPE_ACTION, TYPE_ARCHIVED_ACTION -> {
                val performed = fields.long(2)
                val actionId = fields.getOrNull(31).orEmpty()
                if (performed == null || performed <= 0 || actionId.isBlank()) return null
                val originalId = if (fields.getOrNull(1) == TYPE_ARCHIVED_ACTION) {
                    fields.long(35)?.takeIf { it > 0 } ?: return null
                } else {
                    null
                }
                val archivedAt = if (originalId != null) {
                    fields.long(36)?.takeIf { it > 0 } ?: return null
                } else {
                    null
                }
                val action = MaintenanceActionEntity(
                    id = originalId ?: 0,
                    performedAtMillis = performed,
                    actionId = actionId,
                    title = fields.getOrNull(32).orEmpty(),
                    detail = fields.getOrNull(33).orEmpty().fromOneLine(),
                    result = fields.getOrNull(34).orEmpty().fromOneLine(),
                )
                if (originalId != null && archivedAt != null) {
                    CsvRecord.ArchivedAction(
                        ArchivedMaintenanceActionEntity(
                            originalId = originalId,
                            performedAtMillis = action.performedAtMillis,
                            actionId = action.actionId,
                            title = action.title,
                            detail = action.detail,
                            result = action.result,
                            archivedAtMillis = archivedAt,
                        ),
                    )
                } else {
                    CsvRecord.Action(action.copy(id = 0))
                }
            }
            else -> null
        }
    }

    private fun reportRow(
        type: String,
        report: DiagnosticReportEntity,
        originalId: Long?,
        archivedAtMillis: Long?,
    ): String {
        val values = MutableList(37) { "" }
        values[0] = VERSION.toString()
        values[1] = type
        values[2] = report.createdAtMillis.toString()
        values[3] = "0"
        values[27] = report.title.oneLine()
        values[28] = report.overallStatus
        values[29] = runCatching {
            org.json.JSONObject(report.reportJson).toString()
        }.getOrDefault(report.reportJson.oneLine())
        values[30] = report.reportText.oneLine()
        values[35] = originalId?.toString() ?: ""
        values[36] = archivedAtMillis?.toString() ?: ""
        return values.joinToString(",") { escape(sanitizeText(it)) }
    }

    private fun actionRow(
        type: String,
        action: MaintenanceActionEntity,
        originalId: Long?,
        archivedAtMillis: Long?,
    ): String {
        val values = MutableList(37) { "" }
        values[0] = VERSION.toString()
        values[1] = type
        values[2] = action.performedAtMillis.toString()
        values[3] = "0"
        values[31] = action.actionId
        values[32] = action.title.oneLine()
        values[33] = action.detail.oneLine()
        values[34] = action.result.oneLine()
        values[35] = originalId?.toString() ?: ""
        values[36] = archivedAtMillis?.toString() ?: ""
        return values.joinToString(",") { escape(sanitizeText(it)) }
    }

    private fun String.oneLine(): String = replace("\\", "\\\\")
        .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")

    private fun String.fromOneLine(): String =
        replace("\\n", "\n").replace("\\\\", "\\")

    private fun settingRow(key: String, value: String): String {
        val values = MutableList(27) { "" }
        values[0] = VERSION.toString()
        values[1] = TYPE_SETTING
        values[2] = "0"
        values[3] = "0"
        values[25] = key
        values[26] = sanitizeText(value)
        return values.joinToString(",") { escape(it) }
    }

    private fun row(
        type: String,
        timestampMillis: Long,
        endedMillis: Long? = null,
        percentage: Int? = null,
        currentMicroAmps: Int? = null,
        voltageMillivolts: Int? = null,
        temperatureCelsius: Float? = null,
        powerWatts: Double? = null,
        startPercentage: Int? = null,
        endPercentage: Int? = null,
        durationMillis: Long? = null,
        source: String? = null,
        averageCurrentMicroAmps: Int? = null,
        minVoltageMillivolts: Int? = null,
        maxVoltageMillivolts: Int? = null,
        averageVoltageMillivolts: Int? = null,
        minTemperatureCelsius: Float? = null,
        maxTemperatureCelsius: Float? = null,
        averagePowerWatts: Float? = null,
        peakPowerWatts: Float? = null,
        observedOnly: Boolean? = null,
        chargeCounterMicroAmpHours: Long? = null,
        estimatedFullCapacityMah: Float? = null,
        method: String? = null,
    ): String {
        val values = listOf(
            VERSION.toString(),
            type,
            timestampMillis.toString(),
            endedMillis?.toString() ?: "",
            percentage?.toString() ?: "",
            currentMicroAmps?.toString() ?: "",
            voltageMillivolts?.toString() ?: "",
            temperatureCelsius?.toString() ?: "",
            powerWatts?.toString() ?: "",
            startPercentage?.toString() ?: "",
            endPercentage?.toString() ?: "",
            durationMillis?.toString() ?: "",
            source?.let(::sanitizeText).orEmpty(),
            averageCurrentMicroAmps?.toString() ?: "",
            minVoltageMillivolts?.toString() ?: "",
            maxVoltageMillivolts?.toString() ?: "",
            averageVoltageMillivolts?.toString() ?: "",
            minTemperatureCelsius?.toString() ?: "",
            maxTemperatureCelsius?.toString() ?: "",
            averagePowerWatts?.toString() ?: "",
            peakPowerWatts?.toString() ?: "",
            observedOnly?.toString() ?: "",
            chargeCounterMicroAmpHours?.toString() ?: "",
            estimatedFullCapacityMah?.toString() ?: "",
            method?.let(::sanitizeText).orEmpty(),
        )
        return values.joinToString(",") { escape(it) }
    }

    /** Prevents spreadsheet formula execution for attacker-supplied text fields. */
    private fun sanitizeText(value: String): String =
        if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value

    private fun escape(value: String): String {
        if (value.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    private fun List<String>.field(index: Int): String? = getOrNull(index)?.trim()
    private fun List<String>.long(index: Int): Long? = field(index)?.toLongOrNull()
    private fun List<String>.int(index: Int): Int? = field(index)?.toIntOrNull()
    private fun List<String>.float(index: Int): Float? = field(index)?.toFloatOrNull()
    private fun List<String>.double(index: Int): Double? = field(index)?.toDoubleOrNull()

    /**
     * RFC4180-style record reader. Quoted fields may contain commas, escaped quotes
     * and raw newlines, so old hand-edited backups with multiline report text work.
     */
    private class CsvRecordReader(reader: Reader) {
        private val reader = reader.buffered()
        private var pending = CSV_NONE
        private var firstChar = true

        fun next(): List<String>? {
            val fields = mutableListOf<String>()
            val current = StringBuilder()
            var quoted = false
            var sawAny = false
            while (true) {
                var code = readCode()
                if (firstChar) {
                    firstChar = false
                    if (code == CSV_BOM) code = readCode()
                }
                if (code == CSV_EOF) {
                    if (!sawAny && fields.isEmpty() && current.isEmpty()) return null
                    fields += current.toString()
                    return fields
                }
                sawAny = true
                val char = code.toChar()
                when {
                    quoted && char == '"' -> {
                        val next = readCode()
                        if (next == '"'.code) {
                            current.append('"')
                        } else {
                            quoted = false
                            pending = next
                        }
                    }
                    char == '"' && !quoted -> quoted = true
                    char == ',' && !quoted -> {
                        fields += current.toString()
                        current.clear()
                    }
                    (char == '\n' || char == '\r') && !quoted -> {
                        if (char == '\r') {
                            val next = readCode()
                            if (next != '\n'.code) pending = next
                        }
                        fields += current.toString()
                        return fields
                    }
                    char == '\r' && quoted -> current.append('\n')
                    char == '\n' && quoted -> current.append('\n')
                    else -> current.append(char)
                }
            }
        }

        private fun readCode(): Int {
            val queued = pending
            if (queued != CSV_NONE) {
                pending = CSV_NONE
                return queued
            }
            return reader.read()
        }
    }

}
