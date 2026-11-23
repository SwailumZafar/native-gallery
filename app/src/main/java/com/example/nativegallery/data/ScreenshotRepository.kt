package com.example.nativegallery.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.coroutines.coroutineContext

data class ScreenshotEntry(
    val media: MediaItem,
    val text: String = "",
    val category: ScreenshotCategory = ScreenshotCategory.Other,
    val indexed: Boolean = false,
    val pinned: Boolean = false,
    val done: Boolean = false,
    val followUp: LocalDate? = null,
    val manualCategory: ScreenshotCategory? = null
) {
    val displayCategory: ScreenshotCategory get() = manualCategory ?: category
}

class ScreenshotRepository(context: Context, databaseName: String = "useful_screenshots.db") {
    private val context = context.applicationContext
    private val database = ScreenshotDatabase(this.context, databaseName)

    suspend fun cached(media: List<MediaItem>): List<ScreenshotEntry> = withContext(Dispatchers.IO) {
        cachedSync(media)
    }

    suspend fun scan(media: List<MediaItem>, publish: (List<ScreenshotEntry>, Int, Int, Int) -> Unit) =
        withContext(PhotoAnalysisWork.dispatcher) {
            val entries = cached(media).toMutableList()
            var checked = entries.count { it.indexed }
            var failed = 0
            var lastPublished = SystemClock.elapsedRealtime()
            publish(entries.toList(), checked, entries.size, failed)
            if (checked == entries.size) return@withContext
            val writes = mutableListOf<Pair<ScreenshotEntry, String>>()
            fun flush() {
                if (writes.isEmpty()) return
                synchronized(dbLock) { database.write(writes) }
                writes.clear()
            }
            try {
                var published = entries.toList()
                scanPhotoText(entries.indices.filterNot { entries[it].indexed }, { index ->
                    decodeUsefulPhoto(context, requireNotNull(entries[index].media.contentUri), 1280)
                }) { index, result ->
                    coroutineContext.ensureActive()
                    val next = result.getOrNull()?.let { text ->
                        entries[index].copy(
                            text = text.text,
                            category = screenshotCategory(text.text),
                            indexed = true
                        )
                    }
                    if (next != null) {
                        writes += next to fingerprint(next.media)
                        entries[index] = next
                        if (writes.size >= 64) flush()
                    } else {
                        failed++
                    }
                    checked++
                    if (SystemClock.elapsedRealtime() - lastPublished >= 150 || checked == entries.size) {
                        published = entries.toList()
                        lastPublished = SystemClock.elapsedRealtime()
                    }
                    publish(published, checked, entries.size, failed)
                }
            } finally {
                withContext(NonCancellable) { flush() }
            }
            publish(entries.toList(), checked, entries.size, failed)
        }

    suspend fun annotate(entry: ScreenshotEntry) = withContext(Dispatchers.IO) {
        synchronized(dbLock) { database.annotate(entry) }
    }

    suspend fun clearIndex() = withContext(Dispatchers.IO) {
        synchronized(dbLock) {
            database.writableDatabase.execSQL("UPDATE screenshots SET fingerprint='', text='', category='Other'")
        }
    }

    fun close() = database.close()

    internal fun indexedIds(media: List<MediaItem>): Set<String> = synchronized(dbLock) {
        val fingerprints = database.readFingerprints()
        media.asSequence()
            .filter(::isScreenshotMedia)
            .filter { item -> fingerprints[item.id] == fingerprint(item) }
            .mapTo(hashSetOf()) { it.id }
    }

    internal fun cachedSync(media: List<MediaItem>): List<ScreenshotEntry> = synchronized(dbLock) {
        val records = database.read()
        val entries = media.asSequence()
            .filter(::isScreenshotMedia)
            .distinctBy { it.id }
            .sortedByDescending { it.sortTimestampMillis }
            .map { item ->
                val record = records[item.id]
                val valid = record?.fingerprint == fingerprint(item)
                ScreenshotEntry(
                    item,
                    if (valid) record.text else "",
                    if (valid) record.category else ScreenshotCategory.Other,
                    valid,
                    record?.pinned ?: false,
                    record?.done ?: false,
                    record?.followUp,
                    record?.manualCategory
                )
            }
            .toList()
        entries
    }

    internal fun recordSinglePassBatch(entries: List<Pair<MediaItem, LocalTextResult>>) {
        if (entries.isEmpty()) return
        val writes = entries.map { (item, text) ->
            ScreenshotEntry(
                media = item,
                text = text.text,
                category = screenshotCategory(text.text),
                indexed = true
            ) to fingerprint(item)
        }
        // database.write() updates OCR columns only and preserves pinned/done/followup/user_category
        // in SQLite without reading the entire multi-megabyte database into memory first.
        synchronized(dbLock) {
            database.write(writes)
        }
    }

    private fun fingerprint(item: MediaItem) =
        "${item.id}:${item.contentUri}:${item.dateModifiedMillis}:${item.fileSizeBytes}:${item.sortTimestampMillis}"

    private companion object {
        val dbLock = Any()
    }
}

private data class ScreenshotRecord(
    val fingerprint: String,
    val text: String,
    val category: ScreenshotCategory,
    val pinned: Boolean,
    val done: Boolean,
    val followUp: LocalDate?,
    val manualCategory: ScreenshotCategory?
)

private class ScreenshotDatabase(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE screenshots (" +
                "id TEXT PRIMARY KEY, " +
                "fingerprint TEXT NOT NULL DEFAULT '', " +
                "text TEXT NOT NULL DEFAULT '', " +
                "category TEXT NOT NULL DEFAULT 'Other', " +
                "pinned INTEGER NOT NULL DEFAULT 0, " +
                "done INTEGER NOT NULL DEFAULT 0, " +
                "followup TEXT, " +
                "user_category TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun readFingerprints(): HashMap<String, String> {
        val map = hashMapOf<String, String>()
        readableDatabase.query("screenshots", arrayOf("id", "fingerprint"), null, null, null, null, null)
            .use { cursor ->
                while (cursor.moveToNext()) {
                    map[cursor.getString(0)] = cursor.getString(1)
                }
            }
        return map
    }

    fun read(): Map<String, ScreenshotRecord> = buildMap {
        val categoriesByName = ScreenshotCategory.entries.associateBy { it.name }
        readableDatabase.query(
            "screenshots",
            arrayOf("id", "fingerprint", "text", "category", "pinned", "done", "followup", "user_category"),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val fingerprint = cursor.getString(1)
                val text = cursor.getString(2)
                val categoryName = cursor.getString(3)
                val pinned = cursor.getInt(4) != 0
                val done = cursor.getInt(5) != 0
                val followUpRaw = if (cursor.isNull(6)) null else cursor.getString(6)
                val manualRaw = if (cursor.isNull(7)) null else cursor.getString(7)
                put(
                    id,
                    ScreenshotRecord(
                        fingerprint = fingerprint,
                        text = text,
                        category = categoriesByName[categoryName] ?: ScreenshotCategory.Other,
                        pinned = pinned,
                        done = done,
                        followUp = followUpRaw?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                        manualCategory = manualRaw?.let { categoriesByName[it] }
                    )
                )
            }
        }
    }

    fun write(records: List<Pair<ScreenshotEntry, String>>) {
        if (records.isEmpty()) return
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val insertIgnore = db.compileStatement("INSERT OR IGNORE INTO screenshots(id) VALUES (?)")
            val updateOcr = db.compileStatement(
                "UPDATE screenshots SET fingerprint=?, text=?, category=? WHERE id=?"
            )
            try {
                for ((entry, fingerprint) in records) {
                    val id = entry.media.id
                    insertIgnore.bindString(1, id)
                    insertIgnore.executeInsert()

                    updateOcr.bindString(1, fingerprint)
                    updateOcr.bindString(2, entry.text)
                    updateOcr.bindString(3, entry.category.name)
                    updateOcr.bindString(4, id)
                    updateOcr.executeUpdateDelete()
                }
            } finally {
                insertIgnore.close()
                updateOcr.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun annotate(entry: ScreenshotEntry) {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            db.insertWithOnConflict(
                "screenshots",
                null,
                ContentValues().apply { put("id", entry.media.id) },
                SQLiteDatabase.CONFLICT_IGNORE
            )
            db.update(
                "screenshots",
                ContentValues().apply {
                    put("pinned", if (entry.pinned) 1 else 0)
                    put("done", if (entry.done) 1 else 0)
                    put("followup", entry.followUp?.toString())
                    put("user_category", entry.manualCategory?.name)
                },
                "id=?",
                arrayOf(entry.media.id)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
