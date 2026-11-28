package com.privatefix.app.features.permissions

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * One explanation, one Android screen. The dialog never launches anything itself, so
 * the caller keeps its own denial path (dismiss leaves access unchanged).
 */
@Composable
fun PermissionRationaleDialog(
    rationale: PermissionRationale,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(rationale.title) },
        text = { Text(rationale.body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(rationale.confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(rationale.dismissLabel) }
        },
    )
}
