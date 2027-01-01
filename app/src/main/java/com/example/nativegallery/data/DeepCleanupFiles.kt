package com.example.nativegallery.data

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class CleanupDocument(
    val uri: Uri,
    val name: String,
    val folder: String,
    val mimeType: String,
    val bytes: Long?,
    val canDelete: Boolean
)

internal data class CleanupScan(val files: List<CleanupDocument>, val inaccessible: Int)
internal data class CleanupRemoval(val removed: Set<Uri>, val failed: Int)

internal class DeepCleanupFiles(private val resolver: ContentResolver) {
    suspend fun scan(tree: Uri?, pickedFiles: List<Uri>): CleanupScan = withContext(Dispatchers.IO) {
        val found = mutableListOf<CleanupDocument>()
        var inaccessible = 0
        if (tree != null) {
            val folders = ArrayDeque<Pair<String, String>>()
            val seen = mutableSetOf<String>()
            folders.addLast(DocumentsContract.getTreeDocumentId(tree) to "")
            while (folders.isNotEmpty()) {
                ensureActive()
                val (id, path) = folders.removeFirst()
                if (!seen.add(id)) continue
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
                val readable = safely {
                    resolver.query(children, columns, null, null, null)?.use { rows ->
                        while (rows.moveToNext()) {
                            ensureActive()
                            val childId = rows.getString(0) ?: continue
                            val name = rows.getString(1) ?: "Unnamed file"
                            if (rows.getString(2) == Document.MIME_TYPE_DIR) {
                                folders.addLast(childId to if (path.isEmpty()) name else "$path/$name")
                            } else {
                                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, childId)
                                found.add(rows.document(uri, path))
                            }
                        }
                        true
                    }
                }
                if (readable != true) inaccessible++
            }
        } else {
            pickedFiles.distinct().forEach { uri ->
                ensureActive()
                val file = safely {
                    resolver.query(uri, columns, null, null, null)?.use { row ->
                        if (row.moveToFirst() && row.getString(2) != Document.MIME_TYPE_DIR) row.document(uri, "") else null
                    }
                }
                if (file != null) found.add(file) else inaccessible++
            }
        }
        CleanupScan(found.distinctBy(CleanupDocument::uri).sortedByDescending { it.bytes ?: -1L }, inaccessible)
    }

    suspend fun remove(files: List<CleanupDocument>): CleanupRemoval = withContext(Dispatchers.IO) {
        val removed = mutableSetOf<Uri>()
        files.distinctBy(CleanupDocument::uri).forEach { file ->
            ensureActive()
            if (file.canDelete && safely { DocumentsContract.deleteDocument(resolver, file.uri) } == true) {
                removed.add(file.uri)
            }
        }
        CleanupRemoval(removed, files.size - removed.size)
    }

    private fun Cursor.document(uri: Uri, folder: String): CleanupDocument = CleanupDocument(
        uri = uri,
        name = getString(1) ?: "Unnamed file",
        folder = folder,
        mimeType = getString(2).orEmpty(),
        bytes = if (isNull(3)) null else getLong(3).takeIf { it >= 0L },
        canDelete = getLong(4) and Document.FLAG_SUPPORTS_DELETE.toLong() != 0L
    )

    private inline fun <T> safely(block: () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_FLAGS)
    }
}
