package com.privatefix.app.domain.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBaselineCodecTest {

    private fun app(packageName: String, index: Int = 0) = AppMetadata(
        packageName = packageName,
        label = "App $index",
        versionName = "1.$index",
        installer = "com.android.vending",
        signingSha256 = "aa:bb:$index",
        sensitivePermissions = listOf("android.permission.CAMERA", "android.permission.CAMERA"),
        specialAccess = AppSpecialAccess(
            accessibility = false,
            notificationListener = null,
            overlay = true,
            deviceAdmin = false,
        ),
        isSystem = index % 2 == 0,
    )

    @Test
    fun roundTripPreservesMetadataAndNulls() {
        val baseline = AppBaseline(
            capturedAtMillis = 1234L,
            apps = listOf(app("com.example.b", 1), app("com.example.a", 0)),
        )

        val decoded = AppBaselineCodec.decode(AppBaselineCodec.encode(baseline))

        assertEquals(1234L, decoded?.capturedAtMillis)
        assertEquals(listOf("com.example.a", "com.example.b"), decoded?.apps?.map { it.packageName })
        val first = decoded?.apps?.first()
        assertEquals("1.0", first?.versionName)
        assertEquals(listOf("android.permission.CAMERA"), first?.sensitivePermissions)
        assertNull(first?.specialAccess?.notificationListener)
        assertEquals(true, first?.specialAccess?.overlay)
        assertTrue(first?.isSystem == true)
    }

    @Test
    fun malformedJsonDecodesToNull() {
        assertNull(AppBaselineCodec.decode("not json"))
        assertNull(AppBaselineCodec.decode(""))
        assertNull(AppBaselineCodec.decode(null))
    }

    @Test
    fun oversizedPayloadDecodesToNull() {
        val oversized = "x".repeat(AppBaselineCodec.MAX_JSON_CHARS + 1)
        assertNull(AppBaselineCodec.decode(oversized))
    }

    @Test
    fun boundCapsAppsAndFlagsTruncation() {
        val apps = (0 until AppBaselineCodec.MAX_APPS + 25).map { index ->
            app("com.example.$index", index)
        }

        val bounded = AppBaselineCodec.bound(100L, apps)

        assertEquals(AppBaselineCodec.MAX_APPS, bounded.apps.size)
        assertTrue(bounded.truncated)
        val encoded = AppBaselineCodec.encode(bounded)
        val decoded = AppBaselineCodec.decode(encoded)
        assertEquals(AppBaselineCodec.MAX_APPS, decoded?.apps?.size)
        assertTrue(decoded?.truncated == true)
    }

    @Test
    fun blankPackagesAreDropped() {
        val baseline = AppBaselineCodec.bound(
            capturedAtMillis = 1L,
            apps = listOf(app(""), app("com.example.ok")),
        )

        assertEquals(listOf("com.example.ok"), baseline.apps.map { it.packageName })
        assertFalse(baseline.truncated)
    }
}
