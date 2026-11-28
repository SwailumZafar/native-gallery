package com.example.nativegallery.ui

import org.junit.Assert.*
import org.junit.Test

class PeopleDisplaySettingsTest {
    @Test fun minimumSliderIncludesBothEndsAndKeepsSmallValuesReachableInLargeLibraries() {
        assertEquals(1, peopleMinimumAt(0f, 20_000))
        assertEquals(20_000, peopleMinimumAt(1f, 20_000))
        listOf(1, 2, 3, 10, 50, 971, 20_000).forEach { minimum ->
            assertEquals(minimum, peopleMinimumAt(peopleMinimumPosition(minimum, 20_000), 20_000))
        }
        assertTrue(peopleMinimumPosition(10, 20_000) > .2f)
    }
}
