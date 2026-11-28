package com.privatefix.app.data.backup

import com.privatefix.app.data.local.BatterySampleEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupPreviewTest {

    @Test
    fun inspectCountsTypesWithoutApplyingAnything() {
        val text = CsvBackup.encode(
            BackupBundle(
                samples = listOf(
                    BatterySampleEntity(1_700_000_000_000L, 50, null, 4_000, null, null, null),
                ),
                sessions = emptyList(),
                capacities = emptyList(),
                settings = mapOf("theme_mode" to "DARK"),
            ),
        )

        val preview = CsvBackup.inspect(java.io.StringReader(text))

        assertEquals(1, preview.samples)
        assertEquals(1, preview.settings)
        assertEquals(0, preview.reports)
        assertEquals(0, preview.malformed)
    }
}
