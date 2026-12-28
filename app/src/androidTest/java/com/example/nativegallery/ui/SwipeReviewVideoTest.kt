package com.example.nativegallery.ui

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import java.io.File
import org.junit.*
import org.junit.Assert.*

class SwipeReviewVideoTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val files = mutableListOf<File>()
    private val state = PhotoReviewState()
    private val submitted = mutableListOf<List<MediaItem>>()

    private fun fixture(name: String): Uri {
        val file = File.createTempFile("review-", name, instrumentation.targetContext.cacheDir)
        files.add(file)
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        return Uri.fromFile(file)
    }

    @Before fun open() {
        TestScreenAwake.enable()
        val video = MediaItem("clip", "clips", MediaType.Video, "Clip", "Today",
            contentUri = fixture("reopen-video.mp4"), isVideo = true, mimeType = "video/mp4", fileSizeBytes = 7_000_000)
        val photo = MediaItem("still", "camera", MediaType.Photo, "Photo", "Today",
            contentUri = fixture("portrait-reference.jpg"), fileSizeBytes = 5_000_000)
        val media = listOf(video, photo)
        val albums = listOf(Album("clips", "Clips", 1, listOf(video.id)))
        rule.setContent {
            GalleryTheme {
                PhotoReviewScreen(media, albums, media.groupBy { it.albumId }, {}, { submitted += it }, state = state)
            }
        }
    }

    @After fun clean() { files.forEach { it.delete() } }

    private fun seekInfo() = rule.onNodeWithTag("review-video-seek")
        .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]

    @Test fun seekAndVerticalMotionDoNotDecideAndOnlyConfirmedMarksAreSubmitted() {
        rule.onNodeWithText("Review 2 items").performClick()
        rule.onNodeWithTag("review-video").assertIsDisplayed()
        rule.waitUntil(10_000) { seekInfo().current > 100f }
        rule.onNodeWithContentDescription("Pause video").performClick()
        rule.onNodeWithTag("review-video-seek").performTouchInput { swipeRight() }
        rule.waitUntil(5_000) { seekInfo().current > seekInfo().range.endInclusive * .65f }
        rule.onNodeWithTag("review-current").performTouchInput { swipeUp() }
        rule.onNodeWithTag("review-current").performTouchInput { doubleClick() }
        rule.onNodeWithContentDescription("Play video").assertIsDisplayed()
        rule.onNodeWithContentDescription("Unmute video").assertIsDisplayed()
        rule.runOnIdle { assertTrue(state.choices.isEmpty()) }
        rule.onNodeWithTag("review-current").performTouchInput { swipeRight() }
        rule.onNodeWithTag("review-video-seek").assertDoesNotExist()
        rule.onNodeWithContentDescription("Undo last choice").performClick()
        rule.onNodeWithTag("review-video-seek").assertIsDisplayed()
        rule.onNodeWithTag("review-current").performTouchInput { swipeLeft() }
        rule.onNodeWithText("Keep").performClick()
        rule.waitUntil(5_000) { state.exitingCount == 0 }
        rule.onNodeWithTag("choice-clip").performClick()
        rule.onNodeWithTag("review-video-seek").assertIsDisplayed()
        rule.waitUntil(10_000) { seekInfo().current > 100f }
        rule.onNodeWithText("Keep video").performClick()
        rule.waitUntil(5_000) { state.trashIds.isEmpty() }
        rule.onNodeWithText("Kept (2)").performClick()
        rule.onNodeWithTag("choice-clip").performClick()
        rule.onNodeWithText("Mark for trash").performClick()
        rule.waitUntil(5_000) { state.trashIds == setOf("clip") }
        rule.onNodeWithText("Marked (1)").performClick()
        rule.runOnIdle { assertTrue(submitted.isEmpty()) }
        rule.onNodeWithText("Move 1 to trash").performClick()
        rule.runOnIdle { assertEquals(listOf("clip"), submitted.single().map { it.id }) }
    }

    @Test fun storageChangesWithoutMovingTheActionTitles() {
        fun center(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center
        fun checkSize(bytes: Long) {
            rule.onNodeWithTag("review-trash-size", useUnmergedTree = true)
                .assertTextEquals(android.text.format.Formatter.formatShortFileSize(instrumentation.targetContext, bytes))
        }
        rule.onNodeWithTag("review-select-clip").performClick()
        checkSize(7_000_000L)
        val review = center("review-action-title")
        val trash = center("trash-action-title")
        val first = center("review-select-still")
        rule.mainClock.autoAdvance = false
        try {
            repeat(6) {
                rule.onNodeWithTag("review-select-still").performClick()
                rule.mainClock.advanceTimeBy(48)
                assertEquals(review, center("review-action-title"))
                assertEquals(trash, center("trash-action-title"))
                assertEquals(first, center("review-select-still"))
                checkSize(if (it % 2 == 0) 12_000_000L else 7_000_000L)
            }
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun directTrashSpringsInOnlyForExplicitSelectionsAndWaitsForConfirmation() {
        fun reviewWidth() = rule.onNodeWithTag("review-start").fetchSemanticsNode().boundsInRoot.width
        rule.onNodeWithTag("review-trash-selected").assertDoesNotExist()
        val full = reviewWidth()
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithTag("review-select-clip").performClick()
            rule.mainClock.advanceTimeBy(96)
            val middle = reviewWidth()
            rule.mainClock.advanceTimeBy(640)
            val settled = reviewWidth()
            assertTrue("Action bar must animate $full -> $middle -> $settled", middle < full && middle > settled)
        } finally { rule.mainClock.autoAdvance = true }
        rule.onNodeWithTag("review-trash-selected").performClick()
        rule.runOnIdle {
            assertEquals(listOf("clip"), submitted.single().map { it.id })
            assertEquals(setOf("clip"), state.selectedIds)
            assertFalse(state.reviewing)
        }
        rule.onNodeWithTag("review-select-still").performClick()
        rule.onNodeWithContentDescription("Move 2 selected to trash").performClick()
        rule.runOnIdle {
            assertEquals(listOf("clip", "still"), submitted.last().map { it.id })
            assertTrue(state.choices.isEmpty())
        }
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithTag("review-trash-selected").assertDoesNotExist()
        assertEquals(full, reviewWidth())
        rule.runOnIdle { assertEquals(2, submitted.size) }
    }

    @Test fun filterChangesOnlyReviewVisibleItemsAndClearPriorSelection() {
        rule.onNodeWithText("Keep or Trash").assertIsDisplayed()
        rule.onNodeWithTag("review-select-still").performClick()
        rule.onNodeWithText("Videos").performClick()
        rule.onNodeWithTag("review-select-still").assertDoesNotExist()
        rule.onNodeWithText("Review 1 video").assertIsDisplayed()
        rule.runOnIdle { assertTrue(state.selectedIds.isEmpty()) }
        rule.onNodeWithText("Photos").performClick()
        rule.onNodeWithTag("review-select-clip").assertDoesNotExist()
        rule.onNodeWithText("Review 1 photo").assertIsDisplayed()
        rule.onNodeWithText("All").performClick()
        rule.onNodeWithText("Review 2 items").assertIsDisplayed()
        rule.onNodeWithText("Videos").performClick()
        rule.onNodeWithText("Review 1 video").performClick()
        rule.runOnIdle { assertEquals(listOf("clip"), state.queue.map { it.id }) }
    }

    @Test fun videoOnlyAlbumCanStartAReview() {
        rule.onNodeWithText("All photos and videos").performClick()
        rule.onNodeWithText("Clips").performClick()
        rule.onNodeWithText("Review 1 video").performClick()
        rule.onNodeWithTag("review-video-seek").assertIsDisplayed()
        rule.runOnIdle { assertEquals(listOf("clip"), state.queue.map { it.id }) }
    }
}
