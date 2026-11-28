package com.privatefix.app.domain

import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragePresetsTest {

    private fun file(
        name: String,
        path: String,
        reasons: List<CandidateReason> = emptyList(),
    ) = StorageCandidate(
        uriString = path,
        name = name,
        relativePath = path,
        sizeBytes = 1,
        modifiedMillis = 1,
        reasons = reasons,
    )

    private val candidates = listOf(
        file("a.tmp", "Download/a.tmp", listOf(CandidateReason.TEMP_FILE)),
        file("huge.bin", "Movies/huge.bin", listOf(CandidateReason.LARGE_FILE)),
        file("Screenshot_1.png", "Pictures/Screenshots/Screenshot_1.png"),
        file("app.apk", "Download/app.apk"),
    )

    @Test
    fun presetsSelectOnlyTheirCategory() {
        assertEquals(
            setOf("Download/a.tmp"),
            StoragePresets.select(candidates, StoragePreset.TEMP_AND_PARTIAL),
        )
        assertEquals(
            setOf("Download/a.tmp", "Download/app.apk"),
            StoragePresets.select(candidates, StoragePreset.DOWNLOADS),
        )
        assertTrue(StoragePresets.select(candidates, StoragePreset.APKS).contains("Download/app.apk"))
        assertTrue(
            StoragePresets.select(candidates, StoragePreset.SCREENSHOTS)
                .contains("Pictures/Screenshots/Screenshot_1.png"),
        )
    }

    @Test
    fun presetNeverInventsCandidates() {
        assertTrue(StoragePresets.select(candidates, StoragePreset.OLD).isEmpty())
        assertTrue(StoragePresets.select(candidates, StoragePreset.ZERO_BYTE).isEmpty())
    }

    @Test
    fun partialDownloadLabelsMatchTempAndPartialPreset() {
        val partial = file("movie.part", "Download/movie.part", listOf(CandidateReason.INCOMPLETE_DOWNLOAD))
        assertTrue(StoragePresets.matches(partial, StoragePreset.TEMP_AND_PARTIAL))
        val largeOnly = file("large.bin", "Download/large.bin", listOf(CandidateReason.LARGE_FILE))
        assertFalse(StoragePresets.matches(largeOnly, StoragePreset.TEMP_AND_PARTIAL))
        assertFalse(StoragePresets.matches(partial, StoragePreset.LARGE))
    }

    @Test
    fun reasonBackedPresetsRequireTheExactLabel() {
        assertTrue(
            StoragePresets.matches(
                file("big.bin", "Download/big.bin", listOf(CandidateReason.LARGE_FILE)),
                StoragePreset.LARGE,
            ),
        )
        assertTrue(
            StoragePresets.matches(
                file("zero.dat", "Download/zero.dat", listOf(CandidateReason.ZERO_BYTE)),
                StoragePreset.ZERO_BYTE,
            ),
        )
        assertTrue(
            StoragePresets.matches(
                file("old.log", "Download/old.log", listOf(CandidateReason.OLD_FILE)),
                StoragePreset.OLD,
            ),
        )
        assertTrue(
            StoragePresets.matches(
                file("copy.bin", "Download/copy.bin", listOf(CandidateReason.DUPLICATE_CANDIDATE)),
                StoragePreset.DUPLICATES,
            ),
        )
        assertFalse(
            StoragePresets.matches(
                file("copy.bin", "Download/copy.bin", listOf(CandidateReason.LARGE_FILE)),
                StoragePreset.DUPLICATES,
            ),
        )
    }

    @Test
    fun screenshotsMatchByNameOrFolderIgnoringCase() {
        assertTrue(
            StoragePresets.matches(
                file("screenshot_42.png", "Pictures/screenshot_42.png"),
                StoragePreset.SCREENSHOTS,
            ),
        )
        assertTrue(
            StoragePresets.matches(
                file("IMG_1.png", "Pictures/SCREENSHOTS/IMG_1.png"),
                StoragePreset.SCREENSHOTS,
            ),
        )
        assertFalse(
            StoragePresets.matches(
                file("holiday.png", "Pictures/holiday.png"),
                StoragePreset.SCREENSHOTS,
            ),
        )
    }

    @Test
    fun apkPresetRequiresTheExtensionAtTheEndIgnoringCase() {
        assertTrue(StoragePresets.matches(file("APP.APK", "Download/APP.APK"), StoragePreset.APKS))
        assertFalse(StoragePresets.matches(file("app.apk.part", "Download/app.apk.part"), StoragePreset.APKS))
        assertFalse(StoragePresets.matches(file("app.apks", "Download/app.apks"), StoragePreset.APKS))
    }

    @Test
    fun downloadsPresetMatchesFolderCaseInsensitively() {
        assertTrue(StoragePresets.matches(file("x.bin", "storage/Download/x.bin"), StoragePreset.DOWNLOADS))
        assertTrue(StoragePresets.matches(file("x.bin", "storage/DOWNLOADS/x.bin"), StoragePreset.DOWNLOADS))
        assertFalse(StoragePresets.matches(file("x.bin", "Documents/x.bin"), StoragePreset.DOWNLOADS))
    }

    @Test
    fun selectionIncludesEveryMatchAndDeduplicatesByUri() {
        val selected = StoragePresets.select(
            listOf(
                file("a.apk", "Download/a.apk"),
                file("b.apk", "Download/b.apk"),
                file("c.bin", "Download/c.bin"),
            ),
            StoragePreset.APKS,
        )
        assertEquals(setOf("Download/a.apk", "Download/b.apk"), selected)
    }

    @Test
    fun filterCombinesReasonAndPresetAsAnd() {
        val filter = StorageFilter(
            reason = CandidateReason.LARGE_FILE,
            preset = StoragePreset.DOWNLOADS,
        )
        val downloadLarge = file("big.bin", "Download/big.bin", listOf(CandidateReason.LARGE_FILE))
        val movieLarge = file("big.bin", "Movies/big.bin", listOf(CandidateReason.LARGE_FILE))
        val downloadSmall = file("small.bin", "Download/small.bin", listOf(CandidateReason.TEMP_FILE))

        assertTrue(filter.matches(downloadLarge))
        assertFalse(filter.matches(movieLarge))
        assertFalse(filter.matches(downloadSmall))
        assertEquals(
            setOf("Download/big.bin"),
            filter.select(listOf(downloadLarge, movieLarge, downloadSmall)),
        )
    }

    @Test
    fun emptyFilterMatchesEveryCandidate() {
        val filter = StorageFilter()
        val all = listOf(
            file("a.tmp", "Download/a.tmp", listOf(CandidateReason.TEMP_FILE)),
            file("b.bin", "Documents/b.bin"),
        )
        assertTrue(all.all(filter::matches))
        assertEquals(setOf("Download/a.tmp", "Documents/b.bin"), filter.select(all))
    }
}
