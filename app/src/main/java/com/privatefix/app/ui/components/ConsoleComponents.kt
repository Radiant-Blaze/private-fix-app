package com.privatefix.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusTreatments
import com.privatefix.app.ui.theme.Sizes
import com.privatefix.app.ui.theme.Spacing

/**
 * Grouped instrument panel. It deliberately avoids a 1 dp border: hierarchy comes
 * from a tonal surface and the 20 dp large-panel shape.
 */
@Composable
fun ConsolePanel(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.padding(
                    start = if (accent != null) Spacing.lg + Spacing.xs else Spacing.lg,
                    top = Spacing.lg,
                    end = Spacing.lg,
                    bottom = Spacing.lg,
                ),
                content = content,
            )
        }
        if (accent != null) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(4.dp)
                        .background(accent),
                )
            }
        }
    }
}

/**
 * Panel title. Delegates to the single quiet section header; kickers are plain
 * metadata, never uppercase, and normal panels should omit them.
 */
@Composable
fun PanelHeader(
    kicker: String,
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    SectionHeader(
        title = title,
        modifier = modifier,
        hint = kicker.ifBlank { null },
        compact = true,
        action = {
            trailing?.invoke(this)
        },
    )
}

@Composable
fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    supporting: String? = null,
    status: DiagnosticStatus? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    statusLabel: String? = null,
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status != null) {
                Spacer(Modifier.width(Spacing.xs))
                StatusLabel(
                    status = status,
                    label = statusLabel ?: status.label(),
                )
            }
        }
        Spacer(Modifier.height(Spacing.xxs))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = valueColor,
            )
            if (unit != null) {
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Dot + glyph + label. This is the single inline status treatment; reuse it
 * instead of coloring plain text.
 */
@Composable
fun StatusLabel(
    status: DiagnosticStatus,
    modifier: Modifier = Modifier,
    label: String = status.label(),
) {
    val treatment = statusTreatment(status)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(treatment.color),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = treatment.symbol,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = treatment.color,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = treatment.color,
        )
    }
}

data class HealthSegment(
    val label: String,
    val value: Int,
    val color: Color,
)

@Composable
fun SegmentedBar(
    segments: List<HealthSegment>,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
) {
    val total = segments.sumOf { it.value }
    val description = segments.joinToString { "${it.label}: ${it.value}" }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (total > 0) {
            segments.forEach { segment ->
                if (segment.value > 0) {
                    Box(
                        Modifier
                            .weight(segment.value.toFloat())
                            .fillMaxHeight()
                            .background(segment.color),
                    )
                }
            }
        }
    }
}

@Composable
fun ProportionBar(
    usedFraction: Float,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val fraction = usedFraction.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(color),
        )
    }
}

@Composable
fun ChargeRing(
    percentage: Int?,
    status: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val fraction = (percentage ?: 0).coerceIn(0, 100) / 100f
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val description = percentage?.let { "Battery $it percent, $status" } ?: "Battery level unavailable"
    Box(
        modifier = modifier
            .size(112.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
            val stroke = 9.dp.toPx()
            val inset = stroke / 2f
            drawArc(
                color = trackColor,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = color,
                startAngle = 135f,
                sweepAngle = 270f * fraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = percentage?.let { "$it%" } ?: "—",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = status,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun StatsRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = leftLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = leftValue, style = MaterialTheme.typography.bodyMedium)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = rightLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = rightValue, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun ConsoleDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(Sizes.divider)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
fun CompactStatus(
    status: DiagnosticStatus,
    modifier: Modifier = Modifier,
) {
    StatusLabel(status = status, modifier = modifier)
}

/**
 * Non-blocking progress row. The accessibility service receives the full message as one
 * announcement instead of a spinner node plus duplicated label text.
 */
@Composable
fun ConsoleLoadingState(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = if (title == null) message else "$title. $message"
            },
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Spacing.xs))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Empty result state inside a panel. Callers supply the exact explanation; this
 * component never replaces specific "no data" copy with generic text.
 */
@Composable
fun ConsoleEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "—",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(Spacing.xs))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Spacing.sm))
            ActionButton(
                label = actionLabel,
                onClick = onAction,
                style = ActionButtonStyle.Tonal,
            )
        }
    }
}

/**
 * Error text that stays visible and is announced when it appears. Retry is a manual
 * action supplied by the caller; omitting it hides only the button, never the error.
 */
@Composable
fun ConsoleErrorState(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Retry",
) {
    val critical = LocalStatusTreatments.current.critical
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = critical.symbol,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = critical.color,
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = "Error",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = critical.color,
                )
            }
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onRetry != null) {
            Spacer(Modifier.height(Spacing.sm))
            ActionButton(
                label = retryLabel,
                onClick = onRetry,
                style = ActionButtonStyle.Tonal,
            )
        }
    }
}

enum class ActionButtonStyle {
    Primary,
    Tonal,
    Outlined,
    Text,
}

/**
 * One action-button vocabulary. Primary is reserved for the single main action
 * on a screen; Tonal is the default for secondary actions. All variants keep a
 * 48 dp minimum target and the 12 dp control shape.
 */
@Composable
fun ActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ActionButtonStyle = ActionButtonStyle.Tonal,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.small
    val buttonModifier = modifier.heightIn(min = Sizes.touchTarget)
    val content: @Composable RowScope.() -> Unit = {
        ActionButtonContent(label = label, leadingIcon = leadingIcon)
    }
    when (style) {
        ActionButtonStyle.Primary -> Button(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            content = content,
        )
        ActionButtonStyle.Tonal -> FilledTonalButton(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            content = content,
        )
        ActionButtonStyle.Outlined -> OutlinedButton(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            content = content,
        )
        ActionButtonStyle.Text -> TextButton(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            content = content,
        )
    }
}

@Composable
private fun ActionButtonContent(
    label: String,
    leadingIcon: (@Composable () -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/**
 * Standard M3 list row for settings and grouped navigation. Uses `ListItem`
 * rather than a bespoke rounded rectangle. The caller supplies the switch,
 * chevron or metadata in `trailingContent`.
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(
            enabled = enabled,
            role = Role.Button,
            onClickLabel = title,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled || onClick == null) 1f else 0.55f)
            .then(clickableModifier),
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            supportingText?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        leadingContent = leadingContent,
        trailingContent = trailingContent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    )
}

/**
 * Settings group: one heading plus a tonal list surface with divider-separated
 * rows. Do not wrap each row in its own card.
 */
@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(top = Spacing.section, bottom = Spacing.sm)
                .semantics { heading() },
        )
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(content = content)
        }
    }
}

/**
 * Single-choice segmented control for chart ranges, scan profiles and filters.
 * The M3 Expressive `ButtonGroup` is not present in the current Material 3 1.3.2
 * dependency, so this uses the stable `SingleChoiceSegmentedButtonRow` API.
 */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = index == selectedIndex,
                onClick = { onSelected(index) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                enabled = enabled,
                label = { Text(text = option, maxLines = 1) },
            )
        }
    }
}
