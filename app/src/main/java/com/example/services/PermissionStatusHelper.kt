package com.example.services

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat
import com.example.R

enum class PermissionKey {
    USAGE_ACCESS,
    OVERLAY,
    ACCESSIBILITY,
    NOTIFICATION_ACCESS,
    LOCAL_VPN,
    LOCATION_BACKGROUND,
    DEVICE_ADMIN,
    BATTERY_UNRESTRICTED
}

data class PermissionChecklistItem(
    val key: PermissionKey,
    val stepNumber: Int,
    val title: String,
    val subtitle: String,
    val granted: Boolean
)

object PermissionStatusHelper {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasOverlayPermission(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, AppMonitorAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.equals(expectedComponent, ignoreCase = true) ||
                component.contains(AppMonitorAccessibilityService::class.java.simpleName)
            ) {
                return true
            }
        }
        return false
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(context.packageName)
    }

    fun hasVpnPermission(context: Context): Boolean {
        return try {
            VpnService.prepare(context) == null
        } catch (_: Exception) {
            false
        }
    }

    fun hasFineLocation(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBackgroundLocation(context: Context): Boolean {
        if (!hasFineLocation(context)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return false
        val adminComponent = ComponentName(context, DeviceAdminReceiver::class.java)
        return dpm.isAdminActive(adminComponent)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun getChecklist(context: Context): List<PermissionChecklistItem> = listOf(
        PermissionChecklistItem(
            key = PermissionKey.USAGE_ACCESS,
            stepNumber = 1,
            title = "Usage Access",
            subtitle = "Records per-app screen time, daily unlocks, and final minutes before uninstall.",
            granted = hasUsageAccess(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.OVERLAY,
            stepNumber = 2,
            title = "Display Over Other Apps",
            subtitle = "Shows the full-screen Parent PIN lock overlay over blocked apps and paused devices.",
            granted = hasOverlayPermission(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.ACCESSIBILITY,
            stepNumber = 3,
            title = "Accessibility Service",
            subtitle = "Detects blocked apps in real time and inspects external browser address bars.",
            granted = isAccessibilityEnabled(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.NOTIFICATION_ACCESS,
            stepNumber = 4,
            title = "Notification Access",
            subtitle = "Scans social and chat notifications for parent-defined high-risk keywords.",
            granted = isNotificationAccessEnabled(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.LOCAL_VPN,
            stepNumber = 5,
            title = "Local DNS VPN Filter",
            subtitle = "On-device DNS sinkhole blocking adult, gambling, and blacklisted domains across all apps.",
            granted = hasVpnPermission(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.LOCATION_BACKGROUND,
            stepNumber = 6,
            title = "Location & Background GPS",
            subtitle = "Tracks real-time location breadcrumbs and Safe Zone geofence entries/exits.",
            granted = hasBackgroundLocation(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.DEVICE_ADMIN,
            stepNumber = 7,
            title = "Device Admin Protection",
            subtitle = "Prevents unauthorized app removal without Parent PIN deactivation.",
            granted = isDeviceAdminActive(context)
        ),
        PermissionChecklistItem(
            key = PermissionKey.BATTERY_UNRESTRICTED,
            stepNumber = 8,
            title = "Battery Unrestricted Mode",
            subtitle = "Allows SafeNest to run unrestricted in the background. Tap Grant for a one-tap prompt, or use App Info > App battery usage > Unrestricted.",
            granted = isIgnoringBatteryOptimizations(context)
        )
    )

    fun buildAppInfoIntent(context: Context): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildBatteryExemptionIntent(context: Context): Intent {
        if (!isIgnoringBatteryOptimizations(context)) {
            val directPrompt = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )
            if (directPrompt.resolveActivity(context.packageManager) != null) {
                return directPrompt
            }
        }
        return buildAppInfoIntent(context)
    }

    fun launchBatteryExemption(context: Context) {
        val intent = buildBatteryExemptionIntent(context).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(buildAppInfoIntent(context))
            } catch (_: Exception) {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    fun buildSettingsIntent(context: Context, key: PermissionKey): Intent? {
        return when (key) {
            PermissionKey.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            PermissionKey.OVERLAY -> Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            PermissionKey.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            PermissionKey.NOTIFICATION_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            PermissionKey.LOCAL_VPN -> VpnService.prepare(context)
            PermissionKey.LOCATION_BACKGROUND -> buildAppInfoIntent(context)
            PermissionKey.DEVICE_ADMIN -> Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(
                    DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                    ComponentName(context, DeviceAdminReceiver::class.java)
                )
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    context.getString(R.string.device_admin_description)
                )
            }
            PermissionKey.BATTERY_UNRESTRICTED -> buildBatteryExemptionIntent(context)
        }
    }
}
