package com.example.nativegallery.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import com.example.nativegallery.R
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLongArray

class PhotoLaneIntroSurfaceDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun lightIntroPlaysTheShorterSequence() = checkIntro(dark = false)
    @Test fun darkIntroPlaysTheShorterSequence() = checkIntro(dark = true)

    private fun checkIntro(dark: Boolean) {
        TestScreenAwake.enable()
        val finished = CountDownLatch(1)
        lateinit var view: PhotoLaneIntroSurfaceView
        rule.setContent {
            AndroidView(
                factory = { context ->
                    PhotoLaneIntroSurfaceView(context, false, {}, { finished.countDown() }, dark)
                        .also { it.galleryReady = true; view = it }
                },
                modifier = Modifier.fillMaxSize(),
                onReset = null,
                onRelease = { it.stopRendering() }
            )
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        rule.runOnIdle {
            val samples = view.rootView.getTag(R.id.photo_lane_intro_timing) as AtomicLongArray
            val frames = samples.get(0).toInt()
            assertTrue("Expected an animated reveal, got $frames frames", frames in 30..512)
            val intervals = (2..frames).map { samples.get(it) / 1_000_000.0 }
            val duration = intervals.sum()
            android.util.Log.i("IntroTiming", "dark=$dark frames=$frames durationMs=$duration maxGapMs=${intervals.max()}")
            // Post intervals exclude the cost of drawing the very first frame.
            assertEquals(PhotoLaneIntroMotion.TotalMillis.toDouble(), duration, 120.0)
            assertEquals(1L, samples.get(1))
        }
    }

    @Test fun lettersContinuePostingFramesWhileGalleryMainThreadIsBusy() {
        TestScreenAwake.enable()
        lateinit var view:PhotoLaneIntroSurfaceView
        rule.setContent {
            AndroidView(factory={context -> PhotoLaneIntroSurfaceView(context,false,{},{}) .also {view=it}},
                modifier=Modifier.fillMaxSize(),onReset=null,onRelease={it.stopRendering()})
        }
        lateinit var timings:AtomicLongArray
        rule.runOnIdle { timings=view.rootView.getTag(R.id.photo_lane_intro_timing) as AtomicLongArray }
        rule.waitUntil(5_000) {timings.get(0)>=3}
        var before=0L;var after=0L
        rule.runOnUiThread {
            before=timings.get(0)
            // Reproduce the startup work that used to stop the Compose-driven lettering.
            SystemClock.sleep(300)
            after=timings.get(0)
        }
        assertTrue("The intro must keep presenting while the main thread is blocked: ${after-before} frames",after-before>=8)
        val gaps=(before until after).map { timings.get(2+((it-1)%512).toInt())/1_000_000.0 }
        assertTrue("No 100 ms freeze during main-thread work: $gaps",gaps.max()<100)
    }

    @Test fun disabledMotionStillWaitsForGalleryThenReleasesTheSurface() {
        val first=CountDownLatch(1);val finished=CountDownLatch(1)
        lateinit var view:PhotoLaneIntroSurfaceView
        rule.setContent {
            AndroidView(factory={context -> PhotoLaneIntroSurfaceView(context,true,{first.countDown()},{finished.countDown()}).also {view=it}},
                modifier=Modifier.fillMaxSize(),onReset=null,onRelease={it.stopRendering()})
        }
        assertTrue(first.await(3,TimeUnit.SECONDS))
        assertEquals(1L,finished.count)
        rule.runOnUiThread {view.galleryReady=true}
        assertTrue(finished.await(3,TimeUnit.SECONDS))
        rule.runOnIdle {
            val timings=view.rootView.getTag(R.id.photo_lane_intro_timing) as AtomicLongArray
            assertEquals(1L,timings.get(1))
        }
    }
}
