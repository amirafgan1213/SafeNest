package com.example.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.data.local.PolicyPreferences
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.remote.FirebaseSyncRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Inspects incoming notifications from messaging and social apps against the parent-defined
 * high-risk keyword list and logs flagged alerts with app name, sender, snippet, and timestamp.
 */
class NotificationMonitorService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentSignatures = ConcurrentHashMap<String, Long>()

    companion object {
        private const val TAG = "NotificationMonitor"
        private const val DEDUPE_WINDOW_MS = 30_000L
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val appLabel = SafeNestDomainRules.SOCIAL_CHAT_PACKAGES[pkg] ?: return
        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            )?.toString()?.trim().orEmpty()

        val combinedText = "$sender $body".trim()
        if (combinedText.isBlank()) return

        serviceScope.launch {
            try {
                val prefs = PolicyPreferences(applicationContext)
                val policy = prefs.getSnapshot()
                val matchedKeyword = SafeNestDomainRules.findFlaggedKeyword(combinedText, policy.flaggedKeywords)
                    ?: return@launch

                val signature = "$pkg:$sender:$matchedKeyword"
                val now = System.currentTimeMillis()
                val lastSeen = recentSignatures[signature] ?: 0L
                if (now - lastSeen < DEDUPE_WINDOW_MS) return@launch
                recentSignatures[signature] = now

                val snippet = body.take(180).ifBlank { sender.take(120) }
                val senderLabel = sender.ifBlank { "Unknown sender" }
                val title = "Flagged keyword '$matchedKeyword' in $appLabel"
                val detail = "Sender: $senderLabel · \"$snippet\""

                val alertId = "chat_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val db = SafeNestDatabase.getInstance(applicationContext)
                db.safetyAlertDao().upsert(
                    SafetyAlertEntity(
                        id = alertId,
                        category = "KEYWORD_FLAG",
                        severity = "HIGH",
                        title = title,
                        detail = detail,
                        sourceApp = appLabel,
                        acknowledged = false,
                        timestamp = now,
                        synced = false
                    )
                )

                val syncRepo = try { FirebaseSyncRepository(applicationContext) } catch (_: Exception) { null }
                if (syncRepo != null && syncRepo.isSignedIn()) {
                    val res = syncRepo.pushAlert(
                        alertId = alertId,
                        category = "KEYWORD_FLAG",
                        severity = "HIGH",
                        title = title,
                        detail = detail,
                        sourceApp = appLabel,
                        eventEpochMs = now
                    )
                    if (res.isSuccess) db.safetyAlertDao().markSynced(alertId)
                }
                Log.i(TAG, "Logged keyword alert for $appLabel: $matchedKeyword")
            } catch (e: Exception) {
                Log.w(TAG, "Error inspecting notification: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
