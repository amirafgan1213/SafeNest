package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChildAppEntity::class,
        AppUsageDailyEntity::class,
        AppLifecycleEventEntity::class,
        WebBlockLogEntity::class,
        SafeZoneEntity::class,
        LocationPointEntity::class,
        SafetyAlertEntity::class,
        DeviceDailyMetricEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SafeNestDatabase : RoomDatabase() {
    abstract fun childAppDao(): ChildAppDao
    abstract fun appUsageDailyDao(): AppUsageDailyDao
    abstract fun appLifecycleDao(): AppLifecycleDao
    abstract fun webBlockLogDao(): WebBlockLogDao
    abstract fun safeZoneDao(): SafeZoneDao
    abstract fun locationPointDao(): LocationPointDao
    abstract fun safetyAlertDao(): SafetyAlertDao
    abstract fun deviceDailyMetricDao(): DeviceDailyMetricDao

    companion object {
        @Volatile
        private var INSTANCE: SafeNestDatabase? = null

        fun getInstance(context: Context): SafeNestDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SafeNestDatabase::class.java,
                    "safenest_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
