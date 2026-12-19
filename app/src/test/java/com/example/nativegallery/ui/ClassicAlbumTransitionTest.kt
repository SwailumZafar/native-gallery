package com.example.nativegallery.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassicAlbumTransitionTest {
    @Test fun partiallyVisibleAlbumAndBarMoveTogetherEvenWhenTheirEdgesNeverSeparate() {
        val card = Rect(8f, 695f, 190f, 865f)
        assertEquals(card, classicAlbumBounds(card, 400f, 800f, 0f))
        assertEquals(1f, springBarVisibility(0f), .001f)
        assertEquals(.5f, springBarVisibility(.18f), .001f)
        assertEquals(0f, springBarVisibility(.36f), .001f)
        assertEquals(0f, springBarVisibility(1.05f), .001f)
    }

    @Test fun historicalApertureTravelsFromTheExactCardToTheFullPage() {
        val source = Rect(24f, 240f, 224f, 400f)
        assertEquals(source, classicAlbumBounds(source, 400f, 800f, 0f))
        assertEquals(Rect(12f, 120f, 312f, 600f), classicAlbumBounds(source, 400f, 800f, 0.5f))
        assertEquals(Rect(0f, 0f, 400f, 800f), classicAlbumBounds(source, 400f, 800f, 1f))
    }

    @Test fun springOvershootCannotMoveTheClipPastEitherEndpoint() {
        val source = Rect(10f, 200f, 390f, 350f)
        assertEquals(source, classicAlbumBounds(source, 400f, 800f, -0.1f))
        assertEquals(Rect(0f, 0f, 400f, 800f), classicAlbumBounds(source, 400f, 800f, 1.1f))
    }
}
