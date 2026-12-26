@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.nativegallery.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.GalleryRefreshStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class RefreshPhase { Idle, Refreshing, Success, Failed }

/** One gesture and completion lifecycle for Photos and Albums. Never announces success early. */
@Composable
internal fun GalleryRefreshBox(
    style: GalleryRefreshStyle,
    onRefresh: suspend () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val state = rememberPullToRefreshState()
    var phase by remember { mutableStateOf(RefreshPhase.Idle) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onRefresh)
    val exposure = animateFloatAsState(
        if (phase != RefreshPhase.Idle) 1f else state.distanceFraction.coerceIn(0f, 1.12f),
        spring(dampingRatio = .86f, stiffness = 630f), label = "refresh exposure")
    val bandHeight = remember { mutableIntStateOf(0) }
    PullToRefreshBox(
        isRefreshing = phase == RefreshPhase.Refreshing,
        state = state,
        onRefresh = {
            if (phase != RefreshPhase.Refreshing) {
                job?.cancel()
                job = scope.launch {
                    phase = RefreshPhase.Refreshing
                    val started = SystemClock.elapsedRealtime()
                    val succeeded = try { refresh() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { false }
                    val animate = coroutineContext[MotionDurationScale]?.scaleFactor != 0f
                    if (animate) delay((560L - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
                    phase = if (succeeded) RefreshPhase.Success else RefreshPhase.Failed
                    delay(if (succeeded) 500L else 1_200L)
                    phase = RefreshPhase.Idle
                }
            }
        },
        modifier = modifier,
        indicator = {
            GalleryRefreshIndicator(style, state, phase, exposure, bandHeight, Modifier.align(Alignment.TopCenter))
        }
    ) {
        // Photos and Albums already reserve the status bar. Add just the measured
        // indicator height, moving the retained list without changing its scroll state.
        Box(Modifier.fillMaxSize().graphicsLayer {
            translationY = bandHeight.intValue * exposure.value.coerceIn(0f, 1.12f)
        }, content = content)
    }
}

@Composable
private fun GalleryRefreshIndicator(
    style: GalleryRefreshStyle, state: PullToRefreshState, phase: RefreshPhase,
    exposure: State<Float>, bandHeight: MutableIntState, modifier: Modifier
) {
    var lastPhase by remember { mutableStateOf(RefreshPhase.Idle) }
    val visible by remember(exposure) { derivedStateOf { exposure.value > .04f } }
    LaunchedEffect(phase, visible) {
        if (phase != RefreshPhase.Idle || !visible) lastPhase = phase
    }
    val displayPhase = if (phase == RefreshPhase.Idle && state.distanceFraction < .01f && visible)
        lastPhase else phase
    val message = when (displayPhase) {
        RefreshPhase.Refreshing -> "Syncing library"
        RefreshPhase.Success -> "Updated"
        RefreshPhase.Failed -> "Couldn't refresh"
        RefreshPhase.Idle -> if (state.distanceFraction >= 1f) "Release to refresh" else "Pull to refresh"
    }
    val surface = MaterialTheme.colorScheme.background
    // Keep the label and icon on the same center line, including during the
    // entrance. Mask scrolling content underneath without covering the cutout.
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        .clipToBounds().drawBehind {
            val fraction = exposure.value.coerceIn(0f, 1f)
            if (fraction > 0f) drawRect(surface, size = Size(size.width, size.height * fraction))
        }, contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxWidth().onSizeChanged { bandHeight.intValue = it.height }
            .graphicsLayer {
                val shown = exposure.value.coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(.5f, 0f)
                scaleX = shown
                scaleY = shown
                alpha = ((shown - .16f) / .58f).coerceIn(0f, 1f)
            }.semantics { contentDescription = "$message · ${style.label}" }
            .testTag("gallery-refresh-indicator")
            .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            RefreshArtwork(style, { state.distanceFraction }, displayPhase, Modifier.size(34.dp))
            Spacer(Modifier.height(3.dp))
            RefreshCaption(message)
        }
    }
}

@Composable
private fun RefreshCaption(message: String) {
    // One text node owns the line. Even reversing across the threshold mid-fade
    // cannot draw the incoming and outgoing captions over one another.
    var shown by remember { mutableStateOf(message) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(message) {
        if (shown != message) {
            opacity.animateTo(0f, tween(75))
            shown = message
        }
        opacity.animateTo(1f, tween(125))
    }
    Text(shown, Modifier.fillMaxWidth().testTag("refresh-caption").graphicsLayer { alpha = opacity.value },
        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
