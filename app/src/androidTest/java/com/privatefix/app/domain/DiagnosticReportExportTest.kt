package com.privatefix.app.domain

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Batch 2 item 50: selected-check export.
 *
 * The real [ReportGenerator] pipeline renders TXT/JSON from a saved report. Selection is
 * explicit: an empty or unmatched selection must not fall back to the whole report, and
 * exporting a subset must leave the saved (whole) report and its document export intact.
 */
@RunWith(AndroidJUnit4::class)
class DiagnosticReportExportTest {

    private val timestamp = 1_700_000_000_000L

    private fun check(
        name: String,
        category: CheckCategory,
        status: CheckStatus,
        availability: CheckAvailability = CheckAvailability.PUBLIC_API,
        threshold: String? = "advisory threshold",
        limitation: String? = "advisory limitation",
        recommendation: String? = "Do the recommended action.",
    ) = DiagnosticCheck(
        id = "test.$name",
        category = category,
        name = name,
        status = status,
        severity = CheckSeverity.MEDIUM,
        confidence = CheckConfidence.HIGH,
        evidence = "evidence for $name",
        expected = "expected for $name",
        explanation = "explanation for $name",
        recommendation = recommendation,
        availability = availability,
        timestampMillis = 1_700_000_123_456L,
        threshold = threshold,
        limitation = limitation,
    )

    private fun defaultChecks() = listOf(
        check(
            name = "Battery temperature",
            category = CheckCategory.BATTERY,
            status = CheckStatus.WARNING,
            threshold = "Below 40 °C (advisory)",
            limitation = "Battery sensor only; SoC temperature is unavailable.",
            recommendation = "Let the device cool.",
        ),
        check(
            name = "Storage free space",
            category = CheckCategory.STORAGE,
            status = CheckStatus.HEALTHY,
        ),
        check(
            name = "Kernel wakelocks",
            category = CheckCategory.PERFORMANCE,
            status = CheckStatus.UNKNOWN,
            availability = CheckAvailability.UNAVAILABLE,
            threshold = null,
            limitation = null,
            recommendation = null,
        ),
    )

    private fun completedReport(checks: List<DiagnosticCheck> = defaultChecks()): DiagnosticReportEntity {
        val generated = ReportGenerator.generate(
            snapshot = snapshot(),
            checks = checks,
            createdAtMillis = timestamp,
            profile = AuditProfile.FULL,
            scopeCategories = AuditProfile.FULL.categories,
        )
        return DiagnosticReportEntity(
            id = 7,
            createdAtMillis = timestamp,
            title = generated.title,
            overallStatus = generated.overallStatus.name,
            reportJson = generated.json,
            reportText = generated.text,
        )
    }

    private fun partialReport(checks: List<DiagnosticCheck> = defaultChecks()): DiagnosticReportEntity =
        DiagnosticReportEntity(
            id = 8,
            createdAtMillis = timestamp,
            title = "Phone Monitor audit · partial",
            overallStatus = "UNKNOWN",
            reportJson = partialAuditJson(
                startedAtMillis = timestamp,
                profile = AuditProfile.FULL,
                completedCategories = setOf(CheckCategory.BATTERY),
                checks = checks,
                phase = "cancelled",
            ),
            reportText = "Partial audit",
        )

    @Test
    fun emptyOrUnmatchedSelectionNeverExportsAnything() {
        val report = completedReport()

        assertNull(ReportGenerator.exportSelected(report, emptySet()))
        assertNull(
            ReportGenerator.exportSelected(
                report,
                setOf(CheckSelectionKey(CheckCategory.SENSORS, "Missing check")),
            ),
        )
    }

    @Test
    fun explicitSelectionExportsOnlyChosenChecksWithEveryField() {
        val report = completedReport()
        val originalJson = report.reportJson
        val originalText = report.reportText

        val export = ReportGenerator.exportSelected(
            report,
            setOf(CheckSelectionKey(CheckCategory.BATTERY, "Battery temperature")),
        )!!

        val root = JSONObject(export.json)
        assertEquals(1, root.getInt("selectedCount"))
        assertTrue(root.getBoolean("selection"))
        assertEquals("explicit", root.getString("selectionMode"))
        assertEquals(7L, root.getLong("sourceReportId"))
        assertEquals(report.title, root.getString("sourceReportTitle"))

        val selectedChecks = root.getJSONArray("checks")
        assertEquals(1, selectedChecks.length())
        val exported = selectedChecks.getJSONObject(0)
        assertEquals("BATTERY", exported.getString("category"))
        assertEquals("Battery", exported.getString("categoryLabel"))
        assertEquals("Battery temperature", exported.getString("name"))
        assertEquals("WARNING", exported.getString("status"))
        assertEquals("MEDIUM", exported.getString("severity"))
        assertEquals("HIGH", exported.getString("confidence"))
        assertEquals("evidence for Battery temperature", exported.getString("evidence"))
        assertEquals("expected for Battery temperature", exported.getString("expected"))
        assertEquals("explanation for Battery temperature", exported.getString("explanation"))
        assertEquals("Let the device cool.", exported.getString("recommendation"))
        assertEquals("PUBLIC_API", exported.getString("availability"))
        assertEquals("Public Android API", exported.getString("availabilityLabel"))
        assertEquals("Below 40 °C (advisory)", exported.getString("threshold"))
        assertEquals("Battery sensor only; SoC temperature is unavailable.", exported.getString("limitation"))
        assertEquals(1_700_000_123_456L, exported.getLong("timestampMillis"))
        assertTrue(exported.getString("checkedAt").isNotBlank())

        assertTrue(export.text.contains("Selection: explicit · 1 of 3 checks"))
        assertTrue(export.text.contains("Recommendation: Let the device cool."))
        assertTrue(export.text.contains("Availability: Public Android API (PUBLIC_API)"))
        assertTrue(export.text.contains("Threshold: Below 40 °C (advisory)"))
        assertTrue(export.text.contains("Limitation: Battery sensor only; SoC temperature is unavailable."))
        assertFalse("Unselected checks must not be exported", export.text.contains("Storage free space"))
        assertFalse(export.text.contains("Kernel wakelocks"))

        // The whole report is untouched and still exports every check.
        assertEquals(originalJson, report.reportJson)
        assertEquals(originalText, report.reportText)
        assertEquals(3, selectableChecks(report.reportJson).size)
        val wholeHtml = ReportExporter.html(report, ReportTemplate.FULL)
        assertTrue(wholeHtml.contains("Battery temperature"))
        assertTrue(wholeHtml.contains("Storage free space"))
        assertTrue(wholeHtml.contains("Kernel wakelocks"))
    }

    @Test
    fun partialSourceIsLabeledAndSelectionStillLimitsTheExport() {
        val report = partialReport()

        val export = ReportGenerator.exportSelected(
            report,
            setOf(CheckSelectionKey(CheckCategory.STORAGE, "Storage free space")),
        )!!

        assertTrue(export.partial)
        val root = JSONObject(export.json)
        assertTrue(root.getBoolean("partial"))
        assertTrue(root.getBoolean("sourcePartialRecord"))
        assertEquals(1, root.getInt("selectedCount"))
        assertEquals(1, root.getJSONArray("checks").length())
        assertTrue(export.text.contains("Source record: PARTIAL"))
        assertTrue(export.text.contains("excluded from previous-run comparisons"))
        assertFalse(export.text.contains("Battery temperature"))
    }

    @Test
    fun wholeReportExportIsUnchangedByASelectedExport() {
        val report = completedReport()
        val htmlBefore = ReportExporter.html(report, ReportTemplate.FULL)
        val textBefore = report.reportJson

        ReportGenerator.exportSelected(
            report,
            setOf(
                CheckSelectionKey(CheckCategory.BATTERY, "Battery temperature"),
                CheckSelectionKey(CheckCategory.PERFORMANCE, "Kernel wakelocks"),
            ),
        )

        assertEquals(textBefore, report.reportJson)
        assertEquals(htmlBefore, ReportExporter.html(report, ReportTemplate.FULL))
        assertEquals(3, report.toDigest()!!.checks.size)
    }

    private fun snapshot() = AuditSnapshot(
        collectedAtMillis = timestamp,
        battery = null,
        thermal = null,
        storage = null,
        device = null,
        security = null,
        network = null,
        apps = emptyList(),
        sensors = emptyList(),
        deviceMonitor = null,
        media = null,
        sdCardTests = emptyList(),
    )
}
