package com.example.nativegallery.data

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log

/**
 * Deadline-bounded JobScheduler watchdog that survives task-swipe kills and revives
 * unified background indexing within seconds instead of waiting for CPU job batching.
 */
class ScanWatchdogJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        Log.i(TAG, "ScanWatchdogJobService triggered")
        UnifiedMediaIndexCoordinator.handleWatchdogTrigger(applicationContext)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        private const val TAG = "UnifiedMediaIndex"
        const val JOB_ID_WATCHDOG = 410901
    }
}
