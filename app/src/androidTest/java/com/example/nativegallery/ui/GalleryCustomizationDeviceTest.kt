package com.example.nativegallery.ui

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.AlbumArrangementRepository
import com.example.nativegallery.data.DeepCleanupFiles
import com.example.nativegallery.data.GallerySettingsRepository
import com.example.nativegallery.data.GalleryTileShape
import com.example.nativegallery.data.SmartAlbumRule
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.ui.components.GalleryTileShapes
import com.example.nativegallery.ui.components.clipGalleryTile
import com.example.nativegallery.ui.theme.GalleryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GalleryCustomizationDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun removedShapesFallBackWithoutResettingOtherPreferences() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "shape-upgrade-${System.nanoTime()}"
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(file: String, mode: Int) = target.getSharedPreferences(name, mode)
        }
        try {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                .putString("album_tile_shape", "Diamond")
                .putString("media_tile_shape", "Octagon").commit()
            val settings = GallerySettingsRepository(context).initialSettings()
            assertEquals(GalleryTileShape.Original, settings.albumTileShape)
            assertEquals(GalleryTileShape.Octagon, settings.mediaTileShape)
            assertEquals(listOf("Original", "Rounded", "Circle", "Square", "Octagon"),
                GalleryTileShape.entries.map { it.label })
        } finally {
            target.deleteSharedPreferences(name)
        }
    }

    @Test fun aSmartAlbumPresetBuildsAnExplicitRule() {
        var result: SmartAlbumRule? = null
        rule.setContent {
            GalleryTheme { SmartAlbumDialog(onDismiss = {}, onCreate = { result = it }) }
        }
        rule.onNodeWithText("Recent videos").performScrollTo().performClick()
        rule.onNodeWithText("Create album").performClick()
        rule.runOnIdle {
            assertEquals("Recent videos", result?.name)
            assertEquals("Videos", result?.mediaType)
            assertEquals(30, result?.pastDays)
        }
    }

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    @Test fun draggingAnAlbumSettlesInItsNewSlotAndTheTileOpensThere() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "album-reorder-${System.nanoTime()}"
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(file: String, mode: Int) = target.getSharedPreferences(name, mode)
        }
        var opened: String? = null
        try {
            rule.setContent {
                GalleryTheme {
                    CompositionLocalProvider(LocalContext provides context) {
                        GalleryTileShapes(GalleryTileShape.Circle, GalleryTileShape.Original) {
                            AlbumsScreen(
                                albums = listOf(
                                    Album("first", "First fixture", 1, emptyList()),
                                    Album("second", "Second fixture", 2, emptyList())
                                ),
                                layoutMode = AlbumLayoutMode.Basic,
                                onLayoutModeChange = {}, onOpenHiddenItems = {}, onOpenLockedMedia = {},
                                onOpenRecentlyDeleted = {}, onAlbumClick = { album, _ -> opened = album.id },
                                onAlbumBoundsChanged = { _, _ -> }, contentPadding = PaddingValues(0.dp),
                                listState = rememberLazyGridState()
                            )
                        }
                    }
                }
            }
            val first = rule.onNodeWithText("First fixture").assertIsDisplayed()
            val second = rule.onNodeWithText("Second fixture").assertIsDisplayed()
            val start = first.fetchSemanticsNode().boundsInRoot.center
            val targetSlot = second.fetchSemanticsNode().boundsInRoot.center
            first.performTouchInput {
                down(center)
                advanceEventTime(700)
                moveBy((targetSlot - start) * 0.5f)
                moveBy((targetSlot - start) * 0.5f)
                up()
            }
            rule.waitForIdle()
            assertEquals(listOf("second", "first"), AlbumArrangementRepository(context).load().orderIds)
            val landed = first.fetchSemanticsNode().boundsInRoot.center
            assertEquals(targetSlot.x, landed.x, 2f)
            assertEquals(targetSlot.y, landed.y, 2f)
            first.performClick()
            rule.runOnIdle { assertEquals("first", opened) }
        } finally {
            target.deleteSharedPreferences(name)
        }
    }

    @Test fun photoShapeMorphKeepsTheOriginalContentVisibleAcrossRetargeting() {
        val shape = mutableStateOf(GalleryTileShape.Original)
        rule.setContent {
            GalleryTileShapes(GalleryTileShape.Original, shape.value) {
                Box(Modifier.size(100.dp).testTag("shape-fixture").background(Color.Black)) {
                    Box(Modifier.size(100.dp).clipGalleryTile(0.dp).background(Color.Red))
                }
            }
        }
        val fixture = rule.onNodeWithTag("shape-fixture")
        assertTrue(fixture.captureToImage().toPixelMap()[4, 4].red > .9f)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { shape.value = GalleryTileShape.Octagon }
        repeat(5) {
            rule.mainClock.advanceTimeBy(32)
            val pixels = fixture.captureToImage().toPixelMap()
            assertTrue(pixels[pixels.width / 2, pixels.height / 2].red > .9f)
        }
        rule.runOnUiThread { shape.value = GalleryTileShape.Circle }
        rule.mainClock.advanceTimeBy(350)
        val circle = fixture.captureToImage().toPixelMap()
        assertTrue(circle[4, 4].red < .1f)
        assertTrue(circle[circle.width / 2, circle.height / 2].red > .9f)
        rule.runOnUiThread { shape.value = GalleryTileShape.Original }
        rule.mainClock.advanceTimeBy(350)
        assertTrue(fixture.captureToImage().toPixelMap()[4, 4].red > .9f)
        rule.mainClock.autoAdvance = true
    }

    @Test fun deepCleanupOpensFileAndDeviceStorageTools() {
        rule.setContent { GalleryTheme {
            GalleryCleanupScreen(emptyList(), onBack = {}, onTrashMedia = {}, onOpenMedia = { _, _, _ -> })
        } }
        rule.onNodeWithText("Deep cleanup").performClick()
        rule.onNodeWithText("Scan folder").assertIsDisplayed()
        rule.onNodeWithText("Pick files").assertIsDisplayed()
        rule.onNodeWithText("Device storage").assertIsDisplayed()
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun deepCleanupScansNestedFoldersAndRemovesOnlySelectedWritableDocuments() = runBlocking {
        val provider = CleanupFixtureProvider()
        val files = DeepCleanupFiles(ContentResolver.wrap(provider))
        val tree = DocumentsContract.buildTreeDocumentUri("cleanup.fixture", "root")
        val scan = files.scan(tree, emptyList())
        assertEquals(0, scan.inaccessible)
        assertEquals(listOf("installer.apk", "notes.pdf"), scan.files.map { it.name })
        val installer = scan.files.first()
        assertTrue(DeepCleanupFilter.Installers.matches(installer))
        assertEquals("Downloads", installer.folder)
        assertFalse(scan.files.last().canDelete)
        assertEquals(setOf(installer.uri), files.remove(listOf(installer)).removed)
        assertEquals(listOf("installer"), provider.deleted)
    }
}

private class CleanupFixtureProvider : ContentProvider() {
    val deleted = mutableListOf<String>()

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        return MatrixCursor(requireNotNull(projection)).apply {
            when (DocumentsContract.getDocumentId(uri)) {
                "root" -> {
                    addRow(arrayOf("downloads", "Downloads", Document.MIME_TYPE_DIR, null, 0))
                    addRow(arrayOf("notes", "notes.pdf", "application/pdf", 2048L, 0))
                }
                "downloads" -> addRow(arrayOf("installer", "installer.apk", "application/vnd.android.package-archive", 8192L,
                    Document.FLAG_SUPPORTS_DELETE))
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method == "android:deleteDocument") {
            val uri = requireNotNull(extras?.getParcelable<Uri>("uri"))
            deleted.add(DocumentsContract.getDocumentId(uri))
        }
        return Bundle.EMPTY
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
