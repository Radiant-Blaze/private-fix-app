package com.privatefix.app.features.battery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatefix.app.core.thermal.ThermalTimelineStore
import com.privatefix.app.core.thermal.ThermalTransition
import com.privatefix.app.core.thermal.ThermalTransitionPolicy
import com.privatefix.app.core.utils.formatDateTime
import com.privatefix.app.core.utils.formatTemperature
import com.privatefix.app.data.local.BatterySampleEntity
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.models.ThermalInfo
import com.privatefix.app.domain.batterycoach.BatteryHabitReport
import com.privatefix.app.domain.batterycoach.ChargeAlertPolicy
import com.privatefix.app.domain.batterycoach.CoachObservation
import com.privatefix.app.domain.batterycoach.THERMAL_CORRELATION_CAVEAT
import com.privatefix.app.domain.batterycoach.ThermalCorrelationSummary
import com.privatefix.app.domain.batterycoach.analyzeChargingHabits
import com.privatefix.app.domain.batterycoach.summarizeThermalCorrelation
import com.privatefix.app.ui.components.ConsoleDivider
import com.privatefix.app.ui.components.MetricCell
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Battery & Thermal Coach. Everything shown here comes from already-saved samples,
 * recorded charging sessions and the transitions the optional foreground monitor
 * persisted. Nothing is collected while the monitor is off, and no value is a
 * charge limit, a health repair or a CPU temperature.
 */
@Composable
fun BatteryCoachSection(
    samples: List<BatterySampleEntity>,
    sessions: List<ChargingSessionEntity>,
    thermalStatus: ThermalInfo?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferences = remember(context) { BatteryCoachPreferences(context) }
    val timelineFlow = remember(context) { ThermalTimelineStore(context).transitions }
    val scope = rememberCoroutineScope()
    val chargeAlertEnabled by preferences.chargeAlertEnabled
        .collectAsStateWithLifecycle(initialValue = false)
    val transitions by timelineFlow.collectAsStateWithLifecycle(
        initialValue = emptyList<ThermalTransition>(),
    )
    // Re-analysed only when saved data changes, not on every live recomposition.
    val report = remember(samples, sessions) {
        analyzeChargingHabits(
            samples = samples,
            sessions = sessions,
            nowMillis = System.currentTimeMillis(),
        )
    }
    val correlation = remember(transitions) { summarizeThermalCorrelation(transitions) }
    var showThresholds by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        PanelHeader(kicker = "BATTERY COACH", title = "Charging habits")
        Text(
            text = observationWindowLabel(report),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (report.observations.isEmpty()) {
            Text(
                text = "No observation can be supported yet. The optional monitor or the " +
                    "open app must save samples first.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        report.observations.forEach { observation ->
            CoachObservationRow(observation)
        }
        if (report.missing.isNotEmpty()) {
            Text(
                text = "Missing data (kept missing, never filled with zero):",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            report.missing.forEach { reason ->
                Text(
                    text = "· $reason",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onClick = { showThresholds = !showThresholds }) {
            Text(if (showThresholds) "Hide thresholds and method" else "Thresholds and method")
        }
        if (showThresholds) {
            ThresholdDisclosure(report)
        }

        ConsoleDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
            ) {
                Text(
                    text = "Remind me once at ${ChargeAlertPolicy.DEFAULT_THRESHOLD_PERCENT}% " +
                        "while charging",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Posts at most once per charging session and re-arms when you " +
                        "unplug. Uses the Battery alerts category and quiet hours, and runs " +
                        "only while the optional foreground monitor is on. Local only; no " +
                        "charge limit is applied.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = chargeAlertEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { preferences.setChargeAlertEnabled(enabled) }
                },
            )
        }

        ConsoleDivider()

        ThermalTimelineSection(
            thermalStatus = thermalStatus,
            transitions = transitions,
            correlation = correlation,
        )
    }
}

@Composable
private fun CoachObservationRow(observation: CoachObservation) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        MetricCell(
            label = observation.label,
            value = observation.value,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Confidence: ${observation.confidence.name.lowercase()} · " +
                observation.basis,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xxs))
    }
}

@Composable
private fun ThresholdDisclosure(report: BatteryHabitReport) {
    val thresholds = report.thresholds
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        Text(
            text = "Level: above ${thresholds.highPercent}% / ${thresholds.veryHighPercent}%, " +
                "at ${thresholds.fullPercent}%. Hot charging: battery sensor at or above " +
                "${formatTemperature(thresholds.hotChargingCelsius)}. Deep discharge: at or " +
                "below ${thresholds.deepDischargePercent}%.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Overnight: ${thresholds.overnightStartHour}:00–" +
                "${thresholds.overnightEndHour}:00 local clock. Window: ${report.windowDays} days.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Time is interpolated between saved samples. Pairs more than " +
                "${thresholds.maxSampleGapMillis / 60_000} min apart, or jumping more than " +
                "${thresholds.maxLevelJumpPercent} points, are excluded as gaps.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "These are observations of saved data, not predictions. The app does " +
                "not limit charging, repair the battery, or promise better battery health.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThermalTimelineSection(
    thermalStatus: ThermalInfo?,
    transitions: List<ThermalTransition>,
    correlation: ThermalCorrelationSummary?,
) {
    Text(
        text = "Platform thermal timeline",
        style = MaterialTheme.typography.titleSmall,
    )
    if (thermalStatus == null || !thermalStatus.isSupported) {
        Text(
            text = "Platform thermal status needs Android 10 (API 29) or newer. No CPU " +
                "temperature is measured or invented.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val currentCode = thermalStatus.platformStatusCode
    val currentLabel = currentCode
        ?.let { ThermalTransitionPolicy.statusLevel(it).label }
        ?: "Not reported"
    Text(
        text = "Current platform status: $currentLabel. This is Android's throttling " +
            "state, not a CPU temperature; battery temperature comes from the battery sensor.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (transitions.isEmpty()) {
        Text(
            text = "No thermal transitions are saved. The timeline records changes only " +
                "while the optional foreground monitor runs.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            text = "Saved transitions (newest first):",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        transitions.takeLast(MAX_VISIBLE_TRANSITIONS).reversed().forEach { transition ->
            Text(
                text = transitionRowText(transition),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (transitions.size > MAX_VISIBLE_TRANSITIONS) {
            Text(
                text = "+${transitions.size - MAX_VISIBLE_TRANSITIONS} older transition(s) kept " +
                    "in the bounded local timeline.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    correlation?.let { summary ->
        Text(
            text = correlationText(summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        summary.highestBatteryTemperatureCelsius?.let { temperature ->
            Text(
                text = "Highest battery temperature at a saved transition: " +
                    formatTemperature(temperature.toDouble()) + ".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Text(
        text = THERMAL_CORRELATION_CAVEAT,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun correlationText(summary: ThermalCorrelationSummary): String {
    if (summary.elevatedCount == 0) {
        return "No elevated (moderate or above) thermal transitions are saved " +
            "(${summary.transitionCount} transition(s) total)."
    }
    return "${summary.elevatedWhileCharging} of " +
        "${summary.elevatedWithKnownChargingState} elevated transitions with a known " +
        "charging state occurred while charging; " +
        "${summary.elevatedWithUnknownChargingState} had an unknown charging state."
}

private fun transitionRowText(transition: ThermalTransition): String {
    val status = ThermalTransitionPolicy.statusLevel(transition.statusCode).label
    val charging = when (transition.charging) {
        true -> "charging"
        false -> "not charging"
        null -> "charging state unknown"
    }
    val temperature = transition.batteryTemperatureCelsius
        ?.let { formatTemperature(it.toDouble()) }
        ?: "battery temperature unavailable"
    val session = transition.sessionStartedAtMillis
        ?.let { "session since ${formatDateTime(it)}" }
        ?: "no recorded session"
    return "${formatDateTime(transition.timestampMillis)} · $status · $charging · " +
        "$temperature · $session"
}

private fun observationWindowLabel(report: BatteryHabitReport): String {
    val covered = (report.coverage * 100).roundToInt()
    return "Last ${report.windowDays} days · ${report.sampleCount} level sample(s) · " +
        "${report.sessionCount} session(s) · $covered% of the window covered by samples"
}

private const val MAX_VISIBLE_TRANSITIONS = 6
