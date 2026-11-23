package com.example.nativegallery.data

import org.junit.Assert.*
import org.junit.Test

class FaceCoverQualityTest {
    @Test fun prefersDetailAndGoodExposureToDarkOrFlatCrops() {
        val flat = IntArray(32 * 32) { 0xFF808080.toInt() }
        val dark = IntArray(32 * 32) { 0xFF030303.toInt() }
        val clear = IntArray(32 * 32) { index -> if ((index / 32 + index % 32) % 2 == 0) 0xFF505050.toInt() else 0xFFB0B0B0.toInt() }
        assertTrue(faceCoverQuality(clear, 32, 32) > faceCoverQuality(flat, 32, 32))
        assertTrue(faceCoverQuality(flat, 32, 32) > faceCoverQuality(dark, 32, 32))
        assertEquals(0f, faceCoverQuality(intArrayOf(), 0, 0))
    }
}
