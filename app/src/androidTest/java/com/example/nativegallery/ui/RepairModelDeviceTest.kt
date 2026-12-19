package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.*
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class RepairModelDeviceTest {
    @Test fun optionalModelFillsOnlyTheSelection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File(context.getExternalFilesDir(null), "migan_pipeline_v2.onnx")
        val digest = MessageDigest.getInstance("SHA-256")
        model.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        assertEquals("6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b",
            digest.digest().joinToString("") { "%02x".format(it) })
        val source = Bitmap.createBitmap(768, 512, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(40, 125, 170))
        Canvas(source).drawCircle(384f, 256f, 42f, Paint().apply { color = Color.RED })
        val stroke = RepairStroke(listOf(NormalizedEditPoint(.5f, .5f)), .24f)
        val renderer = PhotoEditRenderer(source, model)
        try {
            val out = renderer.render(PhotoEditRecipe(repairs = listOf(PhotoRepair(listOf(stroke), true))))
            assertEquals(source.getPixel(4, 4), out.getPixel(4, 4))
            assertEquals(Color.RED, source.getPixel(384, 256))
            assertTrue(Color.blue(out.getPixel(384, 256)) > 70)
            out.recycle()
        } finally {
            source.recycle()
            renderer.close()
        }
    }
}
