@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.nativegallery.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.GalleryRefreshStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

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
                    delay((900L - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
                    phase = if (succeeded) RefreshPhase.Success else RefreshPhase.Failed
                    delay(700)
                    phase = RefreshPhase.Idle
                }
            }
        },
        modifier = modifier,
        indicator = { GalleryRefreshIndicator(style, state, phase, Modifier.align(Alignment.TopCenter)) }
    ) {
        if (style == GalleryRefreshStyle.ElasticHeader) {
            ElasticRefreshEdge(state, phase, content)
        } else content()
    }
}

@Composable
private fun ElasticRefreshEdge(state: PullToRefreshState, phase: RefreshPhase, content: @Composable BoxScope.() -> Unit) {
    val jellyColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .22f)
    val safeTop = WindowInsets.safeDrawing.getTop(LocalDensity.current).toFloat()
    val bend = animateFloatAsState(
        if (phase == RefreshPhase.Idle) state.distanceFraction.coerceIn(0f, 1.4f) else 0f,
        spring(dampingRatio = 0.72f, stiffness = 260f), label = "elastic list edge")
    Box(Modifier.fillMaxSize().drawWithContent {
        val amount = bend.value * 22.dp.toPx()
        val top = safeTop + 8.dp.toPx()
        val edge = Path().apply {
            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, top))
            moveTo(0f, top); quadraticTo(size.width / 2f, top + amount, size.width, top)
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        val stretch = Path().apply { moveTo(0f, top); quadraticTo(size.width / 2f, top + amount, size.width, top); close() }
        drawPath(stretch, jellyColor)
        clipPath(edge) { this@drawWithContent.drawContent() }
    }, content = content)
}

@Composable
private fun GalleryRefreshIndicator(style: GalleryRefreshStyle, state: PullToRefreshState, phase: RefreshPhase, modifier: Modifier) {
    var lastPhase by remember { mutableStateOf(RefreshPhase.Idle) }
    LaunchedEffect(phase) { if (phase != RefreshPhase.Idle) lastPhase = phase }
    val exposure = animateFloatAsState(
        if (phase != RefreshPhase.Idle) 1f else state.distanceFraction.coerceIn(0f, 1.2f),
        spring(dampingRatio = 0.8f, stiffness = 340f), label = "refresh exposure")
    val displayPhase = if (phase == RefreshPhase.Idle && state.distanceFraction < .01f) lastPhase else phase
    val message = when (displayPhase) {
        RefreshPhase.Refreshing -> "Syncing library"
        RefreshPhase.Success -> "Updated"
        RefreshPhase.Failed -> "Couldn't refresh"
        RefreshPhase.Idle -> if (state.distanceFraction >= 1f) "Release to refresh" else "Pull to refresh"
    }
    // Apply safe insets outside the animated layer. Artwork fades in place instead
    // of travelling through the display cutout on its way offscreen.
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        .padding(top = 8.dp).height(68.dp).clipToBounds(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.graphicsLayer {
        val shown = exposure.value
        alpha = ((shown - .08f) / .7f).coerceIn(0f, 1f)
        translationY = (1f - shown.coerceIn(0f, 1f)) * 6f * density
        scaleX = 0.92f + 0.08f * shown.coerceIn(0f, 1f); scaleY = scaleX
    }.semantics { contentDescription = "$message · ${style.label}" }.testTag("gallery-refresh-indicator"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(38.dp)) {
            RefreshArtwork(style, { state.distanceFraction }, displayPhase, Modifier.fillMaxSize())
        }
        AnimatedContent(message, Modifier.padding(top = 2.dp).height(18.dp).width(160.dp),
            contentAlignment = Alignment.Center,
            transitionSpec = { (fadeIn(tween(160)) togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false)) },
            label = "refresh status") { status ->
            Text(status, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    }
}
