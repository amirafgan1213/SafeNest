package com.example.ui.parent

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.LocalPolicyState
import com.example.data.local.SafetyAlertEntity
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ParentAlertsTab(
    policy: LocalPolicyState,
    alerts: List<SafetyAlertEntity>,
    userEmail: String?,
    onAcknowledgeAlert: (SafetyAlertEntity) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onChangePin: (String) -> Unit,
    onUpdateChildName: (String) -> Unit,
    onSwitchToChildAgent: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val biometricsSupported = remember(context) { canUseBiometrics(context) }

    var selectedCategory by remember { mutableStateOf("ALL") }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showEditChildNameDialog by remember { mutableStateOf(false) }

    val filteredAlerts = remember(alerts, selectedCategory) {
        when (selectedCategory) {
            "ALL" -> alerts
            "CHAT" -> alerts.filter { it.category == "KEYWORD_FLAG" }
            "WEB" -> alerts.filter { it.category == "WEB_BLOCKED" }
            "APPS" -> alerts.filter { it.category in setOf("APP_BLOCKED", "APP_INSTALL", "APP_UNINSTALL") }
            "SAFETY" -> alerts.filter { it.category in setOf("GEOFENCE", "LOW_BATTERY", "NETWORK_TAMPER") }
            else -> alerts
        }
    }

    if (showChangePinDialog) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            icon = { Icon(Icons.Default.Lock, contentDescription = null) },
            title = { Text("Change 4-Digit Parent PIN") },
            text = {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) newPin = it },
                    label = { Text("New 4-Digit PIN") },
                    singleLine = true,
                    modifier = Modifier.testTag("change_pin_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPin.length == 4) {
                            onChangePin(newPin)
                            showChangePinDialog = false
                        }
                    },
                    enabled = newPin.length == 4,
                    modifier = Modifier.testTag("save_new_pin_button")
                ) {
                    Text("Update PIN")
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showEditChildNameDialog) {
        var childNameInput by remember { mutableStateOf(policy.childName) }
        AlertDialog(
            onDismissRequest = { showEditChildNameDialog = false },
            title = { Text("Child Device Label") },
            text = {
                OutlinedTextField(
                    value = childNameInput,
                    onValueChange = { childNameInput = it.take(60) },
                    label = { Text("Device Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateChildName(childNameInput)
                        showEditChildNameDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditChildNameDialog = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Chronological Safety Alert Feed
        item {
            Text("Safety Alert Feed", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            val filters = listOf("ALL" to "All", "CHAT" to "Chat", "WEB" to "Web", "APPS" to "Apps", "SAFETY" to "GPS & Tamper")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters) { (key, label) ->
                    FilterChip(
                        selected = selectedCategory == key,
                        onClick = { selectedCategory = key },
                        label = { Text(label) },
                        modifier = Modifier.testTag("alert_filter_${key.lowercase()}")
                    )
                }
            }
        }

        if (filteredAlerts.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "All Clear — No Alerts",
                    subtitle = "Flagged chat keywords, geofence entries/exits, blocked attempts, low battery (<15%), and offline/tamper events appear here chronologically."
                )
            }
        } else {
            items(filteredAlerts.take(50), key = { it.id }) { alert ->
                SafetyAlertCard(alert = alert, onAcknowledge = { onAcknowledgeAlert(alert) })
            }
        }

        // 2. Parent Security, Role & Account Controls
        item {
            Spacer(Modifier.height(6.dp))
            Text("Parent Security & Device Controls", style = MaterialTheme.typography.titleLarge)
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!userEmail.isNullOrBlank()) {
                        Text(
                            text = "Family Account: $userEmail",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Biometric Parent Unlock", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (biometricsSupported) "Use fingerprint/face to open Dashboard" else "Biometrics not enrolled on this device",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = policy.biometricEnabled,
                            enabled = biometricsSupported,
                            onCheckedChange = onToggleBiometric,
                            modifier = Modifier.testTag("biometric_toggle_switch")
                        )
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showChangePinDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("change_pin_button")
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Change PIN")
                        }
                        OutlinedButton(
                            onClick = { showEditChildNameDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("rename_child_button")
                        ) {
                            Text("Rename Device")
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenOnboarding,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_onboarding_button")
                    ) {
                        Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open 8-Step Permission Onboarding Wizard")
                    }

                    Button(
                        onClick = onSwitchToChildAgent,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("switch_to_child_view_button")
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Lock & Switch to Child Agent View")
                    }

                    TextButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Sign Out of Family Account", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SafetyAlertCard(
    alert: SafetyAlertEntity,
    onAcknowledge: () -> Unit
) {
    val timeStr = remember(alert.timestamp) {
        SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(alert.timestamp))
    }
    val icon: ImageVector = when (alert.category) {
        "KEYWORD_FLAG" -> Icons.Default.Forum
        "WEB_BLOCKED" -> Icons.Default.Language
        "APP_BLOCKED" -> Icons.Default.Block
        "GEOFENCE" -> Icons.Default.Place
        "LOW_BATTERY" -> Icons.Default.BatteryAlert
        else -> Icons.Default.Warning
    }
    val highSeverity = alert.severity == "HIGH"

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (alert.acknowledged) MaterialTheme.colorScheme.surface else {
                if (highSeverity) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highSeverity) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(alert.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${alert.sourceApp.ifBlank { alert.category }} · $timeStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!alert.acknowledged) {
                    TextButton(
                        onClick = onAcknowledge,
                        modifier = Modifier.testTag("ack_alert_${alert.id}")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ack")
                    }
                } else {
                    Surface(shape = RoundedCornerShape(50), color = SafeEmeraldContainer) {
                        Text(
                            text = "REVIEWED",
                            style = MaterialTheme.typography.labelSmall,
                            color = SafeEmerald,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (alert.detail.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = alert.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
