package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PhotoLaneIntroDeviceTest {
    @Test fun preparingTheIrisLeavesTheFirstFrameUnchanged() {
        for (dark in listOf(false, true)) {
            val painter = IntroPainter(darkTheme = dark)
            val first = Bitmap.createBitmap(361, 749, Bitmap.Config.ARGB_8888)
            val next = Bitmap.createBitmap(361, 749, Bitmap.Config.ARGB_8888)
            painter.draw(Canvas(first), 361f, 749f, 0L, 0f)
            painter.draw(Canvas(next), 361f, 749f, 0L, 0f)
            if (!first.sameAs(next)) {
                for (y in 0 until first.height) for (x in 0 until first.width) {
                    assertEquals("Initial pixel at ($x, $y), dark=$dark", next.getPixel(x, y), first.getPixel(x, y))
                }
                fail("The prepared surface differs from the initial surface")
            }
            assertEquals(255, Color.alpha(first.getPixel(180, 374)))
        }
    }

    // Mirror SurfaceFlinger: paint into a translucent surface, then place
    // that surface above the fixture background. Reuse a nonempty buffer.
    private fun renderOver(bitmap: Bitmap, painter: IntroPainter, time: Long, open: Float, dark: Boolean, background: Int) {
        painter.draw(Canvas(bitmap), bitmap.width.toFloat(), bitmap.height.toFloat(), time, open)
        val tint = PhotoLaneIntroMotion.revealColor(dark, open)
        if (open >= .4f) {
            val alpha = Color.alpha(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
            assertEquals(Color.alpha(tint), alpha)
        }
        Canvas(bitmap).drawColor(background, android.graphics.PorterDuff.Mode.DST_OVER)
        if (open >= .4f) {
            val expected = androidx.core.graphics.ColorUtils.compositeColors(tint, background)
            val actual = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
            assertEquals(255, Color.alpha(actual))
            for (shift in listOf(0, 8, 16)) {
                val delta = ((actual shr shift) and 255) - ((expected shr shift) and 255)
                assertTrue("Unexpected channel tint at $open", kotlin.math.abs(delta) <= 1)
            }
        }
    }

    @Test fun apertureTintFadesOnTheSurfaceClockAndEndsFullyTransparent() {
        for (dark in listOf(false, true)) {
            val start = PhotoLaneIntroMotion.revealColor(dark, 0f)
            assertEquals(71, Color.alpha(start))
            assertEquals(if (dark) 0x07080D else 0xF5F7FC, start and 0xffffff)
            var last = Color.alpha(start)
            for (ms in 1..PhotoLaneIntroMotion.ApertureMillis.toInt()) {
                val color = PhotoLaneIntroMotion.revealColor(dark, ms.toFloat() / PhotoLaneIntroMotion.ApertureMillis)
                assertTrue(Color.alpha(color) <= last)
                if (ms >= 420) assertEquals(0, color)
                last = Color.alpha(color)
            }
        }
    }

    @Test fun apertureLeavesHaveVisibleDepthInBothThemesAndClearEveryPixelAtTheEnd() {
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "intro-verification").apply { mkdirs() }
        for (dark in listOf(true, false)) {
            for ((width, height) in listOf(720 to 1440, 1440 to 720)) {
                val painter = IntroPainter(darkTheme = dark)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val background = if (dark) Color.rgb(16, 17, 22) else Color.rgb(248, 249, 253)
                try {
                    bitmap.eraseColor(background)
                    renderOver(bitmap, painter, PhotoLaneIntroMotion.AssemblyMillis, 0.45f, dark, background)
                    val cover = if (dark) Color.rgb(7, 8, 13) else Color.rgb(245, 247, 252)
                    var visibleDetail = 0
                    for (y in 4 until height step 4) for (x in 4 until width step 4) {
                        val pixel = bitmap.getPixel(x, y)
                        if (pixel != background && kotlin.math.abs(Color.red(pixel) - Color.red(cover)) > 18) visibleDetail++
                    }
                    File(folder, "aperture-${if (dark) "dark" else "light"}-${width}x$height.png").outputStream().use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    if (!dark) assertTrue("Light-mode blade shading and bevels must remain visible ($visibleDetail samples)", visibleDetail > width * height / 400)
                    bitmap.eraseColor(background)
                    renderOver(bitmap, painter, PhotoLaneIntroMotion.AssemblyMillis, 1f, dark, background)
                    for (y in 0 until height step 7) for (x in 0 until width step 7) {
                        assertEquals("No opaque final frame or corner sliver", background, bitmap.getPixel(x, y))
                    }
                } finally { bitmap.recycle() }
            }
        }
    }

    @Test fun theOpticalBadgeAndWordmarkOpenThroughSixBladesWithoutAnOpaqueLastFrame() {
        val painter = IntroPainter()
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "intro-verification").apply { mkdirs() }
        val assembled = PhotoLaneIntroMotion.AssemblyMillis

        for ((name, time, aperture) in listOf(
            Triple("early", 240L, 0f),
            Triple("mid", 520L, 0f),
            Triple("assembled", assembled, 0f),
            Triple("aperture", assembled, 0.3f),
            Triple("open", assembled, 1f)
        )) {
            val bitmap = Bitmap.createBitmap(720, 1440, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.GREEN)
                renderOver(bitmap, painter, time, aperture, true, Color.GREEN)
                when (name) {
                    "early" -> {
                        var nonBg = 0
                        for (y in 450..720 step 4) {
                            for (x in 240..480 step 4) {
                                val c = bitmap.getPixel(x, y)
                                if (Color.red(c) > 30 || Color.green(c) > 30 || Color.blue(c) > 40) nonBg++
                            }
                        }
                        assertTrue("Expected viewfinder emblem emerging by 240 ms", nonBg > 10)
                    }
                    "assembled" -> {
                        var brightWordmarkPixels = 0
                        for (y in 750..900) {
                            for (x in 160..560) {
                                val c = bitmap.getPixel(x, y)
                                if (Color.red(c) > 200 && Color.green(c) > 200 && Color.blue(c) > 210) {
                                    brightWordmarkPixels++
                                }
                            }
                        }
                        assertTrue("Expected crisp platinum editorial typography in wordmark band", brightWordmarkPixels > 80)

                        var badgeColorPixels = 0
                        for (y in 500..680) {
                            for (x in 280..440) {
                                val c = bitmap.getPixel(x, y)
                                if (Color.red(c) > 150 || Color.blue(c) > 120) badgeColorPixels++
                            }
                        }
                        assertTrue("Expected sculpted colored glass emblem above the wordmark", badgeColorPixels > 100)
                    }
                    "aperture" -> {
                        assertTrue("The green fixture must be visible through the dimmer", Color.green(bitmap.getPixel(360, 720)) > 220)
                        assertNotEquals(Color.GREEN, bitmap.getPixel(1, 1))
                        assertNotEquals(Color.GREEN, bitmap.getPixel(718, 1438))
                    }
                    "open" -> {
                        for ((x, y) in listOf(0 to 0, 719 to 0, 0 to 1439, 719 to 1439, 360 to 720)) {
                            assertEquals("No closing-frame flash", Color.GREEN, bitmap.getPixel(x, y))
                        }
                    }
                }
                File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
        }
    }
}
