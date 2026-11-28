package com.privatefix.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatefix.app.ui.theme.Spacing

/**
 * Normalizes legacy all-caps kickers at the single display boundary. Acronyms are
 * preserved; ordinary words become sentence case.
 */
internal fun String.quietLabel(): String {
    val words = trim().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return this
    val allCaps = words.all { word ->
        word.all { !it.isLetter() || it.isUpperCase() } && word.any { it.isLetter() }
    }
    if (!allCaps) return this
    val acronyms = setOf(
        "ADB", "AI", "CPU", "DNS", "GPS", "NFC", "OEM", "RAM", "SD", "SIM", "USB", "VPN",
    )
    return words.mapIndexed { index, word ->
        when {
            word in acronyms -> word
            index == 0 -> word.lowercase().replaceFirstChar { it.titlecase() }
            else -> word.lowercase()
        }
    }.joinToString(" ")
}

/**
 * Group heading inside a page. Sections are separated by 24 dp; the heading
 * uses `titleMedium`. No uppercase kicker and no card wrapper.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    action: @Composable RowScope.() -> Unit = {},
    compact: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                top = if (compact) 0.dp else Spacing.section,
                bottom = if (compact) Spacing.xs else Spacing.sm,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (hint != null) {
            Text(
                text = hint.quietLabel(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        action()
    }
}
