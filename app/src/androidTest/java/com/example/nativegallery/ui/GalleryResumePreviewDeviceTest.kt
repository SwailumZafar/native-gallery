package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.nativegallery.ui.components.GalleryImage
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A loaded bitmap must survive provider metadata changes without recreating its tile. */
class GalleryResumePreviewDeviceTest {
    @get:Rule val rule = createComposeRule()
    @Test fun aRetainedArrivalStaysVisibleWhenItsRevisionAndUriChange() {
        TestScreenAwake.enable()
        val revision = mutableStateOf("pending")
        val uri = mutableStateOf(Uri.parse("content://resume-preview-fixture/one"))
        val arrival = mutableStateOf(true)
        val bitmap = Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN) }
        val initial = mutableStateOf<Bitmap?>(bitmap)
        try {
            rule.setContent {
                GalleryTheme {
                    GalleryImage(null,uri.value,"Retained arrival",Modifier.size(100.dp).testTag("resume-preview"),
                        backgroundColor=Color.Black,cachedOnly=true,initialBitmap=initial.value,
                        cacheRevision=revision.value,animateImageOnLoad=arrival.value,animatedPlaceholder=false)
                }
            }
            fun assertVisible(stage:String) {
                rule.waitForIdle()
                val pixel = rule.onNodeWithTag("resume-preview").captureToImage().toPixelMap()[50,50]
                assertTrue("Loaded image must stay visible $stage: $pixel",pixel.green>.8f && pixel.red<.15f)
            }
            assertVisible("after arrival")
            rule.mainClock.autoAdvance = false
            rule.runOnIdle { revision.value="provider-finished-writing" }
            rule.mainClock.advanceTimeByFrame()
            assertVisible("when the pending file metadata settles")
            rule.runOnIdle { initial.value=null;revision.value="background-refresh" }
            rule.mainClock.advanceTimeByFrame()
            assertVisible("while the revised source is being decoded")
            rule.mainClock.autoAdvance = true
            rule.runOnIdle { initial.value=bitmap }
            rule.runOnIdle { uri.value=Uri.parse("content://resume-preview-fixture/two");revision.value="new-cover" }
            assertVisible("when a retained tile gets a new source")
        } finally { rule.mainClock.autoAdvance = true; bitmap.recycle() }
    }
}
