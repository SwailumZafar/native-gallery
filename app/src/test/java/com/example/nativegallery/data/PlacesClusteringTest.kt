package com.example.nativegallery.data

import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlacesClusteringTest {
    @Test
    fun pinsKeepTheirIdentityWhenANearbyPlaceGetsMorePhotos() {
        val places = PlaceClusterAccumulator()
        places.add(photo("first"), PhotoLocation(24.86, 67.01))
        places.add(photo("second"), PhotoLocation(31.52, 74.35))
        val firstSnapshot = places.snapshot(emptyMap())

        places.add(photo("third"), PhotoLocation(31.55, 74.38))
        val updated = places.snapshot(emptyMap())

        assertEquals(firstSnapshot[1].id, updated[0].id)
        assertEquals(firstSnapshot[0].id, updated[1].id)
        assertEquals(listOf("second", "third"), updated[0].media.map { it.id })
        assertEquals(listOf("second"), firstSnapshot[1].media.map { it.id })
    }

    @Test
    fun nearbyPhotosAcrossTheDateLineKeepTheirCenterNearTheDateLine() {
        val places = PlaceClusterAccumulator()
        places.add(photo("east"), PhotoLocation(0.1, 179.96))
        places.add(photo("west"), PhotoLocation(0.1, -179.96))
        places.add(photo("greenwich"), PhotoLocation(0.1, 0.0))

        val clusters = places.snapshot(emptyMap())
        assertEquals(2, clusters.size)
        assertEquals(listOf("east", "west"), clusters.first().media.map { it.id })
        assertTrue(abs(clusters.first().longitude) > 179.9)
    }

    private fun photo(id: String) = MediaItem(
        id = id,
        albumId = "camera",
        type = MediaType.Photo,
        title = id,
        dateLabel = "Today"
    )
}
