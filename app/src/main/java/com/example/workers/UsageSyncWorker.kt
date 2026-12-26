package com.example.workers

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppIconCache
import com.example.data.local.AppLifecycleEventEntity
import com.example.data.local.AppUsageDailyEntity
import com.example.data.local.ChildAppEntity
import com.example.data.local.DeviceDailyMetricEntity
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.remote.FirebaseSyncRepository
import com.example.services.PermissionStatusHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager worker (every 15 minutes) that:
 * 1. Queries UsageStatsManager for per-app screen time & daily unlock/pickup counts
 * 2. Queries NetworkStatsManager for per-app Wi-Fi & cellular data consumption
 * 3. Runs a PackageManager diff against Room `child_apps` to preserve uninstalled apps & icons
 * 4. Reports battery level & `isIgnoringBatteryOptimizations()` survival status
 * 5. Syncs usage metrics and any queued offline alerts to Firestore when signed in
 */
class UsageSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val TAG = "UsageSyncWorker"
        private const val PERIODIC_WORK_NAME = "safenest_usage_sync_15m"
        private const val ONE_TIME_WORK_NAME = "safenest_usage_sync_now"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<UsageSyncWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<UsageSyncWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    override suspend fun doWork(): Result {
        return try {
            val ctx = applicationContext
            val db = SafeNestDatabase.getInstance(ctx)
            val policyPrefs = PolicyPreferences(ctx)
            val syncRepo = try { FirebaseSyncRepository(ctx) } catch (_: Exception) { null }

            val now = System.currentTimeMillis()
            val startOfDay = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

            val hasUsage = PermissionStatusHelper.hasUsageAccess(ctx)
            val usageMap = if (hasUsage) queryTodayUsageMap(ctx, startOfDay, now) else emptyMap()
            val eventPickups = if (hasUsage) queryTodayUnlockCount(ctx, startOfDay, now) else 0
            val networkByUid = if (hasUsage) queryTodayNetworkBytesByUid(ctx, startOfDay, now) else emptyMap()

            // Inventory launchable installed apps via PackageManager
            val pm = ctx.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolvedApps = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            val installedMap = linkedMapOf<String, Pair<String, Int>>()
            for (info in resolvedApps) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == ctx.packageName) continue
                val appLabel = info.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
                val uid = info.activityInfo?.applicationInfo?.uid ?: -1
                installedMap[pkg] = appLabel to uid
            }

            val existingApps = db.childAppDao().getAllAppsSnapshot().associateBy { it.packageName }
            val updatedEntities = mutableListOf<ChildAppEntity>()
            val dailyUsageRows = mutableListOf<AppUsageDailyEntity>()
            var totalScreenTimeMs = 0L

            for ((pkg, pair) in installedMap) {
                val (appName, uid) = pair
                val existing = existingApps[pkg]
                val iconPath = existing?.iconPath ?: try {
                    AppIconCache.cacheIcon(ctx, pkg, pm.getApplicationIcon(pkg))
                } catch (_: Exception) {
                    null
                }
                val todayMs = usageMap[pkg] ?: existing?.todayUsageMs ?: 0L
                val deltaMs = (todayMs - (existing?.todayUsageMs ?: 0L)).coerceAtLeast(0L)
                val netStats = networkByUid[uid] ?: (0L to 0L)
                val wifiBytes = netStats.first.coerceAtLeast(existing?.wifiBytesToday ?: 0L)
                val mobileBytes = netStats.second.coerceAtLeast(existing?.mobileBytesToday ?: 0L)
                totalScreenTimeMs += todayMs

                val entity = ChildAppEntity(
                    packageName = pkg,
                    appName = appName,
                    iconPath = iconPath,
                    status = ChildAppEntity.STATUS_INSTALLED,
                    blocked = existing?.blocked ?: false,
                    dailyLimitMinutes = existing?.dailyLimitMinutes ?: 0,
                    totalUsageMs = (existing?.totalUsageMs ?: 0L) + deltaMs,
                    todayUsageMs = todayMs,
                    wifiBytesToday = wifiBytes,
                    mobileBytesToday = mobileBytes,
                    installedAt = existing?.installedAt ?: now,
                    uninstalledAt = null,
                    lastUpdatedAt = now
                )
                updatedEntities.add(entity)
                if (todayMs > 0L || wifiBytes > 0L || mobileBytes > 0L) {
                    dailyUsageRows.add(
                        AppUsageDailyEntity(
                            dateKey = dateKey,
                            packageName = pkg,
                            appName = appName,
                            foregroundMs = todayMs,
                            wifiBytes = wifiBytes,
                            mobileBytes = mobileBytes,
                            updatedAt = now
                        )
                    )
                }
            }

            // Fallback PackageManager diff: detect apps uninstalled while app was killed
            for ((pkg, existing) in existingApps) {
                if (existing.status == ChildAppEntity.STATUS_INSTALLED && !installedMap.containsKey(pkg)) {
                    val finalTodayMs = (usageMap[pkg] ?: existing.todayUsageMs).coerceAtLeast(existing.todayUsageMs)
                    val deltaMs = (finalTodayMs - existing.todayUsageMs).coerceAtLeast(0L)
                    db.childAppDao().markUninstalled(
                        packageName = pkg,
                        status = ChildAppEntity.STATUS_UNINSTALLED,
                        uninstalledAt = now,
                        todayUsageMs = finalTodayMs,
                        deltaMs = deltaMs,
                        updatedAt = now
                    )
                    db.appLifecycleDao().insert(
                        AppLifecycleEventEntity(
                            packageName = pkg,
                            appName = existing.appName,
                            eventType = "UNINSTALLED",
                            finalUsageMs = finalTodayMs,
                            timestamp = now
                        )
                    )
                    val alertId = "uninst_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    db.safetyAlertDao().upsert(
                        SafetyAlertEntity(
                            id = alertId,
                            category = "APP_UNINSTALL",
                            severity = "WARNING",
                            title = "App uninstalled: ${existing.appName}",
                            detail = "Detected via periodic inventory diff. Usage data preserved.",
                            sourceApp = existing.appName,
                            acknowledged = false,
                            timestamp = now,
                            synced = false
                        )
                    )
                }
            }

            if (updatedEntities.isNotEmpty()) db.childAppDao().upsertAll(updatedEntities)
            if (dailyUsageRows.isNotEmpty()) db.appUsageDailyDao().upsertAll(dailyUsageRows)

            // Record daily screen time & pickup/unlock count
            val existingMetric = db.deviceDailyMetricDao().getMetricForDate(dateKey)
                ?: DeviceDailyMetricEntity(dateKey = dateKey)
            val batteryPct = readCurrentBatteryPercent(ctx)
            db.deviceDailyMetricDao().upsert(
                existingMetric.copy(
                    totalScreenTimeMs = totalScreenTimeMs.coerceAtLeast(existingMetric.totalScreenTimeMs),
                    unlockCount = maxOf(existingMetric.unlockCount, eventPickups),
                    batteryMinPercent = minOf(existingMetric.batteryMinPercent, batteryPct),
                    updatedAt = now
                )
            )

            // Check background survival status (`isIgnoringBatteryOptimizations`)
            val batteryOptIgnored = PermissionStatusHelper.isIgnoringBatteryOptimizations(ctx)
            val currentPolicy = policyPrefs.getSnapshot()
            policyPrefs.updateDeviceHealth(batteryPct, batteryOptIgnored, currentPolicy.networkStatus)

            // Sync top apps, health heartbeat, and unsynced alerts to Firestore when signed in
            if (syncRepo != null && syncRepo.isSignedIn()) {
                syncRepo.updateDeviceHealthHeartbeat(
                    batteryLevel = batteryPct,
                    batteryOptimizationIgnored = batteryOptIgnored,
                    networkStatus = currentPolicy.networkStatus
                )
                val topApps = db.childAppDao().getAllAppsSnapshot()
                    .sortedByDescending { it.todayUsageMs }
                    .take(25)
                for (app in topApps) {
                    syncRepo.syncChildAppUsage(
                        packageName = app.packageName,
                        appName = app.appName,
                        status = if (app.status == ChildAppEntity.STATUS_UNINSTALLED) "UNINSTALLED" else "INSTALLED",
                        todayUsageMinutes = app.todayUsageMs / 60_000L,
                        todayDataBytes = app.wifiBytesToday + app.mobileBytesToday
                    )
                }
                val unsynced = db.safetyAlertDao().getUnsyncedAlerts()
                for (alert in unsynced) {
                    val res = syncRepo.pushAlert(
                        alertId = alert.id,
                        category = alert.category,
                        severity = alert.severity,
                        title = alert.title,
                        detail = alert.detail,
                        sourceApp = alert.sourceApp,
                        eventEpochMs = alert.timestamp
                    )
                    if (res.isSuccess) db.safetyAlertDao().markSynced(alert.id)
                }
            }

            Log.i(TAG, "UsageSyncWorker synced ${updatedEntities.size} apps; battery=$batteryPct%; unrestricted=$batteryOptIgnored")
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "UsageSyncWorker failed: ${e.message}", e)
            Result.retry()
        }
    }

    private fun queryTodayUsageMap(ctx: Context, startMs: Long, endMs: Long): Map<String, Long> {
        return try {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)
            val map = mutableMapOf<String, Long>()
            for (s in stats) {
                if (s.totalTimeInForeground > 0L) {
                    map[s.packageName] = (map[s.packageName] ?: 0L) + s.totalTimeInForeground
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun queryTodayUnlockCount(ctx: Context, startMs: Long, endMs: Long): Int {
        return try {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0
            val events = usm.queryEvents(startMs, endMs) ?: return 0
            val event = UsageEvents.Event()
            var count = 0
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.KEYGUARD_HIDDEN ||
                    event.eventType == UsageEvents.Event.SCREEN_INTERACTIVE
                ) {
                    count++
                }
            }
            count
        } catch (_: Exception) {
            0
        }
    }

    @Suppress("DEPRECATION")
    private fun queryTodayNetworkBytesByUid(ctx: Context, startMs: Long, endMs: Long): Map<Int, Pair<Long, Long>> {
        val result = mutableMapOf<Int, Pair<Long, Long>>()
        try {
            val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return emptyMap()
            val bucket = NetworkStats.Bucket()

            // Wi-Fi per UID
            try {
                val wifiStats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, "", startMs, endMs)
                while (wifiStats.hasNextBucket()) {
                    wifiStats.getNextBucket(bucket)
                    val uid = bucket.uid
                    val bytes = bucket.rxBytes + bucket.txBytes
                    val prev = result[uid] ?: (0L to 0L)
                    result[uid] = (prev.first + bytes) to prev.second
                }
                wifiStats.close()
            } catch (_: Exception) {
            }

            // Cellular per UID
            try {
                val mobileStats = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, null, startMs, endMs)
                while (mobileStats.hasNextBucket()) {
                    mobileStats.getNextBucket(bucket)
                    val uid = bucket.uid
                    val bytes = bucket.rxBytes + bucket.txBytes
                    val prev = result[uid] ?: (0L to 0L)
                    result[uid] = prev.first to (prev.second + bytes)
                }
                mobileStats.close()
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun readCurrentBatteryPercent(ctx: Context): Int {
        val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 100
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
    }
}
