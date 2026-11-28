package com.privatefix.app.domain

import com.privatefix.app.domain.diagnostics.CheckStatus

data class AuditDiff(
    val newFindings: Int,
    val resolvedFindings: Int,
    val worsened: Int,
    val improved: Int,
    val addedChecks: Int,
    val removedChecks: Int,
) {
    val hasChanges: Boolean
        get() = newFindings + resolvedFindings + worsened + improved +
            addedChecks + removedChecks > 0
}

/** Human-readable classification for one changed check between two saved audits. */
enum class AuditChangeKind(val label: String) {
    NEW_FINDING("New finding"),
    WORSENED("Worsened"),
    NOW_UNAVAILABLE("Now unavailable"),
    RESOLVED("Resolved"),
    IMPROVED("Improved"),
    NEWLY_AVAILABLE("Newly available"),
    ADDED("Added check"),
    REMOVED("Removed check"),
}

data class AuditCheckChange(
    val category: com.privatefix.app.domain.diagnostics.CheckCategory,
    val name: String,
    val kind: AuditChangeKind,
    val previousStatus: CheckStatus?,
    val currentStatus: CheckStatus?,
)

/**
 * Lists the individual checks that differ between two reports. This is the detail
 * behind [diffReports]; entries are ordered from most to least urgent.
 */
fun diffReportChanges(
    previous: ReportDigest,
    current: ReportDigest,
): List<AuditCheckChange> {
    val previousByKey = previous.checks.associateBy { "${it.category.name}/${it.name}" }
    val currentByKey = current.checks.associateBy { "${it.category.name}/${it.name}" }
    val changes = mutableListOf<AuditCheckChange>()

    currentByKey.forEach { (key, check) ->
        val old = previousByKey[key]
        if (old == null) {
            changes += AuditCheckChange(
                category = check.category,
                name = check.name,
                kind = if (check.status.isFinding()) {
                    AuditChangeKind.NEW_FINDING
                } else {
                    AuditChangeKind.ADDED
                },
                previousStatus = null,
                currentStatus = check.status,
            )
            return@forEach
        }
        if (old.status == check.status) return@forEach

        val kind = when {
            check.status == CheckStatus.UNKNOWN ->
                AuditChangeKind.NOW_UNAVAILABLE

            old.status == CheckStatus.UNKNOWN ->
                AuditChangeKind.NEWLY_AVAILABLE

            old.status.isFinding() && !check.status.isFinding() ->
                AuditChangeKind.RESOLVED

            !old.status.isFinding() && check.status.isFinding() ->
                AuditChangeKind.NEW_FINDING

            check.status.severityRank() > old.status.severityRank() ->
                AuditChangeKind.WORSENED

            else -> AuditChangeKind.IMPROVED
        }
        changes += AuditCheckChange(
            category = check.category,
            name = check.name,
            kind = kind,
            previousStatus = old.status,
            currentStatus = check.status,
        )
    }

    previousByKey.keys.filter { it !in currentByKey }.forEach { key ->
        val old = previousByKey.getValue(key)
        changes += AuditCheckChange(
            category = old.category,
            name = old.name,
            kind = AuditChangeKind.REMOVED,
            previousStatus = old.status,
            currentStatus = null,
        )
    }

    return changes.sortedWith(
        compareBy(
            { it.kind.ordinal },
            { -(it.currentStatus ?: it.previousStatus ?: CheckStatus.UNKNOWN).severityRank() },
            { it.name },
        ),
    )
}

private fun CheckStatus.isFinding(): Boolean =
    this == CheckStatus.WARNING || this == CheckStatus.CRITICAL


/** Compares two report digests by category/name, not list position. */
fun diffReports(previous: ReportDigest, current: ReportDigest): AuditDiff {
    val previousByKey = previous.checks.associateBy { "${it.category.name}/${it.name}" }
    val currentByKey = current.checks.associateBy { "${it.category.name}/${it.name}" }

    var newFindings = 0
    var resolved = 0
    var worsened = 0
    var improved = 0
    var added = 0
    var removed = 0

    currentByKey.forEach { (key, check) ->
        val old = previousByKey[key]
        if (old == null) {
            added++
            if (check.status == CheckStatus.WARNING || check.status == CheckStatus.CRITICAL) {
                newFindings++
            }
        } else {
            val oldRank = old.status.severityRank()
            val newRank = check.status.severityRank()
            if (newRank > oldRank) worsened++
            if (newRank < oldRank) improved++
            val oldFinding = old.status == CheckStatus.WARNING ||
                old.status == CheckStatus.CRITICAL
            val newFinding = check.status == CheckStatus.WARNING ||
                check.status == CheckStatus.CRITICAL
            if (!oldFinding && newFinding) newFindings++
            if (oldFinding && !newFinding &&
                check.status != CheckStatus.UNKNOWN
            ) {
                resolved++
            }
        }
    }
    previousByKey.keys.filter { it !in currentByKey }.forEach { removed++ }

    return AuditDiff(
        newFindings = newFindings,
        resolvedFindings = resolved,
        worsened = worsened,
        improved = improved,
        addedChecks = added,
        removedChecks = removed,
    )
}
