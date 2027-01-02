package com.example.nativegallery.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import com.example.nativegallery.data.GallerySettings
import com.example.nativegallery.data.GallerySettingsRepository
import com.example.nativegallery.data.GalleryLaunchDestination
import com.example.nativegallery.data.FolderTransitionStyle
import com.example.nativegallery.data.GalleryThemeMode
import com.example.nativegallery.data.GalleryPalette
import com.example.nativegallery.data.MediaManagementAccessState
import com.example.nativegallery.data.MediaManagementAccessStatus
import com.example.nativegallery.model.Album
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GallerySettingsSheetTest {
    @org.junit.Before fun keepTestWindowAwake() = TestScreenAwake.enable()
    @get:Rule val composeRule = createComposeRule()

    @Test fun launchSettingsRememberTheSelectedAlbumAndCanSwitchBackToPhotos() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferencesName = "launch-destination-${System.nanoTime()}"
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(preferencesName, mode)
        }
        val repository = GallerySettingsRepository(context)
        var settings by mutableStateOf(repository.initialSettings())
        try {
            composeRule.setContent {
                GalleryTheme(darkTheme = true) {
                    GallerySettingsSheet(
                        settings = settings,
                        mediaManagementAccessStatus = MediaManagementAccessStatus(MediaManagementAccessState.UnsupportedAndroidVersion),
                        onRequestMediaManagementAccess = {},
                        onSettingsChange = { settings = repository.save(it) },
                        onDismiss = {},
                        launchAlbums = listOf(Album("fixture-camera", "Camera fixture", 12, emptyList()))
                    )
                }
            }
            composeRule.onNodeWithText("Album settings").performClick()
            composeRule.onNodeWithText("Open on launch").performClick()
            composeRule.onNodeWithText("Camera fixture").assertDoesNotExist()
            composeRule.onNodeWithText("A specific album").performClick()
            composeRule.onNodeWithText("Camera fixture").performClick()
            composeRule.runOnIdle {
                assertEquals(GalleryLaunchDestination.Album("fixture-camera"), repository.initialSettings().launchDestination)
            }
            composeRule.onNodeWithText("Photos").performClick()
            composeRule.runOnIdle {
                assertEquals(GalleryLaunchDestination.Photos, repository.initialSettings().launchDestination)
            }
        } finally {
            base.deleteSharedPreferences(preferencesName)
        }
    }

    @Test fun systemBackReturnsToOverviewBeforeClosingTheSheet() {
        var visible by mutableStateOf(true)
        composeRule.setContent {
            GalleryTheme(darkTheme = true) {
                if (visible) GallerySettingsSheet(GallerySettings(),
                    MediaManagementAccessStatus(MediaManagementAccessState.UnsupportedAndroidVersion),
                    {}, {}, { visible = false })
            }
        }
        composeRule.onNodeWithText("Motion").performScrollTo().performClick()
        composeRule.onNodeWithText("Viewer").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Appearance & grid").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertFalse(visible) }
    }


    @Test fun classicAlbumAnimationTogglePersistsBothWaysAndKeepsOtherPreferences() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferencesName = "classic-motion-${System.nanoTime()}"
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(preferencesName, mode)
        }
        val repository = GallerySettingsRepository(context)
        var settings by mutableStateOf(repository.initialSettings().copy(
            palette = GalleryPalette.Sunset, folderTransitionStyle = FolderTransitionStyle.Fast,
            albumLayoutMode = com.example.nativegallery.model.AlbumLayoutMode.Medium))
        try {
            assertFalse(settings.useClassicAlbumAnimation)
            composeRule.setContent {
                GalleryTheme(darkTheme = false) {
                    GallerySettingsSheet(settings,
                        MediaManagementAccessStatus(MediaManagementAccessState.UnsupportedAndroidVersion), {},
                        { settings = repository.save(it) }, {})
                }
            }
            composeRule.onNodeWithText("Motion").performScrollTo().performClick()
            composeRule.onNodeWithText("Album").performClick()
            composeRule.onNodeWithText("Viewer").performClick()
            composeRule.onNodeWithText("Spring animation").performScrollTo().performClick()
            composeRule.runOnIdle {
                assertTrue(settings.useClassicAlbumAnimation)
                assertEquals(settings, GallerySettingsRepository(context).initialSettings())
            }
            saveSheet("settings-classic-motion.png")
            composeRule.onNodeWithText("Spring animation").performScrollTo().performClick()
            composeRule.runOnIdle {
                assertFalse(settings.useClassicAlbumAnimation)
                assertEquals(settings, GallerySettingsRepository(context).initialSettings())
                assertEquals(GalleryPalette.Sunset, settings.palette)
                assertEquals(FolderTransitionStyle.Fast, settings.folderTransitionStyle)
            }
        } finally { base.deleteSharedPreferences(preferencesName) }
    }

    @Test fun peopleCanBeEnabledAndDisabledFromSettings() {
        var enabled by mutableStateOf(false)
        composeRule.setContent {
            GalleryTheme(darkTheme = false) {
                GallerySettingsSheet(GallerySettings(),
                    MediaManagementAccessStatus(MediaManagementAccessState.UnsupportedAndroidVersion),
                    {}, {}, {}, peopleEnabled = enabled, onPeopleEnabledChange = { enabled = it })
            }
        }
        composeRule.onNodeWithText("Album settings").performClick()
        composeRule.onNodeWithText("People & indexing").performScrollTo().performClick()
        composeRule.onNodeWithText("Group photos by face").performScrollTo().performClick()
        composeRule.runOnIdle { assertTrue(enabled) }
        composeRule.onNodeWithText("Group photos by face").performClick()
        composeRule.runOnIdle { assertFalse(enabled) }
    }

    @Test fun groupedSettingsKeepThemePlaybackAndDismissalWorking() {
        var settings by mutableStateOf(GallerySettings())
        var visible by mutableStateOf(true)
        composeRule.setContent {
            GalleryTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize()) {
                    if (visible) GallerySettingsSheet(settings,
                        MediaManagementAccessStatus(MediaManagementAccessState.UnsupportedAndroidVersion), {},
                        { settings = it }, { visible = false })
                }
            }
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        saveSheet("settings-dark.png")
        composeRule.onNodeWithText("Appearance & grid").performClick()
        composeRule.onNodeWithText("Dark").performClick()
        composeRule.runOnIdle { assertEquals(GalleryThemeMode.Dark, settings.themeMode) }
        composeRule.onNodeWithText("Sunset").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(GalleryPalette.Sunset, settings.palette) }
        composeRule.onNodeWithContentDescription("Back to settings").performClick()
        composeRule.onNodeWithText("Video & viewer").performScrollTo().performClick()
        composeRule.onNodeWithText("Autoplay videos").performScrollTo().performClick()
        composeRule.runOnIdle { assertFalse(settings.autoplayVideos) }
        composeRule.onNodeWithText("Done").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertFalse(visible) }
    }

    @Test fun lightSettingsStayReadableAndDismiss() {
        var visible by mutableStateOf(true)
        composeRule.setContent {
            GalleryTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    if (visible) GallerySettingsSheet(GallerySettings(themeMode = GalleryThemeMode.Light),
                        MediaManagementAccessStatus(MediaManagementAccessState.UnsupportedAndroidVersion), {}, {},
                        { visible = false })
                }
            }
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        saveSheet("settings-light.png")
        composeRule.onNodeWithTag("gallery-settings-sheet").performTouchInput {
            swipeDown(startY = top + 24f, endY = bottom - 24f)
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Done").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertFalse(visible) }
    }

    @Test fun scanProgressCardTransitionsActivePausedAndCompleted() {
        var active by mutableStateOf(true)
        var paused by mutableStateOf(false)
        var count by mutableStateOf(62)
        var failed by mutableStateOf(0)
        composeRule.setContent {
            GalleryTheme(darkTheme = true) {
                ScanProgressCard(
                    title = "Scanning photos",
                    active = active,
                    count = count,
                    total = 100,
                    paused = paused,
                    failedCount = failed,
                    actionLabel = if (active) "Pause" else "Resume",
                    onAction = {}
                )
            }
        }
        val progressBar = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        composeRule.onNodeWithTag("scan-progress-card").assertIsDisplayed()
        composeRule.onNodeWithText("62%").assertIsDisplayed()
        composeRule.onNodeWithText("Pause").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Scan progress")
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.62f, 0f..1f)))

        composeRule.runOnIdle {
            active = false
            paused = true
        }
        composeRule.onNodeWithText("Paused · Ready to resume").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Scan paused").assertIsDisplayed()
        composeRule.onAllNodes(progressBar).assertCountEquals(0)

        composeRule.runOnIdle {
            active = false
            paused = false
            count = 98
            failed = 2
        }
        composeRule.onNodeWithContentDescription("Show scan details").performClick()
        composeRule.onNodeWithText("100%").assertIsDisplayed()
        composeRule.onNodeWithText("Up to date").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Scan complete").assertIsDisplayed()
        composeRule.onAllNodes(progressBar).assertCountEquals(0)
    }

    private fun saveSheet(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = composeRule.onNodeWithTag("gallery-settings-sheet").captureToImage().asAndroidBitmap()
        File(context.getExternalFilesDir(null), name).outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
