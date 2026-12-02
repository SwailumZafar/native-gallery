package com.example.nativegallery.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.PhotoAdjustment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

class PhotoEditorRenderingTest {
    private fun fixture(): Bitmap = Bitmap.createBitmap(192,128,Bitmap.Config.ARGB_8888).apply {
        val pixels=IntArray(width*height) { index ->val x=index%width;val y=index/width;val checker=if((x/8+y/8)%2==0) 0 else 45
            Color.rgb(30+x*140/width+checker,35+y*110/height+checker,55+(x+y)*55/(width+height))}
        setPixels(pixels,0,width,0,0,width,height)
    }
    private fun changed(first:Bitmap,second:Bitmap): Int {
        val a=IntArray(first.width*first.height);val b=IntArray(a.size)
        first.getPixels(a,0,first.width,0,0,first.width,first.height);second.getPixels(b,0,second.width,0,0,second.width,second.height)
        return a.indices.count {a[it]!=b[it]}
    }
    private fun render(source:Bitmap,recipe:PhotoEditRecipe): Bitmap {
        val renderer=PhotoEditRenderer(source)
        return try {renderer.render(recipe)} finally {renderer.close()}
    }
    @Test fun everyLightAndColourControlChangesTheRenderWithoutChangingTheSource() {
        val source=fixture();val original=source.copy(Bitmap.Config.ARGB_8888,false)
        try {
            for(control in PhotoAdjustment.entries) {
                val value=if(control==PhotoAdjustment.Exposure) .7f else .65f
                val output=render(source,PhotoEditRecipe(adjustments=control.apply(PhotoAdjustments(),value)))
                try {assertTrue("${control.label} must affect exported pixels",changed(source,output)>20)}finally{output.recycle()}
            }
            assertTrue(source.sameAs(original))
        } finally {source.recycle();original.recycle()}
    }
    @Test fun filtersAndIntensityAreAppliedByTheSamePipeline() {
        val source=fixture()
        try {for(filter in PhotoEditFilter.entries) {
            val zero=render(source,PhotoEditRecipe(filter=filter,filterStrength=0f))
            try {assertTrue("Zero strength must retain the original",source.sameAs(zero))}finally{zero.recycle()}
            val full=render(source,PhotoEditRecipe(filter=filter))
            try {
                if(filter!=PhotoEditFilter.Original) assertTrue("$filter must change the photo",changed(source,full)>20)
                if(filter==PhotoEditFilter.Mono) {val c=full.getPixel(30,30);assertTrue(abs(Color.red(c)-Color.green(c))<=1);assertTrue(abs(Color.blue(c)-Color.green(c))<=1)}
            } finally {full.recycle()}
        }} finally {source.recycle()}
    }
    @Test fun cropPresetsRotationAndFlipsHaveTheExpectedGeometry() {
        val source=fixture()
        try {
            for(ratio in listOf(1f,4f/5f,9f/16f,4f/3f,16f/9f)) {
                val crop=normalizedCropRectForAspect(source.width.toFloat()/source.height,ratio)
                val output=render(source,PhotoEditRecipe(cropRect=crop))
                try{assertEquals(ratio,output.width.toFloat()/output.height,.025f)}finally{output.recycle()}
            }
            val rotated=render(source,PhotoEditRecipe(rotationDegrees=90))
            try{assertEquals(source.height,rotated.width);assertEquals(source.width,rotated.height)}finally{rotated.recycle()}
            val horizontal=render(source,PhotoEditRecipe(flipHorizontal=true))
            val vertical=render(source,PhotoEditRecipe(flipVertical=true))
            try {
                assertEquals(source.getPixel(source.width-1,0),horizontal.getPixel(0,0))
                assertEquals(source.getPixel(0,source.height-1),vertical.getPixel(0,0))
            } finally {horizontal.recycle();vertical.recycle()}
        } finally {source.recycle()}
    }
    @Test fun straighteningPerspectiveAndGestureMappingStayConsistent() {
        val source=fixture()
        try {for(recipe in listOf(PhotoEditRecipe(straightenDegrees=12f),PhotoEditRecipe(perspectiveHorizontal=.6f),
            PhotoEditRecipe(perspectiveVertical=-.6f),PhotoEditRecipe(rotationDegrees=90,flipHorizontal=true,straightenDegrees=-7f,
                perspectiveHorizontal=.3f,perspectiveVertical=-.2f,cropRect=NormalizedCropRect(.1f,.1f,.9f,.9f)))) {
            val geometry=PhotoEditGeometry.create(source.width,source.height,recipe)
            val center=floatArrayOf(source.width*.5f,source.height*.5f);geometry.matrix.mapPoints(center)
            val mapped=geometry.sourcePoint(center[0]/geometry.width,center[1]/geometry.height,source.width,source.height)
            assertEquals(.5f,mapped.x,.0001f);assertEquals(.5f,mapped.y,.0001f)
            val output=render(source,recipe)
            try{assertTrue(Color.alpha(output.getPixel(1,1))>250);assertTrue(Color.alpha(output.getPixel(output.width-2,output.height-2))>250)}finally{output.recycle()}
        }} finally {source.recycle()}
    }
    @Test fun penArrowsShapesAndTextRenderInTheSelectedColourAndWidth() {
        val source=fixture();val points=listOf(NormalizedEditPoint(.2f,.2f),NormalizedEditPoint(.75f,.7f))
        try {
            for(kind in listOf(PhotoMarkupKind.Pen,PhotoMarkupKind.Arrow,PhotoMarkupKind.Rectangle,PhotoMarkupKind.Ellipse,PhotoMarkupKind.Text)) {
                val stroke=PhotoEditStroke(if(kind==PhotoMarkupKind.Text) points.take(1) else points,Color.RED,if(kind==PhotoMarkupKind.Text) .08f else .025f,kind,"Hello")
                val output=render(source,PhotoEditRecipe(strokes=listOf(stroke)))
                try {assertTrue("$kind must be visible in export",changed(source,output)>15)}finally{output.recycle()}
            }
            val thin=render(source,PhotoEditRecipe(strokes=listOf(PhotoEditStroke(points,Color.BLUE,.005f))))
            val thick=render(source,PhotoEditRecipe(strokes=listOf(PhotoEditStroke(points,Color.GREEN,.04f))))
            try {assertTrue(changed(source,thick)>changed(source,thin))}finally{thin.recycle();thick.recycle()}
        } finally {source.recycle()}
    }
    @Test fun blurAndPixelateChangeOnlyTheirSelectedRegionsAndReusePrivateSharePixelation() {
        val source=fixture();val snapshot=source.copy(Bitmap.Config.ARGB_8888,false)
        try {
            for(kind in listOf(PhotoMarkupKind.Blur,PhotoMarkupKind.Pixelate)) {
                val stroke=PhotoEditStroke(listOf(NormalizedEditPoint(.2f,.2f),NormalizedEditPoint(.8f,.8f)),kind=kind)
                val output=render(source,PhotoEditRecipe(strokes=listOf(stroke)))
                try{assertTrue(changed(source,output)>30);assertEquals(source.getPixel(2,2),output.getPixel(2,2))}finally{output.recycle()}
            }
            val private=renderPrivateCopy(source,listOf(PrivacyRegion("face",.2f,.2f,.8f,.8f,PrivacyMaskKind.Face)),false)
            try{assertTrue(changed(source,private)>30);assertEquals(source.getPixel(2,2),private.getPixel(2,2))}finally{private.recycle()}
            assertTrue(source.sameAs(snapshot))
        } finally {source.recycle();snapshot.recycle()}
    }
    @Test fun exportedCopyContainsTheCombinedEditsAndTheOriginalFileIsUnchanged():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val source=fixture();val input=File.createTempFile("editor-fixture-",".png",context.cacheDir)
        input.outputStream().use {source.compress(Bitmap.CompressFormat.PNG,100,it)}
        val originalBytes=input.readBytes()
        val recipe=PhotoEditRecipe(rotationDegrees=90,flipHorizontal=true,straightenDegrees=5f,perspectiveVertical=.2f,
            cropRect=NormalizedCropRect(.1f,.1f,.9f,.9f),filter=PhotoEditFilter.Warm,filterStrength=.7f,
            adjustments=PhotoAdjustments(brightness=.2f,contrast=.15f),strokes=listOf(PhotoEditStroke(listOf(NormalizedEditPoint(.2f,.2f),NormalizedEditPoint(.7f,.6f)),Color.RED,.02f,PhotoMarkupKind.Arrow)))
        var saved:Uri?=null
        try {
            saved=PhotoEditorRepository(context).saveEditedCopy(MediaItem("fixture","fixture",MediaType.Photo,"Editor fixture.png","",contentUri=Uri.fromFile(input)),recipe)
            assertNotNull(saved)
            val output=context.contentResolver.openInputStream(saved!!).use {BitmapFactory.decodeStream(it)}
            val expected=render(source,recipe)
            try {
                assertEquals(expected.width,output.width);assertEquals(expected.height,output.height)
                var error=0L;var count=0
                for(y in 0 until expected.height step 4) for(x in 0 until expected.width step 4) {
                    val a=expected.getPixel(x,y);val b=output.getPixel(x,y)
                    error+=abs(Color.red(a)-Color.red(b))+abs(Color.green(a)-Color.green(b))+abs(Color.blue(a)-Color.blue(b));count+=3
                }
                assertTrue("Export must match the preview renderer",error.toDouble()/count<15)
            }finally{output.recycle();expected.recycle()}
            assertArrayEquals(originalBytes,input.readBytes())
        } finally {saved?.let {context.contentResolver.delete(it,null,null)};input.delete();source.recycle()}
    }
    @Test fun missingSourceReturnsAnErrorWithoutCreatingAnExport():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assertNull(PhotoEditorRepository(context).saveEditedCopy(MediaItem("missing","fixture",MediaType.Photo,"Missing","",contentUri=Uri.parse("content://missing-editor/source")),PhotoEditRecipe()))
    }
}
