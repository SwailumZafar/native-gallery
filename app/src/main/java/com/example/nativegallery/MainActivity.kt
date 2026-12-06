package com.example.nativegallery

import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.core.view.WindowCompat
import com.example.nativegallery.data.GallerySettings
import com.example.nativegallery.data.GallerySettingsRepository
import com.example.nativegallery.data.GalleryThemeMode
import com.example.nativegallery.ui.GalleryApp
import com.example.nativegallery.ui.PhotoLaneIntro
import com.example.nativegallery.ui.components.VideoThumbnailDecoderHost
import com.example.nativegallery.ui.theme.GalleryTheme
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private var performanceModeEnabled = true
    @Volatile
    private var galleryPresentationReady = false
    private var launchPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private val launchGateTimeout = Runnable { setGalleryPresentationReady(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val freshLauncher = savedInstanceState == null &&
            intent.action == Intent.ACTION_MAIN &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        if (savedInstanceState == null && !freshLauncher) {
            // Fresh launches open directly into the dark intro surface; only non-intro cold starts wait for the gallery snapshot.
            installDirectLaunchGate()
        }
        setContent {
            var introVisible by remember { mutableStateOf(freshLauncher) }
            var galleryStarted by remember { mutableStateOf(!freshLauncher) }
            var initialGalleryReady by remember { mutableStateOf(false) }
            BackHandler(enabled = introVisible) { }
            val settingsRepository = remember { GallerySettingsRepository(this) }
            var gallerySettings by remember { mutableStateOf(settingsRepository.initialSettings()) }
            val systemInDarkTheme = isSystemInDarkTheme()
            val darkTheme = when (gallerySettings.themeMode) {
                GalleryThemeMode.System -> systemInDarkTheme
                GalleryThemeMode.Light -> false
                GalleryThemeMode.Dark -> true
            }
            var renderedDarkTheme by remember { mutableStateOf(darkTheme) }
            var renderedPalette by remember { mutableStateOf(gallerySettings.palette) }
            var themeTransitionActive by remember { mutableStateOf(false) }
            var themeSnapshotPending by remember { mutableStateOf(false) }
            var themeSnapshotReady by remember { mutableStateOf(false) }
            val themeTransitionAlpha = remember { Animatable(0f) }
            val previousThemeFrame = rememberGraphicsLayer()
            val onGallerySettingsChange: (GallerySettings) -> Unit =
                remember(settingsRepository) {
                    { nextSettings ->
                        gallerySettings = settingsRepository.save(nextSettings)
                    }
                }

            LaunchedEffect(darkTheme, gallerySettings.palette) {
                if (renderedDarkTheme == darkTheme && renderedPalette == gallerySettings.palette) return@LaunchedEffect

                themeSnapshotPending = true
                snapshotFlow { themeSnapshotReady }.first { it }
                themeSnapshotReady = false
                themeTransitionAlpha.snapTo(1f)
                themeTransitionActive = true
                renderedDarkTheme = darkTheme
                renderedPalette = gallerySettings.palette

                // Keep the frozen frame opaque until the replacement theme has completed a draw.
                repeat(2) { withFrameNanos { } }
                themeTransitionAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = ThemeCrossfadeMillis,
                        easing = ThemeCrossfadeEasing
                    )
                )
                themeTransitionActive = false
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !introVisible && !renderedDarkTheme
                    isAppearanceLightNavigationBars = !introVisible && !renderedDarkTheme
                }
            }

            LaunchedEffect(gallerySettings.performanceMode) {
                applyPerformanceMode(gallerySettings.performanceMode)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF07080D))
                    .drawWithContent {
                        if (themeSnapshotPending) {
                            previousThemeFrame.record {
                                this@drawWithContent.drawContent()
                            }
                            drawContent()
                            themeSnapshotPending = false
                            themeSnapshotReady = true
                        } else if (themeTransitionActive) {
                            drawContent()
                            previousThemeFrame.alpha = themeTransitionAlpha.value
                            drawLayer(previousThemeFrame)
                        } else {
                            drawContent()
                        }
                    }
            ) {
                if (galleryStarted) {
                Box(Modifier.fillMaxSize().then(if (introVisible) Modifier.clearAndSetSemantics { } else Modifier)) {
                    VideoThumbnailDecoderHost(themeChanging = themeTransitionActive)
                    GalleryTheme(darkTheme = renderedDarkTheme, palette = renderedPalette) {
                        GalleryApp(
                            settings = gallerySettings,
                            startInAlbums = freshLauncher,
                            onInitialPresentationReady = { ready ->
                                setGalleryPresentationReady(ready)
                                initialGalleryReady = ready
                            },
                            onSettingsChange = onGallerySettingsChange
                        )
                    }
                }
                }
                if (introVisible) {
                    PhotoLaneIntro(ready = initialGalleryReady,
                        onFirstFrame = { galleryStarted = true },
                        onFinished = { introVisible = false })
                }
            }
        }
    }

    private fun installDirectLaunchGate() {
        val listener = ViewTreeObserver.OnPreDrawListener { galleryPresentationReady }
        launchPreDrawListener = listener
        window.decorView.viewTreeObserver.addOnPreDrawListener(listener)
        window.decorView.postDelayed(launchGateTimeout, LaunchGateTimeoutMillis)
    }

    private fun setGalleryPresentationReady(ready: Boolean) {
        galleryPresentationReady = ready
        if (!ready) return
        window.decorView.removeCallbacks(launchGateTimeout)
        launchPreDrawListener?.let { listener ->
            val observer = window.decorView.viewTreeObserver
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
        }
        launchPreDrawListener = null
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(launchGateTimeout)
        launchPreDrawListener?.let { listener ->
            val observer = window.decorView.viewTreeObserver
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
        }
        launchPreDrawListener = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        applyPerformanceMode(performanceModeEnabled)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.postOnAnimation {
            if (isFinishing || isDestroyed || !window.decorView.hasWindowFocus()) return@postOnAnimation
            // OEM Recents transitions can replace the surface after onResume. Reassert
            // the preference once the focused window is drawable, respecting the setting.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && performanceModeEnabled) {
                requestFrameRate(window.decorView, 0f)
            }
            applyPerformanceMode(performanceModeEnabled)
        }
    }

    private fun applyPerformanceMode(enabled: Boolean) {
        performanceModeEnabled = enabled
        if (enabled) {
            preferHighestRefreshRate()
        } else {
            clearRefreshRatePreference()
        }
    }

    private fun clearRefreshRatePreference() {
        val attributes = window.attributes
        attributes.preferredDisplayModeId = 0
        attributes.preferredRefreshRate = 0f
        window.attributes = attributes

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.setFrameRateBoostOnTouchEnabled(false)
            window.setFrameRatePowerSavingsBalanced(true)
            window.decorView.post {
                requestFrameRate(window.decorView, 0f)
            }
        }
    }

    private fun preferHighestRefreshRate() {

        @Suppress("DEPRECATION")
        val bestMode = windowManager.defaultDisplay.supportedModes
            .maxWithOrNull(
                compareBy<Display.Mode> { it.refreshRate }
                    .thenBy { it.physicalWidth * it.physicalHeight }
            )
            ?: return

        val attributes = window.attributes
        attributes.preferredDisplayModeId = bestMode.modeId
        attributes.preferredRefreshRate = bestMode.refreshRate
        window.attributes = attributes

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.setFrameRateBoostOnTouchEnabled(true)
            window.setFrameRatePowerSavingsBalanced(false)
            window.decorView.post {
                requestFrameRate(window.decorView, bestMode.refreshRate)
            }
        }
    }

    private fun requestFrameRate(view: View, frameRate: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        view.setRequestedFrameRate(frameRate)
        if (view is ViewGroup) {
            repeat(view.childCount) { index ->
                requestFrameRate(view.getChildAt(index), frameRate)
            }
        }
    }

    private companion object {
        const val LaunchGateTimeoutMillis = 80L
        const val ThemeCrossfadeMillis = 360
        val ThemeCrossfadeEasing = CubicBezierEasing(0.20f, 0f, 0f, 1f)
    }
}
