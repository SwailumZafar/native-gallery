package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/** Generated fixtures and captures remain available for future testing; Gallery exports are copies. */
class CollageMotionDeviceTest {
    @Test fun backProtectsChangedLayoutUntilDiscardIsConfirmed() {
        rule.onNodeWithText("1:1").performScrollTo().performClick()
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithText("Keep editing").performClick()
        rule.onNodeWithText("1:1").assertIsSelected()
        androidx.test.espresso.Espresso.pressBack()
        rule.onNodeWithText("Discard collage").performClick()
        rule.onNodeWithTag("collage-maker-screen").assertDoesNotExist()
    }

    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var host: View
    private lateinit var media: List<MediaItem>
    private lateinit var files: List<File>
    private lateinit var originalHashes: List<String>
    private val outputs = CopyOnWriteArrayList<Uri>()
    private fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    @Before fun setup() {
        TestScreenAwake.enable()
        val directory = File(context.cacheDir, "private_shares/collage-test-fixtures").apply { mkdirs() }
        files = (0..8).map { index ->
            val width = if (index % 2 == 0) 640 else 960
            val height = if (index % 2 == 0) 960 else 640
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val top = Color.HSVToColor(floatArrayOf((index * 43f + 190f) % 360f, .35f, .62f))
            val bottom = Color.HSVToColor(floatArrayOf((index * 43f + 225f) % 360f, .25f, .94f))
            paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), top, bottom, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null; paint.color = Color.argb(85, 255, 255, 255)
            canvas.drawCircle(width * .72f, height * .3f, width * .17f, paint)
            paint.color = Color.argb(55, 15, 24, 42)
            canvas.drawRect(0f, height * .67f, width.toFloat(), height.toFloat(), paint)
            paint.color = Color.WHITE; paint.textSize = 36f
            canvas.drawText("FRAME ${index + 1}", 30f, height - 45f, paint)
            File(directory, "collage-fixture-${index + 1}.jpg").also { file ->
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it) }; bitmap.recycle()
            }
        }
        originalHashes = files.map(::hash)
        media = files.mapIndexed { index, file -> MediaItem("collage-fixture-$index", "collage-fixtures", MediaType.Photo,
            file.name, "Studio test", contentUri = FileProvider.getUriForFile(context, "${context.packageName}.private_shares", file)) }
        rule.setContent {
            val view = LocalView.current; SideEffect { host = view }
            GalleryTheme(darkTheme = true) { CollageMakerScreen(media, media.take(4), onDismiss = {}, onSaved = outputs::add) }
        }
        rule.waitForIdle(); SystemClock.sleep(350)
    }
    @After fun cleanup() {
        rule.mainClock.autoAdvance = true
        outputs.forEach { context.contentResolver.delete(it, null, null) }
        assertEquals("Source fixtures must remain unchanged", originalHashes, files.map(::hash))
        // Keep generated fixture files and evidence images, as requested for future runs.
    }
    private fun tab(name: String) { rule.onNodeWithText(name).performClick(); rule.waitForIdle() }
    private fun screenshot(name: String): Bitmap {
        val image = captureEditorScreen(rule, host)
        File(context.getExternalFilesDir(null), "collage-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image
    }
    private fun difference(a: Bitmap, b: Bitmap, rect: Rect): Double {
        var sum = 0L; var count = 0
        for (y in rect.top.toInt().coerceAtLeast(0) until rect.bottom.toInt().coerceAtMost(a.height) step 8)
            for (x in rect.left.toInt().coerceAtLeast(0) until rect.right.toInt().coerceAtMost(a.width) step 8) {
                val first = a.getPixel(x,y); val second = b.getPixel(x,y)
                sum += abs(Color.red(first)-Color.red(second)) + abs(Color.green(first)-Color.green(second)) + abs(Color.blue(first)-Color.blue(second)); count++
            }
        return sum.toDouble() / count.coerceAtLeast(1) / 3
    }
    @Test fun panelTransitionsHaveIntermediatePixelsAndPreserveTheCanvasWhenReversed() {
        val canvas = rule.onNodeWithTag("collage-canvas").fetchSemanticsNode().boundsInRoot
        val controls = rule.onNodeWithTag("collage-controls").fetchSemanticsNode().boundsInWindow
        val before = screenshot("layouts")
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithText("Style").performClick(); rule.mainClock.advanceTimeBy(80)
            assertEquals("Panels keep the preview stable", canvas, rule.onNodeWithTag("collage-canvas").fetchSemanticsNode().boundsInRoot)
            val middle = screenshot("style-transition")
            rule.mainClock.advanceTimeBy(1000)
            val after = screenshot("style")
            try {
                assertTrue("Transition must leave the old pixels", difference(before, middle, controls) > .3)
                assertTrue("Transition must include a visible intermediate frame", difference(middle, after, controls) > .3)
            } finally { before.recycle(); middle.recycle(); after.recycle() }
            rule.onNodeWithText("Photos").performClick(); rule.mainClock.advanceTimeBy(64)
            rule.onNodeWithText("Layouts").performClick(); rule.mainClock.advanceTimeBy(1000)
            rule.onNodeWithText("Layouts").assertIsSelected()
            assertEquals(canvas, rule.onNodeWithTag("collage-canvas").fetchSemanticsNode().boundsInRoot)
            for (index in 1..4) rule.onNodeWithContentDescription("Collage photo $index").assertIsDisplayed()
        } finally { rule.mainClock.autoAdvance = true }
    }
    @Test fun gapAndCornersChangeThePreviewWhileTheFingerIsStillDown() {
        tab("Style")
        val gap = rule.onNodeWithContentDescription("Gap slider")
        val before = rule.onNodeWithTag("collage-frame-1").fetchSemanticsNode().boundsInWindow
        gap.performTouchInput { down(center); moveTo(Offset(width * .92f, center.y)) }
        SystemClock.sleep(80)
        val during = rule.onNodeWithTag("collage-frame-1").fetchSemanticsNode().boundsInWindow
        assertTrue("Gap updates before release", during.left > before.left + 5f)
        assertTrue(gap.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > 14f)
        gap.performTouchInput { up() }
        val first = screenshot("gap-held-result")
        val corner = rule.onNodeWithContentDescription("Corners slider")
        corner.performTouchInput { down(center); moveTo(Offset(width * .97f, center.y)) }
        SystemClock.sleep(80)
        val second = screenshot("corners-held")
        try {
            assertTrue(corner.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > 20f)
            assertTrue("Rounded corners change rendered pixels before release", difference(first, second, during) > .2)
        } finally { first.recycle(); second.recycle(); corner.performTouchInput { up() } }
    }
    @Test fun layoutsFormatsStylesAndPhotoActionsWorkAndExportTheChosenImage() {
        for (layout in CollageTemplate.entries) {
            rule.onNodeWithTag("collage-layouts").performScrollToNode(hasContentDescription("Layout ${layout.label}"))
            rule.onNodeWithContentDescription("Layout ${layout.label}").performClick().assertIsSelected()
            rule.waitForIdle()
            for (index in 1..4) rule.onNodeWithContentDescription("Collage photo $index").assertIsDisplayed()
        }
        for ((label, ratio) in listOf("1:1" to 1f, "4:5" to .8f, "9:16" to 9f/16f, "4:3" to 4f/3f)) {
            rule.onNodeWithText(label).performClick().assertIsSelected(); rule.waitForIdle()
            val bounds = rule.onNodeWithTag("collage-canvas").fetchSemanticsNode().boundsInRoot
            assertEquals("Canvas format $label", ratio, bounds.width / bounds.height, .02f)
        }
        tab("Style")
        for (name in listOf("Obsidian", "Studio", "Cream", "Crimson", "Mist", "Sage", "Lilac", "Cream"))
            rule.onNodeWithContentDescription("Backdrop $name").performScrollTo().performClick().assertIsSelected()
        for ((name, value) in listOf("Gap" to 0f, "Gap" to 18f, "Gap" to 12f, "Corners" to 0f, "Corners" to 24f, "Corners" to 20f))
            rule.onNodeWithContentDescription("$name slider").performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        rule.onNodeWithText("Fit full photos").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithText("Fill frames").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithText("Fit full photos").performClick()
        screenshot("style-configured").recycle()
        rule.onNodeWithText("Edit photos").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithTag("collage-picker").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription(media[0].title).performClick()
        rule.onNodeWithContentDescription(media[4].title).performClick()
        rule.onNodeWithText("Create collage").performClick(); rule.waitForIdle()
        tab("Photos")
        rule.onNodeWithContentDescription(media[1].title).performClick()
        rule.onNodeWithText("Replace").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithTag("collage-picker").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription(media[8].title).performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription(media[8].title).assertIsDisplayed()
        rule.onNodeWithText("Shuffle").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription(media[8].title).performClick()
        rule.onNodeWithText("Remove").performClick(); rule.waitForIdle()
        for (index in 1..3) rule.onNodeWithContentDescription("Collage photo $index").assertIsDisplayed()
        rule.onNodeWithContentDescription("Collage photo 4").assertDoesNotExist()
        for (edge in listOf(1600,2400,3200,1600)) rule.onNodeWithText("$edge px").performScrollTo().performClick().assertIsSelected()
        screenshot("photos").recycle()
        rule.onNodeWithText("Save collage · 1600 px").performClick()
        rule.waitUntil(30_000) { outputs.isNotEmpty() }
        val uri = outputs.single()
        val bitmap = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
        try {
            assertEquals(1600, bitmap.width); assertEquals(1200, bitmap.height)
            val border = bitmap.getPixel(0,0)
            assertTrue("Chosen Cream background reaches the export", abs(Color.red(border)-245)<6 && abs(Color.green(border)-239)<6 && abs(Color.blue(border)-230)<6)
        } finally { bitmap.recycle() }
        context.contentResolver.openInputStream(uri).use { input -> File(context.getExternalFilesDir(null),"collage-test-export.jpg").outputStream().use { requireNotNull(input).copyTo(it) } }
    }
}
