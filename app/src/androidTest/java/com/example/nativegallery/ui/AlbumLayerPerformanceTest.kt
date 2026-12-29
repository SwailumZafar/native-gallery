package com.example.nativegallery.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AlbumLayerPerformanceTest {
    @get:Rule val composeRule = createComposeRule()
    @Before fun keepAwake() = TestScreenAwake.enable()

    @Test fun onlyThePickedCardChangesItsRecordingWhenTheHeroTakesOver() {
        val active = mutableStateOf<String?>(null)
        val sources = AlbumTransitionSources<GraphicsLayer>()
        var siblingDraws = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalAlbumTransitionSources provides sources) {
                Row(Modifier.testTag("cards").drawBehind { drawRect(Color.Black) }) {
                    Box(Modifier.size(60.dp).graphicsLayer { }
                        .albumTransitionSource("moving", active).drawBehind { drawRect(Color.Red) })
                    Box(Modifier.size(60.dp).graphicsLayer { }
                        .albumTransitionSource("still", active).drawBehind {
                            siblingDraws++
                            drawRect(Color.Blue)
                        })
                }
            }
        }
        fun checkCards(expected: Color) {
            val pixels = composeRule.onNodeWithTag("cards").captureToImage().toPixelMap()
            assertEquals(expected, pixels[pixels.width / 4, pixels.height / 2])
            assertEquals(Color.Blue, pixels[pixels.width * 3 / 4, pixels.height / 2])
        }
        checkCards(Color.Red)
        val initial = siblingDraws
        composeRule.runOnIdle { active.value = "moving" }
        checkCards(Color.Black)
        composeRule.runOnIdle { active.value = null }
        checkCards(Color.Red)
        assertEquals("Untouched cards must keep their recorded layers", initial, siblingDraws)
    }

    @Test fun movingAndClippingTheAlbumDoesNotRedrawOrRemeasureItsGrid() =
        checkRetainedGrid(wide = false)

    @Test fun heroCenterMaskDoesNotRedrawOrRemeasureItsGridInEitherDirection() =
        checkRetainedGrid(wide = true)

    @Test fun classicPageMaskDoesNotRedrawOrRemeasureItsGrid() =
        checkRetainedGrid(wide = false, classic = true)

    @Test fun classicHeroMaskRetainsTheGridInBothDirections() =
        checkRetainedGrid(wide = true, classic = true)

    private fun checkRetainedGrid(wide: Boolean, classic: Boolean = false) {
        val progress = mutableFloatStateOf(0.3f)
        var compositions = 0
        var measurements = 0
        var gridDraws = 0
        composeRule.setContent {
            SideEffect { compositions++ }
            val density = LocalDensity.current
            val width = with(density) { 160.dp.toPx() }
            val height = with(density) { 320.dp.toPx() }
            val source = Rect(width * 0.1f, height * 0.3f, width * if (wide) 0.95f else 0.5f, height * 0.5f)
            Box(Modifier.size(160.dp, 320.dp).testTag("page").then(if (classic) Modifier.classicAlbumPageLayer(
                source = source, width = width, height = height, sourceRadius = 18f,
                progress = { progress.floatValue }
            ) else Modifier.albumPageLayer(
                source = source,
                width = width, height = height, sourceRadius = 18f,
                progress = { progress.floatValue },
                smoothPacing = true
            )).layout { measurable, constraints ->
                measurements++
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }.drawBehind {
                gridDraws++
                drawRect(Color.Blue)
            })
        }
        composeRule.onNodeWithTag("page").captureToImage()
        val initialCompositions = compositions
        val initialMeasurements = measurements
        val initialDraws = gridDraws
        for (value in listOf(0.5f, 0.8f, 1f, 0.7f, 0.2f, 0f)) {
            composeRule.runOnIdle { progress.floatValue = value }
            composeRule.onNodeWithTag("page").captureToImage()
        }
        assertEquals(initialCompositions, compositions)
        assertEquals(initialMeasurements, measurements)
        assertEquals("The retained grid must not redraw for a changing clip", initialDraws, gridDraws)
    }
}
