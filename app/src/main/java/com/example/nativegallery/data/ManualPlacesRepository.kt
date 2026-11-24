package com.example.nativegallery.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

internal data class ManualPlace(val id: String, val name: String, val media: List<MediaItem>) {
    fun cluster() = PlaceCluster("manual:$id", name, 0.0, 0.0, media, "Added by you", isManual = true)
}

internal fun cleanPlaceName(value: String) = value.trim().replace(Regex("\\s+"), " ").take(80)

/** User labels live in app storage. Original photos and their EXIF are never written. */
internal class ManualPlacesRepository(context: Context, private val databaseName: String = "manual_places.db") {
    private val context = context.applicationContext ?: context

    companion object {
        private val lock = Any()
        private val mutableRevision = MutableStateFlow(0L)
        val revision = mutableRevision.asStateFlow()
    }

    suspend fun load(media: List<MediaItem>): List<ManualPlace> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val allowed = media.filterNot { it.isVideo }.associateBy { it.id }
            Database(context, databaseName).use { helper ->
                val names = linkedMapOf<String, String>()
                val photos = hashMapOf<String, MutableList<MediaItem>>()
                helper.readableDatabase.rawQuery(
                    "SELECT p.id,p.name,t.media_id,t.uri FROM places p JOIN tags t ON t.place_id=p.id ORDER BY p.name COLLATE NOCASE", null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val item = allowed[cursor.getString(2)] ?: continue
                        if (item.contentUri?.toString().orEmpty() != cursor.getString(3)) continue
                        val id = cursor.getString(0)
                        names[id] = cursor.getString(1)
                        photos.getOrPut(id) { mutableListOf() }.add(item)
                    }
                }
                names.map { (id, name) -> ManualPlace(id, name, photos.getValue(id).sortedByDescending { it.sortTimestampMillis }) }
            }
        }
    }

    suspend fun save(id: String?, name: String, selected: List<MediaItem>, availableMedia: List<MediaItem>? = null): String = withContext(Dispatchers.IO) {
        val label = cleanPlaceName(name)
        require(label.isNotEmpty()) { "Enter a place name." }
        val photos = selected.filterNot { it.isVideo }.distinctBy { it.id }
        require(photos.isNotEmpty()) { "Select at least one photo." }
        synchronized(lock) {
            Database(context, databaseName).use { helper ->
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    val normalized = label.lowercase(Locale.ROOT)
                    val existing = db.rawQuery("SELECT id FROM places WHERE normalized_name=?", arrayOf(normalized)).use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                    require(id == null || existing == null || existing == id) { "A place with that name already exists." }
                    val placeId = id ?: existing ?: UUID.randomUUID().toString()
                    val values = ContentValues().apply { put("name", label); put("normalized_name", normalized) }
                    if (db.update("places", values, "id=?", arrayOf(placeId)) == 0) {
                        values.put("id", placeId)
                        db.insertOrThrow("places", null, values)
                    }
                    if (id != null) {
                        if (availableMedia == null) db.delete("tags", "place_id=?", arrayOf(placeId))
                        else {
                            val editable = availableMedia.associateBy { it.id }
                            val removals = mutableListOf<String>()
                            db.rawQuery("SELECT media_id,uri FROM tags WHERE place_id=?", arrayOf(placeId)).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val mediaId = cursor.getString(0)
                                    if (editable[mediaId]?.contentUri?.toString().orEmpty() == cursor.getString(1) && mediaId in editable) removals += mediaId
                                }
                            }
                            removals.forEach { db.delete("tags", "place_id=? AND media_id=?", arrayOf(placeId,it)) }
                        }
                    }
                    val statement = db.compileStatement("INSERT OR REPLACE INTO tags(media_id,place_id,uri) VALUES(?,?,?)")
                    statement.use { write -> photos.forEach { item ->
                        write.clearBindings(); write.bindString(1, item.id); write.bindString(2, placeId)
                        write.bindString(3, item.contentUri?.toString().orEmpty()); write.executeInsert()
                    } }
                    db.setTransactionSuccessful()
                    mutableRevision.value++
                    placeId
                } finally { db.endTransaction() }
            }
        }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            Database(context, databaseName).use { helper ->
                helper.writableDatabase.delete("places", "id=?", arrayOf(id))
                mutableRevision.value++
            }
        }
    }

    private class Database(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE places(id TEXT PRIMARY KEY,name TEXT NOT NULL,normalized_name TEXT NOT NULL UNIQUE)")
            db.execSQL("CREATE TABLE tags(media_id TEXT PRIMARY KEY,place_id TEXT NOT NULL REFERENCES places(id) ON DELETE CASCADE,uri TEXT NOT NULL)")
            db.execSQL("CREATE INDEX tags_place ON tags(place_id)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
