package com.privatefix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.privatefix.app.data.models.DiagnosticStatus
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.label
import com.privatefix.app.ui.theme.LocalStatusColors
import com.privatefix.app.ui.theme.LocalStatusTreatments
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import com.privatefix.app.ui.theme.StatusTreatment

/**
 * Status is always encoded three ways: a dot, a glyph and a text label. Color is
 * a secondary cue, never the only one. The pill uses the 12 dp control shape and
 * a tonal fill instead of a 1 dp border.
 */
@Composable
fun StatusPill(
    label: String,
    status: DiagnosticStatus,
    modifier: Modifier = Modifier,
) {
    val treatment = statusTreatment(status)
    val color = treatment.color
    Surface(
        modifier = modifier.semantics {
            contentDescription = "$label status: ${status.label()}"
        },
        shape = MaterialTheme.shapes.small,
        color = color.copy(alpha = 0.12f),
        contentColor = color,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = treatment.symbol,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(4.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun statusTreatment(status: DiagnosticStatus): StatusTreatment {
    val treatments = LocalStatusTreatments.current
    return when (status) {
        DiagnosticStatus.NORMAL -> treatments.success
        DiagnosticStatus.WARNING -> treatments.warning
        DiagnosticStatus.CRITICAL -> treatments.critical
        DiagnosticStatus.NOT_AVAILABLE -> treatments.unavailable
    }
}

@Composable
fun statusIndicatorColor(status: DiagnosticStatus): Color = statusTreatment(status).color

@Composable
fun statusGlyph(status: DiagnosticStatus): String = statusTreatment(status).symbol

@Preview
@Composable
private fun StatusPillPreview() {
    PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
        StatusPill(label = "Not available", status = DiagnosticStatus.NOT_AVAILABLE)
    }
}
