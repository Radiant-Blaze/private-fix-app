package com.privatefix.app.features.media

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.privatefix.app.data.models.MediaSnapshot
import com.privatefix.app.ui.components.ConsolePanel
import com.privatefix.app.ui.components.LocalSnackbarHostState
import com.privatefix.app.ui.components.DetailRow
import com.privatefix.app.ui.components.PanelHeader
import com.privatefix.app.ui.components.ScreenHeader
import kotlinx.coroutines.launch
import com.privatefix.app.ui.theme.Spacing

@Composable
fun MediaScreen(
    media: MediaSnapshot?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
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
                kicker = "MEDIA",
                title = "MediaProvider",
                subtitle = "Package and storage state. MediaStore contents need a user-granted media permission.",
            )
        }

        if (media == null) {
            item {
                ConsolePanel {
                    Text(
                        text = "No MediaProvider snapshot yet.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Run the full audit to inspect the package and external storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            item {
                ConsolePanel(accent = MaterialTheme.colorScheme.primary) {
                    PanelHeader(kicker = "PROVIDER", title = "Package state")
                    Spacer(Modifier.height(Spacing.sm))
                    DetailRow(label = "Package", value = media.providerPackage ?: "Not found")
                    DetailRow(label = "Version", value = media.providerVersion ?: "Unknown")
                    DetailRow(
                        label = "Enabled",
                        value = when (media.providerEnabled) {
                            true -> "Yes"
                            false -> "No"
                            null -> "Not readable"
                        },
                    )
                    DetailRow(label = "External storage", value = media.externalStorageState)
                }
            }

            item {
                ConsolePanel {
                    PanelHeader(kicker = "CAPABILITY", title = "What this app can and cannot read")
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = media.mediaStoreAccessNote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "Counts and per-app usage are not fabricated. Media needs a scoped permission.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (media.adbCommands.isNotEmpty()) {
                item {
                    ConsolePanel {
                        PanelHeader(kicker = "ADB", title = "Manual diagnostics")
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            text = "The app never runs these commands; they are for an optional ADB session.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val context = LocalContext.current
                        val snackbarHostState = LocalSnackbarHostState.current
                        val snackbarScope = rememberCoroutineScope()
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        media.adbCommands.forEach { command ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = "Copy command") {
                                        clipboard.setPrimaryClip(ClipData.newPlainText("MediaProvider command", command))
                                        snackbarScope.launch {
                                            snackbarHostState?.showSnackbar("Command copied")
                                        }
                                    }
                                    .padding(top = 4.dp),
                            ) {
                                Text(
                                    text = command,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "COPY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText(
                                        "MediaProvider commands",
                                        media.adbCommands.joinToString("\n"),
                                    ),
                                )
                                snackbarScope.launch {
                                    snackbarHostState?.showSnackbar("All commands copied")
                                }
                            },
                        ) { Text("Copy all commands") }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(
                    onClick = onRefresh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Refresh audit")
                }
            }
        }
    }
}
