package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PhotoLaneIntroDeviceTest {
    @Test fun theAssembledWordmarkOpensThroughSixBladesWithoutAnOpaqueLastFrame() {
        val painter = IntroPainter()
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "intro-verification").apply { mkdirs() }
        val assembled=PhotoLaneIntroMotion.AssemblyMillis
        for ((name, time, aperture) in listOf(Triple("arriving", 500L, 0f), Triple("assembled", assembled, 0f),
            Triple("aperture", assembled, .3f), Triple("open", assembled, 1f))) {
            val bitmap = Bitmap.createBitmap(720, 1440, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.GREEN)
                painter.draw(Canvas(bitmap), 720f, 1440f, time, aperture)
                when (name) {
                    "assembled" -> {
                        val colors = mutableSetOf<Int>()
                        for (y in 650..790) for (x in 50..670) colors.add(bitmap.getPixel(x,y))
                        for (color in intArrayOf(0xFF53DCE9.toInt(),0xFFFFD35C.toInt(),0xFF6359EC.toInt(),0xFF263CC6.toInt(),0xFFFF4F80.toInt()))
                            assertTrue("Each icon color must appear in the heavy wordmark", color in colors)
                    }
                    "aperture" -> {
                        assertEquals(Color.GREEN, bitmap.getPixel(360,720))
                        assertNotEquals(Color.GREEN, bitmap.getPixel(1,1))
                    }
                    "open" -> for ((x,y) in listOf(0 to 0,719 to 0,0 to 1439,719 to 1439,360 to 720))
                        assertEquals("No closing-frame flash", Color.GREEN, bitmap.getPixel(x,y))
                }
                File(folder,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            } finally { bitmap.recycle() }
        }
    }
}
