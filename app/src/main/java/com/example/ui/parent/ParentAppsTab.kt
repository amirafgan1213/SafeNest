package com.example.ui.parent

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.AppLifecycleEventEntity
import com.example.data.local.ChildAppEntity
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ParentAppsTab(
    apps: List<ChildAppEntity>,
    lifecycleEvents: List<AppLifecycleEventEntity>,
    onToggleBlocked: (ChildAppEntity) -> Unit,
    onSetDailyLimit: (ChildAppEntity, Int) -> Unit,
    onRefreshApps: () -> Unit
) {
    var showTimeline by remember { mutableStateOf(false) }
    var filterUninstalledOnly by remember { mutableStateOf(false) }
    var editingLimitApp by remember { mutableStateOf<ChildAppEntity?>(null) }

    val displayedApps = remember(apps, filterUninstalledOnly) {
        if (filterUninstalledOnly) {
            apps.filter { it.status == ChildAppEntity.STATUS_UNINSTALLED }
        } else {
            apps
        }
    }

    editingLimitApp?.let { targetApp ->
        var sliderVal by remember(targetApp.packageName) {
            mutableFloatStateOf(targetApp.dailyLimitMinutes.toFloat())
        }
        AlertDialog(
            onDismissRequest = { editingLimitApp = null },
            icon = { Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Daily Limit · ${targetApp.appName}") },
            text = {
                Column {
                    Text(
                        text = if (sliderVal.toInt() == 0) {
                            "No daily limit (Unlimited)"
                        } else {
                            "Lock app after ${sliderVal.toInt()} minutes per day"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    Slider(
                        value = sliderVal,
                        onValueChange = { sliderVal = (it / 5f).toInt() * 5f },
                        valueRange = 0f..240f,
                        steps = 47
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Unlimited", style = MaterialTheme.typography.labelSmall)
                        Text("1h", style = MaterialTheme.typography.labelSmall)
                        Text("2h", style = MaterialTheme.typography.labelSmall)
                        Text("4h", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSetDailyLimit(targetApp, sliderVal.toInt())
                        editingLimitApp = null
                    },
                    modifier = Modifier.testTag("save_app_limit_button")
                ) {
                    Text("Save Limit")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingLimitApp = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !showTimeline && !filterUninstalledOnly,
                    onClick = {
                        showTimeline = false
                        filterUninstalledOnly = false
                    },
                    label = { Text("All Apps (${apps.size})", maxLines = 1, softWrap = false) },
                    leadingIcon = { Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("apps_filter_all")
                )
                FilterChip(
                    selected = !showTimeline && filterUninstalledOnly,
                    onClick = {
                        showTimeline = false
                        filterUninstalledOnly = true
                    },
                    label = {
                        val count = apps.count { it.status == ChildAppEntity.STATUS_UNINSTALLED }
                        Text("Uninstalled ($count)", maxLines = 1, softWrap = false)
                    },
                    modifier = Modifier.testTag("apps_filter_uninstalled")
                )
                FilterChip(
                    selected = showTimeline,
                    onClick = { showTimeline = true },
                    label = { Text("Timeline", maxLines = 1, softWrap = false) },
                    leadingIcon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("apps_filter_timeline")
                )
            }
        }

        if (showTimeline) {
            if (lifecycleEvents.isEmpty()) {
                item {
                    EmptySectionCard(
                        title = "No Install or Uninstall Events Yet",
                        subtitle = "When apps are installed or removed on the child device, SafeNest records a final UsageStats snapshot and preserves the app history here."
                    )
                }
            } else {
                items(lifecycleEvents, key = { it.id }) { event ->
                    LifecycleEventCard(event)
                }
            }
        } else {
            if (displayedApps.isEmpty()) {
                item {
                    EmptySectionCard(
                        title = if (filterUninstalledOnly) "No Uninstalled Apps Recorded" else "App Inventory Syncing",
                        subtitle = if (filterUninstalledOnly) {
                            "Deleted apps will appear here with their cached icon and preserved usage minutes."
                        } else {
                            "Grant Usage Access and tap Refresh Inventory to scan installed apps, screen time, and data usage."
                        },
                        actionLabel = if (!filterUninstalledOnly) "Scan Installed Apps Now" else null,
                        onAction = if (!filterUninstalledOnly) onRefreshApps else null
                    )
                }
            } else {
                items(displayedApps, key = { it.packageName }) { app ->
                    ChildAppControlCard(
                        app = app,
                        onToggleBlocked = { onToggleBlocked(app) },
                        onEditLimit = { editingLimitApp = app }
                    )
                }
            }
        }
    }
}

@Composable
private fun ChildAppControlCard(
    app: ChildAppEntity,
    onToggleBlocked: () -> Unit,
    onEditLimit: () -> Unit
) {
    val isUninstalled = app.status == ChildAppEntity.STATUS_UNINSTALLED
    val todayMins = (app.todayUsageMs / 60_000L).toInt()
    val totalData = app.wifiBytesToday + app.mobileBytesToday

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_card_${app.packageName}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(46.dp)
                ) {
                    val iconFile = app.iconPath?.let { File(it) }?.takeIf { it.exists() }
                    if (iconFile != null) {
                        AsyncImage(
                            model = iconFile,
                            contentDescription = "${app.appName} icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Apps,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = app.appName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        if (isUninstalled) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Text(
                                    text = "UNINSTALLED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Today: ${formatDurationMinutes(todayMins)} · Data: ${formatBytes(totalData)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (app.wifiBytesToday > 0L || app.mobileBytesToday > 0L) {
                        Text(
                            text = "Wi-Fi ${formatBytes(app.wifiBytesToday)} · Cellular ${formatBytes(app.mobileBytesToday)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (app.blocked) "Blocked" else "Allowed",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (app.blocked) MaterialTheme.colorScheme.error else SafeEmerald
                    )
                    Switch(
                        checked = app.blocked,
                        onCheckedChange = { onToggleBlocked() },
                        modifier = Modifier.testTag("block_switch_${app.packageName}")
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (app.dailyLimitMinutes > 0) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (app.blocked) Icons.Default.Block else Icons.Default.Timer,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (app.dailyLimitMinutes > 0) "Limit: ${app.dailyLimitMinutes} min/day" else "No daily limit",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                OutlinedButton(
                    onClick = onEditLimit,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("limit_btn_${app.packageName}")
                ) {
                    Text("Set Limit")
                }
            }
        }
    }
}

@Composable
private fun LifecycleEventCard(event: AppLifecycleEventEntity) {
    val isUninstall = event.eventType == "UNINSTALLED"
    val timeStr = remember(event.timestamp) {
        SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(event.timestamp))
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isUninstall) MaterialTheme.colorScheme.errorContainer else SafeEmeraldContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isUninstall) Icons.Default.DeleteOutline else Icons.Default.DownloadDone,
                        contentDescription = null,
                        tint = if (isUninstall) MaterialTheme.colorScheme.error else SafeEmerald
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${event.appName} ${if (isUninstall) "Uninstalled" else "Installed"}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isUninstall) {
                        "Preserved final usage: ${formatDurationMinutes((event.finalUsageMs / 60_000L).toInt())}"
                    } else {
                        event.packageName
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = timeStr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EmptySectionCard(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}
