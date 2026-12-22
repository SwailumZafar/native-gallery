package com.example.nativegallery.ui

import androidx.lifecycle.ViewModelStore
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.player.GalleryVideoPlayerStore
import com.example.nativegallery.player.canReuse
import com.example.nativegallery.player.playbackSource
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class GalleryVideoPlayerStoreTest {
    @Test fun openingStartsSilentAndViewerCanTakeOverTheSamePreparedSource() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File.createTempFile("opening-", ".mp4", context.cacheDir)
        try {
            instrumentation.context.assets.open("reopen-video.mp4").use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            val item = MediaItem("open", "test", MediaType.Video, "clip", "", isVideo = true,
                contentUri = android.net.Uri.fromFile(file), mimeType = "video/mp4")
            instrumentation.runOnMainSync {
                val models = ViewModelStore()
                val store = GalleryVideoPlayerStore()
                models.put("video", store)
                try {
                    store.prime(context, item)
                    val lease = store.acquire(context)
                    assertFalse(lease.player.playWhenReady)
                    assertEquals(0f, lease.player.volume, 0.001f)
                    assertTrue(lease.player.canReuse(playbackSource(item)))
                    assertFalse(lease.player.canReuse(playbackSource(item.copy(contentUri = android.net.Uri.EMPTY))))
                    store.park(lease)
                } finally { models.clear() }
            }
        } finally { file.delete() }
    }

    @Test fun rapidReopenReusesThePlayerAndStaleDisposalCannotMuteTheNewLease() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val models = ViewModelStore()
            val store = GalleryVideoPlayerStore()
            models.put("video", store)
            try {
                val first = store.acquire(instrumentation.targetContext)
                first.player.playWhenReady = true
                store.park(first)
                assertFalse(first.player.playWhenReady)
                assertEquals(0f, first.player.volume, 0.001f)
                val reopened = store.acquire(instrumentation.targetContext)
                assertSame(first.player, reopened.player)
                reopened.player.volume = 0.6f
                reopened.player.playWhenReady = true
                store.park(first)
                assertEquals(0.6f, reopened.player.volume, 0.001f)
                store.park(reopened)
                assertFalse(reopened.player.playWhenReady)
            } finally {
                models.clear()
            }
        }
    }
}
