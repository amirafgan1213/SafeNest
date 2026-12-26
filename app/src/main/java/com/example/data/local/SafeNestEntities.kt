package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "child_apps")
data class ChildAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val iconPath: String? = null,
    val status: String = STATUS_INSTALLED, // "installed" | "uninstalled"
    val blocked: Boolean = false,
    val dailyLimitMinutes: Int = 0, // 0 = no limit
    val totalUsageMs: Long = 0L,
    val todayUsageMs: Long = 0L,
    val wifiBytesToday: Long = 0L,
    val mobileBytesToday: Long = 0L,
    val installedAt: Long = System.currentTimeMillis(),
    val uninstalledAt: Long? = null,
    val lastUpdatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_INSTALLED = "installed"
        const val STATUS_UNINSTALLED = "uninstalled"
    }
}

@Entity(
    tableName = "app_usage_daily",
    primaryKeys = ["dateKey", "packageName"],
    indices = [Index("dateKey"), Index("packageName")]
)
data class AppUsageDailyEntity(
    val dateKey: String, // yyyy-MM-dd
    val packageName: String,
    val appName: String,
    val foregroundMs: Long = 0L,
    val wifiBytes: Long = 0L,
    val mobileBytes: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "app_lifecycle_events",
    indices = [Index("timestamp")]
)
data class AppLifecycleEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appName: String,
    val eventType: String, // "INSTALLED" | "UNINSTALLED"
    val finalUsageMs: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "web_block_logs",
    indices = [Index("timestamp")]
)
data class WebBlockLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val domain: String,
    val source: String, // "DNS_VPN" | "BROWSER"
    val reason: String,
    val blocked: Boolean = true,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "safe_zones")
data class SafeZoneEntity(
    @PrimaryKey val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double = 150.0,
    val active: Boolean = true,
    val lastState: String = "UNKNOWN", // "INSIDE" | "OUTSIDE" | "UNKNOWN"
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "location_points",
    indices = [Index("timestamp")]
)
data class LocationPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float = 0f,
    val zoneName: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "safety_alerts",
    indices = [Index("timestamp"), Index("category")]
)
data class SafetyAlertEntity(
    @PrimaryKey val id: String,
    val category: String, // APP_BLOCKED, WEB_BLOCKED, KEYWORD_FLAG, GEOFENCE, LOW_BATTERY, NETWORK_TAMPER, APP_INSTALL, APP_UNINSTALL
    val severity: String, // INFO, WARNING, HIGH
    val title: String,
    val detail: String,
    val sourceApp: String = "",
    val acknowledged: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val synced: Boolean = false
)

@Entity(tableName = "device_daily_metrics")
data class DeviceDailyMetricEntity(
    @PrimaryKey val dateKey: String, // yyyy-MM-dd
    val totalScreenTimeMs: Long = 0L,
    val unlockCount: Int = 0,
    val blockedAttempts: Int = 0,
    val batteryMinPercent: Int = 100,
    val updatedAt: Long = System.currentTimeMillis()
)
