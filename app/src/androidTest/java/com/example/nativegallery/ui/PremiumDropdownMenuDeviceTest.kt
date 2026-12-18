package com.example.nativegallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import com.example.nativegallery.ui.components.PremiumDropdownDivider
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import com.example.nativegallery.ui.components.PremiumOverflowButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PremiumDropdownMenuDeviceTest {
    @get:Rule val rule = createComposeRule()
    private val expanded = mutableStateOf(true)

    @Before fun keepAwake() = TestScreenAwake.enable()

    private fun fixture(bottom: Boolean = false) {
        rule.setContent {
            GalleryTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(Modifier.align(if (bottom) Alignment.BottomEnd else Alignment.TopEnd).padding(24.dp)) {
                        Text("Anchor")
                        PremiumDropdownMenu(expanded.value, { expanded.value = false }, Modifier.testTag("menu")) {
                            PremiumDropdownMenuItem(text = { Text("Refresh") }, onClick = { expanded.value = false },
                                modifier = Modifier.testTag("first"), leadingIcon = { Icon(Icons.Default.Settings, null) })
                            PremiumDropdownMenuItem(text = { Text("Select all") }, onClick = { expanded.value = false },
                                modifier = Modifier.testTag("second"), leadingIcon = { Icon(Icons.Default.Settings, null) })
                            PremiumDropdownDivider()
                            PremiumDropdownMenuItem(text = { Text("Settings") }, onClick = { expanded.value = false },
                                modifier = Modifier.testTag("third"), leadingIcon = { Icon(Icons.Default.Settings, null) })
                        }
                    }
                }
            }
        }
    }

    @Test fun anInitiallyExpandedMenuActuallyFadesInInsteadOfAppearingAtFullOpacity() {
        rule.mainClock.autoAdvance = false
        try {
            fixture()
            fun brightness(): Float {
                val pixels = rule.onNodeWithTag("menu").captureToImage().toPixelMap()
                // Sample inside the panel throughout its background scale, away from the moving edge.
                return pixels[pixels.width - 12, pixels.height / 2].red
            }
            val start = brightness()
            rule.mainClock.advanceTimeBy(120)
            val middle = brightness()
            rule.mainClock.advanceTimeBy(320)
            val end = brightness()
            assertTrue("Opening must begin transparent: $start", start < 0.1f)
            assertTrue("The opening must have visible intermediate frames: $start / $middle / $end", middle > start + 0.1f && middle < end - 0.05f)
            assertTrue("The settled menu must be fully visible: $end", end > 0.95f)
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun rowAndLabelAlignmentRemainEvenAcrossTheDividerAndBottomAnchors() {
        fixture(bottom = true)
        val rows = listOf("first", "second", "third").map { rule.onNodeWithTag(it).getUnclippedBoundsInRoot() }
        val labels = listOf("Refresh", "Select all", "Settings").map { rule.onNodeWithText(it).getUnclippedBoundsInRoot() }
        rows.forEach { assertEquals(48f, (it.bottom - it.top).value, 0.1f) }
        assertEquals(labels[0].left.value, labels[1].left.value, 0.1f)
        assertEquals(labels[0].left.value, labels[2].left.value, 0.1f)
        assertEquals("The divider must not add an oversized gap", (rows[1].top - rows[0].top).value,
            (rows[2].top - rows[1].top).value, 0.6f)
        Espresso.pressBack()
        rule.onNode(isPopup()).assertDoesNotExist()
        rule.runOnIdle { expanded.value = true }
        rule.onNodeWithText("Settings").performClick()
        rule.onNode(isPopup()).assertDoesNotExist()
    }

    @Test fun reversingAnExitKeepsTheMenuAndItsActionsAvailable() {
        fixture()
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle { expanded.value = false }
            rule.mainClock.advanceTimeBy(64)
            rule.runOnIdle { expanded.value = true }
            rule.mainClock.advanceTimeBy(400)
            rule.onNodeWithText("Refresh").assertIsDisplayed().performClick()
            rule.mainClock.advanceTimeBy(600)
            rule.onNode(isPopup()).assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun settledIconsStayInsideTheMenuViewportWhenScrollingLongMenus() {
        lateinit var view: android.view.View
        rule.setContent {
            val current=LocalView.current;SideEffect {view=current}
            GalleryTheme(darkTheme=true) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(Modifier.align(Alignment.TopEnd).padding(24.dp)) {
                        Text("Anchor")
                        PremiumDropdownMenu(true,{},Modifier.heightIn(max=240.dp).testTag("scroll-menu")) {
                            repeat(18) { index ->
                                PremiumDropdownMenuItem({Text("Action $index")},{},Modifier.testTag("action-$index"),
                                    leadingIcon={Box(Modifier.size(20.dp).background(Color.Magenta))})
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("action-17").performScrollTo()
        val bounds=rule.onNodeWithTag("scroll-menu").fetchSemanticsNode().boundsInWindow
        val frame=captureEditorScreen(rule,view)
        try {
            var leaked=0
            for(y in (bounds.top.toInt()-120).coerceAtLeast(0) until bounds.top.toInt()) {
                for(x in bounds.left.toInt().coerceAtLeast(0) until bounds.right.toInt().coerceAtMost(frame.width)) {
                    val pixel=frame.getPixel(x,y)
                    if(android.graphics.Color.red(pixel)>150 && android.graphics.Color.blue(pixel)>150 && android.graphics.Color.green(pixel)<50) leaked++
                }
            }
            assertEquals("Scrolled icons must not leak into the transparent anchor gutter",0,leaked)
        } finally {frame.recycle()}
    }

    @Test fun iconsAndLabelsAppearTogetherAndStayAlignedThroughTheSpring() {
        var open by mutableStateOf(false)
        lateinit var view: android.view.View
        rule.setContent {
            val current = LocalView.current; SideEffect { view = current }
            GalleryTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(Modifier.align(Alignment.TopEnd).padding(24.dp)) {
                        PremiumOverflowButton(open, { open = !open }, "Fixture kebab")
                        PremiumDropdownMenu(open, { open = false }, Modifier.testTag("kebab-popover")) {
                            listOf("Refresh", "Select all", "Settings").forEach { label ->
                                PremiumDropdownMenuItem({
                                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(12.dp).background(Color.Cyan))
                                        Text(label)
                                    }
                                }, { open = false },
                                    leadingIcon = { Box(Modifier.size(20.dp).background(Color.Magenta)) })
                            }
                        }
                    }
                }
            }
        }
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "kebab-verification").apply { mkdirs() }
        fun scanCenter(name: String): androidx.compose.ui.geometry.Offset? {
            val frame = captureEditorScreen(rule, view)
            var xSum = 0L; var ySum = 0L; var count = 0
            val rows = sortedSetOf<Int>()
            val labelRows = sortedSetOf<Int>()
            for (y in 150 until frame.height step 2) for (x in 0 until frame.width step 2) {
                val color = frame.getPixel(x, y)
                val cyan = minOf(android.graphics.Color.green(color), android.graphics.Color.blue(color))
                if (cyan > 40 && android.graphics.Color.red(color) < cyan * .35f) labelRows += y
                val pink = minOf(android.graphics.Color.red(color), android.graphics.Color.blue(color))
                if (pink > 40 && android.graphics.Color.green(color) < pink * .35f) {
                    xSum += x; ySum += y; count++
                    rows += y
                }
            }
            File(folder, "$name.png").outputStream().use { frame.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            frame.recycle()
            val groups = rows.zipWithNext().count { (a, b) -> b - a > 4 } + if (rows.isEmpty()) 0 else 1
            if (labelRows.isNotEmpty() || rows.isNotEmpty()) {
                assertEquals("Labels and icons must appear on the same frame: $name", 3, groups)
                assertEquals(2, labelRows.zipWithNext().count { (a,b) -> b - a > 4 })
                assertEquals("Icons must remain beside labels throughout the motion",
                    labelRows.average().toFloat(), rows.average().toFloat(), 3f)
            }
            if (count <= 10 || groups != 3) return null
            return androidx.compose.ui.geometry.Offset(xSum.toFloat() / count, ySum.toFloat() / count)
        }
        fun center(name: String) = requireNotNull(scanCenter(name)) { "All three menu icons must remain visible: $name" }
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithContentDescription("Fixture kebab").performClick()
            rule.mainClock.advanceTimeByFrame()
            rule.onNode(isPopup()).assertExists()
            val flight = mutableListOf<androidx.compose.ui.geometry.Offset>()
            var firstVisibleAt: Int? = null
            repeat(12) { index ->
                rule.mainClock.advanceTimeBy(32)
                val elapsed = (index + 1) * 32
                val sample = scanCenter("flight-$elapsed")
                if (sample != null) {
                    if (firstVisibleAt == null) firstVisibleAt = elapsed
                    flight += sample
                } else if (firstVisibleAt != null) fail("Icons disappeared during their approach at $elapsed ms")
            }
            assertTrue("Icons must become visible promptly, not wait until landing: $firstVisibleAt", firstVisibleAt != null && firstVisibleAt!! <= 160)
            assertTrue("The menu must remain visible throughout its spring", flight.size >= 4)
            val moving = flight.first()
            rule.mainClock.advanceTimeBy(80)
            var previous = center("settling-start")
            repeat(12) { index ->
                rule.mainClock.advanceTimeBy(32)
                val next = center("settling-$index")
                assertTrue("Icons must not jump between drawing layers as the spring settles: $previous / $next",
                    (next - previous).getDistance() < 6f)
                previous = next
            }
            rule.mainClock.advanceTimeBy(400)
            val resting = center("open")
            flight.zipWithNext().forEach { (a, b) ->
                val before = (a - resting).getDistance()
                val after = (b - resting).getDistance()
                assertTrue("Icons must approach their final slots without reversing or snapping back: $a / $b / $resting", after <= before + 1.5f)
                if (before > 6f) assertTrue("Icons must keep moving until they reach their slots", before - after > .5f)
            }
            assertTrue("The panel should scale into position: $moving / $resting", (moving - resting).getDistance() > 3f)
            rule.onNodeWithText("Settings").assertIsDisplayed()
            Espresso.pressBack()
            rule.mainClock.advanceTimeBy(64)
            rule.onNode(isPopup()).assertExists()
            rule.mainClock.advanceTimeBy(800)
            rule.onNode(isPopup()).assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
    }
}
