package com.example.nativegallery.ui

import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.*
import org.junit.Test

class LockedAlbumPolicyTest {
    @Test fun entryPromptsOnlyWhenBiometricAccessIsAllowed() {
        assertTrue(shouldPromptOnLockedMediaEntry(false, true, true, false, 0))
        assertFalse(shouldPromptOnLockedMediaEntry(true, true, true, false, 0))
        assertFalse(shouldPromptOnLockedMediaEntry(false, false, true, false, 0))
        assertFalse(shouldPromptOnLockedMediaEntry(false, true, false, false, 0))
        assertFalse(shouldPromptOnLockedMediaEntry(false, true, true, true, 0))
        assertFalse(shouldPromptOnLockedMediaEntry(false, true, true, false, 1000))
    }
    @Test fun pickerListsRealFoldersByNameAndExcludesAlreadyLockedMediaFromCounts() {
        val albums = listOf(Album("b", "Trips", 999, emptyList()), Album("a", "Camera", 999, emptyList()),
            Album("all", "All photos", 999, emptyList(), isAllPhotos = true), Album("smart", "Smart", 999, emptyList(), isSmart = true))
        val media = listOf(MediaItem("one", "a", MediaType.Photo, "Fixture", ""),
            MediaItem("two", "a", MediaType.Photo, "Fixture", ""), MediaItem("three", "b", MediaType.Video, "Fixture", ""))
        val result = buildLockableAlbums(albums, media, setOf("one", "three"))
        assertEquals(listOf("Camera", "Trips"), result.map { it.name })
        assertEquals(listOf(1, 0), result.map { it.itemCount })
    }
}
