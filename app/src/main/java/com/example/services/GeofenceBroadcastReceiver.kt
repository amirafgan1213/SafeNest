package com.example.services

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafetyAlertEntity
import com.example.data.remote.FirebaseSyncRepository
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class GeofenceBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w("GeofenceReceiver", "Geofencing error code: ${event.errorCode}")
            return
        }
        val transition = event.geofenceTransition
        if (transition != Geofence.GEOFENCE_TRANSITION_ENTER &&
            transition != Geofence.GEOFENCE_TRANSITION_EXIT
        ) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val triggering = event.triggeringGeofences.orEmpty()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SafeNestDatabase.getInstance(appContext)
                val syncRepo = try { FirebaseSyncRepository(appContext) } catch (_: Exception) { null }
                val activeZones = db.safeZoneDao().getActiveZonesSnapshot().associateBy { it.id }
                val entered = transition == Geofence.GEOFENCE_TRANSITION_ENTER
                val now = System.currentTimeMillis()

                for (gf in triggering) {
                    val zone = activeZones[gf.requestId] ?: continue
                    val newState = if (entered) "INSIDE" else "OUTSIDE"
                    db.safeZoneDao().updateZoneState(zone.id, newState)

                    val action = if (entered) "Entered" else "Left"
                    val title = "$action Safe Zone: ${zone.name}"
                    val detail = "Geofence transition detected for ${zone.name}."
                    val severity = if (entered) "INFO" else "WARNING"
                    val alertId = "geo_${UUID.randomUUID().toString().replace("-", "").take(16)}"

                    db.safetyAlertDao().upsert(
                        SafetyAlertEntity(
                            id = alertId,
                            category = "GEOFENCE",
                            severity = severity,
                            title = title,
                            detail = detail,
                            sourceApp = "Safe Zone GPS",
                            acknowledged = false,
                            timestamp = now,
                            synced = false
                        )
                    )
                    if (syncRepo != null && syncRepo.isSignedIn()) {
                        val res = syncRepo.pushAlert(alertId, "GEOFENCE", severity, title, detail, "Safe Zone GPS", now)
                        if (res.isSuccess) db.safetyAlertDao().markSynced(alertId)
                    }
                }
            } catch (e: Exception) {
                Log.w("GeofenceReceiver", "Failed handling geofence event: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
