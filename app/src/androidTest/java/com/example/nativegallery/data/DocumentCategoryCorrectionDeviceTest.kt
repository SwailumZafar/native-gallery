package com.example.nativegallery.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentCategoryCorrectionDeviceTest {
    @Test fun aCorrectionSurvivesRepositoryRecreationAndFreshAutomaticResults(): Unit = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "document-correction-test-${System.nanoTime()}"
        val isolated = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences("$prefix-$name", mode)
        }
        val automatic = DocumentPhotoMatch(
            MediaItem(id = "fixture-document", albumId = "fixture", type = MediaType.Photo, title = "Generated document", dateLabel = "Today"),
            DocumentPhotoCategory.BillsReceipts, "Patient Laboratory Report", 3
        )
        try {
            val first = DocumentPhotoRepository(isolated)
            first.setCategory(automatic.mediaItem.id, DocumentPhotoCategory.Medical)
            val fresh = DocumentPhotoRepository(isolated)
            assertEquals(DocumentPhotoCategory.Medical, fresh.applyCategoryCorrections(listOf(automatic)).single().category)
            assertEquals(DocumentPhotoCategory.BillsReceipts, fresh.applyCategoryCorrections(listOf(automatic.copy(mediaItem = automatic.mediaItem.copy(id = "another-fixture")))).single().category)
        } finally {
            base.deleteSharedPreferences("$prefix-document_category_corrections")
        }
    }
}
