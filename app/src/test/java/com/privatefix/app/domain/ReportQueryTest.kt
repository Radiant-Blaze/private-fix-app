package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportQueryTest {

    private fun report(id: Long, at: Long, status: String, title: String = "audit $id") =
        DiagnosticReportEntity(
            id = id,
            createdAtMillis = at,
            title = title,
            overallStatus = status,
            reportJson = """{"overallStatus":"$status","checks":[]}""",
            reportText = title,
        )

    private val reports = listOf(
        report(1, 100, "CRITICAL", "first"),
        report(2, 200, "WARNING", "second"),
        report(3, 300, "HEALTHY", "third"),
        report(4, 400, "UNKNOWN", "fourth"),
    )
    private val digests = reports.associate { it.id to it.toDigest() }

    @Test fun allFilterKeepsEverything() {
        assertEquals(4, filterReports(reports, digests, "", ReportFilter.ALL, ReportSort.NEWEST).size)
    }

    @Test fun severityFilters() {
        assertEquals(listOf(1L), filterReports(reports, digests, "", ReportFilter.CRITICAL, ReportSort.NEWEST).map { it.id })
        assertEquals(listOf(2L), filterReports(reports, digests, "", ReportFilter.WARNING, ReportSort.NEWEST).map { it.id })
        assertEquals(listOf(3L), filterReports(reports, digests, "", ReportFilter.HEALTHY, ReportSort.NEWEST).map { it.id })
        assertEquals(listOf(4L), filterReports(reports, digests, "", ReportFilter.UNKNOWN, ReportSort.NEWEST).map { it.id })
    }

    @Test fun newestOldestOrdering() {
        assertEquals(listOf(4L, 3L, 2L, 1L), filterReports(reports, digests, "", ReportFilter.ALL, ReportSort.NEWEST).map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L), filterReports(reports, digests, "", ReportFilter.ALL, ReportSort.OLDEST).map { it.id })
    }

    @Test fun severityOrderingAndEqualTimestamps() {
        val equal = listOf(report(5, 500, "HEALTHY"), report(6, 500, "CRITICAL"), report(7, 500, "WARNING"))
        val sorted = filterReports(equal, equal.associate { it.id to it.toDigest() }, "", ReportFilter.ALL, ReportSort.SEVERITY)
        assertEquals(6L, sorted.first().id)
        assertEquals(5L, sorted.last().id)
        assertEquals(3, sorted.size)
    }

    @Test fun missingDigestIsUnavailable() {
        val unknown = report(9, 900, "HEALTHY")
        val filtered = filterReports(listOf(unknown), emptyMap(), "", ReportFilter.UNKNOWN, ReportSort.NEWEST)
        assertEquals(listOf(9L), filtered.map { it.id })
    }

    @Test fun queryAndEmptyResults() {
        assertEquals(listOf(2L), filterReports(reports, digests, "second", ReportFilter.ALL, ReportSort.NEWEST).map { it.id })
        assertEquals(emptyList<DiagnosticReportEntity>(), filterReports(reports, digests, "zzz", ReportFilter.ALL, ReportSort.NEWEST))
    }

    // ---- Batch 2 item 52: partial audits ---------------------------------

    private fun partialCheck(id: String = "partial.battery") = DiagnosticCheck(
        id = id,
        category = CheckCategory.BATTERY,
        name = "Battery level",
        status = CheckStatus.WARNING,
        severity = CheckSeverity.MEDIUM,
        confidence = CheckConfidence.HIGH,
        evidence = "38% while idle",
        expected = "Above 40%",
        explanation = "Battery is below the advisory level.",
        recommendation = "Charge soon.",
        availability = CheckAvailability.PUBLIC_API,
        timestampMillis = 1_700_000_123_456L,
        threshold = "Below 40% (advisory)",
        limitation = "Public battery API only.",
    )

    private fun structuredJson(checks: List<Pair<String, String>>, partial: Boolean): String {
        val array = JSONArray()
        checks.forEach { (name, status) ->
            array.put(
                JSONObject()
                    .put("category", "BATTERY")
                    .put("name", name)
                    .put("status", status)
                    .put("severity", "INFO")
                    .put("evidence", "evidence")
                    .put("explanation", "explanation")
                    .put("availability", "PUBLIC_API"),
            )
        }
        return JSONObject()
            .put("overallStatus", "WARNING")
            .put("partial", partial)
            .put("checks", array)
            .toString()
    }

    private fun structuredReport(
        id: Long,
        at: Long,
        title: String,
        checks: List<Pair<String, String>>,
        partial: Boolean = false,
    ) = DiagnosticReportEntity(
        id = id,
        createdAtMillis = at,
        title = title,
        overallStatus = "WARNING",
        reportJson = structuredJson(checks, partial),
        reportText = title,
    )

    @Test
    fun persistedPartialAuditJsonRoundTripsProfileCategoriesChecksAndPhase() {
        val checks = listOf(
            partialCheck(),
            partialCheck("partial.storage").copy(
                category = CheckCategory.STORAGE,
                name = "Free space",
            ),
        )
        val json = partialAuditJson(
            startedAtMillis = 1_700_000_000_000L,
            profile = AuditProfile.DEEP,
            completedCategories = setOf(CheckCategory.BATTERY, CheckCategory.STORAGE),
            checks = checks,
            phase = "cancelled",
        )
        val entity = DiagnosticReportEntity(
            id = 11,
            createdAtMillis = 1_700_000_000_000L,
            title = "Phone Monitor audit · partial",
            overallStatus = "UNKNOWN",
            reportJson = json,
            reportText = "Partial audit text",
        )

        val state = entity.toPartialAuditState()!!

        assertEquals(11L, state.reportId)
        assertEquals(1_700_000_000_000L, state.startedAtMillis)
        assertEquals(AuditProfile.DEEP, state.profile)
        assertEquals(setOf(CheckCategory.BATTERY, CheckCategory.STORAGE), state.completedCategories)
        assertEquals(checks, state.checks)
        assertEquals("cancelled", state.phase)
        assertTrue(state.isResumable)
        assertTrue(entity.isPartialAuditRecord())
    }

    @Test
    fun discardedPartialIsIdentifiedButNoLongerResumable() {
        val json = partialAuditJson(
            startedAtMillis = 1_700_000_000_000L,
            profile = AuditProfile.FULL,
            completedCategories = setOf(CheckCategory.BATTERY),
            checks = listOf(partialCheck()),
            phase = "discarded",
        )
        val entity = DiagnosticReportEntity(
            id = 12,
            createdAtMillis = 1_700_000_000_000L,
            title = "Phone Monitor audit · discarded partial",
            overallStatus = "UNKNOWN",
            reportJson = json,
            reportText = "Discarded partial",
        )

        assertTrue(entity.isPartialAuditRecord())
        assertNull(entity.toPartialAuditState())
    }

    @Test
    fun partialAuditRecordIsDetectedByTitleAndByJsonFlag() {
        val completedJson = structuredJson(listOf("Stable" to "HEALTHY"), partial = false)
        assertEquals(
            false,
            DiagnosticReportEntity(
                id = 1,
                createdAtMillis = 100,
                title = "Phone Monitor audit · 2026-01-01 10:00:00",
                overallStatus = "HEALTHY",
                reportJson = completedJson,
                reportText = "completed",
            ).isPartialAuditRecord(),
        )

        listOf(
            "Phone Monitor audit · in progress",
            "Phone Monitor audit · partial",
            "Phone Monitor audit · discarded partial",
        ).forEach { title ->
            val entity = DiagnosticReportEntity(
                id = 2,
                createdAtMillis = 100,
                title = title,
                overallStatus = "UNKNOWN",
                reportJson = completedJson,
                reportText = title,
            )
            assertTrue(title, entity.isPartialAuditRecord())
        }

        val flagged = DiagnosticReportEntity(
            id = 3,
            createdAtMillis = 100,
            title = "Phone Monitor audit · 2026-01-01 10:00:00",
            overallStatus = "WARNING",
            reportJson = JSONObject(completedJson).put("partial", true).toString(),
            reportText = "flagged",
        )
        assertTrue(flagged.isPartialAuditRecord())

        val unflagged = flagged.copy(reportJson = JSONObject(completedJson).put("partial", false).toString())
        assertFalse(unflagged.isPartialAuditRecord())
    }

    @Test
    fun buildDiffReportExcludesPartialRecordsButComparesCompletedAudits() {
        val previous = structuredReport(1, 100, "Completed older", listOf("Battery" to "HEALTHY"))
        val current = structuredReport(2, 200, "Completed newer", listOf("Battery" to "CRITICAL"))

        val diff = buildDiffReport(previous, current)
        assertNotNull(diff)
        assertEquals(1, diff!!.summary.newFindings)
        assertEquals(1, diff.summary.worsened)
        assertEquals(1, diff.changedEntries.size)

        val partialPrevious = structuredReport(
            3,
            50,
            "Phone Monitor audit · partial",
            listOf("Battery" to "HEALTHY"),
            partial = true,
        )
        val partialCurrent = structuredReport(
            4,
            300,
            "Phone Monitor audit · discarded partial",
            listOf("Battery" to "WARNING"),
            partial = true,
        )
        val titleOnlyPartial = structuredReport(
            5,
            50,
            "Phone Monitor audit · in progress",
            listOf("Battery" to "HEALTHY"),
        )

        assertNull(buildDiffReport(partialPrevious, current))
        assertNull(buildDiffReport(previous, partialCurrent))
        assertNull(buildDiffReport(partialPrevious, partialCurrent))
        assertNull(buildDiffReport(titleOnlyPartial, current))
    }

    // ---- Saved-view codec -------------------------------------------------

    @Test
    fun presetCodecRoundTripsNameQueryFilterAndSortInOrder() {
        val presets = listOf(
            ReportPreset("Warnings", "battery", ReportFilter.WARNING, ReportSort.SEVERITY),
            ReportPreset("Quoted", """network "wifi" & more""", ReportFilter.ALL, ReportSort.NEWEST),
            ReportPreset("Oldest unknown", "", ReportFilter.UNKNOWN, ReportSort.OLDEST),
            ReportPreset("日本語 view", "温度 > 40", ReportFilter.HEALTHY, ReportSort.OLDEST),
        )

        val decoded = ReportPresetCodec.decode(ReportPresetCodec.encode(presets))

        assertEquals(presets, decoded)
    }

    @Test
    fun presetCodecRejectsDuplicateNamesIgnoringCaseAndWhitespace() {
        val json = JSONArray().apply {
            put(
                JSONObject()
                    .put("name", "  Work  ")
                    .put("query", "first")
                    .put("filter", "WARNING")
                    .put("sort", "SEVERITY"),
            )
            put(
                JSONObject()
                    .put("name", "work")
                    .put("query", "second")
                    .put("filter", "ALL")
                    .put("sort", "OLDEST"),
            )
            put(
                JSONObject()
                    .put("name", "Personal")
                    .put("query", "third")
                    .put("filter", "HEALTHY")
                    .put("sort", "NEWEST"),
            )
        }.toString()

        val decoded = ReportPresetCodec.decode(json)

        assertEquals(listOf("Work", "Personal"), decoded.map { it.name })
        assertEquals("first", decoded[0].query)
        assertEquals(ReportFilter.WARNING, decoded[0].filter)
        assertEquals(ReportSort.SEVERITY, decoded[0].sort)
    }

    @Test
    fun presetCodecCapsPresetsAtEightOnEncodeAndDecode() {
        val many = (1..12).map {
            ReportPreset("Preset $it", "query $it", ReportFilter.ALL, ReportSort.NEWEST)
        }

        val decodedEncoded = ReportPresetCodec.decode(ReportPresetCodec.encode(many))
        assertEquals(8, decodedEncoded.size)
        assertEquals((1..8).map { "Preset $it" }, decodedEncoded.map { it.name })

        // A value written by a future/other version may also exceed the cap.
        val oversized = JSONArray().apply {
            (1..12).forEach { index ->
                put(JSONObject().put("name", "Stored $index"))
            }
        }.toString()
        assertEquals(8, ReportPresetCodec.decode(oversized).size)
    }

    @Test
    fun presetCodecTruncatesNamesToTheStoredMaximum() {
        val longName = "x".repeat(ReportPresetCodec.MAX_NAME_LENGTH + 20)

        val decoded = ReportPresetCodec.decode(
            ReportPresetCodec.encode(
                listOf(ReportPreset(longName, "", ReportFilter.ALL, ReportSort.NEWEST)),
            ),
        )

        assertEquals(ReportPresetCodec.MAX_NAME_LENGTH, decoded.single().name.length)
    }

    @Test
    fun presetCodecFailsClosedOnMalformedJson() {
        listOf<String?>(
            null,
            "",
            "   ",
            "not json",
            "{}",
            "\"presets\"",
            "[{]",
            "[1, 2, 3]",
        ).forEach { encoded ->
            assertEquals(
                "input=$encoded",
                emptyList<ReportPreset>(),
                ReportPresetCodec.decode(encoded),
            )
        }
    }

    @Test
    fun presetCodecKeepsValidEntriesAndSkipsBlankOrUnreadableOnes() {
        val json = JSONArray().apply {
            put(JSONObject().put("name", "   ").put("query", "blank"))
            put(
                JSONObject()
                    .put("name", "Valid")
                    .put("query", "ok")
                    .put("filter", "nonsense")
                    .put("sort", "nonsense"),
            )
            put(JSONObject().put("name", "Second"))
        }.toString()

        val decoded = ReportPresetCodec.decode(json)

        assertEquals(listOf("Valid", "Second"), decoded.map { it.name })
        assertEquals(ReportFilter.ALL, decoded[0].filter)
        assertEquals(ReportSort.NEWEST, decoded[0].sort)
        assertTrue(decoded[1].query.isEmpty())
    }

    @Test
    fun presetCodecEncodesAnEmptyListAsAnEmptyArray() {
        assertEquals("[]", ReportPresetCodec.encode(emptyList()))
        assertEquals(emptyList<ReportPreset>(), ReportPresetCodec.decode("[]"))
        assertEquals(emptyList<ReportPreset>(), ReportPresetCodec.decode(" [ ] "))
    }
}
