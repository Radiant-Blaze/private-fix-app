package com.privatefix.app.core.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportRedactorTest {

    @Test
    fun redactsMacIpSsidSerialAndImei() {
        val text = """
            mac=AA:BB:CC:DD:EE:FF ip=192.168.1.20
            {"ssid":"MyHomeNetwork"}
            Serial number: R58N123ABC
            imei 123456789012345
        """.trimIndent()

        val redacted = ReportRedactor.redact(text)

        assertTrue(redacted.contains("[redacted-mac]"))
        assertTrue(redacted.contains("[redacted-ip]"))
        assertTrue(redacted.contains("[redacted-ssid]"))
        assertTrue(redacted.contains("[redacted-serial]"))
        assertTrue(redacted.contains("[redacted-imei]"))
        assertFalse(redacted.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse(redacted.contains("192.168.1.20"))
        assertFalse(redacted.contains("MyHomeNetwork"))
        assertFalse(redacted.contains("R58N123ABC"))
    }

    @Test
    fun leavesNeutralTextUntouched() {
        val text = "Battery 81% · Charging · 39.9 °C"
        assertTrue(ReportRedactor.redact(text) == text)
    }
}
