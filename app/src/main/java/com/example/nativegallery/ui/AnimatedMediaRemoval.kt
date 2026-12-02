package com.example.nativegallery.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart

internal val LocalDepartingMediaIds = staticCompositionLocalOf<Set<String>> { emptySet() }
internal val LocalArrivingMediaIds = staticCompositionLocalOf<Set<String>> { emptySet() }
internal val LocalMediaRefreshMotion = staticCompositionLocalOf<MediaRefreshMotion?> { null }

/** Only recent visible positions are retained; the library can contain tens of thousands of items. */
internal class MediaRefreshMotion {
    private val positions = LinkedHashMap<Any, Offset>()
    fun record(key: Any, position: Offset): Offset? {
        val previous = positions.remove(key)
        positions[key] = position
        if (positions.size > 512) positions.remove(positions.keys.first())
        return previous
    }
}

@Composable
internal fun Modifier.animateMediaRefreshPlacement(key: Any): Modifier {
    val registry = LocalMediaRefreshMotion.current ?: return this
    val refreshing = rememberUpdatedState(LocalArrivingMediaIds.current.isNotEmpty())
    val scrolling = com.example.nativegallery.ui.components.LocalGridScrolling.current
    val translation = remember(key) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val maxDistance = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    return this.onPlaced { coordinates ->
        if (refreshing.value && !scrolling.value) {
            val target = coordinates.positionInRoot()
            val previous = registry.record(key, target)
            val delta = previous?.minus(target) ?: Offset.Zero
            if (delta != Offset.Zero && delta.getDistance() < maxDistance) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    translation.snapTo(delta)
                    translation.animateTo(Offset.Zero, spring(dampingRatio = 0.92f, stiffness = 480f))
                }
            }
        }
    }.onGloballyPositioned { coordinates ->
        if ((!refreshing.value || scrolling.value) && !translation.isRunning) registry.record(key, coordinates.positionInRoot())
    }.graphicsLayer { translationX = translation.value.x; translationY = translation.value.y }
}
internal data class AnimatedMediaList(
    val items: List<MediaItem>,
    val departing: Set<String>,
    val arriving: Set<String> = emptySet()
)

internal fun retainDepartingMedia(previous: List<MediaItem>, incoming: List<MediaItem>): List<MediaItem> {
    val incomingById = incoming.associateBy { it.id }
    val oldIds = previous.mapTo(hashSetOf()) { it.id }
    return previous.map { incomingById[it.id] ?: it } + incoming.filterNot { it.id in oldIds }
}

@Composable
internal fun rememberAnimatedMediaRemoval(incoming: List<MediaItem>, key: Any? = Unit): AnimatedMediaList {
    var state by remember(key) { mutableStateOf(AnimatedMediaList(incoming, emptySet())) }
    LaunchedEffect(incoming, key) {
        // Opening an album installs this exact list. Avoid walking the entire library
        // twice on the UI thread before its first animated frame.
        if (state.items === incoming && state.departing.isEmpty() && state.arriving.isEmpty()) return@LaunchedEffect
        val nextIds = incoming.mapTo(hashSetOf()) { it.id }
        val previousIds = state.items.mapTo(hashSetOf()) { it.id }
        val removed = previousIds - nextIds
        val arriving = (state.arriving + (nextIds - previousIds)).intersect(nextIds)
        if (removed.isEmpty()) state = AnimatedMediaList(incoming, emptySet(), arriving)
        else {
            state = AnimatedMediaList(retainDepartingMedia(state.items, incoming), removed, arriving)
            delay(210)
            state = AnimatedMediaList(incoming, emptySet(), arriving)
        }
        if (arriving.isNotEmpty()) {
            delay(if (removed.isEmpty()) 520 else 310)
            state = AnimatedMediaList(incoming, emptySet())
        }
    }
    return state
}

/** Keep the current media row in view when a library refresh inserts earlier photos. */
@Composable
internal fun PreserveMediaRefreshAnchor(
    media: List<MediaItem>,
    rowStarts: List<Int>,
    listState: LazyListState,
    key: Any?,
    rowForMedia: (String) -> Int?
) {
    var previousMedia by remember(key) { mutableStateOf(media) }
    var previousRows by remember(key) { mutableStateOf(rowStarts) }
    LaunchedEffect(media, rowStarts) {
        val oldMedia = previousMedia
        val oldRows = previousRows
        previousMedia = media
        previousRows = rowStarts
        if (media.size <= oldMedia.size || oldMedia.isEmpty() || listState.isScrollInProgress) return@LaunchedEffect
        val row = listState.firstVisibleItemIndex
        val offset = listState.firstVisibleItemScrollOffset
        if (row == 0 && offset == 0) return@LaunchedEffect
        val anchor = oldRows.getOrNull(row)?.let(oldMedia::getOrNull) ?: return@LaunchedEffect
        val newRow = rowForMedia(anchor.id) ?: return@LaunchedEffect
        if (newRow != row) listState.requestScrollToItem(newRow, offset)
    }
}
