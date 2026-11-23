package com.example.nativegallery.data

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

data class BackgroundScanReadiness(
    val ignoringBatteryOptimizations: Boolean,
    val backgroundRestricted: Boolean,
    val notificationsEnabled: Boolean
) {
    val requiresBackgroundPermissionAction: Boolean
        get() = !ignoringBatteryOptimizations || backgroundRestricted
}

object BackgroundScanReadinessHelper {

    fun computeReadiness(
        ignoringBatteryOptimizations: Boolean,
        backgroundRestricted: Boolean,
        notificationsEnabled: Boolean
    ): BackgroundScanReadiness = BackgroundScanReadiness(
        ignoringBatteryOptimizations = ignoringBatteryOptimizations,
        backgroundRestricted = backgroundRestricted,
        notificationsEnabled = notificationsEnabled
    )

    fun readStatus(context: Context): BackgroundScanReadiness {
        val appContext = context.applicationContext
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val ignoringBattery = powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
        val activityManager = appContext.getSystemService(ActivityManager::class.java)
        val backgroundRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activityManager?.isBackgroundRestricted ?: false
        } else {
            false
        }
        val postGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        val notificationsEnabled = postGranted && NotificationManagerCompat.from(appContext).areNotificationsEnabled()
        return computeReadiness(
            ignoringBatteryOptimizations = ignoringBattery,
            backgroundRestricted = backgroundRestricted,
            notificationsEnabled = notificationsEnabled
        )
    }

    fun oemAutoLaunchSettingPath(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): String? {
        val vendor = "$manufacturer $brand".lowercase()
        return when {
            "realme" in vendor || "oppo" in vendor || "oneplus" in vendor ->
                "Settings -> Apps -> Auto launch"
            "xiaomi" in vendor || "redmi" in vendor || "poco" in vendor ->
                "Settings -> Apps -> Permissions -> Autostart"
            "vivo" in vendor || "iqoo" in vendor ->
                "Settings -> Apps -> Autostart"
            else -> null
        }
    }

    fun openBackgroundBatterySettings(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        for (intent in candidates) {
            val launchIntent = Intent(intent).apply {
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val started = runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (started) return
        }
    }
}
