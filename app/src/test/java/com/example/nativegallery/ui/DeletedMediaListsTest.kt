package com.example.nativegallery.ui

import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.model.RecentlyDeletedMedia
import org.junit.Assert.*
import org.junit.Test

class DeletedMediaListsTest {
    private fun photo(id: String) = MediaItem(id, "album", MediaType.Photo, id, "")
    private val locked = photo("protected")
    private val stale = locked.copy(title = "stale row")
    private val public = photo("public")
    private val local = photo("local")
    private val legacy = photo("legacy")
    private val deleted = mapOf(locked.id to 14L, local.id to 30L, legacy.id to 11L)
    private val system = listOf(RecentlyDeletedMedia(public, 21), RecentlyDeletedMedia(stale, 7))
    private val current = listOf(stale, public, local, legacy).associateBy { it.id }

    @Test fun onlyTheAuthenticatedListGetsEncryptedAndLegacyPrivateRows() {
        val lists = deletedMediaLists(deleted, system, current, mapOf(locked.id to locked), setOf(legacy.id), true)
        assertEquals(listOf(locked, legacy), lists.lockedItems.map { it.mediaItem })
        assertEquals(listOf(local, public), lists.publicItems.map { it.mediaItem })
    }

    @Test fun coldStartNeverPublishesStaleCopiesBeforeTheVaultIndexArrives() {
        val lists = deletedMediaLists(deleted, system, current, emptyMap(), emptySet(), false)
        assertEquals(listOf(public), lists.publicItems.map { it.mediaItem })
        assertTrue(lists.lockedItems.isEmpty())
    }
}
