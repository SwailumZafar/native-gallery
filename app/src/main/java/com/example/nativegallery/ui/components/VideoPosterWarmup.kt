package com.example.nativegallery.ui.components

import android.content.Context
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Missing metadata is a stronger signal than the extension. A healthy MKV, for
// example, can have a perfectly usable, inexpensive Android-generated thumbnail.
internal fun preferMedia3Poster(item: MediaItem): Boolean =
    mediaThumbnailIsVideo(item) && (item.durationMillis ?: 0L) <= 0L &&
        ((item.width ?: 0) <= 0 || (item.height ?: 0) <= 0)

internal fun recoveryCandidates(visible: List<MediaItem>): List<MediaItem> =
    visible.asSequence()
        .filter { preferMedia3Poster(it) && it.contentUri?.authority == "media" }
        .filter { it.fileSizeBytes != 0L }
        .distinctBy { it.contentUri }
        .take(96)
        .toList()

/** The caller cancels this pass on a scroll, navigation, library change or pause.
 * Only visible MediaStore rows are eligible. Never read a vault or private provider.
 * Use the same revision, size and decoder as a visible tile, one video at a time. */
internal suspend fun prepareRecoveryPosters(
    context: Context,
    candidates: List<MediaItem>,
    finished: MutableSet<String>
) {
    for (item in candidates) {
        currentCoroutineContext().ensureActive()
        val uri = mediaThumbnailCacheUri(item) ?: continue
        val key = ThumbnailMemoryCache.key(uri, 384)
        if (key in finished) continue
        val cached = ThumbnailMemoryCache.get(key) != null ||
            withContext(Dispatchers.IO) { ThumbnailDiskCache.contains(context, key) }
        if (!cached) {
            GalleryImageWorkScheduler.awaitIdle()
            prefetchMediaThumbnails(context, listOf(item), thumbnailSizes = listOf(384))
        }
        loadVideoDurationMillis(context, item)
        // Keep a broken row from retrying every time a scroll ends. A new revision
        // or a visible tile can still request it immediately.
        finished.add(key)
        if (!cached) delay(100)
    }
}
