package com.example.nativegallery.ui

import org.junit.Assert.*
import org.junit.Test

class PhotoLaneIntroMotionTest {
    @Test fun bothIntroPhasesUseTheSameShorterClockForBothThemes() {
        assertEquals(680L, PhotoLaneIntroMotion.AssemblyMillis)
        assertEquals(565L, PhotoLaneIntroMotion.ApertureMillis)
        assertEquals(1245L, PhotoLaneIntroMotion.TotalMillis)
    }

    @Test fun aLongStallCannotSkipTheLetteringButNormalFramesUseRealTime() {
        for (step in listOf(0L, 8_333_333L, 16_666_667L, 33_333_334L)) {
            assertEquals(step, PhotoLaneIntroMotion.frameStepNanos(step))
        }
        assertEquals(34_000_000L, PhotoLaneIntroMotion.frameStepNanos(90_000_000L))
    }

    @Test fun letteringAndGlintCompleteBeforeTheApertureOpens() {
        assertEquals(0L, PhotoLaneIntroMotion.assemblyTime(-1))
        assertEquals(410L, PhotoLaneIntroMotion.assemblyTime(340))
        assertTrue(PhotoLaneIntroMotion.assemblyTime(600) >= 680L)
        assertTrue(PhotoLaneIntroMotion.assemblyTime(660) >= 790L)
        assertEquals(820L, PhotoLaneIntroMotion.assemblyTime(680))
        assertEquals(820L, PhotoLaneIntroMotion.assemblyTime(1500))
    }

    @Test fun easingCurvesStayBoundedAndMonotonic() {
        var prevOut = 0f
        var prevAperture = 0f
        for (step in 0..20) {
            val t = step / 20f
            val out = PhotoLaneIntroMotion.easeOutCubic(t)
            val ap = PhotoLaneIntroMotion.easeAperture(t)
            assertTrue(out in 0f..1f)
            assertTrue(ap in 0f..1f)
            assertTrue(out >= prevOut)
            assertTrue(ap >= prevAperture)
            prevOut = out
            prevAperture = ap
        }
        assertEquals(0f, PhotoLaneIntroMotion.easeAperture(0f), 0f)
        assertEquals(1f, PhotoLaneIntroMotion.easeAperture(1f), 0f)
        assertTrue(PhotoLaneIntroMotion.easeAperture(0.3f) in 0.20f..0.55f)
    }

    @Test fun spanProgressClampsCleanlyAcrossTimeline() {
        assertEquals(0f, PhotoLaneIntroMotion.spanProgress(100L, 220L, 460L), 0f)
        assertEquals(0.5f, PhotoLaneIntroMotion.spanProgress(450L, 220L, 460L), 0.001f)
        assertEquals(1f, PhotoLaneIntroMotion.spanProgress(PhotoLaneIntroMotion.AssemblyMillis, 220L, 460L), 0f)
    }
}
