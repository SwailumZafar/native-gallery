package com.example.nativegallery.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshArtworkMotionTest {
    @Test fun confettiKeepsFallingAcrossClockWrapAndPausesForCompletion() {
        val motion = RefreshArtworkMotion()
        motion.update(RefreshPhase.Refreshing, 1f, .97f)
        motion.update(RefreshPhase.Refreshing, 1f, .03f)
        assertEquals(1.03f, motion.elapsedCycles, .001f)
        motion.update(RefreshPhase.Success, 0f, 0f)
        assertEquals(1.03f, motion.elapsedCycles, .001f)
        motion.update(RefreshPhase.Idle, .1f, 0f)
        assertEquals(0f, motion.elapsedCycles, .001f)
    }

    @Test fun releaseStartsFromTheLastPullAngleAndCompletionHoldsTheVisiblePose() {
        val motion=RefreshArtworkMotion()
        motion.update(RefreshPhase.Idle,1.2f,0f)
        val pulled=motion.rotation
        motion.update(RefreshPhase.Refreshing,1f,0f)
        assertEquals(pulled,motion.rotation,.001f)
        motion.update(RefreshPhase.Refreshing,1f,.25f)
        val spinning=motion.rotation
        val cycle=motion.cycle
        motion.update(RefreshPhase.Success,0f,0f)
        assertEquals(spinning,motion.rotation,.001f)
        assertEquals(cycle,motion.cycle,.001f)
    }
    @Test fun aNewPullCarriesItsOwnWavePoseIntoTheReleaseClock() {
        val motion=RefreshArtworkMotion()
        motion.update(RefreshPhase.Idle,1f,0f)
        motion.update(RefreshPhase.Refreshing,1f,.7f)
        motion.update(RefreshPhase.Success,0f,0f)
        motion.update(RefreshPhase.Idle,.4f,0f)
        motion.update(RefreshPhase.Refreshing,1f,0f)
        assertEquals(92f,motion.rotation,.001f)
        assertEquals(.072f,motion.cycle,.001f)
    }
    @Test fun loopingAcrossTheClockBoundaryKeepsTheCircularDirection() {
        val motion=RefreshArtworkMotion()
        motion.update(RefreshPhase.Idle,1f,0f)
        motion.update(RefreshPhase.Refreshing,1f,0f)
        motion.update(RefreshPhase.Refreshing,1f,.98f)
        val previous=motion.rotation
        motion.update(RefreshPhase.Refreshing,1f,.01f)
        assertEquals(10.8f,(motion.rotation-previous+360f)%360f,.001f)
    }
}
