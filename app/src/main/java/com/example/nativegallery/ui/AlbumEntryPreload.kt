package com.example.nativegallery.ui

import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.AlbumLayoutMode
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val AlbumKeyPrefix = "album-card-"
internal fun albumGridKey(id: String) = AlbumKeyPrefix + id

/** Only this small effect observes prefetch enablement, not the retained album screen. */
@Composable
internal fun PreloadAlbumEntries(
    albums: List<Album>,
    byId: Map<String, Album>,
    state: LazyGridState,
    mode: AlbumLayoutMode,
    onPreload: suspend (List<Album>) -> Unit
) {
    val enabled = LocalGridPrefetchEnabled.current
    val preload by rememberUpdatedState(onPreload)
    LaunchedEffect(albums, state, mode, enabled) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow {
            if (state.isScrollInProgress) emptyList()
            else state.layoutInfo.visibleItemsInfo.map { it.key.toString() }
        }.collectLatest { keys ->
            val visible = albumEntryPreloadCandidates(byId, keys)
            if (visible.isNotEmpty()) {
                delay(160L)
                com.example.nativegallery.ui.components.GalleryImageWorkScheduler.awaitIdle()
                preload(visible)
            }
        }
    }
}

/** Start every visible album before spending the remaining budget on deeper rows. */
internal fun albumEntryPreviews(viewports: List<List<MediaItem>>, limit: Int = 96): List<MediaItem> {
    if (limit <= 0) return emptyList()
    val previews = linkedMapOf<String, MediaItem>()
    for (offset in 0 until (viewports.maxOfOrNull { it.size } ?: 0)) {
        for (viewport in viewports) {
            val item = viewport.getOrNull(offset) ?: continue
            previews.putIfAbsent(item.id, item)
            if (previews.size >= limit) return previews.values.toList()
        }
    }
    return previews.values.toList()
}

/** The grid reports individual cards even when a search moves them between rows. */
internal fun albumEntryPreloadCandidates(albums: Map<String, Album>, visibleKeys: List<String>): List<Album> =
    visibleKeys.asSequence()
        .filter { it.startsWith(AlbumKeyPrefix) }
        .mapNotNull { albums[it.removePrefix(AlbumKeyPrefix)] }
        .distinctBy { it.id }
        .take(8)
        .toList()

/** Map grid indices to physical rows for the fast scroller. Header, optional
 * leading cover, empty state and the actions at the end each span a whole row. */
internal data class AlbumGridRows(val count: Int, val columns: Int, val hero: Boolean) {
    private val start = if (hero && count > 0) 2 else 1
    private val cells = count + 1 - start
    private val rows = (cells + columns - 1) / columns

    fun row(index: Int): Int = when {
        index < start -> index
        index < start + cells -> start + (index - start) / columns
        else -> index - cells + rows
    }

    fun firstIndex(row: Int): Int = when {
        row < start -> row
        row < start + rows -> start + (row - start) * columns
        else -> row - rows + cells
    }
}
