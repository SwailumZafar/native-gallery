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
    private data class Sample(val uri: Uri, val bucket: String, val mime: String)

    @Test fun freshPostersAndPlaybackWorkAcrossAlbumsAndContainers() { runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realLibraryVideoChecks") == "true")
        TestScreenAwake.enable()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val base = instrumentation.targetContext
        val all = mutableListOf<Sample>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        base.contentResolver.query(collection, arrayOf("_id", "bucket_display_name", "mime_type"), null, null, "date_modified DESC")?.use { cursor ->
            while (cursor.moveToNext()) all += Sample(ContentUris.withAppendedId(collection, cursor.getLong(0)), cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty())
        }
        val distinct = all.distinctBy { it.bucket to it.mime }
        val preferred = distinct.filter { it.bucket.equals("Songs 1", true) || it.bucket.equals("NightCore", true) }
        val samples = (preferred + distinct.filterNot { it in preferred }).take(8)
        assumeTrue(samples.isNotEmpty())
        val root = File(base.cacheDir, "video-library-check-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = root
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
                            thumbnailSize = 384, isVideo = true, cacheRevision = revision, animatedPlaceholder = false) }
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
                val rendered = CompletableDeferred<Long>()
                val playStart = SystemClock.elapsedRealtime()
                var lease: GalleryVideoPlayerStore.Lease? = null
                val listener = object : Player.Listener {
                    override fun onRenderedFirstFrame() { rendered.complete(SystemClock.elapsedRealtime() - playStart) }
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
                    Log.i("LibraryVideoCheck", "sample=$index mime=${sample.mime} freshPosterMs=$posterMs firstFrameMs=$playMs")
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
