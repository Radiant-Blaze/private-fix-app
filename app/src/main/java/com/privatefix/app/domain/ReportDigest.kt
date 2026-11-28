package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import org.json.JSONArray
import org.json.JSONObject

data class ReportCheck(
    val category: CheckCategory,
    val name: String,
    val status: CheckStatus,
    val severity: CheckSeverity,
    val evidence: String,
    val expected: String?,
    val explanation: String,
    val recommendation: String?,
    val availability: CheckAvailability = CheckAvailability.PUBLIC_API,
)

data class ReportDigest(
    val overall: CheckStatus,
    val checks: List<ReportCheck>,
) {
    val critical: Int = checks.count { it.status == CheckStatus.CRITICAL }
    val warning: Int = checks.count { it.status == CheckStatus.WARNING }
    val info: Int = checks.count { it.status == CheckStatus.INFORMATIONAL }
    val healthy: Int = checks.count { it.status == CheckStatus.HEALTHY }
    val unknown: Int = checks.count { it.status == CheckStatus.UNKNOWN }
    val byCategory: Map<CheckCategory, List<ReportCheck>> = checks.groupBy { it.category }
}

fun DiagnosticReportEntity.toDigest(): ReportDigest? = runCatching {
    val root = JSONObject(reportJson)
    val checksArray = root.optJSONArray("checks") ?: JSONArray()
    val checks = buildList {
        for (index in 0 until checksArray.length()) {
            val item = checksArray.optJSONObject(index) ?: continue
            add(
                ReportCheck(
                    category = runCatching {
                        CheckCategory.valueOf(item.optString("category"))
                    }.getOrDefault(CheckCategory.DEVICE),
                    name = item.optString("name", "Unnamed check"),
                    status = runCatching {
                        CheckStatus.valueOf(item.optString("status"))
                    }.getOrDefault(CheckStatus.UNKNOWN),
                    severity = runCatching {
                        CheckSeverity.valueOf(item.optString("severity"))
                    }.getOrDefault(CheckSeverity.INFO),
                    evidence = item.optString("evidence", "No evidence recorded."),
                    expected = item.optString("expected").takeIf {
                        it.isNotBlank() && it != "null"
                    },
                    explanation = item.optString("explanation", "No explanation recorded."),
                    recommendation = item.optString("recommendation").takeIf {
                        it.isNotBlank() && it != "null"
                    },
                    availability = runCatching {
                        CheckAvailability.valueOf(item.optString("availability"))
                    }.getOrDefault(CheckAvailability.PUBLIC_API),
                ),
            )
        }
    }
    val overall = runCatching {
        CheckStatus.valueOf(root.optString("overallStatus"))
    }.getOrDefault(CheckStatus.UNKNOWN)
    ReportDigest(overall, checks)
}.getOrNull()
