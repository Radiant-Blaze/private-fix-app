package com.privatefix.app.domain

import com.privatefix.app.core.utils.ReportRedactor

/**
 * Preview of the identifier scrubbing that runs before an export. It delegates
 * every replacement to [ReportRedactor] — the single sanitizer used by all
 * exports — so the preview can never drift into a weaker pattern set.
 */
data class RedactionPreview(
    val redacted: String,
    val changed: Boolean,
    val counts: Map<RedactionKind, Int>,
) {
    val totalReplacements: Int get() = counts.values.sum()
    val summary: String
        get() = when {
            !changed -> "No device or network identifiers were detected in this report."
            totalReplacements == 0 ->
                "Sensitive-looking values were replaced before export."
            else -> {
                val kinds = counts.filterValues { it > 0 }.keys.joinToString { it.label }
                "Identifiers removed before export: $kinds."
            }
        }
}

enum class RedactionKind(val label: String, private val marker: String) {
    MAC("MAC address", "[redacted-mac]"),
    IP("IP address", "[redacted-ip]"),
    SSID("Wi-Fi SSID", "[redacted-ssid]"),
    SERIAL("serial number", "[redacted-serial]"),
    IMEI("IMEI", "[redacted-imei]"),
    ;

    internal fun countIn(text: String): Int {
        var index = 0
        var found = 0
        while (true) {
            val match = text.indexOf(marker, index)
            if (match < 0) break
            found++
            index = match + marker.length
        }
        return found
    }
}

object ReportRedactionPreview {

    /**
     * Redacts [original] exactly as the exporter would and counts which kinds of
     * identifier were replaced. Counts are derived from markers, so a marker that
     * was already present in the source text is not reported as a replacement.
     */
    fun preview(original: String): RedactionPreview {
        val redacted = ReportRedactor.redact(original)
        val counts = RedactionKind.entries.associateWith { kind ->
            (kind.countIn(redacted) - kind.countIn(original)).coerceAtLeast(0)
        }
        return RedactionPreview(
            redacted = redacted,
            changed = redacted != original,
            counts = counts,
        )
    }
}
