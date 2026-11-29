package com.privatefix.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * A battery silhouette. `material-icons-core` (the only icon artifact on the
 * classpath) has no battery glyph, so the primary navigation carries a small
 * hand-authored vector instead of the previously misleading "refresh" icon.
 */
private val BatteryIcon: ImageVector = ImageVector.Builder(
    name = "PrivateFix.Battery",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(15.67f, 4f)
        lineTo(14f, 4f)
        lineTo(14f, 2f)
        lineTo(10f, 2f)
        lineTo(10f, 4f)
        lineTo(8.33f, 4f)
        curveTo(7.6f, 4f, 7f, 4.6f, 7f, 5.33f)
        lineTo(7f, 20.66f)
        curveTo(7f, 21.4f, 7.6f, 22f, 8.33f, 22f)
        lineTo(15.66f, 22f)
        curveTo(16.4f, 22f, 17f, 21.4f, 17f, 20.67f)
        lineTo(17f, 5.33f)
        curveTo(17f, 4.6f, 16.4f, 4f, 15.67f, 4f)
        close()
    }
}.build()

/** A stacked-drive/space glyph for the Storage primary destination. */
private val StorageIcon: ImageVector = ImageVector.Builder(
    name = "PrivateFix.Storage",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(2f, 20f)
        lineTo(22f, 20f)
        lineTo(22f, 16f)
        lineTo(2f, 16f)
        close()
        moveTo(4f, 17f)
        lineTo(6f, 17f)
        lineTo(6f, 19f)
        lineTo(4f, 19f)
        close()
        moveTo(2f, 4f)
        lineTo(2f, 8f)
        lineTo(22f, 8f)
        lineTo(22f, 4f)
        close()
        moveTo(6f, 7f)
        lineTo(4f, 7f)
        lineTo(4f, 5f)
        lineTo(6f, 5f)
        close()
        moveTo(2f, 14f)
        lineTo(22f, 14f)
        lineTo(22f, 10f)
        lineTo(2f, 10f)
        close()
        moveTo(4f, 11f)
        lineTo(6f, 11f)
        lineTo(6f, 13f)
        lineTo(4f, 13f)
        close()
    }
}.build()

/**
 * Top-level destinations are Home, Storage, Battery and More. Diagnostics,
 * reports, system health and the device tools live in the More hub, so Home
 * keeps one obvious cleanup task. Every route stays addressable, including
 * deep links and shortcuts; only the navigation chrome changes.
 */
enum class Destination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val isPrimary: Boolean = false,
) {
    Overview("overview", "Home", Icons.Filled.Home, isPrimary = true),
    Diagnostics("health", "Diagnostics", Icons.Filled.Search),
    BatteryLab("battery_lab", "Battery", BatteryIcon, isPrimary = true),
    StorageCare("storage_care", "Storage", StorageIcon, isPrimary = true),
    SystemHealth("system_health", "System Health", Icons.Filled.CheckCircle),
    More("more", "More", Icons.Filled.Menu, isPrimary = true),
    DeviceMonitor("device_monitor", "Device Monitor", Icons.Filled.Phone),
    Applications("applications", "Applications", Icons.Filled.AccountBox),
    Network("network", "Network", Icons.Filled.Share),
    Security("security", "Security", Icons.Filled.Lock),
    PrivacyWatch("privacy_watch", "Privacy Watch", Icons.Filled.Info),
    Sensors("sensors", "Sensors", Icons.Filled.Face),
    MediaProvider("media", "MediaProvider", Icons.Filled.PlayArrow),
    Reports("reports", "Reports", Icons.Filled.Email),
    LegacyHistory("legacy_history", "Legacy History", Icons.AutoMirrored.Filled.List),
    Timeline("timeline", "Activity Timeline", Icons.Filled.DateRange),
    RepairCenter("repair_center", "Repair Center", Icons.Filled.Build),
    Settings("settings", "Settings", Icons.Filled.Settings),
    Permissions("permissions", "Permissions", Icons.Filled.Person),
    ReportDetail("report/{reportId}", "Report", Icons.Filled.Create),
    ;

    companion object {
        /**
         * Destinations shown in the compact bottom bar and the adaptive rail, in
         * reading order. Cleanup (Storage) comes before Battery; More carries the
         * diagnostics and reports that used to sit in the main bar.
         */
        val primary: List<Destination> = listOf(Overview, StorageCare, BatteryLab, More)

        fun fromRoute(route: String?): Destination? = entries.firstOrNull { destination ->
            destination.route == route ||
                (
                    destination == ReportDetail &&
                        route?.startsWith("report/") == true &&
                        route.removePrefix("report/").isNotBlank()
                    )
        }
    }
}
