package com.example.nativegallery.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.grid.LazyGridState
import com.example.nativegallery.ui.AlbumGridRows
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.floor
import kotlin.math.roundToInt

internal data class FastScrollTarget(val index: Int, val offset: Int)

internal fun fastScrollTarget(
    fraction: Float,
    totalItems: Int,
    scrollableItems: Float,
    itemSize: Int
): FastScrollTarget {
    val lastIndex = (totalItems - 1).coerceAtLeast(0)
    val range = scrollableItems.coerceIn(0f, lastIndex.toFloat())
    val safeFraction = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
    if (range == 0f) return FastScrollTarget(0, 0)
    // Let LazyColumn clamp the last row to its exact viewport end.
    if (safeFraction == 1f) return FastScrollTarget(lastIndex, 0)
    val exact = safeFraction * range
    val index = floor(exact).toInt()
    return FastScrollTarget(index, ((exact - index) * itemSize.coerceAtLeast(1)).roundToInt())
}

private data class FastScrollPosition(val before: Float, val after: Float) {
    val range: Float get() = before + after
    val fraction: Float get() = if (range > 0f) before / range else 0f
}

private fun fastScrollPosition(
    firstIndex: Int, firstY: Int, firstHeight: Int, lastIndex: Int, lastY: Int, lastHeight: Int,
    count: Int, start: Int, end: Int, before: Int, after: Int
): FastScrollPosition {
    val leading = if (firstIndex == 0) before else 0
    val trailing = if (lastIndex == count - 1) after else 0
    val clippedBefore = (start - firstY + leading).toFloat() / (firstHeight + leading).coerceAtLeast(1)
    val clippedAfter = (lastY + lastHeight + trailing - end).toFloat() / (lastHeight + trailing).coerceAtLeast(1)
    return FastScrollPosition(
        before = firstIndex + clippedBefore.coerceIn(0f, 1f),
        after = count - lastIndex - 1 + clippedAfter.coerceIn(0f, 1f)
    )
}

private class ScrollThumbPlacement {
    var coordinates: LayoutCoordinates? = null
}

@Composable
fun GalleryFastScroller(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    topPadding: Dp = 104.dp
) {
    FastScroller(listState, modifier, topPadding,
        count = { listState.layoutInfo.totalItemsCount },
        heights = { listState.layoutInfo.visibleItemsInfo.map { it.size } },
        scroll = { index, offset -> listState.scrollToItem(index, offset) },
        position = {
            with(listState.layoutInfo) {
                val first = visibleItemsInfo.firstOrNull() ?: return@with FastScrollPosition(0f, 0f)
                val last = visibleItemsInfo.last()
                fastScrollPosition(first.index, first.offset, first.size, last.index, last.offset, last.size,
                    totalItemsCount, viewportStartOffset, viewportEndOffset, beforeContentPadding, afterContentPadding)
            }
        })
}

@Composable
internal fun GalleryFastScroller(gridState: LazyGridState, rows: AlbumGridRows, modifier: Modifier = Modifier) {
    androidx.compose.runtime.key(rows) {
        FastScroller(gridState, modifier, 104.dp,
            count = { rows.row(gridState.layoutInfo.totalItemsCount) },
            heights = { gridState.layoutInfo.visibleItemsInfo.map { it.size.height } },
            scroll = { row, offset -> gridState.scrollToItem(rows.firstIndex(row), offset) },
            position = {
                with(gridState.layoutInfo) {
                    val first = visibleItemsInfo.firstOrNull() ?: return@with FastScrollPosition(0f, 0f)
                    val last = visibleItemsInfo.last()
                    fastScrollPosition(rows.row(first.index), first.offset.y, first.size.height,
                        rows.row(last.index), last.offset.y, last.size.height, rows.row(totalItemsCount),
                        viewportStartOffset, viewportEndOffset, beforeContentPadding, afterContentPadding)
                }
            })
    }
}

@Composable
private fun FastScroller(
    listState: ScrollableState, modifier: Modifier, topPadding: Dp,
    count: () -> Int, heights: () -> List<Int>, scroll: suspend (Int, Int) -> Unit,
    position: () -> FastScrollPosition
) {
    val canShow by remember(listState) {
        derivedStateOf { count() > 4 && (listState.canScrollForward || listState.canScrollBackward) }
    }
    if (!canShow) return
    val scrollPosition = remember(listState) { derivedStateOf(position) }
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var visible by remember { mutableStateOf(false) }
    val settleOffset = remember { Animatable(0f) }
    val placement = remember { ScrollThumbPlacement() }
    var pendingTarget by remember(listState) { mutableStateOf<FastScrollTarget?>(null) }

    fun listFraction(): Float = when {
        !listState.canScrollBackward -> 0f
        !listState.canScrollForward -> 1f
        else -> scrollPosition.value.fraction
    }

    fun displayedFraction(): Float =
        dragFraction ?: (listFraction() + settleOffset.value).coerceIn(0f, 1f)

    LaunchedEffect(listState) {
        snapshotFlow { pendingTarget }.filterNotNull().conflate().collect {
            // Jump directly to the most recent destination once per display frame.
            withFrameNanos { }
            val target = pendingTarget ?: return@collect
            val total = count()
            if (total > 0) {
                scroll(target.index.coerceIn(0, total - 1), target.offset)
            }
            if (pendingTarget == target) pendingTarget = null
        }
    }
    LaunchedEffect(dragging) {
        if (dragging) return@LaunchedEffect
        val released = dragFraction ?: return@LaunchedEffect
        // Wait for the grid to reach the last drag target before handing the thumb back to it.
        snapshotFlow { pendingTarget == null }.first { it }
        settleOffset.snapTo(released - listFraction())
        dragFraction = null
        settleOffset.animateTo(0f, tween(140))
    }
    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) {
            visible = true
        } else if (visible) {
            delay(1_000L)
            visible = false
        }
    }

    val hapticFeedback = LocalHapticFeedback.current
    val thumbHeight = 50.dp
    val thumbHeightPx = with(LocalDensity.current) { thumbHeight.roundToPx() }
    val dragModifier = if (visible) {
        Modifier.pointerInput(listState, trackHeightPx, thumbHeightPx, hapticFeedback) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val coordinates = placement.coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1)
                val startY = coordinates.localToRoot(down.position).y
                val startFraction = displayedFraction()
                val startTop = (travelPx * startFraction).roundToInt()
                val scrollableItems = scrollPosition.value.range
                val sizes = heights().filter { it > 0 }.sorted()
                val representativeItemSize = sizes.getOrNull(sizes.size / 2) ?: 1

                dragging = true
                pendingTarget = null
                dragFraction = startFraction
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                down.consume()
                try {
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val distance = coordinates.localToRoot(change.position).y - startY
                        if (distance != 0f || dragFraction != startFraction) {
                            val top = startTop + distance
                            val fraction = when {
                                top <= 1f -> 0f
                                top >= travelPx - 1f -> 1f
                                else -> top / travelPx
                            }
                            if (fraction != dragFraction) {
                                dragFraction = fraction
                                pendingTarget = fastScrollTarget(
                                    fraction, count(), scrollableItems, representativeItemSize
                                )
                            }
                        }
                        change.consume()
                    } while (change.pressed)
                } finally {
                    dragging = false
                }
            }
        }
    } else {
        Modifier
    }

    BoxWithConstraints(modifier.fillMaxHeight().width(44.dp)) {
        val bottomPadding = 82.dp
        val minimumTravel = 56.dp
        val maximumSafeTop = (maxHeight - bottomPadding - thumbHeight - minimumTravel).coerceAtLeast(0.dp)
        val effectiveTopPadding = topPadding.coerceIn(0.dp, maximumSafeTop)
        Box(
            modifier = Modifier.fillMaxSize()
                .padding(top = effectiveTopPadding, bottom = bottomPadding)
                .onSizeChanged { trackHeightPx = it.height }
                .testTag("gallery-fast-scroll-track"),
            contentAlignment = Alignment.TopCenter
        ) {
            val travel = (trackHeightPx - thumbHeightPx).coerceAtLeast(0)
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(100)),
                exit = fadeOut(tween(170)),
                modifier = Modifier.graphicsLayer {
                    translationY = (travel * displayedFraction()).roundToInt().toFloat()
                }
            ) {
                Box(
                    modifier = Modifier.width(44.dp).height(thumbHeight)
                        .onPlaced { placement.coordinates = it }
                        .then(dragModifier)
                        .systemGestureExclusion(),
                    contentAlignment = Alignment.Center
                ) {
                    val colors = MaterialTheme.colorScheme
                    Surface(
                        modifier = Modifier.testTag("gallery-fast-scroll-thumb").width(26.dp).height(thumbHeight),
                        color = if (dragging) colors.primaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (dragging) colors.onPrimaryContainer else colors.onSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (dragging) colors.primary else colors.outlineVariant)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.UnfoldMore, contentDescription = "Fast scroll", Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
