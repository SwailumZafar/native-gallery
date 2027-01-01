package com.example.nativegallery.ui

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.nativegallery.data.GalleryMediaSource
import com.example.nativegallery.data.GallerySnapshot
import com.example.nativegallery.data.MediaAccessState
import com.example.nativegallery.data.MediaKind
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.model.RecentlyDeletedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Provider fixtures only: these tests never change the phone's real media. */
@RunWith(AndroidJUnit4::class)
class GalleryMutationRefreshTest {
    @Test fun trashLoadsEvenWhenTheActiveLibraryIsCurrentAndReconcilesAfterWrites(): Unit = runBlocking {
        val source = Source(snapshot("one", "two")).apply { cacheCurrent = true }
        val entry = RecentlyDeletedMedia(source.next.mediaItems.first(), System.currentTimeMillis())
        source.trash = listOf(entry)
        val model = withContext(Dispatchers.Main) { GalleryMediaViewModel(source, access) }
        try {
            eventually { model.uiState.value.trashedMedia == listOf(entry) }
            assertTrue(model.uiState.value.hasTrashSnapshot)
            withContext(Dispatchers.Main) { model.onRecentlyDeletedOpened() }
            assertEquals(listOf(entry), model.uiState.value.trashedMedia)
            source.failTrash = true
            withContext(Dispatchers.Main) { model.requestTrashedRefresh() }
            eventually { model.uiState.value.trashLoadFailed }
            assertEquals(listOf(entry), model.uiState.value.trashedMedia)
            source.failTrash = false
            val gate = CountDownLatch(1)
            source.fullGate.set(gate)
            try {
                withContext(Dispatchers.Main) {
                    model.beginAppMediaStoreWrite()
                    source.trash = emptyList()
                    model.finishAppMediaStoreWrite()
                }
                eventually { model.uiState.value.trashedMedia.isEmpty() && !model.uiState.value.trashLoading }
                assertFalse(model.uiState.value.trashLoadFailed)
                eventually { source.fullBlocked.get() == 1 }
                source.trash = listOf(entry)
                withContext(Dispatchers.Main) { model.requestTrashedRefresh() }
                eventually { model.uiState.value.trashedMedia == listOf(entry) }
            } finally { gate.countDown() }
        } finally { withContext(Dispatchers.Main) { model.viewModelScope.cancel() } }
    }

    @Test fun pullReconcilesOlderDeletionsAndReportsFailures(): Unit = runBlocking {
        val ids = (1..90).map { "video-$it" }
        val source = Source(snapshot(*ids.toTypedArray()))
        val model = withContext(Dispatchers.Main) { GalleryMediaViewModel(source, access) }
        try {
            eventually { model.uiState.value.initialSyncComplete }
            source.next = snapshot(*ids.dropLast(1).toTypedArray())
            assertTrue(withContext(Dispatchers.Main) { model.refreshFromPull() })
            assertSame(source.next, model.uiState.value.snapshot)
            assertEquals(0, source.pageQueries.get())
            source.failuresRemaining.set(1)
            assertFalse(withContext(Dispatchers.Main) { model.refreshFromPull() })
            assertSame(source.next, model.uiState.value.snapshot)
        } finally { withContext(Dispatchers.Main) { model.viewModelScope.cancel() } }
    }

    @Test fun newArrivalsPublishBeforeASlowFullReconciliation():Unit = runBlocking {
        val original=snapshot("old-photo")
        val source=Source(original)
        val model=withContext(Dispatchers.Main) {GalleryMediaViewModel(source,access)}
        val gate=CountDownLatch(1)
        try {
            eventually {model.uiState.value.initialSyncComplete}
            source.next=snapshot("new-photo","old-photo")
            source.fullGate.set(gate)
            val start=android.os.SystemClock.elapsedRealtime()
            withContext(Dispatchers.Main) {model.onMediaStoreChanged()}
            withTimeout(750) {while(model.uiState.value.snapshot?.mediaItems?.firstOrNull()?.id!="new-photo") delay(5)}
            assertEquals(1L,gate.count)
            assertTrue(source.pageQueries.get()>0)
            android.util.Log.i("GalleryArrivalCheck","Recent photo published in ${android.os.SystemClock.elapsedRealtime()-start} ms before full reconciliation")
        } finally {gate.countDown();withContext(Dispatchers.Main) {model.viewModelScope.cancel()}}
    }
    @Test fun aStaleFullQueryCannotBlinkANewlyPublishedArrivalAway():Unit = runBlocking {
        val original=snapshot("old-photo")
        val source=Source(original)
        val model=withContext(Dispatchers.Main) {GalleryMediaViewModel(source,access)}
        val gate=CountDownLatch(1)
        try {
            eventually {model.uiState.value.initialSyncComplete}
            delay(80)
            source.fullGate.set(gate)
            withContext(Dispatchers.Main) {model.requestFullRefresh()}
            eventually {source.fullBlocked.get()>0}
            source.next=snapshot("new-photo","old-photo")
            withContext(Dispatchers.Main) {model.onMediaStoreChanged()}
            withTimeout(750) {while(model.uiState.value.snapshot?.mediaItems?.firstOrNull()?.id!="new-photo") delay(5)}
            gate.countDown()
            repeat(60) {assertEquals("new-photo",model.uiState.value.snapshot?.mediaItems?.firstOrNull()?.id);delay(10)}
        } finally {gate.countDown();withContext(Dispatchers.Main) {model.viewModelScope.cancel()}}
    }
    @Test fun warmReopeningPublishesArrivalsBeforeItsFullCatalogueFinishes():Unit=runBlocking {
        val source=Source(snapshot("old-photo"))
        val model=withContext(Dispatchers.Main) {GalleryMediaViewModel(source,access)}
        val gate=CountDownLatch(1)
        try {
            eventually {model.uiState.value.initialSyncComplete}
            delay(100)
            source.next=snapshot("new-photo","old-photo")
            source.fullGate.set(gate)
            withContext(Dispatchers.Main) {model.requestFullRefresh()}
            withTimeout(750) {while(model.uiState.value.snapshot?.mediaItems?.firstOrNull()?.id!="new-photo") delay(5)}
            assertEquals(1L,gate.count)
        }finally {gate.countDown();withContext(Dispatchers.Main) {model.viewModelScope.cancel()}}
    }
    @Test fun repeatedProviderEventsDoNotCancelEveryArrivalBeforePublication():Unit=runBlocking {
        val source=Source(snapshot("old-photo"))
        val model=withContext(Dispatchers.Main) {GalleryMediaViewModel(source,access)}
        try {
            eventually {model.uiState.value.initialSyncComplete}
            source.next=snapshot("new-photo","old-photo")
            val notifications=launch {repeat(100) {withContext(Dispatchers.Main) {model.onMediaStoreChanged()};delay(10)}}
            withTimeout(650) {while(model.uiState.value.snapshot?.mediaItems?.firstOrNull()?.id!="new-photo") delay(5)}
            assertTrue("Arrivals must be published before the provider stops sending metadata events",notifications.isActive)
            notifications.cancelAndJoin()
        }finally {withContext(Dispatchers.Main) {model.viewModelScope.cancel()}}
    }
    @Test fun aBatchKeepsItsStableSnapshotAndReconcilesOnceAfterTheOutermostWrite() = runBlocking {
        val original = snapshot("existing-video")
        val source = Source(original)
        val model = withContext(Dispatchers.Main) { GalleryMediaViewModel(source, access) }
        try {
            eventually { model.uiState.value.initialSyncComplete }
            assertEquals(1, source.fullQueries.get())
            withContext(Dispatchers.Main) {
                model.beginAppMediaStoreWrite()
                model.beginAppMediaStoreWrite()
                repeat(80) { model.onMediaStoreChanged() }
            }
            source.next = snapshot("existing-video", "restored-older-video")
            delay(300)
            assertSame(original, model.uiState.value.snapshot)
            assertEquals(1, source.fullQueries.get())
            withContext(Dispatchers.Main) { model.finishAppMediaStoreWrite() }
            delay(250)
            assertEquals(1, source.fullQueries.get())
            withContext(Dispatchers.Main) { model.finishAppMediaStoreWrite() }
            eventually { model.uiState.value.snapshot === source.next }
            assertEquals(2, source.fullQueries.get())
            assertEquals(0, source.pageQueries.get())
            assertEquals(2, model.uiState.value.snapshot?.albums?.single()?.itemCount)
        } finally { withContext(Dispatchers.Main) { model.viewModelScope.cancel() } }
    }

    @Test fun providerFailureRetainsTheLibraryUntilTheRetrySucceeds() = runBlocking {
        val original = snapshot("unchanged-video")
        val source = Source(original)
        val model = withContext(Dispatchers.Main) { GalleryMediaViewModel(source, access) }
        try {
            eventually { model.uiState.value.initialSyncComplete }
            source.failuresRemaining.set(1)
            source.next = snapshot("unchanged-video", "restored-photo")
            withContext(Dispatchers.Main) {
                model.beginAppMediaStoreWrite()
                model.finishAppMediaStoreWrite()
            }
            eventually { source.fullQueries.get() == 2 }
            assertSame(original, model.uiState.value.snapshot)
            eventually { model.uiState.value.snapshot === source.next }
            assertEquals(3, source.fullQueries.get())
            assertTrue(model.uiState.value.initialSyncComplete)
        } finally { withContext(Dispatchers.Main) { model.viewModelScope.cancel() } }
    }

    private suspend fun eventually(condition: () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(10)
    }

    private class Source(private val cached: GallerySnapshot) : GalleryMediaSource {
        @Volatile var next = cached
        val fullQueries = AtomicInteger()
        val pageQueries = AtomicInteger()
        val failuresRemaining = AtomicInteger()
        val fullGate=AtomicReference<CountDownLatch?>(null)
        val fullBlocked=AtomicInteger()
        override fun cachedGallery(mediaKinds: Set<MediaKind>) = cached
        override fun loadGallery(mediaKinds: Set<MediaKind>): GallerySnapshot {
            fullQueries.incrementAndGet()
            if (failuresRemaining.getAndSet(0) > 0) error("Provider is committing a media batch")
            val captured=next
            fullGate.getAndSet(null)?.let {fullBlocked.incrementAndGet();check(it.await(5,TimeUnit.SECONDS))}
            return captured
        }
        override fun loadGalleryPage(mediaKinds: Set<MediaKind>, limit: Int, offset: Int): GallerySnapshot {
            pageQueries.incrementAndGet()
            return next
        }
        override fun mergeLatestPage(mediaKinds: Set<MediaKind>, baseSnapshot: GallerySnapshot?, latestPage: GallerySnapshot) = latestPage
        @Volatile var cacheCurrent = false
        @Volatile var trash = emptyList<RecentlyDeletedMedia>()
        @Volatile var failTrash = false
        override fun isCachedGalleryCurrent(mediaKinds: Set<MediaKind>) = cacheCurrent
        override fun loadTrashedMedia(mediaKinds: Set<MediaKind>): List<RecentlyDeletedMedia> {
            check(!failTrash)
            return trash
        }
    }

    private fun snapshot(vararg ids: String): GallerySnapshot {
        val media = ids.map { MediaItem(it, "camera", MediaType.Video, it, "Today", isVideo = true) }
        return GallerySnapshot(media, listOf(Album("camera", "Camera", media.size, ids.toList(),
            hasVideoBadge = true, coverMediaItem = media.first())))
    }

    private val access = MediaAccessState(setOf(MediaKind.Images, MediaKind.Videos), false)
}
