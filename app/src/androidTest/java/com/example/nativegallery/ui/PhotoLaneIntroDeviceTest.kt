package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PhotoLaneIntroDeviceTest {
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
                painter.draw(Canvas(bitmap), 720f, 1440f, time, aperture)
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
                        assertEquals(Color.GREEN, bitmap.getPixel(360, 720))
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
