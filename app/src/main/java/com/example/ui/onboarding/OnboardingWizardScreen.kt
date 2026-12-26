package com.example.ui.onboarding

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.example.R
import com.example.services.PermissionChecklistItem
import com.example.services.PermissionKey
import com.example.services.PermissionStatusHelper
import com.example.ui.theme.SafeEmerald
import com.example.ui.theme.SafeEmeraldContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingWizardScreen(
    permissions: List<PermissionChecklistItem>,
    onRefreshPermissions: () -> Unit,
    onAcceptVpnConsentAndStart: () -> Unit,
    onActivateProtectionAndContinue: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showVpnConsentDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshPermissions()
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onAcceptVpnConsentAndStart()
        }
        onRefreshPermissions()
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshPermissions()
    }

    val batteryExemptionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshPermissions()
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grantedMap ->
        val fineGranted = grantedMap[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (fineGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        onRefreshPermissions()
    }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    val grantedCount = permissions.count { it.granted }
    val progress = if (permissions.isEmpty()) 0f else grantedCount.toFloat() / permissions.size.toFloat()

    if (showVpnConsentDialog) {
        AlertDialog(
            onDismissRequest = { showVpnConsentDialog = false },
            icon = { Icon(Icons.Default.VpnLock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Local On-Device DNS VPN Disclosure") },
            text = {
                Text(
                    "SafeNest creates a lightweight local VPN tunnel on this device strictly to inspect DNS domain lookups and block adult, gambling, and parent-blacklisted domains across all apps. " +
                        "No browsing traffic is routed to any external VPN server, and blocked domain logs stay strictly in your private family database."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVpnConsentDialog = false
                        val prepIntent = VpnService.prepare(context)
                        if (prepIntent != null) {
                            vpnLauncher.launch(prepIntent)
                        } else {
                            onAcceptVpnConsentAndStart()
                            onRefreshPermissions()
                        }
                    },
                    modifier = Modifier.testTag("confirm_vpn_consent_button")
                ) {
                    Text("Agree & Enable DNS Filter")
                }
            },
            dismissButton = {
                TextButton(onClick = { showVpnConsentDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Protection Setup Checklist") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("onboarding_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefreshPermissions,
                        modifier = Modifier.testTag("onboarding_refresh_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh permission status")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                val previewPainter = if (LocalInspectionMode.current) {
                                    painterResource(R.drawable.img_onboarding_shield_1798217647215)
                                } else null
                                AsyncImage(
                                    model = R.drawable.img_onboarding_shield_1798217647215,
                                    contentDescription = "Guided Setup Shield",
                                    placeholder = previewPainter,
                                    error = previewPainter,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(84.dp)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(18.dp))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$grantedCount of ${permissions.size} Protections Ready",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Tap any item below to open its exact Android settings screen. Status updates automatically when you return.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                            )
                        }
                    }
                }

                items(permissions, key = { it.key.name }) { item ->
                    PermissionChecklistCard(
                        item = item,
                        secondaryActionLabel = if (item.key == PermissionKey.BATTERY_UNRESTRICTED) "App Info" else null,
                        onSecondaryAction = if (item.key == PermissionKey.BATTERY_UNRESTRICTED) {
                            { context.startActivity(PermissionStatusHelper.buildAppInfoIntent(context)) }
                        } else null,
                        onOpenSettings = {
                            when (item.key) {
                                PermissionKey.LOCAL_VPN -> {
                                    showVpnConsentDialog = true
                                }
                                PermissionKey.LOCATION_BACKGROUND -> {
                                    if (!PermissionStatusHelper.hasFineLocation(context)) {
                                        fineLocationLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                        !PermissionStatusHelper.hasBackgroundLocation(context)
                                    ) {
                                        backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                    } else {
                                        PermissionStatusHelper.buildSettingsIntent(context, item.key)?.let {
                                            context.startActivity(it)
                                        }
                                    }
                                }
                                PermissionKey.DEVICE_ADMIN -> {
                                    PermissionStatusHelper.buildSettingsIntent(context, item.key)?.let {
                                        deviceAdminLauncher.launch(it)
                                    }
                                }
                                PermissionKey.BATTERY_UNRESTRICTED -> {
                                    try {
                                        batteryExemptionLauncher.launch(
                                            PermissionStatusHelper.buildBatteryExemptionIntent(context)
                                        )
                                    } catch (_: Exception) {
                                        PermissionStatusHelper.launchBatteryExemption(context)
                                    }
                                }
                                else -> {
                                    PermissionStatusHelper.buildSettingsIntent(context, item.key)?.let {
                                        context.startActivity(it)
                                    }
                                }
                            }
                        }
                    )
                }

                item {
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            onActivateProtectionAndContinue()
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("activate_protection_button")
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Activate Family Protection & Open Dashboard",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionChecklistCard(
    item: PermissionChecklistItem,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    onOpenSettings: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = if (item.granted) SafeEmeraldContainer else MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (item.granted) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Granted",
                            tint = SafeEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Text(
                            text = "${item.stepNumber}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (item.granted) SafeEmeraldContainer else MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = if (item.granted) "ACTIVE" else "ACTION NEEDED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.granted) SafeEmerald else MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("permission_btn_${item.key.name.lowercase()}")
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (item.granted) "Review Settings" else "Grant Permission")
                    }
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        TextButton(
                            onClick = onSecondaryAction,
                            modifier = Modifier.testTag("permission_secondary_btn_${item.key.name.lowercase()}")
                        ) {
                            Text(secondaryActionLabel)
                        }
                    }
                }
            }
        }
    }
}
