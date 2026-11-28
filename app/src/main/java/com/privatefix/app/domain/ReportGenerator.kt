package com.privatefix.app.domain

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.privatefix.app.core.utils.ReportRedactor
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.domain.diagnostics.AuditProfile
import com.privatefix.app.domain.diagnostics.CheckAvailability
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.domain.diagnostics.defaultCheckLimitation
import com.privatefix.app.domain.diagnostics.overallStatus
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GeneratedReport(
    val createdAtMillis: Long,
    val title: String,
    val overallStatus: CheckStatus,
    val json: String,
    val text: String,
)

/** Text used whenever a saved report does not carry a value, so absence stays visible. */
internal const val REPORT_VALUE_NOT_RECORDED = "Not recorded in this saved report."
internal const val REPORT_NO_THRESHOLD = "No advisory threshold is recorded for this check."

/** Identity of one check inside a saved report, independent of list position. */
data class CheckSelectionKey(
    val category: CheckCategory,
    val name: String,
)

/** One check parsed from stored report JSON for explicit selection and export. */
data class SelectableReportCheck(
    val key: CheckSelectionKey,
    val id: String?,
    val category: CheckCategory,
    val name: String,
    val status: CheckStatus,
    val severity: CheckSeverity,
    val confidence: CheckConfidence,
    val evidence: String,
    val expected: String?,
    val explanation: String,
    val recommendation: String?,
    val availability: CheckAvailability?,
    val threshold: String?,
    val limitation: String?,
    val timestampMillis: Long?,
)

/** Explicit, user-selected subset of a saved report rendered as TXT and JSON. */
data class SelectedCheckExport(
    val createdAtMillis: Long,
    val title: String,
    val overallStatus: CheckStatus,
    val checkCount: Int,
    val json: String,
    val text: String,
    val partial: Boolean = false,
)

/** Audit scope stored with a report, when the report records one. */
data class ReportScopeSummary(
    val profileName: String?,
    val profileLabel: String?,
    val categories: List<String>,
    val categoryLabels: List<String>,
    val excludedCategories: List<String>,
    val excludedCategoryLabels: List<String>,
) {
    val isRecorded: Boolean
        get() = !profileName.isNullOrBlank() || categories.isNotEmpty()

    val displayLabel: String
        get() = buildString {
            append(profileLabel ?: profileName ?: "Profile not recorded")
            if (categoryLabels.isNotEmpty()) {
                append(" · categories: ")
                append(categoryLabels.joinToString(", "))
            }
            if (excludedCategoryLabels.isNotEmpty()) {
                append(" · excluded: ")
                append(excludedCategoryLabels.joinToString(", "))
            }
        }
}

object ReportGenerator {

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun generate(
        snapshot: AuditSnapshot,
        checks: List<DiagnosticCheck>,
        createdAtMillis: Long = System.currentTimeMillis(),
        profile: AuditProfile? = null,
        scopeCategories: Set<CheckCategory>? = null,
    ): GeneratedReport {
        val overall = checks.overallStatus()
        val title = "Phone Monitor audit · ${dateFormat.format(Date(createdAtMillis))}"
        return GeneratedReport(
            createdAtMillis = createdAtMillis,
            title = title,
            overallStatus = overall,
            json = toJson(snapshot, checks, createdAtMillis, profile, scopeCategories),
            text = toText(snapshot, checks, overall, createdAtMillis, profile, scopeCategories),
        )
    }

    private fun toJson(
        snapshot: AuditSnapshot,
        checks: List<DiagnosticCheck>,
        createdAtMillis: Long,
        profile: AuditProfile?,
        scopeCategories: Set<CheckCategory>?,
    ): String {
        val root = JSONObject()
        root.put("schemaVersion", 2)
        root.put("generatedAtMillis", createdAtMillis)
        root.put("generatedAt", dateFormat.format(Date(createdAtMillis)))
        root.put("evidenceLimits", JSONArray(listOf(
            "Thermal temperature zones require privileged APIs and are not exposed.",
            "OEM battery optimization restrictions vary and cannot be reliably inspected.",
            "Storage encryption state and lock-screen strength are not inspected by ordinary apps.",
            "Display refresh-rate capabilities vary; HDR and variable-refresh support are not audited.",
            "Build fingerprint is omitted; uptime/time-change history is not monitored.",
            "Scheduled audits require an explicit user-visible scheduling mechanism; none is installed.",
        )))
        root.put("overallStatus", checks.overallStatus().name)

        val explicitScope = profile != null || scopeCategories != null
        val evaluatedCategories: Set<CheckCategory> = scopeCategories
            ?: profile?.categories
            ?: checks.map { it.category }.toSet()
        val excludedCategories: List<CheckCategory> = if (explicitScope) {
            CheckCategory.entries.filter { it !in evaluatedCategories }
        } else {
            emptyList()
        }
        root.put(
            "auditScope",
            JSONObject()
                .put("profile", profile?.name ?: "UNSPECIFIED")
                .put("profileLabel", profile?.label ?: "Profile not recorded")
                .put("scopeRecorded", explicitScope)
                .put("categories", JSONArray(evaluatedCategories.map { it.name }))
                .put("categoryLabels", JSONArray(evaluatedCategories.map { it.label }))
                .put("excludedCategories", JSONArray(excludedCategories.map { it.name }))
                .put("excludedCategoryLabels", JSONArray(excludedCategories.map { it.label })),
        )
        val unavailableChecks = checks.count { it.availability == CheckAvailability.UNAVAILABLE }
        root.put(
            "checkInventory",
            JSONObject()
                .put("total", checks.size)
                .put("available", checks.size - unavailableChecks)
                .put("unavailable", unavailableChecks)
                .put("unknownStatus", checks.count { it.status == CheckStatus.UNKNOWN })
                .put(
                    "byCategory",
                    JSONObject().apply {
                        evaluatedCategories.forEach { category ->
                            put(category.name, checks.count { it.category == category })
                        }
                    },
                ),
        )

        snapshot.device?.let { device ->
            root.put(
                "device",
                JSONObject()
                    .put("manufacturer", device.manufacturer)
                    .put("model", device.model)
                    .put("deviceName", device.deviceName ?: JSONObject.NULL)
                    .put("androidVersion", device.androidVersion)
                    .put("sdkInt", device.sdkInt),
            )
        }

        snapshot.battery?.let { battery ->
            root.put(
                "battery",
                JSONObject()
                    .put("percentage", battery.percentage ?: JSONObject.NULL)
                    .put("temperatureCelsius", battery.temperatureCelsius ?: JSONObject.NULL)
                    .put("status", battery.status.name)
                    .put("chargingSource", battery.chargingSource.name)
                    .put("health", battery.health.name)
                    .put("voltageMillivolts", battery.voltageMillivolts ?: JSONObject.NULL)
                    .put("currentMicroAmps", battery.currentMicroAmps ?: JSONObject.NULL)
                    .put(
                        "chargeCounterMicroAmpHours",
                        battery.chargeCounterMicroAmpHours ?: JSONObject.NULL,
                    )
                    .put("estimatedFullCapacityMah", estimateFullChargeCapacityMah(battery) ?: JSONObject.NULL),
            )
        }

        snapshot.thermal?.let { thermal ->
            root.put(
                "thermal",
                JSONObject()
                    .put("level", thermal.level.name)
                    .put("supported", thermal.isSupported)
                    .put("platformStatusCode", thermal.platformStatusCode ?: JSONObject.NULL),
            )
        }

        snapshot.storage?.internal?.let { internal ->
            root.put(
                "internalStorage",
                JSONObject()
                    .put("totalBytes", internal.totalBytes)
                    .put("usedBytes", internal.usedBytes)
                    .put("availableBytes", internal.availableBytes),
            )
        }

        val sdArray = JSONArray()
        snapshot.sdCardTests.forEach { card ->
            sdArray.put(
                JSONObject()
                    .put("label", card.label)
                    .put("totalBytes", card.totalBytes)
                    .put("availableBytes", card.availableBytes)
                    .put("writeMegabytesPerSecond", card.writeMegabytesPerSecond ?: JSONObject.NULL)
                    .put("readMegabytesPerSecond", card.readMegabytesPerSecond ?: JSONObject.NULL)
                    .put("verified", card.verified)
                    .put("error", card.error ?: JSONObject.NULL),
            )
        }
        root.put("sdCardTests", sdArray)

        snapshot.security?.let { security ->
            root.put(
                "security",
                JSONObject()
                    .put("adbEnabled", security.adbEnabled ?: JSONObject.NULL)
                    .put("developerOptionsEnabled", security.developerOptionsEnabled ?: JSONObject.NULL)
                    .put("accessibilityServices", JSONArray(security.accessibilityServices))
                    .put("notificationListeners", JSONArray(security.notificationListeners))
                    .put("deviceAdmins", JSONArray(security.deviceAdminPackages))
                    .put("overlayRequesters", JSONArray(security.overlayRequesterPackages))
                    .put("vpnActive", security.vpnActive)
                    .put("securityPatch", security.securityPatch ?: JSONObject.NULL)
                    .put("patchAgeDays", security.patchAgeDays ?: JSONObject.NULL),
            )
        }

        snapshot.network?.let { network ->
            root.put(
                "network",
                JSONObject()
                    .put("connected", network.connected)
                    .put("validated", network.validated ?: JSONObject.NULL)
                    .put("transports", JSONArray(network.transports))
                    .put("metered", network.metered ?: JSONObject.NULL)
                    .put("vpnActive", network.vpnActive)
                    .put("dnsServers", JSONArray(network.dnsServers))
                    .put("privateDnsActive", network.privateDnsActive ?: JSONObject.NULL)
                    .put("privateDnsHost", network.privateDnsHost ?: JSONObject.NULL)
                    .put("proxy", network.proxy ?: JSONObject.NULL),
            )
        }

        root.put(
            "applications",
            JSONObject()
                .put("visibleCount", snapshot.apps.size)
                .put("sensitivePermissionCount", snapshot.apps.count { it.sensitivePermissions.isNotEmpty() })
                .put("accessibilityCount", snapshot.apps.count { it.hasAccessibility })
                .put("notificationListenerCount", snapshot.apps.count { it.hasNotificationListener })
                .put("deviceAdminCount", snapshot.apps.count { it.isDeviceAdmin }),
        )

        root.put(
            "sensors",
            JSONObject().put("count", snapshot.sensors.size).put(
                "types",
                JSONArray(snapshot.sensors.map { it.stringType }),
            ),
        )

        snapshot.media?.let { media ->
            root.put(
                "media",
                JSONObject()
                    .put("providerPackage", media.providerPackage ?: JSONObject.NULL)
                    .put("providerVersion", media.providerVersion ?: JSONObject.NULL)
                    .put("externalStorageState", media.externalStorageState)
                    .put("mediastoreAccessNote", media.mediaStoreAccessNote)
                    .put("adbCommands", JSONArray(media.adbCommands)),
            )
        }

        val checksArray = JSONArray()
        checks.forEach { check ->
            checksArray.put(
                JSONObject()
                    .put("id", check.id)
                    .put("category", check.category.name)
                    .put("categoryLabel", check.category.label)
                    .put("name", check.name)
                    .put("status", check.status.name)
                    .put("severity", check.severity.name)
                    .put("confidence", check.confidence.name)
                    .put("evidence", check.evidence)
                    .put("expected", check.expected ?: JSONObject.NULL)
                    .put("explanation", check.explanation)
                    .put("recommendation", check.recommendation ?: JSONObject.NULL)
                    .put("availability", check.availability.name)
                    .put("availabilityLabel", check.availability.label)
                    .put("threshold", check.threshold ?: REPORT_NO_THRESHOLD)
                    .put(
                        "limitation",
                        check.limitation ?: defaultCheckLimitation(check.availability),
                    )
                    .put("timestampMillis", check.timestampMillis),
            )
        }
        root.put("checks", checksArray)
        root.put("partial", false)

        return root.toString(2)
    }

    private fun toText(
        snapshot: AuditSnapshot,
        checks: List<DiagnosticCheck>,
        overall: CheckStatus,
        createdAtMillis: Long,
        profile: AuditProfile?,
        scopeCategories: Set<CheckCategory>?,
    ): String = buildString {
        appendLine("PHONE MONITOR (PRIVATE) — DEVICE AUDIT")
        appendLine("Generated: ${dateFormat.format(Date(createdAtMillis))}")
        appendLine("Overall: ${overall.name}")
        appendLine("=".repeat(60))
        appendLine()

        val explicitScope = profile != null || scopeCategories != null
        val evaluatedCategories = scopeCategories ?: profile?.categories
        appendLine("AUDIT SCOPE")
        appendLine("Profile: ${profile?.let { "${it.label} (${it.name})" } ?: "not recorded"}")
        appendLine(
            "Categories evaluated: " + (
                evaluatedCategories
                    ?.map { it.label }
                    ?.joinToString()
                    ?.ifBlank { "none" }
                    ?: "inferred from the saved checks"
                ),
        )
        if (explicitScope) {
            val excluded = CheckCategory.entries.filterNot {
                it in (evaluatedCategories ?: emptySet<CheckCategory>())
            }
            appendLine(
                "Categories excluded by this scope: " +
                    excluded.map { it.label }.joinToString().ifBlank { "none" },
            )
        }
        appendLine("Check inventory: ${checks.size} evaluated")
        appendLine("  - available: ${checks.count { it.availability != CheckAvailability.UNAVAILABLE }}")
        appendLine("  - unavailable: ${checks.count { it.availability == CheckAvailability.UNAVAILABLE }}")
        appendLine("  - unknown status: ${checks.count { it.status == CheckStatus.UNKNOWN }}")
        appendLine("A partial record is never treated as a complete audit.")
        appendLine()

        snapshot.device?.let { device ->
            appendLine("DEVICE")
            appendLine("Manufacturer: ${device.manufacturer}")
            appendLine("Model: ${device.model}")
            appendLine("Device name: ${device.deviceName ?: "Not set"}")
            appendLine("Android: ${device.androidVersion} (API ${device.sdkInt})")
            appendLine()
        }

        snapshot.battery?.let { battery ->
            appendLine("BATTERY")
            appendLine("Charge: ${battery.percentage?.let { "$it%" } ?: "Unavailable"}")
            appendLine(
                "Temperature: ${battery.temperatureCelsius?.let { formatTemperature(it) } ?: "Unavailable"} (battery sensor)",
            )
            appendLine("Status: ${battery.status.name}")
            appendLine("Charging source: ${battery.chargingSource.name}")
            appendLine("Health code: ${battery.health.name} (not a capacity measurement)")
            appendLine("Voltage: ${battery.voltageMillivolts?.let { "$it mV" } ?: "Unavailable"}")
            appendLine("Current: ${battery.currentMicroAmps?.let { "${it / 1000} mA" } ?: "Unavailable"}")
            appendLine(
                "Estimated full-charge capacity: ${
                    estimateFullChargeCapacityMah(battery)?.let { "≈ ${it.toInt()} mAh (estimate)" }
                        ?: "Unavailable"
                }",
            )
            appendLine()
        }

        snapshot.thermal?.let { thermal ->
            appendLine("THERMAL")
            appendLine("Platform status: ${thermal.level.name}")
            appendLine("Supported: ${if (thermal.isSupported) "yes" else "no"}")
            appendLine("Note: platform throttling state, not CPU/SoC temperature.")
            appendLine()
        }

        snapshot.storage?.internal?.let { internal ->
            appendLine("STORAGE")
            appendLine("Internal total: ${formatBytes(internal.totalBytes)}")
            appendLine("Internal used: ${formatBytes(internal.usedBytes)}")
            appendLine("Internal available: ${formatBytes(internal.availableBytes)}")
            snapshot.storage.externalVolumes.forEach { volume ->
                appendLine(
                    "${volume.label}: ${formatBytes(volume.space.availableBytes)} free of ${formatBytes(volume.space.totalBytes)}",
                )
            }
            if (snapshot.sdCardTests.isEmpty()) {
                appendLine("SD card test: no removable card detected")
            } else {
                snapshot.sdCardTests.forEach { card ->
                    appendLine(
                        "${card.label} test: " + if (card.verified) {
                            "read/write verified" +
                                (card.writeMegabytesPerSecond?.let { " · ${String.format(Locale.US, "%.1f", it)} MB/s write" } ?: "") +
                                (card.readMegabytesPerSecond?.let { " · ${String.format(Locale.US, "%.1f", it)} MB/s read" } ?: "")
                        } else {
                            card.error ?: "failed"
                        },
                    )
                }
            }
            appendLine()
        }

        snapshot.network?.let { network ->
            appendLine("NETWORK")
            appendLine("Connected: ${network.connected}")
            appendLine("Transports: ${network.transports.joinToString().ifBlank { "none" }}")
            appendLine("Validated: ${network.validated ?: "not reported"}")
            appendLine("Metered: ${network.metered ?: "not reported"}")
            appendLine("VPN active: ${network.vpnActive}")
            appendLine("Private DNS: ${network.privateDnsHost ?: network.privateDnsActive ?: "not reported"}")
            appendLine("Proxy: ${network.proxy ?: "not reported"}")
            appendLine()
        }

        snapshot.security?.let { security ->
            appendLine("SECURITY")
            appendLine("USB debugging: ${security.adbEnabled ?: "not readable"}")
            appendLine("Developer options: ${security.developerOptionsEnabled ?: "not readable"}")
            appendLine("Accessibility services: ${security.accessibilityServices.joinToString().ifBlank { "none" }}")
            appendLine("Notification listeners: ${security.notificationListeners.joinToString().ifBlank { "none" }}")
            appendLine("Device admins: ${security.deviceAdminPackages.joinToString().ifBlank { "none" }}")
            appendLine("Security patch: ${security.securityPatch ?: "unknown"}")
            appendLine(security.userCertificatesNote)
            appendLine(security.playProtectNote)
            appendLine()
        }

        appendLine("APPLICATIONS")
        appendLine("Visible packages: ${snapshot.apps.size}")
        appendLine("Sensitive-permission requesters: ${snapshot.apps.count { it.sensitivePermissions.isNotEmpty() }}")
        appendLine("Accessibility-enabled: ${snapshot.apps.count { it.hasAccessibility }}")
        appendLine("Notification-listener-enabled: ${snapshot.apps.count { it.hasNotificationListener }}")
        appendLine("Device-admin-enabled: ${snapshot.apps.count { it.isDeviceAdmin }}")
        appendLine()

        snapshot.media?.let { media ->
            appendLine("MEDIA")
            appendLine("MediaProvider: ${media.providerPackage ?: "not found"}")
            appendLine("External storage state: ${media.externalStorageState}")
            appendLine(media.mediaStoreAccessNote)
            appendLine("ADB-assisted checks: ${media.adbCommands.joinToString(" | ")}")
            appendLine()
        }

        appendLine("SENSORS (${snapshot.sensors.size})")
        snapshot.sensors.take(20).forEach { sensor ->
            appendLine("${sensor.name} · ${sensor.stringType} · ${sensor.vendor}")
        }
        if (snapshot.sensors.size > 20) appendLine("…")
        appendLine()

        appendLine("CHECKS")
        checks.forEach { check ->
            appendLine("[${check.status.name}] ${check.category.label} · ${check.name}")
            appendLine("  Severity: ${check.severity.name} · Confidence: ${check.confidence.name}")
            appendLine("  Evidence: ${check.evidence}")
            check.expected?.let { appendLine("  Expected: $it") }
            appendLine("  Explanation: ${check.explanation}")
            check.recommendation?.let { appendLine("  Recommendation: $it") }
            appendLine("  Availability: ${check.availability.label} (${check.availability.name})")
            appendLine("  Threshold: ${check.threshold ?: REPORT_NO_THRESHOLD}")
            appendLine(
                "  Limitation: ${check.limitation ?: defaultCheckLimitation(check.availability)}",
            )
            appendLine("  Checked at: ${dateFormat.format(Date(check.timestampMillis))}")
            appendLine()
        }

        appendLine("Reports stay local unless explicitly exported. No credentials or personal messages are included.")
    }

    /**
     * Exports only the checks the user explicitly selected. Returns null when the
     * selection is empty or matches nothing, so export never silently falls back
     * to the whole report.
     */
    fun exportSelected(
        report: DiagnosticReportEntity,
        selection: Set<CheckSelectionKey>,
        createdAtMillis: Long = System.currentTimeMillis(),
    ): SelectedCheckExport? {
        if (selection.isEmpty()) return null
        val available = selectableChecks(report.reportJson)
        val selected = available.filter { it.key in selection }
        if (selected.isEmpty()) return null

        val overall = overallStatusOf(selected.map { it.status })
        val sourcePartial = report.isPartialAuditRecord()
        val title = "Selected checks · report ${report.id}"
        val root = JSONObject()
            .put("schemaVersion", 2)
            .put("generatedAtMillis", createdAtMillis)
            .put("generatedAt", dateFormat.format(Date(createdAtMillis)))
            .put("sourceReportId", report.id)
            .put("sourceReportTitle", report.title)
            .put("sourceReportCreatedAtMillis", report.createdAtMillis)
            .put("selection", true)
            .put("selectionMode", "explicit")
            .put("overallStatus", overall.name)
            .put("selectedCount", selected.size)
            .put("partial", sourcePartial)
            .put("sourcePartialRecord", sourcePartial)
        readReportScope(report.reportJson)?.let { scope ->
            root.put(
                "sourceAuditScope",
                JSONObject()
                    .put("profile", scope.profileName ?: "UNSPECIFIED")
                    .put("profileLabel", scope.profileLabel ?: "Profile not recorded")
                    .put("categories", JSONArray(scope.categories))
                    .put("categoryLabels", JSONArray(scope.categoryLabels))
                    .put("excludedCategories", JSONArray(scope.excludedCategories))
                    .put("excludedCategoryLabels", JSONArray(scope.excludedCategoryLabels)),
            )
        }
        val selectionArray = JSONArray()
        selected.forEach { check ->
            selectionArray.put(
                JSONObject()
                    .put("category", check.category.name)
                    .put("name", check.name),
            )
        }
        root.put("selectionKeys", selectionArray)
        val checksArray = JSONArray()
        selected.forEach { check ->
            checksArray.put(
                JSONObject()
                    .put("id", check.id ?: JSONObject.NULL)
                    .put("category", check.category.name)
                    .put("categoryLabel", check.category.label)
                    .put("name", check.name)
                    .put("status", check.status.name)
                    .put("severity", check.severity.name)
                    .put("confidence", check.confidence.name)
                    .put("evidence", check.evidence)
                    .put("expected", check.expected ?: JSONObject.NULL)
                    .put("explanation", check.explanation)
                    .put("recommendation", check.recommendation ?: JSONObject.NULL)
                    .put("availability", check.availability?.name ?: JSONObject.NULL)
                    .put("availabilityLabel", check.availability?.label ?: REPORT_VALUE_NOT_RECORDED)
                    .put("threshold", check.threshold ?: REPORT_NO_THRESHOLD)
                    .put("limitation", check.limitation ?: REPORT_VALUE_NOT_RECORDED)
                    .put("timestampMillis", check.timestampMillis ?: JSONObject.NULL)
                    .put(
                        "checkedAt",
                        check.timestampMillis?.let { dateFormat.format(Date(it)) }
                            ?: REPORT_VALUE_NOT_RECORDED,
                    ),
            )
        }
        root.put("checks", checksArray)

        val text = buildString {
            appendLine("PHONE MONITOR (PRIVATE) — SELECTED CHECK EXPORT")
            appendLine("Source: report ${report.id} · ${dateFormat.format(Date(report.createdAtMillis))}")
            appendLine("Generated: ${dateFormat.format(Date(createdAtMillis))}")
            appendLine("Selection: explicit · ${selected.size} of ${available.size} checks")
            appendLine("Overall: ${overall.name}")
            if (sourcePartial) {
                appendLine(
                    "Source record: PARTIAL. This selection is not a complete audit and is " +
                        "excluded from previous-run comparisons.",
                )
            }
            readReportScope(report.reportJson)?.let { scope ->
                appendLine("Scope: ${scope.displayLabel}")
            }
            appendLine("=".repeat(60))
            appendLine()
            selected.forEach { check ->
                appendLine("[${check.status.name}] ${check.category.label} · ${check.name}")
                appendLine("  Severity: ${check.severity.name} · Confidence: ${check.confidence.name}")
                appendLine("  Evidence: ${check.evidence}")
                appendLine("  Expected: ${check.expected ?: REPORT_VALUE_NOT_RECORDED}")
                appendLine("  Explanation: ${check.explanation}")
                appendLine(
                    "  Recommendation: ${check.recommendation ?: REPORT_VALUE_NOT_RECORDED}",
                )
                appendLine(
                    "  Availability: " +
                        (check.availability?.let { "${it.label} (${it.name})" }
                            ?: REPORT_VALUE_NOT_RECORDED),
                )
                appendLine("  Threshold: ${check.threshold ?: REPORT_NO_THRESHOLD}")
                appendLine("  Limitation: ${check.limitation ?: REPORT_VALUE_NOT_RECORDED}")
                appendLine(
                    "  Checked at: " +
                        (check.timestampMillis?.let { dateFormat.format(Date(it)) }
                            ?: REPORT_VALUE_NOT_RECORDED),
                )
                appendLine()
            }
            appendLine("Only the checks listed above were exported. The rest of the report is unchanged on this device.")
        }

        return SelectedCheckExport(
            createdAtMillis = createdAtMillis,
            title = title,
            overallStatus = overall,
            checkCount = selected.size,
            partial = sourcePartial,
            json = root.toString(2),
            text = text,
        )
    }
}

/** Parses every check stored in report JSON; unavailable checks are included. */
fun selectableChecks(reportJson: String): List<SelectableReportCheck> {
    val root = runCatching { JSONObject(reportJson) }.getOrNull() ?: return emptyList()
    val array = root.optJSONArray("checks") ?: return emptyList()
    val checks = mutableListOf<SelectableReportCheck>()
    for (index in 0 until array.length()) {
        val item = array.optJSONObject(index) ?: continue
        val category = runCatching {
            CheckCategory.valueOf(item.optString("category"))
        }.getOrDefault(CheckCategory.DEVICE)
        val name = item.optString("name", "Unnamed check")
        checks += SelectableReportCheck(
            key = CheckSelectionKey(category, name),
            id = item.optString("id").takeIf { it.isNotBlank() && it != "null" },
            category = category,
            name = name,
            status = runCatching {
                CheckStatus.valueOf(item.optString("status"))
            }.getOrDefault(CheckStatus.UNKNOWN),
            severity = runCatching {
                CheckSeverity.valueOf(item.optString("severity"))
            }.getOrDefault(CheckSeverity.INFO),
            confidence = runCatching {
                CheckConfidence.valueOf(item.optString("confidence"))
            }.getOrDefault(CheckConfidence.LOW),
            evidence = item.optString("evidence", "No evidence recorded."),
            expected = item.optString("expected").takeIf { it.isNotBlank() && it != "null" },
            explanation = item.optString("explanation", "No explanation recorded."),
            recommendation = item.optString("recommendation")
                .takeIf { it.isNotBlank() && it != "null" },
            availability = runCatching {
                CheckAvailability.valueOf(item.optString("availability"))
            }.getOrNull(),
            threshold = item.optString("threshold").takeIf { it.isNotBlank() && it != "null" },
            limitation = item.optString("limitation").takeIf { it.isNotBlank() && it != "null" },
            timestampMillis = item.optLong("timestampMillis", 0L).takeIf { it > 0L },
        )
    }
    return checks
}

/** Reads the audit scope labels saved with a report, when present. */
fun readReportScope(reportJson: String): ReportScopeSummary? {
    val root = runCatching { JSONObject(reportJson) }.getOrNull() ?: return null
    val scope = root.optJSONObject("auditScope") ?: return null
    val categories = scope.optJSONArray("categories").stringList()
    val categoryLabels = scope.optJSONArray("categoryLabels").stringList()
    val excluded = scope.optJSONArray("excludedCategories").stringList()
    val excludedLabels = scope.optJSONArray("excludedCategoryLabels").stringList()
    return ReportScopeSummary(
        profileName = scope.optString("profile").takeIf { it.isNotBlank() && it != "null" },
        profileLabel = scope.optString("profileLabel").takeIf {
            it.isNotBlank() && it != "null"
        },
        categories = categories,
        categoryLabels = categoryLabels,
        excludedCategories = excluded,
        excludedCategoryLabels = excludedLabels,
    )
}

private fun checkDetailKey(category: CheckCategory, name: String): String =
    "${category.name}/$name"

private fun JSONArray?.stringList(): List<String> {
    val array = this ?: return emptyList()
    return buildList {
        for (index in 0 until array.length()) {
            array.optString(index).takeIf { it.isNotBlank() }?.let(::add)
        }
    }
}

private fun overallStatusOf(statuses: List<CheckStatus>): CheckStatus = when {
    statuses.any { it == CheckStatus.CRITICAL } -> CheckStatus.CRITICAL
    statuses.any { it == CheckStatus.WARNING } -> CheckStatus.WARNING
    statuses.isNotEmpty() && statuses.all { it == CheckStatus.UNKNOWN } -> CheckStatus.UNKNOWN
    else -> CheckStatus.HEALTHY
}

/** Which parts of an audit become the exported document. */
enum class ReportTemplate(val label: String, val description: String) {
    SUMMARY(
        "Summary",
        "Status counts plus only the findings that need attention.",
    ),
    FULL(
        "Full",
        "Every check with evidence, expectation, explanation and recommendation.",
    ),
    TECHNICAL(
        "Technical",
        "Full detail plus source availability, evidence limits and the stored raw data.",
    ),
}

enum class ReportFormat(val label: String, val extension: String, val mimeType: String) {
    HTML("HTML", "html", "text/html"),
    PDF("PDF", "pdf", "application/pdf"),
}

/**
 * Self-contained document exports. HTML uses an embedded stylesheet and PDF uses
 * the framework [PdfDocument] canvas, so neither needs a dependency, a template
 * file, a font download or network access. Both run the same [ReportRedactor]
 * pass as TXT/JSON export, and the UI previews that pass before writing a file.
 */
object ReportExporter {

    private const val MAX_TECHNICAL_TEXT_CHARS = 16_000

    private val PRINT_STYLE = """
        :root { color-scheme: light; }
        body { font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
            margin: 0 auto; padding: 32px; max-width: 820px; color: #1b1b1f;
            background: #ffffff; line-height: 1.45; }
        header { border-bottom: 2px solid #333333; padding-bottom: 12px; margin-bottom: 20px; }
        .kicker { font-size: 11px; letter-spacing: .14em; text-transform: uppercase;
            color: #555555; margin: 0 0 4px; }
        h1 { font-size: 26px; margin: 0 0 8px; }
        h2 { font-size: 17px; margin: 24px 0 8px; border-bottom: 1px solid #dddddd;
            padding-bottom: 4px; }
        h3 { font-size: 14px; margin: 14px 0 4px; }
        .meta { font-size: 11px; color: #555555; margin: 2px 0; }
        ul.counts { list-style: none; display: flex; flex-wrap: wrap; gap: 8px;
            padding: 0; margin: 12px 0; }
        ul.counts li { border: 1px solid #dddddd; border-radius: 8px; padding: 8px 12px;
            min-width: 86px; }
        ul.counts li span { display: block; font-size: 10px; text-transform: uppercase;
            letter-spacing: .08em; color: #666666; }
        ul.counts li strong { font-size: 18px; }
        article.check { border-left: 3px solid #bbbbbb; padding: 2px 0 2px 12px;
            margin: 12px 0; }
        article.check.critical { border-left-color: #b3261e; }
        article.check.warning { border-left-color: #a15c00; }
        article.check.healthy { border-left-color: #2e7d32; }
        pre { white-space: pre-wrap; word-break: break-word; font-size: 11px;
            background: #f5f5f7; border: 1px solid #dddddd; border-radius: 8px;
            padding: 12px; }
        footer { margin-top: 28px; border-top: 1px solid #dddddd; padding-top: 10px;
            font-size: 11px; color: #555555; }
        @media print {
            body { padding: 0; max-width: none; }
            article.check { break-inside: avoid; }
        }
    """.trimIndent()

    fun html(
        report: DiagnosticReportEntity,
        template: ReportTemplate,
        redact: Boolean = true,
    ): String {
        val digest = report.toDigest()
        val status = digest?.overall ?: CheckStatus.UNKNOWN
        val generated = reportFormatter().format(Date(report.createdAtMillis))
        val details = selectableChecks(report.reportJson)
            .associateBy { checkDetailKey(it.category, it.name) }
        val scope = readReportScope(report.reportJson)
        val builder = StringBuilder(8 * 1024)
        builder.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n")
        builder.append("<meta charset=\"utf-8\">\n")
        builder.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        builder.append("<title>")
            .append(escape(redactedText(report.title, redact)))
            .append("</title>\n")
        builder.append("<style>").append(PRINT_STYLE).append("</style>\n")
        builder.append("</head>\n<body>\n<header>\n")
        builder.append("<p class=\"kicker\">PHONE MONITOR · LOCAL DEVICE AUDIT</p>\n")
        builder.append("<h1>Audit report ").append(report.id).append("</h1>\n")
        builder.append("<p class=\"meta\">Generated ").append(escape(generated))
            .append(" · ").append(escape(template.label)).append(" template</p>\n")
        if (scope?.isRecorded == true) {
            builder.append("<p class=\"meta\">Scope: ")
                .append(escape(scope.displayLabel)).append("</p>\n")
        }
        builder.append("<p class=\"meta\">Overall status: <strong>")
            .append(escape(status.name)).append("</strong></p>\n")
        builder.append("</header>\n")

        builder.append("<section>\n<h2>Status summary</h2>\n")
        if (digest == null) {
            builder.append("<p>This saved report could not be structured. Its stored raw text is included below.</p>\n")
        } else {
            builder.append("<ul class=\"counts\">\n")
            listOf(
                "Checks" to digest.checks.size,
                "Critical" to digest.critical,
                "Warning" to digest.warning,
                "Informational" to digest.info,
                "Healthy" to digest.healthy,
                "Unavailable" to digest.unknown,
            ).forEach { (label, value) ->
                builder.append("<li><span>").append(label).append("</span><strong>")
                    .append(value).append("</strong></li>\n")
            }
            builder.append("</ul>\n<p>")
                .append(escape(overallSentence(digest)))
                .append("</p>\n")
        }
        builder.append("</section>\n")

        if (digest == null) {
            builder.append(rawSection(report, redact))
        } else {
            builder.append(findingsSection(digest, redact, details))
            when (template) {
                ReportTemplate.SUMMARY -> builder.append(inventorySection(digest, redact))
                ReportTemplate.FULL -> builder.append(checksSection(digest, redact, details))
                ReportTemplate.TECHNICAL -> {
                    builder.append(checksSection(digest, redact, details))
                    builder.append(limitsSection(report.reportJson))
                    builder.append(rawSection(report, redact))
                }
            }
        }

        builder.append("<footer>\n<p>")
        builder.append(
            if (redact) {
                "Device and network identifiers were redacted before this file was written. "
            } else {
                "Exported without identifier redaction. "
            },
        )
        builder.append("This document was generated on the device; nothing was uploaded.</p>\n")
        builder.append("</footer>\n</body>\n</html>\n")
        return builder.toString()
    }

    fun pdf(
        report: DiagnosticReportEntity,
        template: ReportTemplate,
        redact: Boolean = true,
    ): ByteArray {
        val digest = report.toDigest()
        val status = digest?.overall ?: CheckStatus.UNKNOWN
        val details = selectableChecks(report.reportJson)
            .associateBy { checkDetailKey(it.category, it.name) }
        val scope = readReportScope(report.reportJson)
        val writer = PdfTextWriter()
        try {
            writer.heading("PHONE MONITOR — DEVICE AUDIT", 17f)
            writer.body(
                "Report ${report.id} · generated ${reportFormatter().format(Date(report.createdAtMillis))}",
                9f,
                muted = true,
            )
            writer.body(
                "${template.label} template · overall status $status",
                9f,
                muted = true,
            )
            if (scope?.isRecorded == true) {
                writer.body("Scope: ${scope.displayLabel}", 9f, muted = true)
            }
            writer.rule()

            if (digest == null) {
                writer.heading("Status summary", 12f)
                writer.body("This saved report could not be structured. Its stored raw text follows.", 10f)
                writer.heading("Stored raw report text", 12f)
                writer.body(
                    truncate(redactedText(report.reportText, redact), MAX_TECHNICAL_TEXT_CHARS),
                    8f,
                    mono = true,
                )
            } else {
                writer.heading("Status summary", 12f)
                writer.body(
                    "Checks ${digest.checks.size} · critical ${digest.critical} · " +
                        "warning ${digest.warning} · informational ${digest.info} · " +
                        "healthy ${digest.healthy} · unavailable ${digest.unknown}",
                    10f,
                )
                writer.body(overallSentence(digest), 10f)
                writer.heading("Findings requiring attention", 12f)
                val findings = digest.checks.filter {
                    it.status == CheckStatus.CRITICAL || it.status == CheckStatus.WARNING
                }
                if (findings.isEmpty()) {
                    writer.body("No warning or critical findings were recorded in this audit.", 10f)
                } else {
                    findings.forEach {
                        writePdfCheck(
                            writer,
                            it,
                            redact,
                            detailed = false,
                            detail = details[checkDetailKey(it.category, it.name)],
                        )
                    }
                }
                if (template == ReportTemplate.SUMMARY) {
                    writer.heading("Complete check inventory", 12f)
                    writer.body(
                        "${digest.checks.size} checks evaluated · " +
                            "${digest.unknown} unavailable status · every check is listed below.",
                        9f,
                        muted = true,
                    )
                    digest.byCategory.entries
                        .sortedBy { it.key.ordinal }
                        .forEach { (category, checks) ->
                            writer.body(
                                "${category.label}: " +
                                    checks.joinToString { "${it.name} (${it.status.name})" },
                                8f,
                                muted = true,
                            )
                        }
                }
                if (template != ReportTemplate.SUMMARY) {
                    writer.heading("Checks by category", 12f)
                    digest.byCategory.entries
                        .sortedBy { it.key.ordinal }
                        .forEach { (category, checks) ->
                            writer.heading(category.label, 11f)
                            checks.forEach {
                                writePdfCheck(
                                    writer,
                                    it,
                                    redact,
                                    detailed = true,
                                    detail = details[checkDetailKey(it.category, it.name)],
                                )
                            }
                        }
                }
                if (template == ReportTemplate.TECHNICAL) {
                    writer.heading("Evidence limits", 12f)
                    val limits = evidenceLimits(report.reportJson)
                    if (limits.isEmpty()) {
                        writer.body("No evidence-limit note was stored with this report.", 9f)
                    } else {
                        limits.forEach { writer.body("• $it", 9f) }
                    }
                    writer.heading("Stored raw report text", 12f)
                    writer.body(
                        truncate(redactedText(report.reportText, redact), MAX_TECHNICAL_TEXT_CHARS),
                        8f,
                        mono = true,
                    )
                }
            }
            writer.footer(
                if (redact) {
                    "Identifiers were redacted before export. Nothing was uploaded."
                } else {
                    "Exported without identifier redaction. Nothing was uploaded."
                },
            )
            return writer.finish()
        } finally {
            writer.close()
        }
    }

    fun diffHtml(diff: ReportDiffReport, redact: Boolean = true): String {
        val builder = StringBuilder(4 * 1024)
        builder.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        builder.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        builder.append("<title>Audit comparison</title>\n")
        builder.append("<style>").append(PRINT_STYLE).append("</style>\n</head>\n<body>\n")
        builder.append("<header>\n<p class=\"kicker\">PHONE MONITOR · AUDIT COMPARISON</p>\n")
        builder.append("<h1>Audit-to-audit changes</h1>\n")
        builder.append("<p class=\"meta\">From ")
            .append(escape(redactedText(diff.previousTitle, redact)))
            .append(" · ").append(escape(reportFormatter().format(Date(diff.previousCreatedAtMillis))))
            .append("</p>\n<p class=\"meta\">To ")
            .append(escape(redactedText(diff.currentTitle, redact)))
            .append(" · ").append(escape(reportFormatter().format(Date(diff.currentCreatedAtMillis))))
            .append("</p>\n</header>\n")
        builder.append("<section>\n<h2>Summary</h2>\n<ul class=\"counts\">\n")
        listOf(
            "New findings" to diff.summary.newFindings,
            "Resolved" to diff.summary.resolvedFindings,
            "Worsened" to diff.summary.worsened,
            "Improved" to diff.summary.improved,
            "Added checks" to diff.summary.addedChecks,
            "Removed checks" to diff.summary.removedChecks,
            "Unchanged" to diff.unchangedChecks,
        ).forEach { (label, value) ->
            builder.append("<li><span>").append(label).append("</span><strong>")
                .append(value).append("</strong></li>\n")
        }
        builder.append("</ul>\n<p>")
            .append(
                escape(
                    if (diff.hasChanges) {
                        "Checks are matched by category and name, so list order does not matter."
                    } else {
                        "No status changes in the checks shared by both audits."
                    },
                ),
            )
            .append("</p>\n</section>\n")
        if (diff.changedEntries.isNotEmpty()) {
            builder.append("<section>\n<h2>Changed checks</h2>\n")
            diff.changedEntries.take(200).forEach { entry ->
                builder.append("<article class=\"check ")
                    .append(entry.currentStatus?.name?.lowercase() ?: "unknown")
                    .append("\">\n<h3>")
                    .append(escape(redactedText(entry.name, redact)))
                    .append("</h3>\n<p class=\"meta\">")
                    .append(escape(entry.label))
                    .append(" · ").append(escape(entry.category.label))
                    .append("</p>\n<p>")
                    .append(escape(statusArrow(entry)))
                    .append("</p>\n</article>\n")
            }
            builder.append("</section>\n")
        }
        builder.append("<footer>\n<p>Generated on the device from stored reports. Nothing was uploaded.</p>\n")
        builder.append("</footer>\n</body>\n</html>\n")
        return builder.toString()
    }

    fun diffText(diff: ReportDiffReport, redact: Boolean = true): String = buildString {
        val formatter = reportFormatter()
        appendLine("PHONE MONITOR — AUDIT COMPARISON")
        appendLine("From: ${redactedText(diff.previousTitle, redact)} (${formatter.format(Date(diff.previousCreatedAtMillis))})")
        appendLine("To:   ${redactedText(diff.currentTitle, redact)} (${formatter.format(Date(diff.currentCreatedAtMillis))})")
        appendLine("=".repeat(60))
        appendLine(
            "New findings: ${diff.summary.newFindings} · resolved: ${diff.summary.resolvedFindings} · " +
                "worsened: ${diff.summary.worsened} · improved: ${diff.summary.improved} · " +
                "added checks: ${diff.summary.addedChecks} · removed checks: ${diff.summary.removedChecks}",
        )
        appendLine("Unchanged checks: ${diff.unchangedChecks}")
        appendLine()
        if (diff.changedEntries.isEmpty()) {
            appendLine("No status changes in the checks shared by both audits.")
        } else {
            diff.changedEntries.forEach { entry ->
                appendLine("[${entry.label}] ${entry.category.label} · ${redactedText(entry.name, redact)}")
                appendLine("  ${statusArrow(entry)}")
            }
        }
        appendLine()
        appendLine("Checks are matched by category and name, not by list position.")
    }

    private fun findingsSection(
        digest: ReportDigest,
        redact: Boolean,
        details: Map<String, SelectableReportCheck>,
    ): String {
        val findings = digest.checks.filter {
            it.status == CheckStatus.CRITICAL || it.status == CheckStatus.WARNING
        }
        val builder = StringBuilder(1024)
        builder.append("<section>\n<h2>Findings requiring attention</h2>\n")
        if (findings.isEmpty()) {
            builder.append("<p>No warning or critical findings were recorded in this audit.</p>\n")
        } else {
            findings.forEach {
                appendHtmlCheck(
                    builder,
                    it,
                    redact,
                    detailed = false,
                    detail = details[checkDetailKey(it.category, it.name)],
                )
            }
        }
        builder.append("</section>\n")
        return builder.toString()
    }

    /** Compact but complete inventory so the summary template never hides checks. */
    private fun inventorySection(digest: ReportDigest, redact: Boolean): String {
        val builder = StringBuilder(2048)
        builder.append("<section>\n<h2>Complete check inventory</h2>\n")
        builder.append("<p class=\"meta\">Every evaluated check is listed, including ")
            .append("unavailable ones. The Summary template omits full detail, not checks.</p>\n")
        digest.byCategory.entries.sortedBy { it.key.ordinal }.forEach { (category, checks) ->
            builder.append("<h3>").append(escape(category.label))
                .append(" (").append(checks.size).append(")</h3>\n<ul>\n")
            checks.forEach { check ->
                builder.append("<li>").append(escape(redactedText(check.name, redact)))
                    .append(" — ").append(escape(check.status.name))
                    .append(" · ").append(escape(check.availability.label))
                    .append("</li>\n")
            }
            builder.append("</ul>\n")
        }
        builder.append("</section>\n")
        return builder.toString()
    }

    private fun checksSection(
        digest: ReportDigest,
        redact: Boolean,
        details: Map<String, SelectableReportCheck>,
    ): String {
        val builder = StringBuilder(4 * 1024)
        builder.append("<section>\n<h2>Checks by category</h2>\n")
        digest.byCategory.entries.sortedBy { it.key.ordinal }.forEach { (category, checks) ->
            builder.append("<h3>").append(escape(category.label))
                .append(" (").append(checks.size).append(")</h3>\n")
            checks.forEach {
                appendHtmlCheck(
                    builder,
                    it,
                    redact,
                    detailed = true,
                    detail = details[checkDetailKey(it.category, it.name)],
                )
            }
        }
        builder.append("</section>\n")
        return builder.toString()
    }

    private fun appendHtmlCheck(
        builder: StringBuilder,
        check: ReportCheck,
        redact: Boolean,
        detailed: Boolean,
        detail: SelectableReportCheck?,
    ) {
        val availabilityLabel = when {
            detail == null -> check.availability.label
            detail.availability == null -> REPORT_VALUE_NOT_RECORDED
            else -> detail.availability.label
        }
        val threshold = detail?.threshold ?: REPORT_NO_THRESHOLD
        val limitation = detail?.limitation ?: REPORT_VALUE_NOT_RECORDED
        builder.append("<article class=\"check ").append(check.status.name.lowercase()).append("\">\n")
        builder.append("<h3>").append(escape(redactedText(check.name, redact))).append("</h3>\n")
        builder.append("<p class=\"meta\">").append(escape(check.status.name))
            .append(" · severity ").append(escape(check.severity.name.lowercase()))
            .append(" · ").append(escape(check.category.label)).append("</p>\n")
        builder.append("<p><strong>Evidence:</strong> ")
            .append(escape(redactedText(check.evidence, redact))).append("</p>\n")
        if (detailed) {
            check.expected?.let {
                builder.append("<p><strong>Expected:</strong> ")
                    .append(escape(redactedText(it, redact))).append("</p>\n")
            }
            builder.append("<p><strong>Explanation:</strong> ")
                .append(escape(redactedText(check.explanation, redact))).append("</p>\n")
        }
        builder.append("<p class=\"meta\">Availability: ")
            .append(escape(availabilityLabel)).append("</p>\n")
        builder.append("<p class=\"meta\">Threshold: ").append(escape(threshold)).append("</p>\n")
        builder.append("<p class=\"meta\">Limitation: ").append(escape(limitation)).append("</p>\n")
        detail?.timestampMillis?.let {
            builder.append("<p class=\"meta\">Checked at: ")
                .append(escape(reportFormatter().format(Date(it)))).append("</p>\n")
        }
        check.recommendation?.let {
            builder.append("<p><strong>Recommendation:</strong> ")
                .append(escape(redactedText(it, redact))).append("</p>\n")
        }
        builder.append("</article>\n")
    }

    private fun limitsSection(reportJson: String): String {
        val limits = evidenceLimits(reportJson)
        val builder = StringBuilder(512)
        builder.append("<section>\n<h2>Evidence limits</h2>\n")
        if (limits.isEmpty()) {
            builder.append("<p>No evidence-limit note was stored with this report.</p>\n")
        } else {
            builder.append("<ul>\n")
            limits.forEach { builder.append("<li>").append(escape(it)).append("</li>\n") }
            builder.append("</ul>\n")
        }
        builder.append("</section>\n")
        return builder.toString()
    }

    private fun rawSection(report: DiagnosticReportEntity, redact: Boolean): String {
        val raw = truncate(redactedText(report.reportJson, redact), MAX_TECHNICAL_TEXT_CHARS)
        return buildString {
            append("<section>\n<h2>Stored raw report data</h2>\n")
            append("<p class=\"meta\">Trimmed to ")
            append(MAX_TECHNICAL_TEXT_CHARS)
            append(" characters for this document.</p>\n")
            append("<pre>").append(escape(raw)).append("</pre>\n")
            append("</section>\n")
        }
    }

    private fun writePdfCheck(
        writer: PdfTextWriter,
        check: ReportCheck,
        redact: Boolean,
        detailed: Boolean,
        detail: SelectableReportCheck?,
    ) {
        val availabilityLabel = when {
            detail == null -> check.availability.label
            detail.availability == null -> REPORT_VALUE_NOT_RECORDED
            else -> detail.availability.label
        }
        val threshold = detail?.threshold ?: REPORT_NO_THRESHOLD
        val limitation = detail?.limitation ?: REPORT_VALUE_NOT_RECORDED
        writer.body(
            "${check.name} — ${check.status.name} (severity ${check.severity.name.lowercase()})",
            10f,
            bold = true,
        )
        writer.body("Evidence: ${redactedText(check.evidence, redact)}", 9f, indent = 8f)
        if (detailed) {
            check.expected?.let {
                writer.body(
                    "Expected: ${redactedText(it, redact)}",
                    9f,
                    indent = 8f,
                    muted = true,
                )
            }
            writer.body("Explanation: ${redactedText(check.explanation, redact)}", 9f, indent = 8f)
        }
        writer.body("Availability: $availabilityLabel", 8f, indent = 8f, muted = true)
        writer.body("Threshold: $threshold", 8f, indent = 8f, muted = true)
        writer.body("Limitation: $limitation", 8f, indent = 8f, muted = true)
        detail?.timestampMillis?.let {
            writer.body(
                "Checked at: ${reportFormatter().format(Date(it))}",
                8f,
                indent = 8f,
                muted = true,
            )
        }
        check.recommendation?.let {
            writer.body("Recommendation: ${redactedText(it, redact)}", 9f, indent = 8f)
        }
    }

    private fun statusArrow(entry: ReportDiffEntry): String {
        val from = entry.previousStatus?.name ?: "not present"
        val to = entry.currentStatus?.name ?: "not present"
        return "$from → $to"
    }

    private fun overallSentence(digest: ReportDigest): String = when {
        digest.critical > 0 ->
            "Critical findings require review before this device can be treated as healthy."
        digest.warning > 0 ->
            "Warnings are present. Review the evidence and the recommended actions."
        else -> "No warning or critical findings were recorded in this audit."
    }

    private fun evidenceLimits(reportJson: String): List<String> = runCatching<List<String>> {
        val array = JSONObject(reportJson).optJSONArray("evidenceLimits")
            ?: return@runCatching emptyList()
        buildList {
            for (index in 0 until array.length()) {
                array.optString(index).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }.getOrDefault(emptyList())

    private fun redactedText(text: String, redact: Boolean): String =
        if (redact) ReportRedactor.redact(text) else text

    private fun truncate(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take(maxChars) + "\n… (truncated)"

    private fun reportFormatter(): SimpleDateFormat =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private fun escape(value: String): String = buildString(value.length + 16) {
        value.forEach { character ->
            when (character) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(character)
            }
        }
    }
}

/**
 * Minimal paginated text canvas for PDF export. Uses only framework drawing so
 * the document is produced on-device without a PDF library.
 */
private class PdfTextWriter {

    private val document = PdfDocument()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var page: PdfDocument.Page? = null
    private var pageNumber = 0
    private var y = 0f
    private var closed = false

    private val pageWidth = 595
    private val pageHeight = 842
    private val margin = 48f
    private val footerReserve = 44f

    private fun contentWidth(indent: Float): Float = pageWidth - margin * 2 - indent

    private fun startPage() {
        pageNumber++
        val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        page = document.startPage(info)
        y = margin
    }

    private fun endPage() {
        val current = page ?: return
        paint.reset()
        paint.isAntiAlias = true
        paint.color = 0xFF6E6E6E.toInt()
        paint.textSize = 7.5f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        current.canvas.drawText(
            "Phone Monitor · local export · page $pageNumber",
            margin,
            pageHeight - 26f,
            paint,
        )
        document.finishPage(current)
        page = null
    }

    private fun ensureSpace(height: Float) {
        if (page == null) startPage()
        if (y + height > pageHeight - footerReserve) {
            endPage()
            startPage()
        }
    }

    fun heading(text: String, size: Float) {
        val lines = wrap(text, size, bold = true, mono = false, maxWidth = contentWidth(0f))
        ensureSpace(size * 1.35f * lines.size + 10f)
        y += 8f
        lines.forEach { line ->
            ensureSpace(size * 1.35f)
            draw(line, size, bold = true, mono = false, color = 0xFF111111.toInt(), indent = 0f)
        }
    }

    fun body(
        text: String,
        size: Float = 10f,
        bold: Boolean = false,
        mono: Boolean = false,
        muted: Boolean = false,
        indent: Float = 0f,
    ) {
        val color = if (muted) 0xFF555555.toInt() else 0xFF222222.toInt()
        val lines = wrap(text, size, bold, mono, contentWidth(indent))
        lines.forEach { line ->
            ensureSpace(size * 1.35f)
            draw(line, size, bold, mono, color, indent)
        }
    }

    fun rule() {
        ensureSpace(12f)
        val current = page ?: return
        paint.reset()
        paint.isAntiAlias = true
        paint.color = 0xFFCCCCCC.toInt()
        paint.strokeWidth = 0.8f
        current.canvas.drawLine(margin, y + 4f, pageWidth - margin, y + 4f, paint)
        y += 12f
    }

    fun footer(text: String) {
        body(text, 8f, muted = true)
    }

    fun finish(): ByteArray {
        endPage()
        val output = ByteArrayOutputStream()
        document.writeTo(output)
        return output.toByteArray()
    }

    fun close() {
        if (closed) return
        closed = true
        val current = page
        if (current != null) {
            runCatching { document.finishPage(current) }
            page = null
        }
        runCatching { document.close() }
    }

    private fun draw(
        text: String,
        size: Float,
        bold: Boolean,
        mono: Boolean,
        color: Int,
        indent: Float,
    ) {
        val current = page ?: return
        paint.reset()
        paint.isAntiAlias = true
        paint.color = color
        paint.textSize = size
        paint.typeface = if (mono) {
            Typeface.MONOSPACE
        } else {
            Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        current.canvas.drawText(text, margin + indent, y + size, paint)
        y += size * 1.35f
    }

    private fun wrap(
        text: String,
        size: Float,
        bold: Boolean,
        mono: Boolean,
        maxWidth: Float,
    ): List<String> {
        paint.reset()
        paint.isAntiAlias = true
        paint.textSize = size
        paint.typeface = if (mono) {
            Typeface.MONOSPACE
        } else {
            Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val lines = mutableListOf<String>()
        text.replace("\r\n", "\n").split('\n').forEach { paragraph ->
            if (paragraph.isBlank()) {
                lines += ""
                return@forEach
            }
            var current = ""
            paragraph.split(' ').forEach { word ->
                var candidate = word
                while (candidate.length > 1 && paint.measureText(candidate) > maxWidth) {
                    var cut = candidate.length - 1
                    while (cut > 1 && paint.measureText(candidate.substring(0, cut)) > maxWidth) {
                        cut--
                    }
                    if (current.isEmpty()) {
                        lines += candidate.substring(0, cut)
                    } else {
                        lines += current
                        current = ""
                    }
                    candidate = candidate.substring(cut)
                }
                current = when {
                    current.isEmpty() -> candidate
                    paint.measureText("$current $candidate") <= maxWidth -> "$current $candidate"
                    else -> {
                        lines += current
                        candidate
                    }
                }
            }
            lines += current
        }
        return lines
    }
}
