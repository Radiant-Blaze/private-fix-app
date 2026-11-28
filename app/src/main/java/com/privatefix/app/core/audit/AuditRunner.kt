package com.privatefix.app.core.audit

import android.content.Context
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.data.repositories.AuditRepository
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.data.repositories.SettingsRepository
import com.privatefix.app.domain.AuditDiff
import com.privatefix.app.domain.GeneratedReport
import com.privatefix.app.domain.ReportGenerator
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.DiagnosticEngine
import com.privatefix.app.domain.diagnostics.DiagnosticThresholds
import com.privatefix.app.domain.diffReports
import com.privatefix.app.domain.toDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class AuditRunOutcome(
    val report: GeneratedReport,
    val snapshot: AuditSnapshot,
    val checks: List<DiagnosticCheck>,
    val previousRunMillis: Long?,
    val diff: AuditDiff?,
)

/**
 * The scheduled counterpart of the manual audit in SystemAuditViewModel. It uses
 * the same collaborators and order: persisted thresholds, AuditRepository.collect,
 * DiagnosticEngine over the requested profile, ReportGenerator, the same previous-
 * run diff helper, report persistence, last-run stamp and notification rule.
 */
class AuditRunner(context: Context) {

    private val appContext = context.applicationContext

    suspend fun run(
        profile: AuditProfile = AuditProfile.FULL,
        nowMillis: Long = System.currentTimeMillis(),
    ): AuditRunOutcome {
        val settings = SettingsRepository(appContext)
        val history = HistoryRepository(appContext)
        val auditRepository = AuditRepository(appContext)

        val thresholds: DiagnosticThresholds = runCatching {
            settings.settings.first().diagnosticThresholds
        }.getOrDefault(DiagnosticThresholds())

        val snapshot = withContext(Dispatchers.IO) { auditRepository.collect() }
        val checks = withContext(Dispatchers.Default) {
            DiagnosticEngine(thresholds).evaluate(snapshot, profile)
        }
        val previous = AuditHistory.loadPreviousCompletedRun(history)
        val report = ReportGenerator.generate(
            snapshot = snapshot,
            checks = checks,
            createdAtMillis = nowMillis,
            profile = profile,
            scopeCategories = profile.categories,
        )

        val entity = DiagnosticReportEntity(
            createdAtMillis = report.createdAtMillis,
            title = report.title,
            overallStatus = report.overallStatus.name,
            reportJson = report.json,
            reportText = report.text,
        )
        history.insertReport(entity)
        // Stamp immediately after the report commit. If WorkManager cancels the
        // post-processing below, the next scheduled run still sees this report and
        // does not insert a duplicate.
        runCatching { settings.setLastAuditRunMillis(report.createdAtMillis) }

        val diff = previous?.let { previousRun ->
            entity.toDigest()?.let { digest -> diffReports(previousRun.digest, digest) }
        }
        withContext(Dispatchers.IO) {
            AuditNotifier.notifyIfWorsened(
                context = appContext,
                checks = checks,
                diff = diff,
                hadPreviousRun = previous != null,
            )
            // The manual path archives expired history during ViewModel init.
            // A scheduled run may be the only path for weeks, so keep the active
            // tables bounded after it writes its report.
            val months = runCatching { settings.retentionMonths.first() }.getOrDefault(12)
            runCatching { history.archiveExpiredHistory(months = months) }
        }

        return AuditRunOutcome(
            report = report,
            snapshot = snapshot,
            checks = checks,
            previousRunMillis = previous?.timestampMillis,
            diff = diff,
        )
    }
}
