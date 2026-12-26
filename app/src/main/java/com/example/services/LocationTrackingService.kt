package com.example.services

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.example.data.local.LocationPointEntity
import com.example.data.local.SafeNestDatabase
import com.example.data.local.SafeZoneEntity
import com.example.data.local.SafetyAlertEntity
import com.example.data.remote.FirebaseSyncRepository
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Foreground location tracking service (`foregroundServiceType="location"`) that records
 * periodic GPS breadcrumbs using FusedLocationProviderClient and manages circular Geofences.
 */
class LocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var geofencingClient: GeofencingClient
    private lateinit var db: SafeNestDatabase
    private var syncRepo: FirebaseSyncRepository? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            handleLocationFix(location)
        }
    }

    companion object {
        private const val TAG = "LocationTrackingService"
        const val ACTION_START = "com.example.services.LOCATION_START"
        const val ACTION_SYNC_GEOFENCES = "com.example.services.LOCATION_SYNC_GEOFENCES"
        const val ACTION_STOP = "com.example.services.LOCATION_STOP"

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        geofencingClient = LocationServices.getGeofencingClient(this)
        db = SafeNestDatabase.getInstance(applicationContext)
        syncRepo = try { FirebaseSyncRepository(applicationContext) } catch (_: Exception) { null }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                return START_NOT_STICKY
            }
            ACTION_SYNC_GEOFENCES -> {
                if (PermissionStatusHelper.hasFineLocation(this)) {
                    startForegroundLocation()
                    registerActiveGeofences()
                }
                return START_STICKY
            }
        }

        if (!PermissionStatusHelper.hasFineLocation(this)) {
            Log.w(TAG, "Fine location not granted; stopping LocationTrackingService")
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundLocation()
        startLocationUpdates()
        registerActiveGeofences()
        isRunning = true
        return START_STICKY
    }

    private fun startForegroundLocation() {
        val notification = NotificationHelper.buildProtectionNotification(
            applicationContext,
            "Family Protection Active · Safe Zone GPS active"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.ID_LOCATION_TRACKING,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NotificationHelper.ID_LOCATION_TRACKING, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 120_000L)
                .setMinUpdateIntervalMillis(60_000L)
                .setMinUpdateDistanceMeters(25f)
                .build()
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) handleLocationFix(loc)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to request location updates: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerActiveGeofences() {
        serviceScope.launch {
            try {
                val activeZones = db.safeZoneDao().getActiveZonesSnapshot()
                val pendingIntent = geofencePendingIntent()
                geofencingClient.removeGeofences(pendingIntent)
                if (activeZones.isEmpty()) return@launch

                val geofences = activeZones.map { zone ->
                    Geofence.Builder()
                        .setRequestId(zone.id)
                        .setCircularRegion(zone.latitude, zone.longitude, zone.radiusMeters.toFloat())
                        .setExpirationDuration(Geofence.NEVER_EXPIRE)
                        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                        .build()
                }
                val request = GeofencingRequest.Builder()
                    .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                    .addGeofences(geofences)
                    .build()

                geofencingClient.addGeofences(request, pendingIntent)
                    .addOnSuccessListener { Log.i(TAG, "Registered ${geofences.size} active Safe Zone geofences") }
                    .addOnFailureListener { e -> Log.w(TAG, "Geofence registration skipped: ${e.message}") }
            } catch (e: Exception) {
                Log.w(TAG, "Error syncing geofences: ${e.message}")
            }
        }
    }

    private fun geofencePendingIntent(): PendingIntent {
        val intent = Intent(this, GeofenceBroadcastReceiver::class.java)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(this, 4201, intent, flags)
    }

    private fun handleLocationFix(location: Location) {
        serviceScope.launch {
            try {
                val now = System.currentTimeMillis()
                val zones = db.safeZoneDao().getActiveZonesSnapshot()
                var matchedZoneName = ""

                for (zone in zones) {
                    val results = FloatArray(1)
                    Location.distanceBetween(
                        location.latitude,
                        location.longitude,
                        zone.latitude,
                        zone.longitude,
                        results
                    )
                    val inside = results[0] <= zone.radiusMeters
                    val newState = if (inside) "INSIDE" else "OUTSIDE"
                    if (inside && matchedZoneName.isBlank()) {
                        matchedZoneName = zone.name
                    }
                    if (zone.lastState != "UNKNOWN" && zone.lastState != newState) {
                        db.safeZoneDao().updateZoneState(zone.id, newState)
                        emitGeofenceTransitionAlert(zone, entered = inside, now = now)
                    } else if (zone.lastState == "UNKNOWN") {
                        db.safeZoneDao().updateZoneState(zone.id, newState)
                    }
                }

                db.locationPointDao().insert(
                    LocationPointEntity(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracyMeters = location.accuracy,
                        zoneName = matchedZoneName,
                        timestamp = now
                    )
                )

                val repo = syncRepo
                if (repo != null && repo.isSignedIn()) {
                    val locId = "loc_${now}"
                    repo.pushLocationPoint(
                        locationId = locId,
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracyMeters = location.accuracy.toDouble(),
                        zoneName = matchedZoneName,
                        recordedEpochMs = now
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error storing location fix: ${e.message}")
            }
        }
    }

    private suspend fun emitGeofenceTransitionAlert(zone: SafeZoneEntity, entered: Boolean, now: Long) {
        val actionWord = if (entered) "Entered" else "Left"
        val title = "$actionWord Safe Zone: ${zone.name}"
        val detail = "Child device ${actionWord.lowercase()} ${zone.name} (${zone.radiusMeters.toInt()}m radius)."
        val alertId = "geo_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        db.safetyAlertDao().upsert(
            SafetyAlertEntity(
                id = alertId,
                category = "GEOFENCE",
                severity = if (entered) "INFO" else "WARNING",
                title = title,
                detail = detail,
                sourceApp = "Safe Zone GPS",
                acknowledged = false,
                timestamp = now,
                synced = false
            )
        )
        val repo = syncRepo
        if (repo != null && repo.isSignedIn()) {
            val res = repo.pushAlert(alertId, "GEOFENCE", if (entered) "INFO" else "WARNING", title, detail, "Safe Zone GPS", now)
            if (res.isSuccess) db.safetyAlertDao().markSynced(alertId)
        }
    }

    private fun stopTracking() {
        isRunning = false
        try {
            fusedClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        try {
            fusedClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        serviceScope.cancel()
    }
}
