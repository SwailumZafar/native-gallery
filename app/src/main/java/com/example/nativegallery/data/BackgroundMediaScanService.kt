package com.example.nativegallery.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.nativegallery.MainActivity
import com.example.nativegallery.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Silent foreground dataSync/mediaProcessing service that keeps unified photo indexing alive
 * across app closes, Home navigation, and screen locks, handing off cleanly to WorkManager if
 * stopped or timed out.
 */
class BackgroundMediaScanService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastNotifyAt = 0L
    private var lastNotifiedKey = ""
    private var promotedToForeground = false
    private var scanWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        pendingStart = false
        isRunning = true
        timedOutOrExplicitStop = false
        UnifiedMediaIndexCoordinator.loadPersistedSummary(applicationContext)
        ensureWakeLockHeld()
        promoteForeground(UnifiedMediaIndexCoordinator.progress.value)
        Log.i(TAG, "BackgroundMediaScanService created")

        serviceScope.launch {
            UnifiedMediaIndexCoordinator.progress.collect { progress ->
                val now = SystemClock.elapsedRealtime()
                if (progress.scanning) {
                    ensureWakeLockHeld()
                    if (now - lastNotifyAt >= NOTIFY_INTERVAL_MS) {
                        updateNotificationIfPermitted(progress)
                    }
                } else {
                    if (progress.totalCount > 0 && progress.pendingCount == 0 && !progress.paused) {
                        timedOutOrExplicitStop = true
                        stopForegroundAndSelf(removeNotification = true)
                        clearNotifications(applicationContext)
                        return@collect
                    }
                    if (!UnifiedMediaIndexCoordinator.hasActiveScan()) {
                        // Brief settle check so an immediate restart/resume isn't torn down mid-transition.
                        delay(400L)
                        if (!UnifiedMediaIndexCoordinator.hasActiveScan()) {
                            timedOutOrExplicitStop = true
                            stopForegroundAndSelf(removeNotification = true)
                        }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            timedOutOrExplicitStop = true
            stopForegroundAndSelf(startId, removeNotification = true)
            return START_NOT_STICKY
        }
        if (action == ACTION_PAUSE) {
            UnifiedMediaIndexCoordinator.pauseScan(applicationContext)
            timedOutOrExplicitStop = true
            stopForegroundAndSelf(startId, removeNotification = true)
            return START_NOT_STICKY
        }
        timedOutOrExplicitStop = false
        UnifiedMediaIndexCoordinator.loadPersistedSummary(applicationContext)
        ensureWakeLockHeld()
        if (!promoteForeground(UnifiedMediaIndexCoordinator.progress.value)) {
            UnifiedMediaIndexCoordinator.enqueueBackgroundContinuation(
                context = applicationContext,
                expedited = true
            )
            timedOutOrExplicitStop = true
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!UnifiedMediaIndexCoordinator.ensureBackgroundScanActive(applicationContext)) {
            timedOutOrExplicitStop = true
            stopForegroundAndSelf(startId, removeNotification = true)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "onTaskRemoved triggered; scheduling immediate continuation and watchdog")
        if (UnifiedMediaIndexCoordinator.shouldContinueInBackground(applicationContext)) {
            UnifiedMediaIndexCoordinator.scheduleWatchdog(
                context = applicationContext,
                delaySeconds = 5L,
                replaceExisting = true
            )
            UnifiedMediaIndexCoordinator.enqueueBackgroundContinuation(
                context = applicationContext,
                expedited = true,
                synchronousCommit = true
            )
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.i(TAG, "onTimeout reached ($fgsType); handing off to WorkManager")
        timedOutOrExplicitStop = true
        UnifiedMediaIndexCoordinator.onServiceTimeout(applicationContext)
        stopForegroundAndSelf(startId, removeNotification = true)
    }

    override fun onDestroy() {
        isRunning = false
        promotedToForeground = false
        releaseWakeLock()
        serviceScope.cancel()
        if (!timedOutOrExplicitStop && UnifiedMediaIndexCoordinator.shouldContinueInBackground(applicationContext)) {
            UnifiedMediaIndexCoordinator.scheduleWatchdog(
                context = applicationContext,
                delaySeconds = 5L,
                replaceExisting = true
            )
            UnifiedMediaIndexCoordinator.enqueueBackgroundContinuation(
                context = applicationContext,
                expedited = true
            )
        }
        Log.i(TAG, "BackgroundMediaScanService destroyed")
        super.onDestroy()
    }

    private fun promoteForeground(progress: UnifiedScanProgress): Boolean {
        if (promotedToForeground) {
            updateNotificationIfPermitted(progress)
            return true
        }
        val notification = buildNotification(this, progress)
        return runCatching {
            // Call Service.startForeground directly on API 29+ so ServiceCompat does not mask out newer types (e.g. API 35 mediaProcessing).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, foregroundServiceType())
            } else {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, 0)
            }
            promotedToForeground = true
            lastPromotionFailureElapsedMs = 0L
            lastNotifyAt = SystemClock.elapsedRealtime()
            lastNotifiedKey = notificationKey(progress)
            NotificationManagerCompat.from(this).cancel(COMPLETION_NOTIFICATION_ID)
            true
        }.onFailure { error ->
            lastPromotionFailureElapsedMs = SystemClock.elapsedRealtime()
            Log.w(TAG, "Foreground service promotion blocked: ${error.message}")
        }.getOrDefault(false)
    }

    private fun updateNotificationIfPermitted(progress: UnifiedScanProgress) {
        val key = notificationKey(progress)
        if (key == lastNotifiedKey) return
        if (notifyWorkerProgress(this, progress)) {
            lastNotifyAt = SystemClock.elapsedRealtime()
            lastNotifiedKey = key
        }
    }

    private fun ensureWakeLockHeld() {
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        val lock = scanWakeLock ?: powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            WAKE_LOCK_TAG
        ).apply {
            setReferenceCounted(false)
            scanWakeLock = this
        }
        runCatching { lock.acquire(WAKE_LOCK_TIMEOUT_MS) }
    }

    private fun releaseWakeLock() {
        val lock = scanWakeLock ?: return
        runCatching {
            if (lock.isHeld) lock.release()
        }
        scanWakeLock = null
    }

    private fun stopForegroundAndSelf(startId: Int? = null, removeNotification: Boolean = true) {
        promotedToForeground = false
        releaseWakeLock()
        val flags = if (removeNotification) {
            ServiceCompat.STOP_FOREGROUND_REMOVE
        } else {
            ServiceCompat.STOP_FOREGROUND_DETACH
        }
        ServiceCompat.stopForeground(this, flags)
        if (startId != null) stopSelf(startId) else stopSelf()
    }

    companion object {
        private const val TAG = "UnifiedMediaIndex"
        private const val LEGACY_CHANNEL_ID = "unified_media_background_scan"
        private const val LEGACY_CHANNEL_ID_V2 = "unified_media_background_scan_v2"
        private const val CHANNEL_ID = "unified_media_background_scan_v3"
        private const val ACTION_STOP = "com.example.nativegallery.action.STOP_UNIFIED_SCAN_SERVICE"
        private const val ACTION_PAUSE = "com.example.nativegallery.action.PAUSE_UNIFIED_SCAN_SERVICE"
        private const val WAKE_LOCK_TAG = "com.example.nativegallery:UnifiedMediaScanService"
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1_000L
        private const val NOTIFY_INTERVAL_MS = 1_200L
        private const val REQUEST_CODE_OPEN_APP = 410901
        private const val REQUEST_CODE_PAUSE = 410903
        const val NOTIFICATION_ID = 4109
        const val COMPLETION_NOTIFICATION_ID = 4110

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var pendingStart: Boolean = false

        fun isPendingStart(): Boolean = pendingStart

        fun foregroundServiceType(): Int = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }

        @Volatile
        private var timedOutOrExplicitStop = false

        @Volatile
        private var lastPromotionFailureElapsedMs = 0L

        private const val PROMOTION_RETRY_COOLDOWN_MS = 15_000L

        private fun notificationKey(progress: UnifiedScanProgress): String =
            "${progress.indexedCount}:${progress.totalCount}:${progress.scanning}:${progress.failedCount}:${progress.paused}"

        private fun canPostNotifications(context: Context): Boolean {
            val hasPostPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!hasPostPermission) return false
            return NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

        internal fun notifyWorkerProgress(
            context: Context,
            progress: UnifiedScanProgress
        ): Boolean {
            if (!progress.scanning) {
                clearNotifications(context)
                return true
            }
            if (!canPostNotifications(context)) return false
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(COMPLETION_NOTIFICATION_ID)
            return try {
                manager.notify(NOTIFICATION_ID, buildNotification(context, progress))
                true
            } catch (_: SecurityException) {
                false
            }
        }

        internal fun clearNotifications(context: Context) {
            NotificationManagerCompat.from(context).apply {
                cancel(NOTIFICATION_ID)
                cancel(COMPLETION_NOTIFICATION_ID)
            }
        }

        fun startIfAllowed(context: Context): Boolean {
            if (isRunning || pendingStart) return true
            val now = SystemClock.elapsedRealtime()
            if (lastPromotionFailureElapsedMs > 0L && now - lastPromotionFailureElapsedMs < PROMOTION_RETRY_COOLDOWN_MS) {
                return false
            }
            val appContext = context.applicationContext
            pendingStart = true
            return try {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, BackgroundMediaScanService::class.java)
                )
                true
            } catch (error: Exception) {
                pendingStart = false
                lastPromotionFailureElapsedMs = SystemClock.elapsedRealtime()
                Log.w(TAG, "Could not promote scan to foreground service: ${error.message}")
                false
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            pendingStart = false
            clearNotifications(appContext)
            if (!isRunning) return
            timedOutOrExplicitStop = true
            runCatching {
                appContext.stopService(Intent(appContext, BackgroundMediaScanService::class.java))
            }
        }

        fun buildNotification(context: Context, progress: UnifiedScanProgress): Notification {
            ensureChannel(context)
            val total = progress.totalCount.coerceAtLeast(0)
            val accounted = (progress.indexedCount + progress.failedCount).coerceIn(0, total.coerceAtLeast(progress.indexedCount))
            val indexed = progress.indexedCount.coerceIn(0, total.coerceAtLeast(progress.indexedCount))
            val percent = if (total > 0) ((accounted * 100L) / total).toInt().coerceIn(0, 100) else 0
            val completed = !progress.scanning && total > 0 && progress.pendingCount == 0 && !progress.paused

            val content = when {
                completed -> "Indexed $indexed / $total photos"
                total > 0 -> "Organizing photos ($indexed / $total)"
                else -> "Organizing photo library"
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_APP,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle("Gallery library index")
                .setContentText(content)
                .setContentIntent(contentPendingIntent)
                .setOngoing(!completed)
                .setAutoCancel(completed)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setProgress(total, if (completed) total else indexed, total <= 0)

            if (total > 0) {
                builder.setSubText("$percent%")
            }
            if (!completed) {
                val pauseIntent = Intent(context, ScanWatchdogReceiver::class.java).apply {
                    action = ScanWatchdogReceiver.ACTION_PAUSE_SCAN
                }
                val pausePendingIntent = PendingIntent.getBroadcast(
                    context,
                    REQUEST_CODE_PAUSE,
                    pauseIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "Pause", pausePendingIntent)
            }
            return builder.build()
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching {
                if (manager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                    manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
                }
                if (manager.getNotificationChannel(LEGACY_CHANNEL_ID_V2) != null) {
                    manager.deleteNotificationChannel(LEGACY_CHANNEL_ID_V2)
                }
            }
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            // Use IMPORTANCE_DEFAULT with silent audio/vibration flags so OEM status bars
            // (including ColorOS hideSilentStatusBar / mUnimportant) still display live progress.
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background photo indexing",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Silently indexes Moments, Documents, People, and Places"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
