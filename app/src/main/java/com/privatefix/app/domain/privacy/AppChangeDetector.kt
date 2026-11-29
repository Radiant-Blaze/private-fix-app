package com.privatefix.app.domain.privacy

import com.privatefix.app.data.models.AppInventoryItem

/**
 * One field that can differ between the acknowledged baseline and the current inventory.
 */
enum class AppChangeField {
    SIGNER,
    INSTALLER,
    VERSION,
    PERMISSIONS_ADDED,
    PERMISSIONS_REMOVED,
    SPECIAL_ACCESS_GRANTED,
    SPECIAL_ACCESS_REVOKED,
    SPECIAL_ACCESS_UNVERIFIED,
}

enum class AppChangeKind {
    ADDED,
    REMOVED,
    CHANGED,
}

enum class SpecialAccessKind(val label: String) {
    ACCESSIBILITY("Accessibility service"),
    NOTIFICATION_LISTENER("Notification access"),
    OVERLAY("Display over other apps"),
    DEVICE_ADMIN("Device admin"),
}

/**
 * Special access observed by the audit. Values are nullable so a collection failure
 * stays "unknown" instead of being reported as access that was revoked.
 */
data class AppSpecialAccess(
    val accessibility: Boolean? = null,
    val notificationListener: Boolean? = null,
    val overlay: Boolean? = null,
    val deviceAdmin: Boolean? = null,
) {
    fun observed(kind: SpecialAccessKind): Boolean? = when (kind) {
        SpecialAccessKind.ACCESSIBILITY -> accessibility
        SpecialAccessKind.NOTIFICATION_LISTENER -> notificationListener
        SpecialAccessKind.OVERLAY -> overlay
        SpecialAccessKind.DEVICE_ADMIN -> deviceAdmin
    }
}

/**
 * The minimum metadata needed to detect an install-level change. It deliberately holds
 * no app contents, no paths and no usage data.
 */
data class AppMetadata(
    val packageName: String,
    val label: String,
    val versionName: String? = null,
    val installer: String? = null,
    val signingSha256: String? = null,
    val sensitivePermissions: List<String> = emptyList(),
    val specialAccess: AppSpecialAccess = AppSpecialAccess(),
    val isSystem: Boolean = false,
)

fun AppInventoryItem.toAppMetadata(): AppMetadata = AppMetadata(
    packageName = packageName,
    label = label,
    versionName = versionName?.takeIf { it.isNotBlank() },
    installer = installer?.takeIf { it.isNotBlank() },
    signingSha256 = signingSha256?.takeIf { it.isNotBlank() },
    sensitivePermissions = sensitivePermissions
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted(),
    specialAccess = AppSpecialAccess(
        accessibility = hasAccessibility,
        notificationListener = hasNotificationListener,
        overlay = requestsOverlay,
        deviceAdmin = isDeviceAdmin,
    ),
    isSystem = isSystem,
)

data class AppFieldChange(
    val field: AppChangeField,
    val previous: String?,
    val current: String?,
) {
    val description: String = when (field) {
        AppChangeField.SIGNER -> "Signing certificate changed"
        AppChangeField.INSTALLER -> "Installer changed from ${previous ?: "unknown"} " +
            "to ${current ?: "unknown"}"
        AppChangeField.VERSION -> "Version changed from ${previous ?: "unknown"} " +
            "to ${current ?: "unknown"}"
        AppChangeField.PERMISSIONS_ADDED -> "New sensitive permissions: ${current.orEmpty()}"
        AppChangeField.PERMISSIONS_REMOVED -> "Sensitive permissions removed: ${previous.orEmpty()}"
        AppChangeField.SPECIAL_ACCESS_GRANTED -> "New special access: ${current.orEmpty()}"
        AppChangeField.SPECIAL_ACCESS_REVOKED -> "Special access removed: ${previous.orEmpty()}"
        AppChangeField.SPECIAL_ACCESS_UNVERIFIED -> "Special access could not be verified"
    }
}

data class AppChange(
    val packageName: String,
    val label: String,
    val kind: AppChangeKind,
    val changes: List<AppFieldChange> = emptyList(),
    /** Fields that could not be compared because one side had no metadata. */
    val unverifiedFields: List<AppChangeField> = emptyList(),
) {
    val isConfirmedChange: Boolean
        get() = kind != AppChangeKind.CHANGED || changes.isNotEmpty()

    /** Signer, installer, permission and access changes are review signals, not verdicts. */
    val isHighPriority: Boolean
        get() = kind != AppChangeKind.CHANGED || changes.any { change ->
            change.field == AppChangeField.SIGNER ||
                change.field == AppChangeField.INSTALLER ||
                change.field == AppChangeField.PERMISSIONS_ADDED ||
                change.field == AppChangeField.SPECIAL_ACCESS_GRANTED
        }

    val summary: String
        get() = when (kind) {
            AppChangeKind.ADDED -> "Newly installed since the baseline"
            AppChangeKind.REMOVED -> "No longer visible in the app inventory " +
                "(uninstalled, disabled, or outside the declared package visibility)"
            AppChangeKind.CHANGED -> if (changes.isEmpty()) {
                "No confirmed field change; some metadata was missing."
            } else {
                changes.joinToString("; ") { it.description }
            }
        }

    val unverifiedNote: String?
        get() = unverifiedFields.takeIf { it.isNotEmpty() }?.joinToString(
            prefix = "Not verified (missing metadata): ",
            separator = ", ",
        ) { field ->
            when (field) {
                AppChangeField.SIGNER -> "signing certificate"
                AppChangeField.INSTALLER -> "installer"
                AppChangeField.VERSION -> "version"
                AppChangeField.PERMISSIONS_ADDED,
                AppChangeField.PERMISSIONS_REMOVED -> "permissions"
                AppChangeField.SPECIAL_ACCESS_GRANTED,
                AppChangeField.SPECIAL_ACCESS_REVOKED,
                AppChangeField.SPECIAL_ACCESS_UNVERIFIED -> "special access"
            }
        }
}

data class AppBaseline(
    val capturedAtMillis: Long,
    val apps: List<AppMetadata>,
    /** True when the stored baseline was bounded and held fewer apps than the device. */
    val truncated: Boolean = false,
)

data class AppChangeReport(
    val baselineCapturedAtMillis: Long?,
    val evaluatedAtMillis: Long,
    val baselineAvailable: Boolean,
    val inventoryComplete: Boolean,
    val currentAppCount: Int,
    val baselineAppCount: Int,
    val changes: List<AppChange>,
    val baselineTruncated: Boolean = false,
) {
    val added: List<AppChange> get() = changes.filter { it.kind == AppChangeKind.ADDED }
    val removed: List<AppChange> get() = changes.filter { it.kind == AppChangeKind.REMOVED }
    val changed: List<AppChange> get() = changes.filter {
        it.kind == AppChangeKind.CHANGED && it.changes.isNotEmpty()
    }
    val confirmed: List<AppChange> get() = changes.filter { it.isConfirmedChange }
    val unverifiedOnly: List<AppChange> get() = changes.filter { !it.isConfirmedChange }
    val highPriority: List<AppChange> get() = confirmed.filter { it.isHighPriority }
    val requiresReview: Boolean get() = confirmed.isNotEmpty()
    val unverifiedFieldCount: Int get() = changes.sumOf { it.unverifiedFields.size }

    val summary: String
        get() = when {
            !baselineAvailable ->
                "No baseline yet. Review the current inventory and set a baseline to detect future changes."
            !inventoryComplete ->
                "App inventory could not be read completely, so removals were not reported."
            confirmed.isEmpty() && unverifiedOnly.isNotEmpty() ->
                "No confirmed app metadata change. ${unverifiedOnly.size} app(s) have fields that " +
                    "could not be compared because metadata was missing."
            changes.isEmpty() ->
                "No app metadata changed since the baseline captured " +
                    "on ${baselineCapturedAtMillis ?: 0L}."
            else -> buildString {
                append(
                    "${confirmed.size} confirmed app change(s) since the baseline: " +
                        "${added.size} added, ${removed.size} removed, ${changed.size} changed.",
                )
                if (highPriority.isNotEmpty()) {
                    append(
                        " ${highPriority.size} involve signing, installer, permissions or special access " +
                            "and are worth reviewing.",
                    )
                }
                if (unverifiedOnly.isNotEmpty()) {
                    append(" ${unverifiedOnly.size} app(s) could not be fully compared.")
                }
            }
        }
}

/**
 * Pure comparison of the acknowledged baseline with a fresh inventory.
 *
 * Rules:
 * - A field is compared only when both sides carry usable metadata. A missing value is
 *   reported as unverified and is never treated as a confirmed change.
 * - Signer and installer differences are review signals, never malware verdicts.
 * - Removals are reported only when the caller says the inventory read was complete.
 */
object AppChangeDetector {

    fun detect(
        current: List<AppMetadata>,
        baseline: AppBaseline?,
        evaluatedAtMillis: Long = System.currentTimeMillis(),
        inventoryComplete: Boolean = true,
    ): AppChangeReport {
        val normalizedCurrent = current.distinctBy { it.packageName }
        if (baseline == null) {
            return AppChangeReport(
                baselineCapturedAtMillis = null,
                evaluatedAtMillis = evaluatedAtMillis,
                baselineAvailable = false,
                inventoryComplete = inventoryComplete,
                currentAppCount = normalizedCurrent.size,
                baselineAppCount = 0,
                changes = emptyList(),
            )
        }

        val baselineByPackage = baseline.apps.associateBy { it.packageName }
        val currentByPackage = normalizedCurrent.associateBy { it.packageName }
        val changes = buildList {
            normalizedCurrent.forEach { app ->
                val previous = baselineByPackage[app.packageName]
                if (previous == null) {
                    // A bounded baseline may simply not list this app. Without a full
                    // baseline an addition is not a confirmed change.
                    if (!baseline.truncated) {
                        add(
                            AppChange(
                                packageName = app.packageName,
                                label = app.label,
                                kind = AppChangeKind.ADDED,
                            ),
                        )
                    }
                } else {
                    compare(previous, app)?.let { change -> add(change) }
                }
            }
            if (inventoryComplete) {
                baseline.apps.forEach { previous ->
                    if (previous.packageName !in currentByPackage) {
                        add(
                            AppChange(
                                packageName = previous.packageName,
                                label = previous.label,
                                kind = AppChangeKind.REMOVED,
                            ),
                        )
                    }
                }
            }
        }.sortedWith(
            compareByDescending<AppChange> { it.isHighPriority }
                .thenBy { it.kind }
                .thenBy { it.label.lowercase() }
                .thenBy { it.packageName },
        )

        return AppChangeReport(
            baselineCapturedAtMillis = baseline.capturedAtMillis,
            evaluatedAtMillis = evaluatedAtMillis,
            baselineAvailable = true,
            inventoryComplete = inventoryComplete,
            currentAppCount = normalizedCurrent.size,
            baselineAppCount = baseline.apps.size,
            changes = changes,
            baselineTruncated = baseline.truncated,
        )
    }

    private fun compare(previous: AppMetadata, current: AppMetadata): AppChange? {
        val changes = mutableListOf<AppFieldChange>()
        val unverified = mutableSetOf<AppChangeField>()

        applyTextComparison(
            compareText(
                previous.versionName,
                current.versionName,
                AppChangeField.VERSION,
            ),
            AppChangeField.VERSION,
            changes,
            unverified,
        )
        applyTextComparison(
            compareText(
                previous.installer,
                current.installer,
                AppChangeField.INSTALLER,
            ),
            AppChangeField.INSTALLER,
            changes,
            unverified,
        )
        applyTextComparison(
            compareText(
                previous.signingSha256,
                current.signingSha256,
                AppChangeField.SIGNER,
            ),
            AppChangeField.SIGNER,
            changes,
            unverified,
        )
        comparePermissions(previous.sensitivePermissions, current.sensitivePermissions)
            .forEach { changes += it }
        compareSpecialAccess(previous.specialAccess, current.specialAccess, changes, unverified)

        if (changes.isEmpty() && unverified.isEmpty()) return null
        return AppChange(
            packageName = current.packageName,
            label = current.label.ifBlank { previous.label },
            kind = AppChangeKind.CHANGED,
            changes = changes.sortedBy { it.field.ordinal },
            unverifiedFields = unverified.sortedBy { it.ordinal },
        )
    }

    private data class TextComparison(val change: AppFieldChange?, val missing: Boolean)

    private fun compareText(
        previous: String?,
        current: String?,
        field: AppChangeField,
    ): TextComparison {
        val left = previous?.trim()?.takeIf { it.isNotEmpty() }
        val right = current?.trim()?.takeIf { it.isNotEmpty() }
        if (left == null && right == null) {
            // Both sides are absent, so there is no evidence of a change.
            return TextComparison(change = null, missing = false)
        }
        if (left == null || right == null) return TextComparison(change = null, missing = true)
        if (left == right) return TextComparison(change = null, missing = false)
        return TextComparison(
            change = AppFieldChange(field, previous = left, current = right),
            missing = false,
        )
    }

    private fun applyTextComparison(
        comparison: TextComparison,
        field: AppChangeField,
        changes: MutableList<AppFieldChange>,
        unverified: MutableSet<AppChangeField>,
    ) {
        when {
            comparison.missing -> unverified += field
            comparison.change != null -> changes += comparison.change
        }
    }

    private fun comparePermissions(
        previous: List<String>,
        current: List<String>,
    ): List<AppFieldChange> {
        val previousSet = previous.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val currentSet = current.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val result = mutableListOf<AppFieldChange>()
        val added = (currentSet - previousSet).sorted()
        if (added.isNotEmpty()) {
            result += AppFieldChange(
                field = AppChangeField.PERMISSIONS_ADDED,
                previous = null,
                current = added.joinToString(", "),
            )
        }
        val removed = (previousSet - currentSet).sorted()
        if (removed.isNotEmpty()) {
            result += AppFieldChange(
                field = AppChangeField.PERMISSIONS_REMOVED,
                previous = removed.joinToString(", "),
                current = null,
            )
        }
        return result
    }

    private fun compareSpecialAccess(
        previous: AppSpecialAccess,
        current: AppSpecialAccess,
        changes: MutableList<AppFieldChange>,
        unverified: MutableSet<AppChangeField>,
    ) {
        SpecialAccessKind.entries.forEach { kind ->
            val before = previous.observed(kind)
            val after = current.observed(kind)
            if (before == null || after == null) {
                if (before != after) {
                    unverified += AppChangeField.SPECIAL_ACCESS_UNVERIFIED
                }
                return@forEach
            }
            if (before == after) return@forEach
            if (after) {
                changes += AppFieldChange(
                    field = AppChangeField.SPECIAL_ACCESS_GRANTED,
                    previous = null,
                    current = kind.label,
                )
            } else {
                changes += AppFieldChange(
                    field = AppChangeField.SPECIAL_ACCESS_REVOKED,
                    previous = kind.label,
                    current = null,
                )
            }
        }
    }

}
