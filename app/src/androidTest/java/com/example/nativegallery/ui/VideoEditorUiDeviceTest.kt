package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.KeyEvent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.app.Activity
import android.content.ContextWrapper
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.VideoEditClip
import com.example.nativegallery.data.VideoEditorRepository
import com.example.nativegallery.ui.theme.GalleryTheme
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class VideoEditorUiDeviceTest {
    @get:Rule val rule=createComposeRule()
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val repository=VideoEditorRepository(context)
    private lateinit var source:File
    private lateinit var clip:VideoEditClip
    private lateinit var host:View
    private val outputs=CopyOnWriteArrayList<Uri>()
    private val fixtureUris=CopyOnWriteArrayList<Uri>()
    @Before fun setup() {
        TestScreenAwake.enable()
        source=File(context.cacheDir,"video-ui-fixture.mp4")
        instrumentation.context.assets.open("video-editor-fixture.mp4").use{input->source.outputStream().use{input.copyTo(it)}}
        clip=runBlocking{repository.readClip(Uri.fromFile(source),"Generated video")}
        rule.setContent {
            val view=LocalView.current;SideEffect{host=view}
            GalleryTheme(darkTheme=true){VideoEditorWorkspace(clip,repository,onBack={},onSaved={outputs.add(it)},onFrameSaved={outputs.add(it)})}
        }
        rule.waitUntil(20_000){rule.onAllNodes(hasTestTag("video-editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()}
    }
    @After fun cleanup(){rule.mainClock.autoAdvance=true;outputs.forEach{context.contentResolver.delete(it,null,null)};fixtureUris.forEach{context.contentResolver.delete(it,null,null)};source.delete()}
    private fun tab(name:String){rule.onNodeWithText(name).performScrollTo().performClick();rule.waitForIdle()}
    private fun slider(name:String,value:Float){
        if(rule.onAllNodesWithContentDescription("$name slider").fetchSemanticsNodes().isEmpty()){
            when {
                name in listOf("Brightness","Contrast","Saturation","Warmth")->rule.onNodeWithText(name).performScrollTo().performClick()
                name=="Text size"->rule.onNodeWithText("Style").performScrollTo().performClick()
                name.startsWith("Text ")->rule.onNodeWithText("Position").performScrollTo().performClick()
            }
        }
        rule.onNodeWithContentDescription("$name slider").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress){it(value)};rule.waitForIdle()
    }
    private fun screenshot(name:String) {
        val image=captureEditorScreen(rule,host)
        try{File(context.cacheDir,"video-ui-$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{image.recycle()}
    }
    @Test fun everyToolPanelOpensAndTheMainControlsWork() {
        screenshot("overview")
        tab("Trim")
        screenshot("trim")
        rule.onNodeWithContentDescription("Play preview").performClick()
        rule.waitUntil(5000){rule.onAllNodesWithContentDescription("Pause preview").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithContentDescription("Pause preview").performClick()
        tab("Crop");rule.onNodeWithText("1:1").performClick();rule.onNodeWithText("Rotate").performClick();rule.onNodeWithText("Flip H").performClick();rule.onNodeWithText("Flip V").performClick();screenshot("crop")
        tab("Adjust");slider("Brightness",.35f);slider("Contrast",.2f);slider("Saturation",-.2f);slider("Warmth",.3f);screenshot("adjust")
        tab("Filters");rule.onNodeWithText("Mono").performClick();slider("Filter strength",.7f);screenshot("filters")
        tab("Audio");rule.onNodeWithContentDescription("Mute original audio").performClick();slider("Original volume",.4f);screenshot("audio")
        tab("Speed");rule.onNodeWithText("0.5×").performClick();screenshot("speed")
        tab("Text");rule.onNodeWithText("Add text").performClick();rule.onNodeWithText("Overlay text").performTextReplacement("Phone tested")
        slider("Text size",.09f);slider("Text horizontal position",.45f);slider("Text vertical position",.7f);screenshot("text")
        tab("Privacy");rule.onNodeWithText("Add region").performClick();rule.onNodeWithText("Blur").performClick();screenshot("privacy")
        rule.onNodeWithContentDescription("Undo video edit").performClick();rule.onNodeWithContentDescription("Redo video edit").performClick()
        rule.onNodeWithText("Export").performClick();screenshot("export-options")
        rule.onNodeWithText("Cancel").performClick()
    }
    @Test fun preciseTrimSplitRemoveAndExportWorkTogether() {
        tab("Trim")
        rule.onNodeWithText("Precise trim").performClick()
        rule.onNodeWithText("Start (seconds)").performTextReplacement("1.000")
        rule.onNodeWithText("End (seconds)").performTextReplacement("5.000")
        rule.onNodeWithText("Apply").performClick()
        rule.onNodeWithContentDescription("Video playhead").performSemanticsAction(SemanticsActions.SetProgress){it(1500f)}
        rule.onNodeWithText("Split").performClick()
        rule.onNodeWithText("Remove clip").performClick()
        rule.onNodeWithText("Export").performClick()
        rule.onNodeWithText("Save video").performClick()
        rule.waitUntil(90_000){outputs.isNotEmpty()}
        assertNotNull(context.contentResolver.openFileDescriptor(outputs.last(),"r")?.use{it.statSize.takeIf{bytes->bytes>1000}})
    }
    @Test fun toolTransitionsHaveVisibleIntermediateFramesAndKeepThePreview() {
        rule.mainClock.autoAdvance=false
        rule.onNodeWithText("Crop").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(16);screenshot("transition-016")
        rule.mainClock.advanceTimeBy(80);screenshot("transition-096")
        rule.mainClock.advanceTimeBy(240);screenshot("transition-336")
        rule.onNodeWithTag("video-editor-preview").assertIsDisplayed()
        rule.mainClock.autoAdvance=true
    }
    @Test fun privacyTrackingAndFrameSaveRunFromTheVisibleControls() {
        tab("Privacy");rule.onNodeWithText("Add region").performClick()
        rule.onNodeWithText("Track object").performScrollTo().performClick()
        if(rule.onAllNodesWithText("Tracking motion").fetchSemanticsNodes().isNotEmpty()){
            rule.mainClock.advanceTimeBy(350);screenshot("tracking-dialog")
        }
        // A changing test chart may lose tracking; either outcome must return control cleanly.
        rule.waitUntil(45_000){rule.onAllNodesWithText("Tracking motion").fetchSemanticsNodes().isEmpty()}
        if(rule.onAllNodesWithText("OK").fetchSemanticsNodes().isNotEmpty())rule.onNodeWithText("OK").performClick()
        rule.onNodeWithContentDescription("Save video frame").performClick()
        rule.waitUntil(10_000){rule.onAllNodesWithText("Frame saved to Photo Lane Edits").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun publishFixture(audio:Boolean):String {
        val title="PhotoLaneVideoTest_${System.nanoTime()}"
        val uri=requireNotNull(context.contentResolver.insert(if(audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.MediaColumns.DISPLAY_NAME,"$title.${if(audio) "m4a" else "mp4"}")
            put(MediaStore.MediaColumns.MIME_TYPE,if(audio) "audio/mp4" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH,if(audio) "Music/Photo Lane Test Fixtures" else "Movies/Photo Lane Test Fixtures")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }))
        fixtureUris.add(uri)
        instrumentation.context.assets.open(if(audio) "video-editor-music.m4a" else "video-editor-fixture.mp4").use{input->context.contentResolver.openOutputStream(uri).use{input.copyTo(requireNotNull(it))}}
        context.contentResolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)
        return title
    }
    private fun nativeClick(text:String,timeout:Long=8000):Boolean {
        fun find(node:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
            if(node==null)return null
            fun matches(value:CharSequence?)=if(text=="Select")value?.toString()?.equals(text,ignoreCase=true)==true else value?.toString()?.contains(text,ignoreCase=true)==true
            if(!node.isEditable && (matches(node.text) || matches(node.contentDescription)))return node
            for(i in 0 until node.childCount)find(node.getChild(i))?.let{return it}
            return null
        }
        val deadline=SystemClock.uptimeMillis()+timeout
        while(SystemClock.uptimeMillis()<deadline){
            var node=find(instrumentation.uiAutomation.rootInActiveWindow)
            while(node!=null){if(node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;node=node.parent}
            SystemClock.sleep(100)
        }
        return false
    }
    private fun chooseFixture(title:String):Boolean {
        val pickerDeadline=SystemClock.uptimeMillis()+90_000
        instrumentation.sendStatus(1,Bundle().apply{putString("stream","Waiting for the generated fixture in Files; unlock Files if the phone requests it.\n")})
        while(SystemClock.uptimeMillis()<pickerDeadline) {
        if(nativeClick(title,1200))return true
        if(nativeClick("Search",1200)) {
            SystemClock.sleep(350)
            fun edit(node:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
                if(node==null)return null
                if(node.className=="android.widget.EditText")return node
                for(i in 0 until node.childCount)edit(node.getChild(i))?.let{return it}
                return null
            }
            val field=edit(instrumentation.uiAutomation.rootInActiveWindow)
            field?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,title)})
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            if(nativeClick(title,8000))return true
        }
        SystemClock.sleep(150)
        }
        instrumentation.uiAutomation.takeScreenshot()?.let{image->try{File(context.cacheDir,"video-ui-picker-failure.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{image.recycle()}}
        return false
    }
    @Test fun realDocumentPickersImportMusicAndAdditionalVideo() {
        val audio=publishFixture(true);val video=publishFixture(false)
        tab("Audio");rule.onNodeWithText("Music").performClick();rule.onNodeWithText("Add music").performScrollTo().performClick()
        assertTrue("Select generated music from the system picker",chooseFixture(audio))
        nativeClick("Select",1500)
        rule.waitUntil(12_000){runCatching{rule.onAllNodesWithText("Replace music").fetchSemanticsNodes().isNotEmpty()}.getOrDefault(false)}
        screenshot("music-import")
        slider("Music volume",.25f)
        tab("Trim");rule.onNodeWithText("Add clips").performScrollTo().performClick()
        assertTrue("Select generated video from the system picker",chooseFixture(video))
        // Some DocumentsUI versions finish a one-item multi-pick immediately; others show Select.
        if(!nativeClick("Add(",1500))nativeClick("Select",1000)
        rule.waitUntil(12_000){runCatching{rule.onAllNodesWithText("Clip 2/2").fetchSemanticsNodes().isNotEmpty()}.getOrDefault(false)}
        screenshot("clip-import")
        rule.onNodeWithContentDescription("Move clip earlier").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Move clip later").performScrollTo().performClick()
    }
    @Test fun microphoneRecordingCreatesPlayableVoiceoverAndExports() {
        tab("Audio");rule.onNodeWithText("Voiceover").performClick();rule.onNodeWithText("Record voiceover").performScrollTo().performClick()
        nativeClick("While using the app",2000)
        rule.waitUntil(8000){rule.onAllNodesWithText("Stop recording").fetchSemanticsNodes().isNotEmpty()}
        SystemClock.sleep(1600)
        screenshot("voice-recording")
        rule.onNodeWithText("Stop recording").performClick()
        rule.waitUntil(8000){rule.onAllNodesWithText("Voiceover added").fetchSemanticsNodes().isNotEmpty()}
        slider("Voiceover volume",.8f)
        screenshot("voiceover")
        rule.onNodeWithText("Export").performClick();rule.onNodeWithText("Save video").performClick()
        rule.waitUntil(90_000){outputs.isNotEmpty()}
    }
    @Test fun cancellingExportReturnsToEditingAndDiscardCanBeDismissed() {
        tab("Speed");rule.onNodeWithText("0.25×").performClick()
        rule.onNodeWithText("Export").performClick();rule.onNodeWithText("2160p").performScrollTo().performClick();rule.onNodeWithText("Save video").performClick()
        rule.waitUntil(8000){rule.onAllNodesWithText("Exporting video").fetchSemanticsNodes().isNotEmpty()}
        rule.mainClock.advanceTimeBy(350)
        screenshot("export-dialog")
        rule.onNodeWithText("Cancel").performClick()
        rule.waitUntil(8000){rule.onAllNodesWithText("Export cancelled").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(outputs.isEmpty())
        rule.onNodeWithContentDescription("Close video editor").performClick()
        rule.onNodeWithText("Keep editing").performClick()
        rule.onNodeWithText("Export").assertIsEnabled()
    }
    @Test fun adjustmentPixelsUpdateWhileTheSliderIsStillHeld() {
        tab("Adjust")
        fun brightness():Double {
            val bounds=rule.onNodeWithTag("video-editor-preview").fetchSemanticsNode().boundsInWindow
            val image=captureEditorScreen(rule,host)
            try{
                var sum=0L;var count=0
                for(y in (bounds.center.y-30).toInt() until (bounds.center.y+30).toInt() step 3)
                    for(x in (bounds.center.x-60).toInt() until (bounds.center.x+60).toInt() step 3){val color=image.getPixel(x,y);sum+=android.graphics.Color.red(color)+android.graphics.Color.green(color)+android.graphics.Color.blue(color);count++}
                return sum.toDouble()/count/765
            }finally{image.recycle()}
        }
        val before=brightness()
        val slider=rule.onNodeWithContentDescription("Brightness slider")
        slider.performTouchInput{down(center);moveTo(Offset(width*.86f,center.y))}
        SystemClock.sleep(450)
        val during=brightness()
        screenshot("slider-held")
        slider.performTouchInput{up()}
        assertTrue("The live video must brighten before releasing the slider: $before -> $during",during>before+.06)
    }
    @Test fun realTimePanelAndSliderMotionIsMeasuredOnThePhone() {
        var activityContext:android.content.Context=host.context
        while(activityContext is ContextWrapper && activityContext !is Activity)activityContext=activityContext.baseContext
        val window=(activityContext as Activity).window
        val thread=HandlerThread("video-motion-metrics").apply{start()}
        val frames=CopyOnWriteArrayList<Double>()
        val listener=android.view.Window.OnFrameMetricsAvailableListener{_,metrics,_->frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION)/1_000_000.0)}
        rule.runOnUiThread{window.addOnFrameMetricsAvailableListener(listener,Handler(thread.looper))}
        rule.mainClock.autoAdvance=false
        try{
            for(name in listOf("Trim","Crop","Adjust","Filters","Audio","Speed","Text","Privacy","Adjust")){
                // Test scroll helpers animate internally; finish that scroll before clock control.
                rule.mainClock.autoAdvance=true
                rule.onNodeWithText(name).performScrollTo()
                rule.mainClock.autoAdvance=false
                rule.onNodeWithText(name).performClick()
                repeat(22){rule.mainClock.advanceTimeBy(16);SystemClock.sleep(16)}
                rule.onNodeWithTag("video-editor-preview").assertIsDisplayed()
            }
            val slider=rule.onNodeWithContentDescription("Brightness slider")
            slider.performTouchInput{down(center)}
            for(step in 1..12){slider.performTouchInput{moveTo(Offset(width*(.5f+step*.025f),center.y))};rule.mainClock.advanceTimeBy(16);SystemClock.sleep(16)}
            slider.performTouchInput{up()}
            repeat(20){rule.mainClock.advanceTimeBy(16);SystemClock.sleep(16)}
            val sorted=frames.sorted()
            assertTrue("Capture actual rendered frames",sorted.size>30)
            fun percentile(fraction:Double)=sorted[((sorted.size-1)*fraction).toInt()]
            File(context.cacheDir,"video-motion-metrics.json").writeText("{\"frames\":${sorted.size},\"medianMs\":${percentile(.5)},\"p95Ms\":${percentile(.95)},\"p99Ms\":${percentile(.99)},\"over32Ms\":${sorted.count{it>32}}}")
            screenshot("motion-verified")
        }finally{
            rule.runOnUiThread{window.removeOnFrameMetricsAvailableListener(listener)}
            thread.quitSafely();rule.mainClock.autoAdvance=true
        }
    }
    @Test fun aContinuousFingerDragScrubsAcrossJoinedClipBoundaries() {
        tab("Trim")
        val playhead=rule.onNodeWithContentDescription("Video playhead")
        for(time in listOf(2000f,4000f)){
            playhead.performSemanticsAction(SemanticsActions.SetProgress){it(time)}
            rule.onNodeWithText("Split").performClick()
        }
        rule.onNodeWithContentDescription("Done with tool").performClick()
        playhead.performTouchInput{down(Offset(16f,center.y))}
        SystemClock.sleep(40)
        for(step in 1..10){playhead.performTouchInput{moveTo(Offset(16f+(width-32)*step/10f,center.y))};SystemClock.sleep(30)}
        playhead.performTouchInput{up()}
        val progress=playhead.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertTrue("The same drag must reach the final clip: $progress",progress>5000)
    }
}
