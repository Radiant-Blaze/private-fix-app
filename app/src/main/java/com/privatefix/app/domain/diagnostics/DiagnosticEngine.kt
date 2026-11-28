package com.privatefix.app.domain.diagnostics

import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.data.models.BatteryHealth
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.ThermalLevel
import com.privatefix.app.domain.DeviceHealthEvaluator
import com.privatefix.app.domain.estimateFullChargeCapacityMah
import java.util.Locale
import kotlin.math.roundToInt

class DiagnosticEngine(private val thresholds: DiagnosticThresholds = DiagnosticThresholds()) {

    fun evaluateOne(snapshot: AuditSnapshot, checkId: String): DiagnosticCheck? =
        evaluate(snapshot).firstOrNull { it.id == checkId }

    fun evaluate(snapshot: AuditSnapshot, category: CheckCategory): List<DiagnosticCheck> =
        evaluate(snapshot, setOf(category))

    fun evaluate(snapshot: AuditSnapshot, profile: AuditProfile): List<DiagnosticCheck> =
        evaluate(snapshot, profile.categories)

    fun evaluate(
        snapshot: AuditSnapshot,
        categories: Set<CheckCategory> = CheckCategory.entries.toSet(),
    ): List<DiagnosticCheck> {
        val checks = mutableListOf<DiagnosticCheck>()
        if (CheckCategory.BATTERY in categories) checks += batteryChecks(snapshot)
        if (CheckCategory.THERMAL in categories) checks += thermalChecks(snapshot)
        if (CheckCategory.STORAGE in categories) checks += storageChecks(snapshot)
        if (CheckCategory.DEVICE in categories) checks += deviceChecks(snapshot)
        if (CheckCategory.SECURITY in categories) checks += securityChecks(snapshot)
        if (CheckCategory.NETWORK in categories) checks += networkChecks(snapshot)
        if (CheckCategory.APPLICATIONS in categories) checks += appChecks(snapshot)
        if (CheckCategory.MEDIA in categories) checks += mediaChecks(snapshot)
        if (CheckCategory.SENSORS in categories) checks += sensorChecks(snapshot)
        if (CheckCategory.PERFORMANCE in categories) checks += performanceChecks(snapshot)
        return checks
    }

    private fun batteryChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val battery = snapshot.battery
        val checks = mutableListOf<DiagnosticCheck>()

        checks += check(
            id = "battery.level",
            category = CheckCategory.BATTERY,
            name = "Charge level",
            status = if (battery?.percentage == null) CheckStatus.UNKNOWN else CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.HIGH,
            evidence = battery?.percentage?.let { "$it%" } ?: "Charge level not reported",
            expected = null,
            explanation = "Charge level is a live reading, not a health measurement.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val temperature = battery?.temperatureCelsius
        checks += check(
            id = "battery.temperature",
            category = CheckCategory.BATTERY,
            name = "Battery temperature",
            status = when {
                temperature == null -> CheckStatus.UNKNOWN
                temperature >= thresholds.batteryTemperatureCriticalC.toDouble() ->
                    CheckStatus.CRITICAL

                temperature >= thresholds.batteryTemperatureWarningC.toDouble() ->
                    CheckStatus.WARNING

                else -> CheckStatus.HEALTHY
            },
            severity = when {
                temperature == null -> CheckSeverity.INFO
                temperature >= thresholds.batteryTemperatureCriticalC.toDouble() ->
                    CheckSeverity.CRITICAL

                temperature >= thresholds.batteryTemperatureWarningC.toDouble() ->
                    CheckSeverity.MEDIUM

                else -> CheckSeverity.INFO
            },
            confidence = CheckConfidence.HIGH,
            evidence = temperature?.let { formatTemperature(it) } ?: "Not reported",
            expected = "Advisory thresholds: ${thresholds.batteryTemperatureWarningC} °C warning, ${thresholds.batteryTemperatureCriticalC} °C critical",
            threshold = "Warning ≥ ${thresholds.batteryTemperatureWarningC} °C · Critical ≥ ${thresholds.batteryTemperatureCriticalC} °C (defaults ${DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_WARNING_C}/${DiagnosticThresholds.DEFAULT_BATTERY_TEMPERATURE_CRITICAL_C} °C)",
            limitation = "Battery sensor only. CPU/SoC temperature is not exposed to ordinary apps.",
            explanation = "This is the battery sensor, not CPU/SoC temperature. User-configured thresholds are advisory only.",
            recommendation = if (temperature != null &&
                temperature >= thresholds.batteryTemperatureWarningC.toDouble()
            ) {
                "Reduce demanding use and keep the device ventilated."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val health = battery?.health
        checks += check(
            id = "battery.health_code",
            category = CheckCategory.BATTERY,
            name = "Reported battery health",
            status = when (health) {
                null, BatteryHealth.UNKNOWN -> CheckStatus.UNKNOWN
                BatteryHealth.GOOD -> CheckStatus.HEALTHY
                BatteryHealth.OVERHEATING, BatteryHealth.DEAD, BatteryHealth.OVER_VOLTAGE,
                BatteryHealth.FAILURE -> CheckStatus.WARNING

                BatteryHealth.COLD -> CheckStatus.INFORMATIONAL
            },
            severity = when (health) {
                BatteryHealth.OVERHEATING, BatteryHealth.DEAD, BatteryHealth.FAILURE ->
                    CheckSeverity.HIGH

                BatteryHealth.OVER_VOLTAGE -> CheckSeverity.MEDIUM
                else -> CheckSeverity.INFO
            },
            confidence = CheckConfidence.MEDIUM,
            evidence = health?.name?.lowercase(Locale.US)?.replace('_', ' ') ?: "Unknown",
            expected = "Android health code, not a capacity measurement",
            limitation = "Coarse platform code. It is not a capacity percentage or remaining-life estimate.",
            explanation = "Android reports a coarse health code. It is not a battery capacity percentage or remaining-life estimate.",
            recommendation = if (health != null && health != BatteryHealth.GOOD &&
                health != BatteryHealth.UNKNOWN
            ) {
                "Have the battery checked by an authorized service center if the warning persists."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "battery.current",
            category = CheckCategory.BATTERY,
            name = "Current and power telemetry",
            status = if (battery?.currentMicroAmps == null) CheckStatus.UNKNOWN else CheckStatus.HEALTHY,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.MEDIUM,
            evidence = battery?.currentMicroAmps?.let { "${it / 1000} mA reported" }
                ?: "Instantaneous current not reported",
            expected = "Vendor support for BATTERY_PROPERTY_CURRENT_NOW",
            explanation = "Power is derived as voltage × current magnitude. It is instantaneous power, not metered energy.",
            recommendation = if (battery?.currentMicroAmps == null) {
                "Use the charge-percentage trend; do not estimate wattage."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val estimatedCapacity = estimateFullChargeCapacityMah(battery)
        checks += check(
            id = "battery.capacity",
            category = CheckCategory.BATTERY,
            name = "Full-charge capacity estimate",
            status = if (estimatedCapacity == null) CheckStatus.UNKNOWN else CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.LOW,
            evidence = estimatedCapacity?.let {
                String.format(Locale.US, "≈ %.0f mAh from charge counter", it)
            } ?: "Charge counter unavailable or implausible",
            expected = "Design capacity is not exposed by public Android APIs",
            limitation = "Coulomb-counter estimate only. Design capacity and degradation are not exposed.",
            explanation = "An estimate from the coulomb counter is not design capacity and cannot prove degradation.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        return checks
    }

    private fun thermalChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val thermal = snapshot.thermal
        return listOf(
            check(
                id = "thermal.platform_status",
                category = CheckCategory.THERMAL,
                name = "Platform thermal status",
                status = when (thermal?.severity) {
                    null, DiagnosticStatus.NOT_AVAILABLE -> CheckStatus.UNKNOWN
                    DiagnosticStatus.NORMAL -> CheckStatus.HEALTHY
                    DiagnosticStatus.WARNING -> CheckStatus.WARNING
                    DiagnosticStatus.CRITICAL -> CheckStatus.CRITICAL
                },
                severity = when (thermal?.severity) {
                    DiagnosticStatus.WARNING -> CheckSeverity.MEDIUM
                    DiagnosticStatus.CRITICAL -> CheckSeverity.CRITICAL
                    else -> CheckSeverity.INFO
                },
                confidence = CheckConfidence.MEDIUM,
                evidence = thermal?.level?.name?.lowercase(Locale.US) ?: "Unsupported",
                expected = "PowerManager thermal API, Android 10+",
                limitation = "Platform throttling state, not a temperature. Requires Android 10+ and an OEM implementation.",
                explanation = "This is a platform throttling state, not a temperature. No CPU/SoC temperature is exposed.",
                recommendation = if (thermal?.level == ThermalLevel.ELEVATED ||
                    thermal?.level == ThermalLevel.SEVERE ||
                    thermal?.level == ThermalLevel.CRITICAL
                ) {
                    "Close demanding apps and let the device cool."
                } else {
                    null
                },
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
        )
    }

    private fun storageChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val internal = snapshot.storage?.internal
        val freePercent = internal?.let { (it.availableFraction * 100).roundToInt() }
        val storageStatus = snapshot.storage?.let { storage ->
            val volume = storage.internal ?: return@let null
            when {
                volume.totalBytes <= 0L -> null
                volume.availableFraction < thresholds.storageCriticalPercentFree / 100f ->
                    CheckStatus.CRITICAL

                volume.availableFraction < thresholds.storageWarningPercentFree / 100f ->
                    CheckStatus.WARNING

                else -> CheckStatus.HEALTHY
            }
        } ?: CheckStatus.UNKNOWN

        val checks = mutableListOf(
            check(
                id = "storage.internal.free",
                category = CheckCategory.STORAGE,
                name = "Internal storage headroom",
                status = storageStatus,
                severity = when (storageStatus) {
                    CheckStatus.CRITICAL -> CheckSeverity.CRITICAL
                    CheckStatus.WARNING -> CheckSeverity.MEDIUM
                    else -> CheckSeverity.INFO
                },
                confidence = CheckConfidence.HIGH,
                evidence = internal?.let {
                    "${formatBytes(it.availableBytes)} free of ${formatBytes(it.totalBytes)} (${freePercent}%)"
                } ?: "Storage unavailable",
                expected = "Advisory: keep at least ${thresholds.storageWarningPercentFree}% free (${thresholds.storageCriticalPercentFree}% critical)",
                threshold = "Warning < ${thresholds.storageWarningPercentFree}% free · Critical < ${thresholds.storageCriticalPercentFree}% free (defaults ${DiagnosticThresholds.DEFAULT_STORAGE_WARNING_PERCENT_FREE}/${DiagnosticThresholds.DEFAULT_STORAGE_CRITICAL_PERCENT_FREE}%)",
                limitation = "Aggregate StatFs values. Reserved blocks and OEM formatting can shift usable space.",
                explanation = "StatFs reports aggregate volume space. Android may reserve additional blocks. Thresholds are user-configurable advisories.",
                recommendation = if (storageStatus == CheckStatus.WARNING ||
                    storageStatus == CheckStatus.CRITICAL
                ) {
                    "Review large downloads and temporary files in Storage Care."
                } else {
                    null
                },
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
        )

        val external = snapshot.storage?.externalVolumes.orEmpty()
        checks += check(
            id = "storage.external",
            category = CheckCategory.STORAGE,
            name = "Removable storage",
            status = if (external.isEmpty()) CheckStatus.INFORMATIONAL else CheckStatus.HEALTHY,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.HIGH,
            evidence = if (external.isEmpty()) {
                "No removable volume detected"
            } else {
                external.joinToString { volume ->
                    "${volume.label}: ${formatBytes(volume.space.availableBytes)} free"
                }
            },
            expected = null,
            explanation = "Only volumes exposed to the app are listed. An absent SD card is not a failure.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val sdTests = snapshot.sdCardTests
        if (sdTests.isEmpty()) {
            checks += check(
                id = "storage.sd_card.test",
                category = CheckCategory.STORAGE,
                name = "SD card read/write test",
                status = CheckStatus.INFORMATIONAL,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.MEDIUM,
                evidence = "No removable card detected; no write test was attempted",
                expected = null,
                explanation = "The app writes a small temporary sample only inside its own directory on a mounted SD card.",
                recommendation = null,
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            )
        } else {
            sdTests.forEachIndexed { index, result ->
                checks += check(
                    id = "storage.sd_card.test.$index",
                    category = CheckCategory.STORAGE,
                    name = "${result.label} read/write test",
                    status = if (result.verified) CheckStatus.HEALTHY else CheckStatus.WARNING,
                    severity = if (result.verified) CheckSeverity.INFO else CheckSeverity.MEDIUM,
                    confidence = CheckConfidence.MEDIUM,
                    evidence = if (result.verified) {
                        buildString {
                            append("Read/write verified")
                            result.writeMegabytesPerSecond?.let {
                                append(String.format(Locale.US, " · %.1f MB/s write", it))
                            }
                            result.readMegabytesPerSecond?.let {
                                append(String.format(Locale.US, " · %.1f MB/s read", it))
                            }
                            if (result.totalBytes > 0) {
                                append(" · ${formatBytes(result.availableBytes)} free")
                            }
                        }
                    } else {
                        result.error ?: "Read/write test failed"
                    },
                    expected = "A small write/read-back sample inside the app's SD directory",
                    limitation = "Small app-directory sample, not a full-card scan or a surface test.",
                    explanation = "This is a sample test, not a full surface scan. It does not write to your shared files.",
                    recommendation = if (result.verified) {
                        null
                    } else {
                        "Re-seat the card, back up important data and check the card in another device."
                    },
                    availability = CheckAvailability.PUBLIC_API,
                    timestamp = snapshot.collectedAtMillis,
                )
            }
        }

        return checks
    }

    private fun deviceChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val device = snapshot.device
        val patchAge = snapshot.security?.patchAgeDays
        return listOf(
            check(
                id = "device.android_version",
                category = CheckCategory.DEVICE,
                name = "Android version",
                status = CheckStatus.INFORMATIONAL,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.HIGH,
                evidence = device?.let { "Android ${it.androidVersion} (API ${it.sdkInt})" }
                    ?: "Unknown",
                expected = null,
                explanation = "A device running an older Android release may miss platform fixes.",
                recommendation = null,
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
            check(
                id = "device.security_patch",
                category = CheckCategory.DEVICE,
                name = "Security patch level",
                status = when {
                    patchAge == null -> CheckStatus.UNKNOWN
                    patchAge > thresholds.securityPatchWarningDays.toLong() -> CheckStatus.WARNING
                    else -> CheckStatus.HEALTHY
                },
                severity = if (patchAge != null && patchAge > thresholds.securityPatchWarningDays.toLong()) {
                    CheckSeverity.MEDIUM
                } else {
                    CheckSeverity.INFO
                },
                confidence = CheckConfidence.MEDIUM,
                evidence = snapshot.security?.securityPatch?.let { patch ->
                    patchAge?.let { "$patch ($it days old)" } ?: patch
                } ?: "Not reported",
                expected = "Vendor patch age within ${thresholds.securityPatchWarningDays} days; cadence varies",
                threshold = "Warning when patch age > ${thresholds.securityPatchWarningDays} days (default ${DiagnosticThresholds.DEFAULT_SECURITY_PATCH_WARNING_DAYS} days)",
                limitation = "Patch age uses the device clock. Vendor patch cadence varies and this is not a compliance assertion.",
                explanation = "Patch age is measured against this device's clock. Vendor patch cadence varies; this is not a compliance assertion.",
                recommendation = if (patchAge != null && patchAge > thresholds.securityPatchWarningDays.toLong()) {
                    "Check the vendor update settings for security updates."
                } else {
                    null
                },
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
        )
    }


    private fun securityChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val security = snapshot.security ?: return emptyList()
        val checks = mutableListOf<DiagnosticCheck>()

        checks += check(
            id = "security.adb",
            category = CheckCategory.SECURITY,
            name = "USB debugging",
            status = when (security.adbEnabled) {
                true -> CheckStatus.WARNING
                false -> CheckStatus.HEALTHY
                null -> CheckStatus.UNKNOWN
            },
            severity = CheckSeverity.MEDIUM,
            confidence = CheckConfidence.MEDIUM,
            evidence = when (security.adbEnabled) {
                true -> "Enabled"
                false -> "Disabled"
                null -> "Not readable"
            },
            expected = "Disabled when not developing",
            explanation = "USB debugging is a developer feature, not evidence of compromise. It increases risk if an untrusted host is connected.",
            recommendation = if (security.adbEnabled == true) {
                "Turn off Developer options → USB debugging when not testing."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.developer_options",
            category = CheckCategory.SECURITY,
            name = "Developer options",
            status = when (security.developerOptionsEnabled) {
                true -> CheckStatus.INFORMATIONAL
                false -> CheckStatus.HEALTHY
                null -> CheckStatus.UNKNOWN
            },
            severity = CheckSeverity.LOW,
            confidence = CheckConfidence.MEDIUM,
            evidence = when (security.developerOptionsEnabled) {
                true -> "Enabled"
                false -> "Disabled"
                null -> "Not readable"
            },
            expected = null,
            explanation = "Developer options expose debugging and diagnostic controls. Their state may not be readable on all builds.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.accessibility",
            category = CheckCategory.SECURITY,
            name = "Accessibility services",
            status = if (security.accessibilityServices.isEmpty()) {
                CheckStatus.HEALTHY
            } else {
                CheckStatus.INFORMATIONAL
            },
            severity = CheckSeverity.MEDIUM,
            confidence = CheckConfidence.HIGH,
            evidence = if (security.accessibilityServices.isEmpty()) {
                "None enabled"
            } else {
                security.accessibilityServices.joinToString()
            },
            expected = "Only services you intentionally enabled",
            explanation = "Accessibility services can observe screen content. Enabled services are listed, not judged.",
            recommendation = if (security.accessibilityServices.isNotEmpty()) {
                "Review unfamiliar services in Settings → Accessibility."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.notification_listeners",
            category = CheckCategory.SECURITY,
            name = "Notification listeners",
            status = if (security.notificationListeners.isEmpty()) {
                CheckStatus.HEALTHY
            } else {
                CheckStatus.INFORMATIONAL
            },
            severity = CheckSeverity.MEDIUM,
            confidence = CheckConfidence.HIGH,
            evidence = if (security.notificationListeners.isEmpty()) {
                "None enabled"
            } else {
                security.notificationListeners.joinToString()
            },
            expected = "Only services you intentionally enabled",
            explanation = "Notification listeners can read notifications. Enabled packages are listed, not judged malicious.",
            recommendation = if (security.notificationListeners.isNotEmpty()) {
                "Review notification access in Settings → Apps → Special access."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.device_admins",
            category = CheckCategory.SECURITY,
            name = "Device administrators",
            status = if (security.deviceAdminPackages.isEmpty()) {
                CheckStatus.HEALTHY
            } else {
                CheckStatus.INFORMATIONAL
            },
            severity = CheckSeverity.MEDIUM,
            confidence = CheckConfidence.HIGH,
            evidence = if (security.deviceAdminPackages.isEmpty()) {
                "None active"
            } else {
                security.deviceAdminPackages.joinToString()
            },
            expected = "Only apps you trust",
            explanation = "Device administrators can enforce policies. The list is informational.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.overlay",
            category = CheckCategory.SECURITY,
            name = "Apps requesting overlay permission",
            status = if (security.overlayRequesterPackages.isEmpty()) {
                CheckStatus.HEALTHY
            } else {
                CheckStatus.INFORMATIONAL
            },
            severity = CheckSeverity.LOW,
            confidence = CheckConfidence.MEDIUM,
            evidence = if (security.overlayRequesterPackages.isEmpty()) {
                "None"
            } else {
                security.overlayRequesterPackages.take(10).joinToString() +
                    if (security.overlayRequesterPackages.size > 10) " (+more)" else ""
            },
            expected = "Requested permission is not the same as granted permission",
            explanation = "Only the request is visible to an ordinary app; review actual grants in Settings.",
            recommendation = if (security.overlayRequesterPackages.isNotEmpty()) {
                "Check Settings → Apps → Special access → Display over other apps."
            } else {
                null
            },
            availability = CheckAvailability.SPECIAL_ACCESS,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.user_certificates",
            category = CheckCategory.SECURITY,
            name = "User-installed certificates",
            status = CheckStatus.UNKNOWN,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.LOW,
            evidence = "Not exposed",
            expected = null,
            explanation = security.userCertificatesNote,
            recommendation = null,
            availability = CheckAvailability.UNAVAILABLE,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.unknown_sources",
            category = CheckCategory.SECURITY,
            name = "Unknown-source installation policy",
            status = CheckStatus.UNKNOWN,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.LOW,
            evidence = "Per-app install permission not inspected",
            expected = null,
            explanation = "Android scopes unknown-app installation access per package; ordinary apps cannot reliably inspect every package grant. Review Settings → Apps → Special app access → Install unknown apps.",
            recommendation = null,
            availability = CheckAvailability.UNAVAILABLE,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "security.play_protect",
            category = CheckCategory.SECURITY,
            name = "Play Protect",
            status = CheckStatus.UNKNOWN,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.LOW,
            evidence = "Not exposed",
            expected = null,
            explanation = security.playProtectNote,
            recommendation = null,
            availability = CheckAvailability.UNAVAILABLE,
            timestamp = snapshot.collectedAtMillis,
        )

        return checks
    }

    private fun networkChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val network = snapshot.network ?: return emptyList()
        val checks = mutableListOf<DiagnosticCheck>()

        checks += check(
            id = "network.connected",
            category = CheckCategory.NETWORK,
            name = "Network connectivity",
            status = if (network.connected) CheckStatus.HEALTHY else CheckStatus.WARNING,
            severity = if (network.connected) CheckSeverity.INFO else CheckSeverity.LOW,
            confidence = CheckConfidence.HIGH,
            evidence = if (network.connected) {
                network.transports.joinToString().ifBlank { "Connected" } +
                    (network.interfaceName?.let { " · $it" } ?: "")
            } else {
                "No active network"
            },
            expected = null,
            explanation = "Connectivity is read from ConnectivityManager. No destination monitoring is performed.",
            limitation = "Passive platform state only. No ping, DNS probe or traffic monitoring is performed.",
            recommendation = if (!network.connected) "Check Wi-Fi or mobile data." else null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "network.validated",
            category = CheckCategory.NETWORK,
            name = "Internet validation",
            status = when (network.validated) {
                true -> CheckStatus.HEALTHY
                false -> CheckStatus.WARNING
                null -> CheckStatus.UNKNOWN
            },
            severity = if (network.validated == false) CheckSeverity.LOW else CheckSeverity.INFO,
            confidence = CheckConfidence.MEDIUM,
            evidence = when (network.validated) {
                true -> "Validated by Android"
                false -> "Not validated"
                null -> "Not reported"
            },
            expected = "Validated when internet access is expected",
            limitation = "A platform validation signal, not proof that every destination is reachable.",
            explanation = "Android's validation check does not prove every service is reachable.",
            recommendation = if (network.validated == false) {
                "Toggle the connection or check captive-portal prompts."
            } else {
                null
            },
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "network.metered",
            category = CheckCategory.NETWORK,
            name = "Metered connection",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.HIGH,
            evidence = when (network.metered) {
                true -> "Metered"
                false -> "Not metered"
                null -> "Not reported"
            },
            expected = null,
            explanation = "Metered status is advisory; no usage per app is collected.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "network.private_dns",
            category = CheckCategory.NETWORK,
            name = "Private DNS",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.MEDIUM,
            evidence = when {
                network.privateDnsActive == true ->
                    network.privateDnsHost ?: "Enabled"

                network.privateDnsActive == false -> "Disabled"
                else -> "Not reported"
            },
            expected = null,
            explanation = "Private DNS mode is read from LinkProperties where the platform exposes it.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "network.proxy",
            category = CheckCategory.NETWORK,
            name = "HTTP proxy",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.MEDIUM,
            evidence = network.proxy ?: "Not reported",
            expected = null,
            explanation = "A proxy can be legitimate. It is listed for visibility.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "network.per_app_usage",
            category = CheckCategory.NETWORK,
            name = "Per-application network usage",
            status = CheckStatus.UNKNOWN,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.LOW,
            evidence = "Not available",
            expected = null,
            explanation = "Per-app network statistics require special usage access and are not collected here. Destination-level traffic monitoring would require a VPN service, which this app does not request.",
            limitation = "Requires usage access or a VPN service. Neither is requested, so no usage values are reported.",
            recommendation = null,
            availability = CheckAvailability.SPECIAL_ACCESS,
            timestamp = snapshot.collectedAtMillis,
        )

        return checks
    }

    private fun appChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val apps = snapshot.apps
        val checks = mutableListOf<DiagnosticCheck>()

        checks += check(
            id = "apps.installed",
            category = CheckCategory.APPLICATIONS,
            name = "Installed applications",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.HIGH,
            evidence = "${apps.size} packages visible to the app",
            expected = null,
            explanation = "Package visibility can be limited by the platform or the app's query configuration.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val withSensitive = apps.filter { it.sensitivePermissions.isNotEmpty() }
        checks += check(
            id = "apps.sensitive_permissions",
            category = CheckCategory.APPLICATIONS,
            name = "Sensitive permission requests",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.LOW,
            confidence = CheckConfidence.MEDIUM,
            evidence = "${withSensitive.size} apps request at least one sensitive permission",
            expected = "Permission requests are not grants",
            explanation = "A requested permission does not mean it is granted, and it is not evidence of malicious behaviour.",
            recommendation = "Review the Applications screen for context.",
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val oldTargetApps = apps.filter { it.targetSdk < 30 }
        checks += check(
            id = "apps.old_target",
            category = CheckCategory.APPLICATIONS,
            name = "Older target SDK applications",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.LOW,
            confidence = CheckConfidence.HIGH,
            evidence = "${oldTargetApps.size} apps target SDK below 30",
            expected = "Recent target SDK where the developer supports it",
            explanation = "An older target SDK is a compatibility signal, not proof of maliciousness.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        val sideloaded = apps.filter { item ->
            item.installer.isNullOrBlank() && !item.isSystem
        }
        checks += check(
            id = "apps.sideloaded",
            category = CheckCategory.APPLICATIONS,
            name = "Apps without a visible installer",
            status = CheckStatus.INFORMATIONAL,
            severity = CheckSeverity.LOW,
            confidence = CheckConfidence.LOW,
            evidence = "${sideloaded.size} user apps have no install source or the source is hidden",
            expected = null,
            explanation = "Sideloading is a legitimate choice. The app does not label sideloaded software as malicious.",
            recommendation = null,
            availability = CheckAvailability.PUBLIC_API,
            timestamp = snapshot.collectedAtMillis,
        )

        checks += check(
            id = "apps.signature_consistency",
            category = CheckCategory.APPLICATIONS,
            name = "Signing consistency",
            status = CheckStatus.UNKNOWN,
            severity = CheckSeverity.INFO,
            confidence = CheckConfidence.LOW,
            evidence = "Signing certificates are readable, but there is no trusted reference per package",
            expected = null,
            explanation = "The app can show signing certificate hashes but cannot decide whether an arbitrary third-party signature is legitimate.",
            limitation = "Signing hashes alone have no trusted reference per package. Legitimacy is not asserted.",
            recommendation = null,
            availability = CheckAvailability.UNAVAILABLE,
            timestamp = snapshot.collectedAtMillis,
        )

        return checks
    }

    private fun mediaChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val media = snapshot.media ?: return emptyList()
        return listOf(
            check(
                id = "media.provider",
                category = CheckCategory.MEDIA,
                name = "MediaProvider package",
                status = if (media.providerPackage != null) CheckStatus.HEALTHY else CheckStatus.WARNING,
                severity = if (media.providerPackage != null) CheckSeverity.INFO else CheckSeverity.MEDIUM,
                confidence = CheckConfidence.HIGH,
                evidence = media.providerPackage?.let {
                    "$it ${media.providerVersion ?: ""}".trim()
                } ?: "Not found",
                expected = "MediaProvider present and enabled",
                explanation = "The package is visible, but its private database and unrestricted CPU/log data are not accessible.",
                recommendation = null,
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
            check(
                id = "media.scan_observability",
                category = CheckCategory.MEDIA,
                name = "Repeated media scanning",
                status = CheckStatus.UNKNOWN,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.LOW,
                evidence = "Not observable from a normal app",
                expected = null,
                explanation = "MediaProvider internals and protected logs are not exposed. Use the ADB commands shown in the Media card to inspect scanning.",
                limitation = "Protected MediaProvider logs and internals are not readable by an ordinary app.",
                recommendation = "Optional ADB-assisted check: ${media.adbCommands.joinToString(" · ")}",
                availability = CheckAvailability.ADB_ASSISTED,
                timestamp = snapshot.collectedAtMillis,
            ),
            check(
                id = "media.nomedia",
                category = CheckCategory.MEDIA,
                name = ".nomedia placement",
                status = CheckStatus.UNKNOWN,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.LOW,
                evidence = "Requires a user-selected folder",
                expected = null,
                explanation = "A .nomedia file can exclude a folder from normal MediaStore indexing, but apps can still request explicit scans. Use Storage Care to inspect a granted folder.",
                recommendation = null,
                availability = CheckAvailability.SPECIAL_ACCESS,
                timestamp = snapshot.collectedAtMillis,
            ),
        )
    }

    private fun sensorChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val sensors = snapshot.sensors
        val hasProximity = sensors.any { it.stringType.contains("proximity") }
        val hasLight = sensors.any { it.stringType.contains("light") }
        return listOf(
            check(
                id = "sensors.available",
                category = CheckCategory.SENSORS,
                name = "Sensor inventory",
                status = if (sensors.isEmpty()) CheckStatus.UNKNOWN else CheckStatus.HEALTHY,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.HIGH,
                evidence = "${sensors.size} sensors reported by SensorManager",
                expected = null,
                explanation = "Metadata is reported. Missing optional sensors are not hardware failures.",
                limitation = "Inventory metadata only. The audit does not activate or sample sensors.",
                recommendation = null,
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
            check(
                id = "sensors.common",
                category = CheckCategory.SENSORS,
                name = "Common sensors",
                status = CheckStatus.INFORMATIONAL,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.HIGH,
                evidence = "Proximity: ${if (hasProximity) "present" else "not reported"} · Light: ${if (hasLight) "present" else "not reported"}",
                expected = null,
                explanation = "Absence of an optional sensor is normal on many devices.",
                recommendation = null,
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
        )
    }

    private fun performanceChecks(snapshot: AuditSnapshot): List<DiagnosticCheck> {
        val monitor = snapshot.deviceMonitor ?: return emptyList()
        val ramFraction = if (monitor.totalRamBytes > 0) {
            monitor.availableRamBytes.toFloat() / monitor.totalRamBytes
        } else {
            1f
        }
        val ramPercent = (ramFraction * 100).roundToInt()

        return listOf(
            check(
                id = "performance.ram",
                category = CheckCategory.PERFORMANCE,
                name = "Available RAM",
                status = when {
                    monitor.lowMemory -> CheckStatus.WARNING
                    ramFraction < 0.10f -> CheckStatus.WARNING
                    else -> CheckStatus.HEALTHY
                },
                severity = if (monitor.lowMemory || ramFraction < 0.10f) {
                    CheckSeverity.MEDIUM
                } else {
                    CheckSeverity.INFO
                },
                confidence = CheckConfidence.MEDIUM,
                evidence = "${formatBytes(monitor.availableRamBytes)} available (${ramPercent}%)" +
                    if (monitor.lowMemory) " · low-memory state" else "",
                expected = "Android memory pressure can vary with recent use",
                threshold = "Warning when the low-memory flag is set or available RAM < 10%",
                limitation = "Device-wide snapshot only. No per-app or per-process memory breakdown is collected.",
                explanation = "This is a device-wide memory snapshot. Per-process CPU statistics are not available.",
                recommendation = if (monitor.lowMemory || ramFraction < 0.10f) {
                    "Close unused apps and retry."
                } else {
                    null
                },
                availability = CheckAvailability.PUBLIC_API,
                timestamp = snapshot.collectedAtMillis,
            ),
            check(
                id = "performance.cpu",
                category = CheckCategory.PERFORMANCE,
                name = "CPU statistics",
                status = CheckStatus.UNKNOWN,
                severity = CheckSeverity.INFO,
                confidence = CheckConfidence.LOW,
                evidence = "${monitor.processors} logical processors · ${monitor.abis.joinToString()}",
                expected = null,
                explanation = "Android does not expose reliable per-process CPU usage to ordinary apps. No CPU temperature is invented.",
                limitation = "CPU utilization and temperature are unavailable. Processor metadata is not a utilization reading.",
                recommendation = null,
                availability = CheckAvailability.UNAVAILABLE,
                timestamp = snapshot.collectedAtMillis,
            ),
        )
    }

    private fun check(
        id: String,
        category: CheckCategory,
        name: String,
        status: CheckStatus,
        severity: CheckSeverity,
        confidence: CheckConfidence,
        evidence: String,
        expected: String?,
        explanation: String,
        recommendation: String?,
        availability: CheckAvailability,
        timestamp: Long,
        threshold: String? = null,
        limitation: String? = null,
    ) = DiagnosticCheck(
        id = id,
        category = category,
        name = name,
        status = status,
        severity = severity,
        confidence = confidence,
        evidence = evidence,
        expected = expected,
        explanation = explanation,
        recommendation = recommendation,
        availability = availability,
        timestampMillis = timestamp,
        threshold = threshold,
        limitation = limitation ?: defaultCheckLimitation(availability),
    )
}
