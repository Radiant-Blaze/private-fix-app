package com.privatefix.app.core.audit

import android.content.Context
import com.privatefix.app.core.notifications.NotificationCenter
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.ReportDigest
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.isPartialAuditRecord
import com.privatefix.app.domain.toDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Previous completed (non-partial) audit used for the change diff. */
data class PreviousCompletedRun(
    val timestampMillis: Long,
    val digest: ReportDigest,
)

/**
 * History queries shared by the manual audit ViewModel and the scheduled
 * WorkManager audit so both compare against exactly the same previous run.
 */
object AuditHistory {

    suspend fun loadPreviousCompletedRun(
        history: HistoryRepository,
        excludeReportId: Long? = null,
    ): PreviousCompletedRun? = try {
        history.allReports().asSequence()
            .filter { report -> report.id != excludeReportId }
            .filterNot { report -> report.isPartialAuditRecord() }
            .mapNotNull { report ->
                report.toDigest()?.let { digest ->
                    PreviousCompletedRun(report.createdAtMillis, digest)
                }
            }
            .maxByOrNull { it.timestampMillis }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }
}

/**
 * The single notification rule for a completed audit. A scheduled audit must
 * alert on exactly the same conditions as a manual one: critical first result,
 * or any new/worsened finding compared with the previous completed run.
 */
object AuditNotifier {

    suspend fun notifyIfWorsened(
        context: Context,
        checks: List<DiagnosticCheck>,
        diff: AuditDiff?,
        hadPreviousRun: Boolean,
    ) {
        val applicationContext = context.applicationContext
        val settings = SettingsRepository(applicationContext)
        val notificationCenter = NotificationCenter(applicationContext)
        try {
            if (!settings.notificationsEnabled.first()) return
            val hasCritical = checks.any { it.status == CheckStatus.CRITICAL }
            val worsened = diff != null && (diff.newFindings > 0 || diff.worsened > 0)
            if (!worsened && !(hadPreviousRun.not() && hasCritical)) return
            val summary = buildString {
                if (hasCritical) append("Critical check present. ")
                diff?.let {
                    append("${it.newFindings} new finding(s), ${it.worsened} worsened check(s).")
                }
            }.trim()
            notificationCenter.notifyAuditWorsening(summary)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // A notification failure must never fail the persisted audit.
        }
    }
}
