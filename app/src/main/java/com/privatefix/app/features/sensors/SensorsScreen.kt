package com.privatefix.app.features.sensors

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatefix.app.data.models.SensorInfo
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.HealthSegment
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.components.SegmentedBar
import com.privatefix.app.ui.theme.Spacing

private enum class SensorGroup(val title: String) {
    Motion("Motion"),
    Position("Position & magnetic field"),
    Environment("Environment"),
    Biometric("Biometric"),
    Other("Other sensors"),
}

@Composable
fun SensorsScreen(
    sensors: List<SensorInfo>,
    modifier: Modifier = Modifier,
) {
    val wakeUpCount = remember(sensors) { sensors.count { it.isWakeUp } }
    val typeCount = remember(sensors) { sensors.map { it.stringType }.distinct().size }
    val grouped = remember(sensors) {
        sensors.groupBy { it.group() }
            .toList()
            .sortedBy { (group, _) -> group.ordinal }
            .map { (group, members) -> group to members.sortedBy { it.name.lowercase() } }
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
                kicker = "SENSORS",
                title = "Hardware & Sensors",
                subtitle = "SensorManager metadata. Missing optional sensors are not hardware failures.",
            )
        }

        item {
            ConsolePanel(accent = MaterialTheme.colorScheme.primary) {
                PanelHeader(
                    kicker = "SENSOR BUS",
                    title = "Reported hardware",
                    trailing = {
                        Text(
                            text = "${grouped.size} groups",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                Spacer(Modifier.height(Spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricCell(
                        label = "Sensors",
                        value = sensors.size.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "reported",
                    )
                    MetricCell(
                        label = "Wake-up",
                        value = wakeUpCount.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "report while asleep",
                        valueColor = if (wakeUpCount > 0) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    MetricCell(
                        label = "Types",
                        value = typeCount.toString(),
                        modifier = Modifier.weight(1f),
                        supporting = "distinct",
                    )
                }
                Spacer(Modifier.height(Spacing.md))
                SegmentedBar(
                    segments = listOf(
                        HealthSegment("Wake-up", wakeUpCount, MaterialTheme.colorScheme.primary),
                        HealthSegment(
                            "Passive",
                            sensors.size - wakeUpCount,
                            MaterialTheme.colorScheme.secondary,
                        ),
                    ),
                )
                NoteText(
                    "No sensor stress tests run; readings cannot be verified from metadata alone.",
                )
            }
        }

        if (sensors.isEmpty()) {
            item {
                ConsolePanel {
                    Text(
                        text = "NO SENSORS REPORTED",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = "SensorManager reported no sensors on this device or profile.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        grouped.forEach { (group, members) ->
            item(key = "group-${group.name}") {
                SectionHeader(title = group.title, hint = "${members.size} sensors")
            }
            items(members) { sensor ->
                SensorRow(sensor)
            }
        }
    }
}

@Composable
private fun SensorRow(sensor: SensorInfo) {
    var expanded by rememberSaveable(sensor.name, sensor.type) { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                stateDescription = if (expanded) "Expanded" else "Collapsed"
            }
            .clickable(
                onClickLabel = if (expanded) "Collapse details" else "Expand details",
            ) { expanded = !expanded },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = sensor.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${sensor.readableType()} · ${sensor.vendor}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(Spacing.sm))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (sensor.isWakeUp) "WAKE-UP" else "PASSIVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sensor.isWakeUp) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = "${sensor.powerMilliAmps} mA",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (expanded) "▾" else "▸",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (expanded) {
                ConsoleDivider(Modifier.padding(horizontal = Spacing.lg))
                Column(
                    Modifier.padding(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = Spacing.md,
                    ),
                ) {
                    DetailRow(label = "Readable type", value = sensor.readableType())
                    DetailRow(label = "Sensor type", value = sensor.stringType)
                    DetailRow(label = "Type ID", value = sensor.type.toString())
                    DetailRow(label = "Vendor", value = sensor.vendor)
                    DetailRow(label = "Version", value = "v${sensor.version}")
                    DetailRow(label = "Resolution", value = sensor.resolution.toString())
                    DetailRow(label = "Maximum range", value = "±${sensor.maximumRange}")
                    DetailRow(label = "Power", value = "${sensor.powerMilliAmps} mA")
                    DetailRow(label = "Minimum delay", value = "${sensor.minDelayMicros} µs")
                    DetailRow(
                        label = "Wake-up",
                        value = if (sensor.isWakeUp) "Yes" else "No",
                        supporting = if (sensor.isWakeUp) {
                            "Reports while the device sleeps"
                        } else {
                            "Does not wake the device"
                        },
                    )
                }
            }
        }
    }
}

private fun SensorInfo.group(): SensorGroup {
    val key = stringType.lowercase()
    return when {
        key.contains("heart") || key.contains("biometric") -> SensorGroup.Biometric
        listOf(
            "accelerometer",
            "gyroscope",
            "gravity",
            "rotation",
            "linear",
            "motion",
            "step",
            "pose",
            "stationary",
        ).any { key.contains(it) } -> SensorGroup.Motion
        listOf(
            "magnetic",
            "orientation",
            "geomagnetic",
            "heading",
        ).any { key.contains(it) } -> SensorGroup.Position
        listOf(
            "light",
            "pressure",
            "temperature",
            "humidity",
            "proximity",
        ).any { key.contains(it) } -> SensorGroup.Environment
        else -> SensorGroup.Other
    }
}

private fun SensorInfo.readableType(): String {
    val suffix = stringType.substringAfterLast('.')
    if (suffix.isBlank()) return "Sensor ${type}"
    return suffix
        .split('_')
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercaseChar() } }
}
