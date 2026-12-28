package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.model.RecentlyDeletedMedia
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.theme.GalleryTheme
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The session, pixels, trash, and callbacks here are synthetic. No real vault writes. */
class LockedSessionDeviceTest {
    @get:Rule val rule = createComposeRule()
    private var unlocked by mutableStateOf(true)
    private var decoy by mutableStateOf(false)
    private val restored = mutableListOf<String>()
    private val items = (0..95).map { MediaItem("fake-$it", "demo", MediaType.Photo, "Fixture $it", "",
        imageRes = android.R.drawable.ic_menu_gallery) }
    private val deleted = listOf(RecentlyDeletedMedia(items.last(), System.currentTimeMillis()))

    private fun show() {
        TestScreenAwake.enable()
        rule.setContent { GalleryTheme {
            LockedMediaScreen(items.dropLast(1), unlocked, true, false, null, false, {}, { _, _ -> }, {}, {},
                {}, {}, { _, _, _ -> }, PaddingValues(), isDecoy = decoy, autoLaunchBiometric = false,
                deletedItems = deleted, onRestoreTrash = { entries -> restored += entries.map { it.mediaItem.id } })
        } }
    }

    @Test fun privateTrashCanRestoreButDisappearsOnRelockAndInDecoyMode() {
        show()
        rule.onNodeWithText("Recently deleted (1)").performClick()
        rule.onNodeWithTag("trash-item-fake-95").performTouchInput { longClick() }
        rule.onNodeWithText("Restore").performClick()
        rule.onNodeWithText("The selected media will return to Locked media.").assertIsDisplayed()
        rule.onNode(hasText("Restore") and hasAnyAncestor(isDialog())).performClick()
        rule.runOnIdle { assertEquals(listOf("fake-95"), restored); unlocked = false }
        rule.onNodeWithText("Unlock").assertIsDisplayed()
        rule.onNodeWithTag("trash-item-fake-95").assertDoesNotExist()
        rule.runOnIdle { decoy = true; unlocked = true }
        rule.onNodeWithText("Recently deleted (1)").assertDoesNotExist()
        rule.onNodeWithTag("trash-item-fake-95").assertDoesNotExist()
    }

    @Test fun relockClearsSelectionAndDeepScrollBeforeTheNextSession() {
        show()
        rule.onNodeWithContentDescription("Fixture 0").performTouchInput { longClick() }
        rule.onNodeWithText("Restore").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        rule.runOnIdle { unlocked = false }
        rule.onNodeWithText("Unlock").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertDoesNotExist()
        rule.onNodeWithText("Restore").assertDoesNotExist()
        rule.runOnIdle { unlocked = true }
        rule.onNodeWithContentDescription("Fixture 0").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertDoesNotExist()
    }

    private fun sample(): MediaItem {
        val uri = Uri.parse("content://generated.vault/preview/${System.nanoTime()}")
        return items.first().copy(contentUri = uri, previewUri = uri, fileSizeBytes = 125_000L, dateModifiedMillis = 77)
    }

    @Test fun warmingUsesTheSameVersionedIdentityAsTheGridAndCoalescesReads() = runBlocking {
        val sample = sample()
        val clip = sample().copy(type = MediaType.Video, isVideo = true)
        val warmed = listOf(sample, clip)
        val reads = AtomicInteger()
        val keys = warmed.map { ThumbnailMemoryCache.key(mediaThumbnailCacheUri(it)!!, 384) }
        try {
            coroutineScope {
                repeat(2) {
                    launch {
                        warmLockedPreviews(warmed + items.first()) {
                            reads.incrementAndGet()
                            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                        }
                    }
                }
            }
            assertEquals(2, reads.get())
            keys.forEach { assertNotNull(ThumbnailMemoryCache.get(it)) }
        } finally { keys.forEach(ThumbnailMemoryCache::remove) }
    }

    @Test fun aCancelledDecodeCannotRepopulateTheVaultCacheAfterRelock(): Unit = runBlocking {
        val item = sample()
        val key = ThumbnailMemoryCache.key(mediaThumbnailCacheUri(item)!!, 384)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val job = launch(Dispatchers.Default) {
            warmLockedPreviews(listOf(item)) {
                started.countDown()
                release.await(4, TimeUnit.SECONDS)
                Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            }
        }
        try {
            assertTrue(started.await(4, TimeUnit.SECONDS))
            job.cancel()
            release.countDown()
            job.join()
            assertNull(ThumbnailMemoryCache.get(key))
        } finally { release.countDown(); job.cancelAndJoin(); ThumbnailMemoryCache.remove(key) }
    }
}
