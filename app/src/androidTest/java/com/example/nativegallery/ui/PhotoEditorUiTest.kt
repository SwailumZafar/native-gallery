package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.*
import com.example.nativegallery.model.*
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.*
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

class PhotoEditorUiTest {
    @get:Rule val rule=createComposeRule()
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var file:File
    private lateinit var hostView:View
    private val outputs=CopyOnWriteArrayList<Uri>()
    @Before fun setup() {
        TestScreenAwake.enable()
        file=File.createTempFile("editor-ui-",".png",context.cacheDir)
        val image=Bitmap.createBitmap(384,256,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(384*256) { index ->val x=index%384;val y=index/384;val checker=if((x/12+y/12)%2==0) 0 else 40
            android.graphics.Color.rgb(35+x*130/384+checker,40+y*110/256+checker,55+(x+y)*55/640)}
        image.setPixels(pixels,0,384,0,0,384,256)
        file.outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @After fun clean() {rule.mainClock.autoAdvance=true;outputs.forEach {context.contentResolver.delete(it,null,null)};file.delete()}
    private fun open(initialPreview: Bitmap? = null, waitUntilReady: Boolean = true) {
        rule.setContent {
            val view=LocalView.current
            SideEffect {hostView=view}
            GalleryTheme(darkTheme=true) {
            PhotoEditorScreen(MediaItem("editor-ui","fixture",MediaType.Photo,"Editor fixture","",contentUri=Uri.fromFile(file),width=384,height=256),
                PhotoEditorRepository(context),initialPreview=initialPreview,onBack={},onSaved={outputs.add(it)})
        }}
        if(waitUntilReady) ready()
    }
    private fun ready() = rule.waitUntil(10_000) {
        rule.onAllNodes(hasTestTag("editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()
    }
    private fun tab(name:String) {rule.onNodeWithText(name).assertIsDisplayed().performClick();rule.waitForIdle();ready()}
    private fun slider(label:String,value:Float) {
        rule.onNodeWithContentDescription("$label slider").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) {it(value)}
        ready()
    }
    // Capture the compositor, not a Compose graphics layer from the test thread:
    // asynchronous preview updates can otherwise race SnapshotStateObserver's draw.
    private fun pixels(node:SemanticsNodeInteraction=rule.onNodeWithTag("editor-preview")):PixelMap {
        val bounds=node.fetchSemanticsNode().boundsInWindow
        val copy=captureEditorScreen(rule,hostView)
        val left=bounds.left.toInt().coerceIn(0,copy.width-1)
        val top=bounds.top.toInt().coerceIn(0,copy.height-1)
        val crop=Bitmap.createBitmap(copy,left,top,bounds.width.toInt().coerceIn(1,copy.width-left),bounds.height.toInt().coerceIn(1,copy.height-top))
        return try {crop.asImageBitmap().toPixelMap()}finally {if(crop!==copy) crop.recycle();copy.recycle()}
    }
    private fun saveScreen(name:String) {
        val screenshot=captureEditorScreen(rule,hostView)
        try {File(context.cacheDir,name).outputStream().use {screenshot.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{screenshot.recycle()}
    }
    private fun center():Color = pixels().let {it[it.width/2,it.height/2]}
    private fun draw() {rule.onNodeWithTag("editor-preview").performTouchInput {swipe(Offset(width*.28f,height*.32f),Offset(width*.72f,height*.68f),320)};ready()}
    private fun save(): Bitmap {
        val before=outputs.size
        rule.onNodeWithText("Save copy").performClick()
        rule.waitUntil(10_000) {outputs.size>before}
        rule.waitForIdle()
        return context.contentResolver.openInputStream(outputs.last()).use {BitmapFactory.decodeStream(it)}
    }
    @Test fun magicEraserSupportsBrushAutoUndoAndCopy() {
        val sample = Bitmap.createBitmap(384, 256, Bitmap.Config.ARGB_8888)
        sample.eraseColor(android.graphics.Color.rgb(42, 140, 185))
        android.graphics.Canvas(sample).drawCircle(192f, 128f, 19f, android.graphics.Paint().apply {
            color = android.graphics.Color.RED
        })
        file.outputStream().use { sample.compress(Bitmap.CompressFormat.PNG, 100, it) }
        sample.recycle()
        open()
        tab("Repair")
        val area = rule.onNodeWithTag("repair-canvas")
        val erase = rule.onNodeWithText("Erase")
        val undo = rule.onNodeWithContentDescription("Undo")
        val redo = rule.onNodeWithContentDescription("Redo")
        area.performTouchInput {
            pinch(start0 = center - Offset(100f, 0f), end0 = center - Offset(135f, 0f),
                start1 = center + Offset(100f, 0f), end1 = center + Offset(135f, 0f), durationMillis = 300L)
        }
        rule.onNodeWithText("Fit").assertExists()
        erase.assertIsNotEnabled()
        // At 1.35x the screen-space brush spans 47 source pixels, covering the 38 px disk.
        slider("Brush size", .25f)
        area.performTouchInput { click(center) }
        erase.assertIsEnabled()
        undo.performClick()
        erase.assertIsNotEnabled()
        redo.performClick()
        saveScreen("eraser-highlight.png")
        erase.performClick()
        ready()
        // Rendering completes before the old photo leaves its crossfade.
        rule.waitUntil(3_000) { center().let { it.blue > .55f && it.red < .3f } }
        rule.onNodeWithText("Fit").assertIsDisplayed().performClick()
        undo.performClick()
        ready()
        rule.waitUntil(3_000) { center().red > .9f }
        rule.onNodeWithText("Tap object").performClick().assertIsSelected()
        erase.assertIsDisplayed()
        area.performTouchInput { click(center) }
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Erase") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        saveScreen("eraser-selection.png")
        erase.performClick()
        ready()
        rule.waitForIdle()
        val copy = save()
        assertEquals(384, copy.width)
        assertTrue(android.graphics.Color.blue(copy.getPixel(192, 128)) > 130)
        copy.recycle()
        val original = BitmapFactory.decodeFile(file.absolutePath)
        assertEquals(android.graphics.Color.RED, original.getPixel(192, 128))
        original.recycle()
    }

    @Test fun theViewerPhotoStaysVisibleFromTheEditorsFirstFrame() {
        val opening=BitmapFactory.decodeFile(file.absolutePath)
        rule.mainClock.autoAdvance=false
        open(initialPreview=opening,waitUntilReady=false)
        rule.mainClock.advanceTimeByFrame()
        for(elapsed in listOf(0L,16L,32L,64L,128L,240L)) {
            rule.mainClock.advanceTimeBy(elapsed)
            val shown=center()
            assertTrue("The opening photo must never fade through black: $shown",shown.red>.25f && shown.green>.2f && shown.blue>.2f)
        }
        saveScreen("editor-opening-visible.png")
        rule.mainClock.autoAdvance=true
        ready()
    }
    @Test fun originalPressAndReleaseDoNotDimMatchingPhotosOrOverlapControls() {
        open()
        val hold=rule.onNodeWithContentDescription("Hold original")
        val compare=rule.onNodeWithText("Compare")
        val holdBounds=hold.fetchSemanticsNode().boundsInRoot
        val compareBounds=compare.fetchSemanticsNode().boundsInRoot
        val density=context.resources.displayMetrics.density
        assertTrue("Comparison controls need a clear gap",compareBounds.left-holdBounds.right>=24*density-1)
        assertTrue("Original needs a comfortable touch target",holdBounds.height>=44*density-1)
        val original=center()
        rule.mainClock.autoAdvance=false
        repeat(3) {
            hold.performTouchInput {down(center)}
            repeat(5) {
                rule.mainClock.advanceTimeBy(32)
                val shown=center()
                assertEquals("Holding matching photos must not darken them",original.red,shown.red,.02f)
                assertEquals(original.green,shown.green,.02f)
                assertEquals(original.blue,shown.blue,.02f)
            }
            hold.performTouchInput {up()}
            repeat(5) {rule.mainClock.advanceTimeBy(32);assertEquals("Releasing must not flash",original.red,center().red,.02f)}
        }
        rule.mainClock.autoAdvance=true
        slider("Brightness",.5f)
        val edited=center()
        rule.mainClock.autoAdvance=false
        hold.performTouchInput {down(center)}
        repeat(5) {
            rule.mainClock.advanceTimeBy(32)
            val shown=center()
            assertTrue("Crossfade must stay between the original and edited brightness",shown.red>=original.red-.02f && shown.red<=edited.red+.02f)
            if(it==1) saveScreen("editor-original-midpress.png")
        }
        hold.performTouchInput {up()}
        repeat(5) {
            rule.mainClock.advanceTimeBy(32)
            val shown=center()
            assertTrue("Return to edits must not darken the image",shown.red>=original.red-.02f && shown.red<=edited.red+.02f)
        }
        rule.mainClock.autoAdvance=true
    }
    @Test fun slidersUpdateRenderedPixelsBeforeTheFingerIsReleased() {
        open()
        for(control in PhotoAdjustment.entries) {
            rule.onNodeWithContentDescription("${control.label} adjustment").performScrollTo().performClick()
            val slider=rule.onNodeWithContentDescription("${control.label} slider").assertIsDisplayed()
            val before=pixels()
            slider.performTouchInput {down(Offset(width*.51f,centerY))}
            try {
                repeat(12) {step ->
                    slider.performTouchInput {moveTo(Offset(width*(.55f+step*.03f),centerY),8)}
                    android.os.SystemClock.sleep(8)
                }
                // Pointer remains down: output must already reflect the changed control.
                rule.waitForIdle()
                val during=pixels()
                val changed=(1..20).sumOf {x ->(1..20).count {y ->
                    val a=before[before.width*x/21,before.height*y/21]
                    val b=during[during.width*x/21,during.height*y/21]
                    abs(a.red-b.red)+abs(a.green-b.green)+abs(a.blue-b.blue)>.025f
                }}
                assertTrue("${control.label} must visibly update while the pointer is still down",changed>0)
                if(control==PhotoAdjustment.Contrast) {
                    saveScreen("editor-held-contrast.png")
                }
            } finally {slider.performTouchInput {up()}}
            ready()
            rule.onNodeWithText("Reset adjustments").assertIsDisplayed().performClick();ready()
        }
    }
    @Test fun allAdjustmentSlidersAndFilterStrengthGiveLiveResults() {
        open()
        for(control in PhotoAdjustment.entries) {
            rule.onNodeWithContentDescription("${control.label} adjustment").performScrollTo().performClick()
            slider(control.label,if(control==PhotoAdjustment.Exposure) .5f else .45f)
        }
        rule.onNodeWithContentDescription("Undo").assertIsEnabled()
        tab("Filters")
        for(filter in PhotoEditFilter.entries) rule.onNodeWithText(filter.displayName).performScrollTo().performClick().also {ready()}
        slider("Filter strength",.55f)
        val output=save();try{assertEquals(384,output.width);assertEquals(256,output.height)}finally{output.recycle()}
    }
    @Test fun cropRatiosRotateFlipsStraightenAndPerspectiveSaveTogether() {
        open();tab("Crop")
        rule.onNodeWithText("Rotate").performClick();ready()
        rule.onNodeWithText("Flip H").performClick();ready()
        rule.onNodeWithText("Flip V").performClick();ready()
        rule.onNodeWithText("9:16").performScrollTo().performClick()
        rule.onNodeWithText("Fine tune").performClick()
        slider("Straighten",5f)
        rule.onNodeWithText("Perspective H").performScrollTo().performClick();slider("Perspective H",.2f)
        rule.onNodeWithText("Perspective V").performScrollTo().performClick();slider("Perspective V",-.2f)
        rule.onNodeWithContentDescription("Apply crop").performClick();ready()
        val output=save();try{assertEquals(9f/16f,output.width.toFloat()/output.height,.025f)}finally{output.recycle()}
    }
    @Test fun existingFreeCropHandlesStillCropAndCancelRestoresThePhoto() {
        open();tab("Crop")
        rule.onNodeWithText("Free").performScrollTo().performClick()
        rule.onNodeWithTag("editor-preview").performTouchInput {
            val imageHeight=width/1.5f;val top=(height-imageHeight)/2
            swipe(Offset(4f,top+4f),Offset(width*.18f,top+imageHeight*.18f),350)
        }
        rule.onNodeWithContentDescription("Cancel crop").performClick();ready()
        rule.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        tab("Crop");rule.onNodeWithText("4:5").performScrollTo().performClick()
        rule.onNodeWithText("Rotate").performClick();ready()
        rule.onNodeWithContentDescription("Apply crop").performClick();ready()
        val output=save();try{assertEquals(.8f,output.width.toFloat()/output.height,.025f)}finally{output.recycle()}
    }
    @Test fun penArrowRectangleCircleColoursWidthAndEraserWorkThroughTheUi() {
        open();tab("Markup")
        for(kind in listOf("Pen","Arrow","Rectangle","Circle")) {
            rule.onNodeWithText(kind).performScrollTo().performClick()
            rule.onNodeWithContentDescription("Blue brush").performClick();slider("Brush size",.025f)
            draw();rule.onNodeWithContentDescription("Undo").assertIsEnabled()
            rule.onNodeWithContentDescription("Undo").performClick();ready()
            rule.onNodeWithContentDescription("Redo").performClick();ready()
            rule.onNodeWithText("Eraser").performScrollTo().performClick();draw()
            // Reset between the different geometry kinds; erasing is also covered by model hit tests.
            rule.onNodeWithContentDescription("Reset edits").performClick()
            rule.onNodeWithText("Reset",useUnmergedTree=false).performClick();ready();tab("Markup")
        }
    }
    @Test fun textDialogPlacesTheEnteredTextAndUndoRedoRestoreIt() {
        open();tab("Markup")
        rule.onNodeWithText("Text").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Gallery test")
        rule.onNodeWithText("Place text").performClick()
        rule.waitUntil(3_000) {rule.onAllNodesWithText("Add text").fetchSemanticsNodes().isEmpty()}
        slider("Text size",.08f)
        rule.onNodeWithTag("editor-preview").performTouchInput {click(Offset(width*.3f,height*.45f))};ready()
        rule.onNodeWithContentDescription("Undo").performClick();ready()
        rule.onNodeWithContentDescription("Redo").performClick();ready()
        val output=save();try{assertTrue(output.width>0)}finally{output.recycle()}
    }
    @Test fun blurAndPixelateRegionsCanBeDrawnUndoneAndExported() {
        open();tab("Privacy")
        for(kind in listOf("Pixelate","Blur")) {
            rule.onNodeWithText(kind).performClick();slider("Mask strength",.9f)
            draw();rule.onNodeWithContentDescription("Undo").assertIsEnabled()
            val output=save();try{assertEquals(384,output.width)}finally{output.recycle()}
            rule.onNodeWithContentDescription("Undo").performClick();ready()
        }
    }
    @Test fun holdOriginalAndSplitComparisonShowTheBeforeAndAfterPhotos() {
        open();val before=center()
        slider("Brightness",.5f);val after=center();assertTrue(after.red>before.red+.08f)
        rule.onNodeWithContentDescription("Hold original").performTouchInput {down(center)}
        rule.mainClock.autoAdvance=false;rule.mainClock.advanceTimeBy(220)
        assertEquals(before.red,center().red,.02f)
        rule.onNodeWithContentDescription("Hold original").performTouchInput {up()}
        rule.mainClock.advanceTimeBy(220);assertEquals(after.red,center().red,.02f);rule.mainClock.autoAdvance=true
        rule.onNodeWithText("Compare").performClick()
        rule.waitUntil(5_000) {rule.onAllNodes(hasContentDescription("Before after comparison") and hasStateDescription("Comparison ready")).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithContentDescription("Before after comparison").performSemanticsAction(SemanticsActions.SetProgress) {it(.7f)}
        val beforeSide=center();assertEquals(before.red,beforeSide.red,.025f)
        rule.onNodeWithContentDescription("Before after comparison").performSemanticsAction(SemanticsActions.SetProgress) {it(.3f)}
        assertEquals(after.red,center().red,.025f)
        tab("Crop");rule.onNodeWithText("9:16").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Apply crop").performClick();ready()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Hold original").performTouchInput {down(center)}
        rule.mainClock.autoAdvance=false;rule.mainClock.advanceTimeBy(320)
        val original=pixels()
        assertEquals("The original's letterbox must not expose the cropped preview",Color.Black,original[original.width/2,original.height/8])
        rule.onNodeWithContentDescription("Hold original").performTouchInput {up()}
        rule.mainClock.advanceTimeBy(220);rule.mainClock.autoAdvance=true
    }
    @Test fun toolChangesAnimateAndResetCanBeUndone() {
        open();slider("Brightness",.4f)
        val title=pixels(rule.onNodeWithText("Edit photo"))
        assertTrue("Editor text must use the dark theme's light foreground",(0 until title.height).any { y ->
            (0 until title.width).any { x ->title[x,y].let {it.red>.6f && it.green>.6f && it.blue>.6f}}
        })
        saveScreen("photo-editor-review.png")
        rule.mainClock.autoAdvance=false
        rule.onNodeWithText("Markup").performClick()
        rule.mainClock.advanceTimeBy(32)
        rule.onNodeWithText("Pen").assertExists()
        rule.onNodeWithContentDescription("Brightness slider").assertExists()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithContentDescription("Brightness slider").assertDoesNotExist()
        rule.mainClock.autoAdvance=true
        rule.onNodeWithContentDescription("Reset edits").performClick()
        rule.onNodeWithText("Cancel").performClick();ready()
        rule.onNodeWithContentDescription("Reset edits").performClick();rule.onNodeWithText("Reset").performClick();ready()
        rule.onNodeWithContentDescription("Undo").performClick();ready()
        tab("Adjust");rule.onNodeWithContentDescription("Brightness adjustment").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Brightness slider").assertExists()
    }

    @Test fun cropSubsectionsKeepThePreviewAndApplyButtonInPlace() {
        open()
        val preview = rule.onNodeWithTag("editor-preview")
        val originalBounds = preview.fetchSemanticsNode().boundsInRoot
        tab("Crop")
        rule.onNodeWithText("Rotate").assertIsDisplayed()
        val apply = rule.onNodeWithContentDescription("Apply crop").assertIsDisplayed()
        val applyBounds = apply.fetchSemanticsNode().boundsInRoot
        rule.onNodeWithText("Fine tune").performClick()
        rule.onNodeWithContentDescription("Straighten slider").assertIsDisplayed()
        assertEquals(applyBounds, apply.fetchSemanticsNode().boundsInRoot)
        assertEquals(originalBounds, preview.fetchSemanticsNode().boundsInRoot)
        assertFalse(rule.onNodeWithTag("editor-controls").fetchSemanticsNode()
            .config.contains(SemanticsProperties.VerticalScrollAxisRange))
    }
}
