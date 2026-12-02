package com.example.nativegallery.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.nativegallery.model.Album
import com.example.nativegallery.ui.theme.GalleryTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LockedAlbumPickerTest {
    @get:Rule val rule = createComposeRule()
    private val albums = listOf(Album("camera", "Camera", 2, emptyList()), Album("trips", "Trips", 3, emptyList()))
    @Test fun menuAppearsBeforeTheAutomaticPromptAndRecompositionDoesNotPromptAgain() {
        TestScreenAwake.enable()
        var ready by mutableStateOf(false)
        var message by mutableStateOf<String?>(null)
        var prompts = 0
        rule.setContent { GalleryTheme {
            LockedMediaScreen(emptyList(), false, true, true, message, false, {}, { _, _ -> }, {}, { prompts++ }, {}, {}, { _, _, _ -> },
                PaddingValues(), biometricEntryReady = ready, hasDecoyPin = true)
        } }
        rule.onNodeWithText("Locked media").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, prompts); ready = true }
        rule.waitUntil(3_000) { prompts == 1 }
        rule.runOnIdle { message = "Try again"; ready = false }
        rule.waitForIdle()
        rule.runOnIdle { ready = true }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(1, prompts) }
        rule.onNodeWithText("Use biometrics").performClick()
        rule.runOnIdle { assertEquals(2, prompts) }
    }
    @Test fun unlockedVaultCanChooseMultipleAlbumsByNameAndConfirmTheirCurrentItems() {
        TestScreenAwake.enable()
        var locked: List<Album>? = null
        rule.setContent { GalleryTheme {
            LockedMediaScreen(emptyList(), true, true, true, null, false, {}, { _, _ -> }, {}, {}, {}, {}, { _, _, _ -> },
                PaddingValues(), autoLaunchBiometric = false, lockableAlbums = albums, onLockAlbums = { locked = it })
        } }
        rule.onNodeWithText("Lock albums").performClick()
        rule.onNodeWithText("Camera").performClick()
        rule.onNodeWithText("Trips").performClick()
        rule.onNodeWithText("Lock 5 items").performClick()
        rule.waitUntil(3_000) { locked != null }
        assertEquals(setOf("camera", "trips"), locked!!.map { it.id }.toSet())
    }
    @Test fun lockedAndDecoyViewsNeverOfferPublicAlbumImportAndPinFallbackDoesNotReprompt() {
        TestScreenAwake.enable()
        var unlocked by mutableStateOf(false)
        var decoy by mutableStateOf(false)
        var prompts = 0
        rule.setContent { GalleryTheme {
            LockedMediaScreen(emptyList(), unlocked, true, true, null, false, {}, { _, _ -> }, {}, { prompts++ }, {}, {}, { _, _, _ -> },
                PaddingValues(), isDecoy = decoy, autoLaunchBiometric = false, lockableAlbums = albums)
        } }
        rule.onNodeWithText("Lock albums").assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, prompts); decoy = true; unlocked = true }
        rule.onNodeWithText("Lock albums").assertDoesNotExist()
    }
}
