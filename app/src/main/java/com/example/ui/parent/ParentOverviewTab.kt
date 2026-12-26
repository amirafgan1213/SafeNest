package com.example.ui.parent

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ChildAppEntity
import com.example.data.local.DeviceDailyMetricEntity
import com.example.data.local.LocalPolicyState
import com.example.data.local.WebBlockLogEntity
import com.example.services.PermissionChecklistItem
import com.example.services.PermissionStatusHelper
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun ParentOverviewTab(
    policy: LocalPolicyState,
    apps: List<ChildAppEntity>,
    dailyMetrics: List<DeviceDailyMetricEntity>,
    webLogs: List<WebBlockLogEntity>,
    permissions: List<PermissionChecklistItem>,
    selectedPeriod: ReportPeriod,
    onSelectPeriod: (ReportPeriod) -> Unit,
    onTogglePauseDevice: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onSyncNow: () -> Unit,
    onPreviewLockOverlay: () -> Unit
) {
    val context = LocalContext.current
    val activePermissions = permissions.count { it.granted }
    val todayScreenMs = apps.sumOf { it.todayUsageMs }
    val totalDataBytes = apps.sumOf { it.wifiBytesToday + it.mobileBytesToday }
    val blockedWebCount = webLogs.count { it.blocked }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time) }
    val todayPickups = dailyMetrics.firstOrNull { it.dateKey == todayKey }?.unlockCount ?: 0

    // Prepare trend bars for selected period
    val chartBars = remember(dailyMetrics, todayScreenMs, selectedPeriod) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayFmt = SimpleDateFormat(if (selectedPeriod == ReportPeriod.MONTHLY) "d" else "EEE", Locale.US)
        val metricByDate = dailyMetrics.associateBy { it.dateKey }
        val count = when (selectedPeriod) {
            ReportPeriod.DAILY -> 1
            ReportPeriod.WEEKLY -> 7
            ReportPeriod.MONTHLY -> 14
        }
        (count - 1 downTo 0).map { offset ->
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val key = fmt.format(cal.time)
            val rawMs = metricByDate[key]?.totalScreenTimeMs ?: if (offset == 0) todayScreenMs else 0L
            val minutes = (rawMs / 60_000L).toInt()
            val label = if (offset == 0) "Today" else dayFmt.format(cal.time)
            label to minutes
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Background Survival Warning Banner if Android re-enabled battery restrictions
        if (!policy.batteryOptimizationIgnored) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("battery_restriction_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Battery restriction warning",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Background Survival Restricted",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Android battery optimization may pause protection. Set SafeNest to Unrestricted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = { PermissionStatusHelper.launchBatteryExemption(context) },
                            modifier = Modifier.testTag("fix_battery_opt_button")
                        ) {
                            Text("Fix")
                        }
                    }
                }
            }
        }

        // Hero Device Card + Instant Pause Device Now control
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 7.5f)
                    ) {
                        val previewPainter = if (LocalInspectionMode.current) {
                            painterResource(R.drawable.img_safenest_hero_1798217647763)
                        } else null
                        AsyncImage(
                            model = R.drawable.img_safenest_hero_1798217647763,
                            contentDescription = "SafeNest Shield Header",
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color(0xDD06374D),
                                            Color(0x8806374D),
                                            Color(0x2206374D)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(18.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (policy.devicePaused) MaterialTheme.colorScheme.error else SafeEmerald
                            ) {
                                Text(
                                    text = if (policy.devicePaused) "DEVICE PAUSED" else "PROTECTION ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = policy.childName,
                                style = MaterialTheme.typography.headlineLarge,
                                color = Color.White
                            )
                            Text(
                                text = "$activePermissions/${permissions.size} permissions active · Synced via Firestore",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD6EEF7)
                            )
                        }
                    }

                    Column(modifier = Modifier.padding(16.dp)) {
                        // Device Health Telemetry Pills
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TelemetryPill(
                                icon = if (policy.batteryLevel < 15) Icons.Default.BatteryAlert else Icons.Default.BatteryFull,
                                label = "${policy.batteryLevel}% Battery",
                                isAlert = policy.batteryLevel < 15,
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryPill(
                                icon = if (policy.networkStatus == "ONLINE") Icons.Default.Wifi else Icons.Default.WifiOff,
                                label = policy.networkStatus,
                                isAlert = policy.networkStatus != "ONLINE",
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryPill(
                                icon = Icons.Default.CheckCircle,
                                label = if (policy.batteryOptimizationIgnored) "Unrestricted" else "Restricted",
                                isAlert = !policy.batteryOptimizationIgnored,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        // Instant "Pause Device Now" / "Resume Device" Button
                        Button(
                            onClick = onTogglePauseDevice,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (policy.devicePaused) SafeEmerald else MaterialTheme.colorScheme.error,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("pause_device_button")
                        ) {
                            Icon(
                                imageVector = if (policy.devicePaused) Icons.Default.PlayCircle else Icons.Default.PauseCircle,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (policy.devicePaused) {
                                    stringResource(R.string.resume_device)
                                } else {
                                    stringResource(R.string.pause_device_now)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // KPI Summary Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Screen Time",
                    value = formatDurationMinutes((todayScreenMs / 60_000L).toInt()),
                    subtitle = "Today",
                    icon = Icons.Default.PhoneAndroid,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Pickups",
                    value = "$todayPickups",
                    subtitle = "Unlocks today",
                    icon = Icons.Default.Shield,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Web Blocked",
                    value = "$blockedWebCount",
                    subtitle = "DNS & Browser",
                    icon = Icons.Default.Warning,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "App Data",
                    value = formatBytes(totalDataBytes),
                    subtitle = "Wi-Fi + Cell",
                    icon = Icons.Default.Wifi,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Activity Reports Trend Chart (Daily / Weekly / Monthly)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Screen Time Trends",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReportPeriod.entries.forEach { period ->
                            FilterChip(
                                selected = selectedPeriod == period,
                                onClick = { onSelectPeriod(period) },
                                label = {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = period.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("period_chip_${period.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    val primaryColor = MaterialTheme.colorScheme.primary
                    val secondaryColor = MaterialTheme.colorScheme.secondary
                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                    val maxMins = (chartBars.maxOfOrNull { it.second } ?: 60).coerceAtLeast(30)

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    ) {
                        val barCount = chartBars.size.coerceAtLeast(1)
                        val slotWidth = size.width / barCount
                        val barWidth = (slotWidth * 0.56f).coerceIn(10f, 44f)
                        chartBars.forEachIndexed { idx, (_, mins) ->
                            val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                            // Background track
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset(left, 0f),
                                size = Size(barWidth, size.height),
                                cornerRadius = CornerRadius(12f, 12f)
                            )
                            val fraction = (mins.toFloat() / maxMins.toFloat()).coerceIn(0.04f, 1f)
                            val barHeight = size.height * fraction
                            drawRoundRect(
                                color = if (idx == chartBars.lastIndex) primaryColor else secondaryColor,
                                topLeft = Offset(left, size.height - barHeight),
                                size = Size(barWidth, barHeight),
                                cornerRadius = CornerRadius(12f, 12f)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        chartBars.forEach { (label, mins) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (chartBars.size <= 7) {
                                    Text(
                                        text = "${mins}m",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenOnboarding,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("open_setup_wizard_button")
                ) {
                    Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Setup Wizard")
                }
                OutlinedButton(
                    onClick = onSyncNow,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("sync_usage_now_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Stats")
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onPreviewLockOverlay,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("test_lock_overlay_button")
            ) {
                Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Test Full-Screen Parent PIN Lock Overlay")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TelemetryPill(
    icon: ImageVector,
    label: String,
    isAlert: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isAlert) MaterialTheme.colorScheme.errorContainer else SafeEmeraldContainer,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isAlert) MaterialTheme.colorScheme.error else SafeEmerald,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer else SafeEmerald,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(30.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

fun formatDurationMinutes(minutes: Int): String {
    if (minutes <= 0) return "0m"
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
