package com.example.nativegallery.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos

/** Submit the moving captured cover before composing a new album's grid. */
@Composable
internal fun rememberAlbumPageReady(
    albumId: String,
    deferNewPage: Boolean,
    stageBehindCover: Boolean = false
): State<Boolean> {
    val ready = remember(albumId) { mutableStateOf(!deferNewPage) }
    LaunchedEffect(albumId, deferNewPage) {
        if (!ready.value) {
            // The first animation frame establishes time zero. A normal captured
            // cover can submit its first moving frame before measuring the grid.
            // Loss of the cover or a reversal cancels this wait immediately.
            if (deferNewPage) repeat(if (stageBehindCover) 2 else 1) { withFrameNanos { } }
            ready.value = true
        }
    }
    return ready
}

/** Only a fully covered new page can spread its first measure across frames.
 * The first exposed frame, a reversal, or losing the source immediately lifts
 * the limit. The existing page and its scroll position survive later closes. */
@Composable
internal fun rememberAlbumOpeningRowLimit(
    transition: () -> AlbumTransitionSpec?,
    rootWidth: Float
): State<Int> {
    // The cover gets a frame before the page, so the spring may already have
    // left zero. Gate on what is actually drawn, not on the animation start.
    val budget = remember {
        // Only the initial decision belongs to composition. The derived state
        // below observes reversals until the last batch is mounted.
        val covered = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            transition().coversGrid(rootWidth)
        }
        mutableIntStateOf(if (covered) 0 else Int.MAX_VALUE)
    }
    LaunchedEffect(Unit) {
        if (budget.intValue == Int.MAX_VALUE) return@LaunchedEffect
        // The first row shares a frame with the header.
        for (rows in intArrayOf(1, 4, 7, Int.MAX_VALUE)) {
            withFrameNanos { }
            budget.intValue = rows
        }
    }
    // Keep the State reference passed to the lazy list stable on handoff and
    // Back. A settled page no longer needs to observe the transition at all.
    val latest = rememberUpdatedState(transition)
    return remember(rootWidth) {
        derivedStateOf(structuralEqualityPolicy()) {
            val rows = budget.intValue
            if (rows < Int.MAX_VALUE && latest.value().coversGrid(rootWidth)) rows else Int.MAX_VALUE
        }
    }
}

private fun AlbumTransitionSpec?.coversGrid(rootWidth: Float): Boolean {
    if (this == null || mode != AlbumTransitionMode.Opening ||
        (source?.available != true && previewBitmap?.isRecycled != false)) return false
    val fraction = motion.progress.value
    if (classicAnimation) return fraction <= ClassicPageRevealStart
    return albumCoverAlpha(tileBounds, fraction, rootWidth, smoothPacing = true, centerCover = centerCover) == 1f
}
