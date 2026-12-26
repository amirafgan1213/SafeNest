package com.example.ui.parent

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private data class DashboardTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val DASHBOARD_TABS = listOf(
    DashboardTab("Overview", Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_overview"),
    DashboardTab("Apps", Icons.Filled.Apps, Icons.Outlined.Apps, "nav_apps"),
    DashboardTab("Web & Chat", Icons.Filled.Language, Icons.Outlined.Language, "nav_web_chat"),
    DashboardTab("Location", Icons.Filled.Place, Icons.Outlined.Place, "nav_location"),
    DashboardTab("Alerts", Icons.Filled.Notifications, Icons.Outlined.Notifications, "nav_alerts")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentDashboardScreen(
    viewModel: SafeNestViewModel,
    userEmail: String?,
    onOpenOnboarding: () -> Unit,
    onLockToPinGate: () -> Unit,
    onSwitchToChildAgent: () -> Unit,
    onSignOut: () -> Unit
) {
    val policy by viewModel.policy.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val lifecycleEvents by viewModel.lifecycleEvents.collectAsStateWithLifecycle()
    val webLogs by viewModel.webLogs.collectAsStateWithLifecycle()
    val safeZones by viewModel.safeZones.collectAsStateWithLifecycle()
    val locationPoints by viewModel.locationPoints.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val unackCount by viewModel.unacknowledgedAlertCount.collectAsStateWithLifecycle()
    val dailyMetrics by viewModel.dailyMetrics.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val selectedPeriod by viewModel.selectedPeriod.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    LaunchedEffect(syncMessage) {
        val msg = syncMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSyncMessage()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "SafeNest · ${DASHBOARD_TABS[selectedTabIndex].label}",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = onLockToPinGate,
                            modifier = Modifier.testTag("lock_dashboard_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Lock & Switch to Child Agent View"
                            )
                        }
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar {
                        DASHBOARD_TABS.forEachIndexed { idx, tab ->
                            val selected = selectedTabIndex == idx
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTabIndex = idx },
                                icon = {
                                    if (idx == 4 && unackCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$unackCount") } }) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        DASHBOARD_TABS.forEachIndexed { idx, tab ->
                            val selected = selectedTabIndex == idx
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTabIndex = idx },
                                icon = {
                                    if (idx == 4 && unackCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$unackCount") } }) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxSize()
                    ) {
                        when (selectedTabIndex) {
                            0 -> ParentOverviewTab(
                                policy = policy,
                                apps = apps,
                                dailyMetrics = dailyMetrics,
                                webLogs = webLogs,
                                permissions = permissions,
                                selectedPeriod = selectedPeriod,
                                onSelectPeriod = viewModel::setReportPeriod,
                                onTogglePauseDevice = viewModel::toggleDevicePause,
                                onOpenOnboarding = onOpenOnboarding,
                                onSyncNow = viewModel::runUsageSyncNow,
                                onPreviewLockOverlay = viewModel::testLockOverlay
                            )
                            1 -> ParentAppsTab(
                                apps = apps,
                                lifecycleEvents = lifecycleEvents,
                                onToggleBlocked = viewModel::toggleAppBlocked,
                                onSetDailyLimit = viewModel::setAppDailyLimit,
                                onRefreshApps = viewModel::runUsageSyncNow
                            )
                            2 -> ParentWebChatTab(
                                policy = policy,
                                webLogs = webLogs,
                                onAcceptVpnConsentAndStart = viewModel::acceptVpnConsentAndStart,
                                onStopDnsVpn = viewModel::stopDnsVpn,
                                onUpdateCategories = viewModel::updateDomainCategories,
                                onAddBlockedDomain = viewModel::addCustomBlockedDomain,
                                onRemoveBlockedDomain = viewModel::removeCustomBlockedDomain,
                                onAddKeyword = viewModel::addFlaggedKeyword,
                                onRemoveKeyword = viewModel::removeFlaggedKeyword
                            )
                            3 -> ParentLocationTab(
                                safeZones = safeZones,
                                locations = locationPoints,
                                onStartLocationService = viewModel::startLocationService,
                                onStopLocationService = viewModel::stopLocationService,
                                onAddSafeZone = viewModel::addSafeZone,
                                onDeleteSafeZone = viewModel::deleteSafeZone
                            )
                            else -> ParentAlertsTab(
                                policy = policy,
                                alerts = alerts,
                                userEmail = userEmail,
                                onAcknowledgeAlert = viewModel::acknowledgeAlert,
                                onToggleBiometric = viewModel::setBiometricEnabled,
                                onChangePin = viewModel::setupParentPin,
                                onUpdateChildName = viewModel::setChildName,
                                onSwitchToChildAgent = {
                                    viewModel.setDeviceRole("CHILD")
                                    onSwitchToChildAgent()
                                },
                                onOpenOnboarding = onOpenOnboarding,
                                onSignOut = onSignOut
                            )
                        }
                    }
                }
            }
        }
    }
}
