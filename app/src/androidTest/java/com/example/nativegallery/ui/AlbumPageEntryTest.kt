package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AlbumPageEntryTest {
    @get:Rule val composeRule = createComposeRule()
    @Before fun keepAwake() = TestScreenAwake.enable()

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    @Test fun uncachedVideoThumbnailsLoadWhenJumpingDeepIntoAnAlbum() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val bytes = instrumentation.context.assets.open("reopen-video.mp4").use { it.readBytes() }
        val album = Album("deep-video-fixture", "Deep video fixture", 160, emptyList())
        val clips = mutableListOf<File>()
        lateinit var state: LazyListState
        try {
            val items = List(album.itemCount) { index ->
                val uri = if (index in 144..155) {
                    val file = File.createTempFile("album-deep-$index-", ".mp4", context.cacheDir)
                    clips.add(file)
                    file.writeBytes(bytes)
                    Uri.fromFile(file)
                } else null
                MediaItem("video-$index", album.id, MediaType.Video, "Deep video $index", "", contentUri = uri,
                    isVideo = true, durationMillis = 8_000L, mimeType = "video/mp4")
            }
            composeRule.setContent { GalleryTheme {
                state = rememberLazyListState()
                AlbumDetailScreen(album, items, PaddingValues(0.dp), state, onBack = {},
                    gridMode = AlbumDetailGridMode.Compact, onGridModeChange = {},
                    sortMode = AlbumDetailSortMode.Newest, onSortModeChange = {}, onMediaClick = { _, _, _, _ -> })
            } }
            val started = SystemClock.elapsedRealtime()
            composeRule.runOnIdle { state.requestScrollToItem(37) }
            composeRule.waitUntil(8_000L) {
                (148..151).all { index ->
                    composeRule.onAllNodesWithContentDescription("Deep video $index").fetchSemanticsNodes().isNotEmpty()
                }
            }
            Log.i("GalleryDeepVideoTest", "Four cold video thumbnail nodes at row 37 in ${SystemClock.elapsedRealtime() - started} ms")
        } finally {
            clips.forEach(File::delete)
        }
    }

    @Test fun springRevealsTheCompleteGridEvenAfterASlowFrame() = checkCoveredGrid(true)

    @Test fun normalOpeningRevealsTheCompleteGridEvenAfterASlowFrame() = checkCoveredGrid(false)

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    private fun checkCoveredGrid(classic: Boolean) {
        val album = Album("fixture", "Sample", 100, emptyList())
        val items = List(100) { MediaItem("item-$it", album.id, MediaType.Photo, "Item $it", "") }
        val opening = AlbumTransitionSpec(1, album, Rect(0f, 0f, 100f, 100f),
            12f, AlbumTransitionMode.Opening, classicAnimation = classic,
            previewBitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        // The page is composed after the first cover frame, not at rest.
        runBlocking { opening.motion.progress.snapTo(.02f) }
        val current = mutableStateOf(opening)
        lateinit var state: LazyListState
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                GalleryTheme {
                    state = rememberLazyListState()
                    AlbumDetailScreen(
                        album, items, PaddingValues(0.dp), state, onBack = {},
                        gridMode = AlbumDetailGridMode.Compact, onGridModeChange = {},
                        sortMode = AlbumDetailSortMode.Newest, onSortModeChange = {},
                        deferInteractiveRows = true,
                        openingRowLimit = rememberAlbumOpeningRowLimit({ current.value }, 400f),
                        onMediaClick = { _, _, _, _ -> }
                    )
                }
            }
            fun rowCount() = composeRule.runOnIdle { state.layoutInfo.totalItemsCount }
            assertTrue("Covered grid should not measure all rows immediately", rowCount() < 25)
            composeRule.mainClock.advanceTimeByFrame()
            assertTrue("First batch should be small", rowCount() in 1..6)
            // Jump past the cover fade before the scheduled batches finish.
            runBlocking { opening.motion.progress.snapTo(.35f) }
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals(25, rowCount())
            composeRule.runOnIdle { current.value = opening.copy(key = 2, mode = AlbumTransitionMode.Closing) }
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals(25, rowCount())
            composeRule.runOnIdle { assertEquals(0, state.firstVisibleItemIndex) }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test fun uncoveredAlbumNeverStartsWithAMissingViewport() {
        val album = Album("fixture", "Sample", 10, emptyList())
        val spec = AlbumTransitionSpec(1, album, Rect(0f, 0f, 100f, 100f), 12f, AlbumTransitionMode.Opening)
        var firstLimit: Int? = null
        composeRule.setContent {
            val limit = rememberAlbumOpeningRowLimit({ spec }, 400f).value
            SideEffect { if (firstLimit == null) firstLimit = limit }
        }
        composeRule.runOnIdle { assertEquals(Int.MAX_VALUE, firstLimit) }
    }

    @Test fun settledGridDoesNotRecomposeWhenBackStarts() {
        val current = mutableStateOf<AlbumTransitionSpec?>(null)
        var compositions = 0
        composeRule.setContent {
            val limit = rememberAlbumOpeningRowLimit({ current.value }, 400f).value
            SideEffect {
                assertEquals(Int.MAX_VALUE, limit)
                compositions++
            }
        }
        val settled = composeRule.runOnIdle { compositions }
        composeRule.runOnIdle {
            current.value = AlbumTransitionSpec(1, Album("fixture", "Sample", 4, emptyList()),
                Rect(0f, 0f, 100f, 100f), 12f, AlbumTransitionMode.Closing)
        }
        composeRule.runOnIdle { assertEquals(settled, compositions) }
    }

    @Test fun closingRevealsTheBackdropAsSoonAsThePageLeavesFullscreen() {
        val motion = AlbumTransitionMotion(opening = false)
        assertTrue(motion.fullyExpanded)
        runBlocking { motion.progress.snapTo(.999f) }
        assertFalse(motion.fullyExpanded)
        runBlocking { motion.progress.snapTo(1f) }
        assertTrue(motion.fullyExpanded)
    }

    @Test fun aCapturedCoverGetsMovingFramesBeforeTheGridIsMounted() {
        composeRule.mainClock.autoAdvance = false
        val album = mutableStateOf("settled")
        var pageMounted = false
        composeRule.setContent {
            val ready = rememberAlbumPageReady(album.value, deferNewPage = album.value == "opening",
                stageBehindCover = true).value
            SideEffect { pageMounted = ready }
        }
        composeRule.waitForIdle()
        assertTrue(pageMounted)
        composeRule.runOnIdle { album.value = "opening" }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        assertFalse("Heavy album content must not block the cover's first frame", pageMounted)
        repeat(6) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
        assertTrue(pageMounted)
    }
}
