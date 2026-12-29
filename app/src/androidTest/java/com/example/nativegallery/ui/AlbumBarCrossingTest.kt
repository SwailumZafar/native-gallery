@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.graphics.Bitmap
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.Album
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

class AlbumBarCrossingTest {
    @get:Rule val rule = createComposeRule()

    // Compare the real foreground cover with the same cover behind the pill.
    // With the old draw order half the buttons disappear even at low progress.
    @Test fun bottomCoverNeverCutsThroughThePillInEitherDirection() {
        TestScreenAwake.enable()
        val poster = Bitmap.createBitmap(180, 180, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xffb03754.toInt())
        }
        val album = Album("generated", "Test cover", 1, emptyList())
        var progress by mutableStateOf(.08f)
        var behind by mutableStateOf(true)
        var lift by mutableStateOf(false)
        var size by mutableStateOf(IntSize.Zero)
        rule.setContent {
            GalleryTheme(darkTheme = false) {
                SharedTransitionLayout(Modifier.fillMaxSize().background(Color(0xff183142))
                    .onSizeChanged { size = it }.testTag("crossing")) {
                    val scope = this
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        GalleryBottomBar(GalleryTab.Albums, true,
                            crossingVisibility = { albumBarVisibility(progress, classic = true) },
                            crossingScope = scope.takeIf { lift }, onTabSelected = {})
                    }
                    if (size.width > 0) Box(Modifier.fillMaxSize().zIndex(if (behind) -1f else 1f)) {
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        ClassicAlbumTransitionCover(album, Rect(w * .54f, h * .7f, w, h * 1.05f),
                            w, h, 32f, { progress }, null, poster)
                    }
                }
            }
        }
        fun capture(step: Float, reference: Boolean, foreground: Boolean): Bitmap {
            rule.runOnIdle { progress = step; behind = reference; lift = foreground }
            rule.waitForIdle()
            val root = rule.onNodeWithTag("crossing")
            val origin = root.fetchSemanticsNode().boundsInRoot.topLeft
            val bar = rule.onNodeWithTag("gallery-bottom-bar").fetchSemanticsNode().boundsInRoot
            val screen = root.captureToImage().asAndroidBitmap()
            val y = (bar.top - origin.y).roundToInt()
            return Bitmap.createBitmap(screen, (bar.left - origin.x).roundToInt(),
                y, bar.width.roundToInt(), bar.height.roundToInt().coerceAtMost(screen.height - y))
                .copy(Bitmap.Config.ARGB_8888, false)
        }
        fun difference(a: Bitmap, b: Bitmap): Float {
            var sum = 0L
            var count = 0
            for (y in 0 until a.height step 4) for (x in 0 until a.width step 4) {
                val p = a.getPixel(x, y)
                val q = b.getPixel(x, y)
                for (shift in 0..16 step 8) {
                    sum += abs(((p shr shift) and 255) - ((q shr shift) and 255))
                    count++
                }
            }
            return sum.toFloat() / count
        }
        val expected = capture(.08f, reference = true, foreground = false)
        val old = capture(.08f, reference = false, foreground = false)
        val corrected = capture(.08f, reference = false, foreground = true)
        val folder = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        for ((name, strip) in listOf("before" to old, "after" to corrected)) {
            File(folder, "generated-pill-$name.png").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertTrue("Fixture must catch a sliced pill", difference(expected, old) > 12f)
        assertTrue("Pill must cover the moving tile", difference(expected, corrected) < 3f)
        // In the old translucent bar the vertical edge still crossed the
        // selected tab even when the foreground order was correct.
        assertTrue("The two sides of the pill should have the same surface",
            corrected.getPixel(corrected.width / 4, corrected.height / 8) ==
                corrected.getPixel(corrected.width * 3 / 4, corrected.height / 8))
        val home = rule.onNodeWithTag("gallery-bottom-bar")
        var lastY = 0f
        for (step in listOf(0f, .08f, .2f, .35f, .45f, .35f, .2f, .08f, 0f)) {
            val reference = capture(step, true, false)
            val moving = capture(step, false, true)
            val delta = difference(reference, moving)
            assertTrue("Unexpected seam at $step with pixel difference $delta", delta < 3f)
            val top = home.fetchSemanticsNode().boundsInRoot.top
            if (step == .45f) assertTrue("Pill should glide out with the cover", top > lastY)
            lastY = top
        }
    }
}
