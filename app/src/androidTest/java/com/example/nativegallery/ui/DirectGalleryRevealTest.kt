package com.example.nativegallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DirectGalleryRevealTest {
    @get:Rule val rule = createComposeRule()

    @Test fun darkGalleryAppearsGradually() = checkFade(Color.Black, Color.White)
    @Test fun lightGalleryAppearsGradually() = checkFade(Color.White, Color.Black)

    private fun checkFade(background: Color, content: Color) {
        TestScreenAwake.enable()
        val color = mutableStateOf(background)
        var taps = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Box(Modifier.size(96.dp).testTag("sample")) {
                Box(Modifier.fillMaxSize().background(content).clickable { taps++ })
                DirectGalleryReveal(color.value)
            }
        }
        val sample = rule.onNodeWithTag("sample")
        fun tint(): Float {
            val pixel = sample.captureToImage().toPixelMap()[8, 8]
            return kotlin.math.abs(pixel.red - content.red)
        }
        val start = tint()
        rule.mainClock.advanceTimeBy(96)
        val middle = tint()
        assertTrue("Start $start, middle $middle", start in 0.62f..0.8f && middle > .02f && middle < start)
        sample.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(400)
        rule.runOnIdle { assertEquals(1, taps) }
        assertEquals(0f, tint(), .02f)
        rule.runOnIdle { color.value = Color.Red }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0f, tint(), .02f)
    }
}
