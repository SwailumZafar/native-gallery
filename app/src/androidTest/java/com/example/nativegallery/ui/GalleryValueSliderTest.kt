package com.example.nativegallery.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.nativegallery.ui.components.GalleryValueSlider
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GalleryValueSliderTest {
    @get:Rule val rule=createComposeRule()
    @Test fun refinedSliderSupportsAccessibilityDraggingAndSoftHapticTicks() {
        TestScreenAwake.enable()
        var value by mutableFloatStateOf(.2f)
        var completed=0
        val ticks=mutableListOf<HapticFeedbackType>()
        val feedback=object:HapticFeedback {override fun performHapticFeedback(hapticFeedbackType:HapticFeedbackType) {ticks.add(hapticFeedbackType)}}
        rule.setContent {GalleryTheme(darkTheme=true) {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                GalleryValueSlider(value,{value=it},Modifier.width(300.dp).testTag("refined-slider"),onValueChangeFinished={completed++})
            }
        }}
        rule.onNodeWithTag("refined-slider").performSemanticsAction(SemanticsActions.SetProgress) {it(.6f)}
        rule.runOnIdle {assertEquals(.6f,value,.001f);assertTrue(ticks.isNotEmpty())}
        SystemClock.sleep(60)
        rule.onNodeWithTag("refined-slider").performTouchInput {swipe(Offset(width*.6f,height/2f),Offset(width*.9f,height/2f),450)}
        rule.runOnIdle {assertTrue(value>.8f);assertTrue(completed>=2);assertTrue(ticks.size>=2);assertTrue(ticks.all {it==HapticFeedbackType.TextHandleMove})}
    }
}
