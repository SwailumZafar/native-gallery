@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.nativegallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail

@Composable
internal fun ReviewChoices(
    state: PhotoReviewState,
    available: Map<String, MediaItem>,
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    active: Boolean
) {
    val (kept, marked) = remember(state.choices, available) {
        val (yes, no) = state.choices.partition { it.keep }
        yes.mapNotNull { available[it.id] } to no.mapNotNull { available[it.id] }
    }
    var showKept by rememberSaveable { mutableStateOf(marked.isEmpty() && kept.isNotEmpty()) }
    var previewId by rememberSaveable { mutableStateOf<String?>(null) }
    val items = if (showKept) kept else marked
    val preview = previewId
    val keptScroll = rememberLazyGridState()
    val markedScroll = rememberLazyGridState()
    BackHandler(active && preview != null) { previewId = null }
    LaunchedEffect(items, preview) {
        if (preview != null && items.none { it.id == preview }) previewId = null
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        Column(Modifier.fillMaxSize().then(if (preview != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            GalleryScreenHeader("Review choices", onBack,
                subtitle = if (state.choices.isEmpty()) "No photos to review" else "Tap a photo to view or change your choice",
                trailingContent = {
                    IconButton(onOpenTrash) { Icon(Icons.Default.DeleteOutline, "Open Gallery trash") }
                })
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)
                .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)) {
                val slot = maxWidth / 2
                val offset by animateDpAsState(if (showKept) 0.dp else slot,
                    spring(.86f, 480f), label = "review tab")
                Box(Modifier.offset(x = offset).width(slot).height(46.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp)))
                Row {
                    listOf("Kept (${kept.size})", "Marked (${marked.size})").forEachIndexed { index, title ->
                        val selected = showKept == (index == 0)
                        Box(Modifier.width(slot).height(46.dp).clip(RoundedCornerShape(14.dp))
                            .selectable(selected, role = Role.Tab, onClick = { showKept = index == 0 }),
                            contentAlignment = Alignment.Center) {
                            Text(title, style = MaterialTheme.typography.titleSmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            AnimatedContent(showKept, Modifier.weight(1f), transitionSpec = {
                val direction = if (targetState) -1 else 1
                (fadeIn(tween(180)) + slideInHorizontally(tween(230)) { direction * it / 10 }) togetherWith
                    (fadeOut(tween(130)) + slideOutHorizontally(tween(180)) { -direction * it / 10 })
            }, label = "review group") { keep ->
                val group = if (keep) kept else marked
                if (group.isEmpty()) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (keep) Icons.Default.CheckCircleOutline else Icons.Default.DeleteOutline,
                            null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Text(if (keep) "No kept photos" else "Nothing marked for trash",
                            style = MaterialTheme.typography.titleMedium)
                    }
                } else LazyVerticalGrid(
                    columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize(),
                    state = if (keep) keptScroll else markedScroll,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(group, key = { it.id }) { item ->
                        MediaThumbnail(item, Modifier.aspectRatio(.84f).animateItem()
                            .testTag("choice-${item.id}"), cornerRadius = 16.dp,
                            onClick = { if (showKept == keep) previewId = item.id })
                    }
                }
            }
            AnimatedVisibility(!showKept && marked.isNotEmpty()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text("Marked photos stay in your library until you confirm.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Button({ onTrash(marked) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError)) {
                        Icon(Icons.Default.DeleteOutline, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Move ${marked.size} to trash")
                    }
                }
            }
            TextButton(onBack, Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Text(if (!state.reviewing || state.current == null) "Back to photos" else "Continue reviewing")
            }
        }
        AnimatedVisibility(preview != null && items.isNotEmpty(),
            enter = fadeIn(tween(180)) + scaleIn(initialScale = .96f, animationSpec = spring(.9f, 460f)),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = .97f)) {
            // Keep the exiting preview stable even if the last item changes groups.
            val start = remember { items.indexOfFirst { it.id == preview }.coerceAtLeast(0) }
            val group = remember { items }
            val pager = rememberPagerState(initialPage = start) { group.size }
            val current = group[pager.currentPage]
            Surface(Modifier.fillMaxSize().testTag("choice-preview"), color = MaterialTheme.colorScheme.background) {
                Column {
                    GalleryScreenHeader(if (showKept) "Kept" else "Marked for trash", { previewId = null },
                        subtitle = "${pager.currentPage + 1} of ${group.size}")
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 12.dp,
                        key = { group[it].id }) { index ->
                        ChoicePhoto(group[index])
                    }
                    FilledTonalButton({
                        state.revise(current.id, keep = !showKept)
                        previewId = null
                    }, Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
                        enabled = active && preview != null && !pager.isScrollInProgress && current.id in available) {
                        Icon(if (showKept) Icons.Default.DeleteOutline else Icons.Default.Check, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (showKept) "Mark for trash" else "Keep photo")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoicePhoto(item: MediaItem) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun transform(scale: Float, offset: Offset) {
        zoom = scale.coerceIn(1f, 5f)
        val dx = size.width * (zoom - 1f) / 2
        val dy = size.height * (zoom - 1f) / 2
        pan = Offset(offset.x.coerceIn(-dx, dx), offset.y.coerceIn(-dy, dy))
    }
    val gestures = rememberTransformableState { scale, delta, _ -> transform(zoom * scale, pan + delta) }
    val displayedZoom by animateFloatAsState(zoom, if (gestures.isTransformInProgress) snap() else spring(.9f, 550f),
        label = "review zoom")
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).onSizeChanged { size = it }
        .transformable(gestures, canPan = { zoom > 1f })
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = {
            transform(if (zoom > 1f) 1f else 2.5f, Offset.Zero)
        }) }) {
        ReviewImage(item, Modifier.fillMaxSize().graphicsLayer {
            scaleX = displayedZoom
            scaleY = displayedZoom
            translationX = pan.x
            translationY = pan.y
        })
    }
}
