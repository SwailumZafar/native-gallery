package com.example.nativegallery.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import com.example.nativegallery.model.MediaItem
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.sqrt

internal data class MemoryScanProgress(val evidence: Map<String, MemoryEvidence>, val scanned: Int, val total: Int)

/** Only compact subject/quality evidence is cached; OCR text and decoded photos are never stored. */
internal class MomentAnalysisRepository(
    private val context: Context,
    private val databaseName: String = "photo_lane_memory_content.db"
) {
    private fun revision(item: MediaItem) =
        "2:${item.contentUri}:${item.dateModifiedMillis}:${item.fileSizeBytes}:${item.width}:${item.height}"

    internal fun cachedIds(photos: List<MediaItem>): Set<String> = synchronized(dbLock) {
        val byId = photos.associateBy { it.id }
        if (byId.isEmpty()) return emptySet()
        MemoryDatabase(context, databaseName).use { helper ->
            val matched = hashSetOf<String>()
            helper.readableDatabase.query("evidence", arrayOf("id", "revision"), null, null, null, null, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val item = byId[id] ?: continue
                    if (cursor.getString(1) == revision(item)) matched += id
                }
            }
            matched
        }
    }

    internal fun cachedEvidenceSync(photos: List<MediaItem>): Map<String, MemoryEvidence> = synchronized(dbLock) {
        val byId = photos.associateBy { it.id }
        if (byId.isEmpty()) return emptyMap()
        MemoryDatabase(context, databaseName).use { helper ->
            val evidence = hashMapOf<String, MemoryEvidence>()
            helper.readableDatabase.query("evidence", null, null, null, null, null, null).use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow("id")
                val revCol = cursor.getColumnIndexOrThrow("revision")
                val themeCol = cursor.getColumnIndexOrThrow("theme")
                val qualityCol = cursor.getColumnIndexOrThrow("quality")
                val fpCol = cursor.getColumnIndexOrThrow("fingerprint")
                val themesByName = MemoryTheme.entries.associateBy { it.name }
                while (cursor.moveToNext()) {
                    val id = cursor.getString(idCol)
                    val item = byId[id] ?: continue
                    if (cursor.getString(revCol) != revision(item)) continue
                    val themeName = cursor.getString(themeCol)
                    evidence[id] = MemoryEvidence(
                        themesByName[themeName],
                        cursor.getFloat(qualityCol),
                        cursor.getLong(fpCol)
                    )
                }
            }
            evidence
        }
    }

    internal fun saveBatch(entries: List<Pair<MediaItem, MemoryEvidence>>) {
        if (entries.isEmpty()) return
        synchronized(dbLock) {
            MemoryDatabase(context, databaseName).use { helper ->
                writeBatch(helper.writableDatabase, entries)
            }
        }
    }

    private fun writeBatch(db: SQLiteDatabase, entries: List<Pair<MediaItem, MemoryEvidence>>) {
        db.beginTransactionNonExclusive()
        try {
            val stmt = db.compileStatement(
                "INSERT OR REPLACE INTO evidence(id, revision, theme, quality, fingerprint) VALUES (?, ?, ?, ?, ?)"
            )
            try {
                for ((photo, result) in entries) {
                    stmt.bindString(1, photo.id)
                    stmt.bindString(2, revision(photo))
                    stmt.bindString(3, result.theme?.name ?: "")
                    stmt.bindDouble(4, result.quality.toDouble())
                    stmt.bindLong(5, result.fingerprint)
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        const val MOMENTS_DATABASE_NAME = "photo_lane_moments_content.db"
        private val dbLock = Any()

        internal fun hasDocumentLabelCue(labels: Map<String, Float>): Boolean {
            for ((rawKey, confidence) in labels) {
                if (confidence < 0.42f) continue
                when (rawKey.lowercase(Locale.ROOT)) {
                    "text", "document", "paper", "receipt", "menu", "book", "screenshot",
                    "web page", "poster", "newspaper", "notebook", "label", "card",
                    "handwriting", "whiteboard", "blackboard", "signage", "publication",
                    "magazine", "letter", "font" -> return true
                }
            }
            return false
        }

        internal suspend fun analyzeBitmap(
            bitmap: Bitmap,
            labeler: ImageLabeler,
            precomputedText: LocalTextResult?,
            textRecognizer: TextRecognizer?
        ): MemoryEvidence {
            val metrics = memoryImageMetrics(bitmap)
            if (metrics.quality <= 0f) return MemoryEvidence(null, 0f, metrics.fingerprint)
            val labelList = labeler.process(InputImage.fromBitmap(bitmap, 0)).awaitPhotoTask()
            val labels = HashMap<String, Float>(labelList.size * 2)
            for (label in labelList) {
                labels[label.text] = label.confidence
            }
            return evaluateLabels(bitmap, metrics, labels, precomputedText, textRecognizer)
        }

        internal suspend fun evaluateLabels(
            bitmap: Bitmap,
            metrics: MemoryImageMetrics,
            labels: Map<String, Float>,
            precomputedText: LocalTextResult?,
            textRecognizer: TextRecognizer?
        ): MemoryEvidence {
            if (metrics.quality <= 0f) return MemoryEvidence(null, 0f, metrics.fingerprint)
            val subject = memoryTheme(labels, 0f, 0)
                ?: return MemoryEvidence(null, metrics.quality, metrics.fingerprint)
            val text = precomputedText ?: textRecognizer?.let { recognizeUsefulPhoto(bitmap, it) }
                ?: return MemoryEvidence(subject, metrics.quality, metrics.fingerprint)
            var coverage = 0f
            for (line in text.lines) {
                val area = (line.right - line.left) * (line.bottom - line.top)
                if (area > 0f) coverage += area
            }
            return MemoryEvidence(
                memoryTheme(labels, coverage, text.text.length),
                metrics.quality,
                metrics.fingerprint
            )
        }
    }

    suspend fun scan(photos: List<MediaItem>, onProgress: suspend (MemoryScanProgress) -> Unit) =
        withContext(PhotoAnalysisWork.dispatcher) {
            MemoryDatabase(context, databaseName).use { helper ->
                val db = helper.writableDatabase
                val evidence = cachedEvidenceSync(photos).toMutableMap()
                var count = evidence.size
                var snapshot = evidence.toMap()
                onProgress(MemoryScanProgress(snapshot, count, photos.size))
                val pending = photos.distinctBy { it.id }.filterNot { it.id in evidence }
                if (pending.isEmpty()) return@use
                var failed = 0
                var lastSnapshot = SystemClock.elapsedRealtime()
                var hasPublishedMemory = snapshot.values.any { it.theme != null }
                val writes = mutableListOf<Pair<MediaItem, MemoryEvidence>>()
                fun flush() {
                    if (writes.isEmpty()) return
                    synchronized(dbLock) { writeBatch(db, writes) }
                    writes.clear()
                }
                try {
                    coroutineScope {
                        val parallelism = minOf(4, pending.size)
                        val inputs = Channel<MediaItem>(parallelism)
                        val results = Channel<Pair<MediaItem, Result<MemoryEvidence>>>(parallelism)
                        launch {
                            try {
                                pending.forEach { inputs.send(it) }
                            } finally {
                                inputs.close()
                            }
                        }
                        val workers = List(parallelism) { slot ->
                            launch {
                                val executor = PhotoAnalysisWork.inferenceExecutor(slot)
                                val labeler = ImageLabeling.getClient(
                                    ImageLabelerOptions.Builder()
                                        .setConfidenceThreshold(0.45f)
                                        .setExecutor(executor)
                                        .build()
                                )
                                val textRecognizer = TextRecognition.getClient(
                                    TextRecognizerOptions.Builder().setExecutor(executor).build()
                                )
                                try {
                                    for (photo in inputs) {
                                        PhotoAnalysisWork.awaitIdle()
                                        val result = try {
                                            val bitmap = decodeUsefulPhoto(context, requireNotNull(photo.contentUri), 640)
                                            val itemEvidence = try {
                                                PhotoAnalysisWork.awaitIdle()
                                                currentCoroutineContext().ensureActive()
                                                analyzeBitmap(
                                                    bitmap,
                                                    labeler,
                                                    precomputedText = null,
                                                    textRecognizer = textRecognizer
                                                )
                                            } finally {
                                                bitmap.recycle()
                                            }
                                            Result.success(itemEvidence)
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (error: Exception) {
                                            Result.failure(error)
                                        }
                                        results.send(photo to result)
                                    }
                                } finally {
                                    labeler.close()
                                    textRecognizer.close()
                                }
                            }
                        }
                        launch {
                            workers.joinAll()
                            results.close()
                        }
                        for ((photo, analysis) in results) {
                            currentCoroutineContext().ensureActive()
                            val result = analysis.getOrNull()
                            if (result == null) {
                                failed++
                            } else {
                                writes += photo to result
                                if (writes.size >= 64) flush()
                                evidence[photo.id] = result
                            }
                            count++
                            if (count == photos.size ||
                                (result?.theme != null && (!hasPublishedMemory || SystemClock.elapsedRealtime() - lastSnapshot >= 150))
                            ) {
                                snapshot = evidence.toMap()
                                lastSnapshot = SystemClock.elapsedRealtime()
                                hasPublishedMemory = hasPublishedMemory || result?.theme != null
                            }
                            onProgress(MemoryScanProgress(snapshot, count, photos.size))
                        }
                    }
                } finally {
                    withContext(NonCancellable) { flush() }
                }
                check(failed == 0) { "$failed photos were unavailable; retry to check them." }
            }
        }
}

private class MemoryDatabase(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE evidence(id TEXT PRIMARY KEY, revision TEXT NOT NULL, theme TEXT NOT NULL, quality REAL NOT NULL, fingerprint INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}

internal data class MemoryImageMetrics(val quality: Float, val fingerprint: Long)

internal class MemoryAnalysisScratch {
    val labelerCanvasBitmap: Bitmap = Bitmap.createBitmap(LABELER_EDGE, LABELER_EDGE, Bitmap.Config.ARGB_8888)
    val labelerCanvas = Canvas(labelerCanvasBitmap)
    val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    val labelDst = Rect()

    fun prepareLabelerInput(bitmap: Bitmap): Bitmap {
        val srcW = bitmap.width.coerceAtLeast(1)
        val srcH = bitmap.height.coerceAtLeast(1)
        if (srcW == LABELER_EDGE && srcH == LABELER_EDGE) return bitmap
        val scale = minOf(LABELER_EDGE.toFloat() / srcW, LABELER_EDGE.toFloat() / srcH)
        val drawW = (srcW * scale).toInt().coerceIn(1, LABELER_EDGE)
        val drawH = (srcH * scale).toInt().coerceIn(1, LABELER_EDGE)
        val left = (LABELER_EDGE - drawW) / 2
        val top = (LABELER_EDGE - drawH) / 2
        labelerCanvasBitmap.eraseColor(NEUTRAL_GRAY)
        labelDst.set(left, top, left + drawW, top + drawH)
        labelerCanvas.drawBitmap(bitmap, null, labelDst, filterPaint)
        return labelerCanvasBitmap
    }

    fun recycle() {
        if (!labelerCanvasBitmap.isRecycled) labelerCanvasBitmap.recycle()
    }

    companion object {
        const val LABELER_EDGE = 320
        val NEUTRAL_GRAY = Color.rgb(128, 128, 128)
    }
}

private class MetricsScratch {
    val scaled160: Bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(scaled160)
    val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    val dst160 = Rect(0, 0, 160, 160)
    val pixels = IntArray(160 * 160)
}

private val metricsThreadScratch = object : ThreadLocal<MetricsScratch>() {
    override fun initialValue(): MetricsScratch = MetricsScratch()
}

internal fun memoryImageMetrics(bitmap: Bitmap): MemoryImageMetrics {
    val scratch = metricsThreadScratch.get() ?: MetricsScratch().also { metricsThreadScratch.set(it) }
    val buf = scratch.pixels
    if (bitmap.width == 160 && bitmap.height == 160) {
        bitmap.getPixels(buf, 0, 160, 0, 0, 160, 160)
    } else {
        scratch.canvas.drawBitmap(bitmap, null, scratch.dst160, scratch.filterPaint)
        scratch.scaled160.getPixels(buf, 0, 160, 0, 0, 160, 160)
    }

    var sumLuma = 0L
    for (i in 0 until 160 * 160) {
        val c = buf[i]
        val l = (((c ushr 16) and 0xFF) * 77 + ((c ushr 8) and 0xFF) * 150 + (c and 0xFF) * 29) ushr 8
        buf[i] = l
        sumLuma += l
    }
    val n = 160.0 * 160.0
    val mean = sumLuma / n
    var sumSqDiff = 0.0
    for (i in 0 until 160 * 160) {
        val d = buf[i] - mean
        sumSqDiff += d * d
    }
    val contrast = sqrt(sumSqDiff / n)

    var edgeEnergy = 0.0
    for (y in 1 until 159) {
        val row = y * 160
        for (x in 1 until 159) {
            val i = row + x
            val laplacian = buf[i - 1] + buf[i + 1] + buf[i - 160] + buf[i + 160] - 4 * buf[i]
            edgeEnergy += laplacian.toDouble() * laplacian
        }
    }
    edgeEnergy /= 158.0 * 158.0

    // Compute 9x8 dHash directly by block-averaging the 160x160 luma grid, avoiding a second
    // scaled bitmap allocation and 128 JNI getPixel calls.
    var hash = 0L
    val grid = IntArray(9)
    for (gy in 0 until 8) {
        val yStart = (gy * 160) / 8
        val yEnd = ((gy + 1) * 160) / 8
        for (gx in 0 until 9) {
            val xStart = (gx * 160) / 9
            val xEnd = ((gx + 1) * 160) / 9
            var blockSum = 0
            var count = 0
            for (y in yStart until yEnd) {
                val base = y * 160
                for (x in xStart until xEnd) {
                    blockSum += buf[base + x]
                    count++
                }
            }
            grid[gx] = blockSum / count
        }
        val rowShift = gy * 8
        for (gx in 0 until 8) {
            if (grid[gx] > grid[gx + 1]) hash = hash or (1L shl (rowShift + gx))
        }
    }

    val quality = if (mean < 18.0 || mean > 244.0 || contrast < 15.0 || edgeEnergy < 16.0) {
        0f
    } else {
        (contrast / 70.0 + sqrt(edgeEnergy) / 100.0).toFloat().coerceIn(0f, 1f)
    }
    return MemoryImageMetrics(quality, hash)
}
