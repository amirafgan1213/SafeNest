package com.example.ui.parent

import android.app.Activity
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.LocalPolicyState
import com.example.data.local.WebBlockLogEntity
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParentWebChatTab(
    policy: LocalPolicyState,
    webLogs: List<WebBlockLogEntity>,
    onAcceptVpnConsentAndStart: () -> Unit,
    onStopDnsVpn: () -> Unit,
    onUpdateCategories: (Boolean, Boolean) -> Unit,
    onAddBlockedDomain: (String) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (String) -> Unit
) {
    val context = LocalContext.current
    var showVpnConsent by remember { mutableStateOf(false) }
    var domainInput by remember { mutableStateOf("") }
    var keywordInput by remember { mutableStateOf("") }

    val vpnLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onAcceptVpnConsentAndStart()
        }
    }

    if (showVpnConsent) {
        AlertDialog(
            onDismissRequest = { showVpnConsent = false },
            icon = { Icon(Icons.Default.VpnLock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Enable Local DNS Web Filter?") },
            text = {
                Text(
                    "SafeNest uses Android's local VpnService interface strictly on-device to inspect DNS queries across Chrome, games, and social apps. " +
                        "Blocked domains are sinkholed locally and logged for parent review. No traffic is sent to any third-party VPN server."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVpnConsent = false
                        val prep = VpnService.prepare(context)
                        if (prep != null) vpnLauncher.launch(prep) else onAcceptVpnConsentAndStart()
                    },
                    modifier = Modifier.testTag("web_vpn_consent_confirm")
                ) {
                    Text("Agree & Start Filter")
                }
            },
            dismissButton = {
                TextButton(onClick = { showVpnConsent = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Local On-Device DNS VPN Control Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VpnLock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Local On-Device DNS VPN", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Device-wide DNS sinkhole + Chrome/Browser URL inspection",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = policy.dnsFilterEnabled,
                            onCheckedChange = { enable ->
                                if (enable) showVpnConsent = true else onStopDnsVpn()
                            },
                            modifier = Modifier.testTag("dns_vpn_switch")
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Block Adult Content Domains", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = policy.blockAdultDomains,
                            onCheckedChange = { onUpdateCategories(it, policy.blockGamblingDomains) },
                            modifier = Modifier.testTag("block_adult_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Block Gambling Domains", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = policy.blockGamblingDomains,
                            onCheckedChange = { onUpdateCategories(policy.blockAdultDomains, it) },
                            modifier = Modifier.testTag("block_gambling_switch")
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Custom Blacklisted Domains", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = domainInput,
                            onValueChange = { domainInput = it },
                            placeholder = { Text("e.g. reddit.com") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("custom_domain_input")
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalIconButton(
                            onClick = {
                                if (domainInput.isNotBlank()) {
                                    onAddBlockedDomain(domainInput)
                                    domainInput = ""
                                }
                            },
                            modifier = Modifier.testTag("add_domain_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add blocked domain")
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        policy.customBlockedDomains.sorted().forEach { domain ->
                            InputChip(
                                selected = true,
                                onClick = { onRemoveBlockedDomain(domain) },
                                label = { Text(domain, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelMedium) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove $domain",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // 2. Social & Chat Keyword Monitoring Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Social & Chat Keyword Alerts", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Scans WhatsApp, Instagram, Snapchat, Discord, Telegram & SMS notifications",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = keywordInput,
                            onValueChange = { keywordInput = it },
                            placeholder = { Text("Add high-risk keyword...") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("flagged_keyword_input")
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalIconButton(
                            onClick = {
                                if (keywordInput.isNotBlank()) {
                                    onAddKeyword(keywordInput)
                                    keywordInput = ""
                                }
                            },
                            modifier = Modifier.testTag("add_keyword_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add high-risk keyword")
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        policy.flaggedKeywords.sorted().forEach { word ->
                            InputChip(
                                selected = false,
                                onClick = { onRemoveKeyword(word) },
                                label = { Text(word, style = MaterialTheme.typography.labelMedium) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove $word",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // 3. Recent DNS & Browser Activity Log
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Web & DNS Inspection Log", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (webLogs.isEmpty()) {
            item {
                EmptySectionCard(
                    title = "No Web or DNS Events Logged Yet",
                    subtitle = "Enable the Local DNS VPN Filter or Accessibility Service to record blocked domains and browser visits."
                )
            }
        } else {
            items(webLogs.take(40), key = { it.id }) { log ->
                val timeStr = remember(log.timestamp) {
                    SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(log.timestamp))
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
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = log.domain,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (log.blocked) MaterialTheme.colorScheme.errorContainer else SafeEmeraldContainer
                                ) {
                                    Text(
                                        text = if (log.blocked) "BLOCKED" else "ALLOWED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (log.blocked) MaterialTheme.colorScheme.error else SafeEmerald,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${log.source} · ${log.reason}",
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
