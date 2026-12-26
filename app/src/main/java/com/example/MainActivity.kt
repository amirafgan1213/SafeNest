package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.remote.FirebaseSyncRepository
import com.example.services.ChildProtectionService
import com.example.services.DnsVpnService
import com.example.services.LocationTrackingService
import com.example.services.PermissionChecklistItem
import com.example.services.PermissionStatusHelper
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutSafely
import com.example.ui.onboarding.OnboardingWizardScreen
import com.example.ui.overlay.BlockOverlayManager
import com.example.ui.overlay.ChildAgentStatusScreen
import com.example.ui.parent.DeviceAgentController
import com.example.ui.parent.ParentDashboardScreen
import com.example.ui.parent.PinGateMode
import com.example.ui.parent.PinGateScreen
import com.example.ui.parent.SafeNestViewModel
import com.example.ui.theme.SafeNestTheme
import com.example.workers.UsageSyncWorker
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_PIN_GATE = "pin_gate"
const val ROUTE_PIN_SWITCH_CHILD = "pin_switch_child"
const val ROUTE_ONBOARDING = "onboarding_wizard"
const val ROUTE_PARENT_DASHBOARD = "parent_dashboard"
const val ROUTE_CHILD_AGENT = "child_agent_status"

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        UsageSyncWorker.schedulePeriodic(applicationContext)
        setContent {
            SafeNestTheme {
                SafeNestRootApp()
            }
        }
    }
}

@Composable
private fun SafeNestRootApp() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedSafeNestHost(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun AuthenticatedSafeNestHost(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: SafeNestViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val firestore = FirebaseFirestore.getInstance(databaseId)
                val localDb = SafeNestDatabase.getInstance(app)
                val policyPrefs = PolicyPreferences(app)
                val syncRepo = FirebaseSyncRepository(firestore)
                val controller = AndroidDeviceAgentController(app)
                SafeNestViewModel(
                    db = localDb,
                    policyPrefs = policyPrefs,
                    syncRepo = syncRepo,
                    currentUserId = currentUserId,
                    agentController = controller
                )
            }
        }
    )

    val policy by viewModel.policy.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = ROUTE_PIN_GATE
    ) {
        composable(ROUTE_PIN_GATE) {
            PinGateScreen(
                policy = policy,
                mode = PinGateMode.UNLOCK_PARENT,
                onPinCreated = viewModel::setupParentPin,
                onUnlocked = {
                    viewModel.setDeviceRole("PARENT")
                    val destination = if (!policy.onboardingCompleted) ROUTE_ONBOARDING else ROUTE_PARENT_DASHBOARD
                    navController.navigate(destination) {
                        popUpTo(ROUTE_PIN_GATE) { inclusive = true }
                    }
                },
                onSwitchToChildAgent = {
                    viewModel.setDeviceRole("CHILD")
                    viewModel.startProtectionServices()
                    navController.navigate(ROUTE_CHILD_AGENT) {
                        popUpTo(ROUTE_PIN_GATE) { inclusive = true }
                    }
                }
            )
        }

        composable(ROUTE_PIN_SWITCH_CHILD) {
            PinGateScreen(
                policy = policy,
                mode = PinGateMode.SWITCH_TO_CHILD,
                onPinCreated = viewModel::setupParentPin,
                onUnlocked = {
                    viewModel.setDeviceRole("CHILD")
                    viewModel.startProtectionServices()
                    navController.navigate(ROUTE_CHILD_AGENT) {
                        popUpTo(ROUTE_PARENT_DASHBOARD) { inclusive = true }
                    }
                },
                onSwitchToChildAgent = {
                    viewModel.setDeviceRole("CHILD")
                    viewModel.startProtectionServices()
                    navController.navigate(ROUTE_CHILD_AGENT) {
                        popUpTo(ROUTE_PARENT_DASHBOARD) { inclusive = true }
                    }
                },
                onCancel = {
                    navController.popBackStack()
                }
            )
        }

        composable(ROUTE_ONBOARDING) {
            OnboardingWizardScreen(
                permissions = permissions,
                onRefreshPermissions = viewModel::refreshPermissions,
                onAcceptVpnConsentAndStart = viewModel::acceptVpnConsentAndStart,
                onActivateProtectionAndContinue = {
                    viewModel.startProtectionServices()
                    navController.navigate(ROUTE_PARENT_DASHBOARD) {
                        popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                    }
                },
                onBack = {
                    if (!navController.popBackStack()) {
                        navController.navigate(ROUTE_PARENT_DASHBOARD) {
                            popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                        }
                    }
                }
            )
        }

        composable(ROUTE_PARENT_DASHBOARD) {
            ParentDashboardScreen(
                viewModel = viewModel,
                userEmail = userEmail,
                onOpenOnboarding = { navController.navigate(ROUTE_ONBOARDING) },
                onLockToPinGate = {
                    navController.navigate(ROUTE_PIN_SWITCH_CHILD)
                },
                onSwitchToChildAgent = {
                    viewModel.startProtectionServices()
                    navController.navigate(ROUTE_CHILD_AGENT) {
                        popUpTo(ROUTE_PARENT_DASHBOARD) { inclusive = true }
                    }
                },
                onSignOut = {
                    signOutSafely(credentialManager = credentialManager, scope = scope)
                }
            )
        }

        composable(ROUTE_CHILD_AGENT) {
            ChildAgentStatusScreen(
                policy = policy,
                permissions = permissions,
                onUnlockParentDashboard = {
                    navController.navigate(ROUTE_PIN_GATE) {
                        popUpTo(ROUTE_CHILD_AGENT) { inclusive = true }
                    }
                }
            )
        }
    }
}

private class AndroidDeviceAgentController(private val appContext: Context) : DeviceAgentController {

    override fun refreshPermissions(): List<PermissionChecklistItem> {
        return PermissionStatusHelper.getChecklist(appContext)
    }

    override fun triggerUsageSyncNow() {
        UsageSyncWorker.runNow(appContext)
    }

    override fun startChildProtectionAgent() {
        ChildProtectionService.start(appContext)
    }

    override fun startDnsVpnService() {
        val intent = Intent(appContext, DnsVpnService::class.java).apply {
            action = DnsVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    override fun stopDnsVpnService() {
        val intent = Intent(appContext, DnsVpnService::class.java).apply {
            action = DnsVpnService.ACTION_STOP
        }
        appContext.startService(intent)
    }

    override fun startLocationTrackingService() {
        val intent = Intent(appContext, LocationTrackingService::class.java).apply {
            action = LocationTrackingService.ACTION_START
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    override fun syncGeofencesNow() {
        if (PermissionStatusHelper.hasFineLocation(appContext)) {
            val intent = Intent(appContext, LocationTrackingService::class.java).apply {
                action = LocationTrackingService.ACTION_SYNC_GEOFENCES
            }
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    override fun stopLocationTrackingService() {
        val intent = Intent(appContext, LocationTrackingService::class.java).apply {
            action = LocationTrackingService.ACTION_STOP
        }
        appContext.startService(intent)
    }

    override fun showTestBlockOverlay(title: String, reason: String) {
        BlockOverlayManager.showOverlay(
            context = appContext,
            blockKey = "preview_overlay",
            title = title,
            reason = reason,
            isDevicePaused = false
        )
    }

    override fun dismissOverlay() {
        BlockOverlayManager.dismissOverlay(appContext)
    }

    override fun isIgnoringBatteryOptimizations(): Boolean {
        return PermissionStatusHelper.isIgnoringBatteryOptimizations(appContext)
    }
}
