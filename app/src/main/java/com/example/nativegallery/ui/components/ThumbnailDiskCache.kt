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
import kotlinx.coroutines.delay

object ThumbnailDiskCache {
    private const val DirectoryName = "gallery_thumbnails_v1"
    private const val RecoveredVideoDirectoryName = "gallery_recovered_video_posters_v1"
    private const val PrivateRoot = ".gallery_thumbnails"
    private const val MaxBytes = 512L * 1024L * 1024L
    private const val RecoveredVideoMaxBytes = 32L * 1024L * 1024L
    private const val AccessTimeUpdateIntervalMillis = 6L * 60L * 60L * 1000L
    private const val MaxPendingWrites = 128
    private val writesSinceTrim = AtomicInteger(0)
    private val recoveredVideoWritesSinceTrim = AtomicInteger(0)
    private val lock = Any()
    private data class PendingWrite(val bitmap: Bitmap, val overwrite: Boolean, val revision: Long)
    private val pendingLock = Any()
    private val pendingWrites = LinkedHashMap<String, PendingWrite>()
    // Writes already claimed by the executor must not repopulate a cleared cache.
    @Volatile private var clearRevision = 0L
    private var activeWrites = 0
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
                if (overwrite) pendingWrites[cacheKey] = PendingWrite(bitmap, true, clearRevision)
                return
            }
            if (pendingWrites.size >= MaxPendingWrites) {
                val oldestKey = pendingWrites.entries.firstOrNull { !it.value.overwrite }?.key
                    ?: pendingWrites.keys.firstOrNull()
                if (oldestKey != null) {
                    pendingWrites.remove(oldestKey)
                }
            }
            pendingWrites[cacheKey] = PendingWrite(bitmap, overwrite, clearRevision)
        }
        val appContext = context.applicationContext
        writer.execute {
            val request = synchronized(pendingLock) { pendingWrites.remove(cacheKey)?.also { activeWrites++ } }
            if (request != null) try {
                if (!request.bitmap.isRecycled) putBlocking(appContext, cacheKey, request)
            } finally {
                synchronized(pendingLock) { activeWrites-- }
            }
        }
    }

    private fun putBlocking(
        context: Context,
        cacheKey: String,
        request: PendingWrite
    ) {
        synchronized(lock) {
            if (request.revision != clearRevision) return
            val target = cacheFile(context, cacheKey)
            if (target.isFile && !request.overwrite) return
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
                    request.bitmap.compress(format, 86, stream)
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
        return File(cacheDirectory(context, directory), "${String(name)}.webp")
    }

    private fun cacheDirectory(context: Context, name: String): File {
        val root = File(context.noBackupFilesDir, PrivateRoot)
        val directory = File(root, name)
        if (!directory.isDirectory) synchronized(lock) {
            val legacy = File(context.cacheDir, name)
            if (!directory.exists() && legacy.isDirectory && (root.isDirectory || root.mkdirs())) {
                // Existing entries use the same keys and can be moved without re-decoding.
                legacy.renameTo(directory)
            }
        }
        return directory
    }

    internal suspend fun awaitPendingWrites() {
        while (synchronized(pendingLock) { pendingWrites.isNotEmpty() || activeWrites > 0 }) delay(32)
    }

    fun clearAll(context: Context): Long {
        return synchronized(lock) {
            synchronized(pendingLock) {
                clearRevision++
                pendingWrites.clear()
            }
            val dirs = thumbnailDirectories(context)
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
        val dirs = thumbnailDirectories(context)
        dirs.sumOf { dir ->
            dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        }
    }

    private fun thumbnailDirectories(context: Context): List<File> =
        listOf(DirectoryName, RecoveredVideoDirectoryName).flatMap { name ->
            listOf(cacheDirectory(context, name), File(context.cacheDir, name))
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
