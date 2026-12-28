package com.example.nativegallery.ui

import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumEntryPreloadTest {
    @Test fun aLargeFirstAlbumDoesNotStarveOtherVisibleAlbums() {
        fun video(id: String) = MediaItem(id, "clips", MediaType.Video, id, "Today", isVideo = true)
        val large = (1..120).map { video("clip-$it") }
        val later = listOf(large.first(), video("night"))
        val result = albumEntryPreviews(listOf(large, emptyList(), later, listOf(video("last"))))
        assertEquals(96, result.size)
        assertEquals(listOf("clip-1", "last", "clip-2", "night"), result.take(4).map { it.id })
        assertEquals(96, result.map { it.id }.distinct().size)
    }

    private val albums = (0..12).map { Album("album-$it", "Album $it", 10, emptyList()) }

    @Test fun bigTilesHaveASeparateHeroAndFullWidthFooter() {
        val rows = AlbumGridRows(6, 2, hero = true)
        assertEquals(listOf(0, 1, 2, 2, 3, 3, 4, 5, 6), (0..8).map(rows::row))
        assertEquals(listOf(0, 1, 2, 4, 6, 7, 8), (0..6).map(rows::firstIndex))
    }

    @Test fun allGridWidthsResolveEachRowIncludingIncompleteAndEmptyResults() {
        for (count in 0..25) for (columns in 1..5) for (hero in listOf(true, false)) {
            val grid = AlbumGridRows(count, columns, hero)
            for (index in 0..count + 2) {
                val row = grid.row(index)
                assertEquals(row, grid.row(grid.firstIndex(row)))
                assertTrue(grid.firstIndex(row) <= index)
            }
            assertEquals(count + 1, grid.firstIndex(grid.row(count + 1)))
        }
    }

    @Test fun gridKeysPreserveHyphenatedIdsAndVisualOrderAcrossLayouts() {
        val visible = listOf(8, 2, 8).map { albumGridKey(albums[it].id) }
        assertEquals(listOf(albums[8], albums[2]), albumEntryPreloadCandidates(albums.associateBy { it.id }, visible))
    }

    @Test fun staleKeysAreIgnoredAndWarmupIsBounded() {
        val byId = albums.associateBy { it.id }
        assertEquals(emptyList<Album>(), albumEntryPreloadCandidates(byId, listOf("header", albumGridKey("missing"))))
        assertEquals(albums.take(8), albumEntryPreloadCandidates(byId, albums.map { albumGridKey(it.id) }))
    }
}
