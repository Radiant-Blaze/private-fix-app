package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.defaultCheckLimitation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportGeneratorTest {

    @Test
    fun jsonRoundTripsQuotesNewlinesAndBackslashes() {
        val evidence = "quote \" newline\n backslash \\"
        val check = DiagnosticCheck(
            id = "test.escape",
            category = CheckCategory.BATTERY,
            name = "Escaping",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.HIGH,
            evidence = evidence,
            expected = null,
            explanation = "JSON must escape this value.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestampMillis = 1_700_000_000_000,
        )

        val report = ReportGenerator.generate(snapshot(), listOf(check))
        val root = JSONObject(report.json)
        val checks = root.getJSONArray("checks")

        assertEquals(1, checks.length())
        assertEquals(evidence, checks.getJSONObject(0).getString("evidence"))
        assertTrue(report.text.contains("Escaping"))
    }

    @Test
    fun serializedReportPreservesCountsTimestampAndAvailability() {
        val timestamp = 1_700_000_123_456L
        val checks = listOf(
            check("a", CheckStatus.CRITICAL, CheckSeverity.HIGH, CheckAvailability.PUBLIC_API),
            check("b", CheckStatus.WARNING, CheckSeverity.MEDIUM, CheckAvailability.SPECIAL_ACCESS),
            check("c", CheckStatus.HEALTHY, CheckSeverity.INFO, CheckAvailability.PUBLIC_API),
            check("d", CheckStatus.UNKNOWN, CheckSeverity.INFO, CheckAvailability.UNAVAILABLE),
        )
        val report = ReportGenerator.generate(snapshot().copy(collectedAtMillis = timestamp), checks)
        val root = JSONObject(report.json)
        val parsed = com.privatefix.app.data.local.DiagnosticReportEntity(
            id = 1,
            createdAtMillis = timestamp,
            title = "test",
            overallStatus = root.getString("overallStatus"),
            reportJson = report.json,
            reportText = report.text,
        ).toDigest()!!

        assertEquals(4, root.getJSONArray("checks").length())
        assertEquals("CRITICAL", root.getString("overallStatus"))
        assertEquals(report.createdAtMillis, root.getLong("generatedAtMillis"))
        assertEquals(1, parsed.critical)
        assertEquals(1, parsed.warning)
        assertEquals(1, parsed.healthy)
        assertEquals(1, parsed.unknown)
        assertEquals(CheckAvailability.UNAVAILABLE, parsed.checks.last().availability)
        assertTrue(report.text.contains("Availability:"))
    }

    // ---- Item 53: full inventory -----------------------------------------

    @Test
    fun reportJsonListsEveryCheckIncludingUnavailableWithInventoryCounts() {
        val checks = listOf(
            detailedCheck("battery", CheckCategory.BATTERY, CheckStatus.HEALTHY, CheckAvailability.PUBLIC_API),
            detailedCheck("thermal", CheckCategory.THERMAL, CheckStatus.WARNING, CheckAvailability.SPECIAL_ACCESS),
            detailedCheck("storage", CheckCategory.STORAGE, CheckStatus.UNKNOWN, CheckAvailability.ADB_ASSISTED),
            detailedCheck("device", CheckCategory.DEVICE, CheckStatus.CRITICAL, CheckAvailability.UNAVAILABLE),
            detailedCheck("apps", CheckCategory.APPLICATIONS, CheckStatus.UNKNOWN, CheckAvailability.UNAVAILABLE),
        )

        val report = ReportGenerator.generate(snapshot(), checks)
        val root = JSONObject(report.json)
        val storedChecks = root.getJSONArray("checks")

        assertEquals(5, storedChecks.length())
        val names = (0 until storedChecks.length()).map { storedChecks.getJSONObject(it).getString("name") }
        assertEquals(checks.map { it.name }, names)
        assertEquals("UNAVAILABLE", storedChecks.getJSONObject(3).getString("availability"))

        val inventory = root.getJSONObject("checkInventory")
        assertEquals(5, inventory.getInt("total"))
        assertEquals(3, inventory.getInt("available"))
        assertEquals(2, inventory.getInt("unavailable"))
        assertEquals(2, inventory.getInt("unknownStatus"))
        val byCategory = inventory.getJSONObject("byCategory")
        assertEquals(1, byCategory.getInt("BATTERY"))
        assertEquals(1, byCategory.getInt("APPLICATIONS"))

        assertTrue(report.text.contains("Check inventory: 5 evaluated"))
        assertTrue(report.text.contains("  - available: 3"))
        assertTrue(report.text.contains("  - unavailable: 2"))
        assertTrue(report.text.contains("  - unknown status: 2"))
    }

    @Test
    fun auditScopeProfileLabelsArePersistedAndReadBack() {
        val checks = AuditProfile.QUICK.categories.map { category ->
            detailedCheck(category.name.lowercase(), category, CheckStatus.UNKNOWN, CheckAvailability.UNAVAILABLE)
        }

        val report = ReportGenerator.generate(
            snapshot = snapshot(),
            checks = checks,
            profile = AuditProfile.QUICK,
            scopeCategories = AuditProfile.QUICK.categories,
        )
        val scope = JSONObject(report.json).getJSONObject("auditScope")

        assertEquals("QUICK", scope.getString("profile"))
        assertEquals("Quick", scope.getString("profileLabel"))
        assertTrue(scope.getBoolean("scopeRecorded"))
        val categories = scope.getJSONArray("categories")
        assertEquals(
            AuditProfile.QUICK.categories.map { it.name }.toSet(),
            (0 until categories.length()).map { categories.getString(it) }.toSet(),
        )
        val excluded = scope.getJSONArray("excludedCategories")
        val excludedNames = (0 until excluded.length()).map { excluded.getString(it) }
        assertTrue(excludedNames.containsAll(listOf("APPLICATIONS", "MEDIA", "SENSORS")))
        assertFalse(excludedNames.contains("BATTERY"))

        val parsed = readReportScope(report.json)!!
        assertEquals("QUICK", parsed.profileName)
        assertEquals("Quick", parsed.profileLabel)
        assertTrue(parsed.isRecorded)
        assertTrue(parsed.displayLabel.startsWith("Quick"))

        assertTrue(report.text.contains("Profile: Quick (QUICK)"))
        assertTrue(report.text.contains("Categories excluded by this scope:"))
    }

    // ---- Item 54: evidence limits ----------------------------------------

    @Test
    fun thresholdLimitationAndAvailabilityAppearInJsonAndText() {
        val detailed = detailedCheck(
            name = "Battery temperature",
            category = CheckCategory.BATTERY,
            status = CheckStatus.WARNING,
            availability = CheckAvailability.ADB_ASSISTED,
            threshold = "Battery ≤ 40 °C (advisory)",
            limitation = "Thermal zones are not readable by ordinary apps.",
        )
        val defaulted = detailedCheck(
            name = "Kernel wakelocks",
            category = CheckCategory.PERFORMANCE,
            status = CheckStatus.UNKNOWN,
            availability = CheckAvailability.UNAVAILABLE,
            threshold = null,
            limitation = null,
        )

        val report = ReportGenerator.generate(snapshot(), listOf(detailed, defaulted))
        val checks = JSONObject(report.json).getJSONArray("checks")

        val first = checks.getJSONObject(0)
        assertEquals("ADB_ASSISTED", first.getString("availability"))
        assertEquals("ADB-assisted diagnostics", first.getString("availabilityLabel"))
        assertEquals("Battery ≤ 40 °C (advisory)", first.getString("threshold"))
        assertEquals("Thermal zones are not readable by ordinary apps.", first.getString("limitation"))

        val second = checks.getJSONObject(1)
        assertEquals("UNAVAILABLE", second.getString("availability"))
        assertEquals("No advisory threshold is recorded for this check.", second.getString("threshold"))
        assertEquals(defaultCheckLimitation(CheckAvailability.UNAVAILABLE), second.getString("limitation"))

        assertTrue(report.text.contains("Availability: ADB-assisted diagnostics (ADB_ASSISTED)"))
        assertTrue(report.text.contains("Threshold: Battery ≤ 40 °C (advisory)"))
        assertTrue(report.text.contains("Limitation: Thermal zones are not readable by ordinary apps."))
        assertTrue(report.text.contains("Threshold: No advisory threshold is recorded for this check."))
        assertTrue(
            report.text.contains(
                "Limitation: ${defaultCheckLimitation(CheckAvailability.UNAVAILABLE)}",
            ),
        )
    }

    @Test
    fun legacyReportShowsExplicitNotRecordedValues() {
        val legacyJson = JSONObject()
            .put("overallStatus", "WARNING")
            .put(
                "checks",
                JSONArray().put(
                    JSONObject()
                        .put("category", "BATTERY")
                        .put("name", "Legacy battery check")
                        .put("status", "WARNING")
                        .put("severity", "MEDIUM")
                        .put("confidence", "LOW")
                        .put("evidence", "Old evidence")
                        .put("explanation", "Old explanation"),
                ),
            )
            .toString()
        val legacy = DiagnosticReportEntity(
            id = 3,
            createdAtMillis = 1_700_000_000_000L,
            title = "Legacy audit",
            overallStatus = "WARNING",
            reportJson = legacyJson,
            reportText = "Legacy report text",
        )

        val html = ReportExporter.html(legacy, ReportTemplate.FULL)
        assertTrue(html.contains("Availability: Not recorded in this saved report."))
        assertTrue(html.contains("Threshold: No advisory threshold is recorded for this check."))
        assertTrue(html.contains("Limitation: Not recorded in this saved report."))

        val export = ReportGenerator.exportSelected(
            legacy,
            setOf(CheckSelectionKey(CheckCategory.BATTERY, "Legacy battery check")),
        )!!
        val exported = JSONObject(export.json).getJSONArray("checks").getJSONObject(0)

        assertTrue(exported.isNull("availability"))
        assertEquals("Not recorded in this saved report.", exported.getString("availabilityLabel"))
        assertEquals("No advisory threshold is recorded for this check.", exported.getString("threshold"))
        assertEquals("Not recorded in this saved report.", exported.getString("limitation"))
        assertTrue(exported.isNull("timestampMillis"))
        assertTrue(export.text.contains("Availability: Not recorded in this saved report."))
        assertTrue(export.text.contains("Threshold: No advisory threshold is recorded for this check."))
        assertTrue(export.text.contains("Limitation: Not recorded in this saved report."))
        assertTrue(export.text.contains("Checked at: Not recorded in this saved report."))
    }

    private fun detailedCheck(
        name: String,
        category: CheckCategory,
        status: CheckStatus,
        availability: CheckAvailability,
        threshold: String? = "advisory threshold",
        limitation: String? = "advisory limitation",
    ) = DiagnosticCheck(
        id = "test.$name",
        category = category,
        name = name,
        status = status,
        severity = CheckSeverity.INFO,
        confidence = CheckConfidence.MEDIUM,
        evidence = "evidence $name",
        expected = null,
        explanation = "explanation $name",
        recommendation = null,
        availability = availability,
        timestampMillis = 1_700_000_123_456L,
        threshold = threshold,
        limitation = limitation,
    )

    private fun check(
        id: String,
        status: CheckStatus,
        severity: CheckSeverity,
        availability: CheckAvailability,
    ) = DiagnosticCheck(
        id = id,
        category = CheckCategory.DEVICE,
        name = id,
        status = status,
        severity = severity,
        confidence = CheckConfidence.MEDIUM,
        evidence = "evidence",
        expected = null,
        explanation = "explanation",
        recommendation = null,
        availability = availability,
        timestampMillis = 1_700_000_123_456L,
    )

    private fun snapshot() = AuditSnapshot(
        collectedAtMillis = 1_700_000_000_000,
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
