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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.geometry.Rect
import com.example.nativegallery.data.ViewerTransitionStyle
import androidx.compose.material.icons.automirrored.filled.FactCheck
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

private enum class ReviewPage { Session, Choices, GalleryTrash }
private enum class ReviewFilter { All, Photos, Videos }

@Composable
internal fun reviewStorageLabel(items: List<MediaItem>): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    return remember(items, context, configuration) {
        val storage = reviewStorage(items)
        if (storage.knownBytes == 0L) "Size unknown"
        else {
            val size = android.text.format.Formatter.formatShortFileSize(context, storage.knownBytes)
            if (storage.hasUnknownSize) "≥ $size" else size
        }
    }
}

@Composable
private fun ReviewSelectionActions(
    reviewItems: List<MediaItem>,
    picked: List<MediaItem>,
    enabled: Boolean,
    onReview: () -> Unit,
    onTrash: () -> Unit
) {
    // Only the first pick and the last deselection change geometry. Subsequent
    // picks replace a single text run without overlapping springs or crossfades.
    val selecting = picked.isNotEmpty()
    val countLabel = remember(reviewItems) { reviewCountLabel(reviewItems) }
    val detail = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val height = maxOf(56.dp, 44.dp * LocalDensity.current.fontScale)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onReview, Modifier.weight(1f).height(height).testTag("review-start"),
            enabled = enabled && reviewItems.isNotEmpty(), contentPadding = PaddingValues(horizontal = 6.dp)) {
            if (selecting) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Review", maxLines = 1, modifier = Modifier.testTag("review-action-title"))
                    Text(countLabel, style = detail, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text("Review $countLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        AnimatedVisibility(
            visible = selecting,
            enter = expandHorizontally(spring(.81f, 400f), expandFrom = Alignment.Start) +
                fadeIn(tween(155, 30)),
            exit = shrinkHorizontally(spring(.92f, 495f), shrinkTowards = Alignment.Start) +
                fadeOut(tween(105))
        ) {
            // The outgoing button retains its label, never its ability to submit.
            var previous by remember { mutableStateOf(picked) }
            SideEffect { if (selecting) previous = picked }
            val shown = if (selecting) picked else previous
            val size = reviewStorageLabel(shown)
            FilledTonalButton(
                onClick = onTrash,
                modifier = Modifier.fillMaxWidth(.515f).padding(start = 10.dp).height(height)
                    .testTag("review-trash-selected")
                    .semantics { contentDescription = "Move ${shown.size} selected to trash" },
                enabled = enabled && selecting,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.DeleteOutline, null, Modifier.size(17.dp))
                        Text("Trash", maxLines = 1, modifier = Modifier.testTag("trash-action-title"))
                    }
                    Text(size, style = detail, maxLines = 1, modifier = Modifier.testTag("review-trash-size"))
                }
            }
        }
    }
}

/** Decisions remain reversible until the gallery's normal trash flow completes. */
@Composable
internal fun PhotoReviewScreen(
    media: List<MediaItem>, albums: List<Album>, albumMedia: Map<String,List<MediaItem>>,
    onBack: () -> Unit, onTrash: (List<MediaItem>) -> Unit,
    libraryReady: Boolean = true,
    state: PhotoReviewState = viewModel(),
    deletedItems: List<RecentlyDeletedMedia> = emptyList(),
    trashLoading: Boolean = false,
    trashLoadFailed: Boolean = false,
    onRefreshTrash: () -> Unit = {},
    movedIds: Set<String> = emptySet(),
    trashInFlight: Boolean = false,
    onOpenDeleted: (RecentlyDeletedMedia, Rect) -> Unit = { _, _ -> },
    onRestoreDeleted: (List<RecentlyDeletedMedia>) -> Unit = {},
    onDeleteForever: (List<RecentlyDeletedMedia>) -> Unit = {},
    backEnabled: Boolean = true,
    viewerStyle: ViewerTransitionStyle = ViewerTransitionStyle.Normal,
    videoOptions: ReviewVideoOptions = ReviewVideoOptions()
) {
    val itemsToReview = remember(media) { reviewableMedia(media) }
    val allTitle = remember(itemsToReview) {
        when {
            itemsToReview.none { it.isVideo } -> "All photos"
            itemsToReview.all { it.isVideo } -> "All videos"
            else -> "All photos and videos"
        }
    }
    val available = remember(itemsToReview) { itemsToReview.associateBy { it.id } }
    LaunchedEffect(available, libraryReady) { if (libraryReady) state.prune(available.keys) }
    val albumItems = remember(itemsToReview, albumMedia, state.albumId) {
        if (state.albumId == null) itemsToReview else reviewableMedia(albumMedia[state.albumId].orEmpty()).filter { it.id in available }
    }
    val mixed = remember(albumItems) { albumItems.any { it.isVideo } && albumItems.any { !it.isVideo } }
    var filter by rememberSaveable(state.albumId) { mutableStateOf(ReviewFilter.All) }
    val scoped = remember(albumItems, mixed, filter) {
        if (!mixed || filter == ReviewFilter.All) albumItems
        else albumItems.filter { it.isVideo == (filter == ReviewFilter.Videos) }
    }
    var albumPicker by remember { mutableStateOf(false) }
    var showChoices by rememberSaveable { mutableStateOf(false) }
    var trashOpen by rememberSaveable { mutableStateOf(false) }
    var replaceSession by remember { mutableStateOf(false) }
    val choicePages = rememberSaveableStateHolder()
    val resultKey = "choices:${state.albumId ?: ""}"
    val completed = state.reviewing && state.current == null && state.exitingCount == 0
    val page = when {
        trashOpen -> ReviewPage.GalleryTrash
        showChoices || completed -> ReviewPage.Choices
        else -> ReviewPage.Session
    }
    val positions = remember(scoped) { scoped.indices.associateBy { scoped[it].id } }
    val selection = state.selectedIds
    val picked = remember(scoped, selection) {
        // Small selections should not scan thousands of unrelated items per tap.
        when {
            selection.isEmpty() -> emptyList()
            selection.size > scoped.size / 4 -> scoped.filter { it.id in selection }
            else -> selection.mapNotNull(positions::get).sorted().map(scoped::get)
        }
    }
    // Only Review can default to the whole album. An exiting trash button must
    // never inherit that fallback, even for a tap during the Clear animation.
    val selected = if (state.selectedIds.isEmpty()) scoped else picked
    val confirmed = remember(deletedItems, movedIds) {
        if (movedIds.isEmpty()) 0 else deletedItems.count { it.mediaItem.id in movedIds }
    }
    val receipt = when {
        movedIds.isEmpty() -> null
        trashLoading -> "Checking Recently deleted…"
        trashLoadFailed -> "Couldn’t check Recently deleted"
        confirmed < movedIds.size -> "Found $confirmed of ${movedIds.size} in Recently deleted"
        else -> "$confirmed moved to Recently deleted"
    }
    fun openTrash() {
        onRefreshTrash()
        trashOpen = true
    }
    fun back() {
        when {
            trashOpen -> trashOpen = false
            showChoices || completed -> {
                showChoices = false
                if (completed) state.pauseReview()
            }
            state.reviewing -> state.pauseReview()
            else -> onBack()
        }
    }
    BackHandler(enabled = backEnabled, onBack = ::back)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground) {
    AnimatedContent(page, transitionSpec = {
        val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
        (fadeIn(tween(200)) + slideInHorizontally(spring(.9f, 420f)) { direction * it / 10 }) togetherWith
            (fadeOut(tween(170, delayMillis = 85)) + slideOutHorizontally(tween(200)) { -direction * it / 16 })
    }, label = "review navigation") { showing ->
    when (showing) {
        ReviewPage.GalleryTrash -> RecentlyDeletedScreen(
            deletedItems = deletedItems, onBack = { trashOpen = false },
            onOpenMedia = onOpenDeleted, onRestoreSelected = onRestoreDeleted,
            onDeleteForeverSelected = onDeleteForever, contentPadding = PaddingValues(),
            loading = trashLoading, loadFailed = trashLoadFailed, onRetry = onRefreshTrash
        )
        ReviewPage.Choices -> choicePages.SaveableStateProvider(resultKey) {
            ReviewChoices(state, available, viewerStyle, videoOptions, onBack = ::back,
                onOpenTrash = ::openTrash, receipt = receipt, trashInFlight = trashInFlight,
                onTrash = onTrash, active = page == ReviewPage.Choices && backEnabled)
        }
        ReviewPage.Session -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .safeDrawingPadding().padding(horizontal = 16.dp)) {
        GalleryScreenHeader("Keep or Trash", ::back, subtitle = if (state.reviewing)
            "${state.choices.size} of ${state.queue.size} reviewed" else "Choose an album or select items",
            trailingContent = {
                if (state.reviewing) IconButton({ state.undo() }, enabled = state.choices.isNotEmpty() && !state.busy) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Undo last choice")
                }
                if (!state.reviewing && state.current != null) {
                    IconButton({ state.resumeReview() }) {
                        Icon(Icons.Default.PlayArrow, "Resume review")
                    }
                }
                IconButton({ showChoices = true }, enabled = !state.busy) {
                    BadgedBox(badge = { if (state.choices.isNotEmpty()) Badge { Text("${state.choices.size}") } }) {
                        Icon(Icons.AutoMirrored.Filled.FactCheck, "Review choices")
                    }
                }
            })
        AnimatedContent(state.reviewing, Modifier.weight(1f), transitionSpec = {
            (fadeIn(tween(180)) + slideInHorizontally(spring(.86f,400f)) { it / 12 }) togetherWith fadeOut(tween(140, delayMillis = 80))
        }, label = "review stage") { reviewing ->
            if (!reviewing) Column(Modifier.fillMaxSize()) {
                val title = albums.firstOrNull { it.id == state.albumId }?.name ?: allTitle
                Surface(Modifier.fillMaxWidth().padding(vertical = 12.dp).bouncyClickable { albumPicker = true },
                    color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp)) {
                    ReviewAlbumRow(title, albumItems, state.progressIn(state.albumId), picker = false)
                }
                if (mixed) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ReviewFilter.entries.forEachIndexed { index, option ->
                            SegmentedButton(selected = filter == option,
                                shape = SegmentedButtonDefaults.itemShape(index, ReviewFilter.entries.size),
                                onClick = {
                                    if (filter != option) {
                                        state.selectedIds = emptySet()
                                        filter = option
                                    }
                                }) { Text(option.name, maxLines = 1) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (receipt != null && state.selectedIds.isEmpty()) {
                        TextButton(::openTrash, Modifier.fillMaxWidth()) {
                            Text(receipt)
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    } else {
                        Text(if (trashInFlight) "Moving to trash…"
                            else if (state.selectedIds.isNotEmpty()) "${selected.size} selected"
                            else if (mixed && filter != ReviewFilter.All) "Select items or review all ${filter.name.lowercase()}"
                            else "Select items or review the whole album",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f))
                        AnimatedVisibility(state.selectedIds.isNotEmpty()) {
                            TextButton({ state.selectedIds = emptySet() }, enabled = !trashInFlight) { Text("Clear") }
                        }
                    }
                }
                if (scoped.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Text("This album is empty") }
                else LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f).testTag("review-selection"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(scoped, key = { it.id }) { item ->
                        val checked by remember(state, item.id) { derivedStateOf { item.id in state.selectedIds } }
                        MediaThumbnail(item, Modifier.aspectRatio(1f).testTag("review-select-${item.id}"),
                            cornerRadius = 12.dp, selected = checked, onClick = { state.toggle(item.id) })
                    }
                }
                ReviewSelectionActions(selected, picked, !trashInFlight,
                    onReview = {
                        if (state.choices.isEmpty()) {
                            choicePages.removeState(resultKey)
                            state.begin(selected)
                        } else replaceSession = true
                    },
                    onTrash = {
                        val current = picked.filter { it.id in state.selectedIds }
                        if (current.isNotEmpty() && !trashInFlight) onTrash(current)
                    })
            } else Column(Modifier.fillMaxSize()) {
                val progress by animateFloatAsState(if (state.queue.isEmpty()) 1f else state.choices.size.toFloat()/state.queue.size,
                    spring(.9f,350f), label = "review progress")
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    gapSize = 0.dp, drawStopIndicator = {})
                if (state.current != null || state.exitingCount > 0) {
                    PhotoReviewDeck(state, Modifier.weight(1f), videoOptions,
                        active = backEnabled && page == ReviewPage.Session && state.reviewing)
                } else Spacer(Modifier.weight(1f))
            }
        }
    }
    }
    }
    }
    if (replaceSession) AlertDialog(
        onDismissRequest = { replaceSession = false },
        title = { Text("Start a new review?") },
        text = { Text("Your previous choices will be cleared. Nothing will be moved to trash.") },
        confirmButton = { TextButton({ replaceSession = false; choicePages.removeState(resultKey); state.begin(selected) }) { Text("Start new review") } },
        dismissButton = { TextButton({ replaceSession = false }) { Text("Cancel") } }
    )
    if (albumPicker) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") }
        ModalBottomSheet({ albumPicker = false }, sheetState = sheet) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).navigationBarsPadding().padding(20.dp)) {
                Text("Choose an album", style = MaterialTheme.typography.titleLarge)
                SearchPill(Modifier.padding(vertical = 12.dp), "Search albums", query, onQueryChange = { query = it })
                val reviewAlbums = remember(albums, albumMedia, available) {
                    albums.filter { !it.isAllPhotos && !it.isHidden &&
                        hasReviewableMedia(albumMedia[it.id].orEmpty(), available.keys) }
                }
                val matches = remember(reviewAlbums, query) { reviewAlbums.filter { it.name.contains(query.trim(), true) } }
                fun choose(id: String?) {
                    scope.launch {
                        sheet.hide()
                        state.selectAlbum(id)
                        albumPicker = false
                    }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (allTitle.contains(query.trim(), true)) item {
                        AlbumOption(allTitle, null, itemsToReview, state, ::choose)
                    }
                    items(matches, key = { it.id }) { album ->
                        val candidates = albumMedia[album.id].orEmpty()
                        val entries = remember(candidates, available) {
                            reviewableMedia(candidates).filter { it.id in available }
                        }
                        if (entries.isNotEmpty()) AlbumOption(album.name, album.id, entries, state, ::choose)
                    }
                    if (matches.isEmpty() && !allTitle.contains(query.trim(), true)) item {
                        Text("No matching albums", Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumOption(title: String, id: String?, itemsToReview: List<MediaItem>, state: PhotoReviewState, choose: (String?) -> Unit) {
    val selected = state.albumId == id
    Surface(Modifier.fillMaxWidth().bouncyClickable { choose(id) }, shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent) {
        ReviewAlbumRow(title, itemsToReview, state.progressIn(id), picker = true, selected = selected)
    }
}

@Composable
private fun ReviewAlbumRow(title: String, itemsToReview: List<MediaItem>, progress: Pair<Int, Int>?,
    picker: Boolean, selected: Boolean = false) {
    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val cover = itemsToReview.firstOrNull()
        if (cover != null) GalleryImage(cover.imageRes, cover.contentUri ?: cover.previewUri, "Cover for $title",
            Modifier.size(if (picker) 60.dp else 48.dp), cornerRadius = 12.dp, thumbnailSize = if (cover.isVideo) 384 else 256,
            isVideo = mediaThumbnailIsVideo(cover), preferMedia3 = preferMedia3Poster(cover),
            cacheRevision = mediaThumbnailCacheRevision(cover), animateImageChanges = true)
        else Icon(Icons.Default.PhotoAlbum, null, Modifier.size(48.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (progress != null) "${progress.first} of ${progress.second} reviewed"
                else remember(itemsToReview) { reviewCountLabel(itemsToReview) },
                style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .72f))
            if (progress != null) LinearProgressIndicator(progress = { progress.first.toFloat() / progress.second },
                modifier = Modifier.fillMaxWidth().height(3.dp), gapSize = 0.dp, drawStopIndicator = {})
        }
        if (!picker) Icon(Icons.Default.ExpandMore, "Choose an album")
        else if (selected) Icon(Icons.Default.CheckCircle, "Current album", tint = MaterialTheme.colorScheme.primary)
    }
}

private class ReviewFlight(val item: MediaItem, val offset: Animatable<Float, AnimationVector1D>)
private class ReviewActions {
    var keep: (() -> Unit)? = null
    var trash: (() -> Unit)? = null
}

@Composable
private fun PhotoReviewDeck(state: PhotoReviewState, modifier: Modifier, videoOptions: ReviewVideoOptions, active: Boolean) {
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
            val video = rememberReviewVideo(current, videoOptions, active)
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
                    listOfNotNull(state.queue.getOrNull(state.choices.size + 2), state.queue.getOrNull(state.choices.size + 1)).forEach { next ->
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
                        if (video != null) ReviewVideoSurface(video) else ReviewImage(current, Modifier.fillMaxSize())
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
            if (video != null) ReviewVideoControls(video)
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp).testTag("review-actions"), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedButton({ actions.trash?.invoke() }, Modifier.weight(1f).height(52.dp), enabled = !state.busy && state.current != null) { Icon(Icons.Default.DeleteOutline,null); Spacer(Modifier.width(8.dp)); Text("Trash") }
                FilledTonalButton({ actions.keep?.invoke() }, Modifier.weight(1f).height(52.dp), enabled = !state.busy && state.current != null) { Icon(Icons.Default.Check,null); Spacer(Modifier.width(8.dp)); Text("Keep") }
            }
        }
    }
}

@Composable
internal fun ReviewImage(item: MediaItem, modifier: Modifier) {
    GalleryImage(item.imageRes, item.contentUri ?: item.previewUri, if (item.isVideo) "Video to review" else "Photo to review", modifier,
        cornerRadius = 18.dp, contentScale = ContentScale.Fit, thumbnailSize = if (item.isVideo) 384 else 1600,
        isVideo = mediaThumbnailIsVideo(item), preferMedia3 = preferMedia3Poster(item),
        loadQuality = if (item.isVideo) ImageLoadQuality.Thumbnail else ImageLoadQuality.HighQuality,
        backgroundColor = Color.Black,
        cacheRevision = com.example.nativegallery.ui.components.mediaThumbnailCacheRevision(item),
        initialBitmap = remember(item.id) {
            com.example.nativegallery.ui.components.DisplayedBitmapCache.get(item.contentUri ?: item.previewUri)
        }, animatedPlaceholder = false)
}
