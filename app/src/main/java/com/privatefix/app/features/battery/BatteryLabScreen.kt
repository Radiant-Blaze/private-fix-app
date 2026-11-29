package com.privatefix.app.features.battery

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.privatefix.app.core.utils.CsvExporter
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.core.utils.formatDuration
import com.privatefix.app.core.utils.formatPowerWatts
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.core.utils.formatVoltage
import com.privatefix.app.data.local.BatteryCapacitySampleEntity
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.BatteryStatsBucketEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.ActiveChargingSession
import com.privatefix.app.data.models.BatteryStatus
import com.privatefix.app.data.models.ChargingSource
import com.privatefix.app.data.models.BatterySample
import com.privatefix.app.data.models.signedBatteryPowerWatts
import com.privatefix.app.domain.BatteryAnomaly
import com.privatefix.app.domain.BatteryChartWindow
import com.privatefix.app.domain.BatteryStatsGranularity
import com.privatefix.app.domain.CapacityTrendPoint
import com.privatefix.app.domain.ChargingInterruption
import com.privatefix.app.domain.HEALTH_REQUIRED_QUALIFYING_SESSIONS
import com.privatefix.app.domain.HEALTH_SESSION_MIN_CHARGE_SPAN
import com.privatefix.app.domain.PowerAxis
import com.privatefix.app.domain.ReportedBatterySignal
import com.privatefix.app.domain.TemperatureHeatmap
import com.privatefix.app.domain.TemperatureSampleState
import com.privatefix.app.domain.VoltageSag
import com.privatefix.app.domain.assessDataQuality
import com.privatefix.app.domain.batteryEvidenceGate
import com.privatefix.app.domain.capacityCollectingLabel
import com.privatefix.app.domain.chargingBands
import com.privatefix.app.domain.clampChartWindow
import com.privatefix.app.domain.compareChargingSources
import com.privatefix.app.domain.detectBatteryAnomalies
import com.privatefix.app.domain.detectChargingInterruptions
import com.privatefix.app.domain.detectVoltageSags
import com.privatefix.app.domain.observedCapacityTrend
import com.privatefix.app.domain.previousComparableChartWindow
import com.privatefix.app.domain.reportableObservedCapacity
import com.privatefix.app.domain.reportableTimeToEmpty
import com.privatefix.app.domain.reportableTimeToFull
import com.privatefix.app.domain.reportedBatterySignals
import com.privatefix.app.domain.selectChartWindow
import com.privatefix.app.domain.temperatureHeatmap
import com.privatefix.app.features.diagnostics.DeviceDiagnosticsUiState
import com.privatefix.app.ui.WindowWidthClass
import com.privatefix.app.ui.components.BatteryChartPngSeries
import com.privatefix.app.ui.components.ChartPoint
import com.privatefix.app.ui.components.ChartStats
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.DetailedLineChart
import com.privatefix.app.ui.components.HeatmapCellSpec
import com.privatefix.app.ui.components.HourlyHeatmap
import com.privatefix.app.ui.components.LocalSnackbarHostState
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.NormalizedComparisonChart
import com.privatefix.app.ui.components.NormalizedPoint
import com.privatefix.app.ui.components.NormalizedSeriesSpec
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.components.ScrubActivation
import com.privatefix.app.ui.components.SectionHeader
import com.privatefix.app.ui.components.StatsRow
import com.privatefix.app.ui.components.statusIndicatorColor
import com.privatefix.app.ui.components.writeBatteryChartPng
import com.privatefix.app.ui.label
import com.privatefix.app.ui.rememberWindowWidthClass
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * History and analysis are separate destinations in the medium/expanded
 * list-detail arrangement. Compact keeps the original single scroll, so the
 * enum only drives the wide navigation pane.
 */
private enum class BatteryLabDestination(
    val label: String,
    val description: String,
    val analysisTab: BatteryAnalysisTab? = null,
) {
    LIVE("Live", "Current state, insights and live signals."),
    HISTORY("History", "Saved samples, chart, table and export."),
    SESSIONS("Sessions", "Charging analytics and session list.", BatteryAnalysisTab.SESSIONS),
    CAPACITY("Capacity", "Observed capacity trend.", BatteryAnalysisTab.CAPACITY),
    THERMAL("Thermal", "Hourly temperature heatmap.", BatteryAnalysisTab.THERMAL),
    ELECTRICAL("Electrical", "Charging interruptions and voltage sags.", BatteryAnalysisTab.ELECTRICAL),
}

@Composable
fun BatteryLabScreen(
    uiState: DeviceDiagnosticsUiState,
    samples: List<BatterySample>,
    sessions: List<ChargingSessionEntity>,
    capacitySamples: List<BatteryCapacitySampleEntity>,
    batteryStats: List<BatteryStatsBucketEntity>,
    storedSamples: List<BatterySampleEntity>,
    activeSession: ActiveChargingSession?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val battery = uiState.battery
    val statusPalette = LocalStatusColors.current
    val primaryAccent = MaterialTheme.colorScheme.primary
    val secondaryAccent = MaterialTheme.colorScheme.secondary
    val tertiaryAccent = MaterialTheme.colorScheme.tertiary
    val latestSample = samples.lastOrNull()
    val currentMicroAmps = latestSample?.currentMicroAmps ?: battery?.currentMicroAmps
    val voltageMillivolts = latestSample?.voltageMillivolts ?: battery?.voltageMillivolts
    val temperatureCelsius = latestSample?.temperatureCelsius?.toDouble() ?: battery?.temperatureCelsius
    val latestPower = latestSample?.powerWatts
        ?: battery?.let { info ->
            signedBatteryPowerWatts(
                info.currentMicroAmps,
                info.voltageMillivolts,
                info.status,
            )
        }
    val reportedSignals = remember(battery) { reportedBatterySignals(battery) }

    val chargePoints = remember(samples) {
        samples.mapNotNull { sample ->
            sample.percentage?.let { ChartPoint(sample.timestampMillis, it.toDouble()) }
        }
    }
    val currentPoints = remember(samples) {
        samples.mapNotNull { sample ->
            sample.currentMicroAmps?.let { ChartPoint(sample.timestampMillis, it / 1000.0) }
        }
    }
    val voltagePoints = remember(samples) {
        samples.mapNotNull { sample ->
            sample.voltageMillivolts?.let { ChartPoint(sample.timestampMillis, it / 1000.0) }
        }
    }
    val temperaturePoints = remember(samples) {
        samples.mapNotNull { sample ->
            sample.temperatureCelsius?.let { ChartPoint(sample.timestampMillis, it.toDouble()) }
        }
    }
    val powerPoints = remember(samples) {
        samples.mapNotNull { sample ->
            sample.powerWatts?.let { ChartPoint(sample.timestampMillis, it) }
        }
    }
    // Live power is sign-ambiguous (the platform/OEM decides direction). Reuse
    // the history chart's zero-inclusive policy so a negative reading is drawn
    // below the zero rule instead of being clamped onto the axis floor.
    val powerAxis = remember(powerPoints) {
        PowerAxis.dynamic(powerPoints.map { it.value })
    }

    // Estimates and data-quality scans are O(saved samples). Recompute at most once
    // per minute (or when saved data/status changes) and render immutable strings.
    val insightMinute = System.currentTimeMillis() / 60_000L
    val insights = remember(
        capacitySamples,
        storedSamples,
        sessions,
        battery?.status,
        insightMinute,
    ) {
        buildBatteryInsightsModel(
            samples = samples,
            sessions = sessions,
            capacitySamples = capacitySamples,
            storedSamples = storedSamples,
            status = battery?.status,
        )
    }

    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(
                                CsvExporter.batteryHistory(sessions, capacitySamples)
                                    .toByteArray(),
                            )
                        }
                    }
                }
            }
        }
    }

    val widthClass = rememberWindowWidthClass()
    val liveChartSpecs = listOf(
        LiveChartSpec(
            title = "Charge level",
            shortLabel = "Charge",
            points = chargePoints,
            minValue = 0.0,
            maxValue = 100.0,
            color = primaryAccent,
            formatter = { String.format(Locale.getDefault(), "%.0f%%", it) },
            emptyMessage = "Charge samples appear after the first battery reading.",
        ),
        LiveChartSpec(
            title = "Battery current",
            shortLabel = "Current",
            points = currentPoints,
            minValue = minOf(0.0, currentPoints.minOfOrNull { it.value } ?: 0.0) * 1.1,
            maxValue = maxOf(0.0, currentPoints.maxOfOrNull { it.value } ?: 0.0) * 1.1,
            color = secondaryAccent,
            formatter = { String.format(Locale.getDefault(), "%+.0f mA", it) },
            emptyMessage = "Current is not exposed by this battery driver.",
            minValueSpan = 20.0,
        ),
        LiveChartSpec(
            title = "Battery voltage",
            shortLabel = "Voltage",
            points = voltagePoints,
            minValue = voltagePoints.minOfOrNull { it.value }?.times(0.995),
            maxValue = voltagePoints.maxOfOrNull { it.value }?.times(1.005),
            color = tertiaryAccent,
            formatter = { String.format(Locale.getDefault(), "%.3f V", it) },
            emptyMessage = "Voltage samples unavailable.",
            minValueSpan = 0.1,
        ),
        LiveChartSpec(
            title = "Battery temperature",
            shortLabel = "Temp",
            points = temperaturePoints,
            minValue = temperaturePoints.minOfOrNull { it.value }?.minus(1.0),
            maxValue = temperaturePoints.maxOfOrNull { it.value }?.plus(1.0),
            color = statusPalette.warning,
            formatter = { String.format(Locale.getDefault(), "%.1f °C", it) },
            emptyMessage = "Battery temperature is not exposed by this device.",
            minValueSpan = 1.0,
        ),
        LiveChartSpec(
            title = "Derived power",
            shortLabel = "Power",
            points = powerPoints,
            minValue = powerAxis.first,
            maxValue = powerAxis.second,
            color = statusPalette.success,
            formatter = { formatPowerWatts(it) },
            emptyMessage = "Power is derived when current and voltage are both readable.",
            minValueSpan = 0.5,
            highlightZero = true,
        ),
    )

    val liveItems: LazyListScope.() -> Unit = {
        item {
            LiveStatusCard(
                percentage = battery?.percentage,
                status = battery?.status?.label() ?: "Unknown",
                source = battery?.chargingSource?.label() ?: "Unknown",
                current = currentMicroAmps,
                voltage = voltageMillivolts,
                temperature = temperatureCelsius,
                power = latestPower,
                health = battery?.health?.label() ?: "Unavailable",
                reportedSignals = reportedSignals,
                activeSession = activeSession,
                latestSampleMillis = latestSample?.timestampMillis,
            )
        }
        item { BatteryInsightsCard(insights) }
        item {
            BatteryCoachSection(
                samples = storedSamples,
                sessions = sessions,
                thermalStatus = uiState.thermal,
            )
        }
        item { LiveSignalsCard(specs = liveChartSpecs) }
    }
    val actionRow: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            OutlinedButton(
                onClick = { exportCsv.launch("phone-monitor-battery.csv") },
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Export CSV")
            }
            Button(
                onClick = onRefresh,
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Refresh")
            }
        }
    }

    if (widthClass == WindowWidthClass.Compact) {
        LazyColumn(
            modifier = modifier
                .fillMaxWidth()
                .testTag("battery-compact-list"),
            contentPadding = PaddingValues(
                start = Spacing.screenHorizontal,
                end = Spacing.screenHorizontal,
                top = Spacing.screenTop,
                bottom = Spacing.screenBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            item {
                ScreenHeader(
                    title = "Battery Lab",
                    subtitle = "Live state, saved history and charging analysis.",
                )
            }
            liveItems.invoke(this)
            item {
                HistoryWorkspace(
                    batteryStats = batteryStats,
                    storedSamples = storedSamples,
                    sessions = sessions,
                )
            }
            item {
                AnalysisWorkspace(
                    sessions = sessions,
                    capacitySamples = capacitySamples,
                    storedSamples = storedSamples,
                )
            }
            item { actionRow() }
        }
    } else {
        var destinationName by rememberSaveable {
            mutableStateOf(BatteryLabDestination.LIVE.name)
        }
        val destination = BatteryLabDestination.entries
            .firstOrNull { it.name == destinationName }
            ?: BatteryLabDestination.LIVE
        BackHandler(enabled = destination != BatteryLabDestination.LIVE) {
            destinationName = BatteryLabDestination.LIVE.name
        }
        val detailStateHolder = rememberSaveableStateHolder()
        Row(modifier = modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .width(if (widthClass == WindowWidthClass.Expanded) 320.dp else 250.dp)
                    .fillMaxHeight()
                    .testTag("battery-list-pane"),
                contentPadding = PaddingValues(
                    start = Spacing.screenHorizontal,
                    end = Spacing.md,
                    top = Spacing.screenTop,
                    bottom = Spacing.screenBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                item {
                    ScreenHeader(
                        title = "Battery Lab",
                        subtitle = "Live state, saved history and charging analysis.",
                    )
                }
                item {
                    SectionHeader(title = "History & analysis", hint = "Saved data")
                }
                item {
                    Column {
                        BatteryLabDestination.entries.forEach { option ->
                            BatteryDestinationRow(
                                destination = option,
                                selected = option == destination,
                                onSelect = { destinationName = it.name },
                            )
                        }
                    }
                }
                item {
                    Text(
                        text = "The detail pane keeps the last selection while you switch panes. " +
                            "Back returns to Live.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("battery-detail-pane"),
                contentPadding = PaddingValues(
                    start = Spacing.lg,
                    end = Spacing.screenHorizontal,
                    top = Spacing.screenTop,
                    bottom = Spacing.screenBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.xl),
            ) {
                when (destination) {
                    BatteryLabDestination.LIVE -> liveItems.invoke(this)

                    BatteryLabDestination.HISTORY -> item {
                        detailStateHolder.SaveableStateProvider("detail-history") {
                            HistoryWorkspace(
                                batteryStats = batteryStats,
                                storedSamples = storedSamples,
                                sessions = sessions,
                            )
                        }
                    }

                    else -> item {
                        destination.analysisTab?.let { tab ->
                            detailStateHolder.SaveableStateProvider("detail-${tab.name}") {
                                AnalysisDetail(
                                    tab = tab,
                                    sessions = sessions,
                                    capacitySamples = capacitySamples,
                                    storedSamples = storedSamples,
                                )
                            }
                        }
                    }
                }
                item { actionRow() }
            }
        }
    }
}

@Composable
private fun BatteryDestinationRow(
    destination: BatteryLabDestination,
    selected: Boolean,
    onSelect: (BatteryLabDestination) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                } else {
                    Color.Transparent
                },
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClickLabel = "Open ${destination.label}") { onSelect(destination) }
            .semantics { this.selected = selected }
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
    ) {
        Text(
            text = destination.label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
        Text(
            text = destination.description,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val CHART_TABLE_LABELS = listOf("Chart", "Table")
private val HEATMAP_TABLE_LABELS = listOf("Heatmap", "Table")

/**
 * Connected single-choice control. Scrolls only when the labels cannot fit,
 * so mutually exclusive choices read as one control instead of chip rows.
 */
@Composable
private fun BatterySegmentedChoice(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (labels.size < 2) return
    val scrollState = rememberScrollState()
    Row(modifier = modifier.horizontalScroll(scrollState)) {
        SingleChoiceSegmentedButtonRow {
            labels.forEachIndexed { index, label ->
                SegmentedButton(
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = labels.size,
                    ),
                    label = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun MethodDisclosure(
    text: String,
    collapsedLabel: String = "Method and caveats",
    expandedLabel: String = "Hide method and caveats",
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) expandedLabel else collapsedLabel)
    }
    if (expanded) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class LiveChartSpec(
    val title: String,
    val shortLabel: String,
    val points: List<ChartPoint>,
    val minValue: Double?,
    val maxValue: Double?,
    val color: Color,
    val formatter: (Double) -> String,
    val emptyMessage: String,
    val minValueSpan: Double? = null,
    val highlightZero: Boolean = false,
)

/**
 * One live chart with a signal selector. Replaces the former five-card
 * carousel so there is a single header, legend and Y axis on screen.
 */
@Composable
private fun LiveSignalsCard(specs: List<LiveChartSpec>) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    if (specs.isEmpty()) return
    val spec = specs[selectedIndex.coerceIn(0, specs.lastIndex)]
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "LIVE TELEMETRY",
            title = "Live signals",
            trailing = {
                Text(
                    text = if (spec.points.isEmpty()) "No samples" else "1 s · ${spec.points.size} samples",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        BatterySegmentedChoice(
            labels = specs.map { it.shortLabel },
            selectedIndex = selectedIndex,
            onSelect = { selectedIndex = it },
        )
        Spacer(Modifier.height(Spacing.sm))
        DetailedLineChart(
            points = spec.points,
            title = spec.title,
            valueFormatter = spec.formatter,
            lineColor = spec.color,
            minValue = spec.minValue,
            maxValue = spec.maxValue,
            minValueSpan = spec.minValueSpan,
            expectedIntervalMillis = 1_000L,
            emptyMessage = spec.emptyMessage,
            scrubActivation = ScrubActivation.LongPress,
            highlightZero = spec.highlightZero,
        )
        if (spec.points.size >= 2) {
            Spacer(Modifier.height(Spacing.sm))
            ChartStats(spec.points, spec.formatter)
        }
    }
}

@Composable
private fun LiveStatusCard(
    percentage: Int?,
    status: String,
    source: String,
    current: Int?,
    voltage: Int?,
    temperature: Double?,
    power: Double?,
    health: String,
    reportedSignals: List<ReportedBatterySignal>,
    activeSession: ActiveChargingSession?,
    latestSampleMillis: Long?,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "LIVE STATUS",
            title = "Battery state",
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = percentage?.let { "$it%" } ?: "—",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Source · $source · Android health code · $health",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = latestSampleMillis?.let { "Latest sample · ${formatDateTime(it)}" }
                ?: "No foreground sample yet · showing the last battery broadcast",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        ConsoleDivider()
        Spacer(Modifier.height(Spacing.sm))
        // Charging state is the header above; these four measured/derived
        // values stay together so they are read as one telemetry group.
        Text(
            text = "Measured now",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xs))
        val currentText = current?.let { formatSignedMilliamps(it) } ?: "Unavailable"
        val voltageText = voltage?.let(::formatVoltage) ?: "Unavailable"
        val powerText = power?.let(::formatPowerWatts) ?: "Unavailable"
        val temperatureText = temperature?.let(::formatTemperature) ?: "Unavailable"
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // Wide windows get one telemetry row; compact windows keep 2×2 so
            // long fallbacks ("Unavailable") never crowd the value column.
            if (maxWidth >= 640.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    MetricCell("Current", currentText, modifier = Modifier.weight(1f))
                    MetricCell("Voltage", voltageText, modifier = Modifier.weight(1f))
                    MetricCell("Power", powerText, modifier = Modifier.weight(1f))
                    MetricCell("Temperature", temperatureText, modifier = Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        MetricCell("Current", currentText, modifier = Modifier.weight(1f))
                        MetricCell("Voltage", voltageText, modifier = Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        MetricCell("Power", powerText, modifier = Modifier.weight(1f))
                        MetricCell("Temperature", temperatureText, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Text(
            text = "Unavailable readings are never shown as zero.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.sm),
        )
        if (reportedSignals.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            ConsoleDivider()
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Reported by this device",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Spacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                reportedSignals.forEach { signal ->
                    MetricCell(
                        label = signal.label,
                        value = signal.value,
                        supporting = signal.sourceLabel,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                text = "Design capacity is not published by Android.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
        MethodDisclosure(
            text = "Current sign comes from the platform and varies by OEM: treat direction " +
                "as advisory, magnitude as measured. Cycle count and capacity level appear " +
                "only when this device reports them; Android publishes no design capacity.",
            collapsedLabel = "Reading notes",
            expandedLabel = "Hide reading notes",
        )
        activeSession?.let { session ->
            Spacer(Modifier.height(Spacing.sm))
            ConsoleDivider()
            Text(
                text = "Active session · ${formatDateTime(session.startedAtMillis)} · " +
                    "${session.source.label()} · ${session.sampleCount} samples",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryWorkspace(
    batteryStats: List<BatteryStatsBucketEntity>,
    storedSamples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
) {
    var range by rememberSaveable { mutableStateOf(BatteryHistoryRange.HOURS) }
    var metric by rememberSaveable { mutableStateOf(BatteryMetric.CHARGE) }
    var showTable by rememberSaveable { mutableStateOf(false) }
    var zoomIndex by rememberSaveable { mutableIntStateOf(POWER_ZOOM_SPANS.lastIndex) }
    var chartWindowEnd by rememberSaveable { mutableStateOf<Long?>(null) }
    var brushStartMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var brushEndMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var brushMode by rememberSaveable { mutableStateOf(false) }
    var comparePeriods by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(range, zoomIndex) {
        chartWindowEnd = null
        brushStartMillis = null
        brushEndMillis = null
        comparePeriods = false
    }
    val now = System.currentTimeMillis()
    // Only the minute boundary can change which samples fall inside the window.
    val windowKey = now / 60_000L
    val useRawSamples = range == BatteryHistoryRange.HOURS
    val zoomWindowMillis = if (range == BatteryHistoryRange.HOURS) {
        POWER_ZOOM_SPANS[zoomIndex].millis
    } else {
        range.windowMillis
    }
    val availableStart = storedSamples.minOfOrNull { it.timestampMillis } ?: now
    val activeWindowEnd = (chartWindowEnd ?: now).coerceIn(availableStart, now)
    val windowStart = maxOf(availableStart, activeWindowEnd - zoomWindowMillis)
    val visibleWindow = BatteryChartWindow(windowStart, activeWindowEnd)
    // Key on the minute bucket and the explicit pan endpoint. Keying on the
    // derived `visibleWindow` (or `activeWindowEnd`, which contains "now")
    // would invalidate this cache on every recomposition.
    val rawSamples = remember(storedSamples, range, windowKey, zoomWindowMillis, chartWindowEnd) {
        if (useRawSamples) storedSamples
            .filter { it.timestampMillis >= visibleWindow.startMillis && it.timestampMillis < visibleWindow.endMillis }
            .sortedBy { it.timestampMillis }
        else emptyList()
    }
    val allHistoryPoints = remember(storedSamples, batteryStats, useRawSamples, range, metric) {
        if (useRawSamples) storedSamples.sortedBy { it.timestampMillis }.mapNotNull { sample ->
            sample.chartValue(metric)?.let { ChartPoint(sample.timestampMillis, it) }
        } else batteryStats.asSequence()
            .filter { it.granularity == range.granularity.name }
            .sortedBy { it.bucketStartMillis }
            .mapNotNull { bucket -> bucket.chartValue(metric)?.let { ChartPoint(bucket.bucketStartMillis, it) } }
            .toList()
    }
    val historyStart = allHistoryPoints.firstOrNull()?.timestampMillis ?: now
    val historyLast = allHistoryPoints.lastOrNull()?.timestampMillis ?: now
    val historyEnd = saturatingAdd(historyLast, if (useRawSamples) 60_000L else range.intervalMillis)
    val boundedSelection = if (brushStartMillis != null && brushEndMillis != null) {
        selectChartWindow(brushStartMillis!!, brushEndMillis!!, historyStart, historyEnd)
    } else null
    val previousWindow = boundedSelection?.let(::previousComparableChartWindow)
    val previousPoints = remember(previousWindow, allHistoryPoints) {
        previousWindow?.let { window ->
            allHistoryPoints.filter {
                it.timestampMillis >= window.startMillis && it.timestampMillis < window.endMillis
            }
        }.orEmpty()
    }
    val selectedPoints = remember(boundedSelection, allHistoryPoints) {
        boundedSelection?.let { window ->
            allHistoryPoints.filter {
                it.timestampMillis >= window.startMillis && it.timestampMillis < window.endMillis
            }
        }.orEmpty()
    }
    val filtered = remember(batteryStats, range, windowKey) {
        if (useRawSamples) {
            emptyList()
        } else {
            batteryStats
                .filter {
                    it.granularity == range.granularity.name &&
                        it.bucketStartMillis >= now - range.windowMillis
                }
                .sortedBy { it.bucketStartMillis }
        }
    }
    val points = remember(rawSamples, filtered, useRawSamples, metric) {
        if (useRawSamples) {
            rawSamples.mapNotNull { sample ->
                sample.chartValue(metric)?.let { ChartPoint(sample.timestampMillis, it) }
            }
        } else {
            filtered.mapNotNull { bucket ->
                bucket.chartValue(metric)?.let { ChartPoint(bucket.bucketStartMillis, it) }
            }
        }
    }
    val weighted = remember(rawSamples, filtered, useRawSamples, metric) {
        if (useRawSamples) {
            rawSamples.mapNotNull { it.chartValue(metric) }.average().takeIf { !it.isNaN() }
        } else {
            filtered.weightedAverage(metric)
        }
    }
    val sampleCount = remember(rawSamples, filtered, useRawSamples) {
        if (useRawSamples) rawSamples.size else filtered.sumOf { it.sampleCount }
    }
    val selectedPeriodBuckets = if (comparePeriods && boundedSelection != null && !useRawSamples) {
        batteryStats.filter {
            it.granularity == range.granularity.name &&
                it.bucketStartMillis >= boundedSelection.startMillis &&
                it.bucketStartMillis < boundedSelection.endMillis
        }
    } else emptyList()
    val displayedWeighted = if (comparePeriods && boundedSelection != null) {
        if (useRawSamples) selectedPoints.map { it.value }.average().takeIf { it.isFinite() }
        else selectedPeriodBuckets.weightedAverage(metric)
    } else weighted
    val displayedSampleCount = if (comparePeriods && boundedSelection != null) {
        if (useRawSamples) storedSamples.count {
            it.timestampMillis >= boundedSelection.startMillis && it.timestampMillis < boundedSelection.endMillis
        } else selectedPeriodBuckets.sumOf { it.sampleCount }
    } else sampleCount
    val zoomSpan = POWER_ZOOM_SPANS[zoomIndex]
    val chartDomainStart = points.firstOrNull()?.timestampMillis ?: 0L
    val chartDomainEnd = if (useRawSamples) activeWindowEnd else now
    val visibleChargingBands = remember(
        sessions,
        points,
        useRawSamples,
        chartWindowEnd,
        windowKey,
    ) {
        if (points.isEmpty()) {
            emptyList()
        } else {
            chargingBands(sessions, chartDomainStart, chartDomainEnd)
        }
    }
    val shadedRanges = remember(visibleChargingBands) {
        visibleChargingBands.map { it.startMillis..it.endMillis }
    }
    val shadedMinutes = remember(visibleChargingBands) {
        visibleChargingBands.sumOf { (it.endMillis - it.startMillis) / 60_000L }
    }
    val shadedCaption = if (points.isEmpty()) {
        null
    } else if (visibleChargingBands.isEmpty()) {
        "No recorded charging session overlaps this view · discharge intervals are not annotated " +
            "because saved samples store no charge status."
    } else {
        "Hatched/edged = recorded charging session · ${visibleChargingBands.size} interval(s) · " +
            "$shadedMinutes min in view. Discharge intervals are not annotated: saved samples " +
            "store no charge status."
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportColor = metric.color().toArgb()
    val snackbar = LocalSnackbarHostState.current
    val exportVisible = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        if (uri == null) {
            scope.launch { snackbar?.showSnackbar("Chart PNG export cancelled") }
        } else scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("Could not open the selected document")
                    output.use { stream ->
                        val values = points.map { it.value }
                        val (minValue, maxValue) = if (metric == BatteryMetric.POWER) {
                            PowerAxis.dynamic(values)
                        } else {
                            val min = values.minOrNull() ?: 0.0
                            val max = values.maxOrNull() ?: 1.0
                            bucketAxisMin(metric, min) to bucketAxisMax(metric, max)
                        }
                        check(writeBatteryChartPng(
                            stream,
                            "${metric.label} · ${range.label} · ${zoomSpan.label}",
                            listOf(BatteryChartPngSeries(metric.label, points, exportColor)),
                            minValue,
                            maxValue,
                            expectedIntervalMillis = if (useRawSamples) 60_000L else range.intervalMillis,
                            shadedBands = shadedRanges,
                            domainStartMillis = chartDomainStart,
                            domainEndMillis = chartDomainEnd,
                        )) { "Could not encode the PNG image" }
                    }
                }
            }
            if (result.isSuccess) snackbar?.showSnackbar("Chart PNG exported")
            else result.exceptionOrNull()?.let { snackbar?.showSnackbar("Chart PNG export failed: ${it.message ?: "write error"}") }
        }
    }

    ConsolePanel {
        PanelHeader(
            kicker = "HISTORY",
            title = "Saved history",
            trailing = {
                Text(
                    text = "${points.size} points",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = "Range",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BatterySegmentedChoice(
            labels = remember { BatteryHistoryRange.entries.map { it.label } },
            selectedIndex = range.ordinal,
            onSelect = { range = BatteryHistoryRange.entries[it] },
        )
        if (range == BatteryHistoryRange.HOURS) {
            Spacer(Modifier.height(Spacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Zoom window",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = zoomSpan.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = zoomIndex.toFloat(),
                onValueChange = { zoomIndex = it.roundToInt().coerceIn(0, POWER_ZOOM_SPANS.lastIndex) },
                valueRange = 0f..POWER_ZOOM_SPANS.lastIndex.toFloat(),
                steps = POWER_ZOOM_SPANS.size - 2,
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "5 min",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "24 h",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Metric",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BatterySegmentedChoice(
            labels = remember { BatteryMetric.entries.map { it.label } },
            selectedIndex = metric.ordinal,
            onSelect = { metric = BatteryMetric.entries[it] },
        )
        Spacer(Modifier.height(Spacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BatterySegmentedChoice(
                labels = CHART_TABLE_LABELS,
                selectedIndex = if (showTable) 1 else 0,
                onSelect = { showTable = it == 1 },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            OutlinedButton(
                onClick = {
                    exportVisible.launch(
                        "phone-monitor-${metric.label.lowercase()}-${zoomSpan.label.replace(" ", "")}.png",
                    )
                },
                enabled = points.isNotEmpty(),
                shape = MaterialTheme.shapes.small,
            ) {
                Text("Export PNG")
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            FilterChip(
                selected = brushMode,
                onClick = { brushMode = !brushMode },
                label = { Text(if (brushMode) "Brush: on" else "Brush range") },
            )
            if (brushStartMillis != null && brushEndMillis != null) {
                TextButton(
                    onClick = {
                        brushStartMillis = null
                        brushEndMillis = null
                        comparePeriods = false
                    },
                ) {
                    Text("Clear range")
                }
            }
            FilterChip(
                selected = comparePeriods,
                enabled = boundedSelection != null,
                onClick = { comparePeriods = !comparePeriods },
                label = { Text("Compare periods") },
            )
        }
        boundedSelection?.let { selection ->
            Text(
                text = "Selected ${formatDateTime(selection.startMillis)} – ${formatDateTime(selection.endMillis)} · ${selectedPoints.size} points",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        if (points.isEmpty()) {
            Text(
                text = "No samples yet. Samples appear once per minute while the app is open.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (showTable) {
            BucketTable(points = points, metric = metric)
            Spacer(Modifier.height(Spacing.sm))
            StatsRow(
                leftLabel = if (useRawSamples) "Average" else "Sample-weighted avg",
                leftValue = weighted?.let(metric::format) ?: "—",
                rightLabel = "Samples",
                rightValue = sampleCount.toString(),
            )
            Text(
                text = "Table shows bucket averages; min/max omitted.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Spacing.sm))
            Text("Charging session shading", style = MaterialTheme.typography.titleSmall)
            if (visibleChargingBands.isEmpty()) {
                Text(
                    text = "No recorded charging session overlaps this view. Discharge shading is " +
                        "unavailable because saved samples store no charge status.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                visibleChargingBands.forEach { band ->
                    Text(
                        text = "${formatDateTime(band.startMillis)} – ${formatDateTime(band.endMillis)} · " +
                            "${band.source.label()} · ${formatDuration(band.endMillis - band.startMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        } else {
            val (minValue, maxValue) = remember(points, metric) {
                if (metric == BatteryMetric.POWER) {
                    PowerAxis.dynamic(points.map { it.value })
                } else {
                    val values = points.map { it.value }
                    bucketAxisMin(metric, values.min()) to bucketAxisMax(metric, values.max())
                }
            }
            DetailedLineChart(
                points = points,
                title = if (range == BatteryHistoryRange.HOURS) {
                    "${metric.label} · ${zoomSpan.label} window"
                } else {
                    "${metric.label} · ${range.label}"
                },
                valueFormatter = { metric.format(it) },
                lineColor = metric.color(),
                minValue = minValue,
                maxValue = if (maxValue == minValue) maxValue + 1.0 else maxValue,
                minValueSpan = when (metric) {
                    BatteryMetric.VOLTAGE -> 0.1
                    BatteryMetric.TEMPERATURE -> 1.0
                    BatteryMetric.POWER -> 0.1
                    BatteryMetric.CURRENT -> 20.0
                    BatteryMetric.CHARGE -> null
                },
                expectedIntervalMillis = if (useRawSamples) 60_000L else range.intervalMillis,
                allowSinglePoint = true,
                endTimestampMillis = if (useRawSamples) activeWindowEnd else now,
                highlightZero = metric == BatteryMetric.POWER,
                panEnabled = range == BatteryHistoryRange.HOURS && !brushMode,
                brushEnabled = brushMode,
                brushRangeMillis = boundedSelection?.let { it.startMillis..it.endMillis },
                onPanByMillis = { delta ->
                    val desiredEnd = (activeWindowEnd + delta).coerceIn(availableStart, now)
                    chartWindowEnd = clampChartWindow(
                        BatteryChartWindow(desiredEnd - zoomWindowMillis, desiredEnd),
                        availableStart,
                        now,
                    ).endMillis
                },
                onBrushSelected = { start, end ->
                    val selection = selectChartWindow(start, end, historyStart, historyEnd)
                    brushStartMillis = selection.startMillis
                    brushEndMillis = selection.endMillis
                },
                shadedRanges = shadedRanges,
                shadedColor = MaterialTheme.colorScheme.tertiary,
                shadedCaption = shadedCaption,
            )
            if (comparePeriods && boundedSelection != null) {
                Spacer(Modifier.height(Spacing.sm))
                if (previousPoints.isNotEmpty() && selectedPoints.isNotEmpty()) {
                    val compareValues = previousPoints.map { it.value } + selectedPoints.map { it.value }
                    val (compareMin, compareMax) = if (metric == BatteryMetric.POWER) {
                        PowerAxis.dynamic(compareValues)
                    } else {
                        val low = compareValues.minOrNull() ?: 0.0
                        val high = compareValues.maxOrNull() ?: 1.0
                        bucketAxisMin(metric, low) to bucketAxisMax(metric, high)
                    }
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val sideBySide = maxWidth >= 720.dp
                        if (sideBySide) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                ComparisonPeriodChart(
                                    periodLabel = "PREVIOUS",
                                    points = previousPoints,
                                    metricLabel = metric.label,
                                    valueFormatter = { metric.format(it) },
                                    lineColor = metric.color(),
                                    minValue = compareMin,
                                    maxValue = compareMax,
                                    expectedIntervalMillis = if (useRawSamples) 60_000L else range.intervalMillis,
                                    highlightZero = metric == BatteryMetric.POWER,
                                    modifier = Modifier.weight(1f),
                                )
                                ComparisonPeriodChart(
                                    periodLabel = "SELECTED",
                                    points = selectedPoints,
                                    metricLabel = metric.label,
                                    valueFormatter = { metric.format(it) },
                                    lineColor = metric.color(),
                                    minValue = compareMin,
                                    maxValue = compareMax,
                                    expectedIntervalMillis = if (useRawSamples) 60_000L else range.intervalMillis,
                                    highlightZero = metric == BatteryMetric.POWER,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                ComparisonPeriodChart(
                                    periodLabel = "PREVIOUS",
                                    points = previousPoints,
                                    metricLabel = metric.label,
                                    valueFormatter = { metric.format(it) },
                                    lineColor = metric.color(),
                                    minValue = compareMin,
                                    maxValue = compareMax,
                                    expectedIntervalMillis = if (useRawSamples) 60_000L else range.intervalMillis,
                                    highlightZero = metric == BatteryMetric.POWER,
                                )
                                ComparisonPeriodChart(
                                    periodLabel = "SELECTED",
                                    points = selectedPoints,
                                    metricLabel = metric.label,
                                    valueFormatter = { metric.format(it) },
                                    lineColor = metric.color(),
                                    minValue = compareMin,
                                    maxValue = compareMax,
                                    expectedIntervalMillis = if (useRawSamples) 60_000L else range.intervalMillis,
                                    highlightZero = metric == BatteryMetric.POWER,
                                )
                            }
                        }
                    }
                    StatsRow(
                        leftLabel = "Previous avg",
                        leftValue = previousPoints.map { it.value }.average().let(metric::format),
                        rightLabel = "Selected avg",
                        rightValue = selectedPoints.map { it.value }.average().let(metric::format),
                    )
                } else Text(
                    text = "Not enough persisted points in both equal-duration periods to compare.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            val statPoints = if (comparePeriods && boundedSelection != null) selectedPoints else points
            Text(
                text = "MIN ${statPoints.minOfOrNull { it.value }?.let(metric::format) ?: "—"} · " +
                    "MAX ${statPoints.maxOfOrNull { it.value }?.let(metric::format) ?: "—"} · " +
                    "${if (useRawSamples) "AVG" else "WTD AVG"} " +
                    "${displayedWeighted?.let(metric::format) ?: "—"} · N $displayedSampleCount",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (useRawSamples) {
                    "Raw minute samples · ${zoomSpan.label} window"
                } else {
                    "Bucket averages · ${range.intervalLabel}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MethodDisclosure(
                text = if (useRawSamples) {
                    "Charge is +W, discharge is −W. Dotted segments bridge sampling gaps; " +
                        "only saved samples are plotted."
                } else {
                    "Bucket averages use ${range.intervalLabel} intervals. Min/max are " +
                        "bucket-average extrema, not raw samples. Monthly buckets are retained."
                },
            )
        }
    }
}

private enum class BatteryAnalysisTab(val label: String) {
    SESSIONS("Sessions"),
    CAPACITY("Capacity"),
    THERMAL("Thermal"),
    ELECTRICAL("Electrical"),
}

/**
 * Secondary analyses share one selector instead of stacking five cards on the
 * main scroll. The saveable state holder keeps each tab's table/selection
 * choices when the user switches away and back.
 */
@Composable
private fun AnalysisWorkspace(
    sessions: List<ChargingSessionEntity>,
    capacitySamples: List<BatteryCapacitySampleEntity>,
    storedSamples: List<BatterySampleEntity>,
) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val tabs = BatteryAnalysisTab.entries
    val selected = tabs[selectedIndex.coerceIn(0, tabs.lastIndex)]
    val stateHolder = rememberSaveableStateHolder()
    Column {
        SectionHeader(title = "Analysis", hint = "Saved data")
        ScrollableTabRow(
            selectedTabIndex = selected.ordinal,
            modifier = Modifier.fillMaxWidth(),
            containerColor = Color.Transparent,
            edgePadding = 0.dp,
            divider = {},
        ) {
            tabs.forEach { tab ->
                Tab(
                    selected = tab == selected,
                    onClick = { selectedIndex = tab.ordinal },
                    text = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(Spacing.md))
        stateHolder.SaveableStateProvider(selected.name) {
            AnalysisTabContent(
                tab = selected,
                sessions = sessions,
                capacitySamples = capacitySamples,
                storedSamples = storedSamples,
            )
        }
    }
}

/**
 * Same tab body used by the compact tab row and the wide detail pane, so the
 * medium/expanded arrangement does not fork the analysis content.
 */
@Composable
private fun AnalysisDetail(
    tab: BatteryAnalysisTab,
    sessions: List<ChargingSessionEntity>,
    capacitySamples: List<BatteryCapacitySampleEntity>,
    storedSamples: List<BatterySampleEntity>,
) {
    val stateHolder = rememberSaveableStateHolder()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(title = "Analysis", hint = tab.label)
        stateHolder.SaveableStateProvider("wide-${tab.name}") {
            AnalysisTabContent(
                tab = tab,
                sessions = sessions,
                capacitySamples = capacitySamples,
                storedSamples = storedSamples,
            )
        }
    }
}

@Composable
private fun AnalysisTabContent(
    tab: BatteryAnalysisTab,
    sessions: List<ChargingSessionEntity>,
    capacitySamples: List<BatteryCapacitySampleEntity>,
    storedSamples: List<BatterySampleEntity>,
) {
    when (tab) {
        BatteryAnalysisTab.SESSIONS -> Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            SessionAnalyticsCard(sessions = sessions)
            SessionComparisonCard(sessions = sessions, storedSamples = storedSamples)
            if (sessions.size >= 2) {
                SessionTrendCharts(sessions)
            }
            if (sessions.isNotEmpty()) {
                SessionListCard(sessions)
            }
        }

        BatteryAnalysisTab.CAPACITY -> BatteryHealthTrendCard(
            capacitySamples = capacitySamples,
            sessions = sessions,
        )

        BatteryAnalysisTab.THERMAL -> TemperatureHeatmapCard(
            storedSamples = storedSamples,
            sessions = sessions,
        )

        BatteryAnalysisTab.ELECTRICAL -> Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            ChargingInterruptionCard(
                sessions = sessions,
                storedSamples = storedSamples,
            )
            VoltageSagCard(sessions = sessions, storedSamples = storedSamples)
        }
    }
}

@Composable
private fun BucketTable(points: List<ChartPoint>, metric: BatteryMetric) {
    val rows = points.takeLast(30).reversed()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "TIME",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = metric.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        rows.forEach { point ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = formatDateTime(point.timestampMillis),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = metric.format(point.value),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (points.size > rows.size) {
            Text(
                text = "Showing the newest ${rows.size} of ${points.size} points.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class BatteryInsightsModel(
    val timeToFull: String,
    val timeToEmpty: String,
    val observedCapacity: String?,
    val capacityCollecting: String?,
    val dataQuality: String,
    val capacityBasis: String,
    val timeToFullBasis: String?,
    val timeToEmptyBasis: String?,
    val anomalies: List<BatteryAnomaly>,
)

private fun buildBatteryInsightsModel(
    samples: List<BatterySample>,
    sessions: List<ChargingSessionEntity>,
    capacitySamples: List<BatteryCapacitySampleEntity>,
    storedSamples: List<BatterySampleEntity>,
    status: BatteryStatus?,
): BatteryInsightsModel {
    val now = System.currentTimeMillis()
    val quality = assessDataQuality(storedSamples, now)
    val timeToFull = reportableTimeToFull(samples, now, status)
    val timeToEmpty = reportableTimeToEmpty(samples, now, status)
    val capacity = reportableObservedCapacity(capacitySamples, sessions)
    return BatteryInsightsModel(
        timeToFull = timeToFull
            ?.let { "${it.value / 60_000} min · ${it.confidence.name.lowercase()}" }
            ?: if (status == BatteryStatus.CHARGING) "Collecting trend" else "Not charging",
        timeToEmpty = timeToEmpty
            ?.let { "${it.value / 60_000} min · ${it.confidence.name.lowercase()}" }
            ?: if (status == BatteryStatus.DISCHARGING) "Collecting trend" else "Not discharging",
        observedCapacity = capacity
            ?.let { "%.0f mAh · ${it.confidence.name.lowercase()}".format(it.value) },
        capacityCollecting = if (capacity == null) {
            capacityCollectingLabel(capacitySamples, sessions)
        } else {
            null
        },
        dataQuality = "Data quality · ${quality.label} (${quality.score}/100) · " +
            "${quality.samples} saved samples, ${quality.gaps} gaps, " +
            "${quality.duplicateTimestamps} duplicate timestamps" +
            if (quality.stale) ", stale" else "",
        capacityBasis = capacity?.basis
            ?: "Health and capacity numbers need at least " +
            "$HEALTH_REQUIRED_QUALIFYING_SESSIONS completed sessions covering " +
            "$HEALTH_SESSION_MIN_CHARGE_SPAN percentage points of charge and medium " +
            "confidence. No capacity is estimated before then.",
        timeToFullBasis = timeToFull?.basis,
        timeToEmptyBasis = timeToEmpty?.basis,
        anomalies = detectBatteryAnomalies(samples, now, status = status),
    )
}

@Composable
private fun BatteryInsightsCard(model: BatteryInsightsModel) {
    var showMethod by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(kicker = "ESTIMATES", title = "Battery estimates")
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell(
                "Time to full",
                model.timeToFull,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                "Time to empty",
                model.timeToEmpty,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        val capacityValue = model.observedCapacity
        if (capacityValue != null) {
            MetricCell(
                label = "Observed capacity",
                value = capacityValue,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                text = model.capacityCollecting ?: "Collecting data",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = model.dataQuality,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        if (model.anomalies.isEmpty()) {
            Text(
                "No recent temperature, level-drop, or stalled-charge anomaly was detected.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            model.anomalies.forEach { anomaly ->
                Text(
                    "· ${anomaly.label}: ${anomaly.detail}",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalStatusColors.current.warning,
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        TextButton(onClick = { showMethod = !showMethod }) {
            Text(if (showMethod) "Hide method and caveats" else "Method and caveats")
        }
        if (showMethod) {
            Text(
                text = model.capacityBasis,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            model.timeToFullBasis?.let {
                Text(
                    text = "Time-to-full basis: $it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            model.timeToEmptyBasis?.let {
                Text(
                    text = "Time-to-empty basis: $it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Estimates extrapolate recent trends, not device load.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Observed capacity is not official battery health. " +
                    "Android publishes no design capacity.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SessionAnalyticsCard(sessions: List<ChargingSessionEntity>) {
    val completed = remember(sessions) { sessions.sortedBy { it.startedAtMillis } }
    val totalDuration = remember(completed) { completed.sumOf { it.durationMillis } }
    val avgPower = remember(completed) {
        completed.mapNotNull { it.averagePowerWatts }.average().takeIf { !it.isNaN() }
    }
    val peakTemp = remember(completed) {
        completed.mapNotNull { it.maxTemperatureCelsius }.maxOrNull()
    }
    val sources = remember(sessions) {
        compareChargingSources(sessions).filterKeys { it != ChargingSource.NONE }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "SESSION ANALYTICS",
            title = "Observed charging",
            trailing = {
                Text(
                    text = "${completed.size}",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell("Sessions", completed.size.toString(), modifier = Modifier.weight(1f))
            MetricCell("Total time", formatDuration(totalDuration), modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MetricCell(
                "Avg power",
                avgPower?.let { formatPowerWatts(it) } ?: "Unavailable",
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                "Peak temp",
                peakTemp?.let { formatTemperature(it.toDouble()) } ?: "Unavailable",
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = "Sessions require the optional foreground monitor and a charging disconnect.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            ConsoleDivider()
            Spacer(Modifier.height(Spacing.sm))
            Text("Charging source comparison", style = MaterialTheme.typography.titleSmall)
            Text(
                "Observations, not a source ranking.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            sources.forEach { (source, stats) ->
                Text(
                    "${source.name}: ${stats.sessions} session(s), avg ${stats.averageDurationMillis / 60_000} min" +
                        (stats.averagePowerWatts?.let { ", %.1f W".format(it) } ?: "") +
                        (if (stats.stalledSessions > 0) ", ${stats.stalledSessions} no-gain" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private enum class SessionTrendMetric(
    val label: String,
    val shortLabel: String,
    val emptyMessage: String,
    val minValueSpan: Double? = null,
) {
    DURATION(
        label = "Session duration",
        shortLabel = "Duration",
        emptyMessage = "Two completed sessions are required for a trend.",
    ),
    POWER(
        label = "Average charging power",
        shortLabel = "Power",
        emptyMessage = "Power was not reported for enough sessions.",
        minValueSpan = 0.1,
    ),
    TEMPERATURE(
        label = "Peak battery temperature",
        shortLabel = "Temp",
        emptyMessage = "Temperature was not reported for enough sessions.",
        minValueSpan = 1.0,
    ),
}

@Composable
private fun SessionTrendCharts(sessions: List<ChargingSessionEntity>) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val metrics = SessionTrendMetric.entries
    val selected = metrics[selectedIndex.coerceIn(0, metrics.lastIndex)]
    val ordered = remember(sessions) { sessions.sortedBy { it.startedAtMillis }.takeLast(20) }
    val durationPoints = remember(ordered) {
        ordered.map { ChartPoint(it.startedAtMillis, it.durationMillis / 3_600_000.0) }
    }
    val powerPoints = remember(ordered) {
        ordered.mapNotNull { session ->
            session.averagePowerWatts?.let { ChartPoint(session.startedAtMillis, it.toDouble()) }
        }
    }
    val temperaturePoints = remember(ordered) {
        ordered.mapNotNull { session ->
            session.maxTemperatureCelsius?.let { ChartPoint(session.startedAtMillis, it.toDouble()) }
        }
    }
    val points = when (selected) {
        SessionTrendMetric.DURATION -> durationPoints
        SessionTrendMetric.POWER -> powerPoints
        SessionTrendMetric.TEMPERATURE -> temperaturePoints
    }
    val formatter: (Double) -> String = when (selected) {
        SessionTrendMetric.DURATION -> { value ->
            formatDuration((value * 3_600_000).toLong())
        }
        SessionTrendMetric.POWER -> { value -> formatPowerWatts(value) }
        SessionTrendMetric.TEMPERATURE -> { value -> formatTemperature(value) }
    }
    val lineColor = when (selected) {
        SessionTrendMetric.DURATION -> MaterialTheme.colorScheme.primary
        SessionTrendMetric.POWER -> MaterialTheme.colorScheme.secondary
        SessionTrendMetric.TEMPERATURE -> LocalStatusColors.current.warning
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "SESSION TRENDS",
            title = "Across sessions",
            trailing = {
                Text(
                    text = "${ordered.size} recent",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        BatterySegmentedChoice(
            labels = metrics.map { it.shortLabel },
            selectedIndex = selectedIndex,
            onSelect = { selectedIndex = it },
        )
        Spacer(Modifier.height(Spacing.sm))
        DetailedLineChart(
            points = points,
            title = selected.label,
            valueFormatter = formatter,
            lineColor = lineColor,
            expectedIntervalMillis = null,
            emptyMessage = selected.emptyMessage,
            minValueSpan = selected.minValueSpan,
            connectPoints = false,
        )
        if (points.size >= 2) {
            Spacer(Modifier.height(Spacing.sm))
            ChartStats(points, formatter)
        }
        Text(
            text = "Each dot = one completed session · X = start time",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SessionListCard(sessions: List<ChargingSessionEntity>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "SESSION LOG",
            title = "Recent sessions",
            trailing = {
                Text(
                    text = "Latest ${minOf(12, sessions.size)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        sessions.sortedByDescending { it.startedAtMillis }.take(12).forEachIndexed { index, session ->
            if (index > 0) {
                Spacer(Modifier.height(Spacing.sm))
                ConsoleDivider()
                Spacer(Modifier.height(Spacing.sm))
            }
            SessionHistoryRow(session)
        }
        if (sessions.size > 12) {
            Text(
                text = "Showing 12 of ${sessions.size}. Export CSV for the complete local history.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

@Composable
private fun SessionHistoryRow(session: ChargingSessionEntity) {
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${formatDateTime(session.startedAtMillis)} → ${formatDateTime(session.endedAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${session.startPercentage?.let { "$it%" } ?: "—"} → ${session.endPercentage?.let { "$it%" } ?: "—"} · ${session.source}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = formatDuration(session.durationMillis),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(
                text = "AVG ${session.averagePowerWatts?.let { formatPowerWatts(it.toDouble()) } ?: "—"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "PEAK ${session.maxTemperatureCelsius?.let { formatTemperature(it.toDouble()) } ?: "—"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (session.observedOnly) {
                Text(
                    text = "PARTIAL",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun BatterySampleEntity.chartValue(metric: BatteryMetric): Double? = when (metric) {
    BatteryMetric.CHARGE -> percentage?.toDouble()
    BatteryMetric.CURRENT -> currentMicroAmps?.div(1000.0)
    BatteryMetric.VOLTAGE -> voltageMillivolts?.div(1000.0)
    BatteryMetric.TEMPERATURE -> temperatureCelsius?.toDouble()
    BatteryMetric.POWER -> powerWatts
}

private data class PowerZoomSpan(val label: String, val millis: Long)

private val POWER_ZOOM_SPANS = listOf(
    PowerZoomSpan("5 min", 5L * 60L * 1000L),
    PowerZoomSpan("10 min", 10L * 60L * 1000L),
    PowerZoomSpan("15 min", 15L * 60L * 1000L),
    PowerZoomSpan("30 min", 30L * 60L * 1000L),
    PowerZoomSpan("1 h", 60L * 60L * 1000L),
    PowerZoomSpan("2 h", 2L * 60L * 60L * 1000L),
    PowerZoomSpan("3 h", 3L * 60L * 60L * 1000L),
    PowerZoomSpan("6 h", 6L * 60L * 60L * 1000L),
    PowerZoomSpan("12 h", 12L * 60L * 60L * 1000L),
    PowerZoomSpan("24 h", 24L * 60L * 60L * 1000L),
)

private enum class BatteryHistoryRange(
    val label: String,
    val granularity: BatteryStatsGranularity,
    val windowMillis: Long,
    val intervalMillis: Long,
    val intervalLabel: String,
) {
    HOURS("24H", BatteryStatsGranularity.HOUR, 24L * 60L * 60L * 1000L, 60L * 60L * 1000L, "hourly"),
    WEEK("7D", BatteryStatsGranularity.DAY, 7L * 24L * 60L * 60L * 1000L, 24L * 60L * 60L * 1000L, "daily"),
    MONTH("30D", BatteryStatsGranularity.WEEK, 30L * 24L * 60L * 60L * 1000L, 7L * 24L * 60L * 60L * 1000L, "weekly"),
    YEAR("1Y", BatteryStatsGranularity.MONTH, 365L * 24L * 60L * 60L * 1000L, 30L * 24L * 60L * 60L * 1000L, "monthly"),
}

private enum class BatteryMetric(val label: String) {
    CHARGE("Charge"),
    CURRENT("Current"),
    VOLTAGE("Voltage"),
    TEMPERATURE("Temp"),
    POWER("Power"),
}

private fun BatteryStatsBucketEntity.chartValue(metric: BatteryMetric): Double? = when (metric) {
    BatteryMetric.CHARGE -> avgPercentage
    BatteryMetric.CURRENT -> avgCurrentMicroAmps?.div(1000.0)
    BatteryMetric.VOLTAGE -> avgVoltageMillivolts?.div(1000.0)
    BatteryMetric.TEMPERATURE -> avgTemperatureCelsius
    BatteryMetric.POWER -> avgPowerWatts
}

private fun BatteryStatsBucketEntity.valueCount(metric: BatteryMetric): Int = when (metric) {
    BatteryMetric.CHARGE -> percentageCount
    BatteryMetric.CURRENT -> currentCount
    BatteryMetric.VOLTAGE -> voltageCount
    BatteryMetric.TEMPERATURE -> temperatureCount
    BatteryMetric.POWER -> powerCount
}

private fun List<BatteryStatsBucketEntity>.weightedAverage(metric: BatteryMetric): Double? {
    var weightedSum = 0.0
    var count = 0
    for (bucket in this) {
        val value = bucket.chartValue(metric) ?: continue
        val bucketCount = bucket.valueCount(metric)
        if (bucketCount <= 0) continue
        weightedSum += value * bucketCount
        count += bucketCount
    }
    return if (count > 0) weightedSum / count else null
}

private fun BatteryMetric.format(value: Double): String = when (this) {
    BatteryMetric.CHARGE -> String.format(Locale.getDefault(), "%.0f%%", value)
    BatteryMetric.CURRENT -> String.format(Locale.getDefault(), "%+.0f mA", value)
    BatteryMetric.VOLTAGE -> String.format(Locale.getDefault(), "%.2f V", value)
    BatteryMetric.TEMPERATURE -> formatTemperature(value)
    BatteryMetric.POWER -> formatPowerWatts(value)
}

@Composable
private fun BatteryMetric.color(): Color = when (this) {
    BatteryMetric.CHARGE -> MaterialTheme.colorScheme.primary
    BatteryMetric.CURRENT -> MaterialTheme.colorScheme.secondary
    BatteryMetric.VOLTAGE -> MaterialTheme.colorScheme.tertiary
    BatteryMetric.TEMPERATURE -> LocalStatusColors.current.warning
    BatteryMetric.POWER -> LocalStatusColors.current.success
}

private fun bucketAxisMin(metric: BatteryMetric, min: Double): Double = when (metric) {
    BatteryMetric.CHARGE -> 0.0
    BatteryMetric.CURRENT -> minOf(0.0, min * 1.1)
    BatteryMetric.VOLTAGE -> min * 0.995
    BatteryMetric.TEMPERATURE -> min - 1.0
    BatteryMetric.POWER -> minOf(0.0, min * 1.1)
}

private fun bucketAxisMax(metric: BatteryMetric, max: Double): Double = when (metric) {
    BatteryMetric.CHARGE -> 100.0
    BatteryMetric.CURRENT -> maxOf(0.0, max * 1.1)
    BatteryMetric.VOLTAGE -> max * 1.005
    BatteryMetric.TEMPERATURE -> max + 1.0
    BatteryMetric.POWER -> maxOf(0.0, max * 1.15).coerceAtLeast(0.5)
}

private fun formatSignedMilliamps(microAmps: Int): String =
    String.format(Locale.getDefault(), "%+.0f mA", microAmps / 1000.0)

@Composable
private fun ComparisonPeriodChart(
    periodLabel: String,
    points: List<ChartPoint>,
    metricLabel: String,
    valueFormatter: (Double) -> String,
    lineColor: Color,
    minValue: Double,
    maxValue: Double,
    expectedIntervalMillis: Long,
    highlightZero: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            periodLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DetailedLineChart(
            points = points,
            title = "$metricLabel · ${periodLabel.lowercase()}",
            valueFormatter = valueFormatter,
            lineColor = lineColor,
            minValue = minValue,
            maxValue = if (maxValue == minValue) maxValue + 1.0 else maxValue,
            expectedIntervalMillis = expectedIntervalMillis,
            allowSinglePoint = true,
            endTimestampMillis = points.last().timestampMillis,
            highlightZero = highlightZero,
        )
    }
}

@Composable
private fun BatteryHealthTrendCard(
    capacitySamples: List<BatteryCapacitySampleEntity>,
    sessions: List<ChargingSessionEntity>,
) {
    val trend = remember(capacitySamples) { observedCapacityTrend(capacitySamples) }
    val gate = remember(sessions) { batteryEvidenceGate(sessions) }
    val estimate = remember(capacitySamples, sessions) {
        reportableObservedCapacity(capacitySamples, sessions)
    }
    val collecting = remember(capacitySamples, sessions) {
        capacityCollectingLabel(capacitySamples, sessions)
    }
    val usableSamples = remember(capacitySamples) {
        capacitySamples.count { it.estimatedFullCapacityMah in 500f..30_000f }
    }
    var showTable by rememberSaveable { mutableStateOf(false) }
    val points = remember(trend) {
        trend.map { ChartPoint(it.bucketStartMillis, it.capacityMah) }
    }
    // A minimum 5% (or 200 mAh) span prevents normal estimator noise from
    // filling the plot and reading as a capacity collapse. The printed range
    // above the table/chart keeps the zoom explicit.
    val observedMin = points.minOfOrNull { it.value } ?: 0.0
    val observedMax = points.maxOfOrNull { it.value } ?: 1.0
    val stableSpan = maxOf(
        observedMax - observedMin,
        maxOf(200.0, observedMax * 0.05),
    )
    val axisCenter = (observedMin + observedMax) / 2.0
    val minValue = (axisCenter - stableSpan / 2.0).coerceAtLeast(0.0)
    val maxValue = minValue + stableSpan
    val formatter: (Double) -> String = { "%.0f mAh".format(it) }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "OBSERVED CAPACITY",
            title = "Capacity trend",
            trailing = {
                Text(
                    text = if (estimate == null) "Collecting" else "${points.size} days",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        if (estimate == null) {
            Text(
                text = collecting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Health and capacity numbers appear after " +
                    "${gate.requiredSessions} recorded sessions cover at least " +
                    "${gate.minimumChargeSpanPoints} percentage points of charge and " +
                    "the estimate reaches medium confidence. Nothing is estimated " +
                    "before then.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (points.isEmpty()) {
            Text(
                text = "Unavailable: the trend needs at least one plausible coulomb-counter sample " +
                    "(500–30,000 mAh) recorded at the end of a completed charging session.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        MetricCell(
            label = "Latest daily median",
            value = formatter(trend.last().capacityMah),
            supporting = "${trend.last().sampleCount} samples · " +
                "${trend.last().confidence.name.lowercase()} confidence",
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Spacing.xs))
        BatterySegmentedChoice(
            labels = CHART_TABLE_LABELS,
            selectedIndex = if (showTable) 1 else 0,
            onSelect = { showTable = it == 1 },
        )
        Spacer(Modifier.height(Spacing.xs))
        if (showTable) {
            CapacityTrendTable(trend)
        } else {
            DetailedLineChart(
                points = points,
                title = "Daily median",
                valueFormatter = formatter,
                lineColor = MaterialTheme.colorScheme.tertiary,
                minValue = minValue,
                maxValue = maxValue,
                expectedIntervalMillis = null,
                allowSinglePoint = true,
                emptyMessage = "No capacity observations in this period.",
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        ChartStats(points, formatter, averageLabel = "Ø DAY")
        Text(
            text = "Axis ${formatter(minValue)} – ${formatter(maxValue)} · ≥5% span · " +
                "${trend.size} daily buckets",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MethodDisclosure(
            text = "Daily median of $usableSamples samples. Axis keeps ≥5% span. " +
                "Confidence: ${estimate?.confidence?.name?.lowercase() ?: "unavailable"}.",
        )
    }
}

@Composable
private fun CapacityTrendTable(trend: List<CapacityTrendPoint>) {
    val rows = trend.takeLast(30)
    if (LocalDensity.current.fontScale >= 1.5f) {
        // Four numeric columns cannot hold 2.0x text; show each bucket as two
        // lines rather than squeezing or clipping column values.
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            rows.forEach { point ->
                Text(
                    text = "${formatDateTime(point.bucketStartMillis).substringBefore(" ")} · " +
                        "%.0f mAh".format(point.capacityMah),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "N ${point.sampleCount} · " +
                        "${point.confidence.name.lowercase()} confidence",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (trend.size > rows.size) {
                Text(
                    text = "Showing the newest ${rows.size} of ${trend.size} daily buckets.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "DATE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1.2f),
            )
            Text(
                "MEDIAN",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                "N",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.4f),
            )
            Text(
                "CONF",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.7f),
            )
        }
        rows.forEach { point ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    formatDateTime(point.bucketStartMillis).substringBefore(" "),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1.2f),
                )
                Text(
                    "%.0f mAh".format(point.capacityMah),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    point.sampleCount.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.4f),
                )
                Text(
                    point.confidence.name.lowercase(),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.7f),
                )
            }
        }
        if (trend.size > rows.size) {
            Text(
                "Showing the newest ${rows.size} of ${trend.size} daily buckets.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TemperatureHeatmapCard(
    storedSamples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
) {
    val heatmap = remember(storedSamples, sessions) { temperatureHeatmap(storedSamples, sessions) }
    var showTable by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "THERMAL HEATMAP",
            title = "Temperature by hour",
            trailing = {
                Text(
                    text = heatmap?.let { "${it.sampleCount} samples" } ?: "Unavailable",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        if (heatmap == null || heatmap.cells.isEmpty()) {
            Text(
                text = "Unavailable: no saved temperature readings. The heatmap appears after " +
                    "the foreground monitor saves samples with a reported battery temperature.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        BatterySegmentedChoice(
            labels = HEATMAP_TABLE_LABELS,
            selectedIndex = if (showTable) 1 else 0,
            onSelect = { showTable = it == 1 },
        )
        Spacer(Modifier.height(Spacing.xs))
        if (showTable) {
            TemperatureHeatmapTable(heatmap)
        } else {
            HourlyHeatmap(
                rowLabels = TemperatureSampleState.entries.map { it.label },
                cells = heatmap.cells.map { cell ->
                    HeatmapCellSpec(
                        rowIndex = cell.state.ordinal,
                        hourOfDay = cell.hourOfDay,
                        value = cell.averageCelsius,
                        sampleCount = cell.sampleCount,
                    )
                },
                minValue = heatmap.minCelsius,
                maxValue = heatmap.maxCelsius,
                valueFormatter = { formatTemperature(it) },
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = "X = hour 0–23 · Y = context · mean " +
                "${formatTemperature(heatmap.minCelsius)}–${formatTemperature(heatmap.maxCelsius)} · " +
                "${heatmap.sampleCount} readings",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MethodDisclosure(
            text = "Cells are the mean of saved readings in that hour/context. " +
                "${heatmap.sessionsUsed} recorded charging session(s) overlap the saved range. " +
                "'Outside recorded sessions' does not imply discharge or screen-off.",
        )
    }
}

@Composable
private fun TemperatureHeatmapTable(heatmap: TemperatureHeatmap) {
    if (LocalDensity.current.fontScale >= 1.5f) {
        // The five-column grid cannot hold 2.0x text; stack each cell's fields.
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            heatmap.cells.forEach { cell ->
                Text(
                    text = "%02d:00 · ${cell.state.label}".format(cell.hourOfDay),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "N ${cell.sampleCount} · AVG ${formatTemperature(cell.averageCelsius)} · " +
                        "${formatTemperature(cell.minimumCelsius)}–${formatTemperature(cell.maximumCelsius)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "HOUR",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.6f),
            )
            Text(
                "STATE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1.5f),
            )
            Text(
                "N",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.4f),
            )
            Text(
                "AVG",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.9f),
            )
            Text(
                "RANGE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1.2f),
            )
        }
        heatmap.cells.forEach { cell ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "%02d:00".format(cell.hourOfDay),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.6f),
                )
                Text(
                    cell.state.label,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1.5f),
                )
                Text(
                    cell.sampleCount.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.4f),
                )
                Text(
                    formatTemperature(cell.averageCelsius),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.9f),
                )
                Text(
                    "${formatTemperature(cell.minimumCelsius)}–${formatTemperature(cell.maximumCelsius)}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1.2f),
                )
            }
        }
    }
}

@Composable
private fun ChargingInterruptionCard(
    sessions: List<ChargingSessionEntity>,
    storedSamples: List<BatterySampleEntity>,
) {
    val events = remember(sessions, storedSamples) {
        detectChargingInterruptions(sessions, storedSamples)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "SAMPLED TRANSITIONS",
            title = "Charging interruptions",
            trailing = {
                Text(
                    text = if (sessions.isEmpty()) "Unavailable" else "${events.size} found",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        when {
            sessions.isEmpty() -> Text(
                "Unavailable: interruption transitions are evaluated from saved charging sessions. " +
                    "No completed session is stored yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            events.isEmpty() -> Text(
                "No sampled interruption transition was found across ${sessions.size} recorded " +
                    "charging session(s) and ${storedSamples.size} saved samples. " +
                    "A restart within 15 min or a collapse to ≤50 mA for at least two samples is required.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> {
                events.takeLast(10).reversed().forEachIndexed { index, event ->
                    if (index > 0) {
                        Spacer(Modifier.height(Spacing.sm))
                        ConsoleDivider()
                        Spacer(Modifier.height(Spacing.sm))
                    }
                    ChargingInterruptionRow(event)
                }
                if (events.size > 10) {
                    Text(
                        "Showing the newest 10 of ${events.size} sampled transitions.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        MethodDisclosure(
            text = "Detected from saved session boundaries and saved sample transitions; " +
                "current magnitude is used because the platform current sign varies by OEM. " +
                "This is an observation log, not a charger or cable diagnosis.",
        )
    }
}

@Composable
private fun ChargingInterruptionRow(event: ChargingInterruption) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(
                event.label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatDateTime(event.timestampMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(event.detail, style = MaterialTheme.typography.bodySmall)
        Text(
            text = "Contributing samples: ${event.contributingSamples.size}" +
                if (event.contributingSamples.isEmpty()) {
                    ""
                } else {
                    " · " + event.contributingSamples.take(3).joinToString { formatDateTime(it) } +
                        if (event.contributingSamples.size > 3) " …" else ""
                },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VoltageSagCard(
    sessions: List<ChargingSessionEntity>,
    storedSamples: List<BatterySampleEntity>,
) {
    val sags = remember(sessions, storedSamples) {
        detectVoltageSags(storedSamples, sessions, minimumCurrentMicroAmps = 300_000)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "VOLTAGE SAGS",
            title = "Voltage-sag detector",
            trailing = {
                Text(
                    text = if (sessions.isEmpty()) "Unavailable" else "${sags.size} found",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        when {
            sessions.isEmpty() -> Text(
                "Unavailable: voltage drops are only evaluated inside recorded charging sessions. " +
                    "No completed session is stored yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            sags.isEmpty() -> Text(
                "No drop of ≥100 mV with reported current ≥300 mA was found between consecutive " +
                    "saved samples inside a recorded charging session (${storedSamples.size} samples scanned).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> sags.take(10).forEachIndexed { index, sag ->
                if (index > 0) {
                    Spacer(Modifier.height(Spacing.sm))
                    ConsoleDivider()
                    Spacer(Modifier.height(Spacing.sm))
                }
                VoltageSagRow(sag)
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = "≥100 mV drop · ≥300 mA · ${storedSamples.size} samples scanned",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MethodDisclosure(
            text = "Voltage falls ≥100 mV between samples ≤5 min apart, both inside a recorded " +
                "charging session, with a reported current magnitude ≥300 mA. Contributing " +
                "samples are the two readings that formed each drop; this is not a charger or " +
                "cable diagnosis.",
        )
    }
}

@Composable
private fun VoltageSagRow(sag: VoltageSag) {
    val locale = LocalConfiguration.current.locales[0]
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(
                "${formatVoltage(sag.startMillivolts)} → ${formatVoltage(sag.endMillivolts)}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                "−${sag.dropMillivolts} mV",
                style = MaterialTheme.typography.titleSmall,
                color = LocalStatusColors.current.warning,
            )
        }
        Text(
            text = "${formatDateTime(sag.timestampMillis)} · ${sag.elapsedMillis / 1000} s" +
                sag.currentMicroAmps?.let {
                    " · current magnitude ${String.format(locale, "%.0f mA", abs(it) / 1000.0)}"
                }.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Contributing samples: ${sag.contributingSamples.size} · " +
                sag.contributingSamples.joinToString { formatDateTime(it) },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private enum class SessionChartMetric(val label: String) {
    CHARGE("Charge %"),
    POWER("Power"),
    TEMPERATURE("Temp"),
}

private fun SessionChartMetric.format(value: Double): String = when (this) {
    SessionChartMetric.CHARGE -> String.format(Locale.getDefault(), "%.0f%%", value)
    SessionChartMetric.POWER -> formatPowerWatts(value)
    SessionChartMetric.TEMPERATURE -> formatTemperature(value)
}

private fun BatterySampleEntity.sessionMetricValue(metric: SessionChartMetric): Double? = when (metric) {
    SessionChartMetric.CHARGE -> percentage?.toDouble()
    SessionChartMetric.POWER -> powerWatts
    SessionChartMetric.TEMPERATURE -> temperatureCelsius?.toDouble()
}

private fun sessionSamples(
    storedSamples: List<BatterySampleEntity>,
    session: ChargingSessionEntity,
): List<BatterySampleEntity> = storedSamples
    .filter { it.timestampMillis in session.startedAtMillis..session.endedAtMillis }
    .sortedBy { it.timestampMillis }

private fun normalizedSessionPoints(
    session: ChargingSessionEntity,
    samples: List<BatterySampleEntity>,
    metric: SessionChartMetric,
): List<NormalizedPoint> {
    val duration = (session.endedAtMillis - session.startedAtMillis).coerceAtLeast(1L)
    return samples.mapNotNull { sample ->
        sample.sessionMetricValue(metric)?.let { value ->
            NormalizedPoint(
                fraction = ((sample.timestampMillis - session.startedAtMillis).toDouble() / duration)
                    .coerceIn(0.0, 1.0),
                value = value,
            )
        }
    }
}

private fun sessionAxisRange(
    metric: SessionChartMetric,
    points: List<NormalizedPoint>,
): Pair<Double, Double> {
    val values = points.map { it.value }
    return when (metric) {
        SessionChartMetric.CHARGE -> 0.0 to 100.0
        SessionChartMetric.POWER -> PowerAxis.dynamic(values)
        SessionChartMetric.TEMPERATURE -> if (values.isEmpty()) {
            0.0 to 1.0
        } else {
            (values.min() - 1.0) to (values.max() + 1.0)
        }
    }
}

private fun List<NormalizedPoint>.valueAtOrBefore(fraction: Double): Double? =
    lastOrNull { it.fraction <= fraction + 1e-9 }?.value

private fun signedSessionDelta(value: Double, formatter: (Double) -> String): String {
    if (value == 0.0) return formatter(0.0).removePrefix("+")
    return (if (value > 0.0) "+" else "−") + formatter(abs(value)).removePrefix("+")
}

private fun signedDurationDelta(deltaMillis: Long): String {
    if (deltaMillis == 0L) return "0m"
    return (if (deltaMillis > 0L) "+" else "−") + formatDuration(abs(deltaMillis))
}

private fun signedCount(delta: Int): String = when {
    delta == 0 -> "0"
    delta > 0 -> "+$delta"
    else -> "−${-delta}"
}

@Composable
private fun SessionComparisonCard(
    sessions: List<ChargingSessionEntity>,
    storedSamples: List<BatterySampleEntity>,
) {
    val candidates = remember(sessions) {
        sessions.sortedByDescending { it.startedAtMillis }.take(12)
    }
    var firstId by rememberSaveable { mutableStateOf<Long?>(null) }
    var secondId by rememberSaveable { mutableStateOf<Long?>(null) }
    var firstLabel by rememberSaveable { mutableStateOf("") }
    var secondLabel by rememberSaveable { mutableStateOf("") }
    var metric by rememberSaveable { mutableStateOf(SessionChartMetric.CHARGE) }
    var showTable by rememberSaveable { mutableStateOf(false) }
    val first = candidates.firstOrNull { it.id == firstId } ?: candidates.getOrNull(0)
    val second = candidates.firstOrNull { it.id == secondId && it.id != first?.id }
        ?: candidates.firstOrNull { it.id != first?.id }
    Column(modifier = Modifier.fillMaxWidth()) {
        PanelHeader(
            kicker = "SESSION COMPARISON",
            title = "Side-by-side sessions",
            trailing = {
                Text(
                    text = if (first == null || second == null) "Unavailable" else "2 selected",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        if (first == null || second == null) {
            Text(
                "Unavailable: two completed charging sessions are required for a side-by-side comparison.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        ComparisonSessionPicker(
            title = "Session A",
            candidates = candidates,
            selected = first,
            other = second,
            onSelect = { firstId = it },
        )
        ComparisonSessionPicker(
            title = "Session B",
            candidates = candidates,
            selected = second,
            other = first,
            onSelect = { secondId = it },
        )
        Spacer(Modifier.height(Spacing.sm))
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // Two inline fields clip their labels at 2.0x font; stack them
            // instead of narrowing the editable area.
            if (maxWidth < 480.dp || fontScale >= 1.5f) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(
                        value = firstLabel,
                        onValueChange = { firstLabel = it },
                        label = { Text("Charger/cable A") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = secondLabel,
                        onValueChange = { secondLabel = it },
                        label = { Text("Charger/cable B") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(
                        value = firstLabel,
                        onValueChange = { firstLabel = it },
                        label = { Text("Charger/cable A") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = secondLabel,
                        onValueChange = { secondLabel = it },
                        label = { Text("Charger/cable B") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Text(
            "Labels are screen-only; not saved.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        BatterySegmentedChoice(
            labels = remember { SessionChartMetric.entries.map { it.label } },
            selectedIndex = metric.ordinal,
            onSelect = { metric = SessionChartMetric.entries[it] },
        )
        Spacer(Modifier.height(Spacing.xs))
        BatterySegmentedChoice(
            labels = CHART_TABLE_LABELS,
            selectedIndex = if (showTable) 1 else 0,
            onSelect = { showTable = it == 1 },
        )
        Spacer(Modifier.height(Spacing.xs))
        val samplesA = remember(first.id, first.startedAtMillis, first.endedAtMillis, storedSamples) {
            sessionSamples(storedSamples, first)
        }
        val samplesB = remember(second.id, second.startedAtMillis, second.endedAtMillis, storedSamples) {
            sessionSamples(storedSamples, second)
        }
        val pointsA = remember(samplesA, metric) { normalizedSessionPoints(first, samplesA, metric) }
        val pointsB = remember(samplesB, metric) { normalizedSessionPoints(second, samplesB, metric) }
        val (rangeMin, rangeMax) = remember(pointsA, pointsB, metric) {
            sessionAxisRange(metric, pointsA + pointsB)
        }
        val labelA = firstLabel.ifBlank { "Session A" }
        val labelB = secondLabel.ifBlank { "Session B" }
        Text(
            "$labelA: ${formatDateTime(first.startedAtMillis)} – ${formatDateTime(first.endedAtMillis)} · " +
                "$labelB: ${formatDateTime(second.startedAtMillis)} – ${formatDateTime(second.endedAtMillis)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showTable) {
            if (pointsA.isEmpty() && pointsB.isEmpty()) {
                Text(
                    "Unavailable: no saved ${metric.label.lowercase()} samples " +
                        "overlap these session windows. Summary deltas below still use saved session aggregates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                NormalizedSessionTable(labelA, labelB, pointsA, pointsB, metric)
            }
        } else {
            NormalizedComparisonChart(
                series = listOf(
                    NormalizedSeriesSpec(labelA, pointsA, MaterialTheme.colorScheme.primary),
                    NormalizedSeriesSpec(labelB, pointsB, MaterialTheme.colorScheme.secondary),
                ),
                title = "${metric.label} · normalized sessions",
                valueFormatter = { metric.format(it) },
                minValue = rangeMin,
                maxValue = rangeMax,
                emptyMessage = "No saved ${metric.label.lowercase()} samples overlap " +
                    "these sessions; the summary deltas below still use saved session aggregates.",
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        StatsRow(
            leftLabel = "$labelA avg",
            leftValue = pointsA.map { it.value }.average().takeIf { !it.isNaN() }
                ?.let { metric.format(it) } ?: "—",
            rightLabel = "$labelB avg",
            rightValue = pointsB.map { it.value }.average().takeIf { !it.isNaN() }
                ?.let { metric.format(it) } ?: "—",
        )
        Text(
            "Axis X: 0–100% of each session · Y: ${metric.format(rangeMin)} – ${metric.format(rangeMax)} · " +
                "$labelA ${pointsA.size} samples · $labelB ${pointsB.size} samples. " +
                "Saved minute samples are matched to each window; older sessions may predate sample retention.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.md))
        Text("Summary deltas", style = MaterialTheme.typography.titleSmall)
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "METRIC",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1.2f),
            )
            Text(
                "A",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.9f),
            )
            Text(
                "B",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.9f),
            )
            Text(
                "Δ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.8f),
            )
        }
        val gainA = first.startPercentage?.let { start ->
            first.endPercentage?.let { end -> end - start }
        }
        val gainB = second.startPercentage?.let { start ->
            second.endPercentage?.let { end -> end - start }
        }
        SessionDeltaRow(
            label = "Duration",
            a = formatDuration(first.durationMillis),
            b = formatDuration(second.durationMillis),
            delta = signedDurationDelta(second.durationMillis - first.durationMillis),
        )
        SessionDeltaRow(
            label = "Charge gain",
            a = gainA?.let { "$it pp" } ?: "—",
            b = gainB?.let { "$it pp" } ?: "—",
            delta = if (gainA != null && gainB != null) {
                signedSessionDelta((gainB - gainA).toDouble()) { "%.0f pp".format(it) }
            } else {
                "—"
            },
        )
        val powerA = first.averagePowerWatts?.toDouble()
        val powerB = second.averagePowerWatts?.toDouble()
        SessionDeltaRow(
            label = "Avg power",
            a = powerA?.let { "%.2f W".format(it) } ?: "—",
            b = powerB?.let { "%.2f W".format(it) } ?: "—",
            delta = if (powerA != null && powerB != null) {
                signedSessionDelta(powerB - powerA) { "%.2f W".format(it) }
            } else {
                "—"
            },
        )
        val tempA = first.maxTemperatureCelsius?.toDouble()
        val tempB = second.maxTemperatureCelsius?.toDouble()
        SessionDeltaRow(
            label = "Peak temp",
            a = tempA?.let { formatTemperature(it) } ?: "—",
            b = tempB?.let { formatTemperature(it) } ?: "—",
            delta = if (tempA != null && tempB != null) {
                signedSessionDelta(tempB - tempA) { formatTemperature(it) }
            } else {
                "—"
            },
        )
        val voltageA = first.minVoltageMillivolts
        val voltageB = second.minVoltageMillivolts
        SessionDeltaRow(
            label = "Min voltage",
            a = voltageA?.let { formatVoltage(it) } ?: "—",
            b = voltageB?.let { formatVoltage(it) } ?: "—",
            delta = if (voltageA != null && voltageB != null) {
                signedSessionDelta((voltageB - voltageA) / 1000.0) { "%.2f V".format(it) }
            } else {
                "—"
            },
        )
        SessionDeltaRow(
            label = "Chart samples",
            a = pointsA.size.toString(),
            b = pointsB.size.toString(),
            delta = signedCount(pointsB.size - pointsA.size),
        )
        Text(
            "Deltas are B minus A. Power is derived magnitude; voltage and temperature summaries " +
                "are saved session aggregates, not new estimates. Labels are not persisted.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ComparisonSessionPicker(
    title: String,
    candidates: List<ChargingSessionEntity>,
    selected: ChargingSessionEntity,
    other: ChargingSessionEntity,
    onSelect: (Long) -> Unit,
) {
    Text(
        title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items(candidates) { session ->
            FilterChip(
                selected = session.id == selected.id,
                enabled = session.id != other.id,
                onClick = { onSelect(session.id) },
                label = { Text(formatDateTime(session.startedAtMillis).substring(5)) },
            )
        }
    }
}

@Composable
private fun NormalizedSessionTable(
    labelA: String,
    labelB: String,
    pointsA: List<NormalizedPoint>,
    pointsB: List<NormalizedPoint>,
    metric: SessionChartMetric,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "ELAPSED",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.7f),
            )
            Text(
                labelA,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                labelB,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        for (step in 0..10) {
            val fraction = step / 10.0
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "${step * 10}%",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.7f),
                )
                Text(
                    pointsA.valueAtOrBefore(fraction)?.let { metric.format(it) } ?: "—",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    pointsB.valueAtOrBefore(fraction)?.let { metric.format(it) } ?: "—",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "Nearest observed sample at or before each 10% step; '—' means no earlier sample.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SessionDeltaRow(
    label: String,
    a: String,
    b: String,
    delta: String,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.2f),
        )
        Text(
            a,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(0.9f),
        )
        Text(
            b,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(0.9f),
        )
        Text(
            delta,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(0.8f),
        )
    }
}

private fun saturatingAdd(value: Long, increment: Long): Long =
    if (increment > 0L && value > Long.MAX_VALUE - increment) Long.MAX_VALUE else value + increment
