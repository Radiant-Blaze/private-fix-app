package com.privatefix.app.domain.diagnostics

enum class CheckStatus {
    HEALTHY,
    INFORMATIONAL,
    WARNING,
    CRITICAL,
    UNKNOWN,
}

enum class CheckSeverity {
    INFO,
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
}

enum class CheckConfidence {
    LOW,
    MEDIUM,
    HIGH,
}

enum class CheckCategory(val label: String) {
    BATTERY("Battery"),
    THERMAL("Thermal"),
    STORAGE("Storage"),
    DEVICE("Device"),
    SECURITY("Security"),
    NETWORK("Network"),
    APPLICATIONS("Applications"),
    MEDIA("Media"),
    SENSORS("Sensors"),
    PERFORMANCE("Performance"),
}

enum class CheckAvailability(val label: String) {
    PUBLIC_API("Public Android API"),
    SPECIAL_ACCESS("Requires user-granted special access"),
    ADB_ASSISTED("ADB-assisted diagnostics"),
    UNAVAILABLE("Not accessible to an ordinary app"),
}

/**
 * A single inspection finding. [threshold] is the advisory rule that produced the
 * status, when one exists; [limitation] states what the check cannot observe. Both
 * are shown to the user instead of hiding unavailable evidence.
 */
data class DiagnosticCheck(
    val id: String,
    val category: CheckCategory,
    val name: String,
    val status: CheckStatus,
    val severity: CheckSeverity,
    val confidence: CheckConfidence,
    val evidence: String,
    val expected: String?,
    val explanation: String,
    val recommendation: String?,
    val availability: CheckAvailability,
    val timestampMillis: Long,
    val threshold: String? = null,
    val limitation: String? = null,
)

/** Audit scopes offered to the user. Estimates are advisory, not measurements. */
enum class AuditProfile(
    val label: String,
    val summary: String,
    val estimatedDuration: String,
    val categories: Set<CheckCategory>,
) {
    QUICK(
        label = "Quick",
        summary = "Shared device snapshot with battery, thermal, storage, device, security, network and memory checks. Applications, media and sensors are left unchecked and stay unavailable, never healthy.",
        estimatedDuration = "≈ 10 s",
        categories = setOf(
            CheckCategory.BATTERY,
            CheckCategory.THERMAL,
            CheckCategory.STORAGE,
            CheckCategory.DEVICE,
            CheckCategory.SECURITY,
            CheckCategory.NETWORK,
            CheckCategory.PERFORMANCE,
        ),
    ),
    FULL(
        label = "Full",
        summary = "Every inspection area, including applications, media and sensors.",
        estimatedDuration = "≈ 10–25 s",
        categories = CheckCategory.entries.toSet(),
    ),
    DEEP(
        label = "Deep",
        summary = "Full audit plus a bounded storage I/O latency benchmark.",
        estimatedDuration = "≈ 25–60 s",
        categories = CheckCategory.entries.toSet(),
    ),
    ;

    val includesStorageBenchmark: Boolean
        get() = this == DEEP
}

/** One observed platform thermal state. This is a throttling state, not a temperature. */
data class ThermalHistoryEntry(
    val timestampMillis: Long,
    val level: com.privatefix.app.data.models.ThermalLevel,
    val severity: com.privatefix.app.data.models.DiagnosticStatus,
    val isSupported: Boolean,
)

/** One device-wide memory reading used for the pressure trend. */
data class RamPressureSample(
    val timestampMillis: Long,
    val availableBytes: Long,
    val totalBytes: Long,
    val lowMemory: Boolean,
    val thresholdBytes: Long,
) {
    val usedPercent: Int
        get() = if (totalBytes > 0L) {
            (((totalBytes - availableBytes).coerceAtLeast(0L)) * 100 / totalBytes).toInt()
        } else {
            0
        }

    val availablePercent: Int
        get() = if (totalBytes > 0L) {
            (availableBytes.coerceAtLeast(0L) * 100 / totalBytes).toInt()
        } else {
            0
        }
}

/** Passive connectivity observation. No probe, DNS lookup or traffic inspection occurs. */
data class ConnectivityTransportEntry(
    val timestampMillis: Long,
    val transports: List<String>,
    val validated: Boolean?,
    val metered: Boolean?,
    val vpnActive: Boolean,
    val cause: String,
)

/** Result of the bounded app-cache storage benchmark. Missing values stay null. */
data class StorageIoBenchmark(
    val medianWriteMillis: Double?,
    val medianReadMillis: Double?,
    val writeMegabytesPerSecond: Double?,
    val readMegabytesPerSecond: Double?,
    val sampleBytes: Int,
    val iterations: Int,
    val completedAtMillis: Long,
    val error: String? = null,
) {
    val succeeded: Boolean
        get() = error == null && medianWriteMillis != null && medianReadMillis != null
}

/** Persisted progress of an interrupted audit that can be resumed later. */
data class PartialAuditState(
    val reportId: Long,
    val startedAtMillis: Long,
    val profile: AuditProfile,
    val completedCategories: Set<CheckCategory>,
    val checks: List<DiagnosticCheck>,
    val phase: String,
) {
    val isResumable: Boolean
        get() = phase in RESUMABLE_PHASES

    companion object {
        val RESUMABLE_PHASES = setOf("in_progress", "cancelled", "failed")
    }
}

/**
 * Baseline limitation every check carries when no check-specific text is supplied.
 * It keeps the detail view honest for informational checks.
 */
fun defaultCheckLimitation(availability: CheckAvailability): String = when (availability) {
    CheckAvailability.PUBLIC_API ->
        "Reads public Android state only. OEM implementations and timing can differ."

    CheckAvailability.SPECIAL_ACCESS ->
        "Requires user-granted special access. This app does not request that access."

    CheckAvailability.ADB_ASSISTED ->
        "Requires ADB or privileged tooling. An ordinary app cannot read this reliably."

    CheckAvailability.UNAVAILABLE ->
        "Not exposed to ordinary apps. The check stays unknown rather than guessing."
}

/** Immutable snapshot of a check finding that a user chose to acknowledge. */
data class FindingAcknowledgment(
    val checkId: String,
    val observedFingerprint: String,
    val observedStatus: CheckStatus,
    val observedEvidence: String,
    val acknowledgedAtMillis: Long,
)

enum class FindingAcknowledgmentState {
    CURRENT,
    ACKNOWLEDGED,
    CHANGED,
}

/**
 * Immutable snapshot of a check hidden from attention. Like an acknowledgment it expires
 * when the observed status or evidence changes, so a new problem cannot inherit silence.
 */
data class IgnoredFinding(
    val checkId: String,
    val observedFingerprint: String,
    val ignoredAtMillis: Long,
)

/** Captures a check as observed; ignoring never changes or deletes the check itself. */
fun ignoreFinding(check: DiagnosticCheck, ignoredAtMillis: Long): IgnoredFinding =
    IgnoredFinding(
        checkId = check.id,
        observedFingerprint = findingFingerprint(check.status, check.evidence),
        ignoredAtMillis = ignoredAtMillis,
    )

/** True while the ignored snapshot still matches the observed status and evidence. */
fun isIgnoredFinding(check: DiagnosticCheck, ignored: IgnoredFinding?): Boolean =
    ignored != null &&
        ignored.checkId == check.id &&
        ignored.observedFingerprint == findingFingerprint(check.status, check.evidence)

/** Captures a check as observed; acknowledgment never changes the check itself. */
fun acknowledgeFinding(check: DiagnosticCheck, acknowledgedAtMillis: Long): FindingAcknowledgment =
    FindingAcknowledgment(
        checkId = check.id,
        observedFingerprint = findingFingerprint(check.status, check.evidence),
        observedStatus = check.status,
        observedEvidence = check.evidence,
        acknowledgedAtMillis = acknowledgedAtMillis,
    )

/**
 * Compares the current check with its acknowledged snapshot. A changed snapshot remains visible
 * to callers as the original [DiagnosticCheck], classified as [FindingAcknowledgmentState.CHANGED].
 */
fun classifyAcknowledgment(
    check: DiagnosticCheck,
    acknowledgment: FindingAcknowledgment?,
): FindingAcknowledgmentState {
    if (acknowledgment == null || acknowledgment.checkId != check.id) {
        return FindingAcknowledgmentState.CURRENT
    }

    val fingerprint = findingFingerprint(check.status, check.evidence)
    return if (
        acknowledgment.observedFingerprint == fingerprint &&
        acknowledgment.observedStatus == check.status &&
        acknowledgment.observedEvidence == check.evidence
    ) {
        FindingAcknowledgmentState.ACKNOWLEDGED
    } else {
        FindingAcknowledgmentState.CHANGED
    }
}

private fun findingFingerprint(status: CheckStatus, evidence: String): String =
    "${status.name}:${evidence.length}:$evidence"

fun List<DiagnosticCheck>.overallStatus(): CheckStatus = when {
    any { it.status == CheckStatus.CRITICAL } -> CheckStatus.CRITICAL
    any { it.status == CheckStatus.WARNING } -> CheckStatus.WARNING
    isNotEmpty() && all { it.status == CheckStatus.UNKNOWN } -> CheckStatus.UNKNOWN
    else -> CheckStatus.HEALTHY
}
