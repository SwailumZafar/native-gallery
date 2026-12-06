@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.example.nativegallery.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.MediaThumbnail

/** One-finger scrolling passes through; only a two-finger pinch claims the gesture. */
@Composable
internal fun PlacePhotoGrid(
    media: List<MediaItem>,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    selected: Set<String>? = null,
    selectionMode: Boolean = false,
    gridTestTag: String = "resizable-place-grid",
    activeMediaId: String? = null,
    sharedElementPrefix: String? = null,
    onMediaBoundsChanged: ((MediaItem, Rect) -> Unit)? = null,
    onLongClick: ((MediaItem) -> Unit)? = null,
    onToggle: (MediaItem) -> Unit = {},
    onOpen: (MediaItem, Rect, Int) -> Unit
) {
    BoxWithConstraints(modifier) {
        val initialColumns = (maxWidth / 112.dp).toInt().coerceIn(2, 6)
        var columns by rememberSaveable { mutableIntStateOf(initialColumns) }
        var pinchScale by remember { mutableFloatStateOf(1f) }
        val scale by animateFloatAsState(pinchScale, spring(dampingRatio = .9f, stiffness = 600f), label = "place grid pinch")
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            state = state,
            modifier = Modifier
                .fillMaxSize()
                .testTag(gridTestTag)
                .semantics { stateDescription = "$columns columns" }
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var cumulative = 1f
                        var pinching = false
                        try {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    pinching = true
                                    cumulative *= event.calculateZoom()
                                    pinchScale = (1f + (cumulative - 1f) * .15f).coerceIn(.96f, 1.04f)
                                    if (cumulative >= 1.14f && columns > 1) { columns--; cumulative = 1f; pinchScale = 1f }
                                    else if (cumulative <= .86f && columns < 6) { columns++; cumulative = 1f; pinchScale = 1f }
                                }
                                if (pinching) event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        } finally { pinchScale = 1f }
                    }
                },
            contentPadding = PaddingValues(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            items(media, key = { it.id }) { item ->
                val checked = selected?.contains(item.id) == true
                val key = sharedElementPrefix?.let { "$it-media-${item.id}" }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            placementSpec = spring(dampingRatio = .9f, stiffness = 400f)
                        )
                ) {
                    MediaThumbnail(
                        mediaItem = item,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (checked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                else Modifier
                            ),
                        cornerRadius = 8.dp,
                        sharedElementKey = key,
                        isSharedElementSourceHidden = item.id == activeMediaId,
                        selected = selectionMode && checked,
                        onBoundsChanged = onMediaBoundsChanged?.let { cb -> { bounds -> cb(item, bounds) } },
                        onLongClick = onLongClick?.let { cb -> { cb(item) } },
                        onClickWithBounds = { bounds ->
                            if (selectionMode) {
                                onToggle(item)
                            } else {
                                onMediaBoundsChanged?.invoke(item, bounds)
                                onOpen(item, bounds, columns)
                            }
                        }
                    )
                    if (selected != null && !selectionMode) {
                        Box(Modifier.align(Alignment.TopEnd).size(44.dp)) {
                            Box(
                                Modifier
                                    .align(Alignment.Center)
                                    .size(26.dp)
                                    .background(Color.Black.copy(alpha = .38f), RoundedCornerShape(6.dp))
                            )
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggle(item) },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("place-select-${item.id}")
                                    .semantics { contentDescription = "Select ${item.title}" },
                                colors = CheckboxDefaults.colors(
                                    uncheckedColor = Color.White,
                                    checkedColor = MaterialTheme.colorScheme.primary,
                                    checkmarkColor = MaterialTheme.colorScheme.onPrimary
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
