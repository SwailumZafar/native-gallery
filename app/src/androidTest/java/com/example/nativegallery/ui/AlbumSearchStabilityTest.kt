package com.example.nativegallery.ui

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
