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
                return pixels[pixels.width / 2, pixels.height - 12].red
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
            rule.mainClock.advanceTimeBy(240)
            rule.onNode(isPopup()).assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
    }
}
