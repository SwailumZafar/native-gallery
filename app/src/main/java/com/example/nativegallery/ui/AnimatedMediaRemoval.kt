package com.example.nativegallery.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyListState
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.delay

internal val LocalDepartingMediaIds = staticCompositionLocalOf<Set<String>> { emptySet() }
internal val LocalArrivingMediaIds = staticCompositionLocalOf<Set<String>> { emptySet() }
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
            delay(if (removed.isEmpty()) 280 else 70)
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
