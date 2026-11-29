package com.privatefix.app.domain.privacy

import com.privatefix.app.domain.ReportDigest
import com.privatefix.app.domain.diagnostics.CheckStatus

/**
 * Local maintenance summary shown in Privacy Watch. It merges the latest completed
 * audit report with app changes and GPS review counts; it never starts its own
 * collection and never produces a notification.
 */
data class PrivacyMaintenanceDigest(
    val generatedAtMillis: Long,
    val reportAvailable: Boolean,
    val reportAtMillis: Long?,
    val overallStatus: CheckStatus?,
    val critical: Int,
    val warning: Int,
    val informational: Int,
    val healthy: Int,
    val unknown: Int,
    val checkCount: Int,
    val appChanges: Int,
    val highPriorityAppChanges: Int,
    val gpsTaggedFiles: Int,
    val gpsStrippedFiles: Int,
    val lines: List<String>,
) {
    val headline: String
        get() = when {
            !reportAvailable -> "No completed audit yet"
            critical > 0 -> "$critical critical finding(s) in the latest audit"
            warning > 0 -> "$warning warning(s) in the latest audit"
            appChanges > 0 -> "$appChanges app change(s) since the baseline"
            gpsTaggedFiles > 0 -> "$gpsTaggedFiles image(s) still carry GPS coordinates"
            else -> "Nothing urgent in local history"
        }

    val needsAttention: Boolean
        get() = critical > 0 || warning > 0 || highPriorityAppChanges > 0 || gpsTaggedFiles > 0
}

fun buildPrivacyMaintenanceDigest(
    report: ReportDigest?,
    reportAtMillis: Long?,
    appChanges: AppChangeReport?,
    gpsTaggedFiles: Int,
    gpsStrippedFiles: Int,
    generatedAtMillis: Long = System.currentTimeMillis(),
): PrivacyMaintenanceDigest {
    val lines = buildList {
        if (report == null) {
            add("No completed audit report is stored. Run an audit to add device findings here.")
        } else {
            add(
                "Latest audit: ${report.critical} critical, ${report.warning} warning, " +
                    "${report.healthy} healthy, ${report.unknown} unknown of ${report.checks.size} checks.",
            )
        }
        appChanges?.let { changes ->
            add(
                when {
                    !changes.baselineAvailable ->
                        "App watch has no baseline yet."
                    changes.confirmed.isEmpty() ->
                        "No confirmed app metadata change since the baseline."
                    else ->
                        "${changes.confirmed.size} confirmed app change(s) since the baseline, " +
                            "${changes.highPriority.size} involving signing, installer, " +
                            "permissions or special access."
                },
            )
        }
        add(
            if (gpsTaggedFiles > 0) {
                "$gpsTaggedFiles scanned image(s) currently carry GPS coordinates; " +
                    "$gpsStrippedFiles verified GPS-free copy/copies were created locally."
            } else {
                "No scanned image with GPS coordinates is currently listed. " +
                    "$gpsStrippedFiles verified GPS-free copy/copies were created locally."
            },
        )
    }
    return PrivacyMaintenanceDigest(
        generatedAtMillis = generatedAtMillis,
        reportAvailable = report != null,
        reportAtMillis = reportAtMillis,
        overallStatus = report?.overall,
        critical = report?.critical ?: 0,
        warning = report?.warning ?: 0,
        informational = report?.info ?: 0,
        healthy = report?.healthy ?: 0,
        unknown = report?.unknown ?: 0,
        checkCount = report?.checks?.size ?: 0,
        appChanges = appChanges?.confirmed?.size ?: 0,
        highPriorityAppChanges = appChanges?.highPriority?.size ?: 0,
        gpsTaggedFiles = gpsTaggedFiles.coerceAtLeast(0),
        gpsStrippedFiles = gpsStrippedFiles.coerceAtLeast(0),
        lines = lines,
    )
}
