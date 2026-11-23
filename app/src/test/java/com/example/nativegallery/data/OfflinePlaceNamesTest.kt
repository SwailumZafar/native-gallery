package com.example.nativegallery.data

import org.junit.Assert.*
import org.junit.Test

class OfflinePlaceNamesTest {
    @Test fun choosesTheNearestCityAcrossGridBoundaries() {
        val nearby = NearbyCity("Nearby", "PK", 25.001, 67.001)
        val index = NearbyCityIndex(listOf(NearbyCity("Farther", "PK", 24.7, 67.0), nearby))
        assertEquals(nearby, index.nearest(24.999, 66.999))
    }

    @Test fun wrapsTheDateLine() {
        val city = NearbyCity("Island", "FJ", -16.0, -179.99)
        assertEquals(city, NearbyCityIndex(listOf(city)).nearest(-16.0, 179.99))
    }

    @Test fun doesNotInventANameForRemoteOrInvalidCoordinates() {
        val index = NearbyCityIndex(listOf(NearbyCity("Karachi", "PK", 24.86, 67.01)))
        assertNull(index.nearest(0.0, 0.0))
        assertNull(index.nearest(Double.NaN, 67.0))
        assertNull(index.nearest(95.0, 67.0))
    }
}
