package com.example.nativegallery.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.nativegallery.data.UnifiedScanProgress
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryCardMotionDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun libraryDetailsMovesTheFollowingRowsContinuouslyAndCanReverse() {
        TestScreenAwake.enable()
        rule.setContent {
            GalleryTheme(darkTheme = true) {
                Column {
                    UnifiedMenuIndexCard(
                        progress = UnifiedScanProgress(indexedCount = 100, totalCount = 100),
                        backgroundEnabled = true,
                        peopleEnabled = false,
                        onStartScan = {}, onPauseScan = {}, onTogglePeople = {}
                    )
                    Text("Following row", modifier = Modifier.testTag("following-library-row"))
                }
            }
        }
        fun nextRowY() = rule.onNodeWithTag("following-library-row").fetchSemanticsNode().boundsInRoot.top
        val collapsed = nextRowY()
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithText("Details").performClick()
            rule.mainClock.advanceTimeBy(80)
            val opening = nextRowY()
            rule.mainClock.advanceTimeBy(400)
            val expanded = nextRowY()
            assertTrue("Expansion includes an intermediate layout", opening > collapsed + 2f && opening < expanded - 2f)
            rule.onNodeWithText("Hide").performClick()
            rule.mainClock.advanceTimeBy(80)
            val closing = nextRowY()
            assertTrue("Collapse includes an intermediate layout", closing > collapsed + 2f && closing < expanded - 2f)
            rule.onNodeWithText("Details").performClick()
            // Interrupted transitions preserve their velocity and may settle with a spring.
            rule.mainClock.advanceTimeBy(1000)
            val reopened = nextRowY()
            assertTrue("Reversing a collapse settles open: closed=$collapsed, open=$expanded, reopened=$reopened", kotlin.math.abs(reopened - expanded) < 2f)
            rule.onNodeWithText("Hide").performClick()
            rule.mainClock.advanceTimeBy(400)
            val reclosed = nextRowY()
            assertTrue("Closing restores the original layout: closed=$collapsed, actual=$reclosed", kotlin.math.abs(reclosed - collapsed) < 2f)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }
}
