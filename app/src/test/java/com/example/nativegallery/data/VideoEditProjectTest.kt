package com.example.nativegallery.data

import com.example.nativegallery.ui.VideoEditorState
import org.junit.Assert.*
import org.junit.Test

class VideoEditProjectTest {
    private val clip=VideoEditClip("fixture","Clip",6000,480,320)
    @Test fun trimAndSpeedUseSourceTimeAndOutputTimeConsistently() {
        val project=VideoEditProject(listOf(clip.trimmed(1000,5000)),speed=2f)
        assertEquals(2000L,project.durationMs)
        assertEquals(0 to 3000L,project.clipAt(1000))
        assertEquals(0 to 4999L,project.clipAt(9000))
    }
    @Test fun splitRemoveAndJoinPreserveTheIntendedParts() {
        val split=VideoEditProject(listOf(clip)).split(0,2000).split(1,4000)
        assertEquals(listOf(2000L,2000L,2000L),split.clips.map{it.lengthMs})
        val removed=split.remove(1)
        assertEquals(4000L,removed.durationMs)
        assertEquals(1 to 4500L,removed.clipAt(2500))
        assertEquals(2000L,removed.clipOffsetMs(1))
        assertEquals(4000L,removed.move(1,-1).clips.first().startMs)
        assertEquals(1,VideoEditProject(listOf(clip)).remove(0).clips.size)
    }
    @Test fun invalidSplitsDoNotCreateEmptyClips() {
        val project=VideoEditProject(listOf(clip))
        assertEquals(project,project.split(0,50))
        assertEquals(project,project.split(0,5999))
        assertEquals(100L,clip.trimmed(-100,-10).lengthMs)
    }
    @Test fun cropGeometryAccountsForRotation() {
        val project=VideoEditProject(listOf(clip),rotation=90,crop=NormalizedCropRect(0f,.25f,1f,.75f))
        assertEquals(4f/3,project.outputAspect(),.001f)
    }
    @Test fun trackingInterpolatesAndClampsAtBothEnds() {
        val a=NormalizedCropRect(.1f,.1f,.3f,.3f);val b=NormalizedCropRect(.5f,.5f,.7f,.7f)
        val region=VideoPrivacyRegion(tracking=listOf(VideoTrackPoint(100,a),VideoTrackPoint(1100,b)))
        assertEquals(a,region.rectAt(0));assertEquals(b,region.rectAt(2000))
        assertEquals(.3f,region.rectAt(600).left,.0001f)
    }
    @Test fun sliderGesturesAreOneUndoStepAndRedoBranchesCorrectly() {
        val initial=VideoEditProject(listOf(clip));val state=VideoEditorState(initial)
        repeat(20){state.update(state.project.copy(brightness=it/20f))};state.finish()
        state.undo();assertEquals(initial,state.project)
        state.redo();assertEquals(.95f,state.project.brightness,.0001f)
        state.undo();state.commit(initial.copy(muted=true))
        assertFalse(state.canRedo);assertTrue(state.project.muted)
    }
    @Test fun reframingKeepsPrivacyAttachedToItsSourceArea() {
        val project=VideoEditProject(listOf(clip),privacy=listOf(VideoPrivacyRegion(NormalizedCropRect(.1f,.2f,.3f,.4f))))
        val rotated=project.reframe(nextRotation=90)
        assertEquals(.6f,rotated.privacy.single().rect.left,.001f)
        assertEquals(.1f,rotated.privacy.single().rect.top,.001f)
        val restored=rotated.reframe(nextRotation=0).privacy.single().rect
        assertEquals(.1f,restored.left,.001f);assertEquals(.2f,restored.top,.001f)
        assertEquals(.3f,restored.right,.001f);assertEquals(.4f,restored.bottom,.001f)
        val flipped=project.reframe(nextFlipH=true)
        assertEquals(.7f,flipped.privacy.single().rect.left,.001f)
    }
}
