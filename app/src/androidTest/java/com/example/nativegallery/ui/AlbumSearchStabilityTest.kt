package com.example.nativegallery.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertTrue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.nativegallery.model.Album
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AlbumSearchStabilityTest {
    @get:Rule val rule = createComposeRule()

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    @Test fun aMatchingCoverMovesAcrossColumnsAndRowsAndReturnsOnClear() {
        TestScreenAwake.enable()
        val albums = (1..6).map { Album("motion-$it", "Folder $it", 1, emptyList()) }
        var matches by mutableStateOf(albums)
        var query by mutableStateOf("")
        rule.setContent {
            GalleryTheme {
                AlbumsScreen(matches, AlbumLayoutMode.Basic, {}, {}, {}, {},
                    onAlbumClick = { _, _ -> }, onAlbumBoundsChanged = { _, _ -> },
                    contentPadding = PaddingValues(0.dp), listState = rememberLazyGridState(),
                    searchQuery = query, onSearchQueryChange = { query = it })
            }
        }
        fun position(album: Album) = rule.onNodeWithTag(albumGridKey(album.id), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center
        val target = albums.maxBy { position(it).x + position(it).y }
        val original = position(target)
        val field = rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { query = target.name; matches = listOf(target) }
            rule.mainClock.advanceTimeBy(96)
            val middle = position(target)
            rule.mainClock.advanceTimeBy(700)
            val end = position(target)
            assertTrue("Horizontal movement: $original -> $middle -> $end", middle.x < original.x && middle.x > end.x)
            assertTrue("Vertical movement: $original -> $middle -> $end", middle.y < original.y && middle.y > end.y)
            rule.runOnUiThread { query = ""; matches = albums }
            rule.mainClock.advanceTimeBy(96)
            val returning = position(target)
            assertTrue("Clear reverses the placement", returning.x > end.x && returning.x < original.x)
            rule.mainClock.advanceTimeBy(700)
            assertEquals(original, position(target))
            assertEquals(field, rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot)
            rule.runOnUiThread { query = "nothing"; matches = emptyList() }
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithText("No matching albums.").assertIsDisplayed()
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun previousRowsRemainWhileTypingButNeverAfterTheLibraryChanges() {
        TestScreenAwake.enable()
        val albums = listOf("Nightcore", "Night sky", "Camera").map { Album(it, it, 1, emptyList()) }
        var index by mutableStateOf<GallerySearchIndex?>(GallerySearchIndex.build(emptyList(), albums))
        var query by mutableStateOf("night")
        var visible by mutableStateOf<List<String>>(emptyList())
        rule.setContent {
            val result = rememberGallerySearchResult(index, query)
            SideEffect { visible = result?.albums.orEmpty().map { it.id } }
        }
        rule.waitUntil(5_000) { visible.size == 2 }
        rule.mainClock.autoAdvance = false
        for (prefix in listOf("nightc", "nightco", "nightcor", "nightcore")) {
            rule.runOnUiThread { query = prefix }
            rule.mainClock.advanceTimeBy(48)
            assertEquals(listOf("Nightcore", "Night sky"), visible)
        }
        rule.mainClock.autoAdvance = true
        rule.waitUntil(5_000) { visible == listOf("Nightcore") }
        rule.runOnUiThread { index = null }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), visible)
    }
}
