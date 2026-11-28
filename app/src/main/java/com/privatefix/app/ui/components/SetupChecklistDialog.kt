package com.privatefix.app.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatefix.app.ui.theme.LocalReducedMotion
import com.privatefix.app.ui.theme.Motion

/**
 * First-run setup contains only optional data choices. Permissions are explained where
 * they are used (alerts, monitoring, scanning), never from this list.
 */
@Composable
fun SetupChecklistDialog(
    backupFileName: String?,
    onRestoreBackup: () -> Unit,
    onChooseBackup: () -> Unit,
    backgroundHistoryEnabled: Boolean,
    onBackgroundHistoryChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Finish setup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Optional. Nothing is uploaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ChecklistRow(
                    title = "Restore a backup",
                    status = backupFileName ?: "No backup detected",
                    actionLabel = if (backupFileName != null) "Restore" else "Choose file",
                    onAction = if (backupFileName != null) onRestoreBackup else onChooseBackup,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Background history", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "One sample per minute while the notification service runs.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = backgroundHistoryEnabled,
                        onCheckedChange = onBackgroundHistoryChange,
                    )
                }
                Text(
                    text = "Permissions are requested only when a feature needs them: " +
                        "notifications for alerts, battery access for monitoring, storage when " +
                        "you scan. You can decline any of them.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun ChecklistRow(
    title: String,
    status: String,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/**
 * Short, replayable orientation. It explains the local-first model and the optional
 * monitoring service before any permission prompt; it never requests access itself.
 */
@Composable
fun SetupTourDialog(
    onFinish: () -> Unit,
    onSkip: () -> Unit,
) {
    val pages = remember {
        listOf(
            "Welcome" to
                "Phone Monitor keeps battery, storage and diagnostic history on this device. " +
                "There is no account, analytics, advertising or Internet permission.",
            "What it records" to
                "Battery samples, charging sessions, audit reports and repair actions live in a " +
                "local database. Widgets and the optional ongoing notification read public battery state.",
            "Permissions are optional" to
                "Notifications, battery-optimization access and the storage folder are opt-in. " +
                "Each is explained where it is used, Android's own screen appears only after " +
                "that, and you can decline.",
            "Monitoring is opt-in" to
                "The battery pill is the only foreground service. It posts silently, stores nothing " +
                "unless you enable background history, and can be stopped from its notification or Settings.",
            "Backups are plaintext" to
                "CSV backups are written to Documents/PhoneMonitor so history survives a reinstall. " +
                "They are not encrypted; a checksum detects accidental corruption only.",
        )
    }
    var page by remember { mutableStateOf(0) }
    val isLast = page == pages.lastIndex
    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text(pages[page].first) },
        text = {
            val reducedMotion = LocalReducedMotion.current
            Crossfade(
                targetState = page,
                animationSpec = Motion.crossfadeSpec(reducedMotion),
            ) { currentPage ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Step ${currentPage + 1} of ${pages.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = pages[currentPage].second,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "You can replay this tour from Settings at any time.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isLast) onFinish() else page += 1
                },
            ) {
                Text(if (isLast) "Done" else "Next")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (page > 0) {
                    TextButton(onClick = { page -= 1 }) { Text("Back") }
                }
                TextButton(onClick = onSkip) { Text("Skip") }
            }
        },
    )
}
