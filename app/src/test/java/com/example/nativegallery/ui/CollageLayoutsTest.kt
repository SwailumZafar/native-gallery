package com.example.nativegallery.ui

import org.junit.Assert.*
import org.junit.Test

class CollageLayoutsTest {
    @Test fun everyLayoutIncludesEveryPhotoInsideTheCanvasWithoutOverlaps() {
        for (count in 2..9) for (template in CollageTemplate.entries) for (aspect in listOf(1f, 0.8f, 9f / 16f, 4f / 3f)) {
            val width = 1280f
            val height = width / aspect
            val gap = width * 18f / 320f
            val slots = collageSlots(count, template, width, height, gap + width * 0.015f, gap)
            val label = "$template/$count/$aspect"
            assertEquals(label, count, slots.size)
            slots.forEach { slot ->
                assertTrue(label, slot.width > 0f && slot.height > 0f)
                assertTrue(label, slot.left >= 0f && slot.top >= 0f && slot.right <= width + 0.01f && slot.bottom <= height + 0.01f)
            }
            slots.forEachIndexed { index, a -> slots.drop(index + 1).forEach { b ->
                val overlapWidth = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapHeight = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                assertFalse("Overlapping frames: $label", overlapWidth > 0.01f && overlapHeight > 0.01f)
            } }
        }
    }

    @Test fun layoutChoicesProduceDifferentCompositions() {
        val compositions = CollageTemplate.entries.map { collageSlots(7, it, 1000f, 1250f, 20f, 10f) }.distinct()
        assertTrue("Layout choices should offer different photo arrangements", compositions.size >= 8)
    }
}
