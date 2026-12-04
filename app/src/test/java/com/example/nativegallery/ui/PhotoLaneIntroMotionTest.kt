package com.example.nativegallery.ui

import org.junit.Assert.*
import org.junit.Test

class PhotoLaneIntroMotionTest {
    @Test fun introIsExactlyHalfASecondLonger() {
        assertEquals(2100L, PhotoLaneIntroMotion.TotalMillis)
        assertEquals(500L, PhotoLaneIntroMotion.TotalMillis - 1600L)
    }

    @Test fun lettersKeepMovingThroughTheLastPartOfTheirArrival() {
        val lastQuarterStart = PhotoLaneIntroMotion.arrival(0, 80L + 1050L * 3 / 4)
        val nearEnd = PhotoLaneIntroMotion.arrival(0, 80L + 1050L * 9 / 10)
        assertTrue(lastQuarterStart < .9f)
        assertTrue(nearEnd - lastQuarterStart > .1f)
        assertEquals(1f, PhotoLaneIntroMotion.arrival(9, PhotoLaneIntroMotion.AssemblyMillis), 0f)
    }
    @Test fun simultaneousGroupsTravelFromAllFourEdgesAndFinishBeforeTheIris() {
        assertEquals(listOf(-1f to 0f, 0f to -1f, 1f to 0f, 0f to 1f),
            (0..3).map { PhotoLaneIntroMotion.offset(it, 1f) })
        for (i in 0..9) {
            assertEquals(0f, PhotoLaneIntroMotion.arrival(i, 0), 0f)
            assertTrue(PhotoLaneIntroMotion.arrival(i, 400) in .01f.. .99f)
            assertEquals(1f, PhotoLaneIntroMotion.arrival(i, PhotoLaneIntroMotion.AssemblyMillis), 0f)
        }
    }
}
