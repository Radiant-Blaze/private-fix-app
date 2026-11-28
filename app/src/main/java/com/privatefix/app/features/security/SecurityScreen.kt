package com.privatefix.app.features.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.privatefix.app.core.utils.ReportRedactor
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.SecuritySnapshot
import com.privatefix.app.data.repositories.HistoryRepository
import com.privatefix.app.domain.diagnostics.CheckCategory
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.domain.diagnostics.DiagnosticCheck
import com.privatefix.app.ui.checkStatusColor
import com.privatefix.app.ui.components.CompactStatus
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.components.statusIndicatorColor
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun SecurityScreen(
    security: SecuritySnapshot?,
    checks: List<DiagnosticCheck>,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val securityChecks = checks.filter { it.category == CheckCategory.SECURITY }
    val keyguard = remember(context) { context.getSystemService(KeyguardManager::class.java) }
    var secureLock by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(lifecycleOwner, keyguard) {
        fun readLockState() {
            secureLock = runCatching { keyguard?.isDeviceSecure }.getOrNull()
        }
        readLockState()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) readLockState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val buildTags = Build.TAGS?.takeIf { it.isNotBlank() }
    val posture = securityPostureStatus(
        checks = securityChecks,
        localSignals = listOf(lockScreenStatus(secureLock), buildTagsStatus(buildTags)),
    )
    val auditTimestamp = checks.maxOfOrNull { it.timestampMillis }

    var baseline by remember { mutableStateOf<AccessBaseline?>(null) }
    var latestReportText by remember { mutableStateOf<String?>(null) }
    var historyChecked by remember { mutableStateOf(false) }

    LaunchedEffect(context, auditTimestamp) {
        historyChecked = false
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val reports = HistoryRepository(context.applicationContext)
                    .observeReports(limit = 12)
                    .first()
                    .sortedByDescending { it.createdAtMillis }
                val complete = reports.mapNotNull { report ->
                    report.securityBaseline()?.let { report to it }
                }
                val previous = complete.getOrNull(1)?.second
                val newestText = complete.firstOrNull()?.first?.reportText
                    ?.takeIf { it.isNotBlank() }
                previous to newestText
            }.getOrNull()
        }
        baseline = loaded?.first
        latestReportText = loaded?.second
        historyChecked = true
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item {
            ScreenHeader(
                kicker = "REVIEW",
                title = "Security",
                subtitle = "A review of visible settings, not an intrusion test. Findings never label an app malicious from a permission alone.",
            )
        }

        if (security == null) {
            item {
                ConsolePanel {
                    NoteText("No security snapshot yet. Run the full audit.")
                }
            }
        } else {
            val accessibilityCount = security.accessibilityServices.size
            val notificationCount = security.notificationListeners.size
            val deviceAdminCount = security.deviceAdminPackages.size
            val overlayCount = security.overlayRequesterPackages.size
            val totalGrantCount = accessibilityCount + notificationCount +
                deviceAdminCount + overlayCount
            val savedBaseline = baseline
            val changes = accessChanges(security, savedBaseline)

            item {
                ConsolePanel(accent = statusIndicatorColor(posture)) {
                    PanelHeader(
                        kicker = "POSTURE",
                        title = "Configuration review",
                        trailing = { CompactStatus(posture) },
                    )
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        text = security.patchAgeDays?.toString() ?: "—",
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    Text(
                        text = if (security.patchAgeDays != null) {
                            "days since the security patch"
                        } else {
                            "patch age not readable"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Patch ${security.securityPatch ?: "unknown"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricCell(
                            label = "USB debugging",
                            value = value(security.adbEnabled),
                            supporting = "Developer bridge",
                            status = exposureStatus(security.adbEnabled),
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Developer options",
                            value = value(security.developerOptionsEnabled),
                            supporting = "Reveals debugging tools",
                            status = exposureStatus(security.developerOptionsEnabled),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricCell(
                            label = "Lock screen",
                            value = lockScreenValue(secureLock),
                            supporting = "KeyguardManager",
                            status = lockScreenStatus(secureLock),
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Build tags",
                            value = buildTags ?: "Not readable",
                            supporting = "Build.TAGS",
                            status = buildTagsStatus(buildTags),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricCell(
                            label = "VPN active",
                            value = if (security.vpnActive) "Yes" else "No",
                            supporting = "Reported by the platform",
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Access grants",
                            value = totalGrantCount.toString(),
                            supporting = "A11y $accessibilityCount · Notif $notificationCount · Admin $deviceAdminCount · Overlay $overlayCount",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    NoteText(
                        "Reads public values only; missing values show as unavailable.",
                    )
                }
            }

            item {
                SectionHeader(
                    title = "Configuration",
                    hint = "Visible settings",
                )
            }

            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "CONFIGURATION",
                        title = "Device settings",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    DetailRow(
                        label = "Security patch",
                        value = security.securityPatch ?: "Unknown",
                    )
                    DetailRow(
                        label = "Patch age",
                        value = security.patchAgeDays?.let { "$it days" } ?: "Unknown",
                    )
                    DetailRow(
                        label = "Lock screen",
                        value = lockScreenValue(secureLock),
                        supporting = "Whether a secure lock is configured; strength is not exposed",
                    )
                    DetailRow(
                        label = "Build tags",
                        value = buildTags ?: "Not readable",
                        supporting = if (buildTags == null) {
                            "Build.TAGS did not return a value"
                        } else {
                            "Platform signing tags"
                        },
                    )
                    DetailRow(label = "USB debugging", value = value(security.adbEnabled))
                    DetailRow(
                        label = "Developer options",
                        value = value(security.developerOptionsEnabled),
                    )
                    DetailRow(label = "VPN active", value = if (security.vpnActive) "Yes" else "No")
                }
            }

            item {
                SectionHeader(
                    title = "Checklist",
                    hint = "Dangerous settings",
                )
            }

            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "HARDENING",
                        title = "Dangerous-settings checklist",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "Visible settings that weaken security. A review is a prompt to inspect, not proof of compromise.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    val patchCheck = securityChecks.firstOrNull { it.id == "device.security_patch" }
                    ChecklistRow(
                        title = "Secure lock screen",
                        detail = lockScreenValue(secureLock),
                        state = when (secureLock) {
                            true -> ChecklistState.OK
                            false -> ChecklistState.REVIEW
                            null -> ChecklistState.UNAVAILABLE
                        },
                        actionLabel = "Review security settings",
                        onOpen = { launchSettings(context, Settings.ACTION_SECURITY_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Security patch",
                        detail = patchCheck?.evidence ?: "Not included in the latest audit",
                        state = when {
                            patchCheck == null -> ChecklistState.UNAVAILABLE
                            patchCheck.status == CheckStatus.WARNING ||
                                patchCheck.status == CheckStatus.CRITICAL -> ChecklistState.REVIEW
                            patchCheck.status == CheckStatus.UNKNOWN -> ChecklistState.UNAVAILABLE
                            else -> ChecklistState.OK
                        },
                        actionLabel = "Open update settings",
                        onOpen = { launchSettings(context, Settings.ACTION_SYSTEM_UPDATE_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Developer access",
                        detail = "USB debugging ${value(security.adbEnabled).lowercase()} · developer options ${value(security.developerOptionsEnabled).lowercase()}",
                        state = when {
                            security.adbEnabled == true || security.developerOptionsEnabled == true ->
                                ChecklistState.REVIEW
                            security.adbEnabled == false && security.developerOptionsEnabled == false ->
                                ChecklistState.OK
                            else -> ChecklistState.UNAVAILABLE
                        },
                        actionLabel = "Open developer options",
                        onOpen = { launchSettings(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Accessibility access",
                        detail = if (accessibilityCount == 0) {
                            "No enabled services"
                        } else {
                            "$accessibilityCount enabled service(s)"
                        },
                        state = if (accessibilityCount == 0) ChecklistState.OK else ChecklistState.REVIEW,
                        actionLabel = "Open accessibility",
                        onOpen = { launchSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Notification access",
                        detail = if (notificationCount == 0) {
                            "No listeners"
                        } else {
                            "$notificationCount listener(s)"
                        },
                        state = if (notificationCount == 0) ChecklistState.OK else ChecklistState.REVIEW,
                        actionLabel = "Open notification access",
                        onOpen = { launchSettings(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Device administration",
                        detail = if (deviceAdminCount == 0) {
                            "No active admins"
                        } else {
                            "$deviceAdminCount active admin(s)"
                        },
                        state = if (deviceAdminCount == 0) ChecklistState.OK else ChecklistState.REVIEW,
                        actionLabel = "Open security settings",
                        onOpen = { launchSettings(context, Settings.ACTION_SECURITY_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Overlay access",
                        detail = if (overlayCount == 0) {
                            "No requesters"
                        } else {
                            "$overlayCount requester(s)"
                        },
                        state = if (overlayCount == 0) ChecklistState.OK else ChecklistState.REVIEW,
                        actionLabel = "Open overlay access",
                        onOpen = { launchOverlaySettings(context, context.packageName) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Unknown-source installs",
                        detail = "Per-app install access is not exposed; review the Apps list.",
                        state = ChecklistState.UNAVAILABLE,
                        actionLabel = "Open app list",
                        onOpen = { launchSettings(context, Settings.ACTION_APPLICATION_SETTINGS) },
                    )
                    ChecklistDivider()
                    ChecklistRow(
                        title = "Build tags",
                        detail = buildTags ?: "Not readable",
                        state = when (buildTagsStatus(buildTags)) {
                            DiagnosticStatus.NORMAL -> ChecklistState.OK
                            DiagnosticStatus.WARNING -> ChecklistState.REVIEW
                            DiagnosticStatus.CRITICAL -> ChecklistState.REVIEW
                            DiagnosticStatus.NOT_AVAILABLE -> ChecklistState.UNAVAILABLE
                        },
                        actionLabel = null,
                        onOpen = null,
                    )
                    NoteText(
                        "Reads only public settings. Unknown-source and per-app grants may need the vendor's exact settings page.",
                    )
                }
            }

            item {
                SectionHeader(
                    title = "Access grants",
                    hint = "$totalGrantCount total",
                )
            }

            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "SPECIAL ACCESS",
                        title = "Granted capabilities",
                    )
                    Spacer(Modifier.height(Spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricCell(
                            label = "Accessibility",
                            value = accessibilityCount.toString(),
                            supporting = "Services with access",
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Notification listeners",
                            value = notificationCount.toString(),
                            supporting = "Can read notifications",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MetricCell(
                            label = "Device admins",
                            value = deviceAdminCount.toString(),
                            supporting = "Administrative packages",
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "Overlay requesters",
                            value = overlayCount.toString(),
                            supporting = "Draw-over access",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Spacing.md))
                    ConsoleDivider()
                    Spacer(Modifier.height(Spacing.md))
                    PackageGroup("Accessibility services", security.accessibilityServices)
                    PackageGroup("Notification listeners", security.notificationListeners)
                    PackageGroup("Device admins", security.deviceAdminPackages)
                    PackageGroup("Overlay requesters", security.overlayRequesterPackages)
                    NoteText("Requested permission is not proof of granted access.")
                }
            }

            item {
                SectionHeader(
                    title = "Permission risk",
                    hint = "Settings deep links",
                )
            }

            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "EXPLAIN",
                        title = "Special access risk",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "Highest-reach permissions an app can hold. Risk describes capability, not intent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    AccessGuideRow(
                        title = "Accessibility services",
                        risk = "High",
                        description = "Can observe the screen, read other apps and act for you. Review each enabled service; remove unfamiliar ones.",
                        actionLabel = "Open accessibility settings",
                        onOpen = {
                            launchSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        },
                    )
                    ConsoleDivider(Modifier.padding(vertical = Spacing.sm))
                    AccessGuideRow(
                        title = "Notification listeners",
                        risk = "High",
                        description = "Can read notifications (message previews, one-time codes) and dismiss them.",
                        actionLabel = "Open notification access",
                        onOpen = {
                            launchSettings(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        },
                    )
                    ConsoleDivider(Modifier.padding(vertical = Spacing.sm))
                    AccessGuideRow(
                        title = "Device administrators",
                        risk = "High",
                        description = "Can lock or wipe the device and change policy. Usually only management or anti-theft apps need it.",
                        actionLabel = "Open security settings",
                        onOpen = {
                            launchSettings(context, Settings.ACTION_SECURITY_SETTINGS)
                        },
                    )
                    ConsoleDivider(Modifier.padding(vertical = Spacing.sm))
                    AccessGuideRow(
                        title = "Display over other apps",
                        risk = "Medium",
                        description = "Can draw over other apps, hide prompts and intercept taps. Revoke it for apps that do not need it.",
                        actionLabel = "Open overlay access",
                        onOpen = {
                            launchOverlaySettings(context, context.packageName)
                        },
                    )
                    NoteText("Settings screens are OS-controlled and may be renamed by the vendor.")
                }
            }

            item {
                SectionHeader(
                    title = "Watchlist",
                    hint = "Saved audit comparison",
                )
            }

            item {
                ConsolePanel(
                    accent = if (changes.any { it.added.isNotEmpty() }) {
                        statusIndicatorColor(DiagnosticStatus.WARNING)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ) {
                    PanelHeader(
                        kicker = "WATCHLIST",
                        title = "Sensitive-permission watchlist",
                        trailing = {
                            if (savedBaseline != null) {
                                Text(
                                    text = "${changes.size}",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = if (changes.any { it.added.isNotEmpty() }) {
                                        statusIndicatorColor(DiagnosticStatus.WARNING)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "Tracks accessibility, notification, admin and overlay packages in saved audits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    when {
                        !historyChecked -> Text(
                            text = "Checking saved audits…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        savedBaseline == null -> Text(
                            text = "No earlier saved audit. Run another audit to build a change baseline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        changes.isEmpty() -> Text(
                            text = "No watched package changed since the saved audit on ${formatDateTime(savedBaseline.savedAtMillis)}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        else -> {
                            Text(
                                text = "Compared with the saved audit on ${formatDateTime(savedBaseline.savedAtMillis)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(Spacing.sm))
                            changes.forEachIndexed { index, change ->
                                if (index > 0) Spacer(Modifier.height(Spacing.sm))
                                ChangeRow(change)
                            }
                        }
                    }
                    NoteText(
                        "Saved reports omit per-app runtime grants; this watchlist covers special access only.",
                    )
                }
            }

            item {
                ConsolePanel(accent = MaterialTheme.colorScheme.outline) {
                    PanelHeader(
                        kicker = "LIMITS",
                        title = "Not publicly accessible",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "LOCK SCREEN STRENGTH",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    NoteText(
                        "Only whether a secure lock exists is exposed. PIN, pattern, password and biometrics are not readable by ordinary apps.",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "USER CERTIFICATES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    NoteText(security.userCertificatesNote)
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "PLAY PROTECT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    NoteText(security.playProtectNote)
                }
            }

            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "PRIVACY",
                        title = "Report redaction preview",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    RedactionPreview(latestReportText)
                }
            }
        }

        if (securityChecks.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Checks",
                    hint = "${securityChecks.size} security checks",
                )
            }
            item {
                ConsolePanel {
                    PanelHeader(
                        kicker = "EVIDENCE",
                        title = "Security checks",
                    )
                    Spacer(Modifier.height(Spacing.md))
                    securityChecks.forEachIndexed { index, check ->
                        if (index > 0) {
                            Spacer(Modifier.height(Spacing.md))
                            ConsoleDivider()
                            Spacer(Modifier.height(Spacing.md))
                        }
                        CheckEvidenceRow(check)
                    }
                }
            }
        }

        item {
            Button(
                onClick = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Refresh audit")
            }
        }
    }
}

@Composable
private fun RedactionPreview(reportText: String?) {
    var showOriginal by remember { mutableStateOf(false) }
    if (reportText == null) {
        Text(
            text = "No saved report to preview. Run an audit and keep a report.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        val preview = reportText.take(700)
        Text(
            text = if (showOriginal) preview else ReportRedactor.redact(preview),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(Spacing.sm))
        TextButton(
            onClick = { showOriginal = !showOriginal },
            modifier = Modifier.semantics {
                contentDescription = if (showOriginal) {
                    "Show the redacted preview"
                } else {
                    "Show the original report preview"
                }
            },
        ) {
            Text(if (showOriginal) "Show redacted" else "Show original")
        }
        NoteText(
            "Same redactor as exports: MAC/IPv4, SSID, serial and 15-digit IMEI replaced. First 700 characters.",
        )
    }
}

@Composable
private fun ChangeRow(change: AccessListChange) {
    Column {
        Text(
            text = change.area.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        change.added.forEach { packageName ->
            Text(
                text = "NEW · $packageName",
                style = MaterialTheme.typography.bodySmall,
                color = statusIndicatorColor(DiagnosticStatus.WARNING),
                modifier = Modifier.padding(start = 8.dp, top = 2.dp),
            )
        }
        change.removed.forEach { packageName ->
            Text(
                text = "REMOVED · $packageName",
                style = MaterialTheme.typography.bodySmall,
                color = LocalStatusColors.current.success,
                modifier = Modifier.padding(start = 8.dp, top = 2.dp),
            )
        }
    }
}

@Composable
private fun AccessGuideRow(
    title: String,
    risk: String,
    description: String,
    actionLabel: String,
    onOpen: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "RISK · ${risk.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = statusIndicatorColor(
                    when (risk.lowercase()) {
                        "high" -> DiagnosticStatus.CRITICAL
                        "medium" -> DiagnosticStatus.WARNING
                        else -> DiagnosticStatus.NORMAL
                    },
                ),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        OutlinedButton(
            onClick = onOpen,
            modifier = Modifier
                .height(48.dp)
                .semantics { contentDescription = actionLabel },
        ) {
            Text(actionLabel)
        }
    }
}

private enum class ChecklistState(val label: String) {
    OK("OK"),
    REVIEW("Review"),
    UNAVAILABLE("Not verifiable"),
}

private fun checklistStatus(state: ChecklistState): DiagnosticStatus = when (state) {
    ChecklistState.OK -> DiagnosticStatus.NORMAL
    ChecklistState.REVIEW -> DiagnosticStatus.WARNING
    ChecklistState.UNAVAILABLE -> DiagnosticStatus.NOT_AVAILABLE
}

@Composable
private fun ChecklistRow(
    title: String,
    detail: String,
    state: ChecklistState,
    actionLabel: String?,
    onOpen: (() -> Unit)?,
) {
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusIndicatorColor(checklistStatus(state))),
            )
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = state.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = statusIndicatorColor(checklistStatus(state)),
            )
        }
        if (actionLabel != null && onOpen != null) {
            OutlinedButton(
                onClick = onOpen,
                modifier = Modifier
                    .padding(start = 15.dp)
                    .height(48.dp)
                    .semantics { contentDescription = actionLabel },
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun ChecklistDivider() {
    ConsoleDivider(Modifier.padding(vertical = Spacing.sm))
}

private fun securityPostureStatus(
    checks: List<DiagnosticCheck>,
    localSignals: List<DiagnosticStatus>,
): DiagnosticStatus {
    if (checks.isEmpty() && localSignals.all { it == DiagnosticStatus.NOT_AVAILABLE }) {
        return DiagnosticStatus.NOT_AVAILABLE
    }
    return when {
        checks.any { it.status == CheckStatus.CRITICAL } -> DiagnosticStatus.CRITICAL
        checks.any { it.status == CheckStatus.WARNING } -> DiagnosticStatus.WARNING
        localSignals.contains(DiagnosticStatus.WARNING) -> DiagnosticStatus.WARNING
        checks.isNotEmpty() && checks.all { it.status == CheckStatus.UNKNOWN } &&
            localSignals.all { it == DiagnosticStatus.NOT_AVAILABLE } -> DiagnosticStatus.NOT_AVAILABLE
        else -> DiagnosticStatus.NORMAL
    }
}

private fun exposureStatus(enabled: Boolean?): DiagnosticStatus = when (enabled) {
    true -> DiagnosticStatus.WARNING
    false -> DiagnosticStatus.NORMAL
    null -> DiagnosticStatus.NOT_AVAILABLE
}

private fun lockScreenStatus(secure: Boolean?): DiagnosticStatus = when (secure) {
    true -> DiagnosticStatus.NORMAL
    false -> DiagnosticStatus.WARNING
    null -> DiagnosticStatus.NOT_AVAILABLE
}

private fun buildTagsStatus(tags: String?): DiagnosticStatus = when {
    tags == null -> DiagnosticStatus.NOT_AVAILABLE
    tags.contains("test-keys", ignoreCase = true) -> DiagnosticStatus.WARNING
    tags.contains("dev-keys", ignoreCase = true) -> DiagnosticStatus.WARNING
    tags.contains("release-keys", ignoreCase = true) -> DiagnosticStatus.NORMAL
    else -> DiagnosticStatus.NOT_AVAILABLE
}

private fun lockScreenValue(secure: Boolean?): String = when (secure) {
    true -> "Secure lock"
    false -> "No secure lock"
    null -> "Not readable"
}

@Composable
private fun CheckEvidenceRow(check: DiagnosticCheck) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(7.dp)
                .clip(CircleShape)
                .background(checkStatusColor(check.status)),
        )
        Spacer(Modifier.width(Spacing.sm))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = check.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = check.status.label().uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = checkStatusColor(check.status),
                )
            }
            Text(
                text = "${check.severity.label()} severity · ${check.confidence.label()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = check.evidence,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            check.recommendation?.let { recommendation ->
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = recommendation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun value(value: Boolean?): String = when (value) {
    true -> "Enabled"
    false -> "Disabled"
    null -> "Not readable"
}

@Composable
private fun PackageGroup(label: String, packages: List<String>) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (packages.isEmpty()) {
            Text(
                text = "None",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        } else {
            packages.take(8).forEach { packageName ->
                Text(
                    text = "• $packageName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                )
            }
            if (packages.size > 8) {
                Text(
                    text = "+${packages.size - 8} more",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                )
            }
        }
    }
}

private data class AccessBaseline(
    val savedAtMillis: Long,
    val accessibility: List<String>,
    val notificationListeners: List<String>,
    val deviceAdmins: List<String>,
    val overlayRequesters: List<String>,
)

private data class AccessListChange(
    val area: String,
    val added: List<String>,
    val removed: List<String>,
)

private fun DiagnosticReportEntity.securityBaseline(): AccessBaseline? = runCatching {
    val root = JSONObject(reportJson)
    if (root.optBoolean("partial", false)) return@runCatching null
    val security = root.optJSONObject("security") ?: return@runCatching null
    fun readList(key: String): List<String> {
        val array = security.optJSONArray(key) ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                array.optString(index)
                    .takeIf { it.isNotBlank() }
                    ?.let { add(it) }
            }
        }.sorted()
    }
    AccessBaseline(
        savedAtMillis = createdAtMillis,
        accessibility = readList("accessibilityServices"),
        notificationListeners = readList("notificationListeners"),
        deviceAdmins = readList("deviceAdmins"),
        overlayRequesters = readList("overlayRequesters"),
    )
}.getOrNull()

private fun accessChanges(
    security: SecuritySnapshot,
    baseline: AccessBaseline?,
): List<AccessListChange> {
    if (baseline == null) return emptyList()
    fun diff(area: String, before: List<String>, after: List<String>): AccessListChange? {
        val previous = before.toSet()
        val current = after.toSet()
        val added = (current - previous).sorted()
        val removed = (previous - current).sorted()
        return if (added.isEmpty() && removed.isEmpty()) {
            null
        } else {
            AccessListChange(area, added, removed)
        }
    }
    return listOfNotNull(
        diff("Accessibility", baseline.accessibility, security.accessibilityServices),
        diff("Notification listeners", baseline.notificationListeners, security.notificationListeners),
        diff("Device admins", baseline.deviceAdmins, security.deviceAdminPackages),
        diff("Overlay requesters", baseline.overlayRequesters, security.overlayRequesterPackages),
    )
}

private fun launchSettings(context: Context, action: String) {
    runCatching { context.startActivity(Intent(action)) }
}

private fun launchOverlaySettings(context: Context, packageName: String) {
    val perPackage = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:$packageName"),
    )
    if (runCatching { context.startActivity(perPackage) }.isFailure) {
        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }
}
