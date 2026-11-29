package com.privatefix.app.domain.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppChangeDetectorTest {

    private fun app(
        packageName: String = "com.example.app",
        label: String = "Example",
        version: String? = "1.0",
        installer: String? = "com.android.vending",
        signer: String? = "aa:bb:cc",
        permissions: List<String> = listOf("android.permission.CAMERA"),
        access: AppSpecialAccess = AppSpecialAccess(
            accessibility = false,
            notificationListener = false,
            overlay = false,
            deviceAdmin = false,
        ),
    ) = AppMetadata(
        packageName = packageName,
        label = label,
        versionName = version,
        installer = installer,
        signingSha256 = signer,
        sensitivePermissions = permissions,
        specialAccess = access,
    )

    private fun baseline(metadata: AppMetadata) = AppBaseline(
        capturedAtMillis = 1000L,
        apps = listOf(metadata),
    )

    @Test
    fun signerChangeIsReviewSignalNotMalwareVerdict() {
        val report = AppChangeDetector.detect(
            current = listOf(app(signer = "dd:ee:ff")),
            baseline = baseline(app(signer = "aa:bb:cc")),
            evaluatedAtMillis = 2000L,
        )

        val change = report.changes.single()
        assertEquals(AppChangeKind.CHANGED, change.kind)
        assertEquals(listOf(AppChangeField.SIGNER), change.changes.map { it.field })
        assertTrue(change.isHighPriority)
        assertTrue(change.summary.contains("Signing certificate changed"))
        assertFalse(change.summary.contains("malware", ignoreCase = true))
    }

    @Test
    fun installerChangeIsReported() {
        val report = AppChangeDetector.detect(
            current = listOf(app(installer = "com.example.store")),
            baseline = baseline(app(installer = "com.android.vending")),
        )

        val change = report.changes.single()
        assertEquals(AppChangeField.INSTALLER, change.changes.single().field)
        assertTrue(change.isHighPriority)
        assertTrue(change.summary.contains("Installer changed"))
    }

    @Test
    fun permissionAdditionsAndRemovalsAreSeparateFields() {
        val report = AppChangeDetector.detect(
            current = listOf(
                app(
                    permissions = listOf(
                        "android.permission.RECORD_AUDIO",
                        "android.permission.CAMERA",
                    ),
                ),
            ),
            baseline = baseline(
                app(
                    permissions = listOf(
                        "android.permission.CAMERA",
                        "android.permission.READ_SMS",
                    ),
                ),
            ),
        )

        val fields = report.changes.single().changes.map { it.field }.toSet()
        assertEquals(
            setOf(AppChangeField.PERMISSIONS_ADDED, AppChangeField.PERMISSIONS_REMOVED),
            fields,
        )
        assertTrue(report.changes.single().isHighPriority)
    }

    @Test
    fun symmetricMissingMetadataProducesNoChange() {
        val report = AppChangeDetector.detect(
            current = listOf(
                app(
                    version = null,
                    installer = null,
                    signer = null,
                    access = AppSpecialAccess(
                        accessibility = null,
                        notificationListener = null,
                        overlay = null,
                        deviceAdmin = null,
                    ),
                ),
            ),
            baseline = baseline(
                app(
                    version = null,
                    installer = null,
                    signer = null,
                    access = AppSpecialAccess(
                        accessibility = null,
                        notificationListener = null,
                        overlay = null,
                        deviceAdmin = null,
                    ),
                ),
            ),
        )

        assertTrue(report.changes.isEmpty())
        assertFalse(report.requiresReview)
    }

    @Test
    fun missingMetadataIsNotAConfirmedChange() {
        val report = AppChangeDetector.detect(
            current = listOf(app(version = "2.0", installer = "com.example.store", signer = "dd:ee")),
            baseline = baseline(app(version = null, installer = null, signer = null)),
        )

        val change = report.changes.single()
        assertTrue(change.changes.isEmpty())
        assertEquals(AppChangeKind.CHANGED, change.kind)
        assertEquals(
            setOf(AppChangeField.VERSION, AppChangeField.INSTALLER, AppChangeField.SIGNER),
            change.unverifiedFields.toSet(),
        )
        assertFalse(change.isHighPriority)
        assertTrue(change.unverifiedNote?.contains("Not verified") == true)
    }

    @Test
    fun missingSpecialAccessIsUnverified() {
        val report = AppChangeDetector.detect(
            current = listOf(
                app(
                    access = AppSpecialAccess(
                        accessibility = true,
                        notificationListener = null,
                        overlay = false,
                        deviceAdmin = false,
                    ),
                ),
            ),
            baseline = baseline(
                app(
                    access = AppSpecialAccess(
                        accessibility = false,
                        notificationListener = false,
                        overlay = false,
                        deviceAdmin = false,
                    ),
                ),
            ),
        )

        val change = report.changes.single()
        assertEquals(
            listOf(AppChangeField.SPECIAL_ACCESS_GRANTED),
            change.changes.map { it.field },
        )
        assertEquals(
            listOf(AppChangeField.SPECIAL_ACCESS_UNVERIFIED),
            change.unverifiedFields,
        )
    }

    @Test
    fun identicalMetadataProducesNoChanges() {
        val report = AppChangeDetector.detect(
            current = listOf(app()),
            baseline = baseline(app()),
        )

        assertTrue(report.changes.isEmpty())
        assertFalse(report.requiresReview)
        assertTrue(report.summary.startsWith("No app metadata changed"))
    }

    @Test
    fun addedAndRemovedAppsAreReported() {
        val report = AppChangeDetector.detect(
            current = listOf(app(packageName = "com.example.new", label = "New")),
            baseline = AppBaseline(
                capturedAtMillis = 1L,
                apps = listOf(app(packageName = "com.example.old", label = "Old")),
            ),
        )

        assertEquals(
            setOf(AppChangeKind.ADDED, AppChangeKind.REMOVED),
            report.changes.map { it.kind }.toSet(),
        )
        assertEquals(1, report.added.size)
        assertEquals(1, report.removed.size)
    }

    @Test
    fun removalsAreSuppressedWhenInventoryWasIncomplete() {
        val report = AppChangeDetector.detect(
            current = emptyList(),
            baseline = AppBaseline(capturedAtMillis = 1L, apps = listOf(app())),
            inventoryComplete = false,
        )

        assertTrue(report.changes.isEmpty())
        assertFalse(report.inventoryComplete)
        assertTrue(report.summary.contains("removals were not reported"))
    }

    @Test
    fun noBaselineMeansNothingToCompare() {
        val report = AppChangeDetector.detect(
            current = listOf(app()),
            baseline = null,
        )

        assertFalse(report.baselineAvailable)
        assertTrue(report.changes.isEmpty())
        assertNull(report.baselineCapturedAtMillis)
        assertTrue(report.summary.contains("No baseline"))
    }

    @Test
    fun truncatedBaselineDoesNotClaimAdditions() {
        val report = AppChangeDetector.detect(
            current = listOf(
                app(packageName = "com.example.listed"),
                app(packageName = "com.example.extra"),
            ),
            baseline = AppBaseline(
                capturedAtMillis = 1L,
                apps = listOf(app(packageName = "com.example.listed")),
                truncated = true,
            ),
        )

        assertTrue(report.changes.isEmpty())
        assertTrue(report.baselineTruncated)
    }
}
