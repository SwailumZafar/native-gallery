@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.*
import com.example.nativegallery.model.*
import com.example.nativegallery.ui.theme.GalleryTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import kotlin.math.abs
import androidx.compose.ui.geometry.Offset

class PhotoReviewAndPortraitDeviceTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var file: File
    private lateinit var view: View
    private val outputs = CopyOnWriteArrayList<Uri>()
    private val photos get() = (0..2).map { MediaItem("review-$it",if(it==2) "camera" else "downloads",MediaType.Photo,
        "Portrait fixture $it","Today",contentUri=Uri.fromFile(file),width=820,height=1024) }
    @Before fun setup() {
        TestScreenAwake.enable()
        file=File.createTempFile("portrait-review-",".jpg",context.cacheDir)
        instrumentation.context.assets.open("portrait-reference.jpg").use { input -> file.outputStream().use { input.copyTo(it) } }
    }
    @After fun clean() { outputs.forEach { context.contentResolver.delete(it,null,null) }; file.delete() }
    private fun screen(name: String) {
        val frame=captureEditorScreen(rule,view)
        val folder=File(context.getExternalFilesDir(null),"review-portrait-verification").apply {mkdirs()}
        File(folder,"$name.png").outputStream().use {frame.compress(Bitmap.CompressFormat.PNG,100,it)}
        frame.recycle()
    }
    @Test fun actualSwipesUndoAndTrashReviewNeverDeleteUntilConfirmation() {
        val state=PhotoReviewState()
        val trash=mutableListOf<List<MediaItem>>()
        rule.setContent { SideEffect { }; val host=LocalView.current; SideEffect {view=host}; GalleryTheme {
            PhotoReviewScreen(photos,emptyList(),emptyMap(),{}, {trash += it},state=state)
        } }
        rule.onNodeWithText("Review 3 photos").performClick()
        rule.onNodeWithTag("review-current").performTouchInput { swipeLeft(durationMillis=350) }
        rule.waitUntil(5_000) { state.current?.id=="review-1" && !state.busy }
        assertEquals(setOf("review-0"),state.trashIds); assertTrue(trash.isEmpty())
        rule.onNodeWithContentDescription("Undo last choice").performClick()
        rule.runOnIdle { assertEquals("review-0",state.current?.id); assertTrue(state.trashIds.isEmpty()) }
        rule.onNodeWithTag("review-current").performTouchInput { swipeRight(durationMillis=350) }
        rule.waitUntil(5_000) { state.current?.id=="review-1" && !state.busy }
        rule.onNodeWithText("Trash",substring=false).performClick()
        rule.waitUntil(5_000) { state.current?.id=="review-2" && !state.busy }
        assertTrue(trash.isEmpty())
        rule.onNodeWithContentDescription("Review choices").performClick()
        rule.onNodeWithText("Marked (1)").assertIsDisplayed()
        rule.onNodeWithText("Kept (1)").performClick()
        rule.onNodeWithTag("choice-review-0").assertIsDisplayed()
        rule.onNodeWithTag("choice-review-1").assertDoesNotExist()
        rule.onNodeWithText("Marked (1)").performClick()
        rule.onNodeWithText("Move 1 to trash").performClick()
        rule.runOnIdle { assertEquals(listOf("review-1"),trash.single().map {it.id}) }
        screen("trash-review")
        rule.onNodeWithTag("choice-review-1").performClick()
        rule.onNodeWithText("Keep photo").performClick()
        rule.waitUntil(5_000) { state.trashIds.isEmpty() }
    }
    @Test fun albumAndIndividualPhotoSelectionScopeTheReview() {
        val state=PhotoReviewState()
        val albums=listOf(Album("downloads","Downloads",2,emptyList()),Album("camera","Camera",1,emptyList()))
        rule.setContent {val host=LocalView.current; SideEffect {view=host}; GalleryTheme {
            PhotoReviewScreen(photos,albums,photos.groupBy {it.albumId},{},{},state=state)
        } }
        rule.onNodeWithText("All photos").performClick()
        rule.onNodeWithContentDescription("Cover for Downloads").assertIsDisplayed()
        screen("review-album-covers")
        rule.onNodeWithText("Downloads").performClick()
        rule.onNodeWithTag("review-select-review-0").performClick()
        rule.onNodeWithTag("review-start").performClick()
        rule.runOnIdle {assertEquals(listOf("review-0"),state.queue.map {it.id})}
        screen("full-image-review")
    }
    @Test fun sharedTrashShowsConfirmedPhotosAndVideosRestoresAndPreservesTheReview() {
        var library by mutableStateOf(photos)
        val video=photos[2].copy(id="trash-video",type=MediaType.Video,isVideo=true,
            previewUri=Uri.fromFile(file),durationMillis=1200,durationLabel="0:01")
        var deleted by mutableStateOf(listOf(RecentlyDeletedMedia(video,System.currentTimeMillis())))
        var opened: String?=null
        val state=PhotoReviewState().apply {begin(photos)}
        rule.setContent {val host=LocalView.current;SideEffect {view=host};GalleryTheme {
            PhotoReviewScreen(library,emptyList(),emptyMap(),{}, {items ->
                deleted=deleted+items.map {RecentlyDeletedMedia(it,System.currentTimeMillis())}
                library=library.filterNot {it.id in items.map {entry->entry.id}}
            },state=state,deletedItems=deleted,onOpenDeleted={entry,_->opened=entry.mediaItem.id},
                onRestoreDeleted={entries ->
                    library=library+entries.map {it.mediaItem}
                    deleted=deleted.filterNot {it.mediaItem.id in entries.map {entry->entry.mediaItem.id}}
                })
        } }
        rule.onNodeWithTag("review-actions").onChildren().assertCountEquals(2)
        rule.onNodeWithText("Swipe left to trash").assertDoesNotExist()
        rule.onNodeWithText("Swipe right to keep").assertDoesNotExist()
        rule.onNodeWithText("Trash",substring=false).performClick()
        rule.waitUntil(5_000) {state.current?.id=="review-1" && !state.busy}
        rule.onNodeWithContentDescription("Review choices").performClick()
        rule.onNodeWithText("Marked (1)").assertIsDisplayed()
        rule.onNodeWithText("Move 1 to trash").performClick()
        rule.waitUntil(5_000) {state.trashIds.isEmpty()}
        rule.onNodeWithContentDescription("Open Recently deleted").performClick()
        rule.onNodeWithTag("trash-item-trash-video").performClick()
        rule.runOnIdle {assertEquals("trash-video",opened)}
        rule.onNodeWithTag("trash-item-review-0").assertIsDisplayed()
        rule.onNodeWithTag("trash-item-trash-video").assertIsDisplayed()
        screen("shared-review-trash")
        rule.onNodeWithTag("trash-item-review-0").performTouchInput {longClick()}
        rule.onNodeWithText("Restore",substring=false).performClick()
        rule.onNodeWithText("Restore this item?").assertIsDisplayed()
        rule.onNode(hasText("Restore") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) {deleted.none {it.mediaItem.id=="review-0"}}
        rule.onNodeWithTag("trash-item-review-0").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Continue reviewing").performClick()
        rule.onNodeWithTag("review-current").assertIsDisplayed()
        rule.runOnIdle {assertEquals("review-1",state.current?.id)}
    }
    @Test fun completedReviewOpensBothGroupsAndOnlySubmitsRevisedMarks() {
        val state = PhotoReviewState().apply { begin(photos) }
        val requests = mutableListOf<List<String>>()
        rule.setContent {
            val host = LocalView.current
            SideEffect { view = host }
            GalleryTheme { PhotoReviewScreen(photos, emptyList(), emptyMap(), {},
                { batch -> requests += batch.map { it.id } }, state = state) }
        }
        repeat(2) { rule.onNodeWithText("Keep").performClick() }
        rule.onNodeWithText("Trash").performClick()
        rule.onNodeWithText("Marked (1)").assertIsDisplayed()
        rule.onNodeWithText("Kept (2)").performClick()
        screen("kept-results")
        val tile = rule.onNodeWithTag("choice-review-0")
        val width = tile.fetchSemanticsNode().boundsInRoot.width
        tile.performClick()
        val preview = rule.onNodeWithTag("choice-preview")
        assertTrue(preview.fetchSemanticsNode().boundsInRoot.width > width * 1.8f)
        preview.performTouchInput { swipeLeft() }
        rule.onNodeWithText("2 of 2").assertIsDisplayed()
        screen("choice-preview")
        rule.onNodeWithText("Mark for trash").performClick()
        rule.onNodeWithText("Marked (2)").performClick()
        rule.onNodeWithTag("choice-review-2").performClick()
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithTag("choice-preview").assertDoesNotExist()
        rule.onNodeWithTag("choice-review-2").performClick()
        rule.onNodeWithText("Keep photo").performClick()
        assertTrue(requests.isEmpty())
        rule.onNodeWithText("Move 1 to trash").performClick()
        rule.runOnIdle { assertEquals(listOf("review-1"), requests.single()) }
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithContentDescription("Review choices").performClick()
        rule.onNodeWithText("Kept (2)").assertIsDisplayed()
    }
    @Test fun reviewLayoutChangesBothGroupsAndPreviewReturnsToCurrentTile() {
        val library=(0..11).map { photos[0].copy(id="large-$it") }
        val state=PhotoReviewState().apply { begin(library); repeat(12) { decide(it < 6) } }
        rule.setContent {
            val host = LocalView.current
            SideEffect { view = host }
            GalleryTheme { PhotoReviewScreen(library,emptyList(),emptyMap(),{},{},state=state) }
        }
        val large = rule.onNodeWithTag("choice-large-6").fetchSemanticsNode().boundsInRoot.width
        rule.onNodeWithContentDescription("Review layout").performClick()
        rule.onNodeWithText("Compact · 4 columns").performClick()
        assertTrue(rule.onNodeWithTag("choice-large-6").fetchSemanticsNode().boundsInRoot.width < large * .6f)
        rule.onNodeWithText("Kept (6)").performClick()
        val tile = rule.onNodeWithTag("choice-large-0")
        assertTrue(tile.fetchSemanticsNode().boundsInRoot.width < large * .6f)
        screen("review-compact")
        rule.mainClock.autoAdvance = false
        try {
            tile.performClick()
            rule.mainClock.advanceTimeBy(96)
            rule.onNodeWithTag("choice-transition").assertExists()
            screen("review-opening")
            rule.mainClock.advanceTimeBy(800)
            rule.onNodeWithTag("choice-transition").assertDoesNotExist()
            rule.onNodeWithTag("choice-preview").performTouchInput { swipeLeft() }
            rule.mainClock.advanceTimeBy(800)
            rule.onNodeWithText("2 of 6").assertIsDisplayed()
            rule.onNodeWithContentDescription("Back").performClick()
            rule.mainClock.advanceTimeBy(96)
            rule.onNodeWithTag("choice-transition").assertExists()
            screen("review-return")
            rule.mainClock.advanceTimeBy(800)
        } finally { rule.mainClock.autoAdvance = true }
        rule.onNodeWithTag("choice-large-1").assertIsDisplayed()
        tile.performClick()
        rule.onNodeWithTag("choice-preview").performTouchInput { swipeDown() }
        rule.onNodeWithTag("choice-preview").assertDoesNotExist()
        assertEquals(6,state.kept)
    }
    @Test fun cancelledSwipesSpringBackAndCommittedSwipesHaveAnIntermediateFrame() {
        val state=PhotoReviewState().apply {begin(photos)}
        rule.setContent {val host=LocalView.current;SideEffect {view=host};GalleryTheme {
            PhotoReviewScreen(photos,emptyList(),emptyMap(),{},{},state=state)
        } }
        val card=rule.onNodeWithTag("review-current")
        val resting=card.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance=false
        try {
            card.performTouchInput {down(center);moveTo(Offset(center.x+width*.06f,center.y));moveTo(Offset(center.x+width*.20f,center.y))}
            rule.mainClock.advanceTimeByFrame()
            val held=card.fetchSemanticsNode().boundsInRoot
            assertTrue(held.left > resting.left+20f)
            card.performTouchInput {advanceEventTime(300);up()}
            rule.mainClock.advanceTimeBy(48)
            val returning=card.fetchSemanticsNode().boundsInRoot
            assertTrue("A short swipe should return through intermediate positions",returning.left > resting.left+2f && returning.left < held.left)
            rule.mainClock.advanceTimeBy(800)
            assertEquals(resting.left,card.fetchSemanticsNode().boundsInRoot.left,1f)
            assertTrue(state.choices.isEmpty())
            rule.onNodeWithText("Keep",substring=false).performClick()
            rule.mainClock.advanceTimeBy(64)
            assertEquals("review-1",state.current?.id)
            assertTrue(rule.onNodeWithTag("review-outgoing-review-0").fetchSemanticsNode().boundsInRoot.left > resting.left+20f)
            screen("keep-intermediate")
            rule.mainClock.advanceTimeBy(400)
            assertEquals("review-1",state.current?.id)
            assertEquals(resting.left,card.fetchSemanticsNode().boundsInRoot.left,1f)
        } finally {rule.mainClock.autoAdvance=true}
    }
    @Test fun rapidShortFlicksKeepAndTrashWithoutWaitingForThePreviousExit() {
        val items=(0..7).map {photos[0].copy(id="fast-$it")}
        val state=PhotoReviewState().apply {begin(items)}
        rule.setContent {GalleryTheme {PhotoReviewScreen(items,emptyList(),emptyMap(),{},{},state=state)}}
        rule.mainClock.autoAdvance=false
        try {
            listOf(true,true,false,true,false).forEachIndexed { index, keep ->
                rule.onNodeWithTag("review-current").performTouchInput {
                    val start=Offset(width*.5f,center.y)
                    val sign=if(keep) 1f else -1f
                    down(start)
                    moveTo(start+Offset(sign*width*.06f,0f),16)
                    moveTo(start+Offset(sign*width*.15f,0f),16)
                    up()
                }
                rule.mainClock.advanceTimeBy(32)
                assertEquals("Every flick must be accepted during the previous exit",index+1,state.choices.size)
                assertEquals(keep,state.choices.last().keep)
                assertEquals("fast-${index+1}",state.current?.id)
            }
        } finally {rule.mainClock.autoAdvance=true}
    }
    @Test fun systemBackClosesTheViewerThenTrashThenPausesTheDeckWithoutLosingProgress() {
        val state=PhotoReviewState().apply {begin(photos);decide(true)}
        val entry=RecentlyDeletedMedia(photos[0].copy(id="trashed-only"),System.currentTimeMillis())
        var viewerOpen by mutableStateOf(false)
        var viewerBacks=0
        var featureExits=0
        rule.setContent {GalleryTheme {
            BackHandler(enabled=viewerOpen) {viewerOpen=false;viewerBacks++}
            PhotoReviewScreen(photos,emptyList(),emptyMap(),{featureExits++},{},state=state,
                deletedItems=listOf(entry),onOpenDeleted={_,_->viewerOpen=true},backEnabled=!viewerOpen)
        }}
        rule.onNodeWithContentDescription("Review choices").performClick()
        rule.onNodeWithContentDescription("Open Recently deleted").performClick()
        rule.onNodeWithTag("trash-item-trashed-only").performClick()
        androidx.test.espresso.Espresso.pressBack()
        rule.runOnIdle {assertEquals(1,viewerBacks);assertFalse(viewerOpen);assertEquals(0,featureExits)}
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithText("Review choices").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithTag("review-current").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithContentDescription("Resume review").assertIsDisplayed()
        rule.runOnIdle {assertEquals(0,featureExits);assertEquals("review-1",state.current?.id)}
        rule.onNodeWithContentDescription("Resume review").performClick()
        rule.onNodeWithTag("review-current").assertIsDisplayed()
        rule.runOnIdle {assertEquals("review-1",state.current?.id);assertEquals(1,state.choices.size)}
        androidx.test.espresso.Espresso.pressBack()
        androidx.test.espresso.Espresso.pressBack()
        rule.runOnIdle {assertEquals(1,featureExits)}
    }
    @Test fun bundledSegmentationReplacesBackgroundsAndExportPreservesThePersonAndOriginal() = runBlocking {
        val source=BitmapFactory.decodeFile(file.absolutePath)
        val original=file.readBytes()
        val mask=PortraitSegmentation.createMask(source)
        val renderer=PhotoEditRenderer(source).apply {portraitMask=mask}
        val folder=File(context.getExternalFilesDir(null),"review-portrait-verification").apply {mkdirs()}
        try {
            for((name,color) in listOf("white" to Color.WHITE,"blue" to 0xff4388c7.toInt(),"red" to 0xffc74343.toInt())) {
                val rendered=renderer.render(PhotoEditRecipe(backgroundColor=color))
                try {
                    assertTrue("$name background must replace the curtains",distance(color,rendered.getPixel(10,10))<18)
                    assertTrue("The face must retain its original pixels",distance(source.getPixel(410,200),rendered.getPixel(410,200))<18)
                    File(folder,"portrait-$name.png").outputStream().use {rendered.compress(Bitmap.CompressFormat.PNG,100,it)}
                } finally {rendered.recycle()}
            }
            val item=photos.first()
            val uri=PhotoEditorRepository(context).saveEditedCopy(item,PhotoEditRecipe(backgroundColor=0xff4388c7.toInt(),
                cropRect=normalizedCropRectForAspect(source.width.toFloat()/source.height,35f/45f)))
            assertNotNull(uri); outputs += uri!!
            val exported=context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
            try { assertEquals(35f/45f,exported.width.toFloat()/exported.height,.004f)
                assertTrue(distance(0xff4388c7.toInt(),exported.getPixel(5,5))<35) }
            finally {exported.recycle()}
            assertArrayEquals(original,file.readBytes())
        } finally {renderer.close();mask.recycle();source.recycle()}
    }
    @Test fun portraitEditorColorFrameUndoAndSaveCopyWorkTogether() {
        rule.setContent {val host=LocalView.current;SideEffect {view=host};GalleryTheme {
            PhotoEditorScreen(photos.first(),PhotoEditorRepository(context),onBack={},onSaved={outputs += it})
        } }
        rule.onNodeWithText("Portrait",substring=false).performClick()
        rule.waitUntil(15_000) {rule.onAllNodesWithText("Blue").fetchSemanticsNodes().any {!it.config.contains(SemanticsProperties.Disabled)}}
        rule.onNodeWithText("White").performClick()
        ready(); rule.waitForIdle()
        rule.mainClock.autoAdvance=false
        try {
            rule.onNodeWithText("Blue").performClick()
            rule.mainClock.advanceTimeByFrame()
            rule.waitUntil(10_000) {
                rule.mainClock.advanceTimeByFrame()
                rule.onAllNodes(hasTestTag("editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()
            }
            var sawIntermediate=false
            for(frame in 0 until 8) {
                rule.mainClock.advanceTimeBy(32)
                val middle=backgroundPixel()
                if(Color.red(middle)>75 && Color.red(middle)<245) {
                    sawIntermediate=true;screen("portrait-background-intermediate");break
                }
            }
            assertTrue("A background change must include a mixed-color intermediate frame",sawIntermediate)
            rule.mainClock.advanceTimeBy(400)
            assertTrue(distance(0xff4388c7.toInt(),backgroundPixel())<35)
        } finally {rule.mainClock.autoAdvance=true}
        rule.onNodeWithText("Photo size").performClick()
        rule.onNodeWithText("35 × 45 mm").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.onNodeWithText("35 × 45 mm").performScrollTo().performClick()
        rule.onNodeWithText("Adjust framing").assertIsDisplayed().performClick()
        ready()
        val overlay=rule.onNodeWithTag("editor-crop-overlay")
        val cropBounds=overlay.fetchSemanticsNode().boundsInRoot
        val imageBounds=editorFittedImageRect(cropBounds.width,cropBounds.height,820f/1024f)
        val corner=Offset(imageBounds.left+imageBounds.width*.985f,imageBounds.bottom-6f)
        overlay.performTouchInput {swipe(corner,corner-Offset(imageBounds.width*.2f,imageBounds.height*.25f),450)}
        rule.onNodeWithContentDescription("Apply crop").performClick()
        ready()
        rule.onNodeWithText("Portrait",substring=false).performClick()
        rule.onNodeWithText("35 × 45 mm").assertIsSelected()
        rule.waitUntil(10_000) {rule.onAllNodes(hasTestTag("editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()}
        screen("portrait-editor")
        rule.onNodeWithText("Save copy").performClick()
        rule.waitUntil(15_000) {outputs.isNotEmpty()}
        val saved=context.contentResolver.openInputStream(outputs.single()).use {BitmapFactory.decodeStream(it)}
        try {assertEquals(35f/45f,saved.width.toFloat()/saved.height,.004f)
            assertTrue(distance(0xff4388c7.toInt(),saved.getPixel(5,5))<35)}finally{saved.recycle()}
    }
    private fun distance(a:Int,b:Int)=abs(Color.red(a)-Color.red(b))+abs(Color.green(a)-Color.green(b))+abs(Color.blue(a)-Color.blue(b))
    private fun ready()=rule.waitUntil(10_000) {rule.onAllNodes(hasTestTag("editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()}
    private fun backgroundPixel():Int {
        val bounds=rule.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInWindow
        val fitted=editorFittedImageRect(bounds.width,bounds.height,820f/1024f)
        val bitmap=captureEditorScreen(rule,view)
        return try {bitmap.getPixel((bounds.left+fitted.left+fitted.width*.025f).toInt(),(bounds.top+fitted.top+fitted.height*.025f).toInt())}finally {bitmap.recycle()}
    }
}
