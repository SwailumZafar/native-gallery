package com.example.nativegallery.ui

import org.junit.Assert.*
import org.junit.Test

class NavigationScrollVisibilityTest {
    @Test fun oneDirectionShowsTheBarOnceAndSmallBoundaryOscillationsCannotHideItAgain() {
        val tracker = NavigationScrollVisibility(100f, 60f)
        assertNull(tracker.consume(70f))
        assertEquals(false, tracker.consume(40f))
        assertNull(tracker.consume(-30f))
        assertEquals(true, tracker.consume(-35f))
        repeat(200) {
            assertNull(tracker.consume(2f)); assertNull(tracker.consume(-3f))
        }
        assertTrue(tracker.visible)
        repeat(100) { assertNull(tracker.consume(-20f)) }
        assertTrue(tracker.visible)
    }

    @Test fun longRowsAndShortRowsDoNotAffectDirectionOrThresholds() {
        val tracker = NavigationScrollVisibility(100f, 60f)
        assertEquals(false, tracker.consume(1500f))
        repeat(5) { assertNull(tracker.consume(-10f)) }
        assertEquals(true, tracker.consume(-10f))
        tracker.reset()
        assertTrue(tracker.visible)
        assertNull(tracker.consume(Float.NaN))
    }
}
