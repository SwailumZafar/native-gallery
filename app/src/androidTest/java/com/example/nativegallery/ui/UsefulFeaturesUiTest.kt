@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.app.Application
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.PrivacyMaskKind
import com.example.nativegallery.data.DocumentPhotoMatch
import com.example.nativegallery.data.DocumentPhotoCategory
import com.example.nativegallery.data.MomentLibrary
import com.example.nativegallery.data.MomentRepository
import com.example.nativegallery.data.SavedMoment
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import com.example.nativegallery.ui.components.prefetchMediaThumbnails
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking

/** The host renders generated media only; it never opens MainActivity or the user's library. */
@RunWith(AndroidJUnit4::class)
class UsefulFeaturesUiTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as Application
    private val store = ViewModelStore()
    private val key = UUID.randomUUID().toString()
    private val preferenceName = "moments-ui-$key"
    private val databaseName = "screenshots-ui-$key.db"
    private lateinit var directory: File
    private lateinit var media: List<MediaItem>
    private var fontResources: android.content.res.Resources? = null
    private var fontConfiguration: android.content.res.Configuration? = null

    @Before fun prepare() {
        TestScreenAwake.enable()
        directory = File(app.cacheDir, "private_shares/ui-test-$key").apply { mkdirs() }
        media = (0..3).map { index ->
            val bitmap = Bitmap.createBitmap(640, 960, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(if (index == 3) Color.WHITE else Color.rgb(70 + index * 45, 140, 175 - index * 30))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 34f }
            if (index == 3) listOf("Concert ticket", "Seat A12", "12 NOV 2030", "Reference 456789").forEachIndexed { row, text ->
                canvas.drawText(text, 28f, 120f + row * 70f, paint)
            }
            val name = if (index == 3) "Screenshot-fixture-$key.jpg" else "Trip-fixture-$index.jpg"
            val file = File(directory, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
            MediaItem("fixture-$key-$index", "fixture", MediaType.Photo, name, "9 Nov 2026",
                contentUri = FileProvider.getUriForFile(app, "${app.packageName}.private_shares", file),
                relativePath = if (index == 3) "Pictures/Screenshots/" else "DCIM/Camera/",
                sortTimestampMillis = Instant.parse("2026-11-09T10:00:00Z").toEpochMilli() + index * 3_600_000L,
                fileSizeBytes = file.length(), width = 640, height = 960)
        }
    }
    private fun own(model: ViewModel) { instrumentation.runOnMainSync { store.put(key, model) } }
    @After fun clean() {
        instrumentation.runOnMainSync { store.clear() }
        fontConfiguration?.let { configuration -> instrumentation.runOnMainSync {
            @Suppress("DEPRECATION")
            fontResources?.updateConfiguration(configuration, fontResources?.displayMetrics)
        } }
        app.deleteSharedPreferences(preferenceName)
        app.deleteDatabase(databaseName)
        app.deleteDatabase("${preferenceName}_content.db")
        directory.deleteRecursively()
    }
    private fun save(tag: String, name: String) {
        val bitmap = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        File(app.getExternalFilesDir(null), name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun placesContext(base: android.content.Context, preferences: String) = object : ContextWrapper(base) {
        override fun getApplicationContext() = this
        override fun getDatabasePath(name: String) = File(directory, name)
        override fun getSharedPreferences(name: String?, mode: Int) = app.getSharedPreferences(preferences, mode)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?) =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?) =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
    }

    @Test fun momentsCanBeCreatedCuratedAndOpenedWithoutMovingPhotos() {
        val model = MomentsViewModel(app, preferenceName); own(model)
        var opened: MediaItem? = null
        rule.setContent { GalleryTheme(darkTheme = false) {
            Box(Modifier.fillMaxSize().testTag("moments-fixture")) { MomentsScreen(media, emptySet(), {}, { item, _, _ -> opened = item }, model) }
        } }
        rule.onNodeWithText("Create").performClick()
        rule.onNodeWithText("Moment name").performTextInput("Fixture trip")
        rule.onNodeWithText("A note to remember").performTextInput("A day by the lake")
        media.take(3).forEach { rule.onNodeWithContentDescription(it.title).performClick() }
        rule.onNodeWithContentDescription(media[1].title).performTouchInput { longClick() }
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(15_000) { !model.uiState.value.loading && model.uiState.value.cards.any { it.name == "Fixture trip" && it.saved } }
        rule.onNodeWithText("Fixture trip").assertIsDisplayed()
        save("moments-fixture", "feature-ui-moments-fixture.png")
        val moment = model.uiState.value.cards.single { it.saved }
        assertEquals(3, moment.media.size); assertEquals(media[1].id, moment.cover.id)
        // Stories have a live playback clock; drive it explicitly during this handoff.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Play story").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("View all photos").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithContentDescription(media[0].title).performClick()
        assertEquals(media[0].id, opened?.id)
        assertEquals(4, directory.listFiles()!!.size)
    }

    @Test fun privateSharingPreviewsManualRedactionAndKeepsTheOriginal() {
        val model = PrivateSharingViewModel(app, SavedStateHandle()); own(model)
        val original = File(directory, media[0].title).readBytes()
        rule.setContent { GalleryTheme(darkTheme = false) { PrivateSharingDialog(key, listOf(media[0].id), media, {}, model) } }
        rule.waitUntil(30_000) { model.uiState.value.preview != null && !model.uiState.value.rendering }
        rule.onNodeWithContentDescription("Private share preview").assertIsDisplayed().performTouchInput { click(center) }
        rule.waitUntil(10_000) { model.uiState.value.regions.any { it.kind == PrivacyMaskKind.Manual } && !model.uiState.value.rendering }
        rule.onNodeWithText("Undo area").assertIsEnabled()
        val beforeToggle = rule.onNodeWithTag("private-preview-area").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithText("Solid covers").performClick()
        rule.waitUntil(10_000) { !model.uiState.value.rendering }
        rule.onNodeWithText("Share copy").assertIsEnabled()
        assertEquals(beforeToggle, rule.onNodeWithTag("private-preview-area").fetchSemanticsNode().boundsInRoot)
        save("useful-feature-dialog", "feature-ui-private-fixture.png")
        rule.onNodeWithText("Undo area").performClick()
        assertArrayEquals(original, File(directory, media[0].title).readBytes())
    }

    @Test fun screenshotsScanSearchAndPersistShelfActions() {
        val model = ScreenshotsViewModel(app, databaseName); own(model)
        var screenFocus: androidx.compose.ui.focus.FocusManager? = null
        rule.setContent { GalleryTheme(darkTheme = false) {
            screenFocus = androidx.compose.ui.platform.LocalFocusManager.current
            Box(Modifier.fillMaxSize().testTag("screenshots-fixture")) { UsefulScreenshotsScreen(media, {}, { _, _, _ -> }, model) }
        } }
        rule.waitUntil(10_000) { model.uiState.value.entries.size == 1 }
        rule.onNodeWithText("Tickets").assertDoesNotExist()
        rule.onNodeWithText("Receipts").assertDoesNotExist()
        rule.onNodeWithText("Useful").performScrollTo().performClick()
        assertFalse(model.uiState.value.entries.single().indexed)
        rule.onNodeWithContentDescription("Scan screenshots").performClick()
        rule.waitUntil(30_000) { model.uiState.value.entries.single().indexed && !model.uiState.value.scanning }
        rule.onNodeWithText("All screenshots").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Details").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performTextInput("Concert")
        rule.runOnIdle { screenFocus?.clearFocus(force = true) }
        rule.onNodeWithText("Details").performClick()
        rule.onNodeWithContentDescription("Screenshot category options").assertDoesNotExist()
        rule.onNodeWithText("Tickets").assertDoesNotExist()
        rule.onNodeWithText("Receipts").assertDoesNotExist()
        rule.onNodeWithText("Pin").performClick()
        rule.onNodeWithText("Mark done").performClick()
        rule.waitUntil(10_000) { model.uiState.value.entries.single().done }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Details").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Done").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Details").fetchSemanticsNodes().isNotEmpty() }
        save("screenshots-fixture", "feature-ui-screenshots-fixture.png")
        rule.onNodeWithText("Details").performClick()
        rule.onNodeWithText("Set follow-up").assertIsDisplayed()
        assertTrue(model.uiState.value.entries.single().pinned)
        rule.onNodeWithText("Copy text").assertIsEnabled()
    }

    @Test fun documentChipsSwitchToFilteredCategoriesWithoutTraversingOtherSections() {
        val bills = (0..35).map { DocumentPhotoMatch(media[0].copy(id = "bill-$it"), DocumentPhotoCategory.BillsReceipts, "Bill $it", 5) }
        val menus = (0..7).map { DocumentPhotoMatch(media[1].copy(id = "menu-$it"), DocumentPhotoCategory.Menus, "Menu $it", 5) }
        rule.setContent { GalleryTheme(darkTheme = false) {
            Box(Modifier.fillMaxSize().testTag("documents-fixture")) {
                DocumentPhotosScreen(bills + menus, false, 44, 44, null, {}, {}, { _, _, _ -> }, 3, 44)
            }
        } }
        rule.onNodeWithTag("document-section-BillsReceipts").assertIsDisplayed()
        rule.onNodeWithText("Menus (8)").performScrollTo().performClick()
        rule.onNodeWithTag("document-section-Menus").assertIsDisplayed()
        rule.onNodeWithTag("document-section-BillsReceipts").assertDoesNotExist()
        save("documents-fixture", "feature-ui-documents-fixture.png")
        rule.onNodeWithText("Bills & receipts (36)").performScrollTo().performClick()
        rule.onNodeWithTag("document-section-BillsReceipts").assertIsDisplayed()
        rule.onNodeWithText("Bill 0").assertDoesNotExist()
    }

    @Test fun documentCardsHaveCleanPreviewsWithoutOverflowMenus() {
        val match = DocumentPhotoMatch(media[0].copy(id = "clean-document"), DocumentPhotoCategory.BillsReceipts, "Invoice Total 42", 3)
        rule.setContent { GalleryTheme(darkTheme = false) {
            DocumentPhotosScreen(listOf(match), false, 1, 1, null, {}, {}, { _, _, _ -> }, 3)
        } }
        rule.onNodeWithTag("document-card-clean-document").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Document options").assertCountEquals(0)
    }

    @Test fun scanCounterWalksEveryNumberInsteadOfJumpingABatch() {
        var count by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent { GalleryTheme { LiveScanCounter(count, 40) } }
        val initialBounds = rule.onNodeWithTag("live-scan-counter").fetchSemanticsNode().boundsInRoot
        rule.runOnIdle { count = 40 }
        rule.mainClock.advanceTimeBy(96)
        val intermediate = rule.onNodeWithTag("live-scan-counter").fetchSemanticsNode().config[SemanticsProperties.StateDescription].substringBefore('/').toInt()
        assertTrue("Counter should be between batch endpoints: $intermediate", intermediate in 1..10)
        assertEquals(initialBounds, rule.onNodeWithTag("live-scan-counter").fetchSemanticsNode().boundsInRoot)
        rule.mainClock.advanceTimeBy(900)
        rule.onNodeWithTag("live-scan-counter").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "40/40"))
        assertEquals(initialBounds, rule.onNodeWithTag("live-scan-counter").fetchSemanticsNode().boundsInRoot)
        rule.mainClock.autoAdvance = true
    }

    @Test fun albumsHoldOpensLockedShortcutOnceAndDraggingStillSelectsTabs() {
        var holds = 0; var taps = 0; var haptics = 0
        val feedback = object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { haptics++ } }
        rule.setContent { GalleryTheme {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                GalleryBottomBar(GalleryTab.Photos, true, onAlbumsLongPress = { holds++ }, onTabSelected = { taps++ })
            }
        } }
        rule.onNodeWithContentDescription("Albums").performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(1, holds); assertEquals(0, taps); assertEquals(1, haptics) }
        rule.onNodeWithContentDescription("Albums").performClick()
        rule.runOnIdle { assertEquals(1, taps) }
        rule.onNodeWithContentDescription("Albums").performTouchInput { swipeLeft(durationMillis = 150) }
        rule.runOnIdle { assertEquals(1, holds); assertEquals(2, taps) }
    }

    @Test fun hiddenSwitchAndRowEachGiveOneHaptic() {
        var hidden by mutableStateOf(false); var haptics = 0
        val feedback = object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { haptics++ } }
        val album = Album("fixture", "Fixture hidden album", 4, emptyList())
        val states = mutableStateMapOf(album.id to false)
        rule.setContent { GalleryTheme { CompositionLocalProvider(LocalHapticFeedback provides feedback) {
            HiddenItemsScreen(listOf(album), states, if (hidden) 1 else 0, if (hidden) 4 else 0,
                {}, { _, value -> hidden = value; states[album.id] = value }, PaddingValues())
        } } }
        rule.onNode(isToggleable()).performScrollTo().performClick()
        rule.runOnIdle { assertTrue(hidden); assertEquals(1, haptics) }
        rule.onNodeWithText(album.name).performClick()
        rule.runOnIdle { assertFalse(hidden); assertEquals(2, haptics) }
    }

    @Test fun privateBatchKeepsMasksWhenMovingBetweenSelectedPhotos() {
        val model = PrivateSharingViewModel(app, SavedStateHandle()); own(model)
        rule.setContent { GalleryTheme { PrivateSharingDialog(key, media.take(2).map { it.id }, media, {}, model) } }
        rule.waitUntil(30_000) { model.uiState.value.preview != null && !model.uiState.value.rendering }
        rule.onNodeWithContentDescription("Private share preview").performTouchInput { click(center) }
        rule.waitUntil(10_000) { model.uiState.value.regions.any { it.kind == PrivacyMaskKind.Manual } && !model.uiState.value.rendering }
        val masks = model.uiState.value.regions
        rule.onNodeWithContentDescription("Selected photo 2 of 2").performClick()
        rule.waitUntil(30_000) { model.uiState.value.index == 1 && model.uiState.value.preview != null && !model.uiState.value.rendering }
        rule.onNodeWithText("Share 2 copies").assertIsEnabled()
        rule.onNodeWithText("Previous").performClick()
        rule.waitUntil(15_000) { model.uiState.value.index == 0 && model.uiState.value.preview != null && !model.uiState.value.rendering }
        assertEquals(masks, model.uiState.value.regions)
        rule.runOnIdle { model.updateAvailable(media.drop(1)); model.setSolid(true); model.share() }
        assertNotNull(model.uiState.value.error)
        assertTrue(model.uiState.value.shareUris.isEmpty())
    }

    @Test fun dismissingPhotoStaysInsideMomentAtTheSameScrollPosition() {
        val photos = (0..35).map { index -> media[0].copy(id = "memory-$index", title = "Memory photo $index", sortTimestampMillis = media[0].sortTimestampMillis + index * 60_000) }
        runBlocking { MomentRepository(app, preferenceName).save(MomentLibrary(listOf(SavedMoment("navigation", "Fixture navigation", photos.map { it.id })))) }
        val model = MomentsViewModel(app, preferenceName); own(model)
        var viewerOpen by mutableStateOf(false)
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        rule.setContent { GalleryTheme {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            BackHandler(viewerOpen) { viewerOpen = false }
            MomentsScreen(photos, emptySet(), {}, { _, _, _ -> viewerOpen = true }, model, viewerOpen)
        } }
        rule.waitUntil(10_000) { model.uiState.value.cards.any { it.id == "navigation" } }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Play story").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("View all photos").performClick()
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithTag("moment-story").assertIsDisplayed()
        rule.onNodeWithText("All photos").assertIsSelected()
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithTag("moment-story").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("All photos").performClick()
        rule.onNodeWithTag("moment-photos").performScrollToIndex(24)
        rule.onNodeWithContentDescription("Memory photo 24").performClick()
        rule.runOnIdle { assertTrue(viewerOpen); requireNotNull(dispatcher).onBackPressed() }
        rule.runOnIdle { assertFalse(viewerOpen) }
        rule.onNodeWithText("Fixture navigation").assertIsDisplayed()
        rule.onNodeWithContentDescription("Memory photo 24").assertIsDisplayed()
        rule.onNodeWithContentDescription("Play story").assertDoesNotExist()
        rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        rule.onNodeWithContentDescription("Play story").assertIsDisplayed()
    }

    @Test fun storyCanPauseSkipAndDismissIntoAllPhotos() {
        val card = MomentCard("story-fixture", "A day together", media.take(3), media.take(3), media[0], true)
        var visible by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent { GalleryTheme { if (visible) MomentStory(card) { visible = false } } }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("moment-story").assertIsDisplayed()
        rule.onNodeWithContentDescription("Pause story").performClick()
        rule.mainClock.advanceTimeBy(6_000)
        rule.onNodeWithText("1 of 3 · Hold to pause").assertIsDisplayed()
        rule.onNodeWithContentDescription("Next story photo").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("2 of 3 · Hold to pause").assertIsDisplayed()
        save("moment-story", "feature-ui-story-fixture.png")
        rule.onNodeWithText("View all photos").performClick()
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithTag("moment-story").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(250)
        rule.runOnIdle { assertFalse(visible) }
        rule.mainClock.autoAdvance = true
    }

    @Test fun storyBackShowsPhotosThenReturnsToTheScrolledMomentFeed() {
        val moments = (0..7).map { SavedMoment("return-$it", "Fixture moment $it", media.take(3).map { item -> item.id }) }
        runBlocking { MomentRepository(app, preferenceName).save(MomentLibrary(moments)) }
        val model = MomentsViewModel(app, preferenceName); own(model)
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        rule.setContent { GalleryTheme {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            MomentsScreen(media, emptySet(), {}, { _, _, _ -> }, model)
        } }
        rule.waitUntil(10_000) { !model.uiState.value.loading && model.uiState.value.cards.count { it.saved } == 8 }
        val list = rule.onNodeWithTag("moment-list")
        list.performScrollToNode(hasTestTag("moment-card-return-6"))
        val card = rule.onNodeWithTag("moment-card-return-6")
        val before = card.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        card.performTouchInput { click(center) }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("moment-story").assertIsDisplayed()
        rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithTag("moment-story").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithTag("moment-story").assertDoesNotExist()
        rule.onNodeWithTag("moment-photos").assertIsDisplayed()
        rule.onNodeWithText("All photos").assertIsSelected()
        rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        rule.mainClock.advanceTimeBy(300)
        card.assertIsDisplayed()
        assertEquals(before, card.fetchSemanticsNode().boundsInRoot)
        rule.mainClock.autoAdvance = true
    }

    @Test fun collageKeepsThePickerOpenAndShowsAllSelectedPhotos() {
        rule.setContent { GalleryTheme { CollageMakerScreen(media, onDismiss = {}, onSaved = {}) } }
        media.forEach { rule.onNodeWithContentDescription(it.title).performClick() }
        rule.onNodeWithTag("collage-picker").assertIsDisplayed()
        rule.onNodeWithText("4 / 9 selected").assertIsDisplayed()
        rule.onNodeWithText("Create collage").performClick()
        for (index in 1..4) rule.onNodeWithContentDescription("Collage photo $index").assertIsDisplayed()
        rule.onNodeWithTag("collage-layouts").performScrollToNode(hasContentDescription("Layout Staggered"))
        rule.onNodeWithContentDescription("Layout Staggered").performClick()
        for (index in 1..4) rule.onNodeWithContentDescription("Collage photo $index").assertIsDisplayed()
        rule.onNodeWithText("Edit photos").performClick()
        rule.onNodeWithContentDescription(media[1].title).performClick()
        rule.onNodeWithText("Create collage").performClick()
        rule.onNodeWithContentDescription("Collage photo 3").assertIsDisplayed()
        rule.onNodeWithContentDescription("Collage photo 4").assertDoesNotExist()
        save("collage-maker-screen", "feature-ui-collage-studio.png")
    }

    @Test fun albumLayoutPickerOpensAndAppliesAThemedChoice() {
        var mode by mutableStateOf(AlbumLayoutMode.BigTiles)
        var expanded by mutableStateOf(false)
        rule.setContent { GalleryTheme(darkTheme = false, palette = com.example.nativegallery.data.GalleryPalette.Lagoon) {
            Box(Modifier.fillMaxSize().testTag("layout-picker-fixture")) {
                LayoutSelector(mode, expanded, { expanded = it }, { mode = it })
            }
        } }
        rule.onNodeWithText("Big tiles").performClick()
        rule.onNodeWithText("Single large card").assertIsDisplayed()
        save("layout-picker-fixture", "feature-ui-album-layout-theme.png")
        rule.onNodeWithText("Compact").performClick()
        rule.runOnIdle { assertEquals(AlbumLayoutMode.Compact, mode); assertFalse(expanded) }
        rule.onNodeWithText("Compact").assertIsDisplayed()
        rule.onNodeWithText("Single large card").assertDoesNotExist()
    }

    @Test fun collageExportsBothPhotosUsingTheChosenLayoutAndAspect() {
        val uri = runBlocking { renderAndSaveCollage(app, media.take(2), CollageTemplate.HeroRight,
            Color.WHITE, false, 0f, 0f, aspect = 4f / 3f, maxEdge = 800) }
        assertNotNull(uri)
        try {
            val bitmap = app.contentResolver.openInputStream(requireNotNull(uri)).use { BitmapFactory.decodeStream(it) }
            try {
                assertEquals(800, bitmap.width); assertEquals(600, bitmap.height)
                val slots = collageSlots(2, CollageTemplate.HeroRight, 800f, 600f, 12f, 0f)
                slots.forEachIndexed { index, slot ->
                    val pixel = bitmap.getPixel(((slot.left + slot.right) / 2).toInt(), ((slot.top + slot.bottom) / 2).toInt())
                    assertTrue("Selected photo $index was not exported into its frame", Color.red(pixel) in (66 + index * 45)..(74 + index * 45))
                    assertTrue(Color.green(pixel) in 136..144)
                }
            } finally { bitmap.recycle() }
        } finally { app.contentResolver.delete(requireNotNull(uri), null, null) }
    }

    @Test fun screenshotGridShowsUnscannedCapturesAndPreservesScrollAfterDetails() {
        val captures = (0..15).map { media[3].copy(id = "capture-$it", title = "Screenshot $it.jpg") }
        val model = ScreenshotsViewModel(app, databaseName); own(model)
        rule.setContent { GalleryTheme { UsefulScreenshotsScreen(captures, {}, { _, _, _ -> }, model) } }
        rule.waitUntil(10_000) { model.uiState.value.entries.size == captures.size }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screenshot-card-capture-0").fetchSemanticsNodes().isNotEmpty() }
        for (index in 0..3) rule.onNodeWithContentDescription("Screenshot $index.jpg").assertIsDisplayed()
        val grid = rule.onNodeWithTag("screenshot-grid")
        grid.performScrollToNode(hasTestTag("screenshot-card-capture-12"))
        val card = rule.onNodeWithTag("screenshot-card-capture-12")
        val before = card.fetchSemanticsNode().boundsInRoot
        rule.onNode(hasText("Details") and hasAnyAncestor(hasTestTag("screenshot-card-capture-12"))).performClick()
        rule.onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag("useful-feature-dialog"))).performClick()
        card.assertIsDisplayed()
        assertEquals(before, card.fetchSemanticsNode().boundsInRoot)
        save("screenshot-grid", "feature-ui-screenshot-grid.png")
    }

    @Test fun storyCrossfadeKeepsPhotosLitAndControlsOverThePicture() {
        // Both photos have the same green channel, which must stay constant through a crossfade.
        // Fading both layers over black makes this pixel visibly darker halfway through.
        runBlocking { prefetchMediaThumbnails(app, media.take(3), listOf(1600), maxItems = 3) }
        val card = MomentCard("crossfade", "Fixture crossfade", media.take(3), media.take(3), media[0], true)
        var visible by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent { GalleryTheme { if (visible) MomentStory(card) { visible = false } } }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithContentDescription("Pause story").performClick()
        val story = rule.onNodeWithTag("moment-story")
        save("moment-story", "feature-ui-story-before-crossfade.png")
        val bounds = story.fetchSemanticsNode().boundsInRoot
        val controls = rule.onNodeWithTag("story-controls").fetchSemanticsNode().boundsInRoot
        assertTrue("Story controls must stay at the screen's top", controls.top < bounds.top + with(rule.density) { 64.dp.toPx() })
        val stage = rule.onNodeWithTag("story-photo-stage").fetchSemanticsNode().boundsInRoot
        assertTrue("Story controls must not overlap the picture", controls.bottom <= stage.top + 1f)
        val filled = story.captureToImage().asAndroidBitmap()
        assertTrue("Story photo should fill the stage", Color.green(filled.getPixel(filled.width / 2, (filled.height * 0.85f).toInt())) > 100)
        rule.onNodeWithContentDescription("Next story photo").performClick()
        repeat(4) { sample ->
            rule.mainClock.advanceTimeBy(48)
            save("moment-story", "feature-ui-story-crossfade-$sample.png")
            val bitmap = story.captureToImage().asAndroidBitmap()
            val green = Color.green(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
            assertTrue("Photo dipped toward black during crossfade: green=$green", green in 132..148)
        }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(controls.top, rule.onNodeWithTag("story-controls").fetchSemanticsNode().boundsInRoot.top, 1f)
        rule.onNodeWithText("2 of 3 · Hold to pause").assertIsDisplayed()
        save("moment-story", "feature-ui-story-crossfade.png")
        rule.onNodeWithContentDescription("Close story").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.runOnIdle { assertFalse(visible) }
        rule.mainClock.autoAdvance = true
    }

    @Test fun completedScannersCollapseAndCanBeExpanded() {
        var active by mutableStateOf(false)
        rule.setContent { GalleryTheme { ScanProgressCard("Fixture scan", active, 10, 10) } }
        rule.onNodeWithTag("live-scan-counter").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show scan details").performClick()
        rule.onNodeWithTag("live-scan-counter").assertIsDisplayed()
        rule.runOnIdle { active = true }
        rule.onNodeWithTag("live-scan-counter").assertIsDisplayed()
        rule.runOnIdle { active = false }
        rule.onNodeWithTag("live-scan-counter").assertDoesNotExist()
    }

    @Test fun burstReviewLoadsDisplayResolutionRatherThanSmallPreviews() {
        val file = File(directory, "large-burst.jpg")
        val source = Bitmap.createBitmap(1600, 2400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(80, 140, 180)) }
        file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 95, it) }; source.recycle()
        val photo = media[0].copy(id = "large-burst", title = "Large burst photo", width = 1600, height = 2400,
            contentUri = FileProvider.getUriForFile(app, "${app.packageName}.private_shares", file))
        rule.setContent { GalleryTheme { BurstReviewOverlay(listOf(photo), photo, 2400, {}, {}) } }
        rule.waitUntil(10_000) { (com.example.nativegallery.ui.components.DisplayedBitmapCache.get(photo.contentUri)?.width ?: 0) >= 1280 }
        rule.onAllNodesWithContentDescription(photo.title).onFirst().assertIsDisplayed()
    }

    @Test fun manualPlacesCanBeSavedEditedAndRemovedWithoutGps() {
        val context = placesContext(app, "manual-ui-$key")
        val repository = com.example.nativegallery.data.ManualPlacesRepository(context)
        rule.setContent { GalleryTheme {
            val activity = LocalContext.current
            val isolated = remember(activity) { placesContext(activity, "manual-ui-$key") }
            CompositionLocalProvider(LocalContext provides isolated) { PlacesScreen(media, {}, { _, _, _, _ -> }) }
        } }
        rule.onNodeWithText("Add place tag").performClick()
        rule.onNodeWithText("Place name").performTextInput("Family home")
        media.take(2).forEach { photo -> rule.onNodeWithTag("place-select-${photo.id}").performClick() }
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("manual-place-editor").fetchSemanticsNodes().isEmpty() }
        val saved = runBlocking { repository.load(media).single() }
        assertEquals(2, saved.media.size)
        runBlocking { repository.save(saved.id, saved.name, listOf(media[0]), availableMedia = listOf(media[0])) }
        assertEquals("Editing visible photos must preserve hidden photo tags",2,runBlocking { repository.load(media).single().media.size })
        rule.onNodeWithTag("place-card-manual:${saved.id}").performScrollTo().performClick()
        rule.onNodeWithText("Added by you", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Open in Maps").assertDoesNotExist()
        rule.onNodeWithText("Edit place").performClick()
        rule.onNodeWithText("Place name").performTextReplacement("Lake house")
        rule.onNodeWithTag("place-select-${media[1].id}").performClick()
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("manual-place-editor").fetchSemanticsNodes().isEmpty() }
        val changed = runBlocking { com.example.nativegallery.data.ManualPlacesRepository(context).load(media).single() }
        assertEquals(saved.id, changed.id); assertEquals("Lake house", changed.name); assertEquals(1, changed.media.size)
        assertTrue(runBlocking { repository.load(media.drop(1)) }.isEmpty())
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Lake house").fetchSemanticsNodes().isNotEmpty() }
        save("places-screen", "feature-ui-manual-place.png")
        rule.onNodeWithText("Edit place").performClick()
        rule.onNodeWithText("Remove place").performClick()
        rule.onAllNodesWithText("Remove place").onLast().performClick()
        rule.waitUntil(10_000) { runBlocking { repository.load(media) }.isEmpty() }
        media.take(2).forEach { photo ->
            val file = File(directory, photo.title)
            assertTrue(file.isFile)
            assertNull(ExifInterface(file).latLong)
        }
    }

    @Test fun placePhotoPickerFiltersAlbumsAndKeepsSelectionsAcrossAlbums() {
        val repository = com.example.nativegallery.data.ManualPlacesRepository(placesContext(app, "album-picker-$key"))
        val photos = media.take(3).mapIndexed { index, photo -> photo.copy(albumId = if (index < 2) "camera" else "holiday") }
        val video = media[3].copy(albumId = "videos", isVideo = true, type = MediaType.Video)
        val albums = listOf(Album("camera", "Camera", 2, emptyList()), Album("holiday", "Summer trip", 1, emptyList()),
            Album("videos", "Video only", 1, emptyList()))
        var visible by mutableStateOf(true)
        rule.setContent { GalleryTheme { if (visible) ManualPlaceEditor(null, photos + video, repository,
            onDismiss = { visible = false }, albums = albums) } }
        rule.onNodeWithText("Place name").performTextInput("Weekend away")
        rule.onNodeWithTag("place-album-chooser").performClick()
        rule.onNodeWithTag("place-album-videos").assertDoesNotExist()
        save("place-album-list", "feature-ui-place-albums.png")
        rule.onNodeWithText("Find an album").performTextInput("Summer")
        rule.onNodeWithTag("place-album-camera").assertDoesNotExist()
        rule.onNodeWithTag("place-album-holiday").performClick()
        rule.onNodeWithContentDescription(photos[0].title).assertDoesNotExist()
        rule.onNodeWithContentDescription(photos[2].title).performClick()
        rule.onNodeWithTag(ViewerMediaStageTestTag).assertIsDisplayed()
        rule.onNodeWithContentDescription("Close media").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(ViewerMediaStageTestTag).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("0 selected").assertIsDisplayed()
        rule.onNodeWithTag("place-select-${photos[2].id}").performClick()
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        save("manual-place-editor", "feature-ui-place-selection.png")
        rule.onNodeWithTag("place-album-chooser").performClick()
        rule.onNodeWithTag("place-album-camera").performClick()
        rule.onNodeWithContentDescription(photos[2].title).assertDoesNotExist()
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        rule.onNodeWithText("Find photos by name or date").performTextInput(photos[0].title)
        rule.onNodeWithContentDescription(photos[1].title).assertDoesNotExist()
        rule.onNodeWithTag("place-select-${photos[0].id}").performClick()
        rule.onNodeWithText("2 selected").assertIsDisplayed()
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(10_000) { !visible }
        assertEquals(setOf(photos[0].id, photos[2].id), runBlocking { repository.load(photos).single().media.map { it.id }.toSet() })
    }

    @Test fun placeGridPinchesWithoutOpeningOrSelectingPhotos() {
        var selected by mutableStateOf(emptySet<String>())
        var opens = 0
        var openedColumns = 0
        rule.setContent { GalleryTheme {
            PlacePhotoGrid(media, Modifier.fillMaxSize(), selected = selected,
                onToggle = { selected = if (it.id in selected) selected - it.id else selected + it.id },
                onOpen = { _, _, columns -> opens++; openedColumns = columns })
        } }
        val grid = rule.onNodeWithTag("resizable-place-grid")
        fun columns() = grid.fetchSemanticsNode().config[SemanticsProperties.StateDescription].substringBefore(' ').toInt()
        val before = columns()
        grid.performTouchInput {
            down(0, Offset(width * .4f, width * .1f)); down(1, Offset(width * .6f, width * .1f))
            moveTo(0, Offset(width * .2f, width * .1f)); moveTo(1, Offset(width * .8f, width * .1f))
            up(0); up(1)
        }
        val enlarged = columns()
        assertTrue(enlarged < before)
        grid.performTouchInput {
            down(0, Offset(width * .2f, width * .1f)); down(1, Offset(width * .8f, width * .1f))
            moveTo(0, Offset(width * .42f, width * .1f)); moveTo(1, Offset(width * .58f, width * .1f))
            up(0); up(1)
        }
        assertTrue(columns() > enlarged)
        rule.runOnIdle { assertEquals(0, opens); assertTrue(selected.isEmpty()) }
        rule.onNodeWithContentDescription(media[0].title).performClick()
        val expectedColumns = columns()
        rule.runOnIdle { assertEquals(1, opens); assertEquals(expectedColumns, openedColumns); assertTrue(selected.isEmpty()) }
        rule.onNodeWithTag("place-select-${media[0].id}").performClick()
        rule.runOnIdle { assertEquals(1, opens); assertEquals(setOf(media[0].id), selected) }
    }

    @Test fun pressingOneTabLeavesItsNeighborsAndTheBarFixed() {
        var selected by mutableStateOf(GalleryTab.Photos)
        rule.setContent { GalleryTheme {
            GalleryBottomBar(selected, true, onTabSelected = { selected = it })
        } }
        val bar = rule.onNodeWithTag("gallery-bottom-bar")
        fun bounds(label: String) = rule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
        val resting = bar.fetchSemanticsNode().boundsInRoot
        val left = bounds("Photos")
        val middle = bounds("Albums")
        val right = bounds("Menu")
        rule.mainClock.autoAdvance = false
        try {
            bar.performTouchInput { down(center) }
            rule.mainClock.advanceTimeBy(180)
            assertEquals(resting, bar.fetchSemanticsNode().boundsInRoot)
            assertEquals(left, bounds("Photos"))
            assertEquals(right, bounds("Menu"))
            assertTrue(bounds("Albums").width < middle.width * .95f)
            bar.performTouchInput { up() }
            rule.mainClock.advanceTimeBy(100)
            val bounce = bounds("Albums")
            rule.mainClock.advanceTimeBy(900)
            assertTrue(bounce.center.y < bounds("Albums").center.y)
            assertEquals(GalleryTab.Albums, selected)
            assertEquals(resting, bar.fetchSemanticsNode().boundsInRoot)
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun navigationStretchesAlongTheFingerAndReturnsToRest() {
        rule.setContent { GalleryTheme {
            GalleryBottomBar(GalleryTab.Albums, true, onTabSelected = {})
        } }
        val bar = rule.onNodeWithTag("gallery-bottom-bar")
        fun bounds() = rule.onNodeWithContentDescription("Albums").fetchSemanticsNode().boundsInRoot
        val rest = bounds()
        rule.mainClock.autoAdvance = false
        try {
            bar.performTouchInput { down(center); moveTo(center.copy(y = -height * .4f)) }
            rule.mainClock.advanceTimeBy(220)
            val up = bounds()
            assertTrue("Upward pull should lift the tab", up.center.y < rest.center.y)
            assertTrue("Upward pull should elongate the tab", up.height / up.width > rest.height / rest.width)
            bar.performTouchInput { moveTo(center.copy(x = center.x + width * .12f)) }
            rule.mainClock.advanceTimeBy(260)
            val side = bounds()
            assertTrue("Horizontal drag should elongate the tab", side.width / side.height > rest.width / rest.height)
            bar.performTouchInput { up() }
            rule.mainClock.advanceTimeBy(1100)
            assertEquals(rest, bounds())
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun navigationIconColorsPreviewTheHoveredTabBeforeRelease() {
        var selected by mutableStateOf(GalleryTab.Photos)
        var changes = 0
        var primary = androidx.compose.ui.graphics.Color.Unspecified
        rule.setContent { GalleryTheme {
            primary = MaterialTheme.colorScheme.primary
            GalleryBottomBar(selected, true, onTabSelected = { changes++; selected = it })
        } }
        rule.mainClock.autoAdvance = false
        fun primaryPixels(label: String): Int {
            val pixels = rule.onNodeWithContentDescription(label).captureToImage().toPixelMap()
            return (0 until pixels.height).sumOf { y -> (0 until pixels.width).count { x ->
                val p = pixels[x, y]
                kotlin.math.abs(p.red - primary.red) < .025f && kotlin.math.abs(p.green - primary.green) < .025f &&
                    kotlin.math.abs(p.blue - primary.blue) < .025f
            } }
        }
        val inactive = primaryPixels("Albums")
        val bar = rule.onNodeWithTag("gallery-bottom-bar")
        bar.performTouchInput { down(Offset(width / 6f, height / 2f)); moveTo(Offset(width / 2f, height / 2f)); advanceEventTime(250) }
        rule.mainClock.advanceTimeBy(300)
        assertTrue("Albums icon should be painted while the finger is still down", primaryPixels("Albums") > inactive + 4)
        rule.runOnIdle { assertEquals(0, changes); assertEquals(GalleryTab.Photos, selected) }
        bar.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(300)
        rule.runOnIdle { assertEquals(1, changes); assertEquals(GalleryTab.Albums, selected) }
        rule.mainClock.autoAdvance = true
    }

    @Test fun unifiedSearchReadsCachedTextNamesAndPlacesWithoutIncludingHiddenMedia() = runBlocking {
        val context = placesContext(app, "unified-search-$key")
        val docs = com.example.nativegallery.data.DocumentPhotoRepository(context)
        try { docs.recordSinglePassBatch(listOf(media[0] to com.example.nativegallery.data.LocalTextResult("alpha-ticket reference", emptyList()),
            media[2] to com.example.nativegallery.data.LocalTextResult("confidential-only", emptyList()))) }
        finally { docs.close() }
        val captures = com.example.nativegallery.data.ScreenshotRepository(context)
        try { captures.recordSinglePassBatch(listOf(media[3] to com.example.nativegallery.data.LocalTextResult("concert-ticket qrpass", emptyList()))) }
        finally { captures.close() }
        val places = com.example.nativegallery.data.PlacesRepository(context)
        places.saveLocationBatch(listOf(media[1] to com.example.nativegallery.data.PhotoLocation(24.86, 67.01, "Karachi")), true)
        val manual = com.example.nativegallery.data.ManualPlacesRepository(context)
        manual.save(null, "LakeTown", listOf(media[0]))
        manual.save(null, "VaultCity", listOf(media[2]))
        val visible = listOf(media[0], media[1], media[3])
        val person = com.example.nativegallery.data.PersonGroup("person:fixture", requireNotNull(media[0].contentUri), listOf(media[0]))
        com.example.nativegallery.data.PhotoAnalysisWork.setUiVisible(true)
        com.example.nativegallery.data.PhotoAnalysisWork.setInteractionBusy(true)
        try {
            val terms = kotlinx.coroutines.withTimeout(10_000) {
                com.example.nativegallery.data.UnifiedGallerySearchRepository(context).loadTerms(visible,
                    listOf(Album(person.id, "Aisha", 1, listOf(media[0].id))), listOf(person))
            }
            assertFalse(terms.partial)
            val index = GallerySearchIndex.build(visible, emptyList(), terms.textByMediaId)
            assertEquals(listOf(media[0].id), index.search("Aisha LakeTown alpha-ticket").mediaItems.map { it.id })
            assertEquals(listOf(media[1].id), index.search("Karachi").mediaItems.map { it.id })
            assertEquals(listOf(media[3].id), index.search("qrpass").mediaItems.map { it.id })
            assertTrue(index.search("confidential-only").mediaItems.isEmpty())
            assertTrue(index.search("VaultCity").mediaItems.isEmpty())
        } finally {
            com.example.nativegallery.data.PhotoAnalysisWork.setInteractionBusy(false)
            com.example.nativegallery.data.PhotoAnalysisWork.setUiVisible(false)
        }
    }

    @Test fun burstSuggestionIsCachedAndDoesNotChangeTheSelectedPhotoUntilRequested() {
        val file = File(directory, "clear-burst.jpg")
        fun writeClear(clear: Boolean) {
            val bitmap = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(240 * 320) { at -> if (!clear) Color.BLACK else if ((at % 240 / 5 + at / 240 / 5) % 2 == 0) Color.rgb(80,80,80) else Color.rgb(176,176,176) }
            bitmap.setPixels(pixels,0,240,0,0,240,320)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,95,it) }; bitmap.recycle()
        }
        writeClear(true)
        val clear = media[1].copy(id = "clear-burst-$key", title = "Clear burst fixture", width = 240, height = 320,
            contentUri = FileProvider.getUriForFile(app, "${app.packageName}.private_shares", file))
        val photos = listOf(media[0], clear)
        val context = placesContext(app, "burst-quality-$key")
        var decodes = 0
        val repository = com.example.nativegallery.data.BurstQualityRepository(context)
        val first = runBlocking { repository.suggest(photos, awaitPermit = { decodes++ }) }
        assertEquals(clear.id, first?.mediaId); assertEquals(2, decodes)
        decodes = 0
        runBlocking { com.example.nativegallery.data.BurstQualityRepository(context).suggest(photos, awaitPermit = { decodes++ }) }
        assertEquals(0, decodes)
        rule.setContent { GalleryTheme { CompositionLocalProvider(LocalContext provides context) {
            BurstReviewOverlay(photos, photos[0], 1600, {}, {})
        } } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Suggested frame 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithContentDescription(photos[0].title).onFirst().assertIsDisplayed()
        rule.onNodeWithText("View").performClick()
        rule.onAllNodesWithContentDescription(clear.title).onFirst().assertIsDisplayed()
        save("burst-review", "feature-ui-burst-suggestion.png")
        writeClear(false)
        decodes = 0
        val updated = runBlocking { repository.suggest(listOf(media[0], clear.copy(dateModifiedMillis = 1000)), awaitPermit = { decodes++ }) }
        assertEquals(1, decodes); assertEquals(media[0].id, updated?.mediaId)
    }

    @Test fun burstReviewAnimatesCloseAndBackWithoutDismissingTheViewer() {
        runBlocking { prefetchMediaThumbnails(app, media.take(2), listOf(1600), maxItems = 2) }
        var visible by mutableStateOf(true)
        var closes = 0
        var viewerBacks = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        rule.mainClock.autoAdvance = false
        rule.setContent { GalleryTheme {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            BackHandler { viewerBacks++ }
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.DarkGray).testTag("burst-transition-host")) {
                Text("Photo viewer underneath")
                if (visible) BurstReviewOverlay(media.take(2), media[0], 1600, { closes++; visible = false }, {})
            }
        } }
        rule.mainClock.advanceTimeBy(64)
        save("burst-transition-host", "feature-ui-burst-enter.png")
        rule.mainClock.advanceTimeBy(300)
        save("burst-transition-host", "feature-ui-burst-open.png")
        rule.onNodeWithContentDescription("Close burst review").performClick()
        rule.mainClock.advanceTimeBy(64)
        rule.runOnIdle { assertEquals(0, closes); requireNotNull(dispatcher).onBackPressed() }
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithTag("burst-review").assertExists()
        rule.runOnIdle { assertEquals(0, closes); assertEquals(0, viewerBacks) }
        save("burst-transition-host", "feature-ui-burst-exit.png")
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("burst-review").assertDoesNotExist()
        rule.onNodeWithText("Photo viewer underneath").assertIsDisplayed()
        rule.runOnIdle { assertEquals(1, closes); visible = true }
        rule.mainClock.advanceTimeBy(300)
        rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithTag("burst-review").assertExists()
        rule.runOnIdle { assertEquals(1, closes); assertEquals(0, viewerBacks) }
        rule.mainClock.advanceTimeBy(300)
        rule.runOnIdle { assertEquals(2, closes); requireNotNull(dispatcher).onBackPressed(); assertEquals(1, viewerBacks) }
        rule.mainClock.autoAdvance = true
    }

    @Test fun burstMainPhotoChangeWaitsForExitAndKeepsViewerOpen() {
        val shots = media.take(2)
        var main by mutableStateOf(shots[0].copy(isBurst = true, burstCount = 2, burstGroupId = "fixture-burst", burstItems = shots))
        var viewerCloses = 0
        var mainChanges = 0
        rule.mainClock.autoAdvance = false
        rule.setContent { GalleryTheme {
            PhotoViewerOverlay(listOf(main), main, true, onClose = { _, _, _ -> viewerCloses++ }, onDelete = { _, _ -> },
                onCurrentMediaChanged = { updated -> if (main.id != updated.id) mainChanges++; main = updated })
        } }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Burst (2)").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("burst-shot-${shots[1].id}").performClick()
        rule.onNodeWithText("Set as main").performClick()
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithTag("burst-review").assertExists()
        rule.runOnIdle { assertEquals(shots[0].id, main.id); assertEquals(0, mainChanges) }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("burst-review").assertDoesNotExist()
        rule.runOnIdle { assertEquals(shots[1].id, main.id); assertEquals(1, mainChanges); assertEquals(0, viewerCloses) }
        rule.onNodeWithText("Burst (2)").assertIsDisplayed()
        rule.mainClock.autoAdvance = true
    }

    @Test fun burstReviewSurvivesOneHundredOpenSelectAndDismissCycles() {
        runBlocking { prefetchMediaThumbnails(app, media.take(2), listOf(1600), maxItems = 2) }
        var visible by mutableStateOf(false)
        var closes = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        rule.mainClock.autoAdvance = false
        rule.setContent { GalleryTheme {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            if (visible) BurstReviewOverlay(media.take(2), media[0], 1600, { closes++; visible = false }, {})
        } }
        repeat(100) { cycle ->
            rule.runOnIdle { visible = true }
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithTag("burst-shot-${media[1].id}").performClick()
            if (cycle % 2 == 0) rule.onNodeWithContentDescription("Close burst review").performClick()
            else rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            rule.mainClock.advanceTimeBy(64)
            rule.runOnIdle { assertTrue("Burst disappeared before exit finished on cycle $cycle", visible) }
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithTag("burst-review").assertDoesNotExist()
            rule.runOnIdle { assertEquals("Close callback count after cycle $cycle", cycle + 1, closes) }
        }
        rule.mainClock.autoAdvance = true
    }

    @Test fun savedFaceGroupsDropAmbiguousAndOutdatedMembersWithoutRescanningPhotos() = runBlocking {
        val preferences = "clean-people-$key"
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getNoBackupFilesDir() = directory
            override fun getSharedPreferences(name: String?, mode: Int) = app.getSharedPreferences(preferences, mode)
        }
        val repository = com.example.nativegallery.data.PeopleRepository(context).apply { enabled = true }
        val photos = media.mapIndexed { index, item -> item.copy(sortTimestampMillis = 1000L - index) }
        val faceDir = File(directory, "people-v1").apply { mkdirs() }
        val angles = listOf(0.0, 80.0, 40.0, 0.0)
        photos.forEachIndexed { index, _ ->
            val bitmap = Bitmap.createBitmap(112,112,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            File(faceDir, "clean-$index.jpg").outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,95,it) }; bitmap.recycle()
        }
        repository.saveRecordsOnly(photos.mapIndexed { index, photo ->
            val angle = Math.toRadians(angles[index])
            photo.id to com.example.nativegallery.data.IndexedPhoto(repository.photoFingerprint(photo),
                listOf(com.example.nativegallery.data.IndexedFace("clean-$index", floatArrayOf(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()))))
        }.toMap())
        val current = photos.mapIndexed { index, photo -> if (index == 3) photo.copy(dateModifiedMillis = 9000L) else photo }
        val entries = org.json.JSONArray()
        current.forEach { entries.put(org.json.JSONObject().put("id", it.id).put("revision", repository.photoFingerprint(it))) }
        File(faceDir,"groups.json").writeText(org.json.JSONArray().put(org.json.JSONObject().put("id","person:clean-0")
            .put("cover","clean-0.jpg").put("photos",entries)).toString())
        app.getSharedPreferences(preferences,0).edit().putInt("group_policy_version",0).commit()
        try {
            val cleaned = repository.cachedGroups(current)
            assertTrue("Unsupported one-photo groups should be hidden after cached cleanup", cleaned.isEmpty())
            assertTrue(current.all { File(directory,it.title).isFile })
            assertEquals(com.example.nativegallery.data.FaceClusterIndex.POLICY_VERSION,
                app.getSharedPreferences(preferences,0).getInt("group_policy_version",0))
        } finally { app.deleteSharedPreferences(preferences) }
    }

    @Test fun refreshedPhotosKeepTheViewedPhotoAndAnimateOnlyAdditions() {
        val original = (0 until 40).map { media[it % media.size].copy(id = "original-$it") }
        val added = (0 until 6).map { media[it % media.size].copy(id = "new-$it") }
        var incoming by mutableStateOf(original)
        lateinit var list: LazyListState
        var presentation: AnimatedMediaList? = null
        rule.setContent { GalleryTheme {
            val shown = rememberAnimatedMediaRemoval(incoming)
            presentation = shown
            list = rememberLazyListState(initialFirstVisibleItemIndex = 12)
            val starts = remember(shown.items) { shown.items.indices.toList() }
            PreserveMediaRefreshAnchor(shown.items, starts, list, Unit) { id ->
                shown.items.indexOfFirst { it.id == id }.takeIf { it >= 0 }
            }
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                items(shown.items.size) { index -> Text(shown.items[index].id, Modifier.height(76.dp)) }
            }
        } }
        rule.mainClock.autoAdvance = false
        try {
            val anchor = original[list.firstVisibleItemIndex].id
            rule.runOnUiThread { incoming = added + original }
            repeat(4) { rule.mainClock.advanceTimeByFrame() }
            assertEquals(added.map { it.id }.toSet(), presentation!!.arriving)
            assertEquals(anchor, presentation!!.items[list.firstVisibleItemIndex].id)
            rule.mainClock.advanceTimeBy(640)
            assertTrue(presentation!!.arriving.isEmpty())
            assertEquals(anchor, presentation!!.items[list.firstVisibleItemIndex].id)
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun cachedCleanupCombinesDuplicatePeopleAndHidesSingletons() = runBlocking {
        val preferences = "deduplicated-people-$key"
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getNoBackupFilesDir() = directory
            override fun getSharedPreferences(name: String?, mode: Int) = app.getSharedPreferences(preferences, mode)
        }
        val repository = com.example.nativegallery.data.PeopleRepository(context).apply { enabled = true }
        val angles = listOf(0.0, 60.0, 15.0, 45.0, 30.0, 180.0, 180.0, 270.0)
        val photos = angles.indices.map { index -> media[index % media.size].copy(
            id = "dedup-$index", sortTimestampMillis = 1000L - index) }
        val faceDir = File(directory, "people-v1").apply { mkdirs() }
        val crop = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        try {
            photos.indices.forEach { index -> File(faceDir, "dedup-$index.jpg").outputStream().use {
                crop.compress(Bitmap.CompressFormat.JPEG, 95, it)
            } }
            repository.saveRecordsOnly(photos.mapIndexed { index, photo ->
                val angle = Math.toRadians(angles[index])
                photo.id to com.example.nativegallery.data.IndexedPhoto(repository.photoFingerprint(photo),
                    listOf(com.example.nativegallery.data.IndexedFace("dedup-$index",
                        floatArrayOf(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()))))
            }.toMap())
            repository.namePerson("person:dedup-0", "Aisha")
            val groups = kotlinx.coroutines.withTimeout(10_000) { repository.cachedGroups(photos) }
            assertEquals(listOf(2, 4), groups.map { it.photos.size }.sorted())
            val named = groups.single { it.id == "person:dedup-0" }
            assertEquals(setOf("dedup-0", "dedup-1", "dedup-2", "dedup-3"), named.photos.map { it.id }.toSet())
            assertEquals("Aisha", repository.personNames()[named.id])
            assertEquals(8, repository.indexedIds(photos).size)
            val allGroups = repository.cachedGroups(photos, minimumPhotos = 1)
            assertEquals(listOf(1, 2, 4), allGroups.map { it.photos.size }.sorted())
            assertEquals(allGroups.map { it.id }.toSet(), repository.refreshCoverPhotos(photos).map { it.id }.toSet())
        } finally { crop.recycle(); app.deleteSharedPreferences(preferences) }
    }

    @Test fun cachedFacesRescanCompletesAndChoosesAClearCoverWhileAutomaticWorkIsPaused() {
        val name = "$preferenceName-people"
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getNoBackupFilesDir() = directory
            override fun getSharedPreferences(key: String?, mode: Int) = app.getSharedPreferences(name, mode)
        }
        val repository = com.example.nativegallery.data.PeopleRepository(context).apply { enabled = true }
        val photos = media.take(2).mapIndexed { index, item -> item.copy(sortTimestampMillis = 1000L - index) }
        val faceDir = File(directory, "people-v1").apply { mkdirs() }
        for (index in 0..1) {
            val bitmap = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(112 * 112) { pixel -> if (index == 0) Color.rgb(5, 5, 5) else
                if ((pixel / 112 + pixel % 112) % 4 < 2) Color.rgb(80, 80, 80) else Color.rgb(180, 180, 180) }
            bitmap.setPixels(pixels, 0, 112, 0, 0, 112, 112)
            File(faceDir, "cover-$index.jpg").outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
        }
        runBlocking { repository.saveRecordsOnly(photos.mapIndexed { index, photo -> photo.id to
            com.example.nativegallery.data.IndexedPhoto(repository.photoFingerprint(photo),
                listOf(com.example.nativegallery.data.IndexedFace("cover-$index", floatArrayOf(1f, 0f, 0f)))) }.toMap()) }
        var current: PeopleState? = null
        com.example.nativegallery.data.PhotoAnalysisWork.setPeopleAllowed(false)
        try {
            rule.setContent { GalleryTheme {
                val state = rememberPeopleState(repository, photos, true); current = state
                PeopleSection(state, state.groups, { _, _ -> })
            } }
            rule.waitUntil(10_000) { current?.loaded == true && current?.scanned == 2 }
            rule.onNodeWithText("Scan").performClick()
            rule.waitUntil(10_000) { current?.groups?.size == 1 && current?.scanning == false }
            assertEquals(2, current!!.scanned)
            assertTrue(current!!.groups.single().thumbnail.path!!.endsWith("cover-1.jpg"))
            rule.onNodeWithContentDescription("Person 1").assertIsDisplayed()
            rule.onNodeWithText("Person 1").performTouchInput { longClick() }
            rule.onNodeWithText("Name").performTextInput("Aisha")
            rule.onNodeWithText("Save").performClick()
            rule.waitUntil(5_000) { current?.names?.values?.contains("Aisha") == true }
            rule.onNodeWithContentDescription("Aisha").assertIsDisplayed()
            assertTrue(repository.personNames().values.contains("Aisha"))
            val originalId = current!!.groups.single().id
            val newer = media[2].copy(sortTimestampMillis = 2000L)
            File(faceDir,"cover-1.jpg").copyTo(File(faceDir,"newer-face.jpg"))
            runBlocking {
                repository.saveRecordsOnly(mapOf(newer.id to com.example.nativegallery.data.IndexedPhoto(repository.photoFingerprint(newer),
                    listOf(com.example.nativegallery.data.IndexedFace("newer-face",floatArrayOf(1f,0f,0f))))))
                val refreshed = repository.refreshCoverPhotos(photos + newer)
                assertEquals(originalId,refreshed.single().id)
                assertEquals("Aisha",repository.personNames()[refreshed.single().id])
            }
        } finally { app.deleteSharedPreferences(name) }
    }

    @Test fun placesOverviewCanZoomAndOpenPhotosFromAGpsPin() {
        val photo = media.first()
        ExifInterface(File(directory, photo.title)).apply {
            setLatLong(24.86, 67.01)
            saveAttributes()
        }
        val preferences = "places-ui-$key"
        try {
            rule.setContent { GalleryTheme {
                val activityContext = LocalContext.current
                val context = remember(activityContext) {
                    object : ContextWrapper(activityContext) {
                        override fun getApplicationContext() = this
                        override fun getDatabasePath(name: String) = File(directory, name)
                        override fun getSharedPreferences(name: String?, mode: Int) = app.getSharedPreferences(preferences, mode)
                        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?) =
                            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
                        override fun openOrCreateDatabase(
                            name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?
                        ) = SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
                    }
                }
                CompositionLocalProvider(LocalContext provides context) {
                    PlacesScreen(listOf(photo), {}, { _, _, _, _ -> })
                }
            } }
            val map = rule.onNodeWithTag("places-map")
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("places-map").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription("Zoom in").performClick()
            rule.onNodeWithContentDescription("Zoom out").assertIsEnabled()
            rule.onNodeWithContentDescription("Fit all places").performClick()
            map.performTouchInput { click(center) }
            rule.onNodeWithText("Open in Maps").assertIsDisplayed()
            rule.onNodeWithContentDescription(photo.title).assertIsDisplayed()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Karachi", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("24.86° N, 67.01° E").assertDoesNotExist()
        } finally {
            app.deleteSharedPreferences(preferences)
        }
    }

    @Test fun placesReturnsToTheSameGridAndOverviewPositions() {
        val preferences = "places-return-$key"
        val photos = (0..5).flatMap { region ->
            val file = File(directory, "place-$region.jpg")
            File(directory, media[0].title).copyTo(file)
            ExifInterface(file).apply { setLatLong(10.0 + region * 6, 20.0 + region * 10); saveAttributes() }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.private_shares", file)
            (0..25).map { index -> media[0].copy(id = "place-$region-$index", title = "Place $region photo $index", contentUri = uri,
                sortTimestampMillis = media[0].sortTimestampMillis + region * 86_400_000L + index * 60_000L) }
        }
        var viewerOpen by mutableStateOf(false)
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        try {
            rule.setContent { GalleryTheme {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                BackHandler(viewerOpen) { viewerOpen = false }
                val base = LocalContext.current
                val isolated = remember(base) { placesContext(base, preferences) }
                CompositionLocalProvider(LocalContext provides isolated) {
                    PlacesScreen(photos, {}, { _, _, _, _ -> viewerOpen = true }, viewerOpen)
                }
            } }
            rule.waitUntil(15_000) { rule.onAllNodesWithText("6 places · 156 geotagged photos").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("places-list").performScrollToNode(hasTestTag("place-card-place:place-2-25"))
            val card = rule.onNodeWithTag("place-card-place:place-2-25")
            val overviewPosition = card.fetchSemanticsNode().boundsInRoot
            card.performClick()
            rule.onNodeWithTag("place-photos").performScrollToIndex(24)
            val photo = rule.onNodeWithContentDescription("Place 2 photo 1")
            val gridPosition = photo.fetchSemanticsNode().boundsInRoot
            photo.performClick()
            rule.runOnIdle { assertTrue(viewerOpen); requireNotNull(dispatcher).onBackPressed() }
            rule.runOnIdle { assertFalse(viewerOpen) }
            assertEquals(gridPosition, photo.fetchSemanticsNode().boundsInRoot)
            rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            assertEquals(overviewPosition, card.fetchSemanticsNode().boundsInRoot)
            card.performClick()
            photo.assertIsDisplayed()
            assertEquals(gridPosition, photo.fetchSemanticsNode().boundsInRoot)
        } finally { app.deleteSharedPreferences(preferences) }
    }

    @Test fun privateReviewStaysVisibleWithLargeTextAndGivesHaptics() {
        val model = PrivateSharingViewModel(app, SavedStateHandle()); own(model)
        var haptics = 0
        val feedback = object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { haptics++ } }
        instrumentation.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
            fontResources = activity.resources
            fontConfiguration = android.content.res.Configuration(activity.resources.configuration)
            @Suppress("DEPRECATION")
            activity.resources.updateConfiguration(android.content.res.Configuration(activity.resources.configuration).apply { fontScale = 1.4f }, activity.resources.displayMetrics)
        }
        rule.setContent { GalleryTheme {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                PrivateSharingDialog(key, media.take(2).map { it.id }, media, {}, model)
            }
        } }
        rule.waitUntil(30_000) { model.uiState.value.preview != null && !model.uiState.value.rendering }
        val area = rule.onNodeWithTag("private-preview-area").fetchSemanticsNode().boundsInRoot
        assertTrue(area.height > 100 && area.width > 100)
        rule.onNodeWithText("Solid covers").performScrollTo().performClick()
        rule.waitUntil(10_000) { !model.uiState.value.rendering }
        rule.runOnIdle { assertEquals(1, haptics) }
        rule.onNodeWithContentDescription("Selected photo 2 of 2").performClick()
        rule.waitUntil(30_000) { model.uiState.value.index == 1 && model.uiState.value.preview != null && !model.uiState.value.rendering }
        rule.onNodeWithText("Previous").assertIsDisplayed()
        rule.onNodeWithText("Share 2 copies").assertIsDisplayed()
        save("useful-feature-dialog", "feature-ui-private-large-font-fixture.png")
    }
}
