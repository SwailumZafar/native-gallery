package com.example.nativegallery.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore

/**
 * Zero-allocation stroke/line prefilter that screens out text-free photos in <0.5ms on a 640px
 * bitmap before incurring a 1024px decode or ML Kit OCR call.
 */
internal object DocumentTextPrefilter {
    private const val MAX_DIRECT_PIXELS = 640 * 640
    private const val GRID_MAX = 240
    private const val TILES = 8

    private val pixelBuffer = object : ThreadLocal<IntArray>() {
        override fun initialValue(): IntArray = IntArray(MAX_DIRECT_PIXELS)
    }
    private val rowBuffer = object : ThreadLocal<IntArray>() {
        override fun initialValue(): IntArray = IntArray(4096)
    }
    private val lumaGrid = object : ThreadLocal<IntArray>() {
        override fun initialValue(): IntArray = IntArray(GRID_MAX * GRID_MAX)
    }

    fun mightContainDocumentText(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 48 || h < 48 || bitmap.isRecycled) return false

        val gw = minOf(GRID_MAX, w)
        val gh = minOf(GRID_MAX, h)
        val luma = lumaGrid.get() ?: IntArray(GRID_MAX * GRID_MAX).also { lumaGrid.set(it) }

        val totalPixels = w.toLong() * h
        if (totalPixels <= MAX_DIRECT_PIXELS) {
            val pixels = pixelBuffer.get() ?: IntArray(MAX_DIRECT_PIXELS).also { pixelBuffer.set(it) }
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            for (gy in 0 until gh) {
                val srcRow = ((gy.toLong() * h) / gh).toInt() * w
                val dstRow = gy * gw
                for (gx in 0 until gw) {
                    val c = pixels[srcRow + ((gx.toLong() * w) / gw).toInt()]
                    luma[dstRow + gx] = (((c ushr 16) and 0xFF) * 77 + ((c ushr 8) and 0xFF) * 150 + (c and 0xFF) * 29) ushr 8
                }
            }
        } else {
            var row = rowBuffer.get()
            if (row == null || row.size < w) {
                row = IntArray(w)
                rowBuffer.set(row)
            }
            for (gy in 0 until gh) {
                val sy = ((gy.toLong() * h) / gh).toInt().coerceIn(0, h - 1)
                bitmap.getPixels(row, 0, w, 0, sy, w, 1)
                val dstRow = gy * gw
                for (gx in 0 until gw) {
                    val c = row[((gx.toLong() * w) / gw).toInt()]
                    luma[dstRow + gx] = (((c ushr 16) and 0xFF) * 77 + ((c ushr 8) and 0xFF) * 150 + (c and 0xFF) * 29) ushr 8
                }
            }
        }

        val tileW = (gw / TILES).coerceAtLeast(6)
        val tileH = (gh / TILES).coerceAtLeast(6)
        var horizontalHits = 0
        var horizontalWithQuiet = 0
        var strongHorizontalHits = 0
        var verticalHits = 0
        var verticalWithQuiet = 0
        var strongVerticalHits = 0

        for (ty in 0 until TILES) {
            val y0 = ty * tileH
            val y1 = if (ty == TILES - 1) gh else (y0 + tileH)
            for (tx in 0 until TILES) {
                val x0 = tx * tileW
                val x1 = if (tx == TILES - 1) gw else (x0 + tileW)
                val hScore = scoreTileAxis(luma, gw, x0, x1, y0, y1, horizontal = true)
                if (hScore > 0) {
                    val hLines = hScore and 0xFFFF
                    val hQuiet = hScore ushr 16
                    horizontalHits++
                    if (hQuiet >= 3) horizontalWithQuiet++
                    if (hLines >= 6) strongHorizontalHits++
                    if ((horizontalHits >= 5 && horizontalWithQuiet >= 2) ||
                        (strongHorizontalHits >= 3 && horizontalWithQuiet >= 1)
                    ) return true
                }
                val vScore = scoreTileAxis(luma, gw, x0, x1, y0, y1, horizontal = false)
                if (vScore > 0) {
                    val vLines = vScore and 0xFFFF
                    val vQuiet = vScore ushr 16
                    verticalHits++
                    if (vQuiet >= 3) verticalWithQuiet++
                    if (vLines >= 6 && vQuiet >= 2) strongVerticalHits++
                    if ((verticalHits >= 8 && verticalWithQuiet >= 2) ||
                        (strongVerticalHits >= 5 && verticalWithQuiet >= 1)
                    ) return true
                }
            }
        }
        return false
    }

    private fun scoreTileAxis(
        luma: IntArray,
        stride: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int,
        horizontal: Boolean
    ): Int {
        val primaryStart = if (horizontal) y0 else x0
        val primaryEnd = if (horizontal) y1 else x1
        val secondaryStart = if (horizontal) x0 else y0
        val secondaryEnd = if (horizontal) x1 else y1
        val len = secondaryEnd - secondaryStart
        if (len < 6) return 0

        val minContrast = if (horizontal) 52 else 68
        val minTransitions = 6
        val maxTransitions = if (horizontal) 40 else 36

        var textLines = 0
        var quietLines = 0
        for (p in primaryStart until primaryEnd) {
            var minV = 255
            var maxV = 0
            for (s in secondaryStart until secondaryEnd) {
                val v = if (horizontal) luma[p * stride + s] else luma[s * stride + p]
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
            val range = maxV - minV
            if (range < 26) {
                quietLines++
                continue
            }
            if (range < minContrast) continue
            val mid = (minV + maxV) ushr 1
            val lowBound = minV + (range ushr 2)
            val highBound = maxV - (range ushr 2)
            var state = 0
            var transitions = 0
            var bimodal = 0
            var sharpEdges = 0
            var prev1 = -1
            var prev2 = -1
            for (s in secondaryStart until secondaryEnd) {
                val v = if (horizontal) luma[p * stride + s] else luma[s * stride + p]
                if (v <= lowBound || v >= highBound) bimodal++
                if (prev1 >= 0) {
                    val d1 = kotlin.math.abs(v - prev1)
                    val d2 = if (prev2 >= 0) kotlin.math.abs(v - prev2) else 0
                    if (d1 >= 24 || d2 >= 30) sharpEdges++
                }
                prev2 = prev1
                prev1 = v
                val nextState = when {
                    v < mid - 8 -> -1
                    v > mid + 8 -> 1
                    else -> state
                }
                if (state != 0 && nextState != state) transitions++
                if (nextState != 0) state = nextState
            }
            if (transitions in minTransitions..maxTransitions &&
                sharpEdges >= 4 &&
                bimodal * 5 >= len * 3
            ) {
                textLines++
            }
        }
        return if (textLines >= 4 && quietLines >= 1) (quietLines shl 16) or textLines else 0
    }
}

/** Four full-resolution inputs share OCR setup; no source is resized to fit the sheet. */
internal suspend fun <T> scanPhotoText(
    items: List<T>,
    decode: suspend (T) -> Bitmap?,
    onResult: suspend (T, Result<LocalTextResult?>) -> Unit
) = coroutineScope {
    data class Input<T>(val item: T, val bitmap: Result<Bitmap?>)
    val slots = Semaphore(2)
    fun recycle(batch: List<Input<T>>) {
        batch.forEach { it.bitmap.getOrNull()?.recycle() }
        slots.release()
    }
    val queue = Channel<List<Input<T>>>(1, onUndeliveredElement = ::recycle)
    val producer = launch {
        try {
            for (group in items.asSequence().chunked(4)) {
                slots.acquire()
                val batch = mutableListOf<Input<T>>()
                var transferred = false
                try {
                    for (item in group) {
                        PhotoAnalysisWork.awaitIdle()
                        val bitmap = try {
                            Result.success(decode(item))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Result.failure(error)
                        }
                        batch += Input(item, bitmap)
                    }
                    transferred = true
                    queue.send(batch)
                } finally {
                    if (!transferred) recycle(batch)
                }
            }
        } finally {
            queue.close()
        }
    }
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        for (batch in queue) {
            try {
                PhotoAnalysisWork.awaitIdle()
                val available = batch.mapNotNull { input -> input.bitmap.getOrNull()?.let { input to it } }
                val results = if (available.isEmpty()) emptyList() else try {
                    recognizePhotoTextBatch(available.map { it.second }, recognizer)
                        .map { Result.success<LocalTextResult?>(it) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A bad batch must not discard readable neighbours or permanently index a failure.
                    available.map { (_, bitmap) ->
                        try {
                            PhotoAnalysisWork.awaitIdle()
                            Result.success(recognizeUsefulPhoto(bitmap, recognizer))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Result.failure(error)
                        }
                    }
                }
                val byInput = available.mapIndexed { index, (input, _) -> input to results[index] }.toMap()
                for (input in batch) {
                    currentCoroutineContext().ensureActive()
                    onResult(input.item, byInput[input] ?: input.bitmap.map { null })
                }
            } finally {
                recycle(batch)
            }
        }
    } finally {
        producer.cancel()
        queue.cancel()
        recognizer.close()
    }
}

internal suspend fun recognizePhotoTextBatch(
    bitmaps: List<Bitmap>,
    recognizer: TextRecognizer,
    onRetry: ((Int, String) -> Unit)? = null
): List<LocalTextResult> = recognizePhotoTextBatch(
    bitmaps = bitmaps,
    recognizer = recognizer,
    awaitYield = { PhotoAnalysisWork.awaitIdle() },
    onRetry = onRetry
)

internal suspend fun recognizePhotoTextBatch(
    bitmaps: List<Bitmap>,
    recognizer: TextRecognizer,
    awaitYield: suspend () -> Unit,
    onRetry: ((Int, String) -> Unit)? = null
): List<LocalTextResult> {
    require(bitmaps.isNotEmpty() && bitmaps.size <= 4)
    if (bitmaps.size == 1) return listOf(recognizeUsefulPhoto(bitmaps.single(), recognizer))
    val cellWidth = bitmaps.maxOf { it.width }
    val cellHeight = bitmaps.maxOf { it.height }
    val columns = if (bitmaps.size == 2 && cellWidth > cellHeight) 1 else 2
    val rows = (bitmaps.size + columns - 1) / columns
    val gap = 64
    val rawWidth = columns * cellWidth + (columns - 1) * gap
    val rawHeight = rows * cellHeight + (rows - 1) * gap

    // Quantize sheet size up to canonical dimensions without resizing tiles so ML Kit's XNNPack
    // detector reuses one compiled delegate plan instead of rebuilding per photo aspect ratio.
    val (width, height) = canonicalSheetSize(rawWidth, rawHeight, columns, rows)

    val runtime = Runtime.getRuntime()
    val freeHeap = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
    // Bound the temporary bitmap independently of device/library size.
    if (width.toLong() * height > 8_000_000L || maxOf(width, height) > 4096 ||
        width.toLong() * height * 4 + 32L * 1024 * 1024 > freeHeap
    ) {
        return bitmaps.map {
            awaitYield()
            recognizeUsefulPhoto(it, recognizer)
        }
    }
    val bounds = run {
        val colGap = if (columns > 1) ((width - columns * cellWidth) / (columns - 1)).coerceIn(gap, 160) else gap
        val rowGap = if (rows > 1) ((height - rows * cellHeight) / (rows - 1)).coerceIn(gap, 160) else gap
        bitmaps.mapIndexed { index, bitmap ->
            val left = (index % columns) * (cellWidth + colGap)
            val top = (index / columns) * (cellHeight + rowGap)
            Rect(left, top, left + bitmap.width, top + bitmap.height)
        }
    }
    val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val lines = List(bitmaps.size) { mutableListOf<LocalTextLine>() }
    val blocks = List(bitmaps.size) { mutableSetOf<Int>() }
    val ambiguous = mutableSetOf<Int>()
    try {
        val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        Canvas(sheet).apply {
            drawColor(Color.WHITE)
            bitmaps.forEachIndexed { index, bitmap ->
                drawBitmap(bitmap, bounds[index].left.toFloat(), bounds[index].top.toFloat(), paint)
            }
        }
        awaitYield()
        val text = recognizer.process(InputImage.fromBitmap(sheet, 0)).awaitPhotoTask()
        text.textBlocks.forEachIndexed { blockIndex, block ->
            block.lines.forEach { line ->
                val box = line.boundingBox ?: return@forEach
                val owner = bounds.indexOfFirst { it.contains(box) }
                if (owner >= 0) {
                    val tile = bounds[owner]
                    lines[owner] += line.localLine(tile)
                    blocks[owner] += blockIndex
                } else {
                    // OCR sometimes joins neighbouring columns into one line. Split its words by
                    // their actual source rectangle instead of retrying every photo in that row.
                    val words = line.elements.groupBy { element ->
                        element.boundingBox?.let { word -> bounds.indexOfFirst { it.contains(word) } } ?: -1
                    }
                    if (words.isEmpty() || words.containsKey(-1)) {
                        bounds.forEachIndexed { index, tile -> if (Rect.intersects(tile, box)) ambiguous += index }
                    } else {
                        words.forEach { (index, elements) ->
                            val tile = bounds[index]
                            val wordBounds = Rect(requireNotNull(elements.first().boundingBox))
                            elements.drop(1).forEach { wordBounds.union(requireNotNull(it.boundingBox)) }
                            lines[index] += LocalTextLine(
                                elements.joinToString(" ") { it.text },
                                (wordBounds.left - tile.left).toFloat() / tile.width(),
                                (wordBounds.top - tile.top).toFloat() / tile.height(),
                                (wordBounds.right - tile.left).toFloat() / tile.width(),
                                (wordBounds.bottom - tile.top).toFloat() / tile.height()
                            )
                            blocks[index] += blockIndex
                        }
                    }
                }
            }
        }
    } finally {
        sheet.recycle()
    }
    val maxSheetEdge = maxOf(width, height)
    return bitmaps.mapIndexed { index, bitmap ->
        val result = LocalTextResult(
            lines[index].joinToString("\n") { it.text }.take(12_000),
            lines[index],
            blocks[index].size
        )
        // Retry only when lines crossed tile boundaries or an oversized (>1536px) sheet caused
        // predominantly tiny/sparse text reads; avoid shape-changing un-canonical retries.
        val hasSmallPrintUnderRead = if (maxSheetEdge > 1536 && result.lines.isNotEmpty()) {
            var heightSum = 0f
            var tinyCount = 0
            for (line in result.lines) {
                val linePx = (line.bottom - line.top) * bitmap.height
                heightSum += linePx
                if (linePx < 16f) tinyCount++
            }
            (heightSum / result.lines.size) < 18f || (result.lines.size < 4 && tinyCount > 0)
        } else {
            false
        }
        if (index in ambiguous || hasSmallPrintUnderRead) {
            onRetry?.invoke(
                index,
                if (index in ambiguous) "boundary" else "small-print"
            )
            awaitYield()
            recognizeUsefulPhotoFixed(bitmap, recognizer)
        } else {
            result
        }
    }
}

private fun canonicalSheetSize(rawWidth: Int, rawHeight: Int, columns: Int, rows: Int): Pair<Int, Int> {
    if (columns == 2 && rows == 2 && rawWidth <= 1536 && rawHeight <= 1536) {
        return 1536 to 1536
    }
    if (columns == 2 && rows == 1 && rawWidth <= 1536 && rawHeight <= 768) {
        return 1536 to 768
    }
    if (columns == 1 && rows == 2 && rawWidth <= 768 && rawHeight <= 1536) {
        return 768 to 1536
    }
    if (columns == 2 && rows == 2 && rawWidth <= 2112 && rawHeight <= 2112) {
        return 2112 to 2112
    }
    if (columns == 2 && rows == 1 && rawWidth <= 2112 && rawHeight <= 1024) {
        return 2112 to 1024
    }
    val snapW = ((rawWidth + 127) / 128) * 128
    val snapH = ((rawHeight + 127) / 128) * 128
    return if (snapW.toLong() * snapH <= 8_000_000L && maxOf(snapW, snapH) <= 4096) {
        snapW to snapH
    } else {
        rawWidth to rawHeight
    }
}

private fun Text.Line.localLine(tile: Rect): LocalTextLine {
    val box = requireNotNull(boundingBox)
    return LocalTextLine(
        text,
        (box.left - tile.left).toFloat() / tile.width(),
        (box.top - tile.top).toFloat() / tile.height(),
        (box.right - tile.left).toFloat() / tile.width(),
        (box.bottom - tile.top).toFloat() / tile.height()
    )
}
