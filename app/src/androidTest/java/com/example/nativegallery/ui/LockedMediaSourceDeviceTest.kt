package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercises the actual vault grid row with generated pixels; no private vault data is used. */
class LockedMediaSourceDeviceTest {
    @get:Rule val rule=createComposeRule()
    @Test fun theViewerOwnsOnlyItsCurrentTileUntilDismissalOrCancellationFinishes() {
        TestScreenAwake.enable()
        val items=(0..1).map { MediaItem("vault-source-$it","fixture",MediaType.Photo,"Vault fixture $it","",
            contentUri=Uri.parse("content://vault-source-fixture/${System.nanoTime()}-$it")) }
        items.forEachIndexed { index,item ->
            val bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply {
                eraseColor(if(index==0) android.graphics.Color.GREEN else android.graphics.Color.BLUE)
            }
            ThumbnailMemoryCache.put(ThumbnailMemoryCache.key(mediaThumbnailCacheUri(item)!!,384),bitmap)
        }
        val active=mutableStateOf<String?>(null)
        lateinit var view:View
        try {
            rule.setContent { view=LocalView.current; GalleryTheme {
                Box(Modifier.width(220.dp).background(Color.Black)) {
                    LockedMediaGridRow(items,emptySet(),{_,_->},{},{_,_->},activeMediaId=active.value,columns=2)
                }
            } }
            fun color(index:Int):Color {
                val bounds=rule.onNodeWithContentDescription(items[index].title).fetchSemanticsNode().boundsInWindow
                val screenshot=captureEditorScreen(rule,view)
                return try {screenshot.asImageBitmap().toPixelMap()[bounds.center.x.toInt(),bounds.center.y.toInt()]}
                finally {screenshot.recycle()}
            }
            assertTrue(color(0).green>.9f)
            rule.runOnIdle {active.value=items[0].id}
            assertTrue("The dragged photo cannot remain behind in the vault grid",color(0).green<.1f)
            assertTrue("Other photos remain visible",color(1).blue>.9f)
            rule.runOnIdle {active.value=items[1].id}
            assertTrue("Paging restores the previous source",color(0).green>.9f)
            assertTrue("The new current source is hidden",color(1).blue<.1f)
            rule.runOnIdle {active.value=null}
            assertTrue("Dismiss/cancel restores the source",color(1).blue>.9f)
        } finally {items.forEach {ThumbnailMemoryCache.remove(ThumbnailMemoryCache.key(mediaThumbnailCacheUri(it)!!,384))}}
    }
}
