package com.example.nativegallery.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import com.example.nativegallery.model.MediaItem
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.Executor
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

@Immutable
data class DocumentPhotoMatch(
    val mediaItem: MediaItem,
    val category: DocumentPhotoCategory,
    val recognizedText: String,
    val lineCount: Int
)

@Immutable
data class DocumentPhotoScanProgress(
    val matches: List<DocumentPhotoMatch>,
    val scannedCount: Int,
    val totalCount: Int,
    val scanning: Boolean,
    val initial: Boolean = false
)

class DocumentPhotoRepository(context: Context) {
    private val scanMutex = Mutex()
    private val appContext = context.applicationContext
    private val categoryCorrections = appContext.getSharedPreferences("document_category_corrections", Context.MODE_PRIVATE)

    internal fun applyCategoryCorrections(matches: List<DocumentPhotoMatch>): List<DocumentPhotoMatch> = matches.map { match ->
        val saved = categoryCorrections.getString(match.mediaItem.id, null)
        val category = DocumentPhotoCategory.entries.firstOrNull { it.name == saved }
        if (category == null || category == match.category) match else match.copy(category = category)
    }

    suspend fun setCategory(mediaId: String, category: DocumentPhotoCategory) = withContext(kotlinx.coroutines.Dispatchers.IO) {
        check(categoryCorrections.edit().putString(mediaId, category.name).commit()) { "Category could not be saved" }
    }
    private val resolver = appContext.contentResolver
    private val database = DocumentPhotoIndexDatabase(appContext)
    private val legacyIndexPreferences = appContext.getSharedPreferences(
        LEGACY_INDEX_PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )
    private val migrationPreferences = appContext.getSharedPreferences(
        MIGRATION_PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    suspend fun scan(
        mediaItems: List<MediaItem>,
        forceRescan: Boolean = false,
        onProgress: (DocumentPhotoScanProgress) -> Unit
    ) = scanMutex.withLock {
        withContext(PhotoAnalysisWork.dispatcher) {
            migrateLegacyStorage()
            val photos = mediaItems
                .asSequence()
                .filterNot { it.isVideo }
                .distinctBy { it.id }
                .sortedByDescending { it.sortTimestampMillis }
                .toList()
            val validIds = photos.mapTo(mutableSetOf()) { it.id }
            val recordsById = database.loadAll()
            database.remove(recordsById.keys - validIds)

            val matches = mutableListOf<DocumentPhotoMatch>()
            val pending = mutableListOf<MediaItem>()
            val upgradedRecords = mutableListOf<StoredDocumentPhotoRecord>()
            var scannedCount = 0

            photos.forEach { item ->
                val record = recordsById[item.id]
                val expectedFingerprint = fingerprint(item)
                val usableRecord = when {
                    record == null -> null
                    record.sourceModifiedMillis != null && record.sourceModifiedMillis != item.dateModifiedMillis -> null
                    forceRescan && record.category == null -> null
                    record.fingerprint == expectedFingerprint -> record
                    hasSameDocumentPhotoSource(record.fingerprint, expectedFingerprint) -> {
                        if (record.category != null || record.recognizedText.isNotBlank()) {
                            record.upgradeClassifierPolicy(expectedFingerprint, item.title).also(upgradedRecords::add)
                        } else {
                            // Version upgrade: re-check previously skipped items with the updated prefilter/classifier.
                            null
                        }
                    }
                    else -> null
                }
                if (usableRecord != null) {
                    // Add revision metadata to older indexes without discarding their OCR results.
                    if (usableRecord.sourceModifiedMillis == null) {
                        upgradedRecords += usableRecord.copy(sourceModifiedMillis = item.dateModifiedMillis)
                    }
                    scannedCount += 1
                    usableRecord.category?.takeIf { !isScreenshotMedia(item) || documentCategoryAllowedInScreenshot(it) }?.let { category ->
                        matches += DocumentPhotoMatch(
                            mediaItem = item,
                            category = category,
                            recognizedText = usableRecord.recognizedText,
                            lineCount = usableRecord.lineCount
                        )
                    }
                } else {
                    pending += item
                }
            }
            database.upsert(upgradedRecords)
            matches.sortByDescending { it.mediaItem.sortTimestampMillis }
            onProgress(
                DocumentPhotoScanProgress(
                    matches = matches.toList(),
                    scannedCount = scannedCount,
                    totalCount = photos.size,
                    scanning = pending.isNotEmpty(),
                    initial = true
                )
            )
            if (pending.isEmpty()) return@withContext

            val recognizers = if (pending.any(::isDocumentPhotoAnalysisCandidate)) {
                List(SCAN_PARALLELISM) {
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                }
            } else {
                emptyList()
            }
            val bufferedRecords = mutableListOf<StoredDocumentPhotoRecord>()
            var lastPublished = SystemClock.elapsedRealtime()
            var publishedMatches = matches.toList()
            var failedCount = 0
            try {
                coroutineScope {
                    val inputs = Channel<MediaItem>(SCAN_PARALLELISM)
                    val results = Channel<ScannedDocumentPhoto>(SCAN_PARALLELISM)
                    launch {
                        try {
                            pending.forEach { inputs.send(it) }
                        } finally {
                            inputs.close()
                        }
                    }
                    val workers = List(SCAN_PARALLELISM) { slot ->
                        launch(PhotoAnalysisWork.dispatcher) {
                            for (item in inputs) {
                                PhotoAnalysisWork.awaitIdle()
                                var failed = false
                                val recognized = try {
                                    if (isDocumentPhotoAnalysisCandidate(item)) {
                                        recognizePhoto(item, recognizers[slot])
                                    } else {
                                        null
                                    }
                                } catch (cancellation: CancellationException) {
                                    throw cancellation
                                } catch (_: Exception) {
                                    failed = true
                                    null
                                }
                                results.send(ScannedDocumentPhoto(item, recognized?.first, failed, recognized?.second.orEmpty()))
                            }
                        }
                    }
                    launch {
                        workers.joinAll()
                        results.close()
                    }
                    for (scanned in results) {
                        coroutineContext.ensureActive()
                        val item = scanned.mediaItem
                        val classification = scanned.classification
                        if (scanned.failed) {
                            failedCount++
                        } else {
                            bufferedRecords += StoredDocumentPhotoRecord(
                                mediaId = item.id,
                                fingerprint = fingerprint(item),
                                category = classification?.category,
                                recognizedText = scanned.recognizedText,
                                lineCount = classification?.lineCount ?: scanned.recognizedText.takeIf { it.isNotEmpty() }?.lineSequence()?.count() ?: 0,
                                sourceModifiedMillis = item.dateModifiedMillis
                            )
                        }
                        if (bufferedRecords.size >= DATABASE_WRITE_BATCH_SIZE) {
                            database.upsert(bufferedRecords)
                            bufferedRecords.clear()
                        }

                        if (classification != null) {
                            matches += DocumentPhotoMatch(
                                mediaItem = item,
                                category = classification.category,
                                recognizedText = classification.recognizedText,
                                lineCount = classification.lineCount
                            )
                        }
                        scannedCount += 1
                        val shouldPublishMatches = scannedCount == photos.size ||
                            SystemClock.elapsedRealtime() - lastPublished >= 100L ||
                            (classification != null && matches.size == 1)
                        if (shouldPublishMatches) {
                            lastPublished = SystemClock.elapsedRealtime()
                            matches.sortByDescending { it.mediaItem.sortTimestampMillis }
                            publishedMatches = matches.toList()
                        }
                        onProgress(DocumentPhotoScanProgress(publishedMatches, scannedCount, photos.size, scannedCount < photos.size))
                    }
                }
            } finally {
                withContext(NonCancellable) { database.upsert(bufferedRecords) }
                recognizers.forEach { it.close() }
            }
            check(failedCount == 0) { "$failedCount photos were unavailable; retry to check them." }
        }
    }

    suspend fun invalidate(mediaIds: Collection<String>) = scanMutex.withLock {
        withContext(PhotoAnalysisWork.dispatcher) {
            database.remove(mediaIds.toSet())
        }
    }

    internal fun close() = database.close()

    internal fun indexedIds(mediaItems: List<MediaItem>, pruneOrphans: Boolean = false): Set<String> =
        synchronized(dbLock) {
            migrateLegacyStorage()
            val photos = mediaItems
                .asSequence()
                .filterNot { it.isVideo }
                .distinctBy { it.id }
                .toList()
            val headers = database.loadHeaders()
            if (pruneOrphans) {
                val validIds = photos.mapTo(hashSetOf()) { it.id }
                database.remove(headers.keys - validIds)
            }
            val upgradeCandidates = mutableMapOf<String, String>()
            val indexed = hashSetOf<String>()
            val sourceOnlyUpgrades = mutableListOf<Pair<String, Long?>>()
            for (item in photos) {
                val header = headers[item.id] ?: continue
                val expected = fingerprint(item)
                when {
                    header.sourceModifiedMillis != null && header.sourceModifiedMillis != item.dateModifiedMillis -> Unit
                    header.fingerprint == expected -> {
                        if (header.sourceModifiedMillis == null) {
                            sourceOnlyUpgrades += item.id to item.dateModifiedMillis
                        }
                        indexed += item.id
                    }
                    hasSameDocumentPhotoSource(header.fingerprint, expected) -> {
                        upgradeCandidates[item.id] = expected
                        indexed += item.id
                    }
                }
            }
            if (sourceOnlyUpgrades.isNotEmpty()) {
                database.updateSourceModified(sourceOnlyUpgrades)
            }
            if (upgradeCandidates.isNotEmpty()) {
                val toUpgrade = database.loadByIds(upgradeCandidates.keys)
                val byId = photos.associateBy { it.id }
                val upgraded = toUpgrade.mapNotNull { (id, record) ->
                    val expected = upgradeCandidates[id] ?: return@mapNotNull null
                    val next = record.upgradeClassifierPolicy(expected)
                    if (next.sourceModifiedMillis == null) {
                        next.copy(sourceModifiedMillis = byId[id]?.dateModifiedMillis)
                    } else {
                        next
                    }
                }
                database.upsert(upgraded)
            }
            indexed
        }

    internal fun cachedProgressSync(mediaItems: List<MediaItem>): DocumentPhotoScanProgress =
        synchronized(dbLock) {
            migrateLegacyStorage()
            val photos = mediaItems
                .asSequence()
                .filterNot { it.isVideo }
                .distinctBy { it.id }
                .sortedByDescending { it.sortTimestampMillis }
                .toList()
            val recordsById = database.loadAll()
            val matches = mutableListOf<DocumentPhotoMatch>()
            var scannedCount = 0
            photos.forEach { item ->
                val record = recordsById[item.id] ?: return@forEach
                val expected = fingerprint(item)
                val usable = when {
                    record.sourceModifiedMillis != null && record.sourceModifiedMillis != item.dateModifiedMillis -> null
                    record.fingerprint == expected -> record
                    hasSameDocumentPhotoSource(record.fingerprint, expected) -> record.upgradeClassifierPolicy(expected, item.title)
                    else -> null
                } ?: return@forEach
                scannedCount += 1
                usable.category?.takeIf { !isScreenshotMedia(item) || documentCategoryAllowedInScreenshot(it) }?.let { category ->
                    matches += DocumentPhotoMatch(
                        mediaItem = item,
                        category = category,
                        recognizedText = usable.recognizedText,
                        lineCount = usable.lineCount
                    )
                }
            }
            matches.sortByDescending { it.mediaItem.sortTimestampMillis }
            DocumentPhotoScanProgress(
                matches = matches,
                scannedCount = scannedCount,
                totalCount = photos.size,
                scanning = scannedCount < photos.size,
                initial = true
            )
        }

    /** Read existing OCR, including unclassified text, without opening images or starting ML Kit. */
    internal fun cachedSearchText(mediaItems: List<MediaItem>): Map<String, String> = synchronized(dbLock) {
        migrateLegacyStorage()
        val records = database.loadAll()
        mediaItems.asSequence().filterNot { it.isVideo }.mapNotNull { item ->
            val record = records[item.id] ?: return@mapNotNull null
            if (record.sourceModifiedMillis != null && record.sourceModifiedMillis != item.dateModifiedMillis) return@mapNotNull null
            val expected = fingerprint(item)
            if (record.fingerprint != expected && !hasSameDocumentPhotoSource(record.fingerprint, expected)) return@mapNotNull null
            record.recognizedText.takeIf { it.isNotBlank() }?.let { item.id to it }
        }.toMap()
    }

    internal fun recordSinglePassBatch(results: List<Pair<MediaItem, LocalTextResult?>>) {
        if (results.isEmpty()) return
        val records = results.map { (item, text) ->
            val classification = if (isDocumentPhotoAnalysisCandidate(item) && text != null && text.text.isNotEmpty()) {
                classifyDocumentPhoto(
                    text = text.text,
                    lineCount = text.lines.size,
                    blockCount = text.blockCount,
                    fileName = item.title
                )?.takeIf { !isScreenshotMedia(item) || documentCategoryAllowedInScreenshot(it.category) }
            } else {
                null
            }
            StoredDocumentPhotoRecord(
                mediaId = item.id,
                fingerprint = fingerprint(item),
                category = classification?.category,
                recognizedText = text?.text?.take(12_000).orEmpty(),
                lineCount = text?.lines?.size ?: 0,
                sourceModifiedMillis = item.dateModifiedMillis
            )
        }
        synchronized(dbLock) {
            database.upsert(records)
        }
    }

    private suspend fun recognizePhoto(
        item: MediaItem,
        recognizer: TextRecognizer
    ): Pair<DocumentPhotoClassification?, String> {
        val bitmap = loadAnalysisBitmap(item) ?: error("Photo unavailable")
        return try {
            if (!hasDocumentFilenameHint(item) && !DocumentTextPrefilter.mightContainDocumentText(bitmap)) {
                return null to ""
            }
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
            classifyDocumentPhoto(
                text = result.text,
                lineCount = result.textBlocks.sumOf { it.lines.size },
                blockCount = result.textBlocks.size,
                fileName = item.title
            )?.takeIf { !isScreenshotMedia(item) || documentCategoryAllowedInScreenshot(it.category) } to result.text.take(12_000)
        } finally {
            bitmap.recycle()
        }
    }

    private fun loadAnalysisBitmap(item: MediaItem): Bitmap? {
        item.imageRes?.let { resourceId ->
            return BitmapFactory.decodeResource(appContext.resources, resourceId)
        }
        val uri = item.contentUri ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            loadSystemThumbnail(uri)?.let { return it }
        }
        return decodeSampledBitmap(resolver, uri, MAX_ANALYSIS_EDGE)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun loadSystemThumbnail(uri: android.net.Uri): Bitmap? = runCatching {
        val thumb = resolver.loadThumbnail(uri, Size(MAX_ANALYSIS_EDGE, MAX_ANALYSIS_EDGE), null)
        if (thumb.config == Bitmap.Config.HARDWARE) {
            val copy = thumb.copy(Bitmap.Config.ARGB_8888, false)
            thumb.recycle()
            copy
        } else {
            thumb
        }
    }.getOrNull()

    private fun migrateLegacyStorage() {
        if (!migrationPreferences.getBoolean(LEGACY_INDEX_MIGRATION_KEY, false)) {
            val records = legacyIndexPreferences.all.mapNotNull { (key, value) ->
                if (!key.startsWith(LEGACY_RECORD_PREFIX)) return@mapNotNull null
                val encoded = value as? String ?: return@mapNotNull null
                runCatching {
                    val json = JSONObject(encoded)
                    StoredDocumentPhotoRecord(
                        mediaId = key.removePrefix(LEGACY_RECORD_PREFIX),
                        fingerprint = json.getString("fingerprint"),
                        category = json.optString("category")
                            .takeIf { it.isNotBlank() }
                            ?.let(DocumentPhotoCategory::valueOf),
                        recognizedText = json.optString("text"),
                        lineCount = json.optInt("lineCount")
                    )
                }.getOrNull()
            }
            database.upsert(records)
            legacyIndexPreferences.edit().clear().apply()
            migrationPreferences.edit()
                .putBoolean(LEGACY_INDEX_MIGRATION_KEY, true)
                .apply()
        }

        if (!migrationPreferences.getBoolean(LEGACY_FILE_BROWSER_REMOVAL_KEY, false)) {
            resolver.persistedUriPermissions.forEach { permission ->
                if (permission.isReadPermission) {
                    runCatching {
                        resolver.releasePersistableUriPermission(
                            permission.uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
            }
            appContext.getSharedPreferences(
                LEGACY_FILE_BROWSER_PREFERENCES_NAME,
                Context.MODE_PRIVATE
            ).edit().clear().apply()
            migrationPreferences.edit()
                .putBoolean(LEGACY_FILE_BROWSER_REMOVAL_KEY, true)
                .apply()
        }
    }

    private fun fingerprint(item: MediaItem): String = buildString(96) {
        append(CLASSIFIER_VERSION).append('|')
        append(item.id).append('|')
        append(item.contentUri?.toString().orEmpty()).append('|')
        append(item.sortTimestampMillis).append('|')
        append(item.fileSizeBytes ?: 0L).append('|')
        append(item.width ?: 0).append('|')
        append(item.height ?: 0).append('|')
        append(item.mimeType.orEmpty())
    }

    private companion object {
        const val LEGACY_INDEX_PREFERENCES_NAME = "native_gallery_document_photos"
        const val LEGACY_FILE_BROWSER_PREFERENCES_NAME = "native_gallery_documents"
        const val MIGRATION_PREFERENCES_NAME = "native_gallery_document_photo_migrations"
        const val LEGACY_RECORD_PREFIX = "record_"
        const val LEGACY_INDEX_MIGRATION_KEY = "sqlite_index_migrated"
        const val LEGACY_FILE_BROWSER_REMOVAL_KEY = "file_browser_removed"
        const val CLASSIFIER_VERSION = 7
        const val MAX_ANALYSIS_EDGE = 1600
        const val SCAN_PARALLELISM = 4
        const val DATABASE_WRITE_BATCH_SIZE = 64
        val dbLock = Any()
    }
}

private val DOCUMENT_FILENAME_HINTS = arrayOf(
    "doc", "scan", "receipt", "invoice", "bill", "ticket", "form", "tax",
    "passport", "license", "licence", "card", "note", "contract", "statement",
    "prescription", "menu", "cert", "letter", "bank", "cheque", "check",
    "cnic", "aadhaar", "aadhar", "slip", "memo", "pdf", "camscanner", "lens",
    "whatsapp documents", "marksheet", "syllabus", "voucher", "challan", "scanner", "idcard", "id_card"
)

internal fun hasDocumentFilenameHint(item: MediaItem): Boolean {
    val rel = item.relativePath
    val title = item.title
    if (EMPLOYMENT_FILENAME_HINT.containsMatchIn(title) || (rel != null && EMPLOYMENT_FILENAME_HINT.containsMatchIn(rel))) return true
    for (hint in DOCUMENT_FILENAME_HINTS) {
        if ((rel != null && rel.contains(hint, ignoreCase = true)) ||
            title.contains(hint, ignoreCase = true)
        ) {
            return true
        }
    }
    return false
}

private val EMPLOYMENT_FILENAME_HINT = Regex("(?:^|[\\W_])(?:cv|resume|résumé|job|jobs|vacancy|hiring)(?:$|[\\W_])", RegexOption.IGNORE_CASE)

private data class DocumentHeaderRow(
    val fingerprint: String,
    val sourceModifiedMillis: Long?
)

private data class StoredDocumentPhotoRecord(
    val mediaId: String,
    val fingerprint: String,
    val category: DocumentPhotoCategory?,
    val recognizedText: String,
    val lineCount: Int,
    val sourceModifiedMillis: Long? = null
)

private fun StoredDocumentPhotoRecord.upgradeClassifierPolicy(
    expectedFingerprint: String,
    fileName: String? = null
): StoredDocumentPhotoRecord {
    if (recognizedText.isBlank()) {
        return copy(fingerprint = expectedFingerprint)
    }
    val reclassified = classifyDocumentPhoto(
        text = recognizedText,
        lineCount = lineCount,
        // Version 2 did not persist block geometry. A positive cached record had already
        // passed OCR structure checks, so two blocks is a conservative migration value.
        blockCount = 2,
        fileName = fileName
    )
    return copy(
        fingerprint = expectedFingerprint,
        category = reclassified?.category,
        recognizedText = recognizedText,
        lineCount = reclassified?.lineCount ?: lineCount
    )
}

internal fun hasSameDocumentPhotoSource(
    storedFingerprint: String,
    expectedFingerprint: String
): Boolean {
    val storedSeparator = storedFingerprint.indexOf('|')
    val expectedSeparator = expectedFingerprint.indexOf('|')
    if (storedSeparator < 0 || expectedSeparator < 0) return false
    return storedFingerprint.substring(storedSeparator + 1) ==
        expectedFingerprint.substring(expectedSeparator + 1)
}

internal fun isDocumentPhotoAnalysisCandidate(item: MediaItem): Boolean {
    if (item.isVideo) return false
    val mimeType = item.mimeType
    if (mimeType != null && (mimeType.equals("image/gif", ignoreCase = true) ||
            mimeType.equals("image/vnd.wap.wbmp", ignoreCase = true))
    ) {
        return false
    }
    if (item.fileSizeBytes?.let { it in 1 until MIN_ANALYSIS_FILE_BYTES } == true) return false

    val width = item.width ?: return true
    val height = item.height ?: return true
    if (width <= 0 || height <= 0) return true
    val shortEdge = minOf(width, height)
    val longEdge = maxOf(width, height)
    if (shortEdge < MIN_ANALYSIS_SHORT_EDGE || longEdge < MIN_ANALYSIS_LONG_EDGE) return false
    return longEdge.toFloat() / shortEdge.toFloat() <= MAX_ANALYSIS_ASPECT_RATIO
}

private const val MIN_ANALYSIS_FILE_BYTES = 4L * 1024L
private const val MIN_ANALYSIS_SHORT_EDGE = 240
private const val MIN_ANALYSIS_LONG_EDGE = 480
private const val MAX_ANALYSIS_ASPECT_RATIO = 6f

private class DocumentPhotoIndexDatabase(
    context: Context
) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(database: SQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                media_id TEXT PRIMARY KEY NOT NULL,
                fingerprint TEXT NOT NULL,
                category TEXT NOT NULL,
                recognized_text TEXT NOT NULL,
                line_count INTEGER NOT NULL,
                source_modified INTEGER
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(
        database: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int
    ) {
        if (oldVersion < 2) database.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN source_modified INTEGER")
    }

    fun loadHeaders(): Map<String, DocumentHeaderRow> = synchronized(dbLock) {
        val headers = HashMap<String, DocumentHeaderRow>()
        readableDatabase.query(
            TABLE_NAME,
            arrayOf("media_id", "fingerprint", "source_modified"),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                headers[cursor.getString(0)] = DocumentHeaderRow(
                    fingerprint = cursor.getString(1),
                    sourceModifiedMillis = if (cursor.isNull(2)) null else cursor.getLong(2)
                )
            }
        }
        headers
    }

    fun loadByIds(ids: Set<String>): Map<String, StoredDocumentPhotoRecord> = synchronized(dbLock) {
        if (ids.isEmpty()) return emptyMap()
        val categoriesByName = DocumentPhotoCategory.entries.associateBy { it.name }
        val records = HashMap<String, StoredDocumentPhotoRecord>(ids.size)
        for (chunk in ids.chunked(200)) {
            val placeholders = chunk.joinToString(",") { "?" }
            readableDatabase.query(
                TABLE_NAME,
                COLUMNS,
                "media_id IN ($placeholders)",
                chunk.toTypedArray(),
                null,
                null,
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val categoryName = cursor.getString(2)
                    val record = StoredDocumentPhotoRecord(
                        mediaId = cursor.getString(0),
                        fingerprint = cursor.getString(1),
                        category = if (categoryName.isEmpty()) null else categoriesByName[categoryName],
                        recognizedText = cursor.getString(3),
                        lineCount = cursor.getInt(4),
                        sourceModifiedMillis = if (cursor.isNull(5)) null else cursor.getLong(5)
                    )
                    records[record.mediaId] = record
                }
            }
        }
        records
    }

    fun loadAll(): Map<String, StoredDocumentPhotoRecord> = synchronized(dbLock) {
        val records = LinkedHashMap<String, StoredDocumentPhotoRecord>()
        val categoriesByName = DocumentPhotoCategory.entries.associateBy { it.name }
        readableDatabase.query(
            TABLE_NAME,
            COLUMNS,
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val categoryName = cursor.getString(2)
                val record = StoredDocumentPhotoRecord(
                    mediaId = cursor.getString(0),
                    fingerprint = cursor.getString(1),
                    category = if (categoryName.isEmpty()) null else categoriesByName[categoryName],
                    recognizedText = cursor.getString(3),
                    lineCount = cursor.getInt(4),
                    sourceModifiedMillis = if (cursor.isNull(5)) null else cursor.getLong(5)
                )
                records[record.mediaId] = record
            }
        }
        records
    }

    fun updateSourceModified(entries: List<Pair<String, Long?>>) {
        if (entries.isEmpty()) return
        synchronized(dbLock) {
            val database = writableDatabase
            database.beginTransactionNonExclusive()
            try {
                val stmt = database.compileStatement("UPDATE $TABLE_NAME SET source_modified = ? WHERE media_id = ?")
                try {
                    for ((id, modified) in entries) {
                        if (modified != null) stmt.bindLong(1, modified) else stmt.bindNull(1)
                        stmt.bindString(2, id)
                        stmt.executeUpdateDelete()
                    }
                } finally {
                    stmt.close()
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    fun upsert(records: Collection<StoredDocumentPhotoRecord>) {
        if (records.isEmpty()) return
        synchronized(dbLock) {
            val database = writableDatabase
            database.beginTransactionNonExclusive()
            try {
                val stmt = database.compileStatement(
                    "INSERT OR REPLACE INTO $TABLE_NAME(media_id, fingerprint, category, recognized_text, line_count, source_modified) VALUES (?, ?, ?, ?, ?, ?)"
                )
                try {
                    for (record in records) {
                        stmt.bindString(1, record.mediaId)
                        stmt.bindString(2, record.fingerprint)
                        stmt.bindString(3, record.category?.name.orEmpty())
                        stmt.bindString(4, record.recognizedText)
                        stmt.bindLong(5, record.lineCount.toLong())
                        val modified = record.sourceModifiedMillis
                        if (modified != null) stmt.bindLong(6, modified) else stmt.bindNull(6)
                        stmt.executeInsert()
                    }
                } finally {
                    stmt.close()
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    fun remove(mediaIds: Set<String>) {
        if (mediaIds.isEmpty()) return
        synchronized(dbLock) {
            val database = writableDatabase
            database.beginTransactionNonExclusive()
            try {
                val stmt = database.compileStatement("DELETE FROM $TABLE_NAME WHERE media_id = ?")
                try {
                    for (mediaId in mediaIds) {
                        stmt.bindString(1, mediaId)
                        stmt.executeUpdateDelete()
                    }
                } finally {
                    stmt.close()
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    private companion object {
        val dbLock = Any()
        const val DATABASE_NAME = "document_photos.db"
        const val DATABASE_VERSION = 2
        const val TABLE_NAME = "document_photos"
        val COLUMNS = arrayOf(
            "media_id",
            "fingerprint",
            "category",
            "recognized_text",
            "line_count",
            "source_modified"
        )
    }
}

private fun decodeSampledBitmap(
    resolver: ContentResolver,
    uri: android.net.Uri,
    maxEdge: Int
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxEdge || bounds.outHeight / sampleSize > maxEdge) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return resolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    }
}

private data class ScannedDocumentPhoto(
    val mediaItem: MediaItem,
    val classification: DocumentPhotoClassification?,
    val failed: Boolean = false,
    val recognizedText: String = classification?.recognizedText.orEmpty()
)

private val documentResultExecutor = Executor { it.run() }
private suspend fun <T> Task<T>.awaitResult(): T = suspendCoroutine { continuation ->
    addOnSuccessListener(documentResultExecutor) { continuation.resume(it) }
    addOnFailureListener(documentResultExecutor) { continuation.resumeWithException(it) }
    addOnCanceledListener(documentResultExecutor) { continuation.resumeWithException(CancellationException("OCR cancelled")) }
}
