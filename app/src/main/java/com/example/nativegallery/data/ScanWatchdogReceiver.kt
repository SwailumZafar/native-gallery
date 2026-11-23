package com.example.nativegallery.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat

/**
 * Alarm, notification action, and OS lifecycle wakeup receiver that revives unified media
 * indexing if the UI task was closed/killed while background scanning remained incomplete,
 * or pauses background scanning cleanly from the notification shade.
 */
class ScanWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext
        if (action == ACTION_PAUSE_SCAN) {
            Log.i(TAG, "ScanWatchdogReceiver pausing unified scan via notification action")
            UnifiedMediaIndexCoordinator.pauseScan(appContext)
            BackgroundMediaScanService.stop(appContext)
            runCatching {
                NotificationManagerCompat.from(appContext).apply {
                    cancel(BackgroundMediaScanService.NOTIFICATION_ID)
                    cancel(BackgroundMediaScanService.COMPLETION_NOTIFICATION_ID)
                }
            }
            return
        }
        if (
            action != ACTION_WATCHDOG_CHECK &&
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        Log.i(TAG, "ScanWatchdogReceiver waking on action=$action")
        UnifiedMediaIndexCoordinator.handleWatchdogTrigger(appContext)
    }

    companion object {
        private const val TAG = "UnifiedMediaIndex"
        const val ACTION_WATCHDOG_CHECK = "com.example.nativegallery.action.WATCHDOG_SCAN_CHECK"
        const val ACTION_PAUSE_SCAN = "com.example.nativegallery.action.PAUSE_UNIFIED_SCAN"
    }
}
