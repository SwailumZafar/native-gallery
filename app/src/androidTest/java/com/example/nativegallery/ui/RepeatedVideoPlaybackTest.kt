package com.example.nativegallery.ui

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertTrue

/** Uses a synthetic clip in the app's cache; never touches the user's video library. */
@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@RunWith(AndroidJUnit4::class)
class RepeatedVideoPlaybackTest {
    @org.junit.Before fun keepTestWindowAwake() = TestScreenAwake.enable()
    @get:Rule val composeRule = createComposeRule()

    @Test fun sideGestureIndicatorsAppearAcrossFromTheFingerInBothLayoutDirections() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        val originalVolume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val file = File(context.cacheDir, "opposite-side-controls.mp4")
        instrumentation.context.assets.open("reopen-video.mp4").use { input -> file.outputStream().use { input.copyTo(it) } }
        val video = MediaItem("opposite-controls", "fixture", MediaType.Video, "Gesture fixture", "",
            contentUri = Uri.fromFile(file), isVideo = true, width = 160, height = 96,
            durationMillis = 8_000, mimeType = "video/mp4")
        var visible by mutableStateOf(true)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        try {
            composeRule.setContent { GalleryTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    if (visible) PhotoViewerOverlay(listOf(video), video, true,
                        onClose = { _, _, _ -> visible = false }, onDelete = { _, _ -> }, startVideosMuted = true)
                }
            } }
            composeRule.mainClock.autoAdvance = false
            composeRule.waitUntil(10_000) {
                composeRule.mainClock.advanceTimeBy(32)
                composeRule.onAllNodesWithContentDescription("Pause video").fetchSemanticsNodes().isNotEmpty()
            }
            listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { layout ->
                composeRule.runOnUiThread { direction = layout }
                composeRule.mainClock.advanceTimeBy(400)
                val stage = composeRule.onNodeWithTag("video-gesture-surface")
                stage.performTouchInput { swipe(Offset(16f, height * .65f), Offset(16f, height * .35f), 350) }
                composeRule.mainClock.advanceTimeBy(180)
                val bounds = stage.getUnclippedBoundsInRoot()
                val middle = (bounds.left + bounds.right) / 2
                val brightness = composeRule.onNodeWithTag("video-brightness-indicator").getUnclippedBoundsInRoot()
                assertTrue("Left-hand brightness gesture should show its indicator on the right ($layout)", brightness.left > middle)
                stage.performTouchInput { swipe(Offset(width - 16f, height * .65f), Offset(width - 16f, height * .35f), 350) }
                composeRule.mainClock.advanceTimeBy(180)
                val volume = composeRule.onNodeWithTag("video-volume-indicator").getUnclippedBoundsInRoot()
                assertTrue("Right-hand volume gesture should show its indicator on the left ($layout)", volume.right < middle)
            }
        } finally {
            composeRule.runOnUiThread { visible = false }
            composeRule.mainClock.advanceTimeBy(32)
            composeRule.waitForIdle()
            audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, originalVolume, 0)
            file.delete()
        }
    }

    @Test fun videoStartsAndAdvancesAcrossRepeatedReopens() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.cacheDir, "reopen-video-test.mp4")
        instrumentation.context.assets.open("reopen-video.mp4").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val item = MediaItem("reopen-test", "test", MediaType.Video, "Reopen fixture", "Test",
            contentUri = Uri.fromFile(file), isVideo = true, width = 160, height = 96,
            durationMillis = 8_000, mimeType = "video/mp4")
        var visible by mutableStateOf(false)
        try {
            composeRule.setContent {
                GalleryTheme(darkTheme = true) {
                    if (visible) PhotoViewerOverlay(listOf(item), item, true,
                        onClose = { _, _, _ -> visible = false }, onDelete = { _, _ -> },
                        startVideosMuted = true)
                }
            }
            // Playback progress deliberately never becomes idle. Drive Compose frames explicitly
            // instead of asking Espresso to advance the clock until a playing video is idle.
            composeRule.mainClock.autoAdvance = false
            repeat(4) { cycle ->
                composeRule.runOnUiThread { visible = true }
                composeRule.waitUntil(10_000) {
                    composeRule.mainClock.advanceTimeBy(32)
                    composeRule.onAllNodesWithContentDescription("Pause video").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitUntil(5_000) {
                    composeRule.mainClock.advanceTimeBy(32)
                    composeRule.onAllNodesWithText("0:01").fetchSemanticsNodes().isNotEmpty()
                }
                if (cycle == 0) {
                    val seek = composeRule.onNodeWithContentDescription("Video seek")
                    val target = seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
                        .range.endInclusive * 0.65f
                    seek.performSemanticsAction(SemanticsActions.SetProgress) { it(target) }
                    repeat(12) {
                        composeRule.mainClock.advanceTimeByFrame()
                        assertTrue(
                            "Seeking during playback must keep the pause control visible",
                            composeRule.onAllNodesWithContentDescription("Pause video").fetchSemanticsNodes().isNotEmpty()
                        )
                    }
                    composeRule.waitUntil(5_000) {
                        composeRule.mainClock.advanceTimeBy(32)
                        seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > target
                    }
                }
                composeRule.runOnUiThread { visible = false }
                composeRule.mainClock.advanceTimeBy(32)
                composeRule.waitForIdle()
                // Also cover a reopen beyond the old two-second codec-release deadline.
                if (cycle == 1) Thread.sleep(2_500)
            }
        } finally {
            composeRule.runOnUiThread { visible = false }
            composeRule.mainClock.advanceTimeBy(32)
            composeRule.waitForIdle()
            file.delete()
        }
    }

    @Test fun swipingFromPhotoToVideoStartsPlaybackAcrossRepeatedPageChanges() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.cacheDir, "pager-video-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val clip = File(directory, "clip.mp4")
        instrumentation.context.assets.open("reopen-video.mp4").use { input -> clip.outputStream().use { input.copyTo(it) } }
        val photoFile = File(directory, "photo.png")
        val bitmap = android.graphics.Bitmap.createBitmap(160, 96, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        photoFile.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        val photo = MediaItem("pager-photo", "fixture", MediaType.Photo, "Pager photo fixture", "", contentUri = Uri.fromFile(photoFile), width = 160, height = 96)
        val video = MediaItem("pager-video", "fixture", MediaType.Video, "Pager video fixture", "", contentUri = Uri.fromFile(clip),
            isVideo = true, width = 160, height = 96, durationMillis = 8_000, mimeType = "video/mp4")
        var visible by mutableStateOf(true)
        try {
            composeRule.setContent { GalleryTheme(darkTheme = true) {
                if (visible) PhotoViewerOverlay(listOf(photo, video), photo, true, onClose = { _, _, _ -> visible = false }, onDelete = { _, _ -> }, startVideosMuted = true)
            } }
            composeRule.mainClock.autoAdvance = false
            repeat(3) {
                composeRule.mainClock.advanceTimeBy(400)
                composeRule.onNodeWithTag(ViewerMediaStageTestTag).performTouchInput { swipeLeft(durationMillis = 350) }
                composeRule.waitUntil(10_000) {
                    composeRule.mainClock.advanceTimeBy(32)
                    composeRule.onAllNodesWithContentDescription("Pause video").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitUntil(5_000) {
                    composeRule.mainClock.advanceTimeBy(32)
                    composeRule.onAllNodesWithText("0:01").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithTag(ViewerMediaStageTestTag).performTouchInput { swipeRight(durationMillis = 350) }
                composeRule.waitUntil(5_000) {
                    composeRule.mainClock.advanceTimeBy(32)
                    composeRule.onAllNodesWithContentDescription("Pause video").fetchSemanticsNodes().isEmpty()
                }
            }
        } finally {
            composeRule.runOnUiThread { visible = false }; composeRule.mainClock.advanceTimeBy(32); composeRule.waitForIdle()
            directory.deleteRecursively()
        }
    }
}
