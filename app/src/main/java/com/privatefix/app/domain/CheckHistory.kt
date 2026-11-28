@file:Suppress("TooManyFunctions")
package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.PartialAuditState
import org.json.JSONArray
import org.json.JSONObject

data class CheckHistoryEntry(
    val timestampMillis: Long,
    val status: CheckStatus,
)

/** Status history for one check, newest first, from saved reports. */
fun checkHistory(
    reports: List<DiagnosticReportEntity>,
    category: CheckCategory,
    name: String,
): List<CheckHistoryEntry> = reports
    .sortedByDescending { it.createdAtMillis }
    .mapNotNull { report ->
        val check = report.toDigest()?.checks?.firstOrNull {
            it.category == category && it.name == name
        } ?: return@mapNotNull null
        CheckHistoryEntry(report.createdAtMillis, check.status)
    }

/**
 * Serializes progress for an interrupted audit. The schema deliberately mirrors the
 * report check array so the same evidence can be resumed without a database change.
 */
fun partialAuditJson(
    startedAtMillis: Long,
    profile: AuditProfile,
    completedCategories: Set<CheckCategory>,
    checks: List<DiagnosticCheck>,
    phase: String,
): String {
    val root = JSONObject()
        .put("schemaVersion", 2)
        .put("generatedAtMillis", startedAtMillis)
        .put("overallStatus", "UNKNOWN")
        .put("partial", true)
        .put("phase", phase)
        .put("profile", profile.name)
        .put(
            "completedCategories",
            JSONArray(completedCategories.map { it.name }),
        )
    val checkArray = JSONArray()
    checks.forEach { check -> checkArray.put(check.toJson()) }
    root.put("checks", checkArray)
    root.put("evidenceLimits", JSONArray(listOf(
        "Partial audit records only categories that finished before the interruption.",
        "Missing categories remain unavailable until the audit is resumed.",
        "No unavailable evidence is inferred from an interrupted run.",
    )))
    return root.toString(2)
}

/**
 * Reads resumable progress from a saved partial report. Completed or discarded
 * records return null so they are never offered again.
 */
fun DiagnosticReportEntity.toPartialAuditState(): PartialAuditState? {
    val root = runCatching { JSONObject(reportJson) }.getOrNull() ?: return null
    if (!root.optBoolean("partial", false)) return null
    val phase = root.optString("phase", "in_progress")
    if (phase == "discarded" || phase == "completed") return null

    val completed: Set<CheckCategory> = buildSet {
        val array = root.optJSONArray("completedCategories") ?: JSONArray()
        for (index in 0 until array.length()) {
            runCatching { CheckCategory.valueOf(array.optString(index)) }
                .getOrNull()
                ?.let { category -> add(category) }
        }
    }
    val checks: List<DiagnosticCheck> = runCatching {
        val array = root.optJSONArray("checks") ?: JSONArray()
        buildList {
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.toDiagnosticCheck()?.let { check -> add(check) }
            }
        }
    }.getOrDefault(emptyList())

    val profile = runCatching {
        AuditProfile.valueOf(root.optString("profile", AuditProfile.FULL.name))
    }.getOrDefault(AuditProfile.FULL)

    return PartialAuditState(
        reportId = id,
        startedAtMillis = root.optLong("generatedAtMillis", createdAtMillis),
        profile = profile,
        completedCategories = completed.ifEmpty { checks.map { it.category }.toSet() },
        checks = checks,
        phase = phase,
    )
}

private fun DiagnosticCheck.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("category", category.name)
    .put("name", name)
    .put("status", status.name)
    .put("severity", severity.name)
    .put("confidence", confidence.name)
    .put("evidence", evidence)
    .put("expected", expected ?: JSONObject.NULL)
    .put("explanation", explanation)
    .put("recommendation", recommendation ?: JSONObject.NULL)
    .put("availability", availability.name)
    .put("timestampMillis", timestampMillis)
    .put("threshold", threshold ?: JSONObject.NULL)
    .put("limitation", limitation ?: JSONObject.NULL)

private fun JSONObject.toDiagnosticCheck(): DiagnosticCheck? {
    val id = optString("id").takeIf { it.isNotBlank() } ?: return null
    return DiagnosticCheck(
        id = id,
        category = runCatching { CheckCategory.valueOf(optString("category")) }
            .getOrDefault(CheckCategory.DEVICE),
        name = optString("name", "Unnamed check"),
        status = runCatching { CheckStatus.valueOf(optString("status")) }
            .getOrDefault(CheckStatus.UNKNOWN),
        severity = runCatching { CheckSeverity.valueOf(optString("severity")) }
            .getOrDefault(CheckSeverity.INFO),
        confidence = runCatching { CheckConfidence.valueOf(optString("confidence")) }
            .getOrDefault(CheckConfidence.LOW),
        evidence = optString("evidence", "No evidence recorded."),
        expected = optString("expected").takeIf { it.isNotBlank() && it != "null" },
        explanation = optString("explanation", "No explanation recorded."),
        recommendation = optString("recommendation").takeIf { it.isNotBlank() && it != "null" },
        availability = runCatching { CheckAvailability.valueOf(optString("availability")) }
            .getOrDefault(CheckAvailability.PUBLIC_API),
        timestampMillis = optLong("timestampMillis", 0L),
        threshold = optString("threshold").takeIf { it.isNotBlank() && it != "null" },
        limitation = optString("limitation").takeIf { it.isNotBlank() && it != "null" },
    )
}
