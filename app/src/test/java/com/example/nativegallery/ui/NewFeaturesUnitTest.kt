package com.example.nativegallery.ui

import com.example.nativegallery.data.formatCoordinate
import com.example.nativegallery.data.haversineKm
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class NewFeaturesUnitTest {
    private fun photo(id: String, date: LocalDate): MediaItem {
        val millis = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return MediaItem(
            id = id,
            albumId = "cam",
            type = MediaType.Photo,
            title = "IMG_$id.jpg",
            dateLabel = date.toString(),
            sortTimestampMillis = millis
        )
    }

    @Test
    fun computeFlashbacks_findsExactAndNearDayPastMemories() {
        val today = LocalDate.of(2026, 11, 11)
        val media = listOf(
            photo("cur", today),
            photo("exact1", LocalDate.of(2025, 11, 11)),
            photo("exact2", LocalDate.of(2024, 11, 11)),
            photo("near3", LocalDate.of(2023, 11, 10)),
            photo("far", LocalDate.of(2023, 6, 1))
        )

        val groups = computeFlashbacks(media, emptySet(), today)
        assertEquals(3, groups.size)
        assertEquals(1, groups[0].yearsAgo)
        assertEquals("1 Year Ago Today", groups[0].title)
        assertEquals(2, groups[1].yearsAgo)
        assertEquals("2 Years Ago Today", groups[1].title)
        assertEquals(3, groups[2].yearsAgo)
        assertTrue(groups[2].title.contains("Around This Day"))
    }

    @Test
    fun haversineAndFormatCoordinatesWorkCorrectly() {
        val dist = haversineKm(33.6844, 73.0479, 33.7294, 73.0931) // ~6.5 km
        assertTrue("Expected distance ~6.5 km, got $dist", dist in 4.0..9.0)
        assertEquals("33.68° N, 73.05° E", formatCoordinate(33.6844, 73.0479))
        assertEquals("33.87° S, 151.21° E", formatCoordinate(-33.8688, 151.2093))
    }

    @Test
    fun computeDailyStory_buildsRotatingHighlightStoryWhenCandidatesExist() {
        val today = LocalDate.of(2026, 12, 6)
        val favorites = setOf("p1", "p2", "p3", "p4")
        val media = listOf(
            photo("p1", today.minusDays(2)).copy(width = 2000, height = 1500),
            photo("p2", today.minusDays(4)).copy(width = 2000, height = 1500),
            photo("p3", today.minusDays(6)).copy(width = 2000, height = 1500),
            photo("p4", today.minusDays(10)).copy(width = 2000, height = 1500),
            photo("p5", today.minusYears(1)).copy(width = 2000, height = 1500),
            photo("p6", today.minusYears(1)).copy(width = 2000, height = 1500)
        )

        assertNull(computeDailyStory(emptyList(), emptySet(), emptyList(), emptyList(), today))

        val flashbacks = computeFlashbacks(media, favorites, today)
        val storyDayA = computeDailyStory(media, favorites, emptyList(), flashbacks, today)
        val storyDayB = computeDailyStory(media, favorites, emptyList(), flashbacks, today.plusDays(1))

        assertNotNull(storyDayA)
        assertNotNull(storyDayB)
        assertTrue(storyDayA!!.id.startsWith("daily:"))
        assertTrue(storyDayA.media.isNotEmpty())
        assertTrue(storyDayA.highlights.isNotEmpty())
        assertNotEquals(storyDayA.id, storyDayB!!.id)
    }

    @Test
    fun computeMomentSpotlights_buildsExpectedCuratedReels() {
        val today = LocalDate.of(2026, 12, 6)
        val favorites = setOf("f1", "f2", "f3")
        val photos = listOf(
            photo("f1", today.minusDays(3)).copy(relativePath = "DCIM/Camera/"),
            photo("f2", today.minusDays(5)).copy(relativePath = "DCIM/Camera/"),
            photo("f3", today.minusDays(8)).copy(relativePath = "DCIM/Camera/"),
            photo("r4", today.minusDays(12)).copy(relativePath = "DCIM/Camera/"),
            photo("v1", today.minusDays(1)).copy(
                type = MediaType.Video,
                isVideo = true,
                durationMillis = 12_000L
            ),
            photo("v2", today.minusDays(2)).copy(
                type = MediaType.Video,
                isVideo = true,
                durationMillis = 20_000L
            )
        )

        val reels = computeMomentSpotlights(photos, favorites, today)
        val ids = reels.map { it.id }
        assertTrue("spotlight:favorites" in ids)
        assertTrue("spotlight:recent30" in ids)
        assertTrue("spotlight:videos" in ids)
        assertTrue("spotlight:year:2026" in ids)
    }

    @Test
    fun hiddenAlbumsLabelsAndOrderingRespectSingularPluralAndSortHiddenFirst() {
        assertEquals("None hidden", hiddenAlbumsBadgeLabel(0))
        assertEquals("1 album hidden", hiddenAlbumsBadgeLabel(1))
        assertEquals("3 albums hidden", hiddenAlbumsBadgeLabel(3))

        assertEquals("Choose albums to hide from Photos and Albums.", hiddenAlbumsSummary(0, 0))
        assertEquals("1 album and 1 item is hidden from the gallery.", hiddenAlbumsSummary(1, 1))
        assertEquals("1 album and 5 items are hidden from the gallery.", hiddenAlbumsSummary(1, 5))
        assertEquals("2 albums and 14 items are hidden from the gallery.", hiddenAlbumsSummary(2, 14))

        assertEquals("1 item", hiddenAlbumRowLabel(1, checked = false))
        assertEquals("Hidden album · 1 item", hiddenAlbumRowLabel(1, checked = true))
        assertEquals("Hidden album · 12 items", hiddenAlbumRowLabel(12, checked = true))

        val albums = listOf(
            com.example.nativegallery.model.Album("a", "Camera", 10, emptyList()),
            com.example.nativegallery.model.Album("b", "Secret", 4, emptyList()),
            com.example.nativegallery.model.Album("c", "Trips", 8, emptyList())
        )
        assertEquals(listOf("b", "a", "c"), orderAlbumsForHiddenItems(albums, setOf("b")).map { it.id })
    }

    @Test
    fun cleanupHelpersGroupExactMetadataDuplicatesAndFormatSizes() {
        val dup1 = photo("d1", LocalDate.of(2026, 12, 1)).copy(fileSizeBytes = 4_000_000L, width = 1080, height = 1920, mimeType = "image/jpeg")
        val dup2 = photo("d2", LocalDate.of(2026, 12, 2)).copy(fileSizeBytes = 4_000_000L, width = 1080, height = 1920, mimeType = "image/jpeg")
        val unique = photo("u1", LocalDate.of(2026, 12, 3)).copy(fileSizeBytes = 2_500_000L, width = 1080, height = 1920, mimeType = "image/jpeg")
        val zeroSize = photo("z1", LocalDate.of(2026, 12, 4)).copy(fileSizeBytes = 0L)

        val groups = potentialDuplicateGroups(listOf(dup1, dup2, unique, zeroSize, zeroSize.copy(id = "z2")))
        assertEquals(1, groups.size)
        assertEquals(listOf("d1", "d2"), groups.single().map { it.id })

        assertEquals("512 B", cleanupFileSize(512L))
        assertTrue(cleanupFileSize(1_536L).contains("KB"))
        assertTrue(cleanupFileSize(5_242_880L).contains("MB"))
    }
}
