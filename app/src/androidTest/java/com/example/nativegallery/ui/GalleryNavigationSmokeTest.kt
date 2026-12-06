package com.example.nativegallery.ui

import android.content.Context
import android.content.Intent
import androidx.test.filters.SdkSuppress
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.Lifecycle
import com.example.nativegallery.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
class GalleryNavigationSmokeTest {
    @org.junit.Before fun keepTestWindowAwake() = TestScreenAwake.enable()
    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun albumsSurvivesRootBackAndLauncherReturn() {
        waitForAlbumsHeader()
        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        context.startActivity(launch)
        composeRule.waitForText("Search albums")
        composeRule.onNodeWithContentDescription("Albums").onParent().assertIsSelected()
        composeRule.onNodeWithText("Search albums").assertIsDisplayed()
    }

    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain
        .outerRule(InitialPermissionPromptBypassRule())
        .around(composeRule)

    @Test
    fun selectedTabSurvivesBackgroundAndActivityRecreation() {
        waitForInitialGalleryReady()
        composeRule.onNodeWithContentDescription("Menu").performClick()
        composeRule.waitForText("Gallery settings and tools")
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForText("Gallery settings and tools")
        composeRule.onNodeWithContentDescription("Menu").onParent().assertIsSelected()
        composeRule.onNodeWithText("Gallery settings and tools").assertIsDisplayed()
    }

    @Test
    fun primaryTabsRenderAndNavigate() {
        waitForInitialGalleryReady()

        composeRule.onNodeWithContentDescription("Photos").performClick()
        waitForPhotoHeader()

        composeRule.onNodeWithContentDescription("Albums").performClick()
        composeRule.waitForText("Search albums")
        composeRule.onNodeWithText("Search albums").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Photos").performClick()
        waitForPhotoHeader()
    }

    @Test
    fun eachBottomNavigationDestinationRespondsToOneTap() {
        waitForInitialGalleryReady()

        composeRule.onNodeWithContentDescription("Menu").performClick()
        composeRule.waitForText("Gallery settings and tools")
        composeRule.onNodeWithText("Gallery settings and tools").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Albums").performClick()
        composeRule.waitForText("Search albums")
        composeRule.onNodeWithText("Search albums").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Photos").performClick()
        waitForPhotoHeader()
    }

    @Test
    fun photoHeaderFiltersSearchAndOptionsRemainReachable() {
        waitForInitialGalleryReady()
        composeRule.onNodeWithContentDescription("Photos").performClick()
        waitForPhotoHeader()

        listOf("Videos", "Favorites", "All").forEach { label ->
            composeRule.onNodeWithText(label).performClick().assertIsSelected()
        }

        composeRule.onNode(hasContentDescription("Search") and hasClickAction()).performClick()
        composeRule.waitForText("Search photos and videos")
        composeRule.onNodeWithText("Search photos and videos").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close search").performClick()

        composeRule.onNodeWithContentDescription("Photo options").performClick()
        composeRule.waitForText("Select all")
        composeRule.onNodeWithText("Refresh").assertIsDisplayed()
        composeRule.onNodeWithText("Select all").assertIsDisplayed()
        composeRule.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).assertIsDisplayed()
    }

    private fun waitForInitialGalleryReady() {
        composeRule.waitUntil(timeoutMillis = NavigationTimeoutMillis) {
            composeRule.onAllNodesWithContentDescription("Menu").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Menu").assertIsDisplayed()
    }

    private fun waitForAlbumsHeader() {
        composeRule.waitUntil(timeoutMillis = NavigationTimeoutMillis) {
            composeRule.onAllNodesWithText("Search albums").fetchSemanticsNodes().any { node ->
                node.boundsInRoot.left >= 0f && node.boundsInRoot.left < 500f && node.boundsInRoot.right > 0f
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Search albums").assertIsDisplayed()
    }

    private fun waitForPhotoHeader() {
        composeRule.waitUntil(timeoutMillis = NavigationTimeoutMillis) {
            val allOnscreen = composeRule.onAllNodesWithText("All").fetchSemanticsNodes().any { node ->
                node.boundsInRoot.left >= 0f && node.boundsInRoot.left < 300f
            }
            val optionsOnscreen = composeRule.onAllNodesWithContentDescription("Photo options").fetchSemanticsNodes().any { node ->
                node.boundsInRoot.left >= 0f && node.boundsInRoot.right > 0f
            }
            allOnscreen && optionsOnscreen
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Photo options").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.waitForText(text: String) {
        waitUntil(timeoutMillis = NavigationTimeoutMillis) {
            onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private class InitialPermissionPromptBypassRule : TestRule {
        override fun apply(base: Statement, description: Description): Statement {
            return object : Statement() {
                override fun evaluate() {
                    val context = InstrumentationRegistry.getInstrumentation().targetContext
                    val preferences = context.getSharedPreferences(
                        PermissionPromptPreferences,
                        Context.MODE_PRIVATE
                    )
                    val wasHandled = preferences.getBoolean(InitialPromptHandled, false)
                    val navigation = context.getSharedPreferences("photo_lane_navigation", Context.MODE_PRIVATE)
                    val previousNavigation = navigation.all.toMap()
                    navigation.edit().clear().commit()
                    preferences.edit().putBoolean(InitialPromptHandled, true).commit()
                    try {
                        base.evaluate()
                    } finally {
                        preferences.edit().putBoolean(InitialPromptHandled, wasHandled).commit()
                        val restore = navigation.edit().clear()
                        previousNavigation.forEach { (key, value) ->
                            when (value) {
                                is String -> restore.putString(key, value)
                                is Boolean -> restore.putBoolean(key, value)
                            }
                        }
                        restore.commit()
                    }
                }
            }
        }
    }

    private companion object {
        const val NavigationTimeoutMillis = 15_000L
        const val PermissionPromptPreferences = "native_gallery_permission_prompt"
        const val InitialPromptHandled = "initial_prompt_handled"
    }
}
