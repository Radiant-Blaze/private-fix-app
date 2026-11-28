package com.privatefix.app.domain

import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportExporterTest {

    private val timestamp = 1_700_000_000_000L

    private fun checksJson(
        evidence: String = "Battery 12% at 39 C",
        name: String = "Battery health",
        status: String = "CRITICAL",
        overall: String = "CRITICAL",
    ): String = JSONObject().apply {
        put("overallStatus", overall)
        put(
            "checks",
            JSONArray().apply {
                put(
                    JSONObject().apply {
                        put("category", "BATTERY")
                        put("name", name)
                        put("status", status)
                        put("severity", "HIGH")
                        put("evidence", evidence)
                        put("expected", "Above 40%")
                        put("explanation", "Explanation text")
                        put("recommendation", "Charge the device")
                        put("availability", "PUBLIC_API")
                    },
                )
            },
        )
        put("evidenceLimits", JSONArray().put("Limited by <public> API"))
    }.toString()

    private fun report(
        title: String = "Audit <demo> & details",
        json: String = checksJson(),
        text: String = "raw report text",
    ) = DiagnosticReportEntity(
        id = 42,
        createdAtMillis = timestamp,
        title = title,
        overallStatus = "CRITICAL",
        reportJson = json,
        reportText = text,
    )

    private val defaultEntries = listOf(
        ReportDiffEntry(
            category = CheckCategory.BATTERY,
            name = "Battery temperature",
            previousStatus = CheckStatus.HEALTHY,
            currentStatus = CheckStatus.CRITICAL,
            added = false,
            removed = false,
            worsened = true,
            improved = false,
            newFinding = false,
            resolved = false,
        ),
        ReportDiffEntry(
            category = CheckCategory.NETWORK,
            name = "New network check",
            previousStatus = null,
            currentStatus = CheckStatus.WARNING,
            added = true,
            removed = false,
            worsened = false,
            improved = false,
            newFinding = true,
            resolved = false,
        ),
    )

    private fun diff(
        previousTitle: String = "Older audit",
        currentTitle: String = "Newer audit",
        entries: List<ReportDiffEntry> = defaultEntries,
        summary: AuditDiff = AuditDiff(
            newFindings = 1,
            resolvedFindings = 0,
            worsened = 1,
            improved = 0,
            addedChecks = 1,
            removedChecks = 0,
        ),
        unchangedChecks: Int = 3,
    ) = ReportDiffReport(
        previousTitle = previousTitle,
        previousCreatedAtMillis = timestamp,
        currentTitle = currentTitle,
        currentCreatedAtMillis = timestamp + 60_000,
        summary = summary,
        entries = entries,
        unchangedChecks = unchangedChecks,
    )

    // ---- ReportExporter.html ---------------------------------------------

    @Test
    fun htmlIsSelfContainedWithNoExternalResources() {
        val html = ReportExporter.html(report(), ReportTemplate.FULL)

        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("<meta charset=\"utf-8\">"))
        assertTrue(html.contains("<style>"))
        assertTrue(html.contains("@media print"))
        assertTrue(html.trimEnd().endsWith("</html>"))

        listOf("<script", "<link", "href=", "src=", "http://", "https://", "url(").forEach {
            assertFalse("HTML must not reference an external resource: $it", html.contains(it, ignoreCase = true))
        }
    }

    @Test
    fun htmlEscapesReportAndCheckControlledText() {
        val title = """<script>alert("x")</script> & 'quote'"""
        val name = "Name <b>bold</b>"
        val evidence = """a & b < c > d "q" 'r' <img src=x onerror="boom">"""

        val html = ReportExporter.html(
            report(title = title, json = checksJson(name = name, evidence = evidence)),
            ReportTemplate.FULL,
        )

        assertFalse(html.contains("<script"))
        assertFalse(html.contains("<b>bold"))
        assertFalse(html.contains("<img"))
        assertTrue(
            html.contains(
                "&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt; &amp; &#39;quote&#39;",
            ),
        )
        assertTrue(html.contains("Name &lt;b&gt;bold&lt;/b&gt;"))
        assertTrue(
            html.contains(
                "a &amp; b &lt; c &gt; d &quot;q&quot; &#39;r&#39; " +
                    "&lt;img src=x onerror=&quot;boom&quot;&gt;",
            ),
        )
    }

    @Test
    fun htmlRedactsDeviceIdentifiersUnlessOptedOut() {
        val identifiers =
            "mac=AA:BB:CC:DD:EE:FF ip=192.168.1.20 ssid=HomeWiFi " +
                "serial=R58N123ABC imei=123456789012345"
        val source = report(
            title = "Device AA:BB:CC:DD:EE:FF",
            json = checksJson(evidence = identifiers),
        )

        val redacted = ReportExporter.html(source, ReportTemplate.FULL, redact = true)
        listOf(
            "AA:BB:CC:DD:EE:FF",
            "192.168.1.20",
            "HomeWiFi",
            "R58N123ABC",
            "123456789012345",
        ).forEach {
            assertFalse("Identifier leaked into redacted HTML: $it", redacted.contains(it))
        }
        assertTrue(redacted.contains("[redacted-mac]"))
        assertTrue(redacted.contains("[redacted-ip]"))
        assertTrue(redacted.contains("[redacted-ssid]"))
        assertTrue(redacted.contains("[redacted-serial]"))
        assertTrue(redacted.contains("[redacted-imei]"))
        assertTrue(redacted.contains("Device and network identifiers were redacted before this file was written"))

        val raw = ReportExporter.html(source, ReportTemplate.FULL, redact = false)
        listOf(
            "AA:BB:CC:DD:EE:FF",
            "192.168.1.20",
            "HomeWiFi",
            "R58N123ABC",
            "123456789012345",
        ).forEach {
            assertTrue("Opt-out export dropped $it", raw.contains(it))
        }
        assertTrue(raw.contains("Exported without identifier redaction"))
        assertFalse(raw.contains("Identifiers were redacted"))
    }

    @Test
    fun htmlHonoursTemplateDepthAndShowsStatusCounts() {
        val source = report()

        val summary = ReportExporter.html(source, ReportTemplate.SUMMARY)
        assertTrue(summary.contains("<li><span>Checks</span><strong>1</strong></li>"))
        assertTrue(summary.contains("<li><span>Critical</span><strong>1</strong></li>"))
        assertTrue(summary.contains("Findings requiring attention"))
        assertTrue(summary.contains("Critical findings require review"))
        assertFalse(summary.contains("Checks by category"))
        assertFalse(summary.contains("Evidence limits"))
        assertFalse(summary.contains("Stored raw report data"))

        val full = ReportExporter.html(source, ReportTemplate.FULL)
        assertTrue(full.contains("Checks by category"))
        assertFalse(full.contains("Evidence limits"))
        assertFalse(full.contains("Stored raw report data"))

        val technical = ReportExporter.html(source, ReportTemplate.TECHNICAL)
        assertTrue(technical.contains("Checks by category"))
        assertTrue(technical.contains("Evidence limits"))
        assertTrue(technical.contains("Limited by &lt;public&gt; API"))
        assertTrue(technical.contains("Stored raw report data"))
        assertTrue(technical.contains("&quot;overallStatus&quot;"))
    }

    @Test
    fun htmlFallsBackToEscapedRawDataWhenJsonIsUnstructured() {
        val html = ReportExporter.html(
            report(title = "Corrupt export", json = "stored <raw> & data", text = "unused text"),
            ReportTemplate.FULL,
        )

        assertTrue(html.contains("This saved report could not be structured"))
        assertTrue(html.contains("<pre>stored &lt;raw&gt; &amp; data</pre>"))
        assertFalse(html.contains("Checks by category"))
        assertFalse(html.contains("unused text"))
    }

    // ---- ReportExporter.diffText / diffHtml -------------------------------

    @Test
    fun diffTextListsSummaryAndChangedChecksAsPlainText() {
        val text = ReportExporter.diffText(diff())

        assertTrue(text.startsWith("PHONE MONITOR — AUDIT COMPARISON"))
        assertTrue(text.contains("From: Older audit ("))
        assertTrue(text.contains("To:   Newer audit ("))
        assertTrue(
            text.contains(
                "New findings: 1 · resolved: 0 · worsened: 1 · improved: 0 · " +
                    "added checks: 1 · removed checks: 0",
            ),
        )
        assertTrue(text.contains("Unchanged checks: 3"))
        assertTrue(text.contains("[Worsened] Battery · Battery temperature"))
        assertTrue(text.contains("  HEALTHY → CRITICAL"))
        assertTrue(text.contains("[New check · finding] Network · New network check"))
        assertTrue(text.contains("  not present → WARNING"))
        assertTrue(text.contains("Checks are matched by category and name, not by list position."))
        assertFalse("diffText must stay plain text", text.contains("<"))
    }

    @Test
    fun diffTextHandlesAnUnchangedComparison() {
        val text = ReportExporter.diffText(
            diff(
                entries = emptyList(),
                summary = AuditDiff(0, 0, 0, 0, 0, 0),
                unchangedChecks = 4,
            ),
        )

        assertTrue(text.contains("Unchanged checks: 4"))
        assertTrue(text.contains("No status changes in the checks shared by both audits."))
        assertFalse(text.contains("[Worsened]"))
    }

    @Test
    fun diffTextRedactsIdentifiersWhenRequested() {
        val source = diff(
            previousTitle = "Old device AA:BB:CC:DD:EE:FF",
            currentTitle = "New device AA:BB:CC:DD:EE:FF",
            entries = listOf(
                defaultEntries.first().copy(name = "Adapter AA:BB:CC:DD:EE:FF"),
            ),
        )

        val redacted = ReportExporter.diffText(source, redact = true)
        assertFalse(redacted.contains("AA:BB:CC:DD:EE:FF"))
        assertTrue(redacted.contains("[redacted-mac]"))

        val raw = ReportExporter.diffText(source, redact = false)
        assertTrue(raw.contains("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun diffHtmlEscapesAndRedactsWhileStayingSelfContained() {
        val source = diff(
            currentTitle = "<current> & \"quoted\"",
            entries = listOf(
                defaultEntries.first().copy(name = """<node> AA:BB:CC:DD:EE:FF"""),
            ),
        )

        val html = ReportExporter.diffHtml(source)

        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.trimEnd().endsWith("</html>"))
        assertFalse(html.contains("<current>"))
        assertFalse(html.contains("<node>"))
        assertFalse(html.contains("AA:BB:CC:DD:EE:FF"))
        assertTrue(html.contains("&lt;current&gt; &amp; &quot;quoted&quot;"))
        assertTrue(html.contains("&lt;node&gt; [redacted-mac]"))
        listOf("<script", "<link", "href=", "src=", "http://", "https://").forEach {
            assertFalse("Diff HTML must not reference an external resource: $it", html.contains(it, ignoreCase = true))
        }
    }

    @Test
    fun diffHtmlRendersChangedEntryClassesAndCounts() {
        val html = ReportExporter.diffHtml(diff())

        assertTrue(html.contains("<article class=\"check critical\">"))
        assertTrue(html.contains("<article class=\"check warning\">"))
        assertTrue(html.contains("<li><span>New findings</span><strong>1</strong></li>"))
        assertTrue(html.contains("<li><span>Worsened</span><strong>1</strong></li>"))
        assertTrue(html.contains("HEALTHY → CRITICAL"))
        assertEquals(2, Regex("""<article class="check [^"]+">""").findAll(html).count())
    }
}
