package com.example.nativegallery.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.AlbumArrangementRepository
import com.example.nativegallery.data.GallerySettingsRepository
import com.example.nativegallery.data.GalleryTileShape
import com.example.nativegallery.data.SmartAlbumRule
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.ui.components.GalleryTileShapes
import com.example.nativegallery.ui.components.clipGalleryTile
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GalleryCustomizationDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun removedShapesFallBackWithoutResettingOtherPreferences() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "shape-upgrade-${System.nanoTime()}"
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(file: String, mode: Int) = target.getSharedPreferences(name, mode)
        }
        try {
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            preferences.edit()
                .putString("album_tile_shape", "Original")
                .putString("media_tile_shape", "Octagon").commit()
            val repository = GallerySettingsRepository(context)
            val settings = repository.initialSettings()
            assertEquals(GalleryTileShape.Rounded, settings.albumTileShape)
            assertEquals(GalleryTileShape.Octagon, settings.mediaTileShape)
            assertEquals(listOf("Rounded", "Circle", "Square", "Octagon"),
                GalleryTileShape.entries.map { it.label })
            preferences.edit().putString("media_tile_shape", "Original").commit()
            assertEquals(GalleryTileShape.Square, repository.initialSettings().mediaTileShape)
        } finally {
            target.deleteSharedPreferences(name)
        }
    }

    @Test fun aSmartAlbumPresetBuildsAnExplicitRule() {
        var result: SmartAlbumRule? = null
        rule.setContent {
            GalleryTheme { SmartAlbumDialog(onDismiss = {}, onCreate = { result = it }) }
        }
        rule.onNodeWithText("Recent videos").performScrollTo().performClick()
        rule.onNodeWithText("Create album").performClick()
        rule.runOnIdle {
            assertEquals("Recent videos", result?.name)
            assertEquals("Videos", result?.mediaType)
            assertEquals(30, result?.pastDays)
        }
    }

    @Test fun draggingAnAlbumSettlesInItsNewSlotAndTheTileOpensThere() =
        verifyAlbumSwap(AlbumLayoutMode.Basic)

    @Test fun swappingABigOctagonCoverKeepsTheAlbumInItsDestinationSlot() =
        verifyAlbumSwap(AlbumLayoutMode.BigTiles)

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    private fun verifyAlbumSwap(layout: AlbumLayoutMode) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "album-reorder-${System.nanoTime()}"
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(file: String, mode: Int) = target.getSharedPreferences(name, mode)
        }
        var opened: String? = null
        try {
            rule.setContent {
                GalleryTheme {
                    CompositionLocalProvider(LocalContext provides context) {
                        GalleryTileShapes(GalleryTileShape.Octagon, GalleryTileShape.Square) {
                            AlbumsScreen(
                                albums = listOf(
                                    Album("first", "First fixture", 1, emptyList()),
                                    Album("second", "Second fixture", 2, emptyList())
                                ),
                                layoutMode = layout,
                                onLayoutModeChange = {}, onOpenHiddenItems = {}, onOpenLockedMedia = {},
                                onOpenRecentlyDeleted = {}, onAlbumClick = { album, _ -> opened = album.id },
                                onAlbumBoundsChanged = { _, _ -> }, contentPadding = PaddingValues(0.dp),
                                listState = rememberLazyGridState()
                            )
                        }
                    }
                }
            }
            val first = rule.onNodeWithTag(albumGridKey("first")).assertIsDisplayed()
            val second = rule.onNodeWithTag(albumGridKey("second")).assertIsDisplayed()
            val start = first.fetchSemanticsNode().boundsInRoot.center
            val targetSlot = second.fetchSemanticsNode().boundsInRoot.center
            first.performTouchInput {
                down(center)
                advanceEventTime(700)
                moveBy((targetSlot - start) * 0.5f)
                moveBy((targetSlot - start) * 0.5f)
                up()
            }
            rule.waitForIdle()
            assertEquals(listOf("second", "first"), AlbumArrangementRepository(context).load().orderIds)
            val landed = first.fetchSemanticsNode().boundsInRoot.center
            assertEquals(targetSlot.x, landed.x, 2f)
            assertEquals(targetSlot.y, landed.y, 2f)
            rule.onNodeWithText("First fixture").performClick()
            rule.runOnIdle { assertEquals("first", opened) }
        } finally {
            target.deleteSharedPreferences(name)
        }
    }

    @Test fun photoShapeMorphKeepsTheOriginalContentVisibleAcrossRetargeting() {
        val shape = mutableStateOf(GalleryTileShape.Square)
        rule.setContent {
            GalleryTileShapes(GalleryTileShape.Rounded, shape.value) {
                Box(Modifier.size(100.dp).testTag("shape-fixture").background(Color.Black)) {
                    Box(Modifier.size(100.dp).clipGalleryTile(0.dp).background(Color.Red))
                }
            }
        }
        val fixture = rule.onNodeWithTag("shape-fixture")
        assertTrue(fixture.captureToImage().toPixelMap()[4, 4].red > .9f)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { shape.value = GalleryTileShape.Octagon }
        repeat(5) {
            rule.mainClock.advanceTimeBy(32)
            val pixels = fixture.captureToImage().toPixelMap()
            assertTrue(pixels[pixels.width / 2, pixels.height / 2].red > .9f)
        }
        rule.runOnUiThread { shape.value = GalleryTileShape.Circle }
        rule.mainClock.advanceTimeBy(350)
        val circle = fixture.captureToImage().toPixelMap()
        assertTrue(circle[4, 4].red < .1f)
        assertTrue(circle[circle.width / 2, circle.height / 2].red > .9f)
        rule.runOnUiThread { shape.value = GalleryTileShape.Square }
        rule.mainClock.advanceTimeBy(350)
        assertTrue(fixture.captureToImage().toPixelMap()[4, 4].red > .9f)
        rule.mainClock.autoAdvance = true
    }

}
