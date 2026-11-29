package com.privatefix.app.features.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatefix.app.ui.components.ScreenHeader
import com.privatefix.app.ui.navigation.Destination
import com.privatefix.app.ui.theme.Spacing

private data class ToolGroup(
    val title: String,
    val items: List<Destination>,
)

/**
 * Search is not merged across domains. Each row opens the screen that owns the
 * matching local data, so results never look broader than what that screen can
 * actually search.
 */
private data class SearchScope(
    val title: String,
    val description: String,
    val destination: Destination,
)

private val searchScopes = listOf(
    SearchScope(
        title = "Search settings",
        description = "Settings controls only: appearance, monitoring, alerts, retention and access.",
        destination = Destination.Settings,
    ),
    SearchScope(
        title = "Search reports",
        description = "Saved audit reports and local history search; report filters and sorts stay there.",
        destination = Destination.Reports,
    ),
    SearchScope(
        title = "Search history",
        description = "Archived report and action history, with its own search and date filters.",
        destination = Destination.LegacyHistory,
    ),
    SearchScope(
        title = "Search activity",
        description = "Timeline events by type and text. Battery samples and saved history are not indexed.",
        destination = Destination.Timeline,
    ),
)

private val toolGroups = listOf(
    ToolGroup(
        title = "Diagnostics and reports",
        items = listOf(
            Destination.Diagnostics,
            Destination.SystemHealth,
            Destination.Reports,
            Destination.LegacyHistory,
            Destination.Timeline,
        ),
    ),
    ToolGroup(
        title = "Device and system",
        items = listOf(
            Destination.DeviceMonitor,
            Destination.Applications,
            Destination.Network,
            Destination.Security,
            Destination.PrivacyWatch,
            Destination.Sensors,
            Destination.MediaProvider,
        ),
    ),
    ToolGroup(
        title = "Maintenance",
        items = listOf(Destination.RepairCenter),
    ),
    ToolGroup(
        title = "Access and settings",
        items = listOf(
            Destination.Permissions,
            Destination.Settings,
        ),
    ),
)

private fun Destination.description(): String = when (this) {
    Destination.Diagnostics -> "Findings by severity, with evidence and guided next steps."
    Destination.SystemHealth -> "The complete audit register, grouped by inspection area."
    Destination.DeviceMonitor -> "RAM, CPU metadata, storage and thermal pressure."
    Destination.Applications -> "Installed apps, versions, installers and permissions."
    Destination.Network -> "Connectivity, transports, DNS, private DNS and proxy."
    Destination.Security -> "Configuration and privacy review with guided settings."
    Destination.PrivacyWatch -> "App-change review, GPS metadata audit and a local maintenance digest."
    Destination.Sensors -> "Sensor metadata and availability."
    Destination.MediaProvider -> "MediaStore provider facts, scanning state and ADB hints."
    Destination.Reports -> "Local audit reports plus TXT and JSON export."
    Destination.LegacyHistory -> "Archived reports and actions with search and date filters."
    Destination.Timeline -> "Saved battery graph and chronological activity."
    Destination.RepairCenter -> "Guided maintenance actions and Android settings."
    Destination.Permissions -> "Every access the app can use and where Android controls it."
    Destination.Settings -> "Appearance, monitoring, alerts, retention and privacy."
    else -> ""
}

/**
 * Hub for everything outside Home, Storage and Battery. Diagnostics, reports,
 * system health and the device tools live here so Home stays task-first. It
 * stays one level deep: each row opens its screen directly.
 */
@Composable
fun MoreScreen(
    onNavigate: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("more-list"),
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
                title = "More",
                subtitle = "Diagnostics, reports, device tools and maintenance. Home, Storage and Battery stay in main navigation; each row opens its screen directly.",
            )
        }

        item(key = "header-search") {
            Text(
                text = "Search by scope",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(start = Spacing.xs)
                    .semantics { heading() },
            )
        }
        item(key = "group-search") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column {
                    searchScopes.forEachIndexed { index, scope ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 56.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        SearchScopeRow(scope = scope, onNavigate = onNavigate)
                    }
                }
            }
        }

        toolGroups.forEach { group ->
            item(key = "header-${group.title}") {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = Spacing.xs)
                        .semantics { heading() },
                )
            }
            item(key = "group-${group.title}") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column {
                        group.items.forEachIndexed { index, destination ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 56.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                            }
                            ToolRow(
                                destination = destination,
                                onNavigate = onNavigate,
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Modules read public Android APIs and local audit data. Protected provider internals " +
                    "and per-app traffic are never claimed without the access they require; nothing is uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.xs),
            )
        }
    }
}

@Composable
private fun SearchScopeRow(
    scope: SearchScope,
    onNavigate: (Destination) -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = scope.title,
                style = MaterialTheme.typography.titleSmall,
            )
        },
        supportingContent = {
            Text(
                text = scope.description,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        leadingContent = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClickLabel = scope.title) {
            onNavigate(scope.destination)
        },
    )
}

@Composable
private fun ToolRow(
    destination: Destination,
    onNavigate: (Destination) -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = destination.label,
                style = MaterialTheme.typography.titleSmall,
            )
        },
        supportingContent = {
            Text(
                text = destination.description(),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        leadingContent = {
            Icon(
                imageVector = destination.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClickLabel = "Open ${destination.label}") {
            onNavigate(destination)
        },
    )
}
