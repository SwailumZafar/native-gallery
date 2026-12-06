package com.example.nativegallery.data

import android.net.Uri
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.ContinuationInterceptor
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

class UnifiedMediaIndexTest {
    private val baseTime = Instant.parse("2026-10-01T10:00:00Z").toEpochMilli()

    private fun photo(
        id: String,
        path: String = "DCIM/Camera/",
        title: String = "IMG_$id.jpg",
        width: Int = 1600,
        height: Int = 1200,
        bytes: Long = 180_000L,
        modified: Long = 1_000L
    ): MediaItem = MediaItem(
        id = id,
        albumId = "album",
        type = MediaType.Photo,
        title = title,
        dateLabel = "Today",
        contentUri = mock(Uri::class.java),
        relativePath = path,
        sortTimestampMillis = baseTime + id.hashCode(),
        dateModifiedMillis = modified,
        fileSizeBytes = bytes,
        width = width,
        height = height,
        mimeType = "image/jpeg"
    )

    @Test
    fun memoryCandidateFiltersLeaveDownloadsAndScreenshotsOutWhileUnifiedCoversAllPhotos() {
        val dcim = photo("dcim", path = "DCIM/Camera/")
        val whatsapp = photo("wa", path = "Android/media/com.whatsapp/WhatsApp Images/")
        val download = photo("dl", path = "Download/")
        val shot = photo("shot", path = "Pictures/Screenshots/", title = "Screenshot_01.png")
        val video = photo("vid").copy(type = MediaType.Video, isVideo = true)
        val tiny = photo("tiny", width = 120, height = 120, bytes = 8_000L)

        val empty = UnifiedIndexedState()
        val dcimPlan = buildUnifiedItemPlan(dcim, emptySet(), includePeople = true, indexedState = empty)
        assertTrue(dcimPlan.needMomentEvidence)
        assertTrue(dcimPlan.needDocumentOcr)
        assertFalse(dcimPlan.needPrivateRegions)
        assertTrue(dcimPlan.needPeopleFaces)
        assertTrue(dcimPlan.needPlacesExif)
        assertFalse(dcimPlan.needScreenshotOcr)

        val optInPrivatePlan = buildUnifiedItemPlan(
            dcim,
            emptySet(),
            includePeople = true,
            indexedState = empty,
            includePrivateRegions = true
        )
        assertTrue(optInPrivatePlan.needPrivateRegions)

        val waPlan = buildUnifiedItemPlan(whatsapp, emptySet(), includePeople = false, indexedState = empty)
        assertFalse(waPlan.needMomentEvidence)
        assertTrue(waPlan.needDocumentOcr)
        assertFalse(waPlan.needPrivateRegions)
        assertFalse(waPlan.needPeopleFaces)
        assertTrue(waPlan.needPlacesExif)

        val dlPlan = buildUnifiedItemPlan(download, emptySet(), includePeople = false, indexedState = empty)
        assertFalse(dlPlan.needMomentEvidence)
        assertTrue(dlPlan.needDocumentOcr)

        val shotPlan = buildUnifiedItemPlan(shot, emptySet(), includePeople = false, indexedState = empty)
        assertFalse(shotPlan.needMomentEvidence)
        // Employment documents reuse the screenshot's OCR in the same analysis pass.
        assertTrue(shotPlan.needDocumentOcr)
        assertFalse(shotPlan.docNonCandidateNegative)
        assertTrue(shotPlan.needScreenshotOcr)
        assertFalse(shotPlan.needPrivateRegions)

        val tinyPlan = buildUnifiedItemPlan(tiny, emptySet(), includePeople = false, indexedState = empty)
        assertTrue(tinyPlan.docNonCandidateNegative)
        assertFalse(tinyPlan.needDocumentOcr)
        assertFalse(tinyPlan.needMomentEvidence)
        assertFalse(tinyPlan.needPrivateRegions)

        val vidPlan = buildUnifiedItemPlan(video, emptySet(), includePeople = true, indexedState = empty)
        assertFalse(vidPlan.isAnyWorkPending)
    }

    @Test
    fun unifiedEngineDecodesEachPendingPhotoOnceAndReusesCaches(): Unit = runBlocking {
        val dcim1 = photo("1", path = "DCIM/Camera/")
        val dcim2 = photo("2", path = "DCIM/Camera/")
        val dl = photo("3", path = "Download/")
        val shot = photo("4", path = "Pictures/Screenshots/", title = "Screenshot_4.png")
        val all = listOf(dcim1, dcim2, dl, shot)

        val testDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        val jvmClock: () -> Long = { System.nanoTime() / 1_000_000L }
        val store = FakeUnifiedPhotoStore()
        val firstRun = UnifiedScanEngine.runSinglePass(
            mediaItems = all,
            favorites = emptySet(),
            includePeople = true,
            allowNegativePlacesCache = true,
            backgroundMode = false,
            parallelism = 2,
            store = store,
            clockMillis = jvmClock,
            workerDispatcher = testDispatcher,
            awaitPermit = {}
        )

        assertEquals(4, firstRun.totalCount)
        assertEquals(4, firstRun.indexedCount)
        assertEquals(0, firstRun.pendingRemaining)
        assertEquals(2, firstRun.momentsTotalCount)
        assertEquals(2, firstRun.momentsIndexedCount)
        assertEquals(mapOf("1" to 1, "2" to 1, "3" to 1, "4" to 1), store.analyzeCallsById)
        assertEquals(emptySet<String>(), store.privateIds)
        assertEquals(setOf("1", "2", "3", "4"), store.peopleIds)
        assertEquals(setOf("1", "2"), store.momentIds)
        assertEquals(setOf("4"), store.shotIds)
        assertEquals(setOf("1", "2", "3", "4"), store.docIds)

        store.analyzeCallsById.clear()
        val cachedRun = UnifiedScanEngine.runSinglePass(
            mediaItems = all,
            favorites = emptySet(),
            includePeople = true,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 2,
            store = store,
            clockMillis = jvmClock,
            workerDispatcher = testDispatcher,
            awaitPermit = {}
        )
        assertEquals(0, store.analyzeCallsById.size)
        assertEquals(4, cachedRun.indexedCount)
        assertEquals(0, cachedRun.pendingRemaining)

        // Adding 1 new photo scans ONLY the new photo.
        val added = photo("5", path = "DCIM/Camera/")
        val incrementalRun = UnifiedScanEngine.runSinglePass(
            mediaItems = all + added,
            favorites = emptySet(),
            includePeople = true,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 2,
            store = store,
            clockMillis = jvmClock,
            workerDispatcher = testDispatcher,
            awaitPermit = {}
        )
        assertEquals(mapOf("5" to 1), store.analyzeCallsById)
        assertEquals(5, incrementalRun.indexedCount)
        assertEquals(3, incrementalRun.momentsTotalCount)
    }

    @Test
    fun failedPhotosAdvanceProgressWithoutLeavingPendingWork(): Unit = runBlocking {
        val ok = photo("ok", path = "DCIM/Camera/")
        val bad = photo("bad", path = "DCIM/Camera/")
        val testDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        val store = FakeUnifiedPhotoStore(failingIds = setOf("bad"))

        val summary = UnifiedScanEngine.runSinglePass(
            mediaItems = listOf(ok, bad),
            favorites = emptySet(),
            includePeople = false,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 1,
            store = store,
            workerDispatcher = testDispatcher,
            awaitPermit = {}
        )

        assertEquals(2, summary.totalCount)
        assertEquals(1, summary.indexedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(0, summary.pendingRemaining)
        assertEquals(setOf("ok"), store.docIds)
    }

    @Test
    fun scanStaysPendingUntilTheFinalWriteCommits(): Unit = runBlocking {
        val writeStarted = CompletableDeferred<Unit>()
        val allowWrite = CompletableDeferred<Unit>()
        val store = FakeUnifiedPhotoStore(beforeFlush = {
            writeStarted.complete(Unit)
            allowWrite.await()
        })
        val progress = mutableListOf<UnifiedScanProgress>()
        val scan = async {
            UnifiedScanEngine.runSinglePass(
                mediaItems = listOf(photo("doc", path = "Download/")),
                favorites = emptySet(),
                includePeople = false,
                allowNegativePlacesCache = true,
                backgroundMode = true,
                parallelism = 1,
                store = store,
                workerDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
                awaitPermit = {},
                onProgress = { progress += it }
            )
        }

        try {
            writeStarted.await()
            assertFalse(scan.isCompleted)
            assertTrue(progress.last().scanning)
            assertEquals(1, progress.last().pendingCount)
            assertEquals(0, progress.last().indexedCount)
            assertTrue(store.docIds.isEmpty())
        } finally {
            allowWrite.complete(Unit)
        }

        val summary = scan.await()
        assertEquals(setOf("doc"), store.docIds)
        assertEquals(1, summary.indexedCount)
        assertEquals(0, summary.pendingRemaining)
    }

    @Test
    fun failedOcrIsSkippedForThisPassAndRetriedWithoutDroppingOtherResults(): Unit = runBlocking {
        val shot = photo("shot", path = "Pictures/Screenshots/", title = "Screenshot_01.png")
        val store = FakeUnifiedPhotoStore().apply { missingOcrIds = setOf(shot.id) }
        val dispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher

        suspend fun scan() = UnifiedScanEngine.runSinglePass(
            mediaItems = listOf(shot),
            favorites = emptySet(),
            includePeople = true,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 1,
            store = store,
            workerDispatcher = dispatcher,
            awaitPermit = {}
        )

        val failed = scan()
        assertEquals(0, failed.indexedCount)
        assertEquals(1, failed.failedCount)
        assertEquals(0, failed.pendingRemaining)
        assertTrue(store.shotIds.isEmpty())
        assertEquals(setOf(shot.id), store.peopleIds)
        assertEquals(setOf(shot.id), store.placeIds)

        store.missingOcrIds = emptySet()
        val retried = scan()
        assertEquals(setOf(shot.id), store.shotIds)
        assertEquals(1, retried.indexedCount)
        assertEquals(0, retried.failedCount)
        assertEquals(mapOf(shot.id to 2), store.analyzeCallsById)
    }

    @Test
    fun limitedAccessQueriesMediaStoreInsteadOfUsingTheFullLibraryCache() {
        val source = mock(GalleryMediaSource::class.java)
        val imageKinds = setOf(MediaKind.Images)
        val allKinds = setOf(MediaKind.Images, MediaKind.Videos)
        val selected = photo("selected")
        val allowed = GallerySnapshot(listOf(selected), emptyList())
        val full = GallerySnapshot(listOf(selected, photo("revoked")), emptyList())
        doReturn(full).`when`(source).cachedGallery(allKinds)
        doReturn(true).`when`(source).isCachedGalleryCurrent(allKinds)
        doReturn(allowed).`when`(source).loadGalleryUncached(imageKinds)

        assertSame(allowed, loadGalleryForScan(source, MediaAccessState(allKinds, isLimited = true)))
        verify(source).loadGalleryUncached(imageKinds)
        verifyNoMoreInteractions(source)
    }

    @Test
    fun fullAccessStillUsesTheCurrentCacheWithoutQueryingMediaStore() {
        val source = mock(GalleryMediaSource::class.java)
        val allKinds = setOf(MediaKind.Images, MediaKind.Videos)
        val snapshot = GallerySnapshot(listOf(photo("cached")), emptyList())
        doReturn(snapshot).`when`(source).cachedGallery(allKinds)
        doReturn(true).`when`(source).isCachedGalleryCurrent(allKinds)

        assertSame(snapshot, loadGalleryForScan(source, MediaAccessState(allKinds, isLimited = false)))
        verify(source).cachedGallery(allKinds)
        verify(source).isCachedGalleryCurrent(allKinds)
        verifyNoMoreInteractions(source)
    }

    @Test
    fun backgroundTimeBudgetSlicesResumeFromSavedProgress(): Unit = runBlocking {
        val photos = listOf(
            photo("a", path = "DCIM/Camera/").copy(sortTimestampMillis = baseTime + 4000),
            photo("b", path = "DCIM/Camera/").copy(sortTimestampMillis = baseTime + 3000),
            photo("c", path = "Download/").copy(sortTimestampMillis = baseTime + 2000),
            photo("d", path = "Download/").copy(sortTimestampMillis = baseTime + 1000)
        )
        val testDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        val fakeNow = AtomicLong(0L)
        val store = FakeUnifiedPhotoStore {
            fakeNow.set(500L)
        }
        val firstSlice = UnifiedScanEngine.runSinglePass(
            mediaItems = photos,
            favorites = emptySet(),
            includePeople = true,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 1,
            store = store,
            timeBudgetMillis = 100L,
            clockMillis = { fakeNow.get() },
            workerDispatcher = testDispatcher,
            awaitPermit = {}
        )
        assertEquals(2, firstSlice.indexedCount)
        assertEquals(2, firstSlice.pendingRemaining)
        assertEquals(mapOf("a" to 1, "b" to 1), store.analyzeCallsById)

        store.analyzeCallsById.clear()
        val resumedSlice = UnifiedScanEngine.runSinglePass(
            mediaItems = photos,
            favorites = emptySet(),
            includePeople = true,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 1,
            store = store,
            timeBudgetMillis = 1_000L,
            clockMillis = { fakeNow.get() },
            workerDispatcher = testDispatcher,
            awaitPermit = {}
        )
        assertEquals(4, resumedSlice.indexedCount)
        assertEquals(0, resumedSlice.pendingRemaining)
        assertEquals(mapOf("c" to 1, "d" to 1), store.analyzeCallsById)
    }

    @Test
    fun buildPrivacyRegionsCombinesFaceBoxesAndSensitiveTextCleanly() {
        val text = LocalTextResult(
            text = "Seat A12\nOTP 918273\nHello",
            lines = listOf(
                LocalTextLine("Seat A12", 0.1f, 0.1f, 0.4f, 0.15f),
                LocalTextLine("Your OTP is 918273", 0.1f, 0.2f, 0.6f, 0.25f)
            ),
            blockCount = 1
        )
        val regions = buildPrivacyRegions(
            text = text,
            faceBoxes = listOf(NormalizedFaceBox(0.25f, 0.25f, 0.55f, 0.55f))
        )
        assertEquals(3, regions.size)
        assertEquals(PrivacyMaskKind.Face, regions[0].kind)
        assertEquals(PrivacyMaskKind.Text, regions[1].kind)
        assertEquals(PrivacyMaskKind.SensitiveText, regions[2].kind)
    }

    @Test
    fun backgroundScanReadiness_flagsOnlyWhenBatteryOrRestrictionBlocksBackground() {
        val batteryOptimized = BackgroundScanReadinessHelper.computeReadiness(
            ignoringBatteryOptimizations = false,
            backgroundRestricted = false,
            notificationsEnabled = true
        )
        assertTrue(batteryOptimized.requiresBackgroundPermissionAction)

        val backgroundRestricted = BackgroundScanReadinessHelper.computeReadiness(
            ignoringBatteryOptimizations = true,
            backgroundRestricted = true,
            notificationsEnabled = true
        )
        assertTrue(backgroundRestricted.requiresBackgroundPermissionAction)

        val exemptWithoutNotifications = BackgroundScanReadinessHelper.computeReadiness(
            ignoringBatteryOptimizations = true,
            backgroundRestricted = false,
            notificationsEnabled = false
        )
        assertFalse(exemptWithoutNotifications.requiresBackgroundPermissionAction)

        val fullyReady = BackgroundScanReadinessHelper.computeReadiness(
            ignoringBatteryOptimizations = true,
            backgroundRestricted = false,
            notificationsEnabled = true
        )
        assertFalse(fullyReady.requiresBackgroundPermissionAction)

        assertEquals(
            "Settings -> Apps -> Auto launch",
            BackgroundScanReadinessHelper.oemAutoLaunchSettingPath(manufacturer = "realme", brand = "realme")
        )
        assertEquals(
            null,
            BackgroundScanReadinessHelper.oemAutoLaunchSettingPath(manufacturer = "Google", brand = "google")
        )
    }

    @Test
    fun stagedPrefetchTracksPreparedAndDiscardedItems(): Unit = runBlocking {
        val photos = listOf(
            photo("p1", path = "DCIM/Camera/"),
            photo("p2", path = "DCIM/Camera/"),
            photo("p3", path = "Download/")
        )
        val prepared = java.util.Collections.synchronizedSet(linkedSetOf<String>())
        val discarded = java.util.Collections.synchronizedSet(linkedSetOf<String>())
        val flushed = java.util.Collections.synchronizedSet(linkedSetOf<String>())
        val stageStore = object : UnifiedPhotoIndexStore {
            override suspend fun loadIndexedSnapshot(
                photos: List<MediaItem>,
                includePeople: Boolean,
                allowNegativePlacesCache: Boolean
            ): UnifiedIndexedState = UnifiedIndexedState()

            override suspend fun prepareForAnalysis(
                item: MediaItem,
                plan: UnifiedItemPlan
            ): PreparedItemInput {
                prepared += item.id
                return PreparedItemInput(item = item, plan = plan, bitmapFailed = item.id == "p3")
            }

            override suspend fun analyzeSinglePass(
                item: MediaItem,
                plan: UnifiedItemPlan,
                slot: Int,
                backgroundMode: Boolean
            ): UnifiedItemOutput = analyzePreparedBatch(
                listOf(PreparedItemInput(item = item, plan = plan)),
                slot = slot,
                backgroundMode = backgroundMode
            ).single()

            override suspend fun analyzePreparedBatch(
                requests: List<PreparedItemInput>,
                slot: Int,
                backgroundMode: Boolean
            ): List<UnifiedItemOutput> {
                if (requests.any { it.item.id == "p2" }) {
                    throw IllegalStateException("Simulated batch failure for p2")
                }
                return requests.map { req ->
                    UnifiedItemOutput(
                        item = req.item,
                        plan = req.plan,
                        bitmapFailed = req.bitmapFailed,
                        textResult = if (req.bitmapFailed) null else LocalTextResult("Doc", emptyList(), 1),
                        ocrAttempted = !req.bitmapFailed,
                        location = PhotoLocationRead.from(if (req.bitmapFailed) PhotoLocation(24.86, 67.01) else null)
                    )
                }
            }

            override fun discardPrepared(prepared: PreparedItemInput) {
                discarded += prepared.item.id
            }

            override suspend fun flushBatch(
                outputs: List<UnifiedItemOutput>,
                allPhotos: List<MediaItem>,
                includePeople: Boolean,
                allowNegativePlacesCache: Boolean,
                rebuildPeopleGroups: Boolean,
                pruneOrphans: Boolean
            ) {
                outputs.forEach { flushed += it.item.id }
            }
        }

        val summary = UnifiedScanEngine.runSinglePass(
            mediaItems = photos,
            favorites = emptySet(),
            includePeople = false,
            allowNegativePlacesCache = true,
            backgroundMode = true,
            parallelism = 2,
            store = stageStore,
            workerDispatcher = null,
            awaitPermit = {}
        )

        assertEquals(3, summary.totalCount)
        assertEquals(1, summary.indexedCount)
        assertEquals(2, summary.failedCount)
        assertEquals(0, summary.pendingRemaining)
        assertEquals(setOf("p1", "p2", "p3"), prepared)
        assertTrue("Expected failed prepared items to be discarded", discarded.contains("p2"))
        assertEquals(setOf("p1", "p3"), flushed)
    }

    private class FakeUnifiedPhotoStore(
        private val failingIds: Set<String> = emptySet(),
        private val beforeFlush: suspend () -> Unit = {},
        private val onAnalyze: () -> Unit = {}
    ) : UnifiedPhotoIndexStore {
        var missingOcrIds = emptySet<String>()
        val docIds = linkedSetOf<String>()
        val shotIds = linkedSetOf<String>()
        val momentIds = linkedSetOf<String>()
        val privateIds = linkedSetOf<String>()
        val peopleIds = linkedSetOf<String>()
        val placeIds = linkedSetOf<String>()
        val analyzeCallsById = linkedMapOf<String, Int>()

        override suspend fun loadIndexedSnapshot(
            photos: List<MediaItem>,
            includePeople: Boolean,
            allowNegativePlacesCache: Boolean
        ): UnifiedIndexedState = UnifiedIndexedState(
            indexedDocIds = docIds.toSet(),
            indexedShotIds = shotIds.toSet(),
            indexedMomentIds = momentIds.toSet(),
            indexedPrivateIds = privateIds.toSet(),
            indexedPeopleIds = if (includePeople) peopleIds.toSet() else emptySet(),
            cachedLocationIds = placeIds.toSet()
        )

        override suspend fun analyzeSinglePass(
            item: MediaItem,
            plan: UnifiedItemPlan,
            slot: Int,
            backgroundMode: Boolean
        ): UnifiedItemOutput {
            onAnalyze()
            synchronized(analyzeCallsById) {
                analyzeCallsById[item.id] = (analyzeCallsById[item.id] ?: 0) + 1
            }
            if (item.id in failingIds) {
                throw IllegalStateException("Simulated decode failure for ${item.id}")
            }
            val needsOcr = plan.needDocumentOcr || plan.needScreenshotOcr || plan.needPrivateRegions
            val text = if (needsOcr && item.id !in missingOcrIds) LocalTextResult("Sample text", emptyList(), 1) else null
            return UnifiedItemOutput(
                item = item,
                plan = plan,
                textResult = text,
                ocrAttempted = text != null,
                memoryEvidence = if (plan.needMomentEvidence) MemoryEvidence(MemoryTheme.Outdoors, 0.9f, 42L) else null,
                privateRegions = if (plan.needPrivateRegions) emptyList() else null,
                peoplePhoto = if (plan.needPeopleFaces) IndexedPhoto("fp-${item.id}", emptyList()) else null,
                location = if (plan.needPlacesExif) PhotoLocationRead.from(null) else null
            )
        }

        override suspend fun flushBatch(
            outputs: List<UnifiedItemOutput>,
            allPhotos: List<MediaItem>,
            includePeople: Boolean,
            allowNegativePlacesCache: Boolean,
            rebuildPeopleGroups: Boolean,
            pruneOrphans: Boolean
        ) {
            beforeFlush()
            outputs.forEach { output ->
                val id = output.item.id
                if (output.plan.docNonCandidateNegative || (output.plan.needDocumentOcr && output.ocrAttempted)) docIds += id
                if (output.plan.needScreenshotOcr && output.textResult != null) shotIds += id
                if (output.plan.needMomentEvidence && output.memoryEvidence != null) momentIds += id
                if (output.plan.needPrivateRegions && output.privateRegions != null) privateIds += id
                if (output.plan.needPeopleFaces && output.peoplePhoto != null) peopleIds += id
                if (output.plan.needPlacesExif) placeIds += id
            }
        }
    }
}
