package com.example.nativegallery.ui

import android.content.ContentUris
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.TextureView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.player.GalleryVideoPlayerStore
import com.example.nativegallery.ui.components.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in physical-library sampling; only temporary cache entries are written. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LibraryVideoLoadingTest {
    @get:Rule val rule = createComposeRule()
    private data class Sample(val uri: Uri, val bucket: String, val mime: String, val missingMetadata: Boolean,
        val revision: String)

    @Test fun freshPostersAndPlaybackWorkAcrossAlbumsAndContainers() { runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realLibraryVideoChecks") == "true")
        TestScreenAwake.enable()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val base = instrumentation.targetContext
        val all = mutableListOf<Sample>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        base.contentResolver.query(collection, arrayOf("_id", "bucket_display_name", "mime_type", "duration", "width", "height", "_size", "date_modified"),
            "_size > 0", null, "date_modified DESC, _id DESC")?.use { cursor ->
            while (cursor.moveToNext()) all += Sample(ContentUris.withAppendedId(collection, cursor.getLong(0)),
                cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty(),
                cursor.getLong(3) <= 0 && (cursor.getInt(4) <= 0 || cursor.getInt(5) <= 0),
                "${cursor.getLong(6)}:${cursor.getLong(7).coerceAtLeast(0L) * 1000L}")
        }
        val distinct = all.distinctBy { it.bucket to it.mime }
        val preferred = distinct.filter { it.bucket.equals("Songs 1", true) || it.bucket.equals("NightCore", true) }
        val samples = if (InstrumentationRegistry.getArguments().getString("includeMissingMetadata") == "true") {
            val album = InstrumentationRegistry.getArguments().getString("sampleAlbum")
            val groups = all.filter { album == null || it.bucket.equals(album, true) }
                .groupBy { it.mime to it.missingMetadata }
            (0..2).flatMap { index -> groups.values.mapNotNull { it.getOrNull(index) } }
        } else (preferred + distinct.filterNot { it in preferred }).take(8)
        assumeTrue(samples.isNotEmpty())
        // Count matching real cache entries without reading their contents. The
        // timed cold and disk checks below continue to use an isolated cache.
        val album = InstrumentationRegistry.getArguments().getString("sampleAlbum")
        val incomplete = all.filter { it.missingMetadata && (album == null || it.bucket.equals(album, true)) }
        val saved = incomplete.count {
            val id = thumbnailCacheIdentityUri(it.uri, true, it.revision)
            ThumbnailDiskCache.contains(base, ThumbnailMemoryCache.key(id, 384))
        }
        instrumentation.sendStatus(0, android.os.Bundle().apply {
            putString("stream", "\nmissingMetadata=${incomplete.size} saved384=$saved\n")
        })
        if (InstrumentationRegistry.getArguments().getString("inspectSavedPostersOnly") == "true") {
            // Exercise the real lookup, including other-size recovery posters. Never
            // decode a video on a miss. Report only group counts and read timings.
            val groups = all.filter { if (album == null) it.missingMetadata else it.bucket.equals(album, true) }
                .groupBy { it.missingMetadata }
            for ((missing, rows) in groups) {
                val times = rows.mapNotNull { row ->
                    val started = SystemClock.elapsedRealtimeNanos()
                    val poster = loadPersistedThumbnail(base, row.uri, 384, ImageLoadQuality.Thumbnail,
                        true, row.revision) ?: return@mapNotNull null
                    assertTrue(poster.width > 0 && poster.height > 0)
                    (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
                }.sorted()
                fun percentile(fraction: Double) = times.getOrNull(((times.size - 1) * fraction).toInt())
                val summary = "missing=$missing hits=${times.size}/${rows.size} " +
                    "p50Ms=${percentile(.50)} p95Ms=${percentile(.95)} maxMs=${times.lastOrNull()}"
                instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", "\n$summary\n") })
            }
            return@runBlocking
        }
        val root = File(base.cacheDir, "video-library-check-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = root
            override fun getNoBackupFilesDir(): File = root
        }
        var selected by mutableStateOf<Sample?>(null)
        var texture: TextureView? = null
        val models = ViewModelStore()
        val players = GalleryVideoPlayerStore()
        instrumentation.runOnMainSync { models.put("player", players) }
        val revision = "test-${root.name}"
        try {
            rule.setContent {
                CompositionLocalProvider(LocalContext provides context) {
                    Column {
                        VideoThumbnailDecoderHost()
                        selected?.let { sample -> GalleryImage(null, sample.uri, "Library poster", Modifier.size(100.dp),
                            thumbnailSize = 384, isVideo = true, cacheRevision = revision, animatedPlaceholder = false,
                            preferMedia3 = sample.missingMetadata) }
                        AndroidView(factory = { TextureView(it).also { view -> texture = view } }, modifier = Modifier.size(160.dp, 100.dp))
                    }
                }
            }
            rule.waitUntil(5_000) { texture?.isAvailable == true }
            GalleryImageWorkScheduler.setNavigationMoving(false)
            for ((index, sample) in samples.withIndex()) {
                VideoThumbnailDecoder.setInteractionBlocked(false)
                val posterStart = SystemClock.elapsedRealtime()
                rule.runOnUiThread { selected = sample }
                rule.waitUntil(15_000) { DisplayedBitmapCache.get(sample.uri) != null }
                val posterMs = SystemClock.elapsedRealtime() - posterStart
                VideoThumbnailDecoder.setInteractionBlocked(true)
                val identity = thumbnailCacheIdentityUri(sample.uri, true, revision)
                val cacheKey = ThumbnailMemoryCache.key(identity, 384)
                rule.waitUntil(5_000) { ThumbnailDiskCache.contains(context, cacheKey) }
                ThumbnailMemoryCache.remove(cacheKey)
                val readStart = SystemClock.elapsedRealtime()
                val diskHit = loadPersistedThumbnail(context, sample.uri, 384, ImageLoadQuality.Thumbnail, true, revision)
                val diskMs = SystemClock.elapsedRealtime() - readStart
                assertNotNull("Poster must survive memory eviction with decoding paused", diskHit)
                val recovered = RecoveredVideoPosters.load(context, identity)
                val backend = recovered?.backend?.name ?: "unrecorded"
                recovered?.bitmap?.recycle()
                val rendered = CompletableDeferred<Long>()
                val moving = CompletableDeferred<Long>()
                val checkMotion = InstrumentationRegistry.getArguments().getString("checkPlaybackMotion") == "true"
                val playStart = SystemClock.elapsedRealtime()
                var lease: GalleryVideoPlayerStore.Lease? = null
                val listener = object : Player.Listener {
                    override fun onRenderedFirstFrame() { rendered.complete(SystemClock.elapsedRealtime() - playStart) }
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) moving.complete(SystemClock.elapsedRealtime() - playStart)
                    }
                    override fun onPlayerError(error: PlaybackException) { rendered.completeExceptionally(error) }
                }
                try {
                    instrumentation.runOnMainSync {
                        lease = players.acquire(base).also { acquired -> acquired.player.apply {
                            addListener(listener)
                            volume = 0f
                            setVideoTextureView(texture)
                            setMediaItem(MediaItem.fromUri(sample.uri))
                            prepare()
                            playWhenReady = true
                        } }
                    }
                    val playMs = withTimeout(8_000) { rendered.await() }
                    val progress = if (checkMotion) {
                        val playingMs = withTimeout(3_000) { moving.await() }
                        val started = SystemClock.elapsedRealtime()
                        var position = 0L
                        var frames = 0
                        var dropped = 0
                        // Playing may be reported before the audio clock begins to advance.
                        // Measure that gap too, and keep the individual counters on failure.
                        do {
                            delay(100)
                            instrumentation.runOnMainSync {
                                val player = requireNotNull(lease).player
                                position = player.currentPosition
                                player.videoDecoderCounters?.let { counters ->
                                    counters.ensureUpdated()
                                    frames = counters.renderedOutputBufferCount
                                    dropped = counters.droppedBufferCount
                                }
                            }
                        } while ((position < 250 || frames < 2) && SystemClock.elapsedRealtime() - started < 2_000)
                        val counters = " playingMs=$playingMs positionMs=$position rendered=$frames dropped=$dropped" +
                            " observedAtMs=${SystemClock.elapsedRealtime() - playStart}"
                        assertTrue("Playback stalled (sample $index)$counters", position > 0L && frames > 1)
                        counters
                    } else ""
                    val result = "sample=$index mime=${sample.mime} missing=${sample.missingMetadata} " +
                        "freshPosterMs=$posterMs firstFrameMs=$playMs diskMs=$diskMs$progress posterBackend=$backend"
                    Log.i("LibraryVideoCheck", result)
                    instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", "\n$result\n") })
                    assertTrue("Local first frame should arrive within two seconds (sample $index)", playMs < 2_000)
                } finally {
                    instrumentation.runOnMainSync { lease?.player?.apply { removeListener(listener); stop(); clearVideoTextureView(texture) } }
                }
                rule.runOnUiThread { selected = null }
                rule.waitForIdle()
            }
            Log.i("LibraryVideoCheck", "PASS samples=${samples.size} albums=${samples.map { it.bucket }.distinct().size} formats=${samples.map { it.mime }.distinct().size}")
        } finally {
            VideoThumbnailDecoder.setInteractionBlocked(true)
            instrumentation.runOnMainSync { models.clear() }
            root.deleteRecursively()
        }
    } }
}
