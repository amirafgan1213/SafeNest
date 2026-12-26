package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.local.LocalPolicyState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirebaseSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val POLICY_DOC_ID = "control_policy"

        fun sanitizeDocId(raw: String): String {
            val cleaned = raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(120)
            return cleaned.ifBlank { "item_${System.currentTimeMillis()}" }
        }
    }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        return uid
    }

    fun isSignedIn(): Boolean = !auth.currentUser?.uid.isNullOrBlank()

    // 1. Observe Family Policy in real time
    fun observeFamilyPolicy(userId: String): Flow<FamilyPolicy?> = flow {
        val path = "users/$userId/config/$POLICY_DOC_ID"
        emitAll(
            db.collection("users").document(userId)
                .collection("config").document(POLICY_DOC_ID)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(FamilyPolicy::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertFamilyPolicy(state: LocalPolicyState): Result<Unit> {
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/config/$POLICY_DOC_ID"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("config").document(POLICY_DOC_ID)
            val existing = docRef.get().await()
            val safeChildName = state.childName.trim().ifBlank { "Child Device" }.take(60)
            val safeRole = if (state.deviceRole == "CHILD") "CHILD" else "PARENT"
            val safeNet = when (state.networkStatus) {
                "OFFLINE", "AIRPLANE" -> state.networkStatus
                else -> "ONLINE"
            }
            val safeDomains = state.customBlockedDomains.map { it.trim().take(160) }.filter { it.isNotBlank() }.take(100)
            val safeKeywords = state.flaggedKeywords.map { it.trim().take(160) }.filter { it.isNotBlank() }.take(100)

            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "deviceRole" to safeRole,
                    "childName" to safeChildName,
                    "devicePaused" to state.devicePaused,
                    "pinHash" to state.pinHash.take(128),
                    "biometricEnabled" to state.biometricEnabled,
                    "dnsFilterEnabled" to state.dnsFilterEnabled,
                    "blockAdultDomains" to state.blockAdultDomains,
                    "blockGamblingDomains" to state.blockGamblingDomains,
                    "customBlockedDomains" to safeDomains,
                    "flaggedKeywords" to safeKeywords,
                    "batteryLevel" to state.batteryLevel.coerceIn(0, 100).toLong(),
                    "batteryOptimizationIgnored" to state.batteryOptimizationIgnored,
                    "networkStatus" to safeNet,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val updatePayload = mapOf(
                    "deviceRole" to safeRole,
                    "childName" to safeChildName,
                    "devicePaused" to state.devicePaused,
                    "pinHash" to state.pinHash.take(128),
                    "biometricEnabled" to state.biometricEnabled,
                    "dnsFilterEnabled" to state.dnsFilterEnabled,
                    "blockAdultDomains" to state.blockAdultDomains,
                    "blockGamblingDomains" to state.blockGamblingDomains,
                    "customBlockedDomains" to safeDomains,
                    "flaggedKeywords" to safeKeywords,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDeviceHealthHeartbeat(
        batteryLevel: Int,
        batteryOptimizationIgnored: Boolean,
        networkStatus: String
    ): Result<Unit> {
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/config/$POLICY_DOC_ID"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("config").document(POLICY_DOC_ID)
            val existing = docRef.get().await()
            val safeNet = when (networkStatus) {
                "OFFLINE", "AIRPLANE" -> networkStatus
                else -> "ONLINE"
            }
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "batteryLevel" to batteryLevel.coerceIn(0, 100).toLong(),
                        "batteryOptimizationIgnored" to batteryOptimizationIgnored,
                        "networkStatus" to safeNet,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // 2. Observe and Sync Per-App Rules
    fun observeAppRules(userId: String): Flow<List<RemoteAppRule>> = flow {
        val path = "users/$userId/app_rules"
        emitAll(
            db.collection("users").document(userId)
                .collection("app_rules")
                .snapshots()
                .map { snap -> snap.toObjects(RemoteAppRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertAppRuleParentControl(
        packageName: String,
        appName: String,
        blocked: Boolean,
        dailyLimitMinutes: Int,
        status: String = "INSTALLED",
        todayUsageMinutes: Long = 0L,
        todayDataBytes: Long = 0L
    ): Result<Unit> {
        val ruleId = sanitizeDocId(packageName)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/app_rules/$ruleId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("app_rules").document(ruleId)
            val existing = docRef.get().await()
            val safeStatus = if (status.uppercase() == "UNINSTALLED") "UNINSTALLED" else "INSTALLED"
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "packageName" to packageName.take(160),
                        "appName" to appName.ifBlank { packageName }.take(100),
                        "blocked" to blocked,
                        "dailyLimitMinutes" to dailyLimitMinutes.coerceIn(0, 1440).toLong(),
                        "status" to safeStatus,
                        "todayUsageMinutes" to todayUsageMinutes.coerceIn(0L, 1440L),
                        "todayDataBytes" to todayDataBytes.coerceIn(0L, 100_000_000_000L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "blocked" to blocked,
                        "dailyLimitMinutes" to dailyLimitMinutes.coerceIn(0, 1440).toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncChildAppUsage(
        packageName: String,
        appName: String,
        status: String,
        todayUsageMinutes: Long,
        todayDataBytes: Long
    ): Result<Unit> {
        val ruleId = sanitizeDocId(packageName)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/app_rules/$ruleId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("app_rules").document(ruleId)
            val existing = docRef.get().await()
            val safeStatus = if (status.uppercase() == "UNINSTALLED") "UNINSTALLED" else "INSTALLED"
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "packageName" to packageName.take(160),
                        "appName" to appName.ifBlank { packageName }.take(100),
                        "blocked" to false,
                        "dailyLimitMinutes" to 0L,
                        "status" to safeStatus,
                        "todayUsageMinutes" to todayUsageMinutes.coerceIn(0L, 1440L),
                        "todayDataBytes" to todayDataBytes.coerceIn(0L, 100_000_000_000L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "appName" to appName.ifBlank { packageName }.take(100),
                        "status" to safeStatus,
                        "todayUsageMinutes" to todayUsageMinutes.coerceIn(0L, 1440L),
                        "todayDataBytes" to todayDataBytes.coerceIn(0L, 100_000_000_000L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // 3. Safe Zones (Geofences)
    fun observeSafeZones(userId: String): Flow<List<RemoteSafeZone>> = flow {
        val path = "users/$userId/safe_zones"
        emitAll(
            db.collection("users").document(userId)
                .collection("safe_zones")
                .snapshots()
                .map { snap -> snap.toObjects(RemoteSafeZone::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertSafeZone(
        zoneId: String,
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        active: Boolean
    ): Result<Unit> {
        val safeId = sanitizeDocId(zoneId)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/safe_zones/$safeId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("safe_zones").document(safeId)
            val existing = docRef.get().await()
            val clampedLat = latitude.coerceIn(-90.0, 90.0)
            val clampedLon = longitude.coerceIn(-180.0, 180.0)
            val clampedRadius = radiusMeters.coerceIn(50.0, 5000.0)
            val safeName = name.trim().ifBlank { "Safe Zone" }.take(80)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to safeName,
                        "latitude" to clampedLat,
                        "longitude" to clampedLon,
                        "radiusMeters" to clampedRadius,
                        "active" to active,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to safeName,
                        "latitude" to clampedLat,
                        "longitude" to clampedLon,
                        "radiusMeters" to clampedRadius,
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSafeZone(zoneId: String): Result<Unit> {
        val safeId = sanitizeDocId(zoneId)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/safe_zones/$safeId"
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid)
                .collection("safe_zones").document(safeId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // 4. Alerts Feed
    fun observeAlerts(userId: String): Flow<List<RemoteAlert>> = flow {
        val path = "users/$userId/alerts"
        emitAll(
            db.collection("users").document(userId)
                .collection("alerts")
                .orderBy("eventEpochMs", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snap -> snap.toObjects(RemoteAlert::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun pushAlert(
        alertId: String,
        category: String,
        severity: String,
        title: String,
        detail: String,
        sourceApp: String,
        eventEpochMs: Long
    ): Result<Unit> {
        val safeId = sanitizeDocId(alertId)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/alerts/$safeId"
        return try {
            val uid = requireUserId()
            val validCategory = when (category) {
                "APP_BLOCKED", "WEB_BLOCKED", "KEYWORD_FLAG", "GEOFENCE",
                "LOW_BATTERY", "NETWORK_TAMPER", "APP_INSTALL", "APP_UNINSTALL" -> category
                else -> "APP_BLOCKED"
            }
            val validSeverity = when (severity) {
                "INFO", "WARNING", "HIGH" -> severity
                else -> "WARNING"
            }
            db.collection("users").document(uid)
                .collection("alerts").document(safeId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "category" to validCategory,
                        "severity" to validSeverity,
                        "title" to title.trim().ifBlank { "Safety Alert" }.take(120),
                        "detail" to detail.trim().take(500),
                        "sourceApp" to sourceApp.trim().take(120),
                        "acknowledged" to false,
                        "eventEpochMs" to eventEpochMs.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun acknowledgeAlert(alertId: String): Result<Unit> {
        val safeId = sanitizeDocId(alertId)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/alerts/$safeId"
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid)
                .collection("alerts").document(safeId)
                .update(
                    mapOf(
                        "acknowledged" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // 5. GPS Location Breadcrumbs
    fun observeLocations(userId: String): Flow<List<RemoteLocationPoint>> = flow {
        val path = "users/$userId/locations"
        emitAll(
            db.collection("users").document(userId)
                .collection("locations")
                .orderBy("recordedEpochMs", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snap -> snap.toObjects(RemoteLocationPoint::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun pushLocationPoint(
        locationId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        zoneName: String,
        recordedEpochMs: Long
    ): Result<Unit> {
        val safeId = sanitizeDocId(locationId)
        val uidOrNull = auth.currentUser?.uid
        val path = "users/${uidOrNull ?: "unauthenticated"}/locations/$safeId"
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid)
                .collection("locations").document(safeId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "latitude" to latitude.coerceIn(-90.0, 90.0),
                        "longitude" to longitude.coerceIn(-180.0, 180.0),
                        "accuracyMeters" to accuracyMeters.coerceIn(0.0, 10000.0),
                        "zoneName" to zoneName.trim().take(80),
                        "recordedEpochMs" to recordedEpochMs.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
