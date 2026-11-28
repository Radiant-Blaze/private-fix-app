package com.privatefix.app.core.utils

/** Removes common device/network identifiers from report text before sharing. */
object ReportRedactor {

    private val mac = Regex("""(?i)\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\b""")
    private val ipv4 = Regex("""(?<!\d)(?:\d{1,3}\.){3}\d{1,3}(?!\d)""")
    private val ssidJson = Regex("""(?i)("ssid"\s*:\s*")([^"]*)"""")
    private val ssidText = Regex("""(?i)\b(ssid\s*[=:]\s*)(\S+)""")
    private val serial = Regex(
        """(?i)\b(serial(?:\s*(?:number|no\.?))?\s*["':=]?\s*)([A-Za-z0-9._-]{5,})""",
    )
    private val imei = Regex("""\b\d{15}\b""")

    fun redact(text: String): String {
        var result = mac.replace(text, "[redacted-mac]")
        result = ipv4.replace(result, "[redacted-ip]")
        result = ssidJson.replace(result) { match ->
            "${match.groupValues[1]}[redacted-ssid]\""
        }
        result = ssidText.replace(result) { match ->
            "${match.groupValues[1]}[redacted-ssid]"
        }
        result = serial.replace(result) { match ->
            "${match.groupValues[1]}[redacted-serial]"
        }
        result = imei.replace(result, "[redacted-imei]")
        return result
    }
}
