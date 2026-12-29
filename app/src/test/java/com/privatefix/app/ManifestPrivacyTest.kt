package com.privatefix.app

import org.junit.Assert.assertTrue
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ManifestPrivacyTest {

    private val manifest: String by lazy {
        File("src/main/AndroidManifest.xml").readText()
    }

    @Test
    fun declaredPermissionsAreOnlyTheExpectedLeastPrivilegeSet() {
        val declared = Regex(
            """<uses-permission[\s\S]*?android:name="([^"]+)"""",
        ).findAll(manifest).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf(
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.MANAGE_EXTERNAL_STORAGE",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
                "android.permission.POST_PROMOTED_NOTIFICATIONS",
                "android.permission.PACKAGE_USAGE_STATS",
            ),
            declared,
        )
    }

    @Test
    fun manifestDoesNotRequestInternetOrForbiddenAdministrativePermissions() {
        val forbidden = listOf(
            "android.permission.INTERNET",
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.permission.BIND_DEVICE_ADMIN",
            "android.permission.BIND_VPN_SERVICE",
        )
        forbidden.forEach { permission ->
            assertFalse("Forbidden permission in manifest: $permission", permission in manifest)
        }
    }


    @Test
    fun exportedComponentsAreLimitedToLauncherWidgetsQuickSettingsTileAndBootReceiver() {
        val exportedTags = Regex("""<(activity|service|receiver)\b[^>]*>""").findAll(manifest)
        val exportedNames = exportedTags
            .filter { "android:exported=\"true\"" in it.value }
            .mapNotNull { Regex("""android:name="([^"]+)"""").find(it.value)?.groupValues?.get(1) }
            .toSet()
        assertEquals(
            setOf(
                ".MainActivity",
                ".core.widgets.BatteryWidgetProvider",
                ".core.widgets.StorageWidgetProvider",
                ".core.widgets.BatteryTileService",
                ".core.widgets.StorageTileService",
                ".core.notifications.MonitorBootReceiver",
            ),
            exportedNames,
        )
        assertTrue(manifest.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(manifest.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:fullBackupContent=\"false\""))
        assertTrue(manifest.contains("android:permission=\"android.permission.BIND_QUICK_SETTINGS_TILE\""))
        assertTrue(manifest.contains(".core.widgets.StorageTileService"))
    }
}

