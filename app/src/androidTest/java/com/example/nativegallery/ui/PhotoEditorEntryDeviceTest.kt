package com.example.nativegallery.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.MainActivity
import com.example.nativegallery.data.MediaPermissions
import com.example.nativegallery.data.MediaStoreGalleryRepository
import org.junit.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import java.io.File
import kotlin.math.abs

/** Real gallery navigation, with one generated photo and restored navigation preferences. */
@SdkSuppress(minSdkVersion=29)
class PhotoEditorEntryDeviceTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private val rule=createAndroidComposeRule<MainActivity>()
    private val preserveNavigation=TestRule {base,_ ->object:org.junit.runners.model.Statement() {
        override fun evaluate() {
            val prefs=context.getSharedPreferences("photo_lane_navigation",Context.MODE_PRIVATE)
            val saved=prefs.all.toMap()
            prefs.edit().clear().commit()
            try {base.evaluate()}finally {
                val restore=prefs.edit().clear()
                saved.forEach { (key,value) ->when(value) {
                    is String->restore.putString(key,value)
                    is Boolean->restore.putBoolean(key,value)
                    is Int->restore.putInt(key,value)
                    is Long->restore.putLong(key,value)
                    is Float->restore.putFloat(key,value)
                    is Set<*>->restore.putStringSet(key,value.filterIsInstance<String>().toSet())
                }}
                restore.commit()
            }
        }
    }}
    @get:Rule val rules:TestRule=RuleChain.outerRule(preserveNavigation).around(rule)
    private var uri:Uri?=null
    private lateinit var title:String
    @Before fun createPhoto() {
        TestScreenAwake.enable()
        val access=MediaPermissions.currentAccess(context)
        assumeTrue(access.hasAccess && !access.isLimited)
        title="PhotoLaneEditorEntry_${System.nanoTime()}.png"
        uri=context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME,title)
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Photo Lane Visual Test Fixtures")
            put(MediaStore.Images.Media.DATE_TAKEN,System.currentTimeMillis())
            put(MediaStore.Images.Media.IS_PENDING,1)
        })
        val image=Bitmap.createBitmap(800,800,Bitmap.Config.ARGB_8888).apply {eraseColor(0xff80cc80.toInt())}
        try {context.contentResolver.openOutputStream(requireNotNull(uri)).use {image.compress(Bitmap.CompressFormat.PNG,100,requireNotNull(it))}}finally {image.recycle()}
        context.contentResolver.update(requireNotNull(uri),ContentValues().apply {put(MediaStore.Images.Media.IS_PENDING,0)},null,null)
    }
    @After fun clean() {
        rule.mainClock.autoAdvance=true
        rule.activityRule.scenario.close()
        uri?.let {context.contentResolver.delete(it,null,null)}
        val access=MediaPermissions.currentAccess(context)
        if(access.hasAccess && !access.isLimited) MediaStoreGalleryRepository(context).loadGalleryUncached(access.mediaKinds)
    }
    @Test fun enteringFromPhotosKeepsTheActualViewerPhotoVisible() = checkEntry(false)
    @Test fun enteringFromAnAlbumKeepsTheActualViewerPhotoVisible() = checkEntry(true)
    private fun checkEntry(fromAlbum:Boolean) {
        rule.waitUntil(20_000) {rule.onAllNodesWithContentDescription(if(fromAlbum) "Albums" else "Photos").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithContentDescription(if(fromAlbum) "Albums" else "Photos").performClick()
        if(fromAlbum) {
            rule.waitUntil(15_000) {rule.onAllNodesWithText("All photos").fetchSemanticsNodes().isNotEmpty()}
            rule.onAllNodesWithText("All photos").onLast().performClick()
        }
        rule.waitUntil(20_000) {rule.onAllNodesWithContentDescription(title).fetchSemanticsNodes().isNotEmpty()}
        rule.onAllNodesWithContentDescription(title).onLast().performClick()
        rule.waitUntil(10_000) {rule.onAllNodesWithContentDescription("Edit photo").fetchSemanticsNodes().isNotEmpty()}
        rule.waitForIdle()
        fun assertPhoto(phase:String) {
            val screenshot=captureEditorScreen(rule,rule.activity.window.decorView)
            val pixels=try {screenshot.asImageBitmap().toPixelMap()}finally{screenshot.recycle()}
            val color=pixels[pixels.width/2,pixels.height/2]
            assertTrue("The actual viewer photo must remain visible $phase: $color",abs(color.red-128f/255)<.04f && abs(color.green-204f/255)<.04f && abs(color.blue-128f/255)<.04f)
        }
        assertPhoto("before opening the editor")
        rule.mainClock.autoAdvance=false
        rule.onNodeWithContentDescription("Edit photo").performClick()
        for((index,delta) in listOf(16L,32L,32L,48L,64L,96L,192L).withIndex()) {
            rule.mainClock.advanceTimeBy(delta)
            assertPhoto("during entry frame $index fromAlbum=$fromAlbum")
            if(index==1) {
                val screenshot=captureEditorScreen(rule,rule.activity.window.decorView)
                try {File(context.cacheDir,"editor-real-entry-$fromAlbum.png").outputStream().use {screenshot.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{screenshot.recycle()}
            }
        }
        rule.mainClock.autoAdvance=true
        rule.waitUntil(10_000) {rule.onAllNodes(hasTestTag("editor-preview") and hasStateDescription("Preview ready")).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithContentDescription("Close editor").performClick()
        rule.waitUntil(10_000) {rule.onAllNodesWithContentDescription("Edit photo").fetchSemanticsNodes().isNotEmpty()}
    }
}
