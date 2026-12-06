package com.example.nativegallery.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.Executors

object ThumbnailDiskCache {
    private const val DirectoryName = "gallery_thumbnails_v1"
    private const val RecoveredVideoDirectoryName = "gallery_recovered_video_posters_v1"
    private const val MaxBytes = 192L * 1024L * 1024L
    private const val RecoveredVideoMaxBytes = 32L * 1024L * 1024L
    private const val AccessTimeUpdateIntervalMillis = 6L * 60L * 60L * 1000L
    private const val MaxPendingWrites = 128
    private val writesSinceTrim = AtomicInteger(0)
    private val recoveredVideoWritesSinceTrim = AtomicInteger(0)
    private val lock = Any()
    private data class PendingWrite(val bitmap: Bitmap, val overwrite: Boolean)
    private val pendingLock = Any()
    private val pendingWrites = LinkedHashMap<String, PendingWrite>()
    private val writer = Executors.newFixedThreadPool(2) { task ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "GalleryThumbnailWriter")
    }

    fun get(context: Context, cacheKey: String): Bitmap? {
        val file = cacheFile(context, cacheKey)
        if (!file.isFile) return null
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        if (bitmap == null) {
            runCatching { file.delete() }
            return null
        }
        val now = System.currentTimeMillis()
        if (now - file.lastModified() >= AccessTimeUpdateIntervalMillis) {
            runCatching { file.setLastModified(now) }
        }
        return bitmap
    }

    fun put(context: Context, cacheKey: String, bitmap: Bitmap) {
        enqueueWrite(context, cacheKey, bitmap, overwrite = false)
    }

    fun replace(context: Context, cacheKey: String, bitmap: Bitmap) {
        enqueueWrite(context, cacheKey, bitmap, overwrite = true)
    }

    fun remove(context: Context, cacheKey: String) {
        synchronized(lock) {
            runCatching { cacheFile(context, cacheKey).delete() }
        }
    }

    internal fun contains(context: Context, cacheKey: String): Boolean = cacheFile(context, cacheKey).isFile

    private fun enqueueWrite(
        context: Context,
        cacheKey: String,
        bitmap: Bitmap,
        overwrite: Boolean
    ) {
        if (bitmap.isRecycled) return
        synchronized(pendingLock) {
            val existing = pendingWrites[cacheKey]
            if (existing != null) {
                // A decoded video frame may supersede a queued placeholder/poster.
                if (overwrite) pendingWrites[cacheKey] = PendingWrite(bitmap, true)
                return
            }
            if (pendingWrites.size >= MaxPendingWrites) {
                val oldestKey = pendingWrites.entries.firstOrNull { !it.value.overwrite }?.key
                    ?: pendingWrites.keys.firstOrNull()
                if (oldestKey != null) {
                    pendingWrites.remove(oldestKey)
                }
            }
            pendingWrites[cacheKey] = PendingWrite(bitmap, overwrite)
        }
        val appContext = context.applicationContext
        writer.execute {
            val request = synchronized(pendingLock) { pendingWrites.remove(cacheKey) }
            if (request != null && !request.bitmap.isRecycled) {
                putBlocking(appContext, cacheKey, request.bitmap, request.overwrite)
            }
        }
    }

    private fun putBlocking(
        context: Context,
        cacheKey: String,
        bitmap: Bitmap,
        overwrite: Boolean
    ) {
        synchronized(lock) {
            val target = cacheFile(context, cacheKey)
            if (target.isFile && !overwrite) return
            val directory = target.parentFile ?: return
            if (!directory.exists() && !directory.mkdirs()) return
            val temporary = File(directory, "${target.name}.tmp")
            val written = runCatching {
                FileOutputStream(temporary).use { stream ->
                    val format = if (cacheKey.contains("#grid-detail-v1:")) {
                        // Original-derived visible detail must survive cache reloads without another lossy encode.
                        Bitmap.CompressFormat.PNG
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    bitmap.compress(format, 86, stream)
                }
            }.getOrDefault(false)
            if (written) {
                if (!temporary.renameTo(target)) {
                    temporary.copyTo(target, overwrite = true)
                    temporary.delete()
                }
            } else {
                temporary.delete()
            }
            val trimCounter = if (directory.name == RecoveredVideoDirectoryName) recoveredVideoWritesSinceTrim else writesSinceTrim
            if (trimCounter.incrementAndGet() >= 32) {
                trimCounter.set(0)
                trim(directory)
            }
        }
    }

    private fun cacheFile(context: Context, cacheKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(cacheKey.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        val name = CharArray(digest.size * 2)
        digest.forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xff
            name[index * 2] = hex[value ushr 4]
            name[index * 2 + 1] = hex[value and 0x0f]
        }
        val directory = if (cacheKey.startsWith("recovered-video-v1:")) RecoveredVideoDirectoryName else DirectoryName
        return File(File(context.cacheDir, directory), "${String(name)}.webp")
    }

    fun clearAll(context: Context): Long {
        synchronized(pendingLock) {
            pendingWrites.clear()
        }
        return synchronized(lock) {
            val dirs = listOf(
                File(context.cacheDir, DirectoryName),
                File(context.cacheDir, RecoveredVideoDirectoryName)
            )
            var cleared = 0L
            for (dir in dirs) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        val size = file.length()
                        if (file.delete()) cleared += size
                    }
                }
            }
            cleared
        }
    }

    fun totalCacheBytes(context: Context): Long = synchronized(lock) {
        val dirs = listOf(
            File(context.cacheDir, DirectoryName),
            File(context.cacheDir, RecoveredVideoDirectoryName)
        )
        dirs.sumOf { dir ->
            dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        }
    }

    private fun trim(directory: File) {
        val files = directory.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()
        var total = files.sumOf { it.length() }
        val maxBytes = if (directory.name == RecoveredVideoDirectoryName) RecoveredVideoMaxBytes else MaxBytes
        if (total <= maxBytes) return
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= maxBytes) return
            val length = file.length()
            if (file.delete()) total -= length
        }
    }
}
