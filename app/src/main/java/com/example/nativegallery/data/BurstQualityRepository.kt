package com.example.nativegallery.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal data class BurstSuggestion(val mediaId: String, val quality: BurstPhotoQuality)

internal class BurstQualityRepository(context: Context, private val databaseName: String = "burst_quality.db") {
    private val context = context.applicationContext ?: context

    companion object { private val lock = Any() }

    private fun revision(item: MediaItem) = "${item.id}|${item.contentUri}|${item.dateModifiedMillis}|${item.fileSizeBytes}|${item.width}|${item.height}"

    suspend fun suggest(media: List<MediaItem>, awaitPermit: suspend () -> Unit = {}, progress: (Int, Int) -> Unit = { _, _ -> }): BurstSuggestion? = withContext(Dispatchers.IO) {
        val photos = media.filterNot { it.isVideo }.distinctBy { it.id }
        val cached = synchronized(lock) {
            Database(context, databaseName).use { helper ->
                val result = hashMapOf<String, BurstPhotoQuality>()
                helper.readableDatabase.rawQuery("SELECT revision,sharpness,exposure,score FROM quality", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val quality = BurstPhotoQuality(cursor.getFloat(1), cursor.getFloat(2), cursor.getFloat(3))
                        if (quality.score.isFinite()) result[cursor.getString(0)] = quality
                    }
                }
                result
            }
        }
        var best: BurstSuggestion? = null
        val writes = mutableListOf<Pair<String, BurstPhotoQuality>>()
        try {
            photos.forEachIndexed { index, item ->
                coroutineContext.ensureActive()
                val key = revision(item)
                val quality = cached[key] ?: item.contentUri?.let { uri ->
                    // One bounded decode at a time, and yield while the user is touching or scrolling.
                    awaitPermit()
                    var bitmap: Bitmap? = null
                    try {
                        bitmap = decodeUsefulPhoto(context, uri, 320)
                        val pixels = IntArray(bitmap.width * bitmap.height)
                        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                        burstPhotoQuality(pixels, bitmap.width, bitmap.height).also { writes += key to it }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                    finally { bitmap?.recycle() }
                }
                if (quality != null && (best == null || quality.score > requireNotNull(best).quality.score)) best = BurstSuggestion(item.id, quality)
                if (index % 8 == 0 || index == photos.lastIndex) progress(index + 1, photos.size)
            }
            best
        } finally {
            // Only scalar metrics are stored. There are no persistent preview bitmaps or new models.
            if (writes.isNotEmpty()) synchronized(lock) {
                Database(context, databaseName).use { helper ->
                    val db = helper.writableDatabase
                    db.beginTransaction()
                    try {
                        db.compileStatement("INSERT OR REPLACE INTO quality(revision,sharpness,exposure,score,checked_at) VALUES(?,?,?,?,?)").use { write ->
                            writes.forEach { (key, quality) ->
                                write.clearBindings(); write.bindString(1, key); write.bindDouble(2, quality.sharpness.toDouble())
                                write.bindDouble(3, quality.exposure.toDouble()); write.bindDouble(4, quality.score.toDouble())
                                write.bindLong(5, System.currentTimeMillis()); write.executeInsert()
                            }
                        }
                        db.execSQL("DELETE FROM quality WHERE revision NOT IN (SELECT revision FROM quality ORDER BY checked_at DESC LIMIT 2048)")
                        db.setTransactionSuccessful()
                    } finally { db.endTransaction() }
                }
            }
        }
    }

    private class Database(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE quality(revision TEXT PRIMARY KEY,sharpness REAL NOT NULL,exposure REAL NOT NULL,score REAL NOT NULL,checked_at INTEGER NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
