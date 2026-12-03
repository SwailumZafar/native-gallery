package com.example.nativegallery.ui

import android.content.ContentValues
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.MainActivity
import com.example.nativegallery.data.MediaPermissions
import com.example.nativegallery.data.MediaStoreGalleryRepository
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import java.io.File

/** Real library -> viewer -> editor -> landscape -> viewer, with navigation restored. */
class VideoEditorEntryDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val rule=createAndroidComposeRule<MainActivity>()
    private var fixture:Uri?=null
    private val preserveNavigation=TestRule{base,_->object:org.junit.runners.model.Statement(){override fun evaluate(){
        val prefs=context.getSharedPreferences("photo_lane_navigation",Context.MODE_PRIVATE)
        val saved=prefs.all.toMap();prefs.edit().clear().commit()
        try{base.evaluate()}finally{
            val editor=prefs.edit().clear()
            saved.forEach{(key,value)->when(value){is String->editor.putString(key,value);is Int->editor.putInt(key,value);is Long->editor.putLong(key,value);is Float->editor.putFloat(key,value);is Boolean->editor.putBoolean(key,value);is Set<*>->editor.putStringSet(key,value.filterIsInstance<String>().toSet())}}
            editor.commit()
        }
    }}}
    @get:Rule val rules:TestRule=RuleChain.outerRule(preserveNavigation).around(rule)
    @After fun clean(){
        rule.mainClock.autoAdvance=true
        rule.activityRule.scenario.close()
        fixture?.let{context.contentResolver.delete(it,null,null)}
        val access=MediaPermissions.currentAccess(context)
        if(access.hasAccess && !access.isLimited)MediaStoreGalleryRepository(context).loadGalleryUncached(access.mediaKinds)
    }
    @Test fun actualGalleryVideoOpensEditsSmoothlyAndWorksInLandscape() {
        TestScreenAwake.enable()
        val title="PhotoLaneVideoEntry_${System.nanoTime()}.mp4"
        val uri=requireNotNull(context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Video.Media.DISPLAY_NAME,title);put(MediaStore.Video.Media.MIME_TYPE,"video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/Photo Lane Test Fixtures")
            put(MediaStore.Video.Media.DATE_TAKEN,System.currentTimeMillis());put(MediaStore.Video.Media.IS_PENDING,1)
        }))
        fixture=uri
        instrumentation.context.assets.open("video-editor-fixture.mp4").use{input->context.contentResolver.openOutputStream(uri).use{input.copyTo(requireNotNull(it))}}
        context.contentResolver.update(uri,ContentValues().apply{put(MediaStore.Video.Media.IS_PENDING,0)},null,null)
        rule.waitUntil(25_000){rule.onAllNodesWithContentDescription("Photos").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithContentDescription("Photos").performClick()
        rule.waitUntil(25_000){rule.onAllNodesWithContentDescription(title).fetchSemanticsNodes().isNotEmpty()}
        // Playback continuously updates position; step frames while navigating the viewer.
        rule.mainClock.autoAdvance=false
        rule.onAllNodesWithContentDescription(title).onLast().performClick()
        rule.waitUntil(12_000){rule.mainClock.advanceTimeBy(32);rule.onAllNodesWithContentDescription("Edit video").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithContentDescription("Edit video").performClick()
        rule.waitUntil(20_000){rule.mainClock.advanceTimeBy(32);rule.onAllNodes(hasTestTag("video-editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()}
        rule.mainClock.autoAdvance=true
        val before=captureEditorScreen(rule,rule.activity.window.decorView)
        try{File(context.cacheDir,"video-ui-real-entry.png").outputStream().use{before.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{before.recycle()}
        val orientation=rule.activity.requestedOrientation
        try{
            rule.runOnIdle{rule.activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
            rule.waitUntil(10_000){context.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE}
            rule.onNodeWithTag("video-editor-preview").assertIsDisplayed()
            rule.onNodeWithText("Crop").performScrollTo().performClick()
            rule.onNodeWithText("16:9").performClick()
            val landscape=captureEditorScreen(rule,rule.activity.window.decorView)
            try{File(context.cacheDir,"video-ui-landscape.png").outputStream().use{landscape.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{landscape.recycle()}
            rule.onNodeWithContentDescription("Undo video edit").performClick()
        }finally{rule.runOnIdle{rule.activity.requestedOrientation=orientation}}
        // A playing viewer intentionally keeps updating; drive frames instead of waiting for idle.
        rule.mainClock.autoAdvance=false
        rule.onNodeWithContentDescription("Close video editor").performClick()
        rule.waitUntil(10_000){rule.mainClock.advanceTimeBy(32);rule.onAllNodesWithContentDescription("Edit video").fetchSemanticsNodes().isNotEmpty()}
        assertTrue("Generated original remains readable",context.contentResolver.openFileDescriptor(uri,"r")!!.use{it.statSize}>1000)
    }
}
