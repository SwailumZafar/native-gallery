package com.example.nativegallery.data

import org.junit.Assert.*
import org.junit.Test

class BurstPhotoQualityTest {
    @Test fun clearWellLitFrameOutranksBlurredAndClippedFrames() {
        val width = 80; val height = 120
        val clear = IntArray(width * height) { at -> if ((at % width / 4 + at / width / 4) % 2 == 0) 0xff505050.toInt() else 0xffb0b0b0.toInt() }
        val blurred = IntArray(width * height) { 0xff808080.toInt() }
        val clipped = IntArray(width * height) { 0xffffffff.toInt() }
        assertTrue(burstPhotoQuality(clear, width, height).score > burstPhotoQuality(blurred, width, height).score)
        assertTrue(burstPhotoQuality(clear, width, height).score > burstPhotoQuality(clipped, width, height).score)
        assertTrue(burstPhotoQuality(clear, width, height).reason.isNotBlank())
    }
    @Test fun invalidPreviewCannotBecomeAStrongSuggestion() {
        val result = burstPhotoQuality(intArrayOf(0), 80, 120)
        assertEquals(0f, result.score, 0f)
        assertTrue(result.score.isFinite())
    }
}
