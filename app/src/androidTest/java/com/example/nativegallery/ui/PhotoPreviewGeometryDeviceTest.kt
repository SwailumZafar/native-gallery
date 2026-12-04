package com.example.nativegallery.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import com.example.nativegallery.ui.components.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class PhotoPreviewGeometryDeviceTest {
    @Test fun photoMetadataRevisionsDoNotShareOldPosters() {
        val uri = Uri.parse("content://media/external/images/media/123")
        val pending = thumbnailCacheIdentityUri(uri, false, "pending")
        val finished = thumbnailCacheIdentityUri(uri, false, "finished")
        assertNotEquals(uri, finished)
        assertNotEquals(pending, finished)
        assertEquals(finished, thumbnailCacheIdentityUri(uri, false, "finished"))
    }

    @Test fun tallPhotoPreviewAndSharpDetailHaveTheSameFraming(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(900,2400,Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.RED)
            val paint = android.graphics.Paint().apply { color = Color.GREEN }
            drawRect(0f,800f,900f,1600f,paint)
            paint.color = Color.BLUE; drawRect(0f,1600f,900f,2400f,paint)
        }
        val values = ContentValues().apply {
            put("_display_name","PhotoLaneGeometry_${System.nanoTime()}.png")
            put("mime_type","image/png"); put("relative_path","Pictures/Photo Lane Test Fixtures"); put("is_pending",1)
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
        try {
            context.contentResolver.openOutputStream(uri)!!.use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            context.contentResolver.update(uri,ContentValues().apply { put("is_pending",0) },null,null)
            val preview = requireNotNull(loadThumbnail(context,uri,384,false))
            val detail = requireNotNull(decodeGridThumbnail(context,uri,256,256))
            try {
                assertEquals("The first poster must keep the original proportions", 900f/2400, preview.width.toFloat()/preview.height,.005f)
                assertEquals(preview.width.toFloat()/preview.height,detail.width.toFloat()/detail.height,.005f)
                fun crop(source:Bitmap):Bitmap {
                    val target = Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888)
                    val edge = minOf(source.width,source.height)
                    val software=if(source.config==Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888,false) else source
                    try { Canvas(target).drawBitmap(software,Rect((source.width-edge)/2,(source.height-edge)/2,
                        (source.width+edge)/2,(source.height+edge)/2),RectF(0f,0f,100f,100f),null) }
                    finally { if(software!==source)software.recycle() }
                    return target
                }
                val a=crop(preview); val b=crop(detail)
                // Sample inside each band; decode rounding can blend its one-pixel edge.
                try { for(y in listOf(0,20,40,60,80,99)) for(x in 5..95 step 10)
                    assertEquals("Detail must sharpen without reframing",a.getPixel(x,y),b.getPixel(x,y))
                } finally { a.recycle();b.recycle() }
            } finally { preview.recycle();detail.recycle() }
        } finally { bitmap.recycle();context.contentResolver.delete(uri,null,null) }
    }
}
