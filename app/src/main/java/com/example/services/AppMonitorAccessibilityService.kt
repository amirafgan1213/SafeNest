package com.example.services

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.local.WebBlockLogEntity
import com.example.data.remote.FirebaseSyncRepository
import com.example.ui.overlay.BlockOverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class AppMonitorAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: SafeNestDatabase
    private lateinit var policyPrefs: PolicyPreferences
    private var syncRepo: FirebaseSyncRepository? = null

    private val recentAlertTimestamps = ConcurrentHashMap<String, Long>()
    private var lastVisitedUrl: String = ""

    companion object {
        private const val TAG = "AppMonitorA11y"
        private const val ALERT_THROTTLE_MS = 60_000L

        private val SYSTEM_EXEMPT_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher",
            "com.android.launcher3",
            "com.sec.android.app.launcher",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.emergency",
            "com.android.phone",
            "android"
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        db = SafeNestDatabase.getInstance(applicationContext)
        policyPrefs = PolicyPreferences(applicationContext)
        syncRepo = try {
            FirebaseSyncRepository(applicationContext)
        } catch (_: Exception) {
            null
        }
        Log.i(TAG, "SafeNest Accessibility Service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg in SYSTEM_EXEMPT_PACKAGES) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                evaluateForegroundPackage(pkg)
                if (SafeNestDomainRules.MONITORED_BROWSERS.containsKey(pkg)) {
                    inspectBrowserAddressBar(pkg)
                }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (SafeNestDomainRules.MONITORED_BROWSERS.containsKey(pkg)) {
                    inspectBrowserAddressBar(pkg)
                }
            }
        }
    }

    private fun evaluateForegroundPackage(pkg: String) {
        serviceScope.launch {
            try {
                val policy = policyPrefs.getSnapshot()
                if (policy.devicePaused) {
                    BlockOverlayManager.showOverlay(
                        context = applicationContext,
                        blockKey = "device_paused",
                        title = "Device Paused by Parent",
                        reason = "${policy.childName} is currently paused. Enter the Parent PIN to resume access.",
                        isDevicePaused = true
                    )
                    return@launch
                }

                val appRule = db.childAppDao().getByPackage(pkg) ?: return@launch
                val limitExceeded = appRule.dailyLimitMinutes > 0 &&
                    appRule.todayUsageMs >= appRule.dailyLimitMinutes * 60_000L

                if (appRule.blocked || limitExceeded) {
                    val reason = if (appRule.blocked) {
                        "${appRule.appName} is blocked by parental controls."
                    } else {
                        "${appRule.appName} reached its ${appRule.dailyLimitMinutes} min daily screen time limit."
                    }
                    BlockOverlayManager.showOverlay(
                        context = applicationContext,
                        blockKey = "app_$pkg",
                        title = "${appRule.appName} is Locked",
                        reason = reason,
                        isDevicePaused = false
                    )
                    logThrottledAlert(
                        throttleKey = "app_$pkg",
                        category = "APP_BLOCKED",
                        severity = "WARNING",
                        title = "Blocked app attempt: ${appRule.appName}",
                        detail = reason,
                        sourceApp = appRule.appName
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error evaluating foreground app $pkg: ${e.message}")
            }
        }
    }

    private fun inspectBrowserAddressBar(browserPkg: String) {
        val rootNode = rootInActiveWindow ?: return
        val candidateIds = SafeNestDomainRules.MONITORED_BROWSERS[browserPkg].orEmpty()
        var extractedUrl: String? = null

        for (viewId in candidateIds) {
            val nodes = rootNode.findAccessibilityNodeInfosByViewId(viewId)
            val text = nodes.firstOrNull()?.text?.toString()?.trim()
            if (!text.isNullOrBlank()) {
                extractedUrl = text
                break
            }
        }
        if (extractedUrl == null) {
            extractedUrl = findUrlFallback(rootNode, depth = 0)
        }

        val url = extractedUrl?.trim() ?: return
        if (url.length < 4 || !url.contains(".") || url == lastVisitedUrl) return
        lastVisitedUrl = url

        serviceScope.launch {
            try {
                val policy = policyPrefs.getSnapshot()
                val host = SafeNestDomainRules.normalizeHost(url)
                if (host.isBlank()) return@launch
                val verdict = SafeNestDomainRules.evaluateDomain(url, policy)

                db.webBlockLogDao().insert(
                    WebBlockLogEntity(
                        domain = host,
                        source = "BROWSER",
                        reason = if (verdict.blocked) verdict.reason else "Visited via browser",
                        blocked = verdict.blocked,
                        timestamp = System.currentTimeMillis()
                    )
                )

                if (verdict.blocked) {
                    BlockOverlayManager.showOverlay(
                        context = applicationContext,
                        blockKey = "web_$host",
                        title = "Website Blocked",
                        reason = "$host is restricted (${verdict.reason}).",
                        isDevicePaused = false
                    )
                    logThrottledAlert(
                        throttleKey = "web_$host",
                        category = "WEB_BLOCKED",
                        severity = "HIGH",
                        title = "Restricted website blocked",
                        detail = "Blocked $host in browser — ${verdict.reason}",
                        sourceApp = browserPkg
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Browser URL check error: ${e.message}")
            }
        }
    }

    private fun findUrlFallback(node: AccessibilityNodeInfo?, depth: Int): String? {
        if (node == null || depth > 5) return null
        val cls = node.className?.toString() ?: ""
        if (cls.contains("EditText", ignoreCase = true)) {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrBlank() && (text.contains(".") || text.startsWith("http"))) {
                return text
            }
        }
        for (i in 0 until node.childCount) {
            val found = findUrlFallback(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }

    private suspend fun logThrottledAlert(
        throttleKey: String,
        category: String,
        severity: String,
        title: String,
        detail: String,
        sourceApp: String
    ) {
        val now = System.currentTimeMillis()
        val last = recentAlertTimestamps[throttleKey] ?: 0L
        if (now - last < ALERT_THROTTLE_MS) return
        recentAlertTimestamps[throttleKey] = now

        val alertId = "evt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val entity = SafetyAlertEntity(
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
        db.safetyAlertDao().upsert(entity)
        val repo = syncRepo
        if (repo != null && repo.isSignedIn()) {
            val res = repo.pushAlert(alertId, category, severity, title, detail, sourceApp, now)
            if (res.isSuccess) {
                db.safetyAlertDao().markSynced(alertId)
            }
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "SafeNest Accessibility Service interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
