package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Wait for real window draws; the Compose test clock does not commit compositor buffers. */
internal fun captureEditorScreen(rule:ComposeContentTestRule,view:View):Bitmap {
    rule.waitForIdle()
    val instrumentation=InstrumentationRegistry.getInstrumentation()
    if(Build.VERSION.SDK_INT>=29 && view.isHardwareAccelerated) {
        // The first commit submits the updated buffer. A second ensures it has
        // passed a display frame before UiAutomation reads the screen.
        repeat(2) {
            val committed=CountDownLatch(1)
            rule.runOnUiThread {
                val root=view.rootView
                root.viewTreeObserver.registerFrameCommitCallback {committed.countDown()}
                root.postInvalidateOnAnimation()
            }
            check(committed.await(3,TimeUnit.SECONDS)) {"Editor window did not commit a frame"}
        }
    } else {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(40)
    }
    val screenshot=requireNotNull(instrumentation.uiAutomation.takeScreenshot())
    return try {requireNotNull(screenshot.copy(Bitmap.Config.ARGB_8888,false))}finally{screenshot.recycle()}
}
