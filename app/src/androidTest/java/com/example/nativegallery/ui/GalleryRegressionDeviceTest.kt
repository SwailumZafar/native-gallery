@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.DocumentPhotoCategory
import com.example.nativegallery.data.DocumentPhotoMatch
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class GalleryRegressionDeviceTest {
    @get:Rule val rule = createComposeRule()
    @Before fun awake() = TestScreenAwake.enable()

    @Test fun documentsEnterAndReceiveScanResultsInsideTheGalleryLookaheadWithoutCrashing() {
        var shown by mutableStateOf(false)
        var matches by mutableStateOf(emptyList<DocumentPhotoMatch>())
        var scanning by mutableStateOf(false)
        val bills = (0..15).map { id -> DocumentPhotoMatch(
            MediaItem("bill-$id", "fixture", MediaType.Photo, "Generated invoice", "Today"),
            DocumentPhotoCategory.BillsReceipts, "Invoice Total 42", 3) }
        val menus = (0..7).map { id -> bills.first().copy(mediaItem = bills.first().mediaItem.copy(id = "menu-$id"), category = DocumentPhotoCategory.Menus) }
        rule.setContent { GalleryTheme { SharedTransitionLayout {
            AnimatedContent(shown, label = "real gallery entry") { open ->
                if (open) DocumentPhotosScreen(matches, scanning, if (matches.isEmpty()) 0 else 40, 100, null,
                    {}, {}, { _, _, _ -> }, 3)
                else Box(Modifier.fillMaxSize().background(Color.Black))
            }
        } } }
        rule.mainClock.autoAdvance = false
        try {
            repeat(3) {
                rule.runOnIdle { shown = true; matches = emptyList(); scanning = false }
                rule.mainClock.advanceTimeBy(32)
                rule.runOnIdle { matches = bills + menus; scanning = true }
                rule.mainClock.advanceTimeBy(80)
                rule.runOnIdle { matches = (bills + menus).drop(2); scanning = false }
                rule.mainClock.advanceTimeBy(600)
                rule.onNodeWithText("Document photos").assertIsDisplayed()
                rule.onNodeWithText("Menus (8)").performScrollTo().performClick()
                rule.mainClock.advanceTimeBy(600)
                rule.onNodeWithTag("document-section-Menus").assertIsDisplayed()
                rule.runOnIdle { shown = false }
                rule.mainClock.advanceTimeBy(600)
            }
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun aSharedCoverPhysicallyResizesThroughIntermediateWidthsRatherThanCrossfading() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.cacheDir, "regression-spring-cover.png")
        Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(android.graphics.Color.MAGENTA)
            fixture.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        }
        val album = Album("spring-fixture", "Generated", 1, emptyList(), coverUri = Uri.fromFile(fixture))
        var mode by mutableStateOf(AlbumLayoutMode.Hero)
        lateinit var view: View
        rule.setContent {
            val currentView = LocalView.current
            SideEffect { view = currentView }
            GalleryTheme { SharedTransitionLayout {
                AlbumsScreen(listOf(album), mode, { mode = it }, {}, {}, {},
                    onAlbumClick = { _, _ -> }, onAlbumBoundsChanged = { _, _ -> },
                    contentPadding = PaddingValues(0.dp), listState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(), layoutTransitionScope = this)
            } }
        }
        fun pinkWidth(): Int {
            val bitmap = captureEditorScreen(rule, view)
            return try {
                var left = bitmap.width; var right = -1
                for (y in 0 until bitmap.height step 3) for (x in 0 until bitmap.width step 3) {
                    val color = bitmap.getPixel(x, y)
                    if (android.graphics.Color.red(color) > 205 && android.graphics.Color.blue(color) > 205 && android.graphics.Color.green(color) < 45) {
                        left = minOf(left, x); right = maxOf(right, x)
                    }
                }
                (right - left).coerceAtLeast(0)
            } finally { bitmap.recycle() }
        }
        rule.waitUntil(5_000) { pinkWidth() > 200 }
        rule.mainClock.autoAdvance = false
        try {
            val before = pinkWidth()
            rule.runOnIdle { mode = AlbumLayoutMode.Medium }
            rule.mainClock.advanceTimeBy(112)
            val middle = pinkWidth()
            rule.mainClock.advanceTimeBy(1_000)
            val after = pinkWidth()
            assertTrue("Cover must spring through real widths: $before / $middle / $after", middle > after + 10 && middle < before - 10)
        } finally { rule.mainClock.autoAdvance = true }
    }
}
