package com.example.nativegallery.ui

import android.graphics.Bitmap
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.ThumbnailLoadCoordinator
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Only warm encrypted previews, never full media or unrelated gallery providers. */
internal suspend fun warmLockedPreviews(
    grid: List<MediaItem>,
    decrypt: (MediaItem) -> Bitmap?
) = coroutineScope {
    for (item in grid.take(24)) {
        val preview = item.previewUri ?: continue
        if (preview != item.contentUri || preview.authority?.endsWith(".vault") != true) continue
        val cacheUri = mediaThumbnailCacheUri(item) ?: continue
        val key = ThumbnailMemoryCache.key(cacheUri, 384)
        launch {
            ThumbnailLoadCoordinator.load(key) { decrypt(item) }
        }
    }
}
