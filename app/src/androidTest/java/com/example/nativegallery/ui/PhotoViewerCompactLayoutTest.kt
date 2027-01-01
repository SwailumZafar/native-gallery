package com.example.nativegallery.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@RunWith(AndroidJUnit4::class)
class PhotoViewerCompactLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun compactLandscapeViewportKeepsEveryViewerActionOnScreen() {
        val mediaItem = MediaItem(
            id = "compact-landscape-photo",
            albumId = "test",
            type = MediaType.Photo,
            title = "Compact landscape fixture",
            dateLabel = "Test"
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            GalleryTheme(darkTheme = true) {
                Box(
                    modifier = Modifier
                        .size(width = CompactWidth, height = CompactHeight)
                        .testTag(ViewportTag)
                ) {
                    PhotoViewerOverlay(
                        mediaItems = listOf(mediaItem),
                        mediaItem = mediaItem,
                        visible = true,
                        onClose = { _, _, _ -> },
                        onDelete = { _, _ -> }
                    )
                }
            }
        }

        val actionBar = composeRule.onNodeWithTag(ViewerActionSectionTestTag)
        composeRule.mainClock.advanceTimeBy(64L)
        val actionBarEnteringTop = actionBar.fetchSemanticsNode().boundsInRoot.top
        composeRule.mainClock.autoAdvance = true

        val viewport = composeRule.onNodeWithTag(ViewportTag).fetchSemanticsNode().boundsInRoot
        val mediaStage = composeRule.onNodeWithTag(ViewerMediaStageTestTag).fetchSemanticsNode().boundsInRoot
        val actionSection = actionBar.fetchSemanticsNode().boundsInRoot
        assertTrue("The action bar should glide in on the first open", actionBarEnteringTop > actionSection.top)
        assertTrue("The media stage should keep the opening hero's full-screen top", mediaStage.top <= viewport.top + 1f)
        assertTrue(
            "The media stage should remain full-screen beneath the unified bottom chrome",
            mediaStage.bottom >= viewport.bottom - 1f && mediaStage.bottom >= actionSection.bottom
        )
        assertTrue("The action section should span the viewer width", actionSection.width >= viewport.width * 0.95f)

        ViewerActions.forEach { action ->
            composeRule.onNodeWithContentDescription(action).assertIsDisplayed()
            val actionBounds = composeRule
                .onNodeWithContentDescription(action)
                .fetchSemanticsNode()
                .boundsInRoot
            assertTrue("$action must fit inside the compact landscape viewport", viewport.contains(actionBounds))
        }
    }

    private fun Rect.contains(other: Rect): Boolean {
        return other.left >= left &&
            other.top >= top &&
            other.right <= right &&
            other.bottom <= bottom
    }

    private companion object {
        val CompactWidth = 360.dp
        val CompactHeight = 240.dp
        const val ViewportTag = "compact-viewer-viewport"
        val ViewerActions = listOf("Favorite", "Edit photo", "Share", "Delete")
    }
}
