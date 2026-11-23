package com.example.nativegallery.data

import android.content.Context
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.*
import java.io.File
import java.nio.file.Files

class GalleryCataloguePersistenceTest {
    @Test fun completeCatalogueSurvivesTemporaryCacheCleanupAfterMigration() {
        val root = Files.createTempDirectory("gallery-catalogue-test").toFile()
        try {
            val files = File(root, "files").apply { mkdirs() }
            val cache = File(root, "cache").apply { mkdirs() }
            val context = mock(Context::class.java)
            `when`(context.applicationContext).thenReturn(context)
            `when`(context.filesDir).thenReturn(files)
            `when`(context.cacheDir).thenReturn(cache)
            val access = MediaAccessState(setOf(MediaKind.Images), false)
            val photo = MediaItem("cover", "camera", MediaType.Photo, "Cover", "Today")
            val snapshot = GallerySnapshot(listOf(photo), listOf(Album("camera", "Camera", 42, listOf(photo.id), coverMediaItem = photo)))
            GallerySnapshotDiskCache(File(cache, "gallery_catalogue_v1")).save(access, snapshot, "provider-1")
            assertEquals(snapshot, MediaStoreGalleryRepository(context).loadSavedGallery(access))
            cache.deleteRecursively()
            assertEquals(snapshot, MediaStoreGalleryRepository(context).loadSavedGallery(access))
        } finally { root.deleteRecursively() }
    }
}
