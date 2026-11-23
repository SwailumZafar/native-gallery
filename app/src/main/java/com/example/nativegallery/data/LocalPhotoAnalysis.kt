package com.example.nativegallery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

internal suspend fun decodeUsefulPhoto(
    context: Context,
    uri: Uri,
    maxEdge: Int,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): Bitmap {
    var owned: Bitmap? = null
    try {
        withContext(dispatcher) { owned = decodeUsefulPhotoBlocking(context, uri, maxEdge) }
        return requireNotNull(owned).also { owned = null }
    } finally {
        // A cancelled dispatcher handoff must not abandon a successfully decoded bitmap.
        owned?.recycle()
    }
}

internal data class DecodedPhotoWithLocation(
    val bitmap: Bitmap?,
    val location: PhotoLocationRead?
)

/**
 * Opens [preferredUri] once over FUSE to read EXIF GPS/orientation and perform DCT-subsampled
 * JPEG decoding via BitmapFactory, falling back to ImageDecoder / MediaStore thumbnails only when
 * the descriptor isn't seekable or needs platform container decoding (e.g. HEIC).
 */
internal suspend fun decodeSinglePassWithExifLocation(
    context: Context,
    sourceUri: Uri,
    preferredUri: Uri,
    maxEdge: Int,
    needLocation: Boolean,
    locationFromExif: (ExifInterface) -> PhotoLocationRead?,
    fallbackLocation: () -> PhotoLocationRead?,
    dispatcher: CoroutineDispatcher = PhotoAnalysisWork.decodeDispatcher
): DecodedPhotoWithLocation {
    var owned: Bitmap? = null
    try {
        var location: PhotoLocationRead? = null
        withContext(dispatcher) {
            var rotationDegrees = 0
            var isFlipped = false
            val fdDecoded = runCatching {
                context.contentResolver.openFileDescriptor(preferredUri, "r")?.use { pfd ->
                    val fd = pfd.fileDescriptor
                    val exif = ExifInterface(fd)
                    if (needLocation) {
                        location = locationFromExif(exif)
                    }
                    rotationDegrees = exif.rotationDegrees
                    isFlipped = exif.isFlipped
                    Os.lseek(fd, 0L, OsConstants.SEEK_SET)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(fd, null, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null
                    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                    var sampleSize = 1
                    while (maxDim / (sampleSize * 2) >= maxEdge) {
                        sampleSize *= 2
                    }
                    Os.lseek(fd, 0L, OsConstants.SEEK_SET)
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val raw = BitmapFactory.decodeFileDescriptor(fd, null, decodeOpts) ?: return@use null
                    val rawMax = maxOf(raw.width, raw.height)
                    if (rotationDegrees == 0 && !isFlipped) {
                        if (rawMax <= maxEdge) {
                            raw
                        } else {
                            try {
                                val scale = maxEdge.toFloat() / rawMax.toFloat()
                                val targetW = minOf(maxEdge, (raw.width * scale).roundToInt().coerceAtLeast(1))
                                val targetH = minOf(maxEdge, (raw.height * scale).roundToInt().coerceAtLeast(1))
                                val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                                if (scaled !== raw) raw.recycle()
                                scaled
                            } catch (t: Throwable) {
                                raw.recycle()
                                throw t
                            }
                        }
                    } else {
                        try {
                            val matrix = Matrix().apply {
                                if (isFlipped) postScale(-1f, 1f)
                                if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
                                if (rawMax > maxEdge) {
                                    // Keep post-transform dimensions <= maxEdge (<=736px) so 4-up OCR tiles stay <=1536px.
                                    val scale = (maxEdge.toFloat() / rawMax.toFloat()) * 0.999f
                                    postScale(scale, scale)
                                }
                            }
                            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, rawMax > maxEdge)
                            if (rotated !== raw) raw.recycle()
                            rotated
                        } catch (t: Throwable) {
                            raw.recycle()
                            throw t
                        }
                    }
                }
            }.getOrNull()
            if (needLocation && location == null) {
                location = fallbackLocation()
            }
            owned = fdDecoded ?: runCatching {
                decodePlatformBitmapBlocking(context, sourceUri, maxEdge)
            }.getOrNull()
        }
        return DecodedPhotoWithLocation(owned.also { owned = null }, location)
    } finally {
        owned?.recycle()
    }
}

private fun decodePlatformBitmapBlocking(context: Context, uri: Uri, maxEdge: Int): Bitmap {
    return try {
        decodeUsefulPhotoBlocking(context, uri, maxEdge)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (decodeError: Exception) {
        if (Build.VERSION.SDK_INT >= 29) {
            val thumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(maxEdge, maxEdge), null)
            }.getOrNull() ?: throw decodeError
            if (thumb.config == Bitmap.Config.HARDWARE) {
                val copy = thumb.copy(Bitmap.Config.ARGB_8888, false)
                thumb.recycle()
                copy ?: throw decodeError
            } else {
                thumb
            }
        } else {
            throw decodeError
        }
    }
}

/**
 * Direct single-pass decode that uses ImageDecoder software subsampling at [maxEdge], falling
 * back to MediaStore thumbnails only when ImageDecoder fails, avoiding Binder/double-decode work
 * and safely copying HARDWARE bitmaps to ARGB_8888 for CPU pixel/OpenCV access.
 */
internal suspend fun decodeSinglePassBitmapDirect(
    context: Context,
    uri: Uri,
    maxEdge: Int,
    dispatcher: CoroutineDispatcher = PhotoAnalysisWork.decodeDispatcher
): Bitmap {
    var owned: Bitmap? = null
    try {
        withContext(dispatcher) {
            owned = decodePlatformBitmapBlocking(context, uri, maxEdge)
        }
        return requireNotNull(owned).also { owned = null }
    } finally {
        owned?.recycle()
    }
}

private fun decodeUsefulPhotoBlocking(context: Context, uri: Uri, maxEdge: Int): Bitmap {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = minOf(1f, maxEdge.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
    } else {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        check(options.outWidth > 0 && options.outHeight > 0) { "This photo could not be opened" }
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > maxEdge) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val bitmap = resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) } ?: error("Photo unavailable")
        try {
            val exif = resolver.openInputStream(uri).use { it?.let(::ExifInterface) }
            val matrix = Matrix()
            if (exif?.isFlipped == true) matrix.postScale(-1f, 1f)
            matrix.postRotate((exif?.rotationDegrees ?: 0).toFloat())
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            return rotated
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
    }
}

internal data class LocalTextLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)
internal data class LocalTextResult(val text: String, val lines: List<LocalTextLine>, val blockCount: Int = 0)

internal val EMPTY_LOCAL_TEXT_RESULT = LocalTextResult("", emptyList(), 0)

internal suspend fun recognizeUsefulPhoto(bitmap: Bitmap): LocalTextResult {
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    return try {
        recognizeUsefulPhoto(bitmap, recognizer)
    } finally {
        recognizer.close()
    }
}

internal suspend fun recognizeUsefulPhoto(bitmap: Bitmap, recognizer: TextRecognizer): LocalTextResult {
    val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitPhotoTask()
    return LocalTextResult(
        result.text.take(12_000),
        result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { box ->
                LocalTextLine(
                    line.text,
                    box.left.toFloat() / bitmap.width,
                    box.top.toFloat() / bitmap.height,
                    box.right.toFloat() / bitmap.width,
                    box.bottom.toFloat() / bitmap.height
                )
            }
        },
        result.textBlocks.size
    )
}

/**
 * Pads single OCR inputs onto canonical fixed dimensions (1024x1024 or 1280x1280) without
 * resizing content so ML Kit's TFLite XNNPack delegate avoids shape-change rebuilds.
 * Optional [scratchCanvas] lets workers reuse pre-allocated canonical bitmaps safely.
 */
internal suspend fun recognizeUsefulPhotoFixed(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    scratchCanvas: Bitmap? = null
): LocalTextResult {
    val w = bitmap.width
    val h = bitmap.height
    val targetEdge = when {
        w == 1024 && h == 1024 -> return recognizeUsefulPhoto(bitmap, recognizer)
        w == 1280 && h == 1280 -> return recognizeUsefulPhoto(bitmap, recognizer)
        maxOf(w, h) <= 1024 -> 1024
        maxOf(w, h) <= 1280 -> 1280
        else -> return recognizeUsefulPhoto(bitmap, recognizer)
    }
    val reusable = scratchCanvas != null &&
        !scratchCanvas.isRecycled &&
        scratchCanvas.width == targetEdge &&
        scratchCanvas.height == targetEdge &&
        scratchCanvas.isMutable
    val canvasBitmap = if (reusable) {
        scratchCanvas!!
    } else {
        val runtime = Runtime.getRuntime()
        val freeHeap = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        val bytesNeeded = targetEdge.toLong() * targetEdge * 4 + 24L * 1024 * 1024
        if (bytesNeeded > freeHeap) {
            return recognizeUsefulPhoto(bitmap, recognizer)
        }
        Bitmap.createBitmap(targetEdge, targetEdge, Bitmap.Config.ARGB_8888)
    }
    val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    Canvas(canvasBitmap).apply {
        drawColor(Color.WHITE)
        drawBitmap(bitmap, 0f, 0f, paint)
    }
    val task = recognizer.process(InputImage.fromBitmap(canvasBitmap, 0))
    return try {
        val result = task.awaitPhotoTask()
        val invW = 1f / w.coerceAtLeast(1)
        val invH = 1f / h.coerceAtLeast(1)
        val mappedLines = ArrayList<LocalTextLine>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                if (box.left >= w || box.top >= h) continue
                mappedLines.add(
                    LocalTextLine(
                        line.text,
                        (box.left * invW).coerceIn(0f, 1f),
                        (box.top * invH).coerceIn(0f, 1f),
                        (box.right * invW).coerceIn(0f, 1f),
                        (box.bottom * invH).coerceIn(0f, 1f)
                    )
                )
            }
        }
        LocalTextResult(result.text.take(12_000), mappedLines, result.textBlocks.size)
    } finally {
        if (!task.isComplete) {
            withContext(NonCancellable) { runCatching { task.awaitPhotoTask() } }
        }
        if (!reusable) {
            canvasBitmap.recycle()
        }
    }
}

// ML Kit may still read the bitmap after coroutine cancellation. Resume only when
// its task finishes, so the caller's finally block cannot recycle a live input.
internal suspend fun <T> Task<T>.awaitPhotoTask(): T = suspendCoroutine { continuation ->
    val executor = Executor { it.run() }
    addOnSuccessListener(executor) { continuation.resume(it) }
    addOnFailureListener(executor) { continuation.resumeWithException(it) }
    addOnCanceledListener(executor) { continuation.resumeWithException(CancellationException("Photo analysis cancelled")) }
}
