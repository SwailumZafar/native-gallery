package com.example.nativegallery.ui

import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewStorageTest {
    private fun item(id: String, bytes: Long?, video: Boolean = false) = MediaItem(
        id, "camera", if (video) MediaType.Video else MediaType.Photo, id, "Today",
        isVideo = video, fileSizeBytes = bytes
    )

    @Test fun totalsMixedSelectionsAboveFourGiB() {
        val selection = listOf(item("v", 5_000_000_000, true), item("p", 5_000_000))
        assertEquals(ReviewStorage(5_005_000_000, false), reviewStorage(selection))
    }

    @Test fun partialMetadataOnlyReportsAKnownLowerBound() {
        val unknown = listOf(item("a", null), item("b", 0L), item("c", -1))
        assertEquals(ReviewStorage(0L, true), reviewStorage(unknown))
        assertEquals(ReviewStorage(235L, true), reviewStorage(unknown + item("d", 235L)))
    }
}
