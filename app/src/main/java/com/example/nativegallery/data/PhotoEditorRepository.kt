package com.example.nativegallery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.math.max
import kotlin.math.min

enum class PhotoEditFilter(val displayName: String) {
    Original("Original"),
    Vivid("Vivid"),
    Mono("Mono"),
    Noir("Noir"),
    Warm("Warm"),
    Cool("Cool"),
    Sepia("Sepia"),
    Fade("Fade")
}

data class NormalizedEditPoint(val x: Float, val y: Float)

data class PhotoEditStroke(
    val points: List<NormalizedEditPoint>,
    val color: Int = android.graphics.Color.RED,
    val widthFraction: Float = 0.008f,
    val kind: PhotoMarkupKind = PhotoMarkupKind.Pen,
    val text: String = "",
    val strength: Float = 1f
)

enum class PhotoMarkupKind { Pen, Arrow, Rectangle, Ellipse, Text, Blur, Pixelate }

data class PhotoAdjustments(
    val exposure: Float = 0f, val brightness: Float = 0f, val contrast: Float = 0f,
    val highlights: Float = 0f, val shadows: Float = 0f, val saturation: Float = 0f,
    val warmth: Float = 0f, val sharpness: Float = 0f
)

data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun sanitized(minSize: Float = 0.08f): NormalizedCropRect {
        val safeMinSize = minSize.coerceIn(0.01f, 1f)
        var safeLeft = min(left, right).coerceIn(0f, 1f)
        var safeRight = max(left, right).coerceIn(0f, 1f)
        var safeTop = min(top, bottom).coerceIn(0f, 1f)
        var safeBottom = max(top, bottom).coerceIn(0f, 1f)
        if (safeRight - safeLeft < safeMinSize) {
            safeRight = (safeLeft + safeMinSize).coerceAtMost(1f)
            safeLeft = (safeRight - safeMinSize).coerceAtLeast(0f)
        }
        if (safeBottom - safeTop < safeMinSize) {
            safeBottom = (safeTop + safeMinSize).coerceAtMost(1f)
            safeTop = (safeBottom - safeMinSize).coerceAtLeast(0f)
        }
        return NormalizedCropRect(safeLeft, safeTop, safeRight, safeBottom)
    }

    fun isFullFrame(tolerance: Float = 0.002f): Boolean {
        val safe = sanitized()
        return safe.left <= tolerance &&
            safe.top <= tolerance &&
            safe.right >= 1f - tolerance &&
            safe.bottom >= 1f - tolerance
    }

    companion object {
        val Full = NormalizedCropRect(0f, 0f, 1f, 1f)
    }
}

internal fun normalizedCropRectForAspect(
    sourceAspect: Float,
    targetAspect: Float
): NormalizedCropRect {
    val safeSourceAspect = sourceAspect.coerceAtLeast(0.001f)
    val safeTargetAspect = targetAspect.coerceAtLeast(0.001f)
    return if (safeSourceAspect > safeTargetAspect) {
        val width = (safeTargetAspect / safeSourceAspect).coerceIn(0.08f, 1f)
        NormalizedCropRect((1f - width) / 2f, 0f, (1f + width) / 2f, 1f)
    } else {
        val height = (safeSourceAspect / safeTargetAspect).coerceIn(0.08f, 1f)
        NormalizedCropRect(0f, (1f - height) / 2f, 1f, (1f + height) / 2f)
    }
}

data class PhotoEditRecipe(
    val rotationDegrees: Int = 0,
    val cropRect: NormalizedCropRect? = null,
    val filter: PhotoEditFilter = PhotoEditFilter.Original,
    val strokes: List<PhotoEditStroke> = emptyList(),
    val adjustments: PhotoAdjustments = PhotoAdjustments(),
    val filterStrength: Float = 1f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val straightenDegrees: Float = 0f,
    val perspectiveHorizontal: Float = 0f,
    val perspectiveVertical: Float = 0f,
    val backgroundColor: Int? = null,
    val repairs: List<PhotoRepair> = emptyList()
)

class PhotoEditorRepository(context: Context) {
    private val appContext = context.applicationContext

    internal suspend fun loadPreview(mediaItem: MediaItem): Bitmap? = withContext(Dispatchers.IO) {
        mediaItem.contentUri?.let { decodeBitmap(it, 1024) }
    }

    suspend fun saveEditedCopy(
        mediaItem: MediaItem,
        recipe: PhotoEditRecipe
    ): Uri? = withContext(Dispatchers.IO) {
        val sourceUri = mediaItem.contentUri ?: return@withContext null
        val decoded = decodeBitmap(sourceUri) ?: return@withContext null
        return@withContext try {
            val matte = if (recipe.backgroundColor != null) PortraitSegmentation.createMask(decoded) else null
            val renderer = PhotoEditRenderer(decoded, RepairModel.file(appContext))
            renderer.portraitMask = matte
            val workContext = kotlin.coroutines.coroutineContext
            try {
                val rendered = renderer.render(recipe) { workContext.ensureActive() }
                try { insertEditedBitmap(rendered, mediaItem.title) } finally { rendered.recycle() }
            } finally { renderer.close(); matte?.recycle() }
        } finally {
            decoded.recycle()
        }
    }

    private fun decodeBitmap(uri: Uri, maxSide: Int = MaxEditSide): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(appContext.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val largestSide = max(info.size.width, info.size.height)
                    if (largestSide > maxSide) {
                        val scale = maxSide.toFloat() / largestSide
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                val bitmap = appContext.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
                    ?: return null
                val largestSide = max(bitmap.width, bitmap.height)
                if (largestSide <= maxSide) {
                    bitmap
                } else {
                    val scale = maxSide.toFloat() / largestSide
                    val scaled = Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * scale).toInt().coerceAtLeast(1),
                        (bitmap.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled !== bitmap) bitmap.recycle()
                    scaled
                }
            }
        }.getOrNull()
    }

    private fun insertEditedBitmap(bitmap: Bitmap, sourceTitle: String): Uri? {
        val displayName = "Edited_${System.currentTimeMillis()}_${sourceTitle.substringBeforeLast('.')}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Native Gallery Edits")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = appContext.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val saved = runCatching {
            resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
            } == true
        }.getOrDefault(false)
        if (!saved) {
            resolver.delete(uri, null, null)
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                null,
                null
            )
        }
        return uri
    }

    private companion object {
        const val MaxEditSide = 4096
    }
}
