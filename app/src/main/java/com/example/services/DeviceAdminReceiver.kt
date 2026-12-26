package com.example.services

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.remote.FirebaseSyncRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Device Admin Receiver providing uninstall protection so SafeNest cannot be uninstalled
 * without deactivating Device Admin via Parent PIN.
 */
class DeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        logTamperAlert(
            context.applicationContext,
            title = "Uninstall protection deactivation attempted",
            detail = "Someone opened Device Admin settings to disable SafeNest uninstall protection."
        )
        return "SafeNest uninstall protection is active. Parent PIN authorization is required to deactivate Device Admin."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        logTamperAlert(
            context.applicationContext,
            title = "Uninstall protection was disabled",
            detail = "SafeNest Device Admin was deactivated on the child device."
        )
    }

    private fun logTamperAlert(appContext: Context, title: String, detail: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                val alertId = "tamper_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val db = SafeNestDatabase.getInstance(appContext)
                db.safetyAlertDao().upsert(
                    SafetyAlertEntity(
                        id = alertId,
                        category = "NETWORK_TAMPER",
                        severity = "HIGH",
                        title = title,
                        detail = detail,
                        sourceApp = "Device Admin",
                        acknowledged = false,
                        timestamp = now,
                        synced = false
                    )
                )
                val syncRepo = try { FirebaseSyncRepository(appContext) } catch (_: Exception) { null }
                if (syncRepo != null && syncRepo.isSignedIn()) {
                    val res = syncRepo.pushAlert(alertId, "NETWORK_TAMPER", "HIGH", title, detail, "Device Admin", now)
                    if (res.isSuccess) db.safetyAlertDao().markSynced(alertId)
                }
            } catch (_: Exception) {
            }
        }
    }
}
