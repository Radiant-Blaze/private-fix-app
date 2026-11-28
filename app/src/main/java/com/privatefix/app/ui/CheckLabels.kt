package com.privatefix.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.privatefix.app.domain.diagnostics.CheckConfidence
import com.privatefix.app.domain.diagnostics.CheckSeverity
import com.privatefix.app.domain.diagnostics.CheckStatus
import com.privatefix.app.ui.theme.LocalStatusColors

@Composable
fun checkStatusColor(status: CheckStatus): Color {
    val palette = LocalStatusColors.current
    return when (status) {
        CheckStatus.HEALTHY -> palette.success
        CheckStatus.INFORMATIONAL -> MaterialTheme.colorScheme.primary
        CheckStatus.WARNING -> palette.warning
        CheckStatus.CRITICAL -> palette.critical
        CheckStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

fun CheckStatus.label(): String = when (this) {
    CheckStatus.HEALTHY -> "Healthy"
    CheckStatus.INFORMATIONAL -> "Info"
    CheckStatus.WARNING -> "Warning"
    CheckStatus.CRITICAL -> "Critical"
    CheckStatus.UNKNOWN -> "Unknown"
}

fun CheckSeverity.label(): String = when (this) {
    CheckSeverity.INFO -> "Info"
    CheckSeverity.LOW -> "Low"
    CheckSeverity.MEDIUM -> "Medium"
    CheckSeverity.HIGH -> "High"
    CheckSeverity.CRITICAL -> "Critical"
}

fun CheckConfidence.label(): String = when (this) {
    CheckConfidence.LOW -> "Low confidence"
    CheckConfidence.MEDIUM -> "Medium confidence"
    CheckConfidence.HIGH -> "High confidence"
}
