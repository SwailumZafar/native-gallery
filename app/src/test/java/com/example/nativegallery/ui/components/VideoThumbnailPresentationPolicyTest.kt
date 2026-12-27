package com.example.nativegallery.ui.components

import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoThumbnailPresentationPolicyTest {
    @Test fun aviStartsAfterTheIntroWithoutSeekingOtherFormats() {
        assertEquals(2_000L, firstPosterPositionMs("video/avi"))
        assertEquals(2_000L, firstPosterPositionMs("video/X-MsVideo"))
        assertEquals(0L, firstPosterPositionMs("video/x-matroska"))
        assertEquals(0L, firstPosterPositionMs("video/x-flv"))
        assertEquals(0L, firstPosterPositionMs(null))
    }

    @Test fun missingMetadataChoosesCompatibilityDecoderRegardlessOfExtension() {
        for (mime in listOf("video/mp4", "video/x-matroska", "video/x-flv", "video/avi")) {
            val unknown = MediaItem("v", "a", MediaType.Video, "clip", "", isVideo = true, mimeType = mime)
            assertTrue(preferMedia3Poster(unknown))
            assertTrue(preferMedia3Poster(unknown.copy(width = 0, height = 1080, durationMillis = 0)))
            assertFalse(preferMedia3Poster(unknown.copy(durationMillis = 10_000)))
            assertFalse(preferMedia3Poster(unknown.copy(width = 1920, height = 1080)))
            assertFalse(preferMedia3Poster(unknown.copy(isVideo = false)))
        }
    }

    @Test fun durationLabelsMatchDuringOpeningAndAfterTheGridBecomesInteractive() {
        val video = MediaItem("video", "camera", MediaType.Video, "Video.mp4", "", durationLabel = "00:45")
        assertEquals("00:45", videoDurationLabel(video, null))
        assertEquals("00:45", videoDurationLabel(video, 0L))
        assertEquals("02:03", videoDurationLabel(video, 123_000L))
        assertEquals("1:01:01", videoDurationLabel(video, 3_661_000L))
        assertEquals("00:00", videoDurationLabel(video, 999L))
        assertEquals("59:59", videoDurationLabel(video, 3_599_999L))
        assertEquals("10:00:00", videoDurationLabel(video, 36_000_000L))
    }

    @Test
    fun genericVideoIconNeverFlashesDuringLoadingOrTransitionPreview() {
        assertFalse(shouldShowVideoThumbnailFallback(isVideo = true, loadComplete = false, cachedOnly = false))
        assertFalse(shouldShowVideoThumbnailFallback(isVideo = true, loadComplete = true, cachedOnly = true))
        assertTrue(shouldShowVideoThumbnailFallback(isVideo = true, loadComplete = true, cachedOnly = false))
        assertFalse(shouldShowVideoThumbnailFallback(isVideo = false, loadComplete = true, cachedOnly = false))
    }

    @Test
    fun previewAndGridShareTheSameRevisionButChangedMediaInvalidatesIt() {
        val video = MediaItem(
            id = "video", albumId = "camera", type = MediaType.Video,
            title = "Video.mp4", dateLabel = "Today", fileSizeBytes = 4096L,
            dateModifiedMillis = 100L
        )
        assertEquals(mediaThumbnailCacheRevision(video), mediaThumbnailCacheRevision(video.copy()))
        assertFalse(mediaThumbnailCacheRevision(video) == mediaThumbnailCacheRevision(video.copy(dateModifiedMillis = 101L)))
        assertFalse(mediaThumbnailCacheRevision(video) == mediaThumbnailCacheRevision(video.copy(fileSizeBytes = 4097L)))
    }
}
