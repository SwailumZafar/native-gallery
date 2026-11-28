package com.example.nativegallery.data

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PeopleCacheTest {
    @Test fun browsingUsesSavedMembershipWhileAnalysisIsPausedAndFiltersChangedMedia(): Unit = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "people-cache-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = root
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(root.name, mode)
        }
        try {
            val repository = PeopleRepository(context)
            val photo = MediaItem("one", "test", MediaType.Photo, "Fixture", "", contentUri = Uri.parse("content://fixture/one"),
                dateModifiedMillis = 3, fileSizeBytes = 12)
            val second = photo.copy(id = "two", contentUri = Uri.parse("content://fixture/two"))
            val directory = File(root, "people-v1")
            File(directory, "cover.jpg").writeBytes(byteArrayOf(1))
            val entry = JSONObject().put("id", photo.id).put("revision", "${photo.contentUri}:3:12")
            val secondEntry = JSONObject().put("id", second.id).put("revision", "${second.contentUri}:3:12")
            val group = JSONObject().put("id", "person:fixture").put("cover", "cover.jpg").put("photos", JSONArray().put(entry).put(secondEntry))
            val single = JSONObject().put("id", "person:single").put("cover", "cover.jpg").put("photos", JSONArray().put(entry))
            val repeated = JSONObject().put("id", "person:repeated").put("cover", "cover.jpg").put("photos", JSONArray().put(entry).put(entry))
            File(directory, "groups.json").writeText(JSONArray().put(group).put(single).put(repeated).toString())
            PhotoAnalysisWork.setPeopleAllowed(false)
            val cached = withTimeout(2000) { repository.cachedGroups(listOf(photo, second)) }
            assertEquals(listOf(photo, second), cached.single().photos)
            assertFalse(File(directory, "index.db").exists())
            assertTrue(repository.cachedGroups(emptyList()).isEmpty())
            assertTrue(repository.cachedGroups(listOf(photo.copy(dateModifiedMillis = 4), second)).isEmpty())
            repository.minimumPhotos = 1
            assertEquals(listOf("person:fixture", "person:single"), repository.cachedGroups(listOf(photo, second)).map { it.id })
            assertEquals(1, PeopleRepository(context).minimumPhotos)
            repository.minimumPhotos = 3
            assertTrue(repository.cachedGroups(listOf(photo, second)).isEmpty())
            assertEquals(2, repository.cachedGroups(listOf(photo, second), minimumPhotos = 1).size)
            assertFalse("Changing visibility must not open the face database", File(directory, "index.db").exists())
            repository.clear()
            assertFalse(File(directory, "groups.json").exists())
        } finally { base.deleteSharedPreferences(root.name); root.deleteRecursively() }
    }
}
