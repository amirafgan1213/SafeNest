package com.example.services

import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.AppIconCache
import com.example.data.local.AppLifecycleEventEntity
import com.example.data.local.ChildAppEntity
import com.example.data.local.DeviceDailyMetricEntity
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.remote.FirebaseSyncRepository
import com.example.ui.overlay.BlockOverlayManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Persistent Child Device Agent foreground service ("Family Protection Active"):
 * - Dynamically listens for package installs/uninstalls (saving final UsageStats on uninstall)
 * - Tracks device unlocks (ACTION_USER_PRESENT)
 * - Monitors battery drops below 15% and background survival status
 * - Monitors ConnectivityManager / Airplane Mode tamper events while enforcing cached Room rules offline
 * - Syncs parent remote rules ("Pause Device Now" / "Block App") in real time via Firestore
 */
class ChildProtectionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: SafeNestDatabase
    private lateinit var policyPrefs: PolicyPreferences
    private var syncRepo: FirebaseSyncRepository? = null
    private var remoteSyncJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var lowBatteryAlertSentForCycle = false
    private var lastOfflineAlertMs = 0L

    companion object {
        private const val TAG = "ChildProtectionService"
        const val ACTION_START = "com.example.services.CHILD_AGENT_START"
        const val ACTION_STOP = "com.example.services.CHILD_AGENT_STOP"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, ChildProtectionService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start ChildProtectionService: ${e.message}")
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (pkg == packageName) return
            val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            if (replacing) return

            when (intent.action) {
                Intent.ACTION_PACKAGE_ADDED -> handlePackageInstalled(pkg)
                Intent.ACTION_PACKAGE_REMOVED -> handlePackageUninstalled(pkg)
            }
        }
    }

    private val systemEventsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> recordDeviceUnlock()
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level >= 0 && scale > 0) {
                        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                        handleBatteryUpdate(pct)
                    }
                }
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                    val airplaneOn = Settings.Global.getInt(
                        contentResolver,
                        Settings.Global.AIRPLANE_MODE_ON,
                        0
                    ) != 0
                    handleNetworkStatusChange(if (airplaneOn) "AIRPLANE" else currentNetworkState())
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = SafeNestDatabase.getInstance(applicationContext)
        policyPrefs = PolicyPreferences(applicationContext)
        syncRepo = try { FirebaseSyncRepository(applicationContext) } catch (_: Exception) { null }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopAgent()
            return START_NOT_STICKY
        }

        startForegroundSafe()
        if (!isRunning) {
            registerDynamicReceivers()
            registerNetworkCallback()
            startRealtimeFirestoreSync()
            isRunning = true
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val notification = NotificationHelper.buildProtectionNotification(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NotificationHelper.ID_CHILD_PROTECTION,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NotificationHelper.ID_CHILD_PROTECTION, notification)
        }
    }

    private fun registerDynamicReceivers() {
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        val sysFilter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, pkgFilter, Context.RECEIVER_EXPORTED)
            registerReceiver(systemEventsReceiver, sysFilter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(packageReceiver, pkgFilter)
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(systemEventsReceiver, sysFilter)
        }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkStatusChange("ONLINE")
            }

            override fun onLost(network: Network) {
                handleNetworkStatusChange(currentNetworkState())
            }
        }
        networkCallback = cb
        try {
            cm.registerDefaultNetworkCallback(cb)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register default network callback: ${e.message}")
        }
    }

    private fun currentNetworkState(): String {
        val airplaneOn = try {
            Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        } catch (_: Exception) {
            false
        }
        if (airplaneOn) return "AIRPLANE"
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "OFFLINE"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "OFFLINE"
        val hasTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return if (hasTransport) "ONLINE" else "OFFLINE"
    }

    private fun startRealtimeFirestoreSync() {
        remoteSyncJob?.cancel()
        val repo = syncRepo ?: return
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) return

        remoteSyncJob = serviceScope.launch {
            launch {
                repo.observeFamilyPolicy(uid)
                    .catch { e -> Log.w(TAG, "Policy listener paused: ${e.message}") }
                    .collect { policy ->
                        if (policy == null) return@collect
                        policyPrefs.applyRemotePolicy(
                            deviceRole = null,
                            childName = policy.childName,
                            devicePaused = policy.devicePaused,
                            pinHash = policy.pinHash,
                            biometricEnabled = policy.biometricEnabled,
                            dnsFilterEnabled = policy.dnsFilterEnabled,
                            blockAdultDomains = policy.blockAdultDomains,
                            blockGamblingDomains = policy.blockGamblingDomains,
                            customBlockedDomains = policy.customBlockedDomains,
                            flaggedKeywords = policy.flaggedKeywords,
                            batteryLevel = policy.batteryLevel.toInt(),
                            batteryOptimizationIgnored = policy.batteryOptimizationIgnored,
                            networkStatus = policy.networkStatus
                        )
                        if (policy.devicePaused) {
                            BlockOverlayManager.showOverlay(
                                context = applicationContext,
                                blockKey = "device_paused",
                                title = "Device Paused by Parent",
                                reason = "${policy.childName} was paused remotely from the Parent Dashboard.",
                                isDevicePaused = true
                            )
                        } else {
                            BlockOverlayManager.dismissOverlay(applicationContext)
                        }
                    }
            }

            launch {
                repo.observeAppRules(uid)
                    .catch { e -> Log.w(TAG, "App rules listener paused: ${e.message}") }
                    .collect { rules ->
                        for (rule in rules) {
                            val local = db.childAppDao().getByPackage(rule.packageName)
                            if (local != null) {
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
        }
    }

    private fun handlePackageInstalled(pkg: String) {
        serviceScope.launch {
            try {
                val pm = packageManager
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(appInfo).toString().ifBlank { pkg }
                val iconPath = AppIconCache.cacheIcon(applicationContext, pkg, pm.getApplicationIcon(appInfo))
                val now = System.currentTimeMillis()
                val existing = db.childAppDao().getByPackage(pkg)

                db.childAppDao().upsert(
                    ChildAppEntity(
                        packageName = pkg,
                        appName = label,
                        iconPath = iconPath ?: existing?.iconPath,
                        status = ChildAppEntity.STATUS_INSTALLED,
                        blocked = existing?.blocked ?: false,
                        dailyLimitMinutes = existing?.dailyLimitMinutes ?: 0,
                        totalUsageMs = existing?.totalUsageMs ?: 0L,
                        todayUsageMs = existing?.todayUsageMs ?: 0L,
                        installedAt = now,
                        uninstalledAt = null,
                        lastUpdatedAt = now
                    )
                )

                db.appLifecycleDao().insert(
                    AppLifecycleEventEntity(
                        packageName = pkg,
                        appName = label,
                        eventType = "INSTALLED",
                        finalUsageMs = 0L,
                        timestamp = now
                    )
                )

                emitAndSyncAlert(
                    category = "APP_INSTALL",
                    severity = "INFO",
                    title = "New app installed: $label",
                    detail = "$label ($pkg) was installed on the child device.",
                    sourceApp = label
                )
            } catch (e: Exception) {
                Log.w(TAG, "Error handling install for $pkg: ${e.message}")
            }
        }
    }

    private fun handlePackageUninstalled(pkg: String) {
        serviceScope.launch {
            try {
                val now = System.currentTimeMillis()
                val existing = db.childAppDao().getByPackage(pkg)
                val appName = existing?.appName ?: pkg
                // Immediately run a final UsageStatsManager query so remaining minutes are preserved
                val finalTodayUsageMs = queryTodayUsageForPackage(pkg).coerceAtLeast(existing?.todayUsageMs ?: 0L)
                val deltaMs = (finalTodayUsageMs - (existing?.todayUsageMs ?: 0L)).coerceAtLeast(0L)

                if (existing != null) {
                    db.childAppDao().markUninstalled(
                        packageName = pkg,
                        status = ChildAppEntity.STATUS_UNINSTALLED,
                        uninstalledAt = now,
                        todayUsageMs = finalTodayUsageMs,
                        deltaMs = deltaMs,
                        updatedAt = now
                    )
                } else {
                    db.childAppDao().upsert(
                        ChildAppEntity(
                            packageName = pkg,
                            appName = appName,
                            status = ChildAppEntity.STATUS_UNINSTALLED,
                            totalUsageMs = finalTodayUsageMs,
                            todayUsageMs = finalTodayUsageMs,
                            uninstalledAt = now,
                            lastUpdatedAt = now
                        )
                    )
                }

                db.appLifecycleDao().insert(
                    AppLifecycleEventEntity(
                        packageName = pkg,
                        appName = appName,
                        eventType = "UNINSTALLED",
                        finalUsageMs = finalTodayUsageMs,
                        timestamp = now
                    )
                )

                val mins = (finalTodayUsageMs / 60_000L).toInt()
                emitAndSyncAlert(
                    category = "APP_UNINSTALL",
                    severity = "WARNING",
                    title = "App uninstalled: $appName",
                    detail = "$appName was removed. Preserved $mins min of today's usage in Activity Reports.",
                    sourceApp = appName
                )

                val repo = syncRepo
                if (repo != null && repo.isSignedIn()) {
                    repo.syncChildAppUsage(
                        packageName = pkg,
                        appName = appName,
                        status = "UNINSTALLED",
                        todayUsageMinutes = mins.toLong(),
                        todayDataBytes = (existing?.wifiBytesToday ?: 0L) + (existing?.mobileBytesToday ?: 0L)
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error handling uninstall for $pkg: ${e.message}")
            }
        }
    }

    private fun queryTodayUsageForPackage(pkg: String): Long {
        if (!PermissionStatusHelper.hasUsageAccess(applicationContext)) return 0L
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0L
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cal.timeInMillis, System.currentTimeMillis())
            stats.filter { it.packageName == pkg }.sumOf { it.totalTimeInForeground }
        } catch (_: Exception) {
            0L
        }
    }

    private fun recordDeviceUnlock() {
        serviceScope.launch {
            try {
                val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val current = db.deviceDailyMetricDao().getMetricForDate(dateKey)
                    ?: DeviceDailyMetricEntity(dateKey = dateKey)
                db.deviceDailyMetricDao().upsert(
                    current.copy(
                        unlockCount = current.unlockCount + 1,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun handleBatteryUpdate(percent: Int) {
        serviceScope.launch {
            try {
                val batteryOptIgnored = PermissionStatusHelper.isIgnoringBatteryOptimizations(applicationContext)
                val net = currentNetworkState()
                policyPrefs.updateDeviceHealth(percent, batteryOptIgnored, net)

                val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val metric = db.deviceDailyMetricDao().getMetricForDate(dateKey)
                    ?: DeviceDailyMetricEntity(dateKey = dateKey)
                if (percent < metric.batteryMinPercent) {
                    db.deviceDailyMetricDao().upsert(metric.copy(batteryMinPercent = percent, updatedAt = System.currentTimeMillis()))
                }

                if (percent < 15 && !lowBatteryAlertSentForCycle) {
                    lowBatteryAlertSentForCycle = true
                    emitAndSyncAlert(
                        category = "LOW_BATTERY",
                        severity = "WARNING",
                        title = "Low battery: $percent%",
                        detail = "Child device battery dropped below 15%. Protection remains active while powered.",
                        sourceApp = "Device Health"
                    )
                } else if (percent >= 25) {
                    lowBatteryAlertSentForCycle = false
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleNetworkStatusChange(status: String) {
        serviceScope.launch {
            try {
                val snapshot = policyPrefs.getSnapshot()
                val batteryOptIgnored = PermissionStatusHelper.isIgnoringBatteryOptimizations(applicationContext)
                policyPrefs.updateDeviceHealth(snapshot.batteryLevel, batteryOptIgnored, status)

                val now = System.currentTimeMillis()
                if ((status == "OFFLINE" || status == "AIRPLANE") && now - lastOfflineAlertMs > 120_000L) {
                    lastOfflineAlertMs = now
                    val title = if (status == "AIRPLANE") "Airplane Mode enabled" else "Device went offline"
                    val detail = if (status == "AIRPLANE") {
                        "Airplane Mode was turned on. Cached Room DB parental rules remain enforced offline."
                    } else {
                        "Wi-Fi and mobile data were disconnected. Local rules continue enforcing offline."
                    }
                    emitAndSyncAlert(
                        category = "NETWORK_TAMPER",
                        severity = "HIGH",
                        title = title,
                        detail = detail,
                        sourceApp = "Connectivity Guard"
                    )
                } else if (status == "ONLINE") {
                    syncRepo?.takeIf { it.isSignedIn() }?.updateDeviceHealthHeartbeat(
                        batteryLevel = snapshot.batteryLevel,
                        batteryOptimizationIgnored = batteryOptIgnored,
                        networkStatus = "ONLINE"
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun emitAndSyncAlert(
        category: String,
        severity: String,
        title: String,
        detail: String,
        sourceApp: String
    ) {
        val now = System.currentTimeMillis()
        val alertId = "evt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        db.safetyAlertDao().upsert(
            SafetyAlertEntity(
                id = alertId,
                category = category,
                severity = severity,
                title = title,
                detail = detail,
                sourceApp = sourceApp,
                acknowledged = false,
                timestamp = now,
                synced = false
            )
        )
        val repo = syncRepo
        if (repo != null && repo.isSignedIn()) {
            val res = repo.pushAlert(alertId, category, severity, title, detail, sourceApp, now)
            if (res.isSuccess) db.safetyAlertDao().markSynced(alertId)
        }
    }

    private fun stopAgent() {
        isRunning = false
        cleanupReceivers()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupReceivers() {
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(systemEventsReceiver) } catch (_: Exception) {}
        val cb = networkCallback
        if (cb != null) {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
            networkCallback = null
        }
        remoteSyncJob?.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        cleanupReceivers()
        serviceScope.cancel()
    }
}
