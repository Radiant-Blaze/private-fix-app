package com.privatefix.app.data.backup

import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.ArchivedMaintenanceActionEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyCsvTest {

    @Test
    fun archivedRecordsRoundTrip() {
        val report = ArchivedDiagnosticReportEntity(
            archiveId = 9,
            originalId = 4,
            createdAtMillis = 1_700_010_000_000L,
            title = "Archived, \"old\"",
            overallStatus = "WARNING",
            reportJson = "{\"checks\":[\"a,b\"]}",
            reportText = "first line\nsecond line",
            archivedAtMillis = 1_800_000_000_000L,
        )
        val action = ArchivedMaintenanceActionEntity(
            archiveId = 2,
            originalId = 8,
            performedAtMillis = 1_700_020_000_000L,
            actionId = "storage.scan",
            title = "Old scan",
            detail = "detail, with comma",
            result = "completed",
            archivedAtMillis = 1_800_000_000_000L,
        )

        val original = BackupBundle(
            samples = emptyList(),
            sessions = emptyList(),
            capacities = emptyList(),
            archivedReports = listOf(report),
            archivedMaintenanceActions = listOf(action),
        )
        val (decoded, skipped) = CsvBackup.decode(CsvBackup.encode(original))

        assertEquals(0, skipped)
        assertEquals(4, decoded.archivedReports.single().originalId)
        assertEquals(0, decoded.archivedReports.single().archiveId)
        assertEquals(report.reportText, decoded.archivedReports.single().reportText)
        assertEquals(action.copy(archiveId = 0), decoded.archivedMaintenanceActions.single())
        assertEquals(2, decoded.rowCount)
    }

    @Test
    fun rawMultilineQuotedFieldIsReadWithoutBreakingTheRow() {
        val report = DiagnosticReportEntity(
            createdAtMillis = 1_700_010_000_000L,
            title = "Audit",
            overallStatus = "HEALTHY",
            reportJson = "{}",
            reportText = "line1\nline2",
        )
        val encoded = CsvBackup.encode(
            BackupBundle(emptyList(), emptyList(), emptyList(), reports = listOf(report)),
        )
        // Simulate a hand-edited/older writer that leaves a literal newline inside quotes.
        val raw = encoded.replace("line1\\\\nline2", "line1\nline2")

        val (decoded, skipped) = CsvBackup.decode(raw)

        assertEquals(0, skipped)
        assertEquals("line1\nline2", decoded.reports.single().reportText)
    }

    @Test
    fun largeCsvIsParsedWithSameResults() {
        val samples = (0 until 10_000).map { index ->
            BatterySampleEntity(
                timestampMillis = 1_700_000_000_000L + index,
                percentage = index % 100,
                currentMicroAmps = null,
                voltageMillivolts = null,
                temperatureCelsius = null,
                powerWatts = null,
            )
        }
        val text = CsvBackup.encode(BackupBundle(samples, emptyList(), emptyList()))

        val (decoded, skipped) = CsvBackup.decode(text)

        assertEquals(0, skipped)
        assertEquals(10_000, decoded.samples.size)
        assertEquals(samples.first(), decoded.samples.first())
        assertEquals(samples.last(), decoded.samples.last())
    }

    @Test
    fun oldBackupWithoutArchivedColumnsStillParses() {
        val oldHeader = CsvBackup.HEADER.substringBefore(",original_id")
        val values = MutableList(35) { "" }
        values[0] = "1"
        values[1] = "report"
        values[2] = "1700010000000"
        values[3] = "0"
        values[27] = "Old report"
        values[28] = "WARNING"
        values[29] = "{}"
        values[30] = "text"
        val text = oldHeader + "\n" + values.joinToString(",") + "\n"

        val (decoded, skipped) = CsvBackup.decode(text)

        assertEquals(0, skipped)
        assertEquals("Old report", decoded.reports.single().title)
        assertTrue(decoded.archivedReports.isEmpty())
    }
}
