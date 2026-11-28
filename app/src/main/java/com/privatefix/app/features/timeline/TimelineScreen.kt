package com.privatefix.app.features.timeline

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.core.utils.formatDuration
import com.privatefix.app.core.utils.formatPowerWatts
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import com.privatefix.app.ui.components.ChartPoint
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsoleEmptyState
import com.privatefix.app.ui.components.LabeledLineChart
import com.privatefix.app.ui.components.NoteText
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import java.util.Locale
import com.privatefix.app.ui.components.ScreenHeader

@Composable
fun TimelineScreen(
    samples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
    reports: List<DiagnosticReportEntity>,
    actions: List<MaintenanceActionEntity>,
    modifier: Modifier = Modifier,
) {
    val chargePoints = samples.mapNotNull { sample ->
        sample.percentage?.let { ChartPoint(sample.timestampMillis, it.toDouble()) }
    }
    val powerPoints = samples.mapNotNull { sample ->
        sample.powerWatts?.let { ChartPoint(sample.timestampMillis, it) }
    }
    var selectedFilter by rememberSaveable { mutableStateOf(TimelineFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val trimmedQuery = query.trim()
    val events = buildList {
        sessions.forEach { session ->
            add(
                TimelineEvent(
                    timestampMillis = session.startedAtMillis,
                    title = "Charging session",
                    detail = buildString {
                        append(session.startPercentage?.let { "$it%" } ?: "—")
                        append(" → ")
                        append(session.endPercentage?.let { "$it%" } ?: "—")
                        append(" · ${formatDuration(session.durationMillis)}")
                        append(" · ${session.source}")
                        if (session.observedOnly) append(" · partial observation")
                    },
                    kind = EventKind.SESSION,
                ),
            )
        }
        reports.forEach { report ->
            add(
                TimelineEvent(
                    timestampMillis = report.createdAtMillis,
                    title = "Audit report",
                    detail = report.overallStatus.lowercase(Locale.US),
                    kind = EventKind.AUDIT,
                ),
            )
        }
        actions.forEach { action ->
            add(
                TimelineEvent(
                    timestampMillis = action.performedAtMillis,
                    title = action.title,
                    detail = action.result,
                    kind = EventKind.MAINTENANCE,
                ),
            )
        }
    }.filter { event ->
        selectedFilter.matches(event.kind) &&
            (
                trimmedQuery.isEmpty() ||
                    event.title.contains(trimmedQuery, ignoreCase = true) ||
                    event.detail.contains(trimmedQuery, ignoreCase = true)
                )
    }
        .sortedByDescending { it.timestampMillis }
        .take(60)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("timeline-list"),
        contentPadding = PaddingValues(
            start = Spacing.screenHorizontal,
            end = Spacing.screenHorizontal,
            top = Spacing.screenTop,
            bottom = Spacing.screenBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item {
            ScreenHeader(
                kicker = "ACTIVITY",
                title = "Activity Timeline",
                subtitle = "Saved battery graph and local events. Samples every minute while the app is open.",
            )
        }

        item {
            SectionHeader(title = "Battery history", hint = "Saved samples")
        }

        item {
            Column(Modifier.fillMaxWidth()) {
                if (chargePoints.size < 2) {
                    NoteText(
                        "History needs at least two saved samples. Nothing is recorded while the app is closed.",
                    )
                } else {
                    Text(
                        text = "${chargePoints.size} samples · ${formatDateTime(chargePoints.first().timestampMillis)} to ${formatDateTime(chargePoints.last().timestampMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    LabeledLineChart(
                        points = chargePoints,
                        minValue = 0.0,
                        maxValue = 100.0,
                        lineColor = MaterialTheme.colorScheme.primary,
                        valueFormatter = { String.format(Locale.getDefault(), "%.0f%%", it) },
                    )
                    Text(
                        text = "Charge · 0–100%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (powerPoints.size >= 2) {
            item {
                SectionHeader(title = "Power history", hint = "Derived")
            }
            item {
                Column(Modifier.fillMaxWidth()) {
                    val max = (powerPoints.maxOf { it.value } * 1.15).coerceAtLeast(0.5)
                    LabeledLineChart(
                        points = powerPoints,
                        minValue = 0.0,
                        maxValue = max,
                        lineColor = LocalStatusColors.current.success,
                        valueFormatter = { formatPowerWatts(it) },
                    )
                    Text(
                        text = "Power · peak ${formatPowerWatts(powerPoints.maxOf { it.value })}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NoteText("Instantaneous power; not metered energy.")
                }
            }
        }

        item {
            ConsoleDivider()
        }

        item {
            SectionHeader(title = "Events", hint = "${events.size} shown")
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                items(TimelineFilter.entries) { filter ->
                    FilterChip(
                        selected = filter == selectedFilter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) },
                    )
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search events") },
                    placeholder = { Text("Session, audit, repair…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (trimmedQuery.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { query = "" }) { Text("Clear search") }
                    }
                }
                Text(
                    text = "Search matches event titles and details. Type filters and search combine; " +
                        "reports keep their own search in Reports.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (events.isEmpty()) {
            item {
                val narrowed = trimmedQuery.isNotEmpty() || selectedFilter != TimelineFilter.ALL
                ConsoleEmptyState(
                    title = if (narrowed) "No matching events" else "No events",
                    message = if (narrowed) {
                        "No saved events match the current type filter or search. " +
                            "Clear the search or choose another event type."
                    } else {
                        "No saved events. Charging sessions, audits and repair actions appear here."
                    },
                )
            }
        } else {
            items(events.size) { index ->
                val event = events[index]
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier
                                .padding(top = Spacing.xs)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(event.kind.color()),
                        )
                        Spacer(Modifier.size(Spacing.sm))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = event.title,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = event.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatDateTime(event.timestampMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    ConsoleDivider()
                }
            }
        }

        item {
            Text(
                text = "Retention: battery samples seven days; sessions and reports until cleared.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class EventKind {
    SESSION,
    AUDIT,
    MAINTENANCE,
}

private enum class TimelineFilter(val label: String) {
    ALL("All"),
    SESSIONS("Sessions"),
    AUDITS("Audits"),
    MAINTENANCE("Maintenance"),
    ;

    fun matches(kind: EventKind): Boolean = when (this) {
        ALL -> true
        SESSIONS -> kind == EventKind.SESSION
        AUDITS -> kind == EventKind.AUDIT
        MAINTENANCE -> kind == EventKind.MAINTENANCE
    }
}

private data class TimelineEvent(
    val timestampMillis: Long,
    val title: String,
    val detail: String,
    val kind: EventKind,
)

@Composable
private fun EventKind.color() = when (this) {
    EventKind.SESSION -> LocalStatusColors.current.success
    EventKind.AUDIT -> MaterialTheme.colorScheme.primary
    EventKind.MAINTENANCE -> LocalStatusColors.current.warning
}
