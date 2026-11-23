package com.example.nativegallery.data

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Continues single-pass media analysis in the background if the foreground service is stopped
 * or timed out while indexing remains incomplete, promoting itself and updating progress
 * notifications throughout each WorkManager slice.
 */
class BackgroundMediaScanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        UnifiedMediaIndexCoordinator.loadPersistedSummary(applicationContext)
        val notification = BackgroundMediaScanService.buildNotification(
            applicationContext,
            UnifiedMediaIndexCoordinator.progress.value
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                BackgroundMediaScanService.NOTIFICATION_ID,
                notification,
                BackgroundMediaScanService.foregroundServiceType()
            )
        } else {
            ForegroundInfo(BackgroundMediaScanService.NOTIFICATION_ID, notification)
        }
    }

    override suspend fun doWork(): Result {
        UnifiedMediaIndexCoordinator.loadPersistedSummary(applicationContext)
        val settings = GallerySettingsRepository(applicationContext).initialSettings()
        if (!settings.backgroundUnifiedScan || UnifiedMediaIndexCoordinator.isUserPaused(applicationContext)) {
            return Result.success()
        }

        // If ForegroundService promotion was just requested, give it a brief beat to launch before taking over.
        if (BackgroundMediaScanService.isPendingStart() && !UnifiedMediaIndexCoordinator.isServiceActivelyScanning()) {
            repeat(6) {
                delay(250L)
                if (UnifiedMediaIndexCoordinator.isServiceActivelyScanning()) return@repeat
            }
        }

        // A periodic tick can overlap an immediate worker. Let the active slice finish.
        if (UnifiedMediaIndexCoordinator.isWorkerScanActive()) return Result.success()

        // Skip when ForegroundService or active foreground UI already has a fresh scan heartbeat.
        // If OEM power savers froze a backgrounded service, tear it down cleanly before taking over.
        if (UnifiedMediaIndexCoordinator.isServiceActivelyScanning()) {
            Log.i(TAG, "Worker tick skipped because ForegroundService has a live scan heartbeat")
            UnifiedMediaIndexCoordinator.scheduleWatchdog(applicationContext, replaceExisting = false)
            return Result.success()
        }
        if (UnifiedMediaIndexCoordinator.isUiVisible() && UnifiedMediaIndexCoordinator.hasFreshScanHeartbeat()) {
            Log.i(TAG, "Worker tick skipped because foreground UI already has an active scan heartbeat")
            return Result.success()
        }
        UnifiedMediaIndexCoordinator.cancelStalledForegroundScanForWorker(applicationContext)

        val loaded = UnifiedMediaIndexCoordinator.loadVisibleMediaAndFavorites(applicationContext)
            ?: return Result.success()
        val (photos, favorites) = loaded
        if (photos.isEmpty()) return Result.success()

        runCatching { setForeground(getForegroundInfo()) }

        Log.i(TAG, "BackgroundMediaScanWorker running slice over ${photos.size} visible photos")
        return try {
            val summary = coroutineScope {
                var lastNotifyAt = 0L
                var lastNotifiedKey = ""
                val progressNotifyJob = launch {
                    UnifiedMediaIndexCoordinator.progress.collect { p ->
                        val key = "${p.indexedCount}:${p.totalCount}:${p.scanning}:${p.failedCount}"
                        if (key == lastNotifiedKey) return@collect
                        val now = SystemClock.elapsedRealtime()
                        if (!p.scanning || now - lastNotifyAt >= WORKER_NOTIFY_INTERVAL_MS) {
                            if (BackgroundMediaScanService.notifyWorkerProgress(applicationContext, p)) {
                                lastNotifyAt = now
                                lastNotifiedKey = key
                            }
                        }
                    }
                }
                try {
                    UnifiedMediaIndexCoordinator.runWorkerSlice(
                        context = applicationContext,
                        mediaItems = photos,
                        favorites = favorites,
                        timeBudgetMillis = WORK_SLICE_BUDGET_MILLIS
                    )
                } finally {
                    progressNotifyJob.cancel()
                }
            }

            if (summary.pendingRemaining == 0) {
                BackgroundMediaScanService.clearNotifications(applicationContext)
            } else if (!isStopped) {
                UnifiedMediaIndexCoordinator.scheduleWatchdog(
                    context = applicationContext,
                    replaceExisting = true
                )
                UnifiedMediaIndexCoordinator.enqueueBackgroundContinuation(
                    context = applicationContext,
                    expedited = true,
                    appendIfSelfRunning = true
                )
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "BackgroundMediaScanWorker slice error: ${error.message}")
            Result.retry()
        }
    }

    private companion object {
        const val TAG = "UnifiedMediaIndex"
        const val WORKER_NOTIFY_INTERVAL_MS = 1_200L
        // Keep well inside WorkManager's 10-minute non-foreground execution limit.
        const val WORK_SLICE_BUDGET_MILLIS = 450_000L
    }
}
