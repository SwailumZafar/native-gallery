package com.example.nativegallery.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import com.example.nativegallery.MainActivity
import com.example.nativegallery.data.MediaPermissions
import com.example.nativegallery.data.MediaStoreGalleryRepository
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import java.io.File

/** Real retained task + provider insertion; touches only generated photos and restores navigation. */
@SdkSuppress(minSdkVersion = 29)
class GalleryResumeUiDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val rule = createAndroidComposeRule<MainActivity>()
    private val folder = "Photo Lane Resume Fixture"
    private val before = "Resume_before.png"
    private val after = "Resume_after.png"
    private val owned = mutableListOf<Uri>()
    private fun insert(title:String,color:Int) {
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply {
            put("_display_name",title);put("mime_type","image/png")
            put("relative_path","Pictures/$folder");put("datetaken",System.currentTimeMillis());put("is_pending",1)
        }))
        owned.add(uri)
        val bitmap=Bitmap.createBitmap(240,640,Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        try { context.contentResolver.openOutputStream(uri)!!.use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
        finally { bitmap.recycle() }
        context.contentResolver.update(uri,ContentValues().apply { put("is_pending",0) },null,null)
    }
    private val preserve = TestRule { base,_ -> object:Statement() {
        override fun evaluate() {
            val prefs=context.getSharedPreferences("photo_lane_navigation",Context.MODE_PRIVATE)
            val saved=prefs.all.toMap()
            try {
                insert(before,Color.GREEN)
                base.evaluate()
            } finally {
                owned.forEach { context.contentResolver.delete(it,null,null) }
                val access=MediaPermissions.currentAccess(context)
                if(access.hasAccess && !access.isLimited) MediaStoreGalleryRepository(context).loadGalleryUncached(access.mediaKinds)
                prefs.edit().clear().apply {
                    saved.forEach { (key,value) -> when(value) {
                        is String->putString(key,value);is Boolean->putBoolean(key,value)
                        is Int->putInt(key,value);is Long->putLong(key,value)
                    } }
                }.commit()
            }
        }
    } }
    @get:Rule val rules:TestRule=RuleChain.outerRule(preserve).around(rule)

    @Test fun backgroundedAlbumShowsNewPhotosAndReturnsToItsUpdatedCover() {
        TestScreenAwake.enable()
        rule.waitUntil(30_000) { rule.onAllNodesWithText("Search albums").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performTextInput(folder)
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription(folder).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithContentDescription(folder).onFirst().performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription(before).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { rule.activity.moveTaskToBack(true) }
        SystemClock.sleep(12_000)
        insert(after,Color.BLUE)
        SystemClock.sleep(600)
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
            "am start -f 0x20020000 -n com.swailumzafar.nativegallery/com.example.nativegallery.MainActivity"
        )).use { it.readBytes() }
        rule.runOnIdle {
            assertEquals("Recents must resume the same activity",androidx.lifecycle.Lifecycle.State.RESUMED,rule.activity.lifecycle.currentState)
        }
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription(after).fetchSemanticsNodes().isNotEmpty() }
        fun assertColor(title:String,blue:Boolean) {
            val node=rule.onAllNodesWithContentDescription(title).onFirst().fetchSemanticsNode()
            val screenshot=captureEditorScreen(rule,rule.activity.window.decorView)
            val bounds=node.boundsInWindow
            val pixel=try {
                File(context.cacheDir,"resume-${if(blue) "blue" else "green"}.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG,100,it) }
                screenshot.asImageBitmap().toPixelMap()[bounds.center.x.toInt(),bounds.center.y.toInt()]
            } finally { screenshot.recycle() }
            // Album cards intentionally shade their cover behind the labels.
            assertTrue("Loaded $title cannot remain grey: $pixel",if(blue) pixel.blue>.45f && pixel.red<.15f && pixel.green<.15f else pixel.green>.85f && pixel.red<.15f)
        }
        var lastFailure:Throwable?=null
        try { rule.waitUntil(10_000) {
            try { assertColor(after,true);assertColor(before,false);true } catch(error:Throwable) {lastFailure=error;false}
        } } catch(error:Throwable) {
            throw AssertionError("Retained previews after resume: ${lastFailure?.message}",error)
        }
        assertTrue("A retained task must not replay the intro",rule.onAllNodesWithContentDescription("Photo Lane").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithContentDescription("Back").performClick()
        // The retained search still contains our query, so its empty placeholder is hidden.
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription(folder).fetchSemanticsNodes().isNotEmpty() }
        try { rule.waitUntil(10_000) {
            try { assertColor(folder,true);true } catch(error:Throwable) {lastFailure=error;false}
        } } catch(error:Throwable) {throw AssertionError("Album cover after return: ${lastFailure?.message}",error)}
        // The activity rule closes this temporary search; saved navigation is restored outside it.
    }
}
