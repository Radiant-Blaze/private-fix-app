package com.privatefix.app.domain

import com.privatefix.app.data.models.BatteryCapacityLevel
import com.privatefix.app.data.models.BatteryInfo
import com.privatefix.app.data.models.BatteryOemProfile
import com.privatefix.app.data.models.BatterySignalAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 125: API/OEM fallback matrix. These tests pin the API-level gates (cycle count
 * from 34, capacity level from 36), manufacturer branches, absence states, and the
 * rule that design capacity is never claimed.
 */
class BatteryCapabilityTest {

    @Test
    fun manufacturerNamesNormaliseIntoExplicitOemFamilies() {
        assertEquals(BatteryOemProfile.AOSP_REFERENCE, batteryOemProfile("Google"))
        assertEquals(BatteryOemProfile.SAMSUNG, batteryOemProfile(" samsung "))
        assertEquals(BatteryOemProfile.XIAOMI, batteryOemProfile("Xiaomi"))
        assertEquals(BatteryOemProfile.XIAOMI, batteryOemProfile("Redmi"))
        assertEquals(BatteryOemProfile.XIAOMI, batteryOemProfile("POCO"))
        assertEquals(BatteryOemProfile.COLOROS, batteryOemProfile("realme"))
        assertEquals(BatteryOemProfile.COLOROS, batteryOemProfile("OPPO"))
        assertEquals(BatteryOemProfile.COLOROS, batteryOemProfile("OnePlus"))
        assertEquals(BatteryOemProfile.OTHER, batteryOemProfile(null))
        assertEquals(BatteryOemProfile.OTHER, batteryOemProfile(""))
        assertEquals(BatteryOemProfile.OTHER, batteryOemProfile("Unknown Vendor"))
    }

    @Test
    fun cycleCountIsApiUnavailableBeforeApi34EvenWhenAnExtraLeaks() {
        val capabilities = batteryCapabilities(
            sdkInt = 33,
            manufacturer = "Google",
            cycleCount = 42,
            capacityLevel = null,
        )
        assertEquals(BatterySignalAvailability.API_UNAVAILABLE, capabilities.cycleCount)
        assertFalse(capabilities.cycleCount.isAvailable)
    }

    @Test
    fun capacityLevelIsApiUnavailableBeforeApi36() {
        val capabilities = batteryCapabilities(
            sdkInt = 35,
            manufacturer = "samsung",
            cycleCount = 42,
            capacityLevel = BatteryCapacityLevel.NORMAL,
        )
        assertEquals(BatterySignalAvailability.API_UNAVAILABLE, capabilities.capacityLevel)
        assertFalse(capabilities.capacityLevel.isAvailable)
    }

    @Test
    fun googleValuesAreReferenceAvailableFromTheirMinimumApi() {
        val capabilities = batteryCapabilities(
            sdkInt = 36,
            manufacturer = "Google",
            cycleCount = 10,
            capacityLevel = BatteryCapacityLevel.NORMAL,
        )
        assertEquals(BatterySignalAvailability.AVAILABLE, capabilities.cycleCount)
        assertEquals(BatterySignalAvailability.AVAILABLE, capabilities.capacityLevel)
    }

    @Test
    fun vendorValuesAreLabelledOemReported() {
        val samsung = batteryCapabilities(
            sdkInt = 36,
            manufacturer = "samsung",
            cycleCount = 10,
            capacityLevel = BatteryCapacityLevel.HIGH,
        )
        assertEquals(BatterySignalAvailability.AVAILABLE_OEM_REPORTED, samsung.cycleCount)
        assertEquals(BatterySignalAvailability.AVAILABLE_OEM_REPORTED, samsung.capacityLevel)
        assertTrue(samsung.cycleCount.isAvailable)

        val realme = batteryCapabilities(
            sdkInt = 36,
            manufacturer = "realme",
            cycleCount = 0,
            capacityLevel = null,
        )
        assertEquals(BatterySignalAvailability.AVAILABLE_OEM_REPORTED, realme.cycleCount)
        assertEquals(BatterySignalAvailability.OEM_UNSUPPORTED, realme.capacityLevel)
    }

    @Test
    fun absentVendorExtrasAreOemUnsupportedNotZero() {
        val capabilities = batteryCapabilities(
            sdkInt = 36,
            manufacturer = "Google",
            cycleCount = null,
            capacityLevel = null,
        )
        assertEquals(BatterySignalAvailability.OEM_UNSUPPORTED, capabilities.cycleCount)
        assertEquals(BatterySignalAvailability.OEM_UNSUPPORTED, capabilities.capacityLevel)
        assertFalse(capabilities.cycleCount.isAvailable)
        assertFalse(capabilities.capacityLevel.isAvailable)
    }

    @Test
    fun designCapacityIsNeverPublicOnAnyApiOrOem() {
        listOf(
            batteryCapabilities(26, "Google", null, null),
            batteryCapabilities(34, "Xiaomi", 10, null),
            batteryCapabilities(36, "samsung", 10, BatteryCapacityLevel.FULL),
            batteryCapabilities(37, "realme", null, null),
        ).forEach { capabilities ->
            assertEquals(BatterySignalAvailability.NOT_PUBLIC, capabilities.designCapacity)
            assertFalse(capabilities.designCapacity.isAvailable)
        }
    }

    @Test
    fun capabilityResultRecordsTheProbedApiAndOem() {
        val capabilities = batteryCapabilities(36, "Redmi", 10, null)
        assertEquals(36, capabilities.sdkInt)
        assertEquals(BatteryOemProfile.XIAOMI, capabilities.oemProfile)
    }

    @Test
    fun cycleCountZeroIsValidAndNegativeSentinelsAreRejected() {
        assertEquals(0, usableCycleCount(0))
        assertEquals(1, usableCycleCount(1))
        assertNull(usableCycleCount(-1))
        assertNull(usableCycleCount(Int.MIN_VALUE))
        assertNull(usableCycleCount(null))
    }

    @Test
    fun capacityLevelRawValuesMatchThePlatformConstants() {
        assertEquals(BatteryCapacityLevel.CRITICAL, capacityLevelFromRaw(1))
        assertEquals(BatteryCapacityLevel.LOW, capacityLevelFromRaw(2))
        assertEquals(BatteryCapacityLevel.NORMAL, capacityLevelFromRaw(3))
        assertEquals(BatteryCapacityLevel.HIGH, capacityLevelFromRaw(4))
        assertEquals(BatteryCapacityLevel.FULL, capacityLevelFromRaw(5))
        // -1 = unsupported, 0 = unknown, anything future = do not guess.
        assertNull(capacityLevelFromRaw(-1))
        assertNull(capacityLevelFromRaw(0))
        assertNull(capacityLevelFromRaw(6))
        assertNull(capacityLevelFromRaw(null))
    }

    @Test
    fun readingGuardsMatchThePlatformMinimumApiLevels() {
        assertFalse(shouldReadCycleCount(33))
        assertTrue(shouldReadCycleCount(34))
        assertTrue(shouldReadCycleCount(37))
        assertFalse(shouldReadCapacityLevel(35))
        assertTrue(shouldReadCapacityLevel(36))
        assertTrue(shouldReadCapacityLevel(37))
    }

    @Test
    fun reportedSignalsOnlyIncludeValuesTheDeviceSupplied() {
        val samsung = BatteryInfo.Unavailable.copy(
            percentage = 50,
            cycleCount = 42,
            capacityLevel = BatteryCapacityLevel.NORMAL,
            capabilities = batteryCapabilities(
                sdkInt = 36,
                manufacturer = "samsung",
                cycleCount = 42,
                capacityLevel = BatteryCapacityLevel.NORMAL,
            ),
        )
        val signals = reportedBatterySignals(samsung)
        assertEquals(listOf("Cycle count", "Capacity level"), signals.map { it.label })
        assertEquals(listOf("42", "Normal"), signals.map { it.value })
        assertTrue(signals.all { it.sourceLabel == "OEM reported" })

        // Google/AOSP exposes the reference implementation, not a vendor gauge.
        val google = samsung.copy(
            capabilities = batteryCapabilities(
                sdkInt = 36,
                manufacturer = "Google",
                cycleCount = 42,
                capacityLevel = BatteryCapacityLevel.NORMAL,
            ),
        )
        assertTrue(reportedBatterySignals(google).all { it.sourceLabel == "Platform reported" })

        // Zero cycles is a valid new-battery count supplied by the device.
        val newBattery = BatteryInfo.Unavailable.copy(
            cycleCount = 0,
            capabilities = batteryCapabilities(36, "samsung", 0, null),
        )
        val newSignals = reportedBatterySignals(newBattery)
        assertEquals(listOf("Cycle count"), newSignals.map { it.label })
        assertEquals("0", newSignals.single().value)
    }

    @Test
    fun reportedSignalsStayEmptyWhenNothingWasReported() {
        assertTrue(reportedBatterySignals(null).isEmpty())
        assertTrue(reportedBatterySignals(BatteryInfo.Unavailable).isEmpty())
        // A value without a live capability probe is treated as unverified.
        assertTrue(
            reportedBatterySignals(BatteryInfo.Unavailable.copy(cycleCount = 42)).isEmpty(),
        )

        // A leaked value on an API level without the public extra is still hidden.
        val leaked = BatteryInfo.Unavailable.copy(
            cycleCount = 42,
            capacityLevel = BatteryCapacityLevel.NORMAL,
            capabilities = batteryCapabilities(
                sdkInt = 33,
                manufacturer = "Google",
                cycleCount = 42,
                capacityLevel = null,
            ),
        )
        assertTrue(reportedBatterySignals(leaked).isEmpty())
        assertTrue(reportedBatterySignals(leaked).none { it.label.contains("Design") })
    }

    @Test
    fun onlyAvailableSignalsHaveAReportLabel() {
        assertEquals("Platform reported", batterySignalReportLabel(BatterySignalAvailability.AVAILABLE))
        assertEquals(
            "OEM reported",
            batterySignalReportLabel(BatterySignalAvailability.AVAILABLE_OEM_REPORTED),
        )
        assertNull(batterySignalReportLabel(BatterySignalAvailability.API_UNAVAILABLE))
        assertNull(batterySignalReportLabel(BatterySignalAvailability.OEM_UNSUPPORTED))
        assertNull(batterySignalReportLabel(BatterySignalAvailability.NOT_PUBLIC))
        assertNull(batterySignalReportLabel(BatterySignalAvailability.UNKNOWN))
        assertEquals("Normal", BatteryCapacityLevel.NORMAL.reportLabel())
        assertEquals("Full", BatteryCapacityLevel.FULL.reportLabel())
    }
}
