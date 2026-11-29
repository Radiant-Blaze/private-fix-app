package com.privatefix.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 85: every destination keeps its existing route, and the four primary
 * destinations carry distinct, meaningful icons. Home is the visible label for
 * the overview route; the route itself is unchanged. Home, Storage, Battery and
 * More are the main bar; diagnostics and reports moved behind More.
 */
class DestinationIconTest {

    private val expectedRoutesAndLabels: Map<String, String> = mapOf(
        "overview" to "Home",
        "battery_lab" to "Battery",
        "health" to "Diagnostics",
        "system_health" to "System Health",
        "storage_care" to "Storage",
        "more" to "More",
        "device_monitor" to "Device Monitor",
        "applications" to "Applications",
        "network" to "Network",
        "security" to "Security",
        "privacy_watch" to "Privacy Watch",
        "sensors" to "Sensors",
        "media" to "MediaProvider",
        "reports" to "Reports",
        "legacy_history" to "Legacy History",
        "timeline" to "Activity Timeline",
        "repair_center" to "Repair Center",
        "settings" to "Settings",
        "permissions" to "Permissions",
        "report/{reportId}" to "Report",
    )

    @Test
    fun routesAndLabelsAreUnchanged() {
        val actual = Destination.entries.associate { it.route to it.label }
        assertEquals(expectedRoutesAndLabels, actual)
        assertEquals(expectedRoutesAndLabels.size, Destination.entries.size)
    }

    @Test
    fun everyDestinationHasItsOwnIcon() {
        val names = Destination.entries.map { it.icon.name }
        names.forEach { name ->
            assertTrue("destination icon has no name", !name.isNullOrBlank())
        }
        val duplicates = names.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue("duplicate destination icons: $duplicates", duplicates.isEmpty())
        assertEquals(Destination.entries.size, names.distinct().size)
    }

    @Test
    fun iconInstancesAreDistinct() {
        val icons = Destination.entries.map { it.icon }
        assertEquals(icons.size, icons.distinct().size)
    }

    @Test
    fun routeLookupStillResolvesEveryDestination() {
        Destination.entries.forEach { destination ->
            assertEquals(destination, Destination.fromRoute(destination.route))
        }
        assertEquals(Destination.ReportDetail, Destination.fromRoute("report/42"))
    }

    @Test
    fun primaryNavigationLeadsWithCleanup() {
        assertEquals(
            listOf(
                Destination.Overview,
                Destination.StorageCare,
                Destination.BatteryLab,
                Destination.More,
            ),
            Destination.primary,
        )
        assertEquals(
            "the primary list and isPrimary flags must agree",
            Destination.primary.toSet(),
            Destination.entries.filter { it.isPrimary }.toSet(),
        )
    }

    @Test
    fun diagnosticsAndReportsStayReachableOutsidePrimaryNavigation() {
        listOf(
            Destination.Diagnostics,
            Destination.SystemHealth,
            Destination.Reports,
            Destination.LegacyHistory,
        ).forEach { destination ->
            assertFalse(
                "${destination.label} must stay off the main bar",
                destination.isPrimary,
            )
            assertEquals(destination, Destination.fromRoute(destination.route))
        }
    }
}
