package com.example.nativegallery.ui

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.MediaKind
import com.example.nativegallery.data.MediaStoreGalleryRepository
import com.example.nativegallery.data.MediaStoreWriteRepository
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

@SdkSuppress(minSdkVersion = 30)
class TrashRoundTripDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val gallery = MediaStoreGalleryRepository(context)
    private val kinds = setOf(MediaKind.Images, MediaKind.Videos)

    @Test fun compareVisibleTrashCounts() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readTrashCounts") == "true")
        val entries = gallery.loadTrashedMedia(kinds)
        val listedIds = entries.mapNotNullTo(hashSetOf()) { it.mediaItem.contentUri?.let(ContentUris::parseId) }
        var missing = 0
        val cutoff = System.currentTimeMillis() - 86_400_000L
        // Report only aggregate counts. Never log an identifier, path, or display name.
        fun count(uri: Uri) = resolver.query(uri, arrayOf("_id", "is_trashed", "is_pending", "_size", "relative_path", "date_expires", "date_modified"),
            Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }, null)
            ?.use { rows ->
                var flagged = 0
                var pending = 0
                var noSize = 0
                var hiddenPath = 0
                var recentExpiry = 0
                var recentChange = 0
                while (rows.moveToNext()) {
                    if (rows.getInt(1) == 1) flagged++
                    if (uri != MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL) &&
                        rows.getInt(1) == 1 && rows.getInt(2) == 0 && rows.getLong(3) > 0 &&
                        rows.getLong(0) !in listedIds) missing++
                    if (rows.getInt(2) == 1) pending++
                    if (rows.getLong(3) <= 0) noSize++
                    if (!com.example.nativegallery.data.MediaStoreVisibilityPolicy.shouldIncludePath(rows.getString(4))) hiddenPath++
                    if (rows.getLong(5) * 1000L >= cutoff + 30L * 86_400_000L) recentExpiry++
                    if (rows.getLong(6) * 1000L >= cutoff) recentChange++
                }
                "${rows.count} (flagged=$flagged pending=$pending missingSize=$noSize hidden=$hiddenPath recentExpiry=$recentExpiry modified=$recentChange)"
            }
        val images = count(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        val videos = count(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        val files = count(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL))
        val recent = entries.count { it.deletedAtMillis >= cutoff }
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "\nAndroid images=$images videos=$videos files=$files PhotoLane=${entries.size} recent24h=$recent missing=$missing\n")
        })
        assertEquals("Some non-pending Android trash items were hidden by the gallery", 0, missing)
    }

    @Test fun mixedReviewSelectionMovesToSystemTrashAndCanBeRestored() {
        val fixtures = mutableListOf<Uri>()
        val writer = MediaStoreWriteRepository(context)
        fun fixture(video: Boolean): MediaItem {
            val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val asset = if (video) "reopen-video.mp4" else "portrait-reference.jpg"
            val name = "photolane-test-${UUID.randomUUID()}-$asset"
            val uri = requireNotNull(resolver.insert(collection, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }))
            fixtures.add(uri)
            instrumentation.context.assets.open(asset).use { input ->
                requireNotNull(resolver.openOutputStream(uri)).use { input.copyTo(it) }
            }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1)
            val kind = if (video) MediaType.Video else MediaType.Photo
            return MediaItem("${kind.name.lowercase()}-${ContentUris.parseId(uri)}", "fixture", kind, name, "Today",
                contentUri = uri, isVideo = video)
        }
        fun trashFlag(uri: Uri): Int? = resolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_TRASHED),
            Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }, null)
            ?.use { if (it.moveToFirst()) it.getInt(0) else null }
        try {
            val items = listOf(fixture(false), fixture(true))
            val state = PhotoReviewState().apply { begin(reviewableMedia(items)); decide(false); decide(false) }
            val marked = items.filter { it.id in state.trashIds }
            assertEquals(2, marked.size)
            assertTrue(writer.setTrashedDirectly(marked, true))
            fixtures.forEach { assertEquals(1, trashFlag(it)) }
            val restorable = gallery.loadTrashedMedia(kinds).map { it.mediaItem }
                .filter { it.id in state.trashIds && it.contentUri in fixtures }
            assertEquals("Trashed rows must be visible in Recently deleted", 2, restorable.size)
            assertTrue(writer.setTrashedDirectly(restorable, false))
            fixtures.forEach { assertEquals(0, trashFlag(it)) }
            assertTrue(gallery.loadTrashedMedia(kinds).none { it.mediaItem.id in state.trashIds })
        } finally {
            // Only rows inserted by this test are eligible for cleanup.
            fixtures.forEach { uri -> resolver.delete(uri, Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            }) }
        }
    }
}
