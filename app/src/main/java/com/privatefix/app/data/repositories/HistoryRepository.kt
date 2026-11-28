package com.privatefix.app.data.repositories

import android.content.Context
import com.privatefix.app.data.backup.BackupBundle
import com.privatefix.app.data.backup.CsvRecord
import com.privatefix.app.data.backup.ImportCounts
import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import com.privatefix.app.data.local.BatteryStatsBucketEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.data.local.PhoneMonitorDatabase
import com.privatefix.app.domain.BatteryStatsGranularity
import com.privatefix.app.domain.batteryBucketStartMillis
import com.privatefix.app.domain.mergeBatteryStatsBucket
import androidx.paging.PagingSource
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import java.io.Reader
import kotlinx.coroutines.sync.withLock

class HistoryRepository(context: Context) {

    private val database = PhoneMonitorDatabase.get(context)
    private val dao = database.dao()
    private val statsMutex = Mutex()

    data class ArchiveResult(val reports: Int, val maintenanceActions: Int)

    /**
     * Moves records older than [months] into the archive in one Room transaction.
     * The archive insert is idempotent (original row id is unique), so a retry after
     * a process death cannot duplicate records. An active row is deleted only when
     * the archive INSERT returned that row's new id; a row skipped by the unique
     * index stays active instead of being lost. Any failure aborts the transaction
     * and leaves both tables unchanged.
     */
    suspend fun archiveExpiredHistory(
        months: Int = RetentionPolicy.DEFAULT_MONTHS,
        nowMillis: Long = System.currentTimeMillis(),
    ): ArchiveResult = database.withTransaction {
        val cutoff = RetentionPolicy.cutoffMillis(nowMillis, months)
        val archivedReportIds = dao.archivedReportOriginalIds().toHashSet()
        val archivedActionIds = dao.archivedMaintenanceOriginalIds().toHashSet()
        val archivedReportTimes = dao.archivedReportTimestamps().toHashSet()
        val archivedActionKeys = dao.archivedMaintenanceKeys().toHashSet()
        // A record restored to active history is intentionally kept active. It is
        // not re-archived because its payload already exists in the archive.
        val reports = dao.reportsOlderThan(cutoff).filter { report ->
            report.id !in archivedReportIds && archivedReportTimes.add(report.createdAtMillis)
        }
        val actions = dao.maintenanceActionsOlderThan(cutoff).filter { action ->
            action.id !in archivedActionIds &&
                archivedActionKeys.add("${action.performedAtMillis}|${action.actionId}")
        }
        var archivedReports = 0
        if (reports.isNotEmpty()) {
            val inserted = dao.insertArchivedReports(
                reports.map { report ->
                    ArchivedDiagnosticReportEntity(
                        originalId = report.id,
                        createdAtMillis = report.createdAtMillis,
                        title = report.title,
                        overallStatus = report.overallStatus,
                        reportJson = report.reportJson,
                        reportText = report.reportText,
                        archivedAtMillis = nowMillis,
                    )
                },
            )
            reports.forEachIndexed { index, report ->
                // INSERT ... IGNORE returns -1 for a row that lost a uniqueness race.
                // Deleting it anyway would remove an active row with no archive copy.
                if (inserted.getOrElse(index) { -1L } > 0L) {
                    dao.deleteReportById(report.id)
                    archivedReports++
                }
            }
        }
        var archivedActions = 0
        if (actions.isNotEmpty()) {
            val inserted = dao.insertArchivedMaintenanceActions(
                actions.map { action ->
                    ArchivedMaintenanceActionEntity(
                        originalId = action.id,
                        performedAtMillis = action.performedAtMillis,
                        actionId = action.actionId,
                        title = action.title,
                        detail = action.detail,
                        result = action.result,
                        archivedAtMillis = nowMillis,
                    )
                },
            )
            actions.forEachIndexed { index, action ->
                if (inserted.getOrElse(index) { -1L } > 0L) {
                    dao.deleteMaintenanceActionById(action.id)
                    archivedActions++
                }
            }
        }
        ArchiveResult(
            reports = archivedReports,
            maintenanceActions = archivedActions,
        )
    }

    suspend fun archivedReportsPage(limit: Int, offset: Int): List<ArchivedDiagnosticReportEntity> =
        dao.archivedReportsPage(limit, offset)

    suspend fun archivedActionsPage(
        limit: Int,
        offset: Int,
    ): List<ArchivedMaintenanceActionEntity> =
        dao.archivedMaintenanceActionsPage(limit, offset)

    /** Room-backed paging source for the archived report list. */
    fun archivedReportsPagingSource(): PagingSource<Int, ArchivedDiagnosticReportEntity> =
        dao.archivedReportsPagingSource()

    /** Room-backed paging source for the archived repair-action list. */
    fun archivedActionsPagingSource(): PagingSource<Int, ArchivedMaintenanceActionEntity> =
        dao.archivedMaintenanceActionsPagingSource()

    suspend fun allArchivedReports(): List<ArchivedDiagnosticReportEntity> =
        dao.allArchivedReports()

    suspend fun allArchivedMaintenanceActions(): List<ArchivedMaintenanceActionEntity> =
        dao.allArchivedMaintenanceActions()

    suspend fun deleteArchivedReports(ids: Set<Long>): Int =
        if (ids.isEmpty()) 0 else dao.deleteArchivedReports(ids.toList())

    suspend fun deleteArchivedMaintenanceActions(ids: Set<Long>): Int =
        if (ids.isEmpty()) 0 else dao.deleteArchivedMaintenanceActions(ids.toList())

    suspend fun clearArchive(): Int =
        dao.deleteAllArchivedReports() + dao.deleteAllArchivedMaintenanceActions()

    suspend fun countArchivedReports(): Int = dao.countArchivedReports()

    suspend fun countArchivedMaintenanceActions(): Int = dao.countArchivedMaintenanceActions()

    /**
     * Copies an archived report back into active history. The archive keeps its copy:
     * archival is never destructive. Duplicate timestamps are not inserted.
     */
    suspend fun restoreArchivedReport(archiveId: Long): DiagnosticReportEntity? =
        database.withTransaction {
            val archived = dao.archivedReportById(archiveId) ?: return@withTransaction null
            dao.reportByTimestamp(archived.createdAtMillis)?.let { return@withTransaction it }
            val id = dao.insertReport(
                DiagnosticReportEntity(
                    createdAtMillis = archived.createdAtMillis,
                    title = archived.title,
                    overallStatus = archived.overallStatus,
                    reportJson = archived.reportJson,
                    reportText = archived.reportText,
                ),
            )
            dao.reportById(id)
        }

    suspend fun restoreArchivedAction(archiveId: Long): MaintenanceActionEntity? =
        database.withTransaction {
            val archived = dao.archivedMaintenanceActionById(archiveId)
                ?: return@withTransaction null
            dao.maintenanceActionByKey(archived.performedAtMillis, archived.actionId)
                ?.let { return@withTransaction it }
            val id = dao.insertMaintenanceAction(
                MaintenanceActionEntity(
                    performedAtMillis = archived.performedAtMillis,
                    actionId = archived.actionId,
                    title = archived.title,
                    detail = archived.detail,
                    result = archived.result,
                ),
            )
            dao.maintenanceActionById(id)
        }

    fun observeSessions(limit: Int = 50): Flow<List<ChargingSessionEntity>> =
        dao.observeSessions(limit)

    suspend fun allSessions(): List<ChargingSessionEntity> = dao.allSessions()

    suspend fun insertSession(session: ChargingSessionEntity): Long = dao.insertSession(session)

    /**
     * Idempotent session insert for checkpoint replay. A crash after the Room
     * commit but before the checkpoint clear must not create a second row.
     */
    suspend fun insertSessionIfAbsent(session: ChargingSessionEntity): Boolean =
        database.withTransaction {
            if (dao.sessionStartTimestamps().contains(session.startedAtMillis)) {
                false
            } else {
                dao.insertSession(session)
                true
            }
        }

    fun observeCapacitySamples(limit: Int = 120): Flow<List<BatteryCapacitySampleEntity>> =
        dao.observeCapacitySamples(limit)

    suspend fun insertCapacitySample(sample: BatteryCapacitySampleEntity) {
        val latest = dao.latestCapacitySample()
        val oneHour = 60L * 60L * 1000L
        if (latest == null || sample.timestampMillis - latest.timestampMillis >= oneHour) {
            dao.insertCapacitySample(sample)
        }
    }

    fun observeReports(limit: Int = 50): Flow<List<DiagnosticReportEntity>> =
        dao.observeReports(limit)

    suspend fun insertReport(report: DiagnosticReportEntity): Long = dao.insertReport(report)
    suspend fun updateReport(report: DiagnosticReportEntity): Int = dao.updateReport(report)

    suspend fun allReports(): List<DiagnosticReportEntity> = dao.allReports()
    suspend fun reportById(id: Long): DiagnosticReportEntity? = dao.reportById(id)

    fun observeMaintenanceActions(limit: Int = 50): Flow<List<MaintenanceActionEntity>> =
        dao.observeMaintenanceActions(limit)

    suspend fun insertMaintenanceAction(action: MaintenanceActionEntity): Long =
        dao.insertMaintenanceAction(action)

    suspend fun insertBatterySample(sample: BatterySampleEntity): Boolean =
        statsMutex.withLock {
            dao.insertBatterySample(sample)
            val newMonth = aggregateSampleLocked(sample)
            pruneBatteryStatsLocked(System.currentTimeMillis())
            newMonth
        }

    data class SampleInsertResult(val inserted: Boolean, val newMonth: Boolean)

    /**
     * Inserts at most one sample per [minGapMillis]. Used by both the UI loop and the
     * foreground service so enabling background history cannot duplicate rows.
     */
    suspend fun insertBatterySampleThrottled(
        sample: BatterySampleEntity,
        minGapMillis: Long = 55_000L,
    ): SampleInsertResult = statsMutex.withLock {
        val latest = dao.latestBatterySampleTimestamp()
        if (latest != null && sample.timestampMillis - latest < minGapMillis) {
            return@withLock SampleInsertResult(inserted = false, newMonth = false)
        }
        dao.insertBatterySample(sample)
        val newMonth = aggregateSampleLocked(sample)
        pruneBatteryStatsLocked(System.currentTimeMillis())
        SampleInsertResult(inserted = true, newMonth = newMonth)
    }

    fun observeBatteryStatsBuckets(): Flow<List<BatteryStatsBucketEntity>> =
        dao.observeBatteryStatsBuckets()

    /**
     * Existing installs may have raw samples from the last seven days but no
     * aggregate rows yet. Build the recent buckets once; older monthly data cannot
     * be reconstructed because it was never retained.
     */
    suspend fun ensureBatteryStatsFromRaw() = statsMutex.withLock {
        if (dao.countBatteryStatsBuckets() > 0) return@withLock
        val since = System.currentTimeMillis() - RAW_RETENTION_MILLIS
        dao.batterySamplesSince(since).forEach { aggregateSampleLocked(it) }
        pruneBatteryStatsLocked(System.currentTimeMillis())
    }

    suspend fun exportBackup(): BackupBundle = BackupBundle(
        samples = dao.allBatterySamples(),
        sessions = dao.allSessions(),
        capacities = dao.allCapacitySamples(),
        reports = dao.allReports(),
        maintenanceActions = dao.allMaintenanceActions(),
        archivedReports = dao.allArchivedReports(),
        archivedMaintenanceActions = dao.allArchivedMaintenanceActions(),
    )

    suspend fun hasAnyHistory(): Boolean =
        dao.countBatterySamples() > 0 || dao.countChargingSessions() > 0

    /**
     * Case-insensitive full-text search across local history: active and archived
     * reports, repair actions (the only free-text notes this app stores) and
     * charging sessions. Reads only the local database; nothing is transmitted.
     */
    suspend fun searchHistory(query: String, limit: Int = 40): List<HistorySearchHit> {
        val needle = query.trim()
        if (needle.length < 2) return emptyList()
        val hits = mutableListOf<HistorySearchHit>()

        dao.allReports().forEach { report ->
            val snippet = snippetOf(needle, report.title, report.reportText, report.overallStatus)
                ?: return@forEach
            hits += HistorySearchHit(
                kind = HistorySearchKind.ACTIVE_REPORT,
                id = report.id,
                timestampMillis = report.createdAtMillis,
                title = report.title,
                snippet = snippet,
            )
        }
        dao.allArchivedReports().forEach { report ->
            val snippet = snippetOf(needle, report.title, report.reportText, report.overallStatus)
                ?: return@forEach
            hits += HistorySearchHit(
                kind = HistorySearchKind.ARCHIVED_REPORT,
                id = report.archiveId,
                timestampMillis = report.createdAtMillis,
                title = report.title,
                snippet = snippet,
            )
        }
        dao.allMaintenanceActions().forEach { action ->
            val snippet = snippetOf(needle, action.title, action.detail, action.result, action.actionId)
                ?: return@forEach
            hits += HistorySearchHit(
                kind = HistorySearchKind.MAINTENANCE_ACTION,
                id = action.id,
                timestampMillis = action.performedAtMillis,
                title = action.title.ifBlank { action.actionId },
                snippet = snippet,
            )
        }
        dao.allArchivedMaintenanceActions().forEach { action ->
            val snippet = snippetOf(needle, action.title, action.detail, action.result, action.actionId)
                ?: return@forEach
            hits += HistorySearchHit(
                kind = HistorySearchKind.ARCHIVED_ACTION,
                id = action.archiveId,
                timestampMillis = action.performedAtMillis,
                title = action.title.ifBlank { action.actionId },
                snippet = snippet,
            )
        }
        dao.allSessions().forEach { session ->
            val title = sessionTitle(session)
            val snippet = snippetOf(needle, title, session.source) ?: return@forEach
            hits += HistorySearchHit(
                kind = HistorySearchKind.CHARGING_SESSION,
                id = session.id,
                timestampMillis = session.startedAtMillis,
                title = title,
                snippet = snippet,
            )
        }
        return hits.sortedByDescending { it.timestampMillis }.take(limit.coerceIn(1, 200))
    }

    private fun sessionTitle(session: ChargingSessionEntity): String {
        val start = session.startPercentage?.let { "$it%" } ?: "unknown"
        val end = session.endPercentage?.let { "$it%" } ?: "unknown"
        return "Charging $start → $end · ${session.source.ifBlank { "source unavailable" }}"
    }

    /** Returns a bounded, single-line excerpt around the first matching field. */
    private fun snippetOf(needle: String, vararg fields: String?): String? {
        fields.forEach { field ->
            if (field.isNullOrBlank()) return@forEach
            val index = field.indexOf(needle, ignoreCase = true)
            if (index >= 0) {
                val start = (index - SNIPPET_RADIUS).coerceAtLeast(0)
                val end = (index + needle.length + SNIPPET_RADIUS).coerceAtMost(field.length)
                val prefix = if (start > 0) "…" else ""
                val suffix = if (end < field.length) "…" else ""
                val body = WHITESPACE.replace(field.substring(start, end), " ").trim()
                return prefix + body + suffix
            }
        }
        return null
    }

    data class StreamImport(
        val counts: ImportCounts,
        val settings: Map<String, String>,
    )

    /**
     * Imports directly from a CSV stream inside one Room transaction. Rows are
     * inserted in batches; any I/O or database failure rolls the whole import back.
     */
    /** Counts rows and duplicates without writing anything. */
    suspend fun previewBackupStream(reader: Reader): com.privatefix.app.data.backup.BackupPreview {
        val sampleTimestamps = dao.batterySampleTimestamps().toHashSet()
        val sessionTimestamps = dao.sessionStartTimestamps().toHashSet()
        val capacityTimestamps = dao.capacityTimestamps().toHashSet()
        val reportSignatures = dao.allReports()
            .associateTo(HashMap<Long, Long>()) { it.createdAtMillis to reportSignature(it) }
        val archivedReportTimestamps = dao.archivedReportTimestamps().toHashSet()
        val actionSignatures = dao.allMaintenanceActions()
            .associateTo(HashMap<String, Long>()) {
                "${it.performedAtMillis}|${it.actionId}" to actionSignature(it)
            }
        val archivedActionKeys = dao.archivedMaintenanceKeys().toHashSet()
        val archivedReportSignatures = dao.allArchivedReports()
            .associateTo(HashMap<Long, Long>()) { it.originalId to archivedReportSignature(it) }
        val archivedActionSignatures = dao.allArchivedMaintenanceActions()
            .associateTo(HashMap<Long, Long>()) { it.originalId to archivedActionSignature(it) }

        var samples = 0
        var sessions = 0
        var capacities = 0
        var reports = 0
        var actions = 0
        var archivedReports = 0
        var archivedActions = 0
        var settings = 0
        var duplicates = 0
        var conflicts = 0
        val malformed = com.privatefix.app.data.backup.CsvBackup.forEachRecord(reader) { record ->
            when (record) {
                is CsvRecord.Sample -> if (sampleTimestamps.add(record.entity.timestampMillis)) {
                    samples++
                } else {
                    duplicates++
                }
                is CsvRecord.Session -> if (sessionTimestamps.add(record.entity.startedAtMillis)) {
                    sessions++
                } else {
                    duplicates++
                }
                is CsvRecord.Capacity -> if (capacityTimestamps.add(record.entity.timestampMillis)) {
                    capacities++
                } else {
                    duplicates++
                }
                is CsvRecord.Setting -> settings++
                is CsvRecord.Report -> {
                    if (record.entity.createdAtMillis in archivedReportTimestamps) {
                        duplicates++
                    } else {
                        when (
                            reportSignatures.merge(
                                record.entity.createdAtMillis,
                                reportSignature(record.entity),
                            )
                        ) {
                            RowOutcome.NEW -> reports++
                            RowOutcome.DUPLICATE -> duplicates++
                            RowOutcome.CONFLICT -> conflicts++
                        }
                    }
                }
                is CsvRecord.Action -> {
                    val key = "${record.entity.performedAtMillis}|${record.entity.actionId}"
                    if (key in archivedActionKeys) {
                        duplicates++
                    } else {
                        when (actionSignatures.merge(key, actionSignature(record.entity))) {
                            RowOutcome.NEW -> actions++
                            RowOutcome.DUPLICATE -> duplicates++
                            RowOutcome.CONFLICT -> conflicts++
                        }
                    }
                }
                is CsvRecord.ArchivedReport -> when (
                    archivedReportSignatures.merge(
                        record.entity.originalId,
                        archivedReportSignature(record.entity),
                    )
                ) {
                    RowOutcome.NEW -> archivedReports++
                    RowOutcome.DUPLICATE -> duplicates++
                    RowOutcome.CONFLICT -> conflicts++
                }
                is CsvRecord.ArchivedAction -> when (
                    archivedActionSignatures.merge(
                        record.entity.originalId,
                        archivedActionSignature(record.entity),
                    )
                ) {
                    RowOutcome.NEW -> archivedActions++
                    RowOutcome.DUPLICATE -> duplicates++
                    RowOutcome.CONFLICT -> conflicts++
                }
            }
        }
        return com.privatefix.app.data.backup.BackupPreview(
            samples = samples,
            sessions = sessions,
            capacities = capacities,
            reports = reports,
            actions = actions,
            archivedReports = archivedReports,
            archivedActions = archivedActions,
            settings = settings,
            malformed = malformed,
            duplicates = duplicates,
            conflicts = conflicts,
        )
    }

    suspend fun importBackupStream(reader: Reader): StreamImport = database.withTransaction {
        val batchSize = 250
        val sampleTimestamps = dao.batterySampleTimestamps().toHashSet()
        val sessionTimestamps = dao.sessionStartTimestamps().toHashSet()
        val capacityTimestamps = dao.capacityTimestamps().toHashSet()
        val reportSignatures = dao.allReports()
            .associateTo(HashMap<Long, Long>()) { it.createdAtMillis to reportSignature(it) }
        val archivedReportTimestamps = dao.archivedReportTimestamps().toHashSet()
        val actionSignatures = dao.allMaintenanceActions()
            .associateTo(HashMap<String, Long>()) {
                "${it.performedAtMillis}|${it.actionId}" to actionSignature(it)
            }
        val archivedActionKeys = dao.archivedMaintenanceKeys().toHashSet()
        val archivedReportSignatures = dao.allArchivedReports()
            .associateTo(HashMap<Long, Long>()) { it.originalId to archivedReportSignature(it) }
        val archivedActionSignatures = dao.allArchivedMaintenanceActions()
            .associateTo(HashMap<Long, Long>()) { it.originalId to archivedActionSignature(it) }

        val settings = mutableMapOf<String, String>()
        var seen = 0
        var samples = 0
        var sessions = 0
        var capacities = 0
        var reports = 0
        var actions = 0
        var archivedReports = 0
        var archivedActions = 0
        var conflicts = 0

        val sampleBatch = mutableListOf<BatterySampleEntity>()
        val sessionBatch = mutableListOf<ChargingSessionEntity>()
        val capacityBatch = mutableListOf<BatteryCapacitySampleEntity>()
        val reportBatch = mutableListOf<DiagnosticReportEntity>()
        val actionBatch = mutableListOf<MaintenanceActionEntity>()
        val archivedReportBatch = mutableListOf<ArchivedDiagnosticReportEntity>()
        val archivedActionBatch = mutableListOf<ArchivedMaintenanceActionEntity>()

        suspend fun flushSamples() {
            if (sampleBatch.isEmpty()) return
            samples += sampleBatch.size
            dao.insertBatterySamples(sampleBatch.toList())
            sampleBatch.clear()
        }
        suspend fun flushSessions() {
            if (sessionBatch.isEmpty()) return
            sessions += sessionBatch.size
            dao.insertSessions(sessionBatch.toList())
            sessionBatch.clear()
        }
        suspend fun flushCapacities() {
            if (capacityBatch.isEmpty()) return
            capacities += capacityBatch.size
            dao.insertCapacitySamples(capacityBatch.toList())
            capacityBatch.clear()
        }
        suspend fun flushReports() {
            if (reportBatch.isEmpty()) return
            reports += reportBatch.size
            reportBatch.forEach { dao.insertReport(it) }
            reportBatch.clear()
        }
        suspend fun flushActions() {
            if (actionBatch.isEmpty()) return
            actions += actionBatch.size
            actionBatch.forEach { dao.insertMaintenanceAction(it) }
            actionBatch.clear()
        }
        suspend fun flushArchivedReports() {
            if (archivedReportBatch.isEmpty()) return
            archivedReports += archivedReportBatch.size
            dao.insertArchivedReports(archivedReportBatch.toList())
            archivedReportBatch.clear()
        }
        suspend fun flushArchivedActions() {
            if (archivedActionBatch.isEmpty()) return
            archivedActions += archivedActionBatch.size
            dao.insertArchivedMaintenanceActions(archivedActionBatch.toList())
            archivedActionBatch.clear()
        }
        suspend fun flushAll() {
            flushSamples()
            flushSessions()
            flushCapacities()
            flushReports()
            flushActions()
            flushArchivedReports()
            flushArchivedActions()
        }

        val malformed = com.privatefix.app.data.backup.CsvBackup.forEachRecordSuspend(reader) { record ->
            seen++
            when (record) {
                is CsvRecord.Sample -> {
                    if (sampleTimestamps.add(record.entity.timestampMillis)) {
                        sampleBatch += record.entity
                        if (sampleBatch.size >= batchSize) flushSamples()
                    }
                }
                is CsvRecord.Session -> {
                    if (sessionTimestamps.add(record.entity.startedAtMillis)) {
                        sessionBatch += record.entity
                        if (sessionBatch.size >= batchSize) flushSessions()
                    }
                }
                is CsvRecord.Capacity -> {
                    if (capacityTimestamps.add(record.entity.timestampMillis)) {
                        capacityBatch += record.entity
                        if (capacityBatch.size >= batchSize) flushCapacities()
                    }
                }
                is CsvRecord.Setting -> settings[record.key] = record.value
                is CsvRecord.Report -> {
                    if (record.entity.createdAtMillis in archivedReportTimestamps) {
                        // Already preserved in the legacy archive; do not duplicate it.
                    } else {
                        when (
                            reportSignatures.merge(
                                record.entity.createdAtMillis,
                                reportSignature(record.entity),
                            )
                        ) {
                            RowOutcome.NEW -> {
                                reportBatch += record.entity
                                if (reportBatch.size >= batchSize) flushReports()
                            }
                            RowOutcome.DUPLICATE -> Unit
                            RowOutcome.CONFLICT -> conflicts++
                        }
                    }
                }
                is CsvRecord.Action -> {
                    val key = "${record.entity.performedAtMillis}|${record.entity.actionId}"
                    if (key in archivedActionKeys) {
                        // Already preserved in the legacy archive.
                    } else {
                        when (actionSignatures.merge(key, actionSignature(record.entity))) {
                            RowOutcome.NEW -> {
                                actionBatch += record.entity
                                if (actionBatch.size >= batchSize) flushActions()
                            }
                            RowOutcome.DUPLICATE -> Unit
                            RowOutcome.CONFLICT -> conflicts++
                        }
                    }
                }
                is CsvRecord.ArchivedReport -> when (
                    archivedReportSignatures.merge(
                        record.entity.originalId,
                        archivedReportSignature(record.entity),
                    )
                ) {
                    RowOutcome.NEW -> {
                        archivedReportBatch += record.entity
                        if (archivedReportBatch.size >= batchSize) flushArchivedReports()
                    }
                    RowOutcome.DUPLICATE -> Unit
                    RowOutcome.CONFLICT -> conflicts++
                }
                is CsvRecord.ArchivedAction -> when (
                    archivedActionSignatures.merge(
                        record.entity.originalId,
                        archivedActionSignature(record.entity),
                    )
                ) {
                    RowOutcome.NEW -> {
                        archivedActionBatch += record.entity
                        if (archivedActionBatch.size >= batchSize) flushArchivedActions()
                    }
                    RowOutcome.DUPLICATE -> Unit
                    RowOutcome.CONFLICT -> conflicts++
                }
            }
        }
        flushAll()
        if (samples > 0) rebuildBatteryStatsFromRaw()

        val imported = samples + sessions + capacities + reports + actions +
            archivedReports + archivedActions
        StreamImport(
            counts = ImportCounts(
                samples = samples,
                sessions = sessions,
                capacities = capacities,
                skipped = (seen - imported).coerceAtLeast(0) + malformed,
                reports = reports,
                maintenanceActions = actions,
                archivedReports = archivedReports,
                archivedMaintenanceActions = archivedActions,
                conflicts = conflicts,
            ),
            settings = settings,
        )
    }

    /**
     * Restores rows from an in-memory bundle. Kept for small local callers/tests;
     * it uses the same transactional streaming importer as the file picker.
     */
    suspend fun importBackup(bundle: BackupBundle): ImportCounts =
        importBackupStream(java.io.StringReader(com.privatefix.app.data.backup.CsvBackup.encode(bundle)))
            .counts

    /** Rebuilds every bucket from raw samples (used after a backup import). */
    suspend fun rebuildBatteryStatsFromRaw() = statsMutex.withLock {
        dao.clearBatteryStatsBuckets()
        dao.allBatterySamples().forEach { aggregateSampleLocked(it) }
        pruneBatteryStatsLocked(System.currentTimeMillis())
    }

    private suspend fun aggregateSampleLocked(sample: BatterySampleEntity): Boolean {
        var newMonth = false
        BatteryStatsGranularity.entries.forEach { granularity ->
            val bucketStart = batteryBucketStartMillis(granularity, sample.timestampMillis)
            val existing = dao.findBatteryStatsBucket(granularity.name, bucketStart)
            dao.upsertBatteryStatsBucket(
                mergeBatteryStatsBucket(existing, sample, granularity, bucketStart),
            )
            if (granularity == BatteryStatsGranularity.MONTH && existing == null) {
                newMonth = true
            }
        }
        return newMonth
    }

    private suspend fun pruneBatteryStatsLocked(nowMillis: Long) {
        dao.deleteBatteryStatsHourDayBefore(nowMillis - RAW_RETENTION_MILLIS)
        dao.deleteBatteryStatsWeekBefore(nowMillis - WEEK_RETENTION_MILLIS)
    }

    fun observeBatterySamplesSince(sinceMillis: Long): Flow<List<BatterySampleEntity>> =
        dao.observeBatterySamplesSince(sinceMillis)

    suspend fun pruneBatterySamples(beforeMillis: Long) =
        dao.deleteBatterySamplesBefore(beforeMillis)

    suspend fun clearBatterySamples() = dao.clearBatterySamples()

    suspend fun clearBatteryStats() = dao.clearBatteryStatsBuckets()

    suspend fun clearSessions() = dao.clearSessions()

    suspend fun clearCapacitySamples() = dao.clearCapacitySamples()

    suspend fun clearReports() = dao.clearReports()

    suspend fun deleteReportsOlderThan(cutoffMillis: Long): Int =
        dao.deleteReportsOlderThan(cutoffMillis)

    suspend fun clearMaintenanceActions() = dao.clearMaintenanceActions()

    private enum class RowOutcome { NEW, DUPLICATE, CONFLICT }

    /**
     * Keys are stable identities (timestamps, action keys, archive ids). A row with
     * the same key and the same payload is a duplicate; the same key with different
     * content is a conflict. Conflicts are reported and skipped, never overwritten:
     * restoring a backup must not silently rewrite local history.
     */
    private fun <K> MutableMap<K, Long>.merge(key: K, signature: Long): RowOutcome {
        val existing = this[key]
        return when {
            existing == null -> {
                this[key] = signature
                RowOutcome.NEW
            }
            existing == signature -> RowOutcome.DUPLICATE
            else -> RowOutcome.CONFLICT
        }
    }

    /** 64-bit FNV-1a content signature; only used to tell duplicates from conflicts. */
    private fun signature(vararg parts: Any?): Long {
        var hash = FNV_OFFSET_BASIS
        parts.forEach { part ->
            val text = part?.toString() ?: "\u0000"
            text.forEach { character ->
                hash = hash xor character.code.toLong()
                hash *= FNV_PRIME
            }
            hash = hash xor 0x1FL
        }
        return hash
    }

    private fun reportSignature(report: DiagnosticReportEntity): Long =
        signature(report.title, report.overallStatus, report.reportJson, report.reportText)

    private fun actionSignature(action: MaintenanceActionEntity): Long =
        signature(action.title, action.detail, action.result)

    private fun archivedReportSignature(report: ArchivedDiagnosticReportEntity): Long =
        signature(
            report.createdAtMillis,
            report.title,
            report.overallStatus,
            report.reportJson,
            report.reportText,
        )

    private fun archivedActionSignature(action: ArchivedMaintenanceActionEntity): Long =
        signature(
            action.performedAtMillis,
            action.actionId,
            action.title,
            action.detail,
            action.result,
        )

    private companion object {
        const val RAW_RETENTION_MILLIS = 7L * 24L * 60L * 60L * 1000L
        const val WEEK_RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L
        const val SNIPPET_RADIUS = 60
        const val FNV_OFFSET_BASIS = -3750763034362895579L
        const val FNV_PRIME = 1099511628211L
        val WHITESPACE = Regex("\\s+")
    }
}

/** Where a local history search match was found. */
enum class HistorySearchKind(val label: String) {
    ACTIVE_REPORT("Report"),
    ARCHIVED_REPORT("Archived report"),
    MAINTENANCE_ACTION("Repair action"),
    ARCHIVED_ACTION("Archived action"),
    CHARGING_SESSION("Charging session"),
}

/** One full-text match across local reports, actions or charging sessions. */
data class HistorySearchHit(
    val kind: HistorySearchKind,
    val id: Long,
    val timestampMillis: Long,
    val title: String,
    val snippet: String,
)
