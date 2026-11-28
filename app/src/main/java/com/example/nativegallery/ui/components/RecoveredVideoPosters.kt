package com.example.nativegallery.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri

internal enum class VideoPosterBackend { Native, Media3, Platform }

internal data class RecoveredVideoPoster(val bitmap: Bitmap, val backend: VideoPosterBackend)

/** Costly recovered posters survive ordinary photo-detail cache eviction and process restarts. */
internal object RecoveredVideoPosters {
    private val savedSizes = mutableMapOf<String, Int>()
    private fun key(uri: Uri, backend: VideoPosterBackend) = "recovered-video-v1:${backend.name}:$uri"

    fun load(context: Context, identity: Uri): RecoveredVideoPoster? {
        var result: RecoveredVideoPoster? = null
        for (backend in VideoPosterBackend.entries) {
            val bitmap = ThumbnailDiskCache.get(context, key(identity, backend)) ?: continue
            synchronized(savedSizes) {
                val cacheKey = key(identity, backend)
                savedSizes[cacheKey] = maxOf(savedSizes[cacheKey] ?: 0, maxOf(bitmap.width, bitmap.height))
            }
            if (result == null || maxOf(bitmap.width, bitmap.height) > maxOf(result.bitmap.width, result.bitmap.height)) {
                result?.bitmap?.recycle()
                result = RecoveredVideoPoster(bitmap, backend)
            } else bitmap.recycle()
        }
        return result
    }

    fun save(context: Context, identity: Uri, backend: VideoPosterBackend, bitmap: Bitmap) {
        val cacheKey = key(identity, backend)
        val size = maxOf(bitmap.width, bitmap.height)
        synchronized(savedSizes) {
            if (size <= (savedSizes[cacheKey] ?: 0) && ThumbnailDiskCache.contains(context, cacheKey)) return
            savedSizes[cacheKey] = size
            ThumbnailDiskCache.replace(context, cacheKey, bitmap)
        }
    }

    internal fun remove(context: Context, identity: Uri) {
        synchronized(savedSizes) {
            VideoPosterBackend.entries.forEach {
                val cacheKey = key(identity, it)
                savedSizes.remove(cacheKey)
                ThumbnailDiskCache.remove(context, cacheKey)
            }
        }
    }
}
