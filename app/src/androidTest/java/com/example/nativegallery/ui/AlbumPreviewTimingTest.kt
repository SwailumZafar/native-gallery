package com.example.nativegallery.ui

import android.content.ContentUris
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.components.GalleryImageWorkScheduler
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.ImageLoadQuality
import com.example.nativegallery.ui.components.gridPreviewSize
import com.example.nativegallery.ui.components.gridVideoThumbnailSize
import com.example.nativegallery.ui.components.loadPersistedThumbnail
import com.example.nativegallery.ui.components.mediaThumbnailCacheRevision
import com.example.nativegallery.data.GallerySettingsRepository
import com.example.nativegallery.ui.components.loadAlbumEntryThumbnail
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.components.preferMedia3Poster
import com.example.nativegallery.ui.components.readOpeningVideoDurationMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Opt-in device probe (-e previewAlbum <bucket>). Report only counts and latency.
 * Keep private probe files separate from Gallery's caches. Never display
 * media or write to MediaStore. */
class AlbumPreviewTimingTest {
    @Test fun firstViewportBeforeTheMotionGateOpens() {
        val album = InstrumentationRegistry.getArguments().getString("previewAlbum").orEmpty()
        assumeTrue(album.isNotBlank())
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val bypass = InstrumentationRegistry.getArguments().getString("skipPosterReads") == "true"
        val oldest = InstrumentationRegistry.getArguments().getString("previewOldest") == "true"
        val isolatedCache = File(target.cacheDir, "album-preview-probe-${System.nanoTime()}")
        // Android's own provider can still supply an existing poster.
        val context = if (bypass) object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = isolatedCache
            override fun getNoBackupFilesDir(): File = isolatedCache
        } else target
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val items = mutableListOf<MediaItem>()
        context.contentResolver.query(collection,
            arrayOf("_id", "_size", "date_modified", "duration", "width", "height", "mime_type"),
            "bucket_display_name = ? COLLATE NOCASE", arrayOf(album),
            if (oldest) "date_modified ASC" else "date_modified DESC")?.use { rows ->
            while (items.size < 36 && rows.moveToNext()) {
                val id = rows.getLong(0)
                items += MediaItem("video-$id", "probe", MediaType.Video, "", "",
                    contentUri = ContentUris.withAppendedId(collection, id), isVideo = true,
                    fileSizeBytes = rows.getLong(1), dateModifiedMillis = rows.getLong(2) * 1000L,
                    durationMillis = rows.getLong(3), width = rows.getInt(4), height = rows.getInt(5),
                    mimeType = rows.getString(6))
            }
        }
        assertTrue("No public videos in the requested sample", items.isNotEmpty())
        if (bypass) assertTrue("Run the probe in a new process", items.none {
            ThumbnailMemoryCache.getNearest(requireNotNull(mediaThumbnailCacheUri(it)), 384) != null
        })
        try {
            GalleryImageWorkScheduler.setNavigationMoving(true)
            runBlocking(Dispatchers.IO) {
                val start = SystemClock.elapsedRealtime()
                val times = items.map { item -> async {
                    val image = loadAlbumEntryThumbnail(context, item)
                    if (image == null) null else SystemClock.elapsedRealtime() - start
                } }
                val durations = items.map { item -> async {
                    (item.durationMillis ?: 0L) > 0L || readOpeningVideoDurationMillis(context, item) != null
                } }
                val results = times.awaitAll()
                val ready = results.filterNotNull().sorted()
                val (recovery, regular) = items.indices.partition { preferMedia3Poster(items[it]) }
                val recoveryReady = recovery.count { results[it] != null }
                val labels = durations.awaitAll().count { it }
                val labelsCheckedMs = SystemClock.elapsedRealtime() - start
                val warmStart = SystemClock.elapsedRealtime()
                val warm = items.count {
                    ThumbnailMemoryCache.getNearest(requireNotNull(mediaThumbnailCacheUri(it)), 384) != null
                }
                val warmMs = SystemClock.elapsedRealtime() - warmStart
                // Exercise the same entry loader a second time. A memory lookup
                // alone omits dispatch and thumbnail-size selection on a reopen.
                val reopenStart = SystemClock.elapsedRealtime()
                val reopenedCount = items.map { item ->
                    async { loadAlbumEntryThumbnail(context, item) != null }
                }.awaitAll().count { it }
                val reopenMs = SystemClock.elapsedRealtime() - reopenStart
                fun lastReady(indices: List<Int>) = indices.mapNotNull { results[it] }.maxOrNull()
                android.util.Log.i("AlbumPreviewTiming", "bypass=$bypass sample=${items.size} ready=${ready.size} " +
                    "by100ms=${ready.count { it <= 100 }} by280ms=${ready.count { it <= 280 }} " +
                    "by400ms=${ready.count { it <= 400 }} lastMs=${ready.lastOrNull()} " +
                    "labels=$labels warm=$warm warmMs=$warmMs recovery=$recoveryReady/${recovery.size} " +
                    "firstMs=${ready.firstOrNull()} medianMs=${ready.getOrNull((ready.size - 1) / 2)} " +
                    "regularLastMs=${lastReady(regular)} recoveryLastMs=${lastReady(recovery)} " +
                    "labelsCheckedMs=$labelsCheckedMs reopened=$reopenedCount reopenMs=$reopenMs oldest=$oldest")
                assertTrue("At least one poster should resolve before handoff", ready.isNotEmpty())
                assertTrue("Opening previews must survive handoff", warm >= ready.size)
                if (!bypass) {
                    // Check actual disk-resident size pairs after the timed pass.
                    // Compare bitmap identity only. No media, paths or IDs leave the phone.
                    val metrics = target.resources.displayMetrics
                    val columns = GallerySettingsRepository(target).initialSettings().gridDensity.albumDetailColumns
                    val edge = ((metrics.widthPixels - metrics.density * (16 + columns - 1)) / columns).toInt()
                    val detail = gridVideoThumbnailSize(edge, edge, 384)
                    var pairs = 0
                    var retained = 0
                    for (item in items) {
                        if (preferMedia3Poster(item) || detail <= 384) continue
                        val identity = requireNotNull(mediaThumbnailCacheUri(item))
                        val small = ThumbnailMemoryCache.get(ThumbnailMemoryCache.key(identity, 384)) ?: continue
                        val sharp = loadPersistedThumbnail(target, requireNotNull(item.contentUri), detail,
                            ImageLoadQuality.Thumbnail, true, mediaThumbnailCacheRevision(item)) ?: continue
                        if (small === sharp) continue
                        pairs++
                        val reopened = loadAlbumEntryThumbnail(target, item)
                        val live = ThumbnailMemoryCache.get(ThumbnailMemoryCache.key(identity, gridPreviewSize(item, identity)))
                        if (reopened === sharp && live === sharp) retained++
                    }
                    android.util.Log.i("AlbumPreviewTiming", "sharpOnReopen=$retained/$pairs target=$detail")
                    assertTrue("Returning rows must use the settled poster", pairs == retained)
                }
            }
        } finally {
            GalleryImageWorkScheduler.setNavigationMoving(false)
            if (bypass) runBlocking {
                com.example.nativegallery.ui.components.ThumbnailDiskCache.awaitPendingWrites()
                isolatedCache.deleteRecursively()
            }
        }
    }
}
