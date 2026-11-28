package com.privatefix.app.features.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatefix.app.core.utils.formatBytes
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.data.models.DeviceInfo
import com.privatefix.app.data.models.DeviceMonitorSnapshot
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.ui.components.ProportionBar
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import kotlin.math.roundToInt

@Composable
fun DeviceMonitorScreen(
    snapshot: DeviceMonitorSnapshot?,
    liveDevice: DeviceInfo? = null,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
    ) {
        item {
            ScreenHeader(
                title = "Device Monitor",
                subtitle = "Memory, storage and thermal pressure from public Android APIs. No stress tests or invented CPU temperatures.",
            )
        }

        if (snapshot == null) {
            item {
                Column(Modifier.padding(vertical = Spacing.lg)) {
                    Text(
                        text = "No snapshot yet",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Run the audit from System Health to collect device memory, storage and thermal state.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            val totalRamBytes = liveDevice?.totalRamBytes ?: snapshot.totalRamBytes
            val availableRamBytes = liveDevice?.availableRamBytes ?: snapshot.availableRamBytes
            val lowMemory = liveDevice?.lowMemory ?: snapshot.lowMemory
            val usedRamBytes = (totalRamBytes - availableRamBytes).coerceAtLeast(0L)
            val usedRamFraction = if (totalRamBytes > 0L) {
                usedRamBytes.toFloat() / totalRamBytes
            } else {
                0f
            }
            val usedRamPercent = (usedRamFraction * 100).roundToInt()
            val freeRamPercent = if (totalRamBytes > 0L) {
                (availableRamBytes.toFloat() / totalRamBytes * 100).roundToInt()
            } else {
                null
            }
            val memoryStatus = when {
                totalRamBytes <= 0L -> DiagnosticStatus.NOT_AVAILABLE
                lowMemory -> DiagnosticStatus.WARNING
                else -> DiagnosticStatus.NORMAL
            }

            item {
                MonitorSection(title = "Memory") {
                    Text(
                        text = if (totalRamBytes > 0L) "$usedRamPercent%" else "—",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "of physical RAM in use",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    ProportionBar(
                        usedFraction = usedRamFraction,
                        height = 12.dp,
                        color = if (lowMemory) {
                            LocalStatusColors.current.warning
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "${formatBytes(usedRamBytes)} used · ${formatBytes(availableRamBytes)} available",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    Row(Modifier.fillMaxWidth()) {
                        MetricColumn(
                            label = "Total RAM",
                            value = formatBytes(totalRamBytes),
                            supporting = "Device-wide physical memory",
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Spacing.lg))
                        MetricColumn(
                            label = "Available",
                            value = formatBytes(availableRamBytes),
                            supporting = freeRamPercent?.let { "$it% free" } ?: "Unavailable",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = Spacing.md),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    StatusLine(
                        label = "Low-memory state",
                        value = if (lowMemory) "Active" else "Clear",
                        status = if (lowMemory) DiagnosticStatus.WARNING else DiagnosticStatus.NORMAL,
                        supporting = "Platform callback flag",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    StatusLine(
                        label = "Low-RAM device",
                        value = if (snapshot.lowRamDevice) "Reported" else "Not reported",
                        status = DiagnosticStatus.NORMAL,
                        supporting = "ActivityManager flag",
                    )
                    Spacer(Modifier.height(Spacing.md))
                    DetailLine(
                        label = "Pressure threshold",
                        value = formatBytes(snapshot.thresholdBytes),
                    )
                    DetailLine(
                        label = "Snapshot",
                        value = formatDateTime(snapshot.collectedAtMillis),
                    )
                    Spacer(Modifier.height(Spacing.lg))
                    Text(
                        text = "This app",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Row(Modifier.fillMaxWidth()) {
                        MetricColumn(
                            label = "Process PSS",
                            value = snapshot.appPssBytes?.let(::formatBytes) ?: "Unavailable",
                            supporting = "Debug.MemoryInfo",
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Spacing.lg))
                        MetricColumn(
                            label = "Java heap",
                            value = snapshot.appJavaHeapBytes?.let(::formatBytes) ?: "Unavailable",
                            supporting = "Managed heap",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    MetricColumn(
                        label = "Native heap",
                        value = snapshot.appNativeHeapBytes?.let(::formatBytes) ?: "Unavailable",
                        supporting = "Native allocations",
                    )
                    Note(
                        "System-wide memory is Android's view; app PSS/heap are this process. Cached " +
                            "memory is normal, not waste; force-stopping apps is not recommended.",
                    )
                }
            }

            item { SectionDivider() }

            item {
                MonitorSection(title = "Processor") {
                    Row(Modifier.fillMaxWidth()) {
                        MetricColumn(
                            label = "Logical processors",
                            value = (liveDevice?.processorCount ?: snapshot.processors).toString(),
                            supporting = "Reported by the runtime",
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Spacing.lg))
                        MetricColumn(
                            label = "Supported ABIs",
                            value = snapshot.abis.size.toString(),
                            supporting = snapshot.abis.joinToString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Spacing.md))
                    DetailLine(label = "Hardware", value = snapshot.hardware)
                    DetailLine(label = "Board", value = snapshot.board)
                    Note(
                        "Per-process CPU usage and CPU temperature are not available through reliable public " +
                            "APIs; the app does not fabricate them.",
                    )
                }
            }

            item { SectionDivider() }

            item {
                MonitorSection(title = "Storage") {
                    val internal = snapshot.storage?.internal
                    if (internal == null) {
                        Text(
                            text = "Storage information unavailable.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val storageUsedFraction = if (internal.totalBytes > 0L) {
                            internal.usedBytes.toFloat() / internal.totalBytes
                        } else {
                            0f
                        }
                        val storageUsedPercent = (storageUsedFraction * 100).roundToInt()
                        Text(
                            text = "$storageUsedPercent%",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "of internal storage used",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        ProportionBar(
                            usedFraction = storageUsedFraction,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(Spacing.md))
                        Row(Modifier.fillMaxWidth()) {
                            MetricColumn(
                                label = "Total",
                                value = formatBytes(internal.totalBytes),
                                supporting = "Internal volume",
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(Spacing.lg))
                            MetricColumn(
                                label = "Used",
                                value = formatBytes(internal.usedBytes),
                                supporting = "Total minus available",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        MetricColumn(
                            label = "Available",
                            value = formatBytes(internal.availableBytes),
                            supporting = "Writable now",
                        )
                    }
                }
            }

            item { SectionDivider() }

            item {
                MonitorSection(title = "Thermal") {
                    val thermal = snapshot.thermal
                    StatusLine(
                        label = "Thermal level",
                        value = thermal?.level?.label() ?: "Unknown",
                        status = thermal?.severity ?: DiagnosticStatus.NOT_AVAILABLE,
                        supporting = when {
                            thermal == null -> "No thermal snapshot"
                            thermal.isSupported -> "ThermalService status"
                            else -> "Not supported by this platform"
                        },
                    )
                    thermal?.platformStatusCode?.let { code ->
                        Spacer(Modifier.height(Spacing.sm))
                        DetailLine(
                            label = "Platform status code",
                            value = code.toString(),
                        )
                    }
                    Note(
                        "Platform throttling state, not a temperature. Battery temperature is shown in Battery Lab.",
                    )
                }
            }
        }

        item {
            Button(
                onClick = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.xxl)
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Refresh snapshot")
            }
        }
    }
}

@Composable
private fun MonitorSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.lg),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .padding(bottom = Spacing.sm)
                .semantics { heading() },
        )
        content()
    }
}

@Composable
private fun MetricColumn(
    label: String,
    value: String,
    supporting: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        supporting?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatusLine(
    label: String,
    value: String,
    status: DiagnosticStatus,
    supporting: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
            )
            supporting?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(7.dp),
                shape = CircleShape,
                color = statusColor(status),
            ) {}
            Spacer(Modifier.width(Spacing.xs))
            Text(
                text = status.label(),
                style = MaterialTheme.typography.labelMedium,
                color = statusColor(status),
            )
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xxs),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.sm),
    )
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun statusColor(status: DiagnosticStatus) = when (status) {
    DiagnosticStatus.NORMAL -> LocalStatusColors.current.success
    DiagnosticStatus.WARNING -> LocalStatusColors.current.warning
    DiagnosticStatus.CRITICAL -> LocalStatusColors.current.critical
    DiagnosticStatus.NOT_AVAILABLE -> MaterialTheme.colorScheme.onSurfaceVariant
}
