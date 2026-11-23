package com.example.nativegallery.data

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.core.app.NotificationManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class UnifiedMediaIndexInstrumentedTest {
    // Keep the fixture foregrounded without starting MainActivity's real-library scan.
    @get:Rule val foreground = ActivityScenarioRule(ComponentActivity::class.java)

    @Test
    fun singlePassEnginePopulatesAllRealCachesOnDeviceWithZeroRedecodes() = runBlocking {
        foreground.scenario.onActivity {
            it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = System.nanoTime()
        val rootDir = File(base.cacheDir, "unified-inst-$runId").apply { mkdirs() }
        val filesDirSandbox = File(rootDir, "files").apply { mkdirs() }
        val noBackupSandbox = File(rootDir, "no_backup").apply { mkdirs() }
        val openedDbNames = linkedSetOf<String>()
        val openedPrefs = linkedSetOf<String>()
        val dbPrefix = "ut_${runId}_"

        val sandbox = object : ContextWrapper(base) {
            private fun mapDbName(name: String): String {
                if (name.contains(File.separatorChar)) return name
                val mapped = dbPrefix + name
                openedDbNames += mapped
                return mapped
            }

            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = filesDirSandbox
            override fun getNoBackupFilesDir(): File = noBackupSandbox
            override fun getDatabasePath(name: String): File =
                if (name.contains(File.separatorChar)) File(name) else base.getDatabasePath(mapDbName(name))

            override fun openOrCreateDatabase(
                name: String,
                mode: Int,
                factory: SQLiteDatabase.CursorFactory?
            ): SQLiteDatabase = base.openOrCreateDatabase(mapDbName(name), mode, factory)

            override fun openOrCreateDatabase(
                name: String,
                mode: Int,
                factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?
            ): SQLiteDatabase = base.openOrCreateDatabase(mapDbName(name), mode, factory, errorHandler)

            override fun deleteDatabase(name: String): Boolean {
                if (name.contains(File.separatorChar)) return base.deleteDatabase(name)
                val mapped = dbPrefix + name
                openedDbNames -= mapped
                return base.deleteDatabase(mapped)
            }

            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                val mapped = "$dbPrefix${name ?: "default"}"
                openedPrefs += mapped
                return base.getSharedPreferences(mapped, mode)
            }
        }

        PeopleRepository(sandbox).enabled = true
        val store = AndroidUnifiedPhotoStore(
            context = sandbox,
            favoriteIds = emptySet(),
            includePeople = true
        )
        try {
            val docFile = writeTextImage(
                File(rootDir, "IMG_20261111_INV.jpg"),
                lines = listOf("INVOICE #48192", "TOTAL DUE $49.00", "PAID 2026-11-11"),
                isPng = false
            )
            val shotFile = writeTextImage(
                File(rootDir, "Screenshot_20261111.png"),
                lines = listOf("BOARDING PASS", "OTP 482910", "SEAT 12A"),
                isPng = true
            )
            val geoFile = writeScenicExifImage(File(rootDir, "IMG_20261111_001.jpg"))

            val media = listOf(
                MediaItem(
                    id = "101",
                    albumId = "cam",
                    type = MediaType.Photo,
                    title = "IMG_20261111_INV.jpg",
                    dateLabel = "Today",
                    contentUri = Uri.fromFile(docFile),
                    relativePath = "DCIM/Camera/",
                    sortTimestampMillis = 1_794_350_000_000L,
                    dateModifiedMillis = 1_794_350_000_000L,
                    fileSizeBytes = docFile.length(),
                    width = 1080,
                    height = 1440,
                    mimeType = "image/jpeg"
                ),
                MediaItem(
                    id = "102",
                    albumId = "shots",
                    type = MediaType.Photo,
                    title = "Screenshot_20261111.png",
                    dateLabel = "Today",
                    contentUri = Uri.fromFile(shotFile),
                    relativePath = "Pictures/Screenshots/",
                    sortTimestampMillis = 1_794_349_000_000L,
                    dateModifiedMillis = 1_794_349_000_000L,
                    fileSizeBytes = shotFile.length(),
                    width = 1080,
                    height = 1440,
                    mimeType = "image/png"
                ),
                MediaItem(
                    id = "103",
                    albumId = "cam",
                    type = MediaType.Photo,
                    title = "IMG_20261111_001.jpg",
                    dateLabel = "Today",
                    contentUri = Uri.fromFile(geoFile),
                    relativePath = "DCIM/Camera/",
                    sortTimestampMillis = 1_794_348_000_000L,
                    dateModifiedMillis = 1_794_348_000_000L,
                    fileSizeBytes = geoFile.length(),
                    width = 1280,
                    height = 960,
                    mimeType = "image/jpeg"
                )
            )

            val copies = InstrumentationRegistry.getArguments().getString("scanFixtureCopies")
                ?.toIntOrNull()?.coerceIn(1, 64) ?: 1
            val scanMedia = List(copies) { copy ->
                media.mapIndexed { index, item ->
                    if (copy == 0) item else item.copy(
                        id = "${item.id}-$copy",
                        sortTimestampMillis = media.first().sortTimestampMillis - copy * media.size - index
                    )
                }
            }.flatten()
            val t0 = android.os.SystemClock.elapsedRealtime()
            val firstSummary = UnifiedScanEngine.runSinglePass(
                mediaItems = scanMedia,
                favorites = emptySet(),
                includePeople = true,
                allowNegativePlacesCache = true,
                backgroundMode = false,
                parallelism = 4,
                store = store,
                awaitPermit = {}
            )
            val firstElapsedMs = android.os.SystemClock.elapsedRealtime() - t0
            Log.i("UnifiedInstTest", "First single-pass scan of ${scanMedia.size} photos took ${firstElapsedMs}ms")

            assertEquals(scanMedia.size, firstSummary.totalCount)
            assertEquals(scanMedia.size, firstSummary.indexedCount)
            assertEquals(0, firstSummary.pendingRemaining)
            assertEquals(0, firstSummary.failedCount)
            assertEquals(2 * copies, firstSummary.momentsTotalCount)
            assertEquals(2 * copies, firstSummary.momentsIndexedCount)

            val docRepo = DocumentPhotoRepository(sandbox)
            try {
                val docProgress = docRepo.cachedProgressSync(media)
                assertTrue("Expected document photo scanned", docProgress.scannedCount >= 2)
                assertTrue("Expected receipt image classified as document", docProgress.matches.any { it.mediaItem.id == "101" })
            } finally {
                docRepo.close()
            }

            val shotRepo = ScreenshotRepository(sandbox)
            try {
                val cachedShots = shotRepo.cachedSync(media)
                assertEquals(1, cachedShots.size)
                assertTrue(cachedShots.single().indexed)
                assertEquals("102", cachedShots.single().media.id)
                assertTrue(cachedShots.single().text.contains("OTP", ignoreCase = true) || cachedShots.single().text.isNotBlank())
            } finally {
                shotRepo.close()
            }

            val momentsRepo = MomentAnalysisRepository(sandbox, MomentAnalysisRepository.MOMENTS_DATABASE_NAME)
            val cachedMomentIds = momentsRepo.cachedIds(media.filter { isMemoryCandidate(it, false) })
            assertEquals(setOf("101", "103"), cachedMomentIds)

            val privateRepo = PrivateSharingRepository(sandbox)
            try {
                assertEquals(emptySet<String>(), privateRepo.indexedIds(media))
                val prepared = privateRepo.prepare(media[1])
                assertNotNull(prepared)
                assertTrue(prepared.regions.any { it.kind == PrivacyMaskKind.SensitiveText || it.kind == PrivacyMaskKind.Text })
                assertEquals(setOf("102"), privateRepo.indexedIds(media))
            } finally {
                privateRepo.close()
            }

            val peopleRepo = PeopleRepository(sandbox)
            assertEquals(setOf("101", "102", "103"), peopleRepo.indexedIds(media))

            val placesRepo = PlacesRepository(sandbox)
            assertEquals(1, placesRepo.cachedGeotaggedCount(media))
            placesRepo.saveLocationBatch(listOf(media[2] to null), allowCacheNegatives = true)
            assertEquals(1, placesRepo.cachedGeotaggedCount(media))

            // Second run must skip decoding entirely via persistent caches
            val stateAfter = store.loadIndexedSnapshot(media, includePeople = true, allowNegativePlacesCache = true)
            media.forEach { item ->
                val nextPlan = buildUnifiedItemPlan(item, emptySet(), includePeople = true, indexedState = stateAfter)
                assertFalse("Expected no pending work for ${item.title}: $nextPlan", nextPlan.isAnyWorkPending)
            }
        } finally {
            store.close()
            openedDbNames.toList().forEach { base.deleteDatabase(it) }
            openedPrefs.forEach { base.deleteSharedPreferences(it) }
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun finishedScanRemovesProgressAndLegacyCompletionNotifications(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(NotificationManager::class.java)
        org.junit.Assume.assumeTrue(NotificationManagerCompat.from(context).areNotificationsEnabled())
        val scanning = UnifiedScanProgress(scanning = true, indexedCount = 2, totalCount = 10, pendingCount = 8)
        val completed = scanning.copy(scanning = false, indexedCount = 10, pendingCount = 0)
        fun scanNotifications() = manager.activeNotifications.filter {
            it.id == BackgroundMediaScanService.NOTIFICATION_ID || it.id == BackgroundMediaScanService.COMPLETION_NOTIFICATION_ID
        }
        try {
            manager.notify(BackgroundMediaScanService.NOTIFICATION_ID, BackgroundMediaScanService.buildNotification(context, scanning))
            manager.notify(BackgroundMediaScanService.COMPLETION_NOTIFICATION_ID, BackgroundMediaScanService.buildNotification(context, completed))
            withTimeout(5_000) { while (scanNotifications().size != 2) delay(50) }
            assertTrue(BackgroundMediaScanService.notifyWorkerProgress(context, completed))
            withTimeout(5_000) { while (scanNotifications().isNotEmpty()) delay(50) }
        } finally {
            BackgroundMediaScanService.clearNotifications(context)
        }
    }

    @Test
    fun workManagerCanScheduleAndInspectBackgroundWorkerOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notification = BackgroundMediaScanService.buildNotification(
            context,
            UnifiedScanProgress(scanning = true, indexedCount = 2, totalCount = 10, pendingCount = 8)
        )
        assertNotNull(notification)
        assertEquals("unified_media_background_scan_v3", notification.channelId)
        assertNotNull(notification.contentIntent)
        assertEquals(1, notification.actions?.size ?: 0)
        assertEquals("Pause", notification.actions?.firstOrNull()?.title?.toString())
        assertEquals("20%", notification.extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())

        val completedNotification = BackgroundMediaScanService.buildNotification(
            context,
            UnifiedScanProgress(scanning = false, indexedCount = 10, totalCount = 10, pendingCount = 0)
        )
        assertEquals(0, completedNotification.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals("100%", completedNotification.extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())

        // Verify expedited work request construction succeeds cleanly under Android 16 / WorkManager rules.
        val expeditedRequest = OneTimeWorkRequestBuilder<BackgroundMediaScanWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        assertNotNull(expeditedRequest.id)

        val tag = "test_bg_scan_verify_${System.nanoTime()}"
        val manager = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<BackgroundMediaScanWorker>()
            .setInitialDelay(10, TimeUnit.MINUTES)
            .addTag(tag)
            .build()
        try {
            manager.enqueue(request).result.get(5, TimeUnit.SECONDS)
            val info = manager.getWorkInfoById(request.id).get(5, TimeUnit.SECONDS)
            assertNotNull(info)
            assertTrue(
                "Unexpected WorkInfo state: ${info?.state}",
                info?.state == WorkInfo.State.ENQUEUED || info?.state == WorkInfo.State.RUNNING
            )
        } finally {
            manager.cancelAllWorkByTag(tag).result.get(5, TimeUnit.SECONDS)
            manager.pruneWork().result.get(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun duplicateBackgroundContinuationKeepsTheExistingWorkRequest() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = WorkManager.getInstance(context)
        val name = UnifiedMediaIndexCoordinator.WORK_NAME_IMMEDIATE
        val request = OneTimeWorkRequestBuilder<BackgroundMediaScanWorker>()
            .setInitialDelay(10, TimeUnit.MINUTES)
            .build()
        try {
            manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request).result.get(5, TimeUnit.SECONDS)
            UnifiedMediaIndexCoordinator.enqueueBackgroundContinuation(context, synchronousCommit = true)

            val active = manager.getWorkInfosForUniqueWork(name).get(5, TimeUnit.SECONDS)
                .filterNot { it.state.isFinished }
            assertEquals(listOf(request.id), active.map { it.id })
            assertEquals(WorkInfo.State.ENQUEUED, active.single().state)
        } finally {
            manager.cancelWorkById(request.id).result.get(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun backgroundServiceWatchdogAndReadinessConfigurationAreValidOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fgsType = BackgroundMediaScanService.foregroundServiceType()
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING, fgsType)
        } else if (android.os.Build.VERSION.SDK_INT >= 29) {
            assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, fgsType)
        }

        val pm = context.packageManager
        val scanServiceInfo = pm.getServiceInfo(
            android.content.ComponentName(context, BackgroundMediaScanService::class.java),
            android.content.pm.PackageManager.GET_META_DATA
        )
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            assertTrue(
                (scanServiceInfo.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) != 0
            )
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                assertTrue(
                    (scanServiceInfo.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING) != 0
                )
            }
        }

        val watchdogServiceInfo = pm.getServiceInfo(
            android.content.ComponentName(context, ScanWatchdogJobService::class.java),
            0
        )
        assertEquals("android.permission.BIND_JOB_SERVICE", watchdogServiceInfo.permission)

        val watchdogReceiverInfo = pm.getReceiverInfo(
            android.content.ComponentName(context, ScanWatchdogReceiver::class.java),
            0
        )
        assertFalse(watchdogReceiverInfo.exported)

        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        val readiness = BackgroundScanReadinessHelper.readStatus(context)
        assertEquals(
            powerManager.isIgnoringBatteryOptimizations(context.packageName),
            readiness.ignoringBatteryOptimizations
        )

        val scheduler = context.getSystemService(android.content.Context.JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler
        val testJobId = ScanWatchdogJobService.JOB_ID_WATCHDOG + 99
        try {
            val testJob = android.app.job.JobInfo.Builder(
                testJobId,
                android.content.ComponentName(context, ScanWatchdogJobService::class.java)
            )
                .setMinimumLatency(600_000L)
                .setOverrideDeadline(900_000L)
                .build()
            assertEquals(android.app.job.JobScheduler.RESULT_SUCCESS, scheduler.schedule(testJob))
            assertNotNull(scheduler.getPendingJob(testJobId))
        } finally {
            scheduler.cancel(testJobId)
        }
    }

    private fun writeTextImage(target: File, lines: List<String>, isPng: Boolean): File {
        val bmp = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 72f
        }
        var y = 260f
        lines.forEach { line ->
            canvas.drawText(line, 90f, y, paint)
            y += 140f
        }
        target.outputStream().use { out ->
            bmp.compress(
                if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                95,
                out
            )
        }
        bmp.recycle()
        return target
    }

    private fun writeScenicExifImage(target: File): File {
        val bmp = Bitmap.createBitmap(1280, 960, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(64, 156, 255))
        val grass = Paint().apply { color = Color.rgb(46, 125, 50) }
        canvas.drawRect(0f, 520f, 1280f, 960f, grass)
        target.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        ExifInterface(target.absolutePath).apply {
            setLatLong(33.6844, 73.0479)
            saveAttributes()
        }
        return target
    }
}
