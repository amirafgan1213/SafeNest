package com.example.ui.parent

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppLifecycleEventEntity
import com.example.data.local.AppUsageDailyEntity
import com.example.data.local.ChildAppEntity
import com.example.data.local.DeviceDailyMetricEntity
import com.example.data.local.LocalPolicyState
import com.example.data.local.LocationPointEntity
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafeZoneEntity
import com.example.data.local.SafetyAlertEntity
import com.example.data.local.WebBlockLogEntity
import com.example.data.remote.FirebaseSyncRepository
import com.example.services.PermissionChecklistItem
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ReportPeriod(val label: String, val days: Int) {
    DAILY("Daily", 1),
    WEEKLY("Weekly", 7),
    MONTHLY("Monthly", 30)
}

interface DeviceAgentController {
    fun refreshPermissions(): List<PermissionChecklistItem>
    fun triggerUsageSyncNow()
    fun startChildProtectionAgent()
    fun startDnsVpnService()
    fun stopDnsVpnService()
    fun startLocationTrackingService()
    fun syncGeofencesNow()
    fun stopLocationTrackingService()
    fun showTestBlockOverlay(title: String, reason: String)
    fun dismissOverlay()
    fun isIgnoringBatteryOptimizations(): Boolean
}

class SafeNestViewModel(
    private val db: SafeNestDatabase,
    private val policyPrefs: PolicyPreferences,
    private val syncRepo: FirebaseSyncRepository,
    private val currentUserId: String,
    private val agentController: DeviceAgentController
) : ViewModel() {

    companion object {
        private const val TAG = "SafeNestVM"
        private const val STOP_TIMEOUT_MS = 5000L
    }

    private val thirtyDaysAgoKey: String = run {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -29) }
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    val policy: StateFlow<LocalPolicyState> = policyPrefs.policyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LocalPolicyState())

    val apps: StateFlow<List<ChildAppEntity>> = db.childAppDao().observeAllApps()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val dailyUsage: StateFlow<List<AppUsageDailyEntity>> = db.appUsageDailyDao().observeUsageSince(thirtyDaysAgoKey)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val lifecycleEvents: StateFlow<List<AppLifecycleEventEntity>> = db.appLifecycleDao().observeEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val webLogs: StateFlow<List<WebBlockLogEntity>> = db.webBlockLogDao().observeLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val safeZones: StateFlow<List<SafeZoneEntity>> = db.safeZoneDao().observeSafeZones()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val locationPoints: StateFlow<List<LocationPointEntity>> = db.locationPointDao().observeRecentLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val alerts: StateFlow<List<SafetyAlertEntity>> = db.safetyAlertDao().observeAlerts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val unacknowledgedAlertCount: StateFlow<Int> = db.safetyAlertDao().observeUnacknowledgedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0)

    val dailyMetrics: StateFlow<List<DeviceDailyMetricEntity>> = db.deviceDailyMetricDao().observeMetricsSince(thirtyDaysAgoKey)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _permissions = MutableStateFlow(agentController.refreshPermissions())
    val permissions: StateFlow<List<PermissionChecklistItem>> = _permissions.asStateFlow()

    private val _selectedPeriod = MutableStateFlow(ReportPeriod.WEEKLY)
    val selectedPeriod: StateFlow<ReportPeriod> = _selectedPeriod.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _cloudSyncHealthy = MutableStateFlow(true)
    val cloudSyncHealthy: StateFlow<Boolean> = _cloudSyncHealthy.asStateFlow()

    init {
        attachRealtimeCloudSync()
        agentController.triggerUsageSyncNow()
    }

    private fun attachRealtimeCloudSync() {
        if (currentUserId.isBlank()) return

        // 1. Observe remote FamilyPolicy
        viewModelScope.launch {
            syncRepo.observeFamilyPolicy(currentUserId)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Policy cloud stream issue", fsError ?: error)
                    _cloudSyncHealthy.value = false
                }
                .collect { remote ->
                    _cloudSyncHealthy.value = true
                    if (remote == null) {
                        val local = policyPrefs.getSnapshot()
                        syncRepo.upsertFamilyPolicy(local)
                    } else {
                        policyPrefs.applyRemotePolicy(
                            deviceRole = null,
                            childName = remote.childName,
                            devicePaused = remote.devicePaused,
                            pinHash = remote.pinHash,
                            biometricEnabled = remote.biometricEnabled,
                            dnsFilterEnabled = remote.dnsFilterEnabled,
                            blockAdultDomains = remote.blockAdultDomains,
                            blockGamblingDomains = remote.blockGamblingDomains,
                            customBlockedDomains = remote.customBlockedDomains,
                            flaggedKeywords = remote.flaggedKeywords,
                            batteryLevel = remote.batteryLevel.toInt(),
                            batteryOptimizationIgnored = remote.batteryOptimizationIgnored,
                            networkStatus = remote.networkStatus
                        )
                    }
                }
        }

        // 2. Observe remote AppRules
        viewModelScope.launch {
            syncRepo.observeAppRules(currentUserId)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "App rules cloud stream issue", fsError ?: error)
                }
                .collect { remoteRules ->
                    for (rule in remoteRules) {
                        val local = db.childAppDao().getByPackage(rule.packageName)
                        if (local == null) {
                            db.childAppDao().upsert(
                                ChildAppEntity(
                                    packageName = rule.packageName,
                                    appName = rule.appName,
                                    status = if (rule.status == "UNINSTALLED") ChildAppEntity.STATUS_UNINSTALLED else ChildAppEntity.STATUS_INSTALLED,
                                    blocked = rule.blocked,
                                    dailyLimitMinutes = rule.dailyLimitMinutes.toInt(),
                                    todayUsageMs = rule.todayUsageMinutes * 60_000L,
                                    totalUsageMs = rule.todayUsageMinutes * 60_000L,
                                    wifiBytesToday = rule.todayDataBytes
                                )
                            )
                        } else {
                            if (local.blocked != rule.blocked) {
                                db.childAppDao().setBlocked(rule.packageName, rule.blocked)
                            }
                            if (local.dailyLimitMinutes != rule.dailyLimitMinutes.toInt()) {
                                db.childAppDao().setDailyLimit(rule.packageName, rule.dailyLimitMinutes.toInt())
                            }
                        }
                    }
                }
        }

        // 3. Observe remote SafeZones
        viewModelScope.launch {
            syncRepo.observeSafeZones(currentUserId)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Safe zones cloud stream issue", fsError ?: error)
                }
                .collect { remoteZones ->
                    if (remoteZones.isNotEmpty()) {
                        val mapped = remoteZones.map { rz ->
                            SafeZoneEntity(
                                id = rz.id,
                                name = rz.name,
                                latitude = rz.latitude,
                                longitude = rz.longitude,
                                radiusMeters = rz.radiusMeters,
                                active = rz.active
                            )
                        }
                        db.safeZoneDao().upsertAll(mapped)
                    }
                }
        }

        // 4. Observe remote Alerts
        viewModelScope.launch {
            syncRepo.observeAlerts(currentUserId)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Alerts cloud stream issue", fsError ?: error)
                }
                .collect { remoteAlerts ->
                    if (remoteAlerts.isNotEmpty()) {
                        val mapped = remoteAlerts.map { ra ->
                            SafetyAlertEntity(
                                id = ra.id,
                                category = ra.category,
                                severity = ra.severity,
                                title = ra.title,
                                detail = ra.detail,
                                sourceApp = ra.sourceApp,
                                acknowledged = ra.acknowledged,
                                timestamp = ra.eventEpochMs,
                                synced = true
                            )
                        }
                        db.safetyAlertDao().upsertAll(mapped)
                    }
                }
        }
    }

    fun refreshPermissions() {
        _permissions.value = agentController.refreshPermissions()
        viewModelScope.launch {
            val ignored = agentController.isIgnoringBatteryOptimizations()
            val cur = policyPrefs.getSnapshot()
            if (cur.batteryOptimizationIgnored != ignored) {
                policyPrefs.updateDeviceHealth(cur.batteryLevel, ignored, cur.networkStatus)
                syncRepo.updateDeviceHealthHeartbeat(cur.batteryLevel, ignored, cur.networkStatus)
            }
        }
    }

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    fun setReportPeriod(period: ReportPeriod) {
        _selectedPeriod.value = period
    }

    fun setupParentPin(pin: String) {
        viewModelScope.launch {
            policyPrefs.setPin(pin)
            pushCurrentPolicy("Parent PIN saved and synced.")
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            policyPrefs.setBiometricEnabled(enabled)
            pushCurrentPolicy(if (enabled) "Biometric unlock enabled." else "Biometric unlock disabled.")
        }
    }

    fun setDeviceRole(role: String) {
        viewModelScope.launch {
            policyPrefs.setDeviceRole(role)
            if (role == "CHILD") {
                agentController.startChildProtectionAgent()
            }
            pushCurrentPolicy("Switched mode to ${if (role == "CHILD") "Child Device Agent" else "Parent Dashboard"}.")
        }
    }

    fun setChildName(name: String) {
        val cleaned = name.trim().take(60)
        if (cleaned.isBlank()) return
        viewModelScope.launch {
            policyPrefs.setChildName(cleaned)
            pushCurrentPolicy("Updated device label to $cleaned.")
        }
    }

    fun toggleDevicePause() {
        viewModelScope.launch {
            val current = policyPrefs.getSnapshot()
            val nextPaused = !current.devicePaused
            policyPrefs.setDevicePaused(nextPaused)
            if (!nextPaused) {
                agentController.dismissOverlay()
            }
            pushCurrentPolicy(
                if (nextPaused) "Device Paused — lock synced immediately." else "Device Resumed."
            )
        }
    }

    fun toggleAppBlocked(app: ChildAppEntity) {
        viewModelScope.launch {
            val nextBlocked = !app.blocked
            db.childAppDao().setBlocked(app.packageName, nextBlocked)
            val res = syncRepo.upsertAppRuleParentControl(
                packageName = app.packageName,
                appName = app.appName,
                blocked = nextBlocked,
                dailyLimitMinutes = app.dailyLimitMinutes,
                status = if (app.status == ChildAppEntity.STATUS_UNINSTALLED) "UNINSTALLED" else "INSTALLED",
                todayUsageMinutes = app.todayUsageMs / 60_000L,
                todayDataBytes = app.wifiBytesToday + app.mobileBytesToday
            )
            _syncMessage.value = if (res.isSuccess) {
                if (nextBlocked) "${app.appName} blocked across device." else "${app.appName} unblocked."
            } else {
                "${app.appName} updated locally (will sync when online)."
            }
        }
    }

    fun setAppDailyLimit(app: ChildAppEntity, minutes: Int) {
        val clamped = minutes.coerceIn(0, 1440)
        viewModelScope.launch {
            db.childAppDao().setDailyLimit(app.packageName, clamped)
            syncRepo.upsertAppRuleParentControl(
                packageName = app.packageName,
                appName = app.appName,
                blocked = app.blocked,
                dailyLimitMinutes = clamped,
                status = if (app.status == ChildAppEntity.STATUS_UNINSTALLED) "UNINSTALLED" else "INSTALLED",
                todayUsageMinutes = app.todayUsageMs / 60_000L,
                todayDataBytes = app.wifiBytesToday + app.mobileBytesToday
            )
            _syncMessage.value = if (clamped == 0) {
                "Removed daily time limit for ${app.appName}."
            } else {
                "Set ${app.appName} limit to $clamped min/day."
            }
        }
    }

    fun acceptVpnConsentAndStart() {
        viewModelScope.launch {
            policyPrefs.setVpnConsentAccepted(true)
            policyPrefs.setDnsFilterEnabled(true)
            agentController.startDnsVpnService()
            pushCurrentPolicy("Local DNS VPN filter started.")
        }
    }

    fun stopDnsVpn() {
        viewModelScope.launch {
            policyPrefs.setDnsFilterEnabled(false)
            agentController.stopDnsVpnService()
            pushCurrentPolicy("Local DNS VPN filter stopped.")
        }
    }

    fun updateDomainCategories(blockAdult: Boolean, blockGambling: Boolean) {
        viewModelScope.launch {
            policyPrefs.setDomainCategories(blockAdult, blockGambling)
            pushCurrentPolicy("DNS filter categories updated.")
        }
    }

    fun addCustomBlockedDomain(rawDomain: String) {
        val cleaned = rawDomain.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore("/").take(160)
        if (cleaned.length < 3 || !cleaned.contains(".")) {
            _syncMessage.value = "Enter a valid domain such as example.com"
            return
        }
        viewModelScope.launch {
            val current = policyPrefs.getSnapshot().customBlockedDomains
            policyPrefs.setCustomBlockedDomains(current + cleaned)
            pushCurrentPolicy("Added $cleaned to DNS & browser blacklist.")
        }
    }

    fun removeCustomBlockedDomain(domain: String) {
        viewModelScope.launch {
            val current = policyPrefs.getSnapshot().customBlockedDomains
            policyPrefs.setCustomBlockedDomains(current - domain)
            pushCurrentPolicy("Removed $domain from blacklist.")
        }
    }

    fun addFlaggedKeyword(rawKeyword: String) {
        val cleaned = rawKeyword.trim().lowercase().take(60)
        if (cleaned.length < 2) {
            _syncMessage.value = "Keyword must be at least 2 characters."
            return
        }
        viewModelScope.launch {
            val current = policyPrefs.getSnapshot().flaggedKeywords
            policyPrefs.setFlaggedKeywords(current + cleaned)
            pushCurrentPolicy("Monitoring chats for '$cleaned'.")
        }
    }

    fun removeFlaggedKeyword(keyword: String) {
        viewModelScope.launch {
            val current = policyPrefs.getSnapshot().flaggedKeywords
            policyPrefs.setFlaggedKeywords(current - keyword)
            pushCurrentPolicy("Removed '$keyword' from alert keywords.")
        }
    }

    fun addSafeZone(name: String, lat: Double, lon: Double, radiusMeters: Double) {
        val cleanName = name.trim().take(80)
        if (cleanName.isBlank()) {
            _syncMessage.value = "Enter a Safe Zone name (e.g. Home or School)."
            return
        }
        val zoneId = "zone_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val clampedRadius = radiusMeters.coerceIn(50.0, 5000.0)
        viewModelScope.launch {
            val entity = SafeZoneEntity(
                id = zoneId,
                name = cleanName,
                latitude = lat.coerceIn(-90.0, 90.0),
                longitude = lon.coerceIn(-180.0, 180.0),
                radiusMeters = clampedRadius,
                active = true
            )
            db.safeZoneDao().upsert(entity)
            agentController.syncGeofencesNow()
            val res = syncRepo.upsertSafeZone(zoneId, cleanName, entity.latitude, entity.longitude, clampedRadius, true)
            _syncMessage.value = if (res.isSuccess) {
                "Safe Zone '$cleanName' (${clampedRadius.toInt()}m) active."
            } else {
                "Safe Zone '$cleanName' saved locally."
            }
        }
    }

    fun deleteSafeZone(zone: SafeZoneEntity) {
        viewModelScope.launch {
            db.safeZoneDao().deleteById(zone.id)
            agentController.syncGeofencesNow()
            syncRepo.deleteSafeZone(zone.id)
            _syncMessage.value = "Deleted Safe Zone '${zone.name}'."
        }
    }

    fun acknowledgeAlert(alert: SafetyAlertEntity) {
        viewModelScope.launch {
            db.safetyAlertDao().markAcknowledged(alert.id)
            syncRepo.acknowledgeAlert(alert.id)
        }
    }

    fun startProtectionServices() {
        viewModelScope.launch {
            policyPrefs.setOnboardingCompleted(true)
            agentController.startChildProtectionAgent()
            agentController.triggerUsageSyncNow()
            _syncMessage.value = "Family Protection Agent is now active."
        }
    }

    fun startLocationService() {
        agentController.startLocationTrackingService()
        _syncMessage.value = "GPS & Safe Zone tracking started."
    }

    fun stopLocationService() {
        agentController.stopLocationTrackingService()
        _syncMessage.value = "GPS tracking paused."
    }

    fun runUsageSyncNow() {
        agentController.triggerUsageSyncNow()
        _syncMessage.value = "Refreshing UsageStats, NetworkStats & app inventory..."
    }

    fun testLockOverlay() {
        agentController.showTestBlockOverlay(
            title = "Parent Lock Preview",
            reason = "This full-screen overlay appears when a blocked app or daily limit triggers. Enter your 4-digit Parent PIN to unlock."
        )
    }

    private suspend fun pushCurrentPolicy(successMsg: String) {
        val snapshot = policyPrefs.getSnapshot()
        val res = syncRepo.upsertFamilyPolicy(snapshot)
        _syncMessage.value = if (res.isSuccess) successMsg else "$successMsg (cached offline)"
    }
}
