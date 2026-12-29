package com.example.nativegallery.ui

import android.graphics.Color
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.nativegallery.ui.components.GalleryImage
import com.example.nativegallery.ui.components.RecoveredVideoPosters
import com.example.nativegallery.ui.components.VideoPosterBackend
import com.example.nativegallery.ui.components.DisplayedBitmapCache
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.thumbnailCacheIdentityUri
import com.example.nativegallery.ui.components.gridVideoThumbnailSize
import com.example.nativegallery.ui.components.rememberGridVideoThumbnailSize
import com.example.nativegallery.ui.components.LocalGridScrolling
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.ui.components.VideoThumbnailDecoder
import com.example.nativegallery.ui.components.VideoThumbnailDecoderHost
import com.example.nativegallery.ui.components.GalleryImageWorkScheduler
import com.example.nativegallery.ui.components.ThumbnailLoadCoordinator
import com.example.nativegallery.ui.components.ThumbnailDiskCache
import com.example.nativegallery.ui.components.recoveryCandidates
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class VideoThumbnailWorkerTest {
    @get:Rule val composeRule = createComposeRule()
    @Before fun keepAwake() = TestScreenAwake.enable()

    @Test fun onlyAnIdleRowWithTheCorrectRevisionCanSkipThePosterDelay() {
        val uri = Uri.parse("content://test/ready-${System.nanoTime()}")
        val revision = mutableStateOf("first")
        val moving = mutableStateOf(true)
        val target = gridVideoThumbnailSize(320, 320, 384)
        val key = ThumbnailMemoryCache.key(thumbnailCacheIdentityUri(uri, true, "first"), target)
        ThumbnailMemoryCache.put(key, Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))
        var size = 0
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalGridScrolling provides moving) {
                    size = rememberGridVideoThumbnailSize(uri, revision.value, 320, 320, 384)
                }
            }
            fun checkAfter(ms: Long, expected: Int) {
                composeRule.mainClock.advanceTimeBy(ms)
                composeRule.runOnIdle { org.junit.Assert.assertEquals(expected, size) }
            }
            checkAfter(240, 384)
            composeRule.runOnIdle { moving.value = false }
            checkAfter(64, target)
            composeRule.runOnIdle { revision.value = "replacement" }
            checkAfter(64, 384)
            checkAfter(240, target)
        } finally {
            composeRule.mainClock.autoAdvance = true
            ThumbnailMemoryCache.remove(key)
        }
    }

    @Test fun openingCanvasAndGridShareOneDiskDecode(): Unit = runBlocking {
        val key = ThumbnailMemoryCache.key(Uri.parse("content://test/shared-${System.nanoTime()}"), 384)
        val reads = AtomicInteger()
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            val results = List(8) {
                async {
                    ThumbnailLoadCoordinator.readDisk(key) {
                        reads.incrementAndGet()
                        kotlinx.coroutines.yield()
                        ThumbnailMemoryCache.put(key, bitmap)
                        bitmap
                    }
                }
            }.awaitAll()
            assertTrue(results.all { it === bitmap })
            org.junit.Assert.assertEquals(1, reads.get())
        } finally {
            ThumbnailMemoryCache.remove(key)
            bitmap.recycle()
        }
    }

    @Test fun idleWarmupOnlyVisitsDistinctIncompletePublicClipsAndBoundsWork() {
        val clips = (1..100).map { id ->
            MediaItem("$id", "a", MediaType.Video, "clip", "", isVideo = true,
                contentUri = Uri.parse("content://media/external/video/media/$id"))
        }
        val first = clips.first()
        val excluded = listOf(
            first.copy(contentUri = Uri.parse("content://example.vault/a")),
            first.copy(contentUri = null),
            first.copy(previewUri = first.contentUri),
            first.copy(durationMillis = 10_000),
            first.copy(fileSizeBytes = 0),
            first.copy(isVideo = false)
        )
        assertTrue(recoveryCandidates(excluded).isEmpty())
        assertTrue(recoveryCandidates(excluded + first + clips) == clips.take(96))
    }

    @Test fun fallbackDecodingUsesItsOwnLooperAndCopiesTheActualVideoFrame(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val video = File.createTempFile("thumbnail-worker-", ".mp4", context.cacheDir)
        instrumentation.context.assets.open("thumbnail-red.mp4").use { input ->
            video.outputStream().use(input::copyTo)
        }
        try {
            composeRule.setContent { VideoThumbnailDecoderHost() }
            composeRule.waitForIdle()
            assertNotSame(Looper.getMainLooper(), VideoThumbnailDecoder.applicationLooper)
            VideoThumbnailDecoder.setInteractionBlocked(false)
            val frame = withTimeout(15_000) { VideoThumbnailDecoder.decode(context, Uri.fromFile(video), 64) }
            assertNotNull("Worker decoder must capture a frame", frame)
            requireNotNull(frame)
            val pixel = frame.getPixel(frame.width / 2, frame.height / 2)
            assertTrue("Captured frame must match the red fixture", Color.red(pixel) > 160 && Color.green(pixel) < 80)
            frame.recycle()
        } finally {
            VideoThumbnailDecoder.setInteractionBlocked(true)
            video.delete()
        }
    }

    @Test fun recoveredPosterLoadsAtAnotherSizeWithoutReopeningTheVideo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = Uri.parse("content://unavailable-video/recovered-${System.nanoTime()}")
        val identity = thumbnailCacheIdentityUri(uri, true, "revision-one")
        val poster = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val workers = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val occupied = AtomicInteger()
        try {
            RecoveredVideoPosters.save(context, identity, VideoPosterBackend.Media3, poster)
            composeRule.waitUntil(5_000) {
                RecoveredVideoPosters.load(context, identity)?.let { it.bitmap.recycle(); true } == true
            }
            assertNull(RecoveredVideoPosters.load(context, thumbnailCacheIdentityUri(uri, true, "revision-two")))
            ThumbnailDiskCache.remove(context, "recovered-video-v1:Media3:$identity")
            RecoveredVideoPosters.save(context, identity, VideoPosterBackend.Media3, poster)
            composeRule.waitUntil(5_000) {
                RecoveredVideoPosters.load(context, identity)?.let { it.bitmap.recycle(); true } == true
            }
            VideoThumbnailDecoder.setInteractionBlocked(true)
            repeat(4) { index -> workers.launch {
                ThumbnailLoadCoordinator.load("busy-decoder-${uri.lastPathSegment}-$index") {
                    occupied.incrementAndGet()
                    awaitCancellation()
                }
            } }
            composeRule.waitUntil(5_000) { occupied.get() == 4 }
            GalleryImageWorkScheduler.setNavigationMoving(true)
            composeRule.setContent {
                GalleryImage(null, uri, "Recovered poster", Modifier.size(80.dp), thumbnailSize = 640,
                    isVideo = true, cacheRevision = "revision-one", animatedPlaceholder = false, cachedOnly = true)
            }
            composeRule.waitUntil(5_000) { DisplayedBitmapCache.get(uri) != null }
            val displayed = requireNotNull(DisplayedBitmapCache.get(uri))
            val pixel = displayed.getPixel(displayed.width / 2, displayed.height / 2)
            assertTrue(Color.red(pixel) > 160 && Color.green(pixel) < 80)
        } finally {
            workers.cancel()
            GalleryImageWorkScheduler.setNavigationMoving(false)
            RecoveredVideoPosters.remove(context, identity)
            ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(identity, 640))
            poster.recycle()
        }
    }
}
