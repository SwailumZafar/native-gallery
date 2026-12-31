@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class GalleryRefinementDeviceTest {
    @get:Rule val rule = createComposeRule()
    @Before fun awake() = TestScreenAwake.enable()

    @Test fun openingAndClosingEndpointsStayOnTheDrawnCoverInsideAnOffsetRoot() = coverEndpoints(false)

    @Test fun springStartsImmediatelyAtThePartiallyVisibleBottomCover() = coverEndpoints(true)

    private fun coverEndpoints(bottom: Boolean) {
        val sources = AlbumTransitionSources<GraphicsLayer>()
        val transition = mutableStateOf<AlbumTransitionSpec?>(null)
        val hiddenId = derivedStateOf { transition.value?.album?.id }
        var root by mutableStateOf(Rect.Zero)
        lateinit var view: View
        rule.setContent {
        val currentView = LocalView.current
        SideEffect { view = currentView }
        GalleryTheme {
            Box(Modifier.fillMaxSize().padding(20.dp)) {
                CompositionLocalProvider(LocalAlbumTransitionSources provides sources) {
                    Box(Modifier.fillMaxSize().background(Color.Black).testTag("endpoint-root")
                        .onGloballyPositioned { root = it.albumBoundsInWindow() }) {
                        val placement = if (bottom) Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                            .offset(y = 32.dp) else Modifier.offset(30.dp, 90.dp)
                        Box(placement.size(140.dp, 100.dp)
                            .graphicsLayer { scaleX = 0.93f; scaleY = 0.93f; translationX = 17f }
                            .clip(RoundedCornerShape(14.dp))
                            .albumTransitionSource("endpoint", hiddenId, cornerRadiusDp = 14f)
                            .background(Color.Magenta))
                        PositionAwareAlbumTransitionOverlay(transition.value, null, { -1 }, root.width, root.height, root,
                            onCommitted = {}, onFinished = {}) { Box(Modifier.fillMaxSize().background(Color.Blue)) }
                    }
                }
            }
        } }
        rule.waitUntil { sources.get("endpoint") != null }
        val evidence = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "refinement-verification").apply { mkdirs() }
        fun capture(): Bitmap {
            // A new layer may not be in the previous compositor buffer. Hold the animation
            // clock and wait for the same two real commits used by the editor pixel checks.
            val full = captureEditorScreen(rule, view)
            val bitmap = Bitmap.createBitmap(full, root.left.toInt(), root.top.toInt(), root.width.toInt(), root.height.toInt())
            if (bitmap !== full) full.recycle()
            return bitmap
        }
        rule.mainClock.autoAdvance = false
        val beforeImage = capture()
        val before = beforeImage.asImageBitmap().toPixelMap()
        fun assertSameCover() {
            val afterImage = capture()
            val after = afterImage.asImageBitmap().toPixelMap()
            fun magenta(color: Color) = color.red > 0.8f && color.blue > 0.8f && color.green < 0.15f
            var union = 0; var mismatched = 0
            for (y in 0 until before.height step 4) for (x in 0 until before.width step 4) {
                val old = magenta(before[x, y]); val now = magenta(after[x, y])
                if (old || now) { union++; if (old != now) mismatched++ }
            }
            try {
                assertTrue("The cover must remain at the exact source: $mismatched/$union displaced samples; root=$root; source=${transition.value?.tileBounds}; progress=${transition.value?.motion?.progress?.value}; available=${transition.value?.source?.available}", union > 100 && mismatched < union * 0.015f)
            } finally {
                File(evidence, "endpoint-before.png").outputStream().use { beforeImage.compress(Bitmap.CompressFormat.PNG, 100, it) }
                File(evidence, "endpoint-after.png").outputStream().use { afterImage.compress(Bitmap.CompressFormat.PNG, 100, it) }
                afterImage.recycle()
            }
        }
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle {
                val source = sources.get("endpoint")!!
                transition.value = AlbumTransitionSpec(1, Album("endpoint", "Generated cover", 1, emptyList()),
                    source.boundsInWindow, 14f * source.boundsInWindow.width / source.size.width,
                    AlbumTransitionMode.Opening, source = source, classicAnimation = bottom)
            }
            rule.mainClock.advanceTimeByFrame()
            assertSameCover()
            // The stationary tile owns the exact endpoint, even if the separate
            // overlay has not yet submitted a usable buffer.
            rule.runOnIdle { assertTrue(transition.value!!.source!!.atTile?.value == true) }
            if (bottom) {
                assertTrue(transition.value!!.tileBounds.bottom > root.bottom)
                rule.mainClock.advanceTimeBy(64)
                val progress = transition.value!!.motion.progress.value
                assertTrue("The spring must already be moving", progress > .01f)
                assertTrue("No separate bar delay", albumBarVisibility(progress, classic = true) < 1f)
            }
            val closing = AlbumTransitionMotion(false, classic = bottom)
            runBlocking { closing.progress.snapTo(0f) }
            rule.runOnIdle { transition.value = transition.value!!.copy(key = 2, mode = AlbumTransitionMode.Closing, motion = closing) }
            rule.mainClock.advanceTimeByFrame()
            assertSameCover()
        } finally { rule.mainClock.autoAdvance = true; beforeImage.recycle() }
    }

    @Test fun everyAlbumLayoutHasAnIntermediateTransitionAndOnlyOneLayoutControl() {
        val order = listOf(AlbumLayoutMode.Hero, AlbumLayoutMode.BigTiles, AlbumLayoutMode.Medium,
            AlbumLayoutMode.Basic, AlbumLayoutMode.Compact, AlbumLayoutMode.List, AlbumLayoutMode.Hero)
        val mode = mutableStateOf(order.first())
        lateinit var motion: SharedTransitionScope
        val albums = (0..11).map { Album("layout-$it", "Fixture $it", 17, emptyList()) }
        rule.setContent { GalleryTheme { SharedTransitionLayout {
            SideEffect { motion = this }
            AlbumsScreen(albums, mode.value, { mode.value = it }, {}, {}, {},
                onAlbumClick = { _, _ -> }, onAlbumBoundsChanged = { _, _ -> },
                contentPadding = PaddingValues(0.dp), listState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(), layoutTransitionScope = this)
        } } }
        rule.onAllNodesWithContentDescription("Switch layout").assertCountEquals(0)
        rule.mainClock.autoAdvance = false
        try {
            for ((old, next) in order.zipWithNext()) {
                rule.runOnIdle { mode.value = next }
                rule.mainClock.advanceTimeBy(80)
                rule.onNodeWithTag("albums-layout-${old.name}").assertExists()
                rule.onNodeWithTag("albums-layout-${next.name}").assertExists()
                // Spring settling time follows the distance travelled; Compact -> List
                // can cover the full viewport. Verify completion within a bounded clock.
                rule.mainClock.advanceTimeUntil(timeoutMillis = 1_500) {
                    !motion.isTransitionActive
                }
                rule.mainClock.advanceTimeBy(32)
                rule.onNodeWithTag("albums-layout-${old.name}").assertDoesNotExist()
                rule.onNodeWithTag("albums-layout-${next.name}").assertIsDisplayed()
            }
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun hiddenAlbumToggleKeepsItsLabelAndPositionAndOnlyComposesVisibleRows() {
        val albums = (0..99).map { Album("hidden-fixture-$it", "Fixture album $it", 17 + it, emptyList()) }
        val hidden = mutableStateMapOf<String, Boolean>()
        var changes = 0
        lateinit var view: View
        rule.setContent {
            val currentView = LocalView.current
            SideEffect { view = currentView }
            GalleryTheme {
            val count = hidden.count { it.value }
            HiddenItemsScreen(albums, hidden, count, if (count > 0) 17 else 0, {}, { album, value ->
                changes++; hidden[album.id] = value
            }, PaddingValues(0.dp))
        } }
        rule.onNodeWithText("Fixture album 99").assertDoesNotExist()
        val before = rule.onNodeWithText("Fixture album 0").fetchSemanticsNode().boundsInRoot
        val windowBounds = rule.onNodeWithText("Fixture album 0").fetchSemanticsNode().boundsInWindow
        fun rowBackground(): Int {
            val bitmap = captureEditorScreen(rule, view)
            return try { bitmap.getPixel(70, windowBounds.center.y.toInt()) } finally { bitmap.recycle() }
        }
        val background = rowBackground()
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(isToggleable())[0].performClick()
        rule.mainClock.advanceTimeBy(64)
        rule.onAllNodes(isToggleable())[0].assertIsOn()
        assertEquals("The surrounding album row must not blink while its switch moves", background, rowBackground())
        rule.onNodeWithText("17 items").assertExists()
        rule.onNodeWithText("Hidden · 17 items").assertExists()
        rule.mainClock.advanceTimeBy(400)
        rule.mainClock.autoAdvance = true
        val after = rule.onNodeWithText("Fixture album 0").fetchSemanticsNode().boundsInRoot
        assertEquals(before, after)
        rule.onNodeWithText("Hidden · 17 items").assertIsDisplayed()
        rule.runOnIdle { assertEquals(1, changes) }
    }

    @Test fun transitionSourceUsesTheCurrentAncestorTransformWithoutResizingTheCapturedCover() {
        val sources = AlbumTransitionSources<GraphicsLayer>()
        val scale = mutableFloatStateOf(1f)
        val movement = mutableFloatStateOf(0f)
        rule.setContent {
            CompositionLocalProvider(LocalAlbumTransitionSources provides sources) {
                Box(Modifier.fillMaxSize().padding(24.dp)) {
                    Box(Modifier.offset(32.dp, 70.dp).size(140.dp, 100.dp)
                        .graphicsLayer { scaleX = scale.floatValue; scaleY = scale.floatValue; translationX = movement.floatValue }
                        .albumTransitionSource("fixture", null, cornerRadiusDp = 14f)
                        .background(Color.Magenta).testTag("source"))
                }
            }
        }
        rule.waitUntil { sources.get("fixture") != null }
        val originalSize = sources.get("fixture")!!.size
        rule.runOnIdle { scale.floatValue = 0.91f; movement.floatValue = 25f }
        val expected = rule.onNodeWithTag("source").fetchSemanticsNode().boundsInWindow
        rule.runOnIdle {
            val source = sources.get("fixture")!!
            val actual = source.boundsInWindow
            assertEquals(expected.left, actual.left, 0.5f)
            assertEquals(expected.top, actual.top, 0.5f)
            assertEquals(expected.right, actual.right, 0.5f)
            assertEquals(expected.bottom, actual.bottom, 0.5f)
            assertEquals(originalSize, source.size)
        }
    }
}
