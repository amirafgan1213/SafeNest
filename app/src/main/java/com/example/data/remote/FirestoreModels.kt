package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class FamilyPolicy(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceRole: String = "PARENT",
    val childName: String = "Alex's Phone",
    val devicePaused: Boolean = false,
    val pinHash: String = "",
    val biometricEnabled: Boolean = false,
    val dnsFilterEnabled: Boolean = false,
    val blockAdultDomains: Boolean = true,
    val blockGamblingDomains: Boolean = true,
    val customBlockedDomains: List<String> = emptyList(),
    val flaggedKeywords: List<String> = emptyList(),
    val batteryLevel: Long = 100L,
    val batteryOptimizationIgnored: Boolean = false,
    val networkStatus: String = "ONLINE",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteAppRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val packageName: String = "",
    val appName: String = "",
    val blocked: Boolean = false,
    val dailyLimitMinutes: Long = 0L,
    val status: String = "INSTALLED",
    val todayUsageMinutes: Long = 0L,
    val todayDataBytes: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteSafeZone(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusMeters: Double = 150.0,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteAlert(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = "APP_BLOCKED",
    val severity: String = "WARNING",
    val title: String = "",
    val detail: String = "",
    val sourceApp: String = "",
    val acknowledged: Boolean = false,
    val eventEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteLocationPoint(
    @DocumentId val id: String = "",
    val userId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val zoneName: String = "",
    val recordedEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)
