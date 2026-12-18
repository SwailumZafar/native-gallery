@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.nativegallery.model.*
import com.example.nativegallery.ui.components.*
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Decisions remain reversible until the gallery's normal trash flow completes. */
@Composable
internal fun PhotoReviewScreen(
    media: List<MediaItem>, albums: List<Album>, albumMedia: Map<String,List<MediaItem>>,
    onBack: () -> Unit, onTrash: (List<MediaItem>) -> Unit,
    libraryReady: Boolean = true,
    state: PhotoReviewState = viewModel(),
    deletedItems: List<RecentlyDeletedMedia> = emptyList(),
    onOpenDeleted: (RecentlyDeletedMedia, Rect) -> Unit = { _, _ -> },
    onRestoreDeleted: (List<RecentlyDeletedMedia>) -> Unit = {},
    onDeleteForever: (List<RecentlyDeletedMedia>) -> Unit = {},
    backEnabled: Boolean = true
) {
    val photos = remember(media) { reviewablePhotos(media) }
    val available = remember(photos) { photos.associateBy { it.id } }
    LaunchedEffect(available, libraryReady) { if (libraryReady) state.prune(available.keys) }
    val scoped = remember(photos, albumMedia, state.albumId) {
        if (state.albumId == null) photos else reviewablePhotos(albumMedia[state.albumId].orEmpty()).filter { it.id in available }
    }
    var albumPicker by remember { mutableStateOf(false) }
    var reviewTrash by remember { mutableStateOf(false) }
    var trashOpen by rememberSaveable { mutableStateOf(false) }
    val pending = state.trashIds.mapNotNull(available::get)
    val selected = if (state.selectedIds.isEmpty()) scoped else scoped.filter { it.id in state.selectedIds }
    fun back() { if (trashOpen) trashOpen = false else if (state.reviewing) state.pauseReview() else onBack() }
    BackHandler(enabled = backEnabled, onBack = ::back)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground) {
    AnimatedContent(trashOpen, transitionSpec = {
        (fadeIn(tween(200)) + slideInHorizontally(spring(.9f, 420f)) { it / 10 }) togetherWith
            (fadeOut(tween(140)) + slideOutHorizontally(tween(200)) { -it / 16 })
    }, label = "review trash navigation") { showingTrash ->
    if (showingTrash) RecentlyDeletedScreen(
        deletedItems = deletedItems,
        onBack = { trashOpen = false },
        onOpenMedia = onOpenDeleted,
        onRestoreSelected = onRestoreDeleted,
        onDeleteForeverSelected = onDeleteForever,
        contentPadding = PaddingValues(),
        title = "Trash",
        headerActions = {
            if (pending.isNotEmpty()) TextButton({ reviewTrash = true }) { Text("Marked (${pending.size})") }
        }
    ) else Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .safeDrawingPadding().padding(horizontal = 16.dp)) {
        GalleryScreenHeader("Swipe review", ::back, subtitle = if (state.reviewing)
            "${state.choices.size} of ${state.queue.size} reviewed" else "Choose an album or select photos",
            trailingContent = {
                if (state.reviewing) IconButton({ state.undo() }, enabled = state.choices.isNotEmpty() && !state.busy) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Undo last choice")
                }
                IconButton({ trashOpen = true }, enabled = !state.busy) {
                    BadgedBox(badge = { if (pending.isNotEmpty()) Badge { Text("${pending.size}") } }) {
                        Icon(Icons.Default.DeleteOutline, "Open review trash")
                    }
                }
            })
        AnimatedContent(state.reviewing, Modifier.weight(1f), transitionSpec = {
            (fadeIn(tween(180)) + slideInHorizontally(spring(.86f,400f)) { it / 12 }) togetherWith fadeOut(tween(120))
        }, label = "review stage") { reviewing ->
            if (!reviewing) Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ albumPicker = true }) {
                        Icon(Icons.Default.PhotoAlbum, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(albums.firstOrNull { it.id == state.albumId }?.name ?: "All photos", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.ExpandMore, null)
                    }
                    Spacer(Modifier.weight(1f))
                    if (state.selectedIds.isNotEmpty()) TextButton({ state.selectedIds = emptySet() }) { Text("Clear") }
                }
                Text("Choose photos, or review the whole album.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
                if (scoped.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Text("No photos in this album") }
                else LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f).testTag("review-selection"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(scoped, key = { it.id }) { item ->
                        Box {
                            MediaThumbnail(item, Modifier.aspectRatio(1f).testTag("review-select-${item.id}"),
                                cornerRadius = 12.dp, selected = item.id in state.selectedIds, onClick = { state.toggle(item.id) })
                            if (item.id in state.selectedIds) Icon(Icons.Default.CheckCircle, "Selected",
                                Modifier.align(Alignment.TopEnd).padding(6.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (state.queue.isNotEmpty()) FilledTonalButton({ state.resumeReview() }, Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text("Resume review")
                }
                Button({ state.begin(selected) }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Text("Review ${selected.size} ${if (selected.size == 1) "photo" else "photos"}")
                }
            } else Column(Modifier.fillMaxSize()) {
                val progress by animateFloatAsState(if (state.queue.isEmpty()) 1f else state.choices.size.toFloat()/state.queue.size,
                    spring(.9f,350f), label = "review progress")
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    gapSize = 0.dp, drawStopIndicator = {})
                if (state.current != null || state.exitingCount > 0) {
                    PhotoReviewDeck(state, Modifier.weight(1f))
                } else Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("All reviewed", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
                    Text("${state.kept} kept · ${pending.size} marked for trash", modifier = Modifier.padding(top = 8.dp))
                    if (pending.isNotEmpty()) FilledTonalButton({ reviewTrash = true }, Modifier.padding(top = 20.dp)) {
                        Text("Review marked (${pending.size})")
                    }
                    TextButton({ state.chooseAgain() }) { Text("Choose more photos") }
                }
            }
        }
    }
    }
    }
    if (albumPicker) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") }
        ModalBottomSheet({ albumPicker = false }, sheetState = sheet) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).navigationBarsPadding().padding(20.dp)) {
                Text("Choose an album", style = MaterialTheme.typography.titleLarge)
                SearchPill(Modifier.padding(vertical = 12.dp), "Search albums", query, onQueryChange = { query = it })
                LazyColumn {
                    item { TextButton({ scope.launch { sheet.hide(); state.albumId = null; state.selectedIds = emptySet(); albumPicker = false } }) { Text("All photos · ${photos.size}") } }
                    items(albums.filter { !it.isAllPhotos && it.name.contains(query, true) }, key = { it.id }) { album ->
                        val count = albumMedia[album.id].orEmpty().count { it.id in available }
                        if (count > 0) ListItem(headlineContent = { Text(album.name) }, supportingContent = { Text("$count ${if (count == 1) "photo" else "photos"}") },
                            leadingContent = { Icon(Icons.Default.PhotoAlbum, null) }, modifier = Modifier.bouncyClickable {
                                scope.launch { sheet.hide(); state.albumId = album.id; state.selectedIds = emptySet(); albumPicker = false }
                            })
                    }
                }
            }
        }
    }
    if (reviewTrash) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        LaunchedEffect(pending.isEmpty()) { if (pending.isEmpty()) { sheet.hide(); reviewTrash = false } }
        ModalBottomSheet({ reviewTrash = false }, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).navigationBarsPadding().padding(20.dp)) {
            Text("Review before moving to trash", style = MaterialTheme.typography.titleLarge)
            TextButton({ scope.launch { sheet.hide(); reviewTrash = false; trashOpen = true } }) { Text("Open trash (${deletedItems.size})") }
            Text("Tap a photo to keep it instead.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 10.dp))
            LazyVerticalGrid(GridCells.Adaptive(90.dp), Modifier.weight(1f, false).testTag("review-trash-grid"),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(pending, key = { it.id }) { item -> MediaThumbnail(item, Modifier.aspectRatio(1f).testTag("review-restore-${item.id}"), onClick = { state.restore(item.id) }) }
            }
            Button({ onTrash(pending) }, enabled = pending.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
                Text("Move ${pending.size} to trash")
            }
            TextButton({ scope.launch { sheet.hide(); reviewTrash = false } }, Modifier.align(Alignment.CenterHorizontally)) { Text("Continue reviewing") }
        }
    }
    }
}

private class ReviewFlight(val item: MediaItem, val offset: Animatable<Float, AnimationVector1D>)
private class ReviewActions {
    var keep: (() -> Unit)? = null
    var trash: (() -> Unit)? = null
}

@Composable
private fun PhotoReviewDeck(state: PhotoReviewState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val flights = remember { mutableStateListOf<ReviewFlight>() }
    val actions = remember { ReviewActions() }
    val minimumTravel = with(LocalDensity.current) { 8.dp.toPx() }
    var handoffScale by remember { mutableFloatStateOf(1f) }
    DisposableEffect(Unit) { onDispose { state.busy = false; state.exitingCount = 0 } }
    LaunchedEffect(state.current?.id) { flights.removeAll { it.item.id == state.current?.id }; state.exitingCount = flights.size }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        Column(Modifier.fillMaxSize()) {
            val current = state.current
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)), Alignment.Center) {
                if (current != null) key(current.id) {
                    val motion = remember { Animatable(0f) }
                    val entrance = remember { Animatable(handoffScale) }
                    var raw by remember { mutableFloatStateOf(0f) }
                    var dragging by remember { mutableStateOf(false) }
                    var returnJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                    LaunchedEffect(current.id) { entrance.animateTo(1f, spring(.92f, 700f)) }
                    DisposableEffect(current.id) { onDispose { returnJob?.cancel() } }
                    fun finish(keep: Boolean?) {
                        state.busy = false
                        if (!state.reviewing || state.current?.id != current.id) return
                        returnJob?.cancel()
                        if (keep == null) {
                            returnJob = scope.launch {
                                motion.snapTo(raw); dragging = false
                                motion.animateTo(0f, spring(.8f, 420f)); raw = 0f
                            }
                        } else {
                            val x = if (dragging) raw else motion.value
                            handoffScale = .97f + .03f * (abs(x) / (width * .22f)).coerceIn(0f, 1f)
                            val flight = ReviewFlight(current, Animatable(x))
                            if (flights.size >= 2) flights.removeAt(0)
                            flights += flight
                            state.exitingCount = flights.size
                            // Publish the next card now; its input never waits for an exit animation.
                            state.decide(keep, current.id)
                            scope.launch {
                                try { flight.offset.animateTo(if (keep) width * 1.2f else -width * 1.2f,
                                    tween(140, easing = FastOutSlowInEasing)) }
                                finally { flights.remove(flight); state.exitingCount = flights.size }
                            }
                        }
                    }
                    state.queue.drop(state.choices.size + 1).take(2).asReversed().forEach { next ->
                        key("preload-${next.id}") {
                            ReviewImage(next, Modifier.fillMaxSize().graphicsLayer {
                                val exposure = (abs(if (dragging) raw else motion.value) / (width * .22f)).coerceIn(0f, 1f)
                                scaleX = .97f + .03f * exposure; scaleY = scaleX
                                alpha = if (next.id == state.queue.getOrNull(state.choices.size + 1)?.id) .5f + .5f * exposure else 0f
                            })
                        }
                    }
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        val x = if (dragging) raw else motion.value
                        translationX = x; rotationZ = x / width * 7f
                        scaleX = entrance.value; scaleY = scaleX
                        alpha = (1f - abs(x) / width * .25f).coerceIn(0f, 1f)
                    }.draggable(rememberDraggableState { raw += it }, Orientation.Horizontal,
                        startDragImmediately = motion.isRunning,
                        onDragStarted = {
                            returnJob?.cancel(); motion.stop(); raw = motion.value
                            dragging = true; state.busy = true
                        }, onDragStopped = { velocity ->
                            finish(reviewSwipeDecision(raw, width, velocity, minimumTravel))
                        }).testTag("review-current")) {
                        ReviewImage(current, Modifier.fillMaxSize())
                        val x = if (dragging) raw else motion.value
                        val reveal = (abs(x) / (width * .22f)).coerceIn(0f, 1f)
                        Surface(Modifier.align(if (x > 0f) Alignment.TopStart else Alignment.TopEnd).padding(16.dp).graphicsLayer { alpha = reveal },
                            color = if (x > 0f) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp)) {
                            Text(if (x > 0f) "KEEP" else "TRASH", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    // Controls share the same immediate decision path as a released swipe.
                    SideEffect { actions.keep = { finish(true) }; actions.trash = { finish(false) } }
                }
                flights.forEach { flight -> key(flight) {
                    ReviewImage(flight.item, Modifier.fillMaxSize().graphicsLayer {
                        val x = flight.offset.value
                        translationX = x; rotationZ = x / width * 7f
                        alpha = (1f - abs(x) / width * .25f).coerceIn(0f, 1f)
                    }.testTag("review-outgoing-${flight.item.id}"))
                } }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp).testTag("review-actions"), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedButton({ actions.trash?.invoke() }, Modifier.weight(1f).height(52.dp), enabled = !state.busy && state.current != null) { Icon(Icons.Default.DeleteOutline,null); Spacer(Modifier.width(8.dp)); Text("Trash") }
                FilledTonalButton({ actions.keep?.invoke() }, Modifier.weight(1f).height(52.dp), enabled = !state.busy && state.current != null) { Icon(Icons.Default.Check,null); Spacer(Modifier.width(8.dp)); Text("Keep") }
            }
        }
    }
}

@Composable
private fun ReviewImage(item: MediaItem, modifier: Modifier) {
    GalleryImage(item.imageRes, item.contentUri ?: item.previewUri, "Photo to review", modifier,
        cornerRadius = 18.dp, contentScale = ContentScale.Fit, thumbnailSize = 1600,
        loadQuality = ImageLoadQuality.HighQuality, backgroundColor = Color.Black,
        cacheRevision = "${item.dateModifiedMillis}", animatedPlaceholder = false)
}
