package com.example.nativegallery.ui

import com.example.nativegallery.model.*
import org.junit.Assert.*
import org.junit.Test

class PhotoReviewStateTest {
    @Test fun albumPickerRequiresAVisibleVideoPhotoOrBurstFrame() {
        val video = photo("video").copy(type = MediaType.Video, isVideo = true)
        val burst = photo("parent").copy(burstItems = listOf(photo("a"), photo("b")))
        assertTrue(hasReviewableMedia(listOf(video), setOf("video")))
        assertFalse(hasReviewableMedia(listOf(burst), setOf("parent")))
        assertTrue(hasReviewableMedia(listOf(video, burst), setOf("b")))
        assertTrue(hasReviewableMedia(listOf(photo("a")), setOf("a")))
        assertFalse(hasReviewableMedia(listOf(photo("a")), emptySet()))
    }

    @Test fun switchingAlbumsPreservesOnlyTheirOwnDecisionsAndPrunesMissingPhotos() {
        val state = PhotoReviewState()
        state.selectAlbum("one")
        state.begin(listOf(photo("a"), photo("b"), photo("c")))
        state.decide(false)
        state.decide(true)
        state.selectAlbum("two")
        assertTrue(state.queue.isEmpty())
        assertTrue(state.trashIds.isEmpty())
        state.begin(listOf(photo("d"), photo("e")))
        state.decide(false)
        state.prune(setOf("a", "c", "d", "e"))
        state.selectAlbum("one")
        assertEquals("c", state.current?.id)
        assertEquals(setOf("a"), state.trashIds)
        assertEquals(1 to 2, state.progressIn("two"))
        state.selectAlbum("two")
        assertEquals(setOf("d"), state.trashIds)
        assertEquals("e", state.current?.id)
    }

    @Test fun shortFastFlicksHaveTheSameThresholdInBothDirections() {
        assertEquals(true,reviewSwipeDecision(80f,1000f,1800f,24f))
        assertEquals(false,reviewSwipeDecision(-80f,1000f,-1800f,24f))
        assertNull(reviewSwipeDecision(80f,1000f,0f,24f))
        assertNull(reviewSwipeDecision(-80f,1000f,0f,24f))
    }
    @Test fun pausingAndResumingKeepsTheCurrentPhotoAndPendingChoices() {
        val state=PhotoReviewState()
        state.begin(listOf(photo("a"),photo("b"),photo("c")))
        state.decide(false)
        state.pauseReview()
        assertFalse(state.reviewing)
        assertEquals(setOf("a"),state.trashIds)
        state.resumeReview()
        assertTrue(state.reviewing)
        assertEquals("b",state.current?.id)
        assertEquals(setOf("a"),state.trashIds)
    }
    private fun photo(id: String) = MediaItem(id, "album", MediaType.Photo, id, "Today")
    @Test fun undoRestoresTheExactPhotoAndRemovesItsPendingTrashChoice() {
        val state = PhotoReviewState()
        state.begin(listOf(photo("a"),photo("b"),photo("c")))
        state.decide(true); state.decide(false)
        assertEquals(setOf("b"),state.trashIds)
        state.undo()
        assertEquals("b",state.current?.id)
        assertTrue(state.trashIds.isEmpty())
        state.decide(true)
        assertEquals(2,state.kept)
    }
    @Test fun anExternalRemovalDuringFlightCannotClassifyTheFollowingPhoto() {
        val state = PhotoReviewState()
        state.begin(listOf(photo("a"),photo("b")))
        state.prune(setOf("b"))
        state.decide(false,expectedId="a")
        assertEquals("b",state.current?.id)
        assertTrue(state.choices.isEmpty())
    }
    @Test fun reviewCanRestoreIndividualChoicesWithoutLosingProgress() {
        val state = PhotoReviewState()
        state.begin(listOf(photo("a"),photo("b")))
        state.decide(false); state.decide(false); state.restore("a")
        assertNull(state.current)
        assertEquals(setOf("b"),state.trashIds)
        state.prune(setOf("a"))
        assertEquals(1,state.queue.size)
        assertEquals(1,state.kept)
    }
    @Test fun burstFramesAreReviewedSeparatelyAndVideosAreIncluded() {
        val burst=photo("a").copy(isBurst=true,burstItems=listOf(photo("a"),photo("b")))
        val items=reviewableMedia(listOf(burst,photo("a"),photo("video").copy(type=MediaType.Video,isVideo=true)))
        assertEquals(listOf("a","b","video"),items.map { it.id })
        assertEquals("3 items", reviewCountLabel(items))
        assertEquals("1 video", reviewCountLabel(items.takeLast(1)))
        assertTrue(items.all { !it.isBurst && it.burstItems.isEmpty() })
    }
}
