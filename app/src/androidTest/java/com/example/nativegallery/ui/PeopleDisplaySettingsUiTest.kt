package com.example.nativegallery.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.PeopleRepository
import com.example.nativegallery.data.PersonGroup
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class PeopleDisplaySettingsUiTest {
    @get:Rule val rule = createComposeRule()
    @Test fun minimumChangesPersistWithoutScanningAndNamingDismissesBackToTheSameFaces() {
        TestScreenAwake.enable()
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "people-display-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = root
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(root.name, mode)
        }
        val crop = File(root, "crop.jpg")
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        crop.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        val photos = (1..5).map { MediaItem("fixture-$it", "fixture", MediaType.Photo, "Fixture", "",
            contentUri = Uri.parse("content://fixture/$it")) }
        val state = PeopleState(PeopleRepository(context)).apply {
            enabled = true; loaded = true
            groups = listOf(PersonGroup("person:one", Uri.fromFile(crop), photos.take(1)),
                PersonGroup("person:five", Uri.fromFile(crop), photos))
        }
        try {
            rule.setContent { GalleryTheme(darkTheme = true) {
                PeopleSection(state, state.groups.filter { it.photos.size >= state.minimumPhotos }, { _, _ -> })
            } }
            rule.onNodeWithText("1 photo").assertDoesNotExist()
            rule.onNodeWithContentDescription("People display settings").performClick()
            rule.onNodeWithContentDescription("Minimum photos per person").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            rule.runOnIdle {
                assertEquals(1, state.minimumPhotos)
                assertEquals(1, PeopleRepository(context).minimumPhotos)
                assertFalse(state.scanning)
            }
            rule.onNodeWithContentDescription("People display settings").performClick()
            rule.onNodeWithText("1 photo").assertExists()
            rule.onNodeWithContentDescription("Person 1").performTouchInput { longClick() }
            rule.onNodeWithText("Name this person").assertIsDisplayed()
            rule.onNodeWithText("Cancel").performClick()
            rule.waitUntil(3_000) { rule.onAllNodesWithText("Name this person").fetchSemanticsNodes().isEmpty() }
            rule.onNodeWithContentDescription("Person 1").assertIsDisplayed()
            rule.runOnIdle { assertTrue(state.names.isEmpty()); assertFalse(state.scanning) }
        } finally { base.deleteSharedPreferences(root.name); root.deleteRecursively() }
    }
}
