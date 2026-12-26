package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChildAppDao {
    @Query("SELECT * FROM child_apps ORDER BY todayUsageMs DESC, appName ASC")
    fun observeAllApps(): Flow<List<ChildAppEntity>>

    @Query("SELECT * FROM child_apps")
    suspend fun getAllAppsSnapshot(): List<ChildAppEntity>

    @Query("SELECT * FROM child_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): ChildAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: ChildAppEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(apps: List<ChildAppEntity>)

    @Query("UPDATE child_apps SET blocked = :blocked, lastUpdatedAt = :updatedAt WHERE packageName = :packageName")
    suspend fun setBlocked(packageName: String, blocked: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE child_apps SET dailyLimitMinutes = :limitMinutes, lastUpdatedAt = :updatedAt WHERE packageName = :packageName")
    suspend fun setDailyLimit(packageName: String, limitMinutes: Int, updatedAt: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE child_apps
        SET status = :status,
            uninstalledAt = :uninstalledAt,
            todayUsageMs = :todayUsageMs,
            totalUsageMs = totalUsageMs + :deltaMs,
            lastUpdatedAt = :updatedAt
        WHERE packageName = :packageName
        """
    )
    suspend fun markUninstalled(
        packageName: String,
        status: String = ChildAppEntity.STATUS_UNINSTALLED,
        uninstalledAt: Long = System.currentTimeMillis(),
        todayUsageMs: Long,
        deltaMs: Long,
        updatedAt: Long = System.currentTimeMillis()
    )
}

@Dao
interface AppUsageDailyDao {
    @Query("SELECT * FROM app_usage_daily WHERE dateKey >= :fromDateKey ORDER BY dateKey ASC")
    fun observeUsageSince(fromDateKey: String): Flow<List<AppUsageDailyEntity>>

    @Query("SELECT * FROM app_usage_daily WHERE dateKey = :dateKey ORDER BY foregroundMs DESC")
    fun observeUsageForDate(dateKey: String): Flow<List<AppUsageDailyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<AppUsageDailyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AppUsageDailyEntity)
}

@Dao
interface AppLifecycleDao {
    @Query("SELECT * FROM app_lifecycle_events ORDER BY timestamp DESC LIMIT 100")
    fun observeEvents(): Flow<List<AppLifecycleEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: AppLifecycleEventEntity)
}

@Dao
interface WebBlockLogDao {
    @Query("SELECT * FROM web_block_logs ORDER BY timestamp DESC LIMIT 200")
    fun observeLogs(): Flow<List<WebBlockLogEntity>>

    @Query("SELECT COUNT(*) FROM web_block_logs WHERE blocked = 1 AND timestamp >= :sinceEpochMs")
    fun observeBlockedCountSince(sinceEpochMs: Long): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: WebBlockLogEntity)
}

@Dao
interface SafeZoneDao {
    @Query("SELECT * FROM safe_zones ORDER BY createdAt DESC")
    fun observeSafeZones(): Flow<List<SafeZoneEntity>>

    @Query("SELECT * FROM safe_zones WHERE active = 1")
    suspend fun getActiveZonesSnapshot(): List<SafeZoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(zone: SafeZoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(zones: List<SafeZoneEntity>)

    @Query("UPDATE safe_zones SET lastState = :state WHERE id = :id")
    suspend fun updateZoneState(id: String, state: String)

    @Query("DELETE FROM safe_zones WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface LocationPointDao {
    @Query("SELECT * FROM location_points ORDER BY timestamp DESC LIMIT 100")
    fun observeRecentLocations(): Flow<List<LocationPointEntity>>

    @Query("SELECT * FROM location_points ORDER BY timestamp DESC LIMIT 1")
    fun observeLatestLocation(): Flow<LocationPointEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: LocationPointEntity)
}

@Dao
interface SafetyAlertDao {
    @Query("SELECT * FROM safety_alerts ORDER BY timestamp DESC LIMIT 200")
    fun observeAlerts(): Flow<List<SafetyAlertEntity>>

    @Query("SELECT COUNT(*) FROM safety_alerts WHERE acknowledged = 0")
    fun observeUnacknowledgedCount(): Flow<Int>

    @Query("SELECT * FROM safety_alerts WHERE synced = 0 ORDER BY timestamp ASC LIMIT 50")
    suspend fun getUnsyncedAlerts(): List<SafetyAlertEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(alert: SafetyAlertEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(alerts: List<SafetyAlertEntity>)

    @Query("UPDATE safety_alerts SET acknowledged = 1 WHERE id = :id")
    suspend fun markAcknowledged(id: String)

    @Query("UPDATE safety_alerts SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)
}

@Dao
interface DeviceDailyMetricDao {
    @Query("SELECT * FROM device_daily_metrics WHERE dateKey >= :fromDateKey ORDER BY dateKey ASC")
    fun observeMetricsSince(fromDateKey: String): Flow<List<DeviceDailyMetricEntity>>

    @Query("SELECT * FROM device_daily_metrics WHERE dateKey = :dateKey LIMIT 1")
    fun observeMetricForDate(dateKey: String): Flow<DeviceDailyMetricEntity?>

    @Query("SELECT * FROM device_daily_metrics WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getMetricForDate(dateKey: String): DeviceDailyMetricEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metric: DeviceDailyMetricEntity)
}
