@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.GalleryPalette
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.ui.theme.GalleryTheme
import com.example.nativegallery.ui.theme.galleryColorScheme
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HeaderOverflowThemeDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun photosDotsFollowTheSearchIcon() = verifyHeader(albums = false)
    @Test fun albumsDotsFollowTheCreateIcon() = verifyHeader(albums = true)
    @Test fun detailDotsFollowTheBackIcon() = verifyHeader(albums = true, detail = true)

    private fun verifyHeader(albums: Boolean, detail: Boolean = false) {
        TestScreenAwake.enable()
        var palette by mutableStateOf(GalleryPalette.Iris)
        var dark by mutableStateOf(false)
        rule.setContent {
            GalleryTheme(darkTheme = dark, palette = palette) {
                if (detail) {
                    AlbumDetailScreen(
                        Album("fixture", "Sample", 0, emptyList()), emptyList(), PaddingValues(0.dp),
                        rememberLazyListState(), onBack = {}, gridMode = AlbumDetailGridMode.entries.first(),
                        onGridModeChange = {}, sortMode = AlbumDetailSortMode.Newest, onSortModeChange = {},
                        onMediaClick = { _, _, _, _ -> }
                    )
                } else if (albums) {
                    AlbumsScreen(listOf(Album("fixture", "Sample", 1, emptyList())), AlbumLayoutMode.Basic,
                        {}, {}, {}, {}, onAlbumClick = { _, _ -> }, onAlbumBoundsChanged = { _, _ -> },
                        contentPadding = PaddingValues(0.dp), listState = rememberLazyGridState())
                } else {
                    PhotosScreen(emptyList(), contentPadding = PaddingValues(0.dp),
                        listState = rememberLazyListState(), searchQuery = "", onSearchQueryChange = {})
                }
            }
        }
        val label = if (albums) "Album options" else "Photo options"
        val options = rule.onNodeWithContentDescription(label)
        options.assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        for (theme in GalleryPalette.entries) for (night in listOf(false, true)) {
            rule.runOnIdle { palette = theme; dark = night }
            rule.waitForIdle()
            val colors = galleryColorScheme(theme, night)
            val expected = if (albums) colors.onBackground else colors.onSurface
            // Sample the fully opaque middle dot, not the anti-aliased edge.
            val pixels = options.captureToImage().toPixelMap()
            val actual = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue("$label for $theme, dark=$night expected $expected but found $actual",
                matches(expected, actual))
        }
    }

    private fun matches(a: Color, b: Color): Boolean =
        abs(a.red - b.red) < .015f && abs(a.green - b.green) < .015f && abs(a.blue - b.blue) < .015f
}
