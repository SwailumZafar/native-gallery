package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.components.GalleryImage
import com.example.nativegallery.ui.components.DisplayedBitmapCache
import com.example.nativegallery.ui.components.GalleryImageWorkScheduler
import com.example.nativegallery.ui.components.ImageLoadQuality
import com.example.nativegallery.ui.components.ThumbnailDiskCache
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.gridThumbnailDetailKey
import com.example.nativegallery.ui.components.gridThumbnailDimensionBucket
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.min
import com.example.nativegallery.ui.components.prefetchMediaThumbnails
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GalleryImagePerformanceTest {
    @org.junit.Before fun keepTestWindowAwake() = TestScreenAwake.enable()
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun videoPosterSizePromotesAfterScrollingAndKeepsItsLoadedDetailOnTheNextFling() {
        val moving = androidx.compose.runtime.mutableStateOf(true)
        val uri = Uri.parse("content://video-poster-size-fixture")
        var requested = 0
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.example.nativegallery.ui.components.LocalGridScrolling provides moving) {
                val size = com.example.nativegallery.ui.components.rememberGridVideoThumbnailSize(uri, "1", 400, 400, 384)
                androidx.compose.runtime.SideEffect { requested = size }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(250)
        composeRule.runOnIdle { assertEquals(384, requested); moving.value = false }
        composeRule.waitUntil(5_000) { requested > 384 }
        val detailSize = requested
        composeRule.runOnIdle { moving.value = true }
        composeRule.waitForIdle()
        assertEquals("Starting another fling must keep the already loaded poster", detailSize, requested)
    }

    @Test fun aVisibleMissingImageRetriesAfterTheLibrarySettlesWithoutScrolling() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "restored-thumbnail-${System.nanoTime()}.png")
        val uri = Uri.fromFile(file)
        val key = ThumbnailMemoryCache.key(uri, 128, ImageLoadQuality.HighQuality)
        try {
            composeRule.setContent {
                GalleryImage(null, uri, "Restored thumbnail", Modifier.size(100.dp), thumbnailSize = 128,
                    loadQuality = ImageLoadQuality.HighQuality, animatedPlaceholder = false)
            }
            // Allow the original failed request to finish before the provider becomes readable.
            Thread.sleep(300)
            val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.GREEN)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            GalleryImageWorkScheduler.notifyLibrarySettled()
            composeRule.waitUntil(5_000) { ThumbnailMemoryCache.get(key) != null }
            composeRule.waitUntil(5_000) { DisplayedBitmapCache.get(uri) != null }
        } finally {
            ThumbnailMemoryCache.remove(key)
            file.delete()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun retainedAlbumCoverKeepsOriginalDetailWhileLoadsArePaused() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "grid-detail-${System.nanoTime()}.png")
        val fixture = Bitmap.createBitmap(2048, 1536, Bitmap.Config.ARGB_8888)
        fixture.eraseColor(android.graphics.Color.BLUE)
        file.outputStream().use { fixture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fixture.recycle()
        val original = file.readBytes()
        val uri = Uri.fromFile(file)
        val allowLoads = mutableStateOf(true)
        var bucket = 0
        try {
            composeRule.setContent {
                bucket = gridThumbnailDimensionBucket(with(LocalDensity.current) { 160.dp.roundToPx() })
                CompositionLocalProvider(LocalGridPrefetchEnabled provides allowLoads.value) {
                    GalleryImage(null, uri, "Sharp thumbnail", Modifier.size(160.dp), thumbnailSize = 128,
                        animatedPlaceholder = false, sharpenThumbnail = true)
                }
            }
            composeRule.waitUntil(5_000) {
                DisplayedBitmapCache.get(uri)?.let { min(it.width, it.height) >= bucket } == true
            }
            val detail = requireNotNull(DisplayedBitmapCache.get(uri))
            ThumbnailMemoryCache.remove(gridThumbnailDetailKey(uri.toString(), null, bucket, bucket))
            composeRule.runOnIdle { allowLoads.value = false }
            composeRule.runOnIdle {
                assertSame("An open album must not replace the retained cover with its preview", detail, DisplayedBitmapCache.get(uri))
                allowLoads.value = true
            }
            composeRule.runOnIdle {
                assertSame("The returned grid should reuse its existing cover after cache eviction", detail, DisplayedBitmapCache.get(uri))
            }
            assertTrue(original.contentEquals(file.readBytes()))
        } finally {
            ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(uri, 128))
            val detailKey = gridThumbnailDetailKey(uri.toString(), null, bucket, bucket)
            ThumbnailMemoryCache.remove(detailKey)
            ThumbnailDiskCache.remove(context, detailKey)
            file.delete()
        }
    }

    @Test fun scrollingKeepsThePreviewAndDefersOriginalDetailUntilSettled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "scroll-detail-${System.nanoTime()}.png")
        val fixture = Bitmap.createBitmap(2048, 1536, Bitmap.Config.ARGB_8888)
        fixture.eraseColor(android.graphics.Color.BLUE)
        file.outputStream().use { fixture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fixture.recycle()
        val uri = Uri.fromFile(file)
        val moving = androidx.compose.runtime.mutableStateOf(true)
        var bucket = 0
        try {
            composeRule.setContent {
                bucket = gridThumbnailDimensionBucket(with(LocalDensity.current) { 160.dp.roundToPx() })
                androidx.compose.runtime.CompositionLocalProvider(
                    com.example.nativegallery.ui.components.LocalGridScrolling provides moving) {
                    GalleryImage(null, uri, "Scroll preview", Modifier.size(160.dp), thumbnailSize = 128,
                        animatedPlaceholder = false, sharpenThumbnail = true)
                }
            }
            composeRule.waitUntil(5_000) { DisplayedBitmapCache.get(uri) != null }
            Thread.sleep(300)
            val key = gridThumbnailDetailKey(uri.toString(), null, bucket, bucket)
            assertNull(ThumbnailMemoryCache.get(key))
            composeRule.runOnIdle { moving.value = false }
            composeRule.waitUntil(5_000) { ThumbnailMemoryCache.get(key) != null }
        } finally {
            ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(uri, 128))
            val key = gridThumbnailDetailKey(uri.toString(), null, bucket, bucket)
            ThumbnailMemoryCache.remove(key)
            ThumbnailDiskCache.remove(context, key)
            file.delete()
        }
    }

    @Test fun videoReturnUsesItsActualGridPosterWhenOtherSurfacesShowTheSameVideo() {
        val uri = Uri.parse("content://gallery-performance/source-${System.nanoTime()}")
        val gridOwner = Any()
        val otherOwner = Any()
        val gridPoster = Bitmap.createBitmap(384, 216, Bitmap.Config.ARGB_8888)
        val otherPoster = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888)
        try {
            DisplayedBitmapCache.register(gridOwner, uri, gridPoster, "photos-media-video")
            DisplayedBitmapCache.register(otherOwner, uri, otherPoster, "album-media-video")
            assertSame(gridPoster, DisplayedBitmapCache.getForSource(uri, "photos-media-video"))
            assertSame(otherPoster, DisplayedBitmapCache.getForSource(uri, "album-media-video"))
        } finally {
            DisplayedBitmapCache.unregister(gridOwner)
            DisplayedBitmapCache.unregister(otherOwner)
            gridPoster.recycle()
            otherPoster.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun promotingZoomDetailKeepsThePreviewAndNeverChangesTheOriginalFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "photo-detail-${System.nanoTime()}.png")
        val fixture = Bitmap.createBitmap(2048, 1536, Bitmap.Config.ARGB_8888)
        fixture.eraseColor(android.graphics.Color.BLUE)
        file.outputStream().use { fixture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fixture.recycle()
        val originalBytes = file.readBytes()
        val uri = Uri.fromFile(file)
        val request = mutableIntStateOf(512)
        val smallKey = ThumbnailMemoryCache.key(uri, 512, ImageLoadQuality.HighQuality)
        val fullKey = ThumbnailMemoryCache.key(uri, 2048, ImageLoadQuality.HighQuality)
        try {
            composeRule.setContent {
                GalleryImage(null, uri, "Photo detail fixture", Modifier.size(160.dp).testTag("photo-detail"),
                    cornerRadius = 0.dp, thumbnailSize = request.intValue,
                    loadQuality = ImageLoadQuality.HighQuality, animatedPlaceholder = false)
            }
            composeRule.waitUntil(5_000) { ThumbnailMemoryCache.get(smallKey) != null }
            GalleryImageWorkScheduler.setViewerMoving(true)
            composeRule.runOnIdle { request.intValue = 2048 }
            val pixels = composeRule.onNodeWithTag("photo-detail").captureToImage().toPixelMap()
            assertEquals(Color.Blue, pixels[pixels.width / 2, pixels.height / 2])
            GalleryImageWorkScheduler.setViewerMoving(false)
            composeRule.waitUntil(5_000) { ThumbnailMemoryCache.get(fullKey) != null }
            assertEquals(2048, ThumbnailMemoryCache.get(fullKey)?.width)
            assertTrue(originalBytes.contentEquals(file.readBytes()))
        } finally {
            GalleryImageWorkScheduler.setViewerMoving(false)
            ThumbnailMemoryCache.remove(smallKey)
            ThumbnailMemoryCache.remove(fullKey)
            file.delete()
        }
    }

    @Test
    fun tappedPreviewSurvivesEvictionAndRepeatedViewerHandoffsWithoutDecoding() {
        val uri = Uri.parse("content://gallery-performance/handoff-${System.nanoTime()}")
        val key = ThumbnailMemoryCache.key(uri, 512)
        val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        val viewer = mutableStateOf(false)
        val seed = mutableStateOf<Bitmap?>(null)
        ThumbnailMemoryCache.put(key, bitmap)
        GalleryImageWorkScheduler.setNavigationMoving(true)
        try {
            composeRule.setContent {
                androidx.compose.runtime.key(viewer.value) {
                    GalleryImage(
                        imageRes = null, imageUri = uri, contentDescription = "Handoff fixture",
                        modifier = Modifier.size(160.dp).testTag("handoff"),
                        cornerRadius = 0.dp, backgroundColor = Color.Black,
                        thumbnailSize = if (viewer.value) 1024 else 512,
                        cachedOnly = !viewer.value, animatedPlaceholder = false,
                        initialBitmap = seed.value
                    )
                }
            }
            composeRule.waitForIdle()
            assertSame(bitmap, DisplayedBitmapCache.get(uri))
            // The visible tile owns its image after the global LRU drops it. The new viewer
            // must draw that exact image even while navigation deliberately blocks decoding.
            ThumbnailMemoryCache.remove(key)
            repeat(5) {
                composeRule.runOnIdle {
                    seed.value = DisplayedBitmapCache.get(uri)
                    viewer.value = !viewer.value
                }
                val pixels = composeRule.onNodeWithTag("handoff").captureToImage().toPixelMap()
                assertEquals(Color.Blue, pixels[pixels.width / 2, pixels.height / 2])
                assertSame(bitmap, DisplayedBitmapCache.get(uri))
            }
        } finally {
            GalleryImageWorkScheduler.setNavigationMoving(false)
            ThumbnailMemoryCache.remove(key)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun fullQualityHardwareImageRendersInTheViewer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "gallery-performance-${System.nanoTime()}.png")
        val fixture = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        fixture.eraseColor(android.graphics.Color.BLUE)
        file.outputStream().use { fixture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fixture.recycle()
        val uri = Uri.fromFile(file)
        val key = ThumbnailMemoryCache.key(uri, 128, ImageLoadQuality.HighQuality)
        try {
            composeRule.setContent {
                GalleryImage(
                    imageRes = null,
                    imageUri = uri,
                    contentDescription = "Hardware image fixture",
                    modifier = Modifier.size(160.dp).testTag("hardware-image"),
                    cornerRadius = 0.dp,
                    thumbnailSize = 128,
                    loadQuality = ImageLoadQuality.HighQuality,
                    animatedPlaceholder = false
                )
            }
            composeRule.waitUntil(5_000L) { ThumbnailMemoryCache.get(key) != null }
            composeRule.waitForIdle()
            assertEquals(Bitmap.Config.HARDWARE, ThumbnailMemoryCache.get(key)?.config)
            val pixels = composeRule.onNodeWithTag("hardware-image").captureToImage().toPixelMap()
            assertEquals(Color.Blue, pixels[pixels.width / 2, pixels.height / 2])
        } finally {
            ThumbnailMemoryCache.remove(key)
            file.delete()
        }
    }

    @Test
    fun changingHeroCropKeepsAspectRatioWithoutRecompositionOrRemeasure() {
        val uri = Uri.parse("content://gallery-performance/hero-${System.nanoTime()}")
        val key = ThumbnailMemoryCache.key(uri, 512)
        val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.RED)
        Canvas(bitmap).drawRect(70f, 0f, 130f, 100f, Paint().apply { color = android.graphics.Color.BLUE })
        ThumbnailMemoryCache.put(key, bitmap)
        val progress = mutableFloatStateOf(0f)
        var compositions = 0
        var measurements = 0
        try {
            composeRule.setContent {
                SideEffect { compositions += 1 }
                GalleryImage(
                    imageRes = null,
                    imageUri = uri,
                    contentDescription = "Performance fixture",
                    modifier = Modifier.size(160.dp).testTag("hero").layout { measurable, constraints ->
                        measurements += 1
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
                    cornerRadius = 0.dp,
                    backgroundColor = Color.Black,
                    cachedOnly = true,
                    animatedPlaceholder = false,
                    drawBounds = {
                        val fraction = progress.floatValue
                        Rect(20f, 20f, 140f - 60f * fraction, 80f + 60f * fraction)
                    }
                )
            }
            composeRule.waitForIdle()
            val initial = composeRule.onNodeWithTag("hero").captureToImage().toPixelMap()
            assertEquals(Color.Red, initial[25, 45])
            val initialCompositions = compositions
            val initialMeasurements = measurements
            repeat(5) { frame ->
                composeRule.runOnIdle { progress.floatValue = (frame + 1) / 5f }
                composeRule.onNodeWithTag("hero").captureToImage()
            }
            val final = composeRule.onNodeWithTag("hero").captureToImage().toPixelMap()
            // A portrait crop contains only the center stripe, rather than squeezing red edges in.
            assertEquals(Color.Blue, final[25, 45])
            assertEquals(Color.Black, final[100, 45])
            assertEquals(initialCompositions, compositions)
            assertEquals(initialMeasurements, measurements)
        } finally {
            ThumbnailMemoryCache.remove(key)
        }
    }

    @Test
    fun prefetchKeepsExistingBitmapWhenDiskAlsoContainsTheThumbnail() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = Uri.parse("content://gallery-performance/prefetch-${System.nanoTime()}")
        val item = MediaItem("cache-fixture", "test", MediaType.Photo, "Fixture", "Today", contentUri = uri)
        val key = ThumbnailMemoryCache.key(requireNotNull(mediaThumbnailCacheUri(item)), 384)
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        try {
            ThumbnailDiskCache.put(context, key, bitmap)
            val deadline = SystemClock.elapsedRealtime() + 5_000L
            var persisted = false
            while (!persisted && SystemClock.elapsedRealtime() < deadline) {
                persisted = ThumbnailDiskCache.get(context, key)?.let { it.recycle(); true } ?: false
                if (!persisted) SystemClock.sleep(10)
            }
            assertTrue("Thumbnail writer did not finish", persisted)
            ThumbnailMemoryCache.put(key, bitmap)
            prefetchMediaThumbnails(
                context = context,
                mediaItems = listOf(item),
                thumbnailSizes = listOf(384),
                maxItems = 1,
                pinInMemory = true
            )
            assertSame(bitmap, ThumbnailMemoryCache.get(key))
        } finally {
            ThumbnailMemoryCache.remove(key)
            ThumbnailDiskCache.remove(context, key)
        }
    }

    @Test fun visibleVideoUsesSavedLargerPosterWhenItsSmallPreviewIsMissing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = Uri.parse("content://gallery-performance/large-poster-${System.nanoTime()}")
        val item = MediaItem("large-poster", "test", MediaType.Video, "Poster fixture", "Today",
            contentUri = uri, isVideo = true)
        val identity = requireNotNull(mediaThumbnailCacheUri(item))
        val largeKey = ThumbnailMemoryCache.key(identity, 640)
        val smallKey = ThumbnailMemoryCache.key(identity, 384)
        val poster = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.BLUE)
        }
        try {
            ThumbnailDiskCache.put(context, largeKey, poster)
            runBlocking { ThumbnailDiskCache.awaitPendingWrites() }
            assertTrue(ThumbnailDiskCache.contains(context, largeKey))
            assertTrue(!ThumbnailDiskCache.contains(context, smallKey))
            composeRule.setContent {
                GalleryImage(
                    imageRes = null,
                    imageUri = uri,
                    contentDescription = "Poster fixture",
                    modifier = Modifier.size(80.dp).testTag("large-video-poster"),
                    thumbnailSize = 384,
                    isVideo = true,
                    cacheRevision = com.example.nativegallery.ui.components.mediaThumbnailCacheRevision(item)
                )
            }
            composeRule.waitUntil(5_000) { ThumbnailMemoryCache.get(smallKey) != null }
            val pixels = composeRule.onNodeWithTag("large-video-poster").captureToImage().toPixelMap()
            assertTrue(pixels[pixels.width / 2, pixels.height / 2].blue > .8f)
        } finally {
            ThumbnailMemoryCache.remove(smallKey)
            ThumbnailDiskCache.remove(context, largeKey)
            poster.recycle()
        }
    }
}
