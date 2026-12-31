@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.*
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.ui.components.*
import com.example.nativegallery.ui.theme.GalleryTheme
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class RefreshAndSearchDeviceTest {
    @get:Rule val rule = createComposeRule()
    @Before fun awake() = TestScreenAwake.enable()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun searchKeepsItsViewportAndGivesTheFirstGlyphRoomWhileTypingAndClearing() {
        var query by mutableStateOf("")
        rule.setContent { GalleryTheme(darkTheme = true) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp)) {
                SearchPill(query = query, onQueryChange = { query = it })
            }
        } }
        val field = rule.onNode(hasSetTextAction())
        val initial = field.fetchSemanticsNode().boundsInRoot
        field.performClick().performTextInput("W")
        assertEquals(initial, field.fetchSemanticsNode().boundsInRoot)
        val image = field.captureToImage().asAndroidBitmap()
        var firstInk = image.width
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val pixel = image.getPixel(x, y)
            if (Color.red(pixel) > 180 && Color.green(pixel) > 180 && Color.blue(pixel) > 180) firstInk = minOf(firstInk, x)
        }
        assertTrue("The first glyph must have an inset, not hit the clipping edge: $firstInk", firstInk >= 2 && firstInk < image.width / 2)
        field.performTextInput("orld")
        assertEquals("World", query)
        assertEquals(initial, field.fetchSemanticsNode().boundsInRoot)
        field.performImeAction()
        field.assertIsNotFocused()
        assertEquals(initial, field.fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", query)
        assertEquals(initial, field.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun retainedPhotoTileUsesTheLatestViewerAndItems() {
        val first = com.example.nativegallery.model.MediaItem("retained", "generated",
            com.example.nativegallery.model.MediaType.Photo, "Retained photo", "Today",
            imageRes = com.example.nativegallery.R.drawable.ic_launcher_foreground)
        val second = first.copy(id = "new", title = "New photo")
        var changed by mutableStateOf(false)
        val opens = mutableListOf<String>()
        rule.setContent { GalleryTheme {
            val updated = changed
            PhotosScreen(if (updated) listOf(first, second) else listOf(first),
                contentPadding = PaddingValues(0.dp), listState = rememberLazyListState(),
                onMediaClickWithItems = { item, items, _, _, _ ->
                    opens += "$updated-${item.id}-${items.size}"
                })
        } }
        rule.onNodeWithContentDescription("Retained photo").performClick()
        rule.runOnIdle { changed = true }
        rule.onNodeWithContentDescription("New photo").assertExists()
        rule.onNodeWithContentDescription("Retained photo").performClick()
        rule.runOnIdle { assertEquals(listOf("false-retained-1", "true-retained-2"), opens) }
    }

    @Test fun photosSearchHasAnIntermediateDismissalAndDoesNotReopenAfterClearingFocus() {
        var query by mutableStateOf("")
        val photo = com.example.nativegallery.model.MediaItem("search-fixture", "generated", com.example.nativegallery.model.MediaType.Photo, "World", "Today")
        var items by mutableStateOf(listOf(photo))
        rule.setContent { GalleryTheme {
            PhotosScreen(items, contentPadding = PaddingValues(0.dp), listState = rememberLazyListState(),
                searchQuery = query, onSearchQueryChange = { query = it; items = if (it.isEmpty()) listOf(photo) else emptyList() })
        } }
        rule.onNodeWithContentDescription("Search").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performClick()
        val before = rule.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        rule.onNode(hasSetTextAction()).performTextInput("World")
        assertEquals("Empty search results must not move the search field", before, rule.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot)
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithContentDescription("Close search").performClick()
            rule.mainClock.advanceTimeBy(64)
            rule.onNode(hasSetTextAction()).assertExists()
            rule.mainClock.advanceTimeBy(800)
            rule.onNode(hasSetTextAction()).assertDoesNotExist()
            assertEquals("", query)
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun captionsStayCenteredAbovePhotosAndAlbums() {
        var albums by mutableStateOf(false)
        var completion = CompletableDeferred<Boolean>()
        lateinit var view: View
        rule.setContent {
            val current = LocalView.current
            SideEffect { view = current }
            GalleryTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("refresh-page")) {
                    if (albums) {
                        AlbumsScreen(listOf(Album("demo", "Fixture", 2, emptyList())), AlbumLayoutMode.Basic,
                            {}, {}, {}, {}, onAlbumClick = { _, _ -> }, onAlbumBoundsChanged = { _, _ -> },
                            contentPadding = PaddingValues(0.dp), listState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
                            refreshStyle = GalleryRefreshStyle.BalloonPop, refreshAction = { completion.await() })
                    } else {
                        PhotosScreen(emptyList(), contentPadding = PaddingValues(0.dp), listState = rememberLazyListState(),
                            refreshStyle = GalleryRefreshStyle.SyncSpin, refreshAction = { completion.await() })
                    }
                }
            }
        }
        for (title in listOf("Photos", "Albums")) {
            rule.runOnIdle { albums = title == "Albums"; completion = CompletableDeferred() }
            val page = rule.onNodeWithTag("refresh-page")
            page.performTouchInput { swipe(Offset(center.x, height * .28f), Offset(center.x, height * .88f), 480) }
            rule.waitUntil(5000) { rule.onAllNodesWithText("Syncing library", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            val header = rule.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
            val caption = rule.onNodeWithTag("refresh-caption", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val middle = page.fetchSemanticsNode().boundsInRoot.center.x
            assertEquals(middle, caption.center.x, 1.1f)
            assertTrue("Caption must clear $title", caption.bottom < header)
            val frame = captureEditorScreen(rule, view)
            File(context.getExternalFilesDir(null), "refresh-$title.png").outputStream().use {
                frame.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            frame.recycle()
            completion.complete(true)
            if (!albums) Thread.sleep(1900)
        }
    }

    @Test fun everyRefreshStyleFollowsTheRealGestureAndWaitsForCompletionBeforeItsCheckmark() {
        var style by mutableStateOf(GalleryRefreshStyle.SyncSpin)
        var completion = CompletableDeferred<Boolean>()
        var requests = 0
        lateinit var view: View
        rule.setContent {
            val current = LocalView.current; SideEffect { view = current }
            GalleryTheme(darkTheme = true) {
                GalleryRefreshBox(style, { requests++; completion.await() }, Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("refresh-list")) {
                        items(30) { Text("Generated row $it", Modifier.fillMaxWidth().height(100.dp).padding(24.dp)) }
                    }
                }
            }
        }
        val evidence = File(context.getExternalFilesDir(null), "refresh-verification").apply { mkdirs() }
        val windowInsets = view.rootWindowInsets
        val cameraBottom = maxOf(windowInsets?.systemWindowInsetTop ?: 0, windowInsets?.displayCutout?.safeInsetTop ?: 0)
        val initialFrame = captureEditorScreen(rule, view)
        val cameraSamples = listOf(.46f, .5f, .54f).flatMap { x -> listOf(.25f, .5f, .8f).map { y ->
            val px = (initialFrame.width * x).toInt()
            val py = (cameraBottom * y).toInt().coerceIn(0, initialFrame.height - 1)
            Triple(px, py, initialFrame.getPixel(px, py))
        } }
        initialFrame.recycle()
        fun save(name: String) {
            val frame = captureEditorScreen(rule, view)
            for ((x, y, before) in cameraSamples) {
                val after = frame.getPixel(x, y)
                val change = kotlin.math.abs(Color.red(before) - Color.red(after)) +
                    kotlin.math.abs(Color.green(before) - Color.green(after)) + kotlin.math.abs(Color.blue(before) - Color.blue(after))
                assertTrue("Refresh artwork must leave the camera area clear: $name", change <= 12)
            }
            val art = rule.onNodeWithTag("refresh-art-${style.name}").fetchSemanticsNode().boundsInWindow
            val caption = rule.onNodeWithTag("refresh-caption", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
            assertEquals("Center caption under icon", art.center.x, caption.center.x, 1.5f)
            assertTrue("Keep type below the artwork", caption.top >= art.bottom - 1f)
            val density = context.resources.displayMetrics.density
            assertTrue("Refresh artwork should be compact", art.width <= 40f * density + 1f)
            val insets = view.rootWindowInsets
            val safeTop = maxOf(insets?.systemWindowInsetTop ?: 0, insets?.displayCutout?.safeInsetTop ?: 0)
            assertTrue("Artwork must stay below the camera cutout", art.top >= safeTop)
            if (name.endsWith("-updated")) {
                val bounds = rule.onNodeWithTag("refresh-art-${style.name}").fetchSemanticsNode().boundsInWindow
                var ink = 0
                for (y in bounds.top.toInt().coerceAtLeast(0) until bounds.bottom.toInt().coerceAtMost(frame.height)) {
                    for (x in bounds.left.toInt().coerceAtLeast(0) until bounds.right.toInt().coerceAtMost(frame.width)) {
                        val pixel = frame.getPixel(x, y)
                        if (Color.red(pixel) > 140 && Color.blue(pixel) > 140 && Color.green(pixel) > 120) ink++
                    }
                }
                assertTrue("The completion checkmark must be drawn before the indicator exits", ink > 20)
            }
            File(evidence, "$name.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
            frame.recycle()
        }
        rule.onNodeWithTag("refresh-list").performTouchInput { swipe(Offset(center.x, 180f), Offset(center.x, 230f), 200) }
        rule.runOnIdle { assertEquals("A cancelled short pull must not start work", 0, requests) }
        for ((index, chosen) in GalleryRefreshStyle.entries.withIndex()) {
            rule.runOnIdle { style = chosen; completion = CompletableDeferred() }
            rule.onNodeWithTag("refresh-list").performTouchInput {
                down(Offset(center.x, height * .15f))
                moveTo(Offset(center.x, height * .35f))
                moveTo(Offset(center.x, height * .55f))
                moveTo(Offset(center.x, height * .8f))
            }
            save("${chosen.name}-pulling")
            rule.onNodeWithTag("refresh-list").performTouchInput { up() }
            rule.waitUntil(5_000) { requests == index + 1 }
            rule.onNodeWithContentDescription("Syncing library · ${chosen.label}").assertExists()
            if (index == 0) {
                // Exceed the old fixed 800 ms timer while the actual refresh is still pending.
                Thread.sleep(1_100)
                rule.onNodeWithContentDescription("Updated · ${chosen.label}").assertDoesNotExist()
            }
            save("${chosen.name}-syncing")
            // Stop automatic clock advancement from consuming the entire completion/exit
            // while a native screenshot waits for the compositor's committed buffer.
            rule.mainClock.autoAdvance = false
            try {
                rule.runOnIdle { completion.complete(true) }
                rule.waitUntil(5_000) {
                    rule.mainClock.advanceTimeByFrame()
                    rule.onAllNodesWithContentDescription("Updated · ${chosen.label}").fetchSemanticsNodes().isNotEmpty()
                }
                rule.mainClock.advanceTimeBy(300)
                rule.onNodeWithContentDescription("Updated · ${chosen.label}").assertExists()
                save("${chosen.name}-updated")
            } finally { rule.mainClock.autoAdvance = true }
            Thread.sleep(850)
        }
        assertEquals(4, requests)
    }

    @Test fun rapidSearchDismissalCancelsThePendingFocusRequest() {
        rule.setContent { GalleryTheme {
            PhotosScreen(emptyList(), contentPadding = PaddingValues(0.dp), listState = rememberLazyListState())
        } }
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithContentDescription("Search").performClick()
            rule.mainClock.advanceTimeByFrame()
            androidx.test.espresso.Espresso.pressBack()
            rule.mainClock.advanceTimeBy(900)
            Thread.sleep(250)
            rule.onNode(hasSetTextAction()).assertDoesNotExist()
            rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun failedRefreshDoesNotAnnounceUpdated() {
        rule.setContent { GalleryTheme {
            GalleryRefreshBox(GalleryRefreshStyle.SyncSpin, { false }, Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize().testTag("failed-refresh-list")) {
                    items(20) { Text("Generated row $it", Modifier.height(100.dp)) }
                }
            }
        } }
        rule.onNodeWithTag("failed-refresh-list").performTouchInput {
            swipe(Offset(center.x, height * .15f), Offset(center.x, height * .8f), 500)
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Couldn't refresh · Sync spin").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Updated · Sync spin").assertDoesNotExist()
    }

    @Test fun everyStyleHasVisibleMotionAndContinuousReleaseAndCompletionFrames() {
        var style by mutableStateOf(GalleryRefreshStyle.SyncSpin)
        var phase by mutableStateOf(RefreshPhase.Idle)
        rule.setContent { GalleryTheme(darkTheme = true) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(40.dp)) {
                RefreshArtwork(style, { 1f }, phase, Modifier.size(38.dp))
            }
        } }
        rule.mainClock.autoAdvance = false
        val evidence = File(context.getExternalFilesDir(null), "refresh-motion-verification").apply { mkdirs() }
        fun frame(label: String): Bitmap {
            val bitmap = rule.onNodeWithTag("refresh-art-${style.name}").captureToImage().asAndroidBitmap()
            File(evidence, "${style.name}-$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return bitmap
        }
        fun changed(a: Bitmap, b: Bitmap): Int {
            var pixels = 0
            for (y in 0 until a.height) for (x in 0 until a.width) {
                val p = a.getPixel(x, y); val q = b.getPixel(x, y)
                val difference = kotlin.math.abs(Color.red(p) - Color.red(q)) + kotlin.math.abs(Color.green(p) - Color.green(q)) +
                    kotlin.math.abs(Color.blue(p) - Color.blue(q)) + kotlin.math.abs(Color.alpha(p) - Color.alpha(q))
                if (difference > 24) pixels++
            }
            return pixels
        }
        try {
            for (chosen in GalleryRefreshStyle.entries) {
                rule.runOnIdle { style = chosen; phase = RefreshPhase.Idle }
                rule.mainClock.advanceTimeBy(900)
                val pulled = frame("pull")
                rule.runOnIdle { phase = RefreshPhase.Refreshing }
                rule.mainClock.advanceTimeByFrame()
                val release = frame("release-start")
                rule.mainClock.advanceTimeBy(240)
                val moving = frame("release-middle")
                assertTrue("${style.label} must ease out of its pull pose, rather than jump on release",
                    changed(pulled, release) < changed(pulled, moving))
                rule.mainClock.advanceTimeBy(400)
                val first = frame("refresh-a")
                rule.mainClock.advanceTimeBy(240)
                val second = frame("refresh-b")
                assertTrue("${style.label} must visibly animate while work is pending", changed(first, second) > 12)
                // Cross the 1.2 s clock boundary in short steps; a wrapped clock must not
                // reset an otherwise smoothly moving pose in one large jump.
                var previous = second
                val loopChanges = mutableListOf<Int>()
                for (sample in 0 until 12) {
                    rule.mainClock.advanceTimeBy(32)
                    val next = frame("loop-$sample")
                    loopChanges += changed(previous, next)
                    if (previous !== second) previous.recycle()
                    previous = next
                }
                val typicalChange = loopChanges.sorted()[loopChanges.size / 2]
                assertTrue("${style.label} must not jump when its clock repeats: $loopChanges",
                    loopChanges.max() <= maxOf(80, typicalChange * 3))
                rule.runOnIdle { phase = RefreshPhase.Success }
                rule.mainClock.advanceTimeByFrame()
                val completionStart = frame("completion-start")
                rule.mainClock.advanceTimeBy(160)
                val completionMiddle = frame("completion-middle")
                rule.mainClock.advanceTimeBy(300)
                val complete = frame("complete")
                assertTrue("${style.label} must retain its visible pose at completion",
                    changed(previous, completionStart) < changed(previous, complete))
                assertTrue("${style.label} must show an intermediate transition to its checkmark",
                    changed(completionMiddle, previous) > 12 && changed(completionMiddle, complete) > 12)
                previous.recycle()
                listOf(pulled, release, moving, first, second, completionStart, completionMiddle, complete).forEach(Bitmap::recycle)
            }
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun allFourRefreshChoicesPersistWithoutOverwritingOtherSettings() {
        val preferencesName = "refresh-style-test-${System.nanoTime()}"
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(preferencesName, mode)
        }
        val repository = GallerySettingsRepository(isolated)
        var settings by mutableStateOf(repository.save(repository.initialSettings().copy(palette = GalleryPalette.Crimson, startVideosMuted = true)))
        try {
            assertEquals(GalleryRefreshStyle.SyncSpin, settings.refreshStyle)
            rule.setContent { GalleryTheme {
                RefreshStyleSetting(settings.refreshStyle) { settings = repository.save(settings.copy(refreshStyle = it)) }
            } }
            rule.onNodeWithTag("refresh-style-setting").performClick()
            for (style in GalleryRefreshStyle.entries) {
                rule.onNodeWithTag("refresh-style-grid").performScrollToNode(hasTestTag("refresh-choice-${style.name}"))
                rule.onNodeWithTag("refresh-choice-${style.name}").performClick()
                rule.runOnIdle {
                    val restored = GallerySettingsRepository(isolated).initialSettings()
                    assertEquals(style, restored.refreshStyle)
                    assertEquals(GalleryPalette.Crimson, restored.palette)
                    assertTrue(restored.startVideosMuted)
                }
            }
            rule.onNodeWithContentDescription("Close refresh styles").performClick()
        } finally { context.deleteSharedPreferences(preferencesName) }
    }
}
