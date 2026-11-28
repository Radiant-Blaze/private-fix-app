package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import org.json.JSONArray
import org.json.JSONObject

enum class ReportFilter(val label: String) {
    ALL("All"),
    CRITICAL("Critical"),
    WARNING("Warning"),
    HEALTHY("Healthy"),
    UNKNOWN("Unavailable");

    fun matches(status: CheckStatus): Boolean = when (this) {
        ALL -> true
        CRITICAL -> status == CheckStatus.CRITICAL
        WARNING -> status == CheckStatus.WARNING
        HEALTHY -> status == CheckStatus.HEALTHY
        UNKNOWN -> status == CheckStatus.UNKNOWN
    }
}

enum class ReportSort { NEWEST, OLDEST, SEVERITY }

fun CheckStatus.severityRank(): Int = when (this) {
    CheckStatus.CRITICAL -> 4
    CheckStatus.WARNING -> 3
    CheckStatus.UNKNOWN -> 2
    CheckStatus.INFORMATIONAL -> 1
    CheckStatus.HEALTHY -> 0
}

/** Pure report search/filter/sort used by the UI and unit tests. */
fun filterReports(
    reports: List<DiagnosticReportEntity>,
    digests: Map<Long, ReportDigest?>,
    query: String,
    filter: ReportFilter,
    sort: ReportSort,
): List<DiagnosticReportEntity> {
    val normalized = query.trim().lowercase()
    val comparator: Comparator<DiagnosticReportEntity> = when (sort) {
        ReportSort.NEWEST -> compareByDescending { it.createdAtMillis }
        ReportSort.OLDEST -> compareBy { it.createdAtMillis }
        ReportSort.SEVERITY -> compareByDescending {
            (digests[it.id]?.overall ?: CheckStatus.UNKNOWN).severityRank()
        }
    }
    return reports
        .filter { report ->
            val matchesQuery = normalized.isEmpty() ||
                report.title.lowercase().contains(normalized) ||
                report.reportText.lowercase().contains(normalized) ||
                digests[report.id]?.checks?.any { it.matchesQuery(normalized) } == true
            val status = digests[report.id]?.overall ?: CheckStatus.UNKNOWN
            matchesQuery && filter.matches(status)
        }
        .sortedWith(comparator)
}

/**
 * Full-text match over the structured part of a report. The stored text already
 * contains most of this, but digests let the library match a check name or
 * recommendation even when the raw text was trimmed or reworded.
 */
private fun ReportCheck.matchesQuery(normalized: String): Boolean =
    name.lowercase().contains(normalized) ||
        evidence.lowercase().contains(normalized) ||
        explanation.lowercase().contains(normalized) ||
        recommendation?.lowercase()?.contains(normalized) == true ||
        expected?.lowercase()?.contains(normalized) == true ||
        category.label.lowercase().contains(normalized) ||
        status.name.lowercase().contains(normalized)

/** A saved library view: search text, filter and sort order. */
data class ReportPreset(
    val name: String,
    val query: String,
    val filter: ReportFilter,
    val sort: ReportSort,
)

/** Encodes saved library views for storage that only accepts strings. */
object ReportPresetCodec {

    const val MAX_PRESETS = 8
    const val MAX_NAME_LENGTH = 40

    fun encode(presets: List<ReportPreset>): String = JSONArray().apply {
        presets.take(MAX_PRESETS).forEach { preset ->
            put(
                JSONObject()
                    .put("name", preset.name.take(MAX_NAME_LENGTH))
                    .put("query", preset.query)
                    .put("filter", preset.filter.name)
                    .put("sort", preset.sort.name),
            )
        }
    }.toString()

    fun decode(encoded: String?): List<ReportPreset> {
        if (encoded.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(encoded)
            val presets = mutableListOf<ReportPreset>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name").trim().take(MAX_NAME_LENGTH)
                if (name.isBlank()) continue
                val filter = ReportFilter.entries.firstOrNull {
                    it.name == item.optString("filter")
                } ?: ReportFilter.ALL
                val sort = ReportSort.entries.firstOrNull {
                    it.name == item.optString("sort")
                } ?: ReportSort.NEWEST
                if (presets.any { it.name.equals(name, ignoreCase = true) }) continue
                presets += ReportPreset(name, item.optString("query"), filter, sort)
                if (presets.size >= MAX_PRESETS) break
            }
            presets
        }.getOrDefault(emptyList())
    }
}

/** One check-level entry in an audit-to-audit comparison. */
data class ReportDiffEntry(
    val category: CheckCategory,
    val name: String,
    val previousStatus: CheckStatus?,
    val currentStatus: CheckStatus?,
    val added: Boolean,
    val removed: Boolean,
    val worsened: Boolean,
    val improved: Boolean,
    val newFinding: Boolean,
    val resolved: Boolean,
) {
    val changed: Boolean
        get() = added || removed || worsened || improved || newFinding || resolved

    val label: String
        get() = when {
            added && newFinding -> "New check · finding"
            added -> "New check"
            removed -> "Check removed"
            worsened && newFinding -> "Worsened · new finding"
            worsened -> "Worsened"
            newFinding -> "New finding"
            resolved -> "Resolved"
            improved -> "Improved"
            else -> "Unchanged"
        }
}

/** A self-contained comparison of two stored audits. */
data class ReportDiffReport(
    val previousTitle: String,
    val previousCreatedAtMillis: Long,
    val currentTitle: String,
    val currentCreatedAtMillis: Long,
    val summary: AuditDiff,
    val entries: List<ReportDiffEntry>,
    val unchangedChecks: Int,
) {
    val changedEntries: List<ReportDiffEntry> get() = entries.filter { it.changed }
    val hasChanges: Boolean get() = changedEntries.isNotEmpty()
}

private fun diffKey(category: CheckCategory, name: String): String = "${category.name}/$name"

/**
 * True when a stored report is an interrupted or discarded audit. Partial records
 * keep their evidence but must never act as a completed baseline.
 */
fun DiagnosticReportEntity.isPartialAuditRecord(): Boolean {
    if (title.contains("in progress", ignoreCase = true) ||
        title.contains("partial", ignoreCase = true) ||
        title.contains("discarded", ignoreCase = true)
    ) {
        return true
    }
    return runCatching {
        JSONObject(reportJson).optBoolean("partial", false)
    }.getOrDefault(false)
}

/**
 * Compares two stored audits by category/name, not list position. Returns null
 * when either report predates the structured JSON payload or is a partial record.
 */
fun buildDiffReport(
    previous: DiagnosticReportEntity,
    current: DiagnosticReportEntity,
): ReportDiffReport? {
    if (previous.isPartialAuditRecord() || current.isPartialAuditRecord()) return null
    val previousDigest = previous.toDigest() ?: return null
    val currentDigest = current.toDigest() ?: return null
    val previousByKey = previousDigest.checks.associateBy { diffKey(it.category, it.name) }
    val currentByKey = currentDigest.checks.associateBy { diffKey(it.category, it.name) }

    val entries = mutableListOf<ReportDiffEntry>()
    var unchanged = 0
    currentDigest.checks.forEach { check ->
        val previousCheck = previousByKey[diffKey(check.category, check.name)]
        if (previousCheck == null) {
            entries += ReportDiffEntry(
                category = check.category,
                name = check.name,
                previousStatus = null,
                currentStatus = check.status,
                added = true,
                removed = false,
                worsened = false,
                improved = false,
                newFinding = check.status == CheckStatus.WARNING ||
                    check.status == CheckStatus.CRITICAL,
                resolved = false,
            )
            return@forEach
        }
        val old = previousCheck.status
        val new = check.status
        val oldFinding = old == CheckStatus.WARNING || old == CheckStatus.CRITICAL
        val newFinding = new == CheckStatus.WARNING || new == CheckStatus.CRITICAL
        val entry = ReportDiffEntry(
            category = check.category,
            name = check.name,
            previousStatus = old,
            currentStatus = new,
            added = false,
            removed = false,
            worsened = new.severityRank() > old.severityRank(),
            improved = new.severityRank() < old.severityRank(),
            newFinding = !oldFinding && newFinding,
            resolved = oldFinding && !newFinding && new != CheckStatus.UNKNOWN,
        )
        if (entry.changed) entries += entry else unchanged++
    }
    previousDigest.checks
        .filter { diffKey(it.category, it.name) !in currentByKey }
        .forEach { check ->
            entries += ReportDiffEntry(
                category = check.category,
                name = check.name,
                previousStatus = check.status,
                currentStatus = null,
                added = false,
                removed = true,
                worsened = false,
                improved = false,
                newFinding = false,
                resolved = false,
            )
        }

    entries.sortWith(
        compareBy<ReportDiffEntry>(
            { kindPriority(it) },
            { it.category.ordinal },
            { it.name },
        ),
    )
    return ReportDiffReport(
        previousTitle = previous.title,
        previousCreatedAtMillis = previous.createdAtMillis,
        currentTitle = current.title,
        currentCreatedAtMillis = current.createdAtMillis,
        summary = diffReports(previousDigest, currentDigest),
        entries = entries,
        unchangedChecks = unchanged,
    )
}

private fun kindPriority(entry: ReportDiffEntry): Int = when {
    entry.worsened -> 0
    entry.newFinding -> 1
    entry.added -> 2
    entry.resolved -> 3
    entry.improved -> 4
    entry.removed -> 5
    else -> 6
}
