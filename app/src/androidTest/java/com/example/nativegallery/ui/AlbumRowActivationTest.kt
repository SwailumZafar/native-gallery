package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.content.ComponentName
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.data.VideoDurationCache
import com.example.nativegallery.data.AppLauncherIconController
import com.example.nativegallery.data.GallerySettings
import com.example.nativegallery.ui.components.GalleryImageWorkScheduler
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.gridPreviewSize
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.components.VideoBadge
import com.example.nativegallery.ui.components.loadAlbumEntryThumbnail
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import com.example.nativegallery.ui.components.ThumbnailDiskCache
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.mediaThumbnailCacheRevision
import com.example.nativegallery.ui.components.thumbnailCacheIdentityUri
import com.example.nativegallery.ui.components.rememberVideoDurationMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AlbumRowActivationTest {
    @get:Rule val composeRule = createComposeRule()
    @Before fun keepAwake() = TestScreenAwake.enable()

    @Test fun themeChangesPreserveTheInstalledLauncherComponentByDefault() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = target.packageManager
        val aliases = listOf("MainActivityLight", "MainActivityDark").map {
            ComponentName(target.packageName, "com.example.nativegallery.$it")
        }
        val previous = aliases.map(pm::getComponentEnabledSetting)
        val enabled = GallerySettings().matchLauncherIconToTheme
        assertTrue(!enabled)
        for (dark in listOf(false, true, false)) {
            AppLauncherIconController.syncLauncherIcon(target, dark, enabled)
            assertEquals(previous, aliases.map(pm::getComponentEnabledSetting))
        }
    }

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    @Test fun reopeningKeepsTheSameSharpFrameAndCropWhenAPreviewIsPinned() {
        val uri = Uri.parse("content://video-grid-handoff/${System.nanoTime()}")
        val item = MediaItem("fixture", "fixture", MediaType.Video, "Synthetic", "",
            contentUri = uri, isVideo = true, fileSizeBytes = 888L, dateModifiedMillis = 42L,
            durationMillis = 61000L, width = 1920, height = 1080)
        val identity = requireNotNull(mediaThumbnailCacheUri(item))
        val smallKey = ThumbnailMemoryCache.key(identity, 384)
        val sharpKey = ThumbnailMemoryCache.key(identity, 1536)
        val small = Bitmap.createBitmap(384, 216, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.RED)
        }
        val sharp = Bitmap.createBitmap(1536, 865, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.BLUE)
            // An odd source crop catches a one-pixel change in centering.
            android.graphics.Canvas(this).drawRect(550f, 0f, 590f, 865f,
                android.graphics.Paint().apply { color = android.graphics.Color.WHITE })
        }
        val interactive = mutableStateOf(false)
        val visit = mutableIntStateOf(0)
        try {
            ThumbnailMemoryCache.pin(smallKey, small)
            ThumbnailMemoryCache.put(sharpKey, sharp)
            assertEquals(1536, gridPreviewSize(item, identity))
            val edited = item.copy(dateModifiedMillis = 43L)
            assertEquals(384, gridPreviewSize(edited, mediaThumbnailCacheUri(edited)))
            composeRule.setContent {
                key(visit.intValue) {
                    Box(Modifier.width(100.dp).aspectRatio(1f).testTag("handoff")) {
                        if (interactive.value) MediaThumbnail(item, Modifier.fillMaxSize(), cornerRadius = 0.dp)
                        else AlbumOpeningRow(listOf(item), 1, Modifier.fillMaxSize())
                    }
                }
            }
            fun sample(): Int {
                val pixels = composeRule.onNodeWithTag("handoff").captureToImage().toPixelMap()
                val y = pixels.height / 3
                assertTrue("The red preview must never replace the selected frame", pixels[pixels.width / 2, y].blue > .95f)
                return (0 until pixels.width).first { pixels[it, y].red > .5f }
            }
            repeat(4) { index ->
                composeRule.runOnIdle { visit.intValue = index; interactive.value = false }
                val edge = sample()
                composeRule.runOnIdle { interactive.value = true }
                assertEquals("The same feature must stay at the same x coordinate", edge, sample())
            }
            ThumbnailMemoryCache.remove(sharpKey)
            assertEquals(384, gridPreviewSize(item, identity))
        } finally {
            ThumbnailMemoryCache.remove(smallKey)
            ThumbnailMemoryCache.remove(sharpKey)
        }
    }

    @Test fun openingRowReusesLargerDiskPostersWithoutCrossingRevisionsOrVaultBoundaries() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (video in listOf(true, false)) {
            val uri = Uri.parse("content://album-size-fixture/${System.nanoTime()}")
            val item = MediaItem("fixture", "fixture", if (video) MediaType.Video else MediaType.Photo, "Poster", "",
                contentUri = uri, isVideo = video, dateModifiedMillis = 101L)
            val identity = thumbnailCacheIdentityUri(uri, video, mediaThumbnailCacheRevision(item))
            val size = if (video) 640 else 512
            val key = ThumbnailMemoryCache.key(identity, size)
            val preview = ThumbnailMemoryCache.key(identity, 384)
            val bitmap = Bitmap.createBitmap(size, size / 2, Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.BLUE)
            }
            try {
                ThumbnailDiskCache.put(context, key, bitmap)
                composeRule.waitUntil(5_000) { ThumbnailDiskCache.contains(context, key) }
                GalleryImageWorkScheduler.setNavigationMoving(true)
                runBlocking {
                    val result = requireNotNull(loadAlbumEntryThumbnail(context, item))
                    assertEquals(384, result.width)
                    assertEquals(192, result.height)
                    assertTrue(ThumbnailMemoryCache.get(preview) === result)
                    assertNull(loadAlbumEntryThumbnail(context, item.copy(dateModifiedMillis = 102L)))
                    assertNull(loadAlbumEntryThumbnail(context, item.copy(contentUri = Uri.parse("content://test.vault/1"))))
                }
            } finally {
                GalleryImageWorkScheduler.setNavigationMoving(false)
                ThumbnailMemoryCache.remove(preview)
                ThumbnailDiskCache.remove(context, key)
                bitmap.recycle()
            }
        }
    }

    @Test fun savedDurationIsReadDuringMotionAndMatchesTheInteractiveBadgePixelForPixel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = Uri.parse("content://cold-duration-fixture/${System.nanoTime()}")
        val item = MediaItem("cold", "fixture", MediaType.Video, "Poster", "", contentUri = uri, isVideo = true)
        val key = VideoDurationCache.identity(uri, item.id, item.fileSizeBytes, item.dateModifiedMillis)
        val prefs = context.getSharedPreferences("native_gallery_video_durations_v1", 0)
        val live = mutableStateOf(false)
        try {
            prefs.edit().putLong(key, 123_000L).apply()
            assertEquals(0L, VideoDurationCache.peek(key))
            GalleryImageWorkScheduler.setNavigationMoving(true)
            composeRule.setContent {
                val square = Modifier.width(124.dp).aspectRatio(1f).testTag("video")
                if (!live.value) AlbumOpeningRow(listOf(item), 1, square)
                else Box(square.background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)) {
                    VideoBadge("02:03", Modifier.align(Alignment.BottomStart))
                }
            }
            composeRule.waitUntil(5_000L) { VideoDurationCache.peek(key) > 0L }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("02:03").assertIsDisplayed()
            val before = composeRule.onNodeWithTag("video").captureToImage().toPixelMap()
            composeRule.runOnIdle { live.value = true }
            val after = composeRule.onNodeWithTag("video").captureToImage().toPixelMap()
            assertEquals(before.width, after.width)
            assertEquals(before.height, after.height)
            for (y in before.height / 2 until before.height) for (x in 0 until before.width) {
                assertEquals(before[x, y], after[x, y])
            }
        } finally {
            GalleryImageWorkScheduler.setNavigationMoving(false)
            prefs.edit().remove(key).apply()
        }
    }

    @Test fun scrollingPastRowsDoesNotRecomposeAlreadyInteractiveRows() {
        val firstVisible = mutableIntStateOf(0)
        var compositions = 0
        composeRule.setContent {
            val through = rememberAlbumRowActivation(false) { firstVisible.intValue..firstVisible.intValue + 7 }
            Column {
                repeat(8) { row ->
                    check(rememberAlbumRowInteractive(through, row).value)
                    SideEffect { compositions++ }
                }
            }
        }
        composeRule.waitForIdle()
        val initial = compositions
        for (index in 1..20) {
            composeRule.runOnIdle { firstVisible.intValue = index }
            composeRule.waitForIdle()
        }
        assertEquals("Crossing a row must not recompose every visible row", initial, compositions)
    }

    @Test fun recoveredTimestampsArePresentOnTheFirstCompositionOfEveryAlbumVisit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val item = MediaItem("cached-duration", "fixture", MediaType.Video, "Recovered.mp4", "",
            contentUri = Uri.parse("content://album-duration-fixture/${System.nanoTime()}"), isVideo = true,
            fileSizeBytes = 42L, dateModifiedMillis = 100L)
        val identity = VideoDurationCache.identity(requireNotNull(item.contentUri), item.id, item.fileSizeBytes, item.dateModifiedMillis)
        VideoDurationCache.put(context, identity, 123_000L)
        val visit = mutableIntStateOf(0)
        val firstDurations = mutableMapOf<Int, Long?>()
        try {
            GalleryImageWorkScheduler.setNavigationMoving(true)
            composeRule.setContent {
                key(visit.intValue) {
                    val duration = rememberVideoDurationMillis(item)
                    val currentVisit = visit.intValue
                    SideEffect {
                        if (!firstDurations.containsKey(currentVisit)) firstDurations[currentVisit] = duration
                    }
                    AlbumOpeningRow(listOf(item), 1, Modifier.width(100.dp))
                }
            }
            repeat(6) { iteration ->
                if (iteration > 0) composeRule.runOnIdle { visit.intValue = iteration }
                composeRule.onNodeWithText("02:03").assertIsDisplayed()
                composeRule.runOnIdle { assertEquals(123_000L, firstDurations[iteration]) }
            }
            assertEquals(0L, VideoDurationCache.peek(VideoDurationCache.identity(
                requireNotNull(item.contentUri), item.id, item.fileSizeBytes, 101L)))
        } finally {
            GalleryImageWorkScheduler.setNavigationMoving(false)
            context.getSharedPreferences("native_gallery_video_durations_v1", 0).edit().remove(identity).apply()
        }
    }

    @Test fun aDiskCachedRowAppearsWhileNavigationStillBlocksMediaDecoders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val item = MediaItem("cache-row", "fixture", MediaType.Photo, "Cached row", "",
            contentUri = Uri.parse("content://album-opening-fixture/${System.nanoTime()}"))
        val identity = thumbnailCacheIdentityUri(requireNotNull(item.contentUri), false, mediaThumbnailCacheRevision(item))
        val key = ThumbnailMemoryCache.key(identity, 384)
        val bitmap = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        try {
            ThumbnailDiskCache.put(context, key, bitmap)
            composeRule.waitUntil(5_000) {
                ThumbnailDiskCache.get(context, key)?.also { it.recycle() } != null
            }
            GalleryImageWorkScheduler.setNavigationMoving(true)
            composeRule.setContent {
                AlbumOpeningRow(listOf(item), 1, Modifier.width(100.dp).testTag("cached-row"))
            }
            composeRule.waitUntil(5_000) { ThumbnailMemoryCache.get(key) != null }
            val pixels = composeRule.onNodeWithTag("cached-row").captureToImage().toPixelMap()
            val center = pixels[pixels.width / 2, pixels.height / 2]
            assertEquals(Color.Red.red, center.red, 0.02f)
            assertEquals(Color.Red.green, center.green, 0.02f)
            assertEquals(Color.Red.blue, center.blue, 0.02f)
        } finally {
            GalleryImageWorkScheduler.setNavigationMoving(false)
            ThumbnailMemoryCache.remove(key)
            ThumbnailDiskCache.remove(context, key)
            bitmap.recycle()
        }
    }

    @Test fun upgradingCachedRowsKeepsTheExactHeightAtEveryGridDensity() {
        val columns = mutableIntStateOf(1)
        var cachedHeight = 0
        var interactiveHeight = 0
        composeRule.setContent {
            Column(Modifier.width(157.dp)) {
                AlbumOpeningRow(emptyList(), columns.intValue,
                    Modifier.fillMaxWidth().onSizeChanged { cachedHeight = it.height })
                Row(Modifier.fillMaxWidth().onSizeChanged { interactiveHeight = it.height },
                    horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    repeat(columns.intValue) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
                }
            }
        }
        for (count in 1..10) {
            composeRule.runOnIdle { columns.intValue = count }
            composeRule.waitForIdle()
            assertEquals("Changing row rendering must not shift the grid ($count columns)", interactiveHeight, cachedHeight)
        }
    }

    @Test fun interactiveRowsWaitForMotionAndActivateAcrossFramesWithoutResettingOnClose() {
        composeRule.mainClock.autoAdvance = false
        val moving = mutableStateOf(true)
        val ready = BooleanArray(8)
        var samples = 0
        composeRule.setContent {
            val through = rememberAlbumRowActivation(moving.value) { samples++; 20..27 }
            Column {
                repeat(ready.size) { row ->
                    val interactive = rememberAlbumRowInteractive(through, row + 20).value
                    SideEffect { ready[row] = interactive }
                }
            }
        }
        repeat(10) { advanceFrame() }
        assertEquals(0, ready.count { it })
        composeRule.runOnIdle { moving.value = false }
        var sawPartialActivation = false
        repeat(16) {
            advanceFrame()
            val count = ready.count { it }
            if (count in 1 until ready.size) sawPartialActivation = true
        }
        assertTrue("The full grid must not be installed in a single frame", sawPartialActivation)
        assertTrue(ready.all { it })
        composeRule.runOnIdle { moving.value = true }
        repeat(4) { advanceFrame() }
        assertTrue("Closing must retain the already interactive grid", ready.all { it })
        assertEquals("One viewport read for the whole album handoff", 1, samples)
    }

    private fun advanceFrame() {
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }
}
