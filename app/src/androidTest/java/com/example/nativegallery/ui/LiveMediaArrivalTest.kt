@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.components.*
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LiveMediaArrivalTest {
    @get:Rule val rule = createComposeRule()
    private fun seed(uri: Uri, color: Int, side: Int): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
        eraseColor(color); ThumbnailMemoryCache.put(ThumbnailMemoryCache.key(uri, side), this)
    }

    @Test fun albumCoverRetainsItsPhotoDuringALateDecodeThenBlendsToTheNewPhoto() {
        TestScreenAwake.enable()
        val red = Uri.parse("content://arrival/red-${System.nanoTime()}")
        val blue = Uri.parse("content://arrival/blue-${System.nanoTime()}")
        seed(red, android.graphics.Color.RED, 128)
        var current by mutableStateOf(red)
        val deferred = mutableStateOf(true)
        try {
            rule.setContent { GalleryTheme {
                GalleryImage(null, current, "Cover", Modifier.size(100.dp).testTag("cover"), cornerRadius = 0.dp,
                    thumbnailSize = 128, deferUncachedLoad = deferred, animateImageChanges = true)
            } }
            rule.waitUntil(5_000) { DisplayedBitmapCache.get(red) != null }
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread { current = blue }
            rule.mainClock.advanceTimeBy(800)
            fun center() = rule.onNodeWithTag("cover").captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
            assertEquals(Color.Red, center())
            seed(blue, android.graphics.Color.BLUE, 128)
            rule.runOnUiThread { deferred.value = false }
            rule.waitUntil(5_000) { rule.mainClock.advanceTimeByFrame(); DisplayedBitmapCache.get(blue) != null }
            rule.mainClock.advanceTimeBy(80)
            val blended = center()
            assertTrue("The cover should blend rather than jump", blended.red > .1f && blended.blue > .1f)
            rule.mainClock.advanceTimeBy(400)
            assertEquals(Color.Blue, center())
        } finally {
            rule.mainClock.autoAdvance = true
            ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(red, 128)); ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(blue, 128))
        }
    }

    @Test fun existingPhotosMoveFromTheirOldSlotsWhenANewPhotoIsInserted() {
        TestScreenAwake.enable()
        val original = (0..5).map { index -> MediaItem("moving-$index", "fixture", MediaType.Photo, "Photo $index", "",
            contentUri = Uri.parse("content://arrival/moving-${System.nanoTime()}-$index")) }
        val added = original.first().copy(id = "added", title = "Added", contentUri = Uri.parse("content://arrival/added-${System.nanoTime()}"))
        original.forEachIndexed { index, item -> seed(mediaThumbnailCacheUri(item)!!, if (index == 0) android.graphics.Color.RED else android.graphics.Color.GREEN, 384) }
        seed(mediaThumbnailCacheUri(added)!!, android.graphics.Color.BLUE, 384)
        var incoming by mutableStateOf(original)
        try {
            rule.setContent { GalleryTheme {
                val shown = rememberAnimatedMediaRemoval(incoming)
                CompositionLocalProvider(LocalArrivingMediaIds provides shown.arriving, LocalMediaRefreshMotion provides remember { MediaRefreshMotion() }) {
                    Column(Modifier.width(300.dp).testTag("moving-grid")) {
                        shown.items.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth()) {
                            row.forEach { item -> MediaThumbnail(item, Modifier.weight(1f).aspectRatio(1f), cornerRadius = 0.dp,
                                sharedElementKey = "motion-${item.id}", onClick = {}) }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
                        } }
                    }
                }
            } }
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread { incoming = listOf(added) + original }
            repeat(3) { rule.mainClock.advanceTimeByFrame() }
            val pixels = rule.onNodeWithTag("moving-grid").captureToImage().toPixelMap()
            val during = pixels[pixels.width / 6, pixels.width / 6]
            assertTrue("The old red photo must remain in transit before the new blue photo takes its place: $during", during.red > .8f && during.blue < .2f)
            rule.mainClock.advanceTimeBy(700)
            val finished = rule.onNodeWithTag("moving-grid").captureToImage().toPixelMap()
            assertEquals(Color.Blue, finished[finished.width / 6, finished.width / 6])
        } finally {
            rule.mainClock.autoAdvance = true
            (original + added).forEach { ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(mediaThumbnailCacheUri(it)!!, 384)) }
        }
    }
}
