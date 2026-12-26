package com.example.ui.parent

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.LocationPointEntity
import com.example.data.local.SafeZoneEntity
import com.example.services.LocationTrackingService
import com.example.services.PermissionStatusHelper
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

@Composable
fun ParentLocationTab(
    safeZones: List<SafeZoneEntity>,
    locations: List<LocationPointEntity>,
    onStartLocationService: () -> Unit,
    onStopLocationService: () -> Unit,
    onAddSafeZone: (name: String, lat: Double, lon: Double, radiusMeters: Double) -> Unit,
    onDeleteSafeZone: (SafeZoneEntity) -> Unit
) {
    val context = LocalContext.current
    var showCreateZoneDialog by remember { mutableStateOf(false) }
    var isTracking by remember { mutableStateOf(LocationTrackingService.isRunning) }

    val latest = locations.firstOrNull()

    val bgLocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        isTracking = true
        onStartLocationService()
    }

    val fineLocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !PermissionStatusHelper.hasBackgroundLocation(context)
            ) {
                bgLocLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else {
                isTracking = true
                onStartLocationService()
            }
        }
    }

    if (showCreateZoneDialog) {
        var zoneName by remember { mutableStateOf("") }
        var latText by remember { mutableStateOf(String.format(Locale.US, "%.5f", latest?.latitude ?: 37.42199)) }
        var lonText by remember { mutableStateOf(String.format(Locale.US, "%.5f", latest?.longitude ?: -122.08405)) }
        var radiusMeters by remember { mutableFloatStateOf(200f) }

        AlertDialog(
            onDismissRequest = { showCreateZoneDialog = false },
            icon = { Icon(Icons.Default.AddLocationAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Create Safe Zone Geofence") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = zoneName,
                        onValueChange = { zoneName = it },
                        label = { Text("Zone Name (e.g. Home, School)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("safe_zone_name_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = latText,
                            onValueChange = { latText = it },
                            label = { Text("Latitude") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lonText,
                            onValueChange = { lonText = it },
                            label = { Text("Longitude") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = "Geofence Radius: ${radiusMeters.toInt()} meters",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Slider(
                        value = radiusMeters,
                        onValueChange = { radiusMeters = (it / 25f).toInt() * 25f },
                        valueRange = 50f..2000f
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val lat = latText.toDoubleOrNull() ?: 37.42199
                        val lon = lonText.toDoubleOrNull() ?: -122.08405
                        onAddSafeZone(zoneName.ifBlank { "Safe Zone" }, lat, lon, radiusMeters.toDouble())
                        showCreateZoneDialog = false
                    },
                    modifier = Modifier.testTag("save_safe_zone_button")
                ) {
                    Text("Create Zone")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateZoneDialog = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live GPS Breadcrumb & Safe Zone Radar Map Canvas
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Live Location & Breadcrumb Map", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (latest != null) {
                                    val zoneTag = if (latest.zoneName.isNotBlank()) " · Inside ${latest.zoneName}" else ""
                                    String.format(Locale.US, "%.5f, %.5f%s", latest.latitude, latest.longitude, zoneTag)
                                } else {
                                    "Start GPS tracking to plot live location and breadcrumbs"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isTracking) SafeEmeraldContainer else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = if (isTracking) "GPS LIVE" else "IDLE",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isTracking) SafeEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    SafeZoneBreadcrumbMap(
                        locations = locations,
                        safeZones = safeZones,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (isTracking) {
                                    isTracking = false
                                    onStopLocationService()
                                } else if (!PermissionStatusHelper.hasFineLocation(context)) {
                                    fineLocLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else {
                                    isTracking = true
                                    onStartLocationService()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_gps_tracking_button")
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isTracking) "Pause GPS" else "Start GPS")
                        }
                        FilledTonalButton(
                            onClick = { showCreateZoneDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("add_safe_zone_button")
                        ) {
                            Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Safe Zone")
                        }
                    }
                }
            }
        }

        // 2. Active Safe Zones (Geofences)
        item {
            Text("Safe Zones (Geofences)", style = MaterialTheme.typography.titleMedium)
        }

        if (safeZones.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "No Safe Zones Created",
                    subtitle = "Create circular geofences around Home, School, or Practice to get instant entry and exit alerts.",
                    actionLabel = "Add First Safe Zone",
                    onAction = { showCreateZoneDialog = true }
                )
            }
        } else {
            items(safeZones, key = { it.id }) { zone ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(zone.name, style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (zone.lastState == "INSIDE") SafeEmeraldContainer else MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = zone.lastState,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (zone.lastState == "INSIDE") SafeEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.4f, %.4f · %dm radius",
                                    zone.latitude,
                                    zone.longitude,
                                    zone.radiusMeters.toInt()
                                ),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onDeleteSafeZone(zone) },
                            modifier = Modifier.testTag("delete_zone_${zone.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete ${zone.name}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        // 3. Recent GPS Breadcrumbs
        item {
            Text("Location History Breadcrumbs", style = MaterialTheme.typography.titleMedium)
        }

        if (locations.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "Waiting for First GPS Fix",
                    subtitle = "Tap Start GPS above to record periodic coordinates from FusedLocationProviderClient."
                )
            }
        } else {
            items(locations.take(15), key = { it.id }) { pt ->
                val timeStr = remember(pt.timestamp) {
                    SimpleDateFormat("MMM d, h:mm:ss a", Locale.US).format(Date(pt.timestamp))
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.GpsFixed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = String.format(Locale.US, "%.5f, %.5f", pt.latitude, pt.longitude),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = buildString {
                                    if (pt.zoneName.isNotBlank()) append("Inside ${pt.zoneName} · ")
                                    append("Accuracy ±${pt.accuracyMeters.toInt()}m")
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
        }
    }
}

@Composable
private fun SafeZoneBreadcrumbMap(
    locations: List<LocationPointEntity>,
    safeZones: List<SafeZoneEntity>,
    modifier: Modifier = Modifier
) {
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = bg,
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Subtle topographic map grid
                val step = 42f
                var x = step
                while (x < w) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                    x += step
                }
                var y = step
                while (y < h) {
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                    y += step
                }

                val allLats = locations.map { it.latitude } + safeZones.map { it.latitude }
                val allLons = locations.map { it.longitude } + safeZones.map { it.longitude }
                if (allLats.isEmpty()) {
                    // Empty radar rings centered cleanly
                    val c = Offset(w / 2f, h / 2f)
                    drawCircle(primary.copy(alpha = 0.12f), radius = h * 0.36f, center = c)
                    drawCircle(primary.copy(alpha = 0.25f), radius = h * 0.36f, center = c, style = Stroke(2f))
                    drawCircle(primary.copy(alpha = 0.22f), radius = h * 0.18f, center = c)
                    drawCircle(primary, radius = 10f, center = c)
                    return@Canvas
                }

                val minLat = allLats.min()
                val maxLat = allLats.max()
                val minLon = allLons.min()
                val maxLon = allLons.max()
                val spanLat = max(maxLat - minLat, 0.004)
                val spanLon = max(maxLon - minLon, 0.004)
                val pad = 36f

                fun toOffset(lat: Double, lon: Double): Offset {
                    val nx = ((lon - minLon) / spanLon).toFloat().coerceIn(0f, 1f)
                    val ny = 1f - ((lat - minLat) / spanLat).toFloat().coerceIn(0f, 1f)
                    return Offset(pad + nx * (w - pad * 2f), pad + ny * (h - pad * 2f))
                }

                // Draw Safe Zone circles
                safeZones.forEach { zone ->
                    val center = toOffset(zone.latitude, zone.longitude)
                    val rPx = ((zone.radiusMeters / 111_000.0) / spanLat * (h - pad * 2f)).toFloat().coerceIn(24f, h * 0.38f)
                    drawCircle(secondary.copy(alpha = 0.18f), radius = rPx, center = center)
                    drawCircle(secondary, radius = rPx, center = center, style = Stroke(2.5f))
                }

                // Draw breadcrumb path
                val ordered = locations.take(25).reversed()
                if (ordered.size >= 2) {
                    val path = Path()
                    ordered.forEachIndexed { idx, pt ->
                        val o = toOffset(pt.latitude, pt.longitude)
                        if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                    }
                    drawPath(path, color = primary.copy(alpha = 0.7f), style = Stroke(width = 5f, cap = StrokeCap.Round))
                }

                // Draw breadcrumb dots + latest child beacon
                ordered.forEachIndexed { idx, pt ->
                    val o = toOffset(pt.latitude, pt.longitude)
                    if (idx == ordered.lastIndex) {
                        drawCircle(tertiary.copy(alpha = 0.3f), radius = 22f, center = o)
                        drawCircle(Color.White, radius = 11f, center = o)
                        drawCircle(tertiary, radius = 8f, center = o)
                    } else {
                        drawCircle(primary, radius = 5f, center = o)
                    }
                }
            }
        }
    }
}
