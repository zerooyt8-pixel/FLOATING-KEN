package com.example.floating

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

data class DeviceCompatibilityStatus(
    val hasOverlayPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val hasUsageAccessPermission: Boolean,
    val hasSystemFreeformFeature: Boolean,
    val isDeveloperFreeformEnabled: Boolean,
    val isForceResizableEnabled: Boolean,
    val isDeveloperOptionsEnabled: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
    val androidVersionRelease: String,
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
) {
    val isFreeformCapable: Boolean
        get() = hasSystemFreeformFeature || isDeveloperFreeformEnabled

    val isInfinixDevice: Boolean
        get() = manufacturer.contains("infinix", ignoreCase = true) ||
            Build.BRAND.contains("infinix", ignoreCase = true)

    fun summaryDescription(): String {
        return when {
            isFreeformCapable && hasOverlayPermission ->
                "Developer Freeform & Overlay Sidebar are active on this device."
            !hasOverlayPermission ->
                "Grant 'Display over other apps' so the edge-swipe sidebar and floating controls work across apps."
            !isFreeformCapable ->
                "Turn on 'Enable freeform windows' in Developer Options (Android $androidVersionRelease) for native floating apps."
            else -> "Ready"
        }
    }
}

object DeviceCompatibilityInspector {

    fun inspect(context: Context): DeviceCompatibilityStatus {
        val pm = context.packageManager
        val cr = context.contentResolver
        val hasOverlay = Settings.canDrawOverlays(context)

        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasUsageAccess = hasUsageStatsPermission(context)

        val hasFreeformFeature = pm.hasSystemFeature(
            PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT,
        )

        val devOptionsOn = runCatching {
            Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val devFreeform = runCatching {
            Settings.Global.getInt(cr, "enable_freeform_support", 0) == 1 ||
                Settings.Secure.getInt(cr, "enable_freeform_support", 0) == 1 ||
                Settings.System.getInt(cr, "enable_freeform_support", 0) == 1
        }.getOrDefault(false)

        val forceResizable = runCatching {
            Settings.Global.getInt(cr, "force_resizable_activities", 0) == 1 ||
                Settings.Global.getInt(cr, "enable_non_resizable_multi_window", 0) == 1
        }.getOrDefault(false)

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        return DeviceCompatibilityStatus(
            hasOverlayPermission = hasOverlay,
            hasNotificationPermission = hasNotif,
            hasUsageAccessPermission = hasUsageAccess,
            hasSystemFreeformFeature = hasFreeformFeature,
            isDeveloperFreeformEnabled = devFreeform,
            isForceResizableEnabled = forceResizable,
            isDeveloperOptionsEnabled = devOptionsOn,
            isBatteryOptimizationIgnored = batteryIgnored,
            androidVersionRelease = Build.VERSION.RELEASE ?: "13",
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER ?: "Android",
            model = Build.MODEL ?: "Device",
        )
    }

    @Suppress("DEPRECATION")
    fun hasUsageStatsPermission(context: Context): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return false
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}
