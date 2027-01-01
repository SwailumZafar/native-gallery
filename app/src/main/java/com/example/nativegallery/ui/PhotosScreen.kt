@file:OptIn(
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.example.nativegallery.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.testTag

import androidx.compose.foundation.gestures.scrollBy

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.MediaSelectionActionBar
import com.example.nativegallery.ui.components.MediaSelectionTopBar
import com.example.nativegallery.ui.components.SelectionBarSpringEnter
import com.example.nativegallery.ui.components.SelectionBarSpringExit
import com.example.nativegallery.ui.components.SelectionTopBarSpringEnter
import com.example.nativegallery.ui.components.SelectionTopBarSpringExit
import com.example.nativegallery.ui.components.GalleryMotion
import com.example.nativegallery.ui.components.GalleryFastScroller
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.MotionSpecs
import com.example.nativegallery.ui.components.PremiumDropdownDivider
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownDivider
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import com.example.nativegallery.ui.components.PremiumOverflowButton
import com.example.nativegallery.ui.components.SearchPill
import com.example.nativegallery.ui.components.SkeletonBlock
import com.example.nativegallery.ui.components.solarTactile

private enum class DragSelectMode {
    Add,
    Remove
}

private class PhotoBoundsRef(var value: Rect = Rect.Zero)

private val RefreshSkeletonMillis = GalleryMotion.SkeletonVisibleMillis

enum class PhotoGridFilter(val label: String) {
    All("All"),
    Photos("Photos"),
    Videos("Videos"),
    Favorites("Favorites")
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PhotosScreen(
    mediaItems: List<MediaItem>,
    favoriteMediaIds: Set<String> = emptySet(),
    contentPadding: PaddingValues,
    mediaAccessNotice: (@Composable () -> Unit)? = null,
    isLoading: Boolean = false,
    isActive: Boolean = true,
    searchQuery: String = "",
    searchLoading: Boolean = false,
    gridColumns: Int = 4,
    onGridColumnsChange: (Int) -> Unit = {},
    listState: LazyListState,
    revealMediaId: String? = null,
    onGridViewportChanged: (Rect) -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    selectedMediaIds: Set<String> = emptySet(),
    onMediaLongClick: (MediaItem) -> Unit = {},
    onMediaSelectionToggle: (MediaItem) -> Unit = {},
    onSelectionClear: () -> Unit = {},
    onSelectAllVisible: () -> Unit = {},
    onSelectItems: ((List<MediaItem>) -> Unit)? = null,
    onDeleteSelected: () -> Unit = {},
    onShareSelected: () -> Unit = {},
    onHideSelected: () -> Unit = {},
    onMoveSelected: () -> Unit = {},
    onCompareSelected: (() -> Unit)? = null,
    onCollageSelected: (() -> Unit)? = null,
    onRefresh: () -> Unit = {},
    refreshStyle: com.example.nativegallery.data.GalleryRefreshStyle = com.example.nativegallery.data.GalleryRefreshStyle.SyncSpin,
    refreshAction: (suspend () -> Boolean)? = null,
    onOpenSettings: () -> Unit = {},
    onMediaBoundsChanged: (MediaItem, Rect) -> Unit = { _, _ -> },
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedBoundsTransform: BoundsTransform? = null,
    activeSharedElementKey: Any? = null,
    onMediaClickWithItems: ((MediaItem, List<MediaItem>, Rect, String, String) -> Unit)? = null,
    onMediaClick: (MediaItem, Rect, String, String) -> Unit = { _, _, _, _ -> }
) {
    var selectedFilter by rememberSaveable { mutableStateOf(PhotoGridFilter.All) }
    var sortMode by rememberSaveable { mutableStateOf(AlbumDetailSortMode.Newest) }

    val filteredMediaItems = remember(mediaItems, selectedFilter, favoriteMediaIds, sortMode) {
        val filtered = when (selectedFilter) {
            PhotoGridFilter.All -> mediaItems
            PhotoGridFilter.Photos -> mediaItems.filter { !it.isVideo }
            PhotoGridFilter.Videos -> mediaItems.filter { it.isVideo }
            PhotoGridFilter.Favorites -> mediaItems.filter { favoriteMediaIds.contains(it.id) }
        }
        sortAlbumMedia(filtered, sortMode)
    }
    val sections = remember(filteredMediaItems, sortMode) {
        val grouped = if (sortMode.groupsByDate) filteredMediaItems.groupBy { it.dateLabel }
            else mapOf(sortMode.label to filteredMediaItems)
        grouped.entries.toList()
    }
    val headerCollapse = remember(listState) {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> (listState.firstVisibleItemScrollOffset / 280f).coerceIn(0f, 1f)
            }
        }
    }
    val tileBounds = remember { mutableMapOf<String, Rect>() }
    // LazyListScope builds its section callbacks outside composition. Keep
    // their identities stable when a retained tab gets new navigation handlers.
    // Read the current filter and handlers only when a tile is used.
    val latestBounds by rememberUpdatedState(onMediaBoundsChanged)
    val latestItems by rememberUpdatedState(filteredMediaItems)
    val latestOpenWithItems by rememberUpdatedState(onMediaClickWithItems)
    val latestOpen by rememberUpdatedState(onMediaClick)
    val latestLongClick by rememberUpdatedState(onMediaLongClick)
    val latestToggle by rememberUpdatedState(onMediaSelectionToggle)
    val recordBounds = remember {
        { item: MediaItem, bounds: Rect ->
            tileBounds[item.id] = bounds
            latestBounds(item, bounds)
        }
    }
    val openTile = remember {
        { item: MediaItem, bounds: Rect, key: String, prefix: String ->
            latestOpenWithItems?.invoke(item, latestItems, bounds, key, prefix)
                ?: latestOpen(item, bounds, key, prefix)
        }
    }
    val longClickTile = remember { { item: MediaItem -> latestLongClick(item) } }
    val toggleTile = remember { { item: MediaItem -> latestToggle(item) } }
    val rootBounds = remember { PhotoBoundsRef() }
    val latestSelectedMediaIds by rememberUpdatedState(selectedMediaIds)
    val isSelectionMode = selectedMediaIds.isNotEmpty()
    val showLoading = isLoading
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val revealOffsetPx = with(density) { 72.dp.roundToPx() }
    val gridTopInsetPx = with(density) { contentPadding.calculateTopPadding().toPx() }
    val gridBottomInsetPx = with(density) { contentPadding.calculateBottomPadding().toPx() }
    val pinchScaleAnim = remember { Animatable(1f) }
    val trackTileBounds = shouldTrackPhotoTileBounds(isSelectionMode, revealMediaId != null)
    // Visible requests remain live during touch scrolling; bounded IO keeps them off the UI thread.
    val deferThumbnailLoads = remember { mutableStateOf(false) }
    val prefetchRowStarts = remember(sections, gridColumns) {
        photoGridRowStarts(sections.map { it.value.size }, gridColumns)
    }
    PrefetchMediaGrid(filteredMediaItems, listState, gridColumns, prefetchRowStarts)
    PreserveMediaRefreshAnchor(filteredMediaItems, prefetchRowStarts, listState,
        listOf(gridColumns, selectedFilter, searchQuery, sortMode)) { id ->
        galleryPhotoListIndex(filteredMediaItems, id, gridColumns, groupByDate = sortMode.groupsByDate)
    }

    val currentGridColumns by rememberUpdatedState(gridColumns)
    val currentOnGridColumnsChange by rememberUpdatedState(onGridColumnsChange)
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var searchFocusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val searchIsActive by rememberUpdatedState(isActive)
    var isSearchVisible by rememberSaveable { mutableStateOf(searchQuery.isNotBlank()) }
    val isRefreshing = remember { mutableStateOf(false) }

    BackHandler(enabled = isActive && isSearchVisible) {
        searchFocusJob?.cancel()
        searchFocusManager.clearFocus()
        keyboardController?.hide()
        onSearchQueryChange("")
        isSearchVisible = false
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank() && !isSearchVisible) {
            isSearchVisible = true
        }
    }

    LaunchedEffect(revealMediaId, sections, gridColumns) {
        val mediaId = revealMediaId ?: return@LaunchedEffect
        val targetIndex = galleryPhotoListIndex(
            mediaItems = filteredMediaItems,
            mediaId = mediaId,
            columns = gridColumns,
            groupByDate = sortMode.groupsByDate
        ) ?: return@LaunchedEffect
        listState.prepareViewerReturn(targetIndex, revealOffsetPx, gridBottomInsetPx.toInt())
    }

    fun rootPoint(localPoint: Offset): Offset = Offset(
        rootBounds.value.left + localPoint.x,
        rootBounds.value.top + localPoint.y
    )

    fun hitMedia(localPoint: Offset): MediaItem? {
        val point = rootPoint(localPoint)
        return filteredMediaItems.firstOrNull { mediaItem -> tileBounds[mediaItem.id]?.contains(point) == true }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                rootBounds.value = it.boundsInWindow()
                onGridViewportChanged(gridReturnViewport(rootBounds.value, gridTopInsetPx, gridBottomInsetPx))
            }
            .dragSelectWithAutoScroll(isSelectionMode, mediaItems,
                selected = { latestSelectedMediaIds }, hit = ::hitMedia, toggle = onMediaSelectionToggle,
                scroll = { listState.scrollBy(it) }, invalidateBounds = { tileBounds.clear() })
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var cumulativeZoom = 1f
                    var pinching = false
                    try {
                        var gestureActive = true
                        while (gestureActive) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                pinching = true
                                val zoomChange = event.calculateZoom()
                                cumulativeZoom *= zoomChange
                                val targetScale = (1f + (cumulativeZoom - 1f) * 0.12f)
                                    .coerceIn(0.95f, 1.05f)
                                coroutineScope.launch { pinchScaleAnim.snapTo(targetScale) }
                                if (cumulativeZoom >= 1.09f) {
                                    val cols = currentGridColumns
                                    if (cols > 1) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnGridColumnsChange(cols - 1)
                                        cumulativeZoom = 1f
                                        coroutineScope.launch { pinchScaleAnim.snapTo(1f) }
                                    }
                                } else if (cumulativeZoom <= 0.91f) {
                                    val cols = currentGridColumns
                                    if (cols < 6) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnGridColumnsChange(cols + 1)
                                        cumulativeZoom = 1f
                                        coroutineScope.launch { pinchScaleAnim.snapTo(1f) }
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                            gestureActive = event.changes.any { it.pressed }
                        }
                    } finally {
                        if (pinching) coroutineScope.launch {
                            pinchScaleAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = MotionSpecs.AppleSpringPinch
                            )
                        }
                    }
                }
            }
    ) {
        com.example.nativegallery.ui.components.GalleryRefreshBox(
            style = refreshStyle,
            onRefresh = {
                refreshAction?.invoke() ?: run { onRefresh(); true }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val scale = pinchScaleAnim.value
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = if (listState.firstVisibleItemIndex == 0) {
                            TransformOrigin(0.5f, 0f)
                        } else {
                            TransformOrigin(0.5f, 0.5f)
                        }
                    },
                state = listState,
                contentPadding = PaddingValues(
                    start = 0.dp,
                    top = 0.dp,
                    end = 0.dp,
                    bottom = contentPadding.calculateBottomPadding() + if (isSelectionMode) 132.dp else 34.dp
                )
            ) {
                item(key = "pictures-header", contentType = "pictures-header") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val scale = pinchScaleAnim.value
                                if (scale != 1f && scale > 0f) {
                                    val inv = 1f / scale
                                    scaleX = inv
                                    scaleY = inv
                                    transformOrigin = TransformOrigin(0.5f, 0f)
                                }
                            }
                    ) {
                        PicturesHeader(
                            mediaAccessNotice = mediaAccessNotice,
                            collapseProgress = headerCollapse,
                            searchQuery = searchQuery,
                            onSearchQueryChange = onSearchQueryChange,
                            selectedCount = 0,
                            totalVisibleCount = filteredMediaItems.size,
                            allPhotosCount = remember(mediaItems) { mediaItems.count { !it.isVideo } },
                            allVideosCount = remember(mediaItems) { mediaItems.count { it.isVideo } },
                            selectedFilter = selectedFilter,
                            onFilterSelected = { selectedFilter = it },
                            onSelectAllVisible = {
                                if (onSelectItems != null) {
                                    onSelectItems(filteredMediaItems)
                                } else {
                                    onSelectAllVisible()
                                }
                            },
                            onRefresh = onRefresh,
                            onOpenSettings = onOpenSettings,
                            sortMode = sortMode,
                            onSortModeChange = { next ->
                                if (next != sortMode) {
                                    listState.requestScrollToItem(0)
                                    sortMode = next
                                }
                            },
                            searchFocusRequester = searchFocusRequester,
                            isSearchVisible = isSearchVisible,
                            onSearchClick = {
                                isSearchVisible = true
                                searchFocusJob?.cancel()
                                searchFocusJob = coroutineScope.launch {
                                    listState.animateScrollToItem(0)
                                    repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                                    if (isSearchVisible && searchIsActive) {
                                        searchFocusRequester.requestFocus()
                                        keyboardController?.show()
                                    }
                                }
                            },
                            onCloseSearch = {
                                searchFocusJob?.cancel()
                                searchFocusManager.clearFocus()
                                keyboardController?.hide()
                                onSearchQueryChange("")
                                isSearchVisible = false
                            }
                        )
                    }
                }

            if (showLoading) {
                loadingPhotoSections(columns = gridColumns)
            } else if (filteredMediaItems.isEmpty()) {
                item(key = "photos-empty", contentType = "photos-empty") {
                    if (searchLoading) Text("Searching saved results…", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else PhotoEmptyState(hasSearchQuery = searchQuery.isNotBlank(), filter = selectedFilter)
                }
            } else {
                sections.forEach { section ->
                    photoSection(
                        title = section.key,
                        mediaItems = section.value,
                        columns = gridColumns,
                        selectedMediaIds = selectedMediaIds,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        sharedBoundsTransform = sharedBoundsTransform,
                        trackTileBounds = trackTileBounds,
                        deferThumbnailLoads = deferThumbnailLoads,
                        activeSharedElementKey = activeSharedElementKey,
                        onMediaBoundsChanged = recordBounds,
                        onMediaLongClick = longClickTile,
                        onMediaSelectionToggle = toggleTile,
                        onMediaClick = openTile
                    )
                }
            }
        }
        }

        if (!showLoading && !isSelectionMode) {
            GalleryFastScroller(
                listState = listState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .zIndex(2f)
            )
        }

        AnimatedVisibility(
            visible = isSelectionMode,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(4f),
            enter = SelectionTopBarSpringEnter,
            exit = SelectionTopBarSpringExit
        ) {
            MediaSelectionTopBar(
                selectedCount = selectedMediaIds.size,
                canSelectAll = selectedMediaIds.size < filteredMediaItems.size,
                onClear = onSelectionClear,
                onSelectAll = {
                    if (onSelectItems != null) {
                        onSelectItems(filteredMediaItems)
                    } else {
                        onSelectAllVisible()
                    }
                },
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp, end = 12.dp)
            )
        }

        SelectionBottomActionBar(
            visible = isSelectionMode,
            selectedCount = selectedMediaIds.size,
            onShare = onShareSelected,
            onHide = onHideSelected,
            onMove = onMoveSelected,
            onDelete = onDeleteSelected,
            onCompare = onCompareSelected,
            onCollage = onCollageSelected,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(3f)
        )
    }
}
@Composable
private fun PicturesHeader(
    mediaAccessNotice: (@Composable () -> Unit)?,
    collapseProgress: State<Float>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedCount: Int,
    totalVisibleCount: Int,
    allPhotosCount: Int,
    allVideosCount: Int,
    selectedFilter: PhotoGridFilter,
    onFilterSelected: (PhotoGridFilter) -> Unit,
    onSelectAllVisible: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    sortMode: AlbumDetailSortMode,
    onSortModeChange: (AlbumDetailSortMode) -> Unit,
    searchFocusRequester: FocusRequester? = null,
    isSearchVisible: Boolean = false,
    onSearchClick: () -> Unit = {},
    onCloseSearch: () -> Unit = {}
) {
    val density = LocalDensity.current
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    var showSort by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, top = galleryHeaderTop() + 36.dp, end = 20.dp),
        horizontalAlignment = Alignment.Start
    ) {
        if (selectedCount > 0) {
            Spacer(Modifier.height(28.dp))
        } else {
            val mediaSummary = remember(allPhotosCount, allVideosCount) {
                val numberFormat = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
                val photoPart = "${numberFormat.format(allPhotosCount)} ${if (allPhotosCount == 1) "Photo" else "Photos"}"
                val videoPart = "${numberFormat.format(allVideosCount)} ${if (allVideosCount == 1) "Video" else "Videos"}"
                if (allPhotosCount > 0 && allVideosCount > 0) {
                    "$photoPart • $videoPart"
                } else if (allPhotosCount > 0) {
                    photoPart
                } else if (allVideosCount > 0) {
                    videoPart
                } else "0 Photos"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Photos",
                        modifier = Modifier.graphicsLayer {
                            val progress = collapseProgress.value.coerceIn(0f, 1f)
                            val easedProgress = GalleryMotion.easeOutCubic(progress)
                            alpha = interpolate(1f, 0.76f, easedProgress)
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            scaleX = interpolate(1f, 0.58f, easedProgress)
                            scaleY = interpolate(1f, 0.58f, easedProgress)
                            translationY = -6f * easedProgress
                            cameraDistance = 16f * density.density
                        },
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 40.sp,
                            lineHeight = 46.sp,
                            letterSpacing = (-1).sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (mediaSummary.isNotBlank()) {
                        Text(
                            text = mediaSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .graphicsLayer {
                                    val progress = collapseProgress.value.coerceIn(0f, 1f)
                                    alpha = interpolate(1f, 0f, (progress * 2.5f).coerceIn(0f, 1f))
                                    translationY = -4f * progress
                                },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    modifier = Modifier.graphicsLayer {
                        val progress = collapseProgress.value.coerceIn(0f, 1f)
                        alpha = interpolate(1f, 0.9f, progress)
                        translationY = -8f * progress
                    },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchAction(
                        onClick = {
                            if (isSearchVisible) {
                                onCloseSearch()
                            } else {
                                onSearchClick()
                            }
                        }
                    )
                    Box {
                        PremiumOverflowButton(
                            expanded = menuExpanded,
                            contentDescription = "Photo options",
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            buttonSize = 48.dp,
                            onClick = { menuExpanded = true }
                        )
                        PremiumDropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            PremiumDropdownMenuItem(
                                text = { Text("Sort: ${sortMode.label}") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, null) },
                                onClick = { menuExpanded = false; showSort = true }
                            )
                            PremiumDropdownMenuItem(
                                text = { Text("Refresh") },
                                leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onRefresh()
                                }
                            )
                            PremiumDropdownMenuItem(
                                text = { Text("Select all") },
                                leadingIcon = { Icon(Icons.Filled.SelectAll, contentDescription = null) },
                                enabled = totalVisibleCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onSelectAllVisible()
                                }
                            )
                            PremiumDropdownDivider()
                            PremiumDropdownMenuItem(
                                text = { Text("Settings") },
                                leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenSettings()
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            PhotoFilterBar(
                selectedFilter = selectedFilter,
                onFilterSelected = onFilterSelected
            )
            AnimatedVisibility(
                visible = isSearchVisible,
                enter = expandVertically(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
                    expandFrom = Alignment.Top
                ) + fadeIn(spring(dampingRatio = 0.85f, stiffness = 400f)),
                exit = shrinkVertically(
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 450f),
                    shrinkTowards = Alignment.Top
                ) + fadeOut(tween(140))
            ) {
                Column {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchPill(
                            modifier = Modifier.weight(1f),
                            placeholder = "Search photos and videos",
                            query = searchQuery,
                            onQueryChange = onSearchQueryChange,
                            focusRequester = searchFocusRequester
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            modifier = Modifier
                                .size(46.dp)
                                .solarTactile(scaleDown = 0.88f, onClick = onCloseSearch),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close search",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    Text("Includes scanned text, named people and places", Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (mediaAccessNotice != null) {
            Spacer(Modifier.height(18.dp))
            mediaAccessNotice()
        }
        Spacer(Modifier.height(24.dp))
    }
    if (showSort) MediaSortSheet(sortMode, onSortModeChange, onDismiss = { showSort = false })
}

@Composable
internal fun PhotoFilterBar(
    selectedFilter: PhotoGridFilter,
    onFilterSelected: (PhotoGridFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Keep every label and touch target usable on narrow screens and at larger text sizes.
        val filtersPerRow = if (maxWidth / fontScale < 320.dp) 2 else 4
        val cellWidth = (maxWidth - 8.dp - 4.dp * (filtersPerRow - 1)) / filtersPerRow
        val rowHeight = maxOf(48.dp, (24f + 20f * fontScale).dp)
        val selectedIndex = PhotoGridFilter.entries.indexOf(selectedFilter)
        val indicatorX = animateDpAsState((cellWidth + 4.dp) * (selectedIndex % filtersPerRow),
            spring(dampingRatio = 0.94f, stiffness = 380f), label = "photo filter x")
        val indicatorY = animateDpAsState((rowHeight + 4.dp) * (selectedIndex / filtersPerRow),
            spring(dampingRatio = 0.94f, stiffness = 380f), label = "photo filter y")
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
            Box(Modifier.padding(4.dp)) {
                Box(Modifier.offset { IntOffset(indicatorX.value.roundToPx(), indicatorY.value.roundToPx()) }
                    .width(cellWidth).height(rowHeight)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                    .testTag("photo-filter-indicator"))
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PhotoGridFilter.entries.chunked(filtersPerRow).forEach { filters ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        filters.forEach { filterOption ->
                            val isSelected = selectedFilter == filterOption
                            val labelColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                tween(180), label = "photo filter label")
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(rowHeight)
                                    .solarTactile(scaleDown = 0.94f) { onFilterSelected(filterOption) }
                                    .semantics {
                                        role = Role.Tab
                                        selected = isSelected
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = filterOption.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        maxLines = 1,
                                        color = labelColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SearchAction(
    onClick: () -> Unit = {}
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .solarTactile(scaleDown = 0.90f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = "Search",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun SelectionBottomActionBar(
    visible: Boolean,
    selectedCount: Int,
    onShare: () -> Unit,
    onHide: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onCompare: (() -> Unit)? = null,
    onCollage: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = SelectionBarSpringEnter,
        exit = SelectionBarSpringExit
    ) {
        MediaSelectionActionBar(
            onShare = onShare,
            onLock = onHide,
            onMove = onMove,
            onDelete = onDelete,
            selectedCount = selectedCount,
            onCompare = onCompare,
            onCollage = onCollage,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 2.dp)
        )
    }
}

@Composable
private fun PhotoEmptyState(
    hasSearchQuery: Boolean,
    filter: PhotoGridFilter = PhotoGridFilter.All
) {
    val message = when {
        hasSearchQuery -> "No matching photos or videos."
        filter == PhotoGridFilter.Photos -> "No photos yet."
        filter == PhotoGridFilter.Videos -> "No videos yet."
        filter == PhotoGridFilter.Favorites -> "No favorite photos or videos yet."
        else -> "No photos yet."
    }
    Text(
        text = message,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 22.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun LazyListScope.photoSection(
    title: String,
    mediaItems: List<MediaItem>,
    columns: Int,
    selectedMediaIds: Set<String>,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedBoundsTransform: BoundsTransform? = null,
    trackTileBounds: Boolean,
    deferThumbnailLoads: State<Boolean>,
    activeSharedElementKey: Any? = null,
    onMediaBoundsChanged: (MediaItem, Rect) -> Unit,
    onMediaLongClick: (MediaItem) -> Unit,
    onMediaSelectionToggle: (MediaItem) -> Unit,
    onMediaClick: (MediaItem, Rect, String, String) -> Unit
) {
    if (mediaItems.isEmpty()) {
        return
    }

    item(key = "section-$title", contentType = "photo-section-title") {
        Box(
            modifier = Modifier.animateItem(
                fadeInSpec = null,
                fadeOutSpec = null,
                placementSpec = androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 350f)
            )
        ) {
            Text(
                text = title,
                modifier = Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        Spacer(Modifier.height(8.dp))
    }
    val rowCount = (mediaItems.size + columns - 1) / columns
    items(
        count = rowCount,
        key = { rowIndex -> "photo-row-$title-$rowIndex" },
        contentType = { "photo-grid-row" }
    ) { rowIndex ->
        val startIndex = rowIndex * columns
        val rowItems = remember(mediaItems, startIndex, columns) {
            mediaItems.subList(startIndex, minOf(startIndex + columns, mediaItems.size))
        }
        Box(
            modifier = Modifier.animateItem(
                fadeInSpec = null,
                fadeOutSpec = null,
                placementSpec = androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 350f)
            )
        ) {
            PhotoGridRow(
                mediaItems = rowItems,
                columns = columns,
                spacing = 1.dp,
                selectedMediaIds = selectedMediaIds,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                sharedBoundsTransform = sharedBoundsTransform,
                activeSharedElementKey = activeSharedElementKey,
                onMediaBoundsChanged = onMediaBoundsChanged,
                onMediaLongClick = onMediaLongClick,
                trackTileBounds = trackTileBounds,
                deferThumbnailLoads = deferThumbnailLoads,
                onMediaSelectionToggle = onMediaSelectionToggle,
                onMediaClick = onMediaClick
            )
        }
        Spacer(Modifier.height(1.dp))
    }
    item(key = "section-end-$title", contentType = "photo-section-end") {
        Spacer(Modifier.height(30.dp))
    }
}

private fun LazyListScope.loadingPhotoSections(columns: Int) {
    repeat(4) { sectionIndex ->
        item(key = "loading-section-$sectionIndex", contentType = "loading-section-title") {
            SkeletonBlock(
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .fillMaxWidth(0.28f)
                    .height(18.dp),
                cornerRadius = 9.dp
            )
            Spacer(Modifier.height(10.dp))
        }
        items(
            items = List(if (sectionIndex == 0) 3 else 2) { it },
            key = { rowIndex -> "loading-row-$sectionIndex-$rowIndex" },
            contentType = { "loading-photo-row" }
        ) {
            PhotoSkeletonRow(columns = columns, spacing = 1.dp)
            Spacer(Modifier.height(1.dp))
        }
        item(key = "loading-section-end-$sectionIndex", contentType = "loading-section-end") {
            Spacer(Modifier.height(30.dp))
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PhotoGridRow(
    mediaItems: List<MediaItem>,
    columns: Int,
    spacing: androidx.compose.ui.unit.Dp,
    selectedMediaIds: Set<String>,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedBoundsTransform: BoundsTransform? = null,
    activeSharedElementKey: Any? = null,
    trackTileBounds: Boolean,
    deferThumbnailLoads: State<Boolean>,
    onMediaBoundsChanged: (MediaItem, Rect) -> Unit,
    onMediaLongClick: (MediaItem) -> Unit,
    onMediaSelectionToggle: (MediaItem) -> Unit,
    onMediaClick: (MediaItem, Rect, String, String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        mediaItems.forEach { mediaItem ->
            val sharedElementPrefix = "photos"
            val sharedElementKey = "$sharedElementPrefix-media-${mediaItem.id}"
            val selectionMode = selectedMediaIds.isNotEmpty()
            MediaThumbnail(
                mediaItem = mediaItem,
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f),
                cornerRadius = 0.dp,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                sharedElementKey = sharedElementKey,
                sharedBoundsTransform = sharedBoundsTransform,
                isSharedElementSourceHidden = activeSharedElementKey == sharedElementKey,
                selected = selectedMediaIds.contains(mediaItem.id),
                deferUncachedLoad = deferThumbnailLoads,
                onBoundsChanged = if (trackTileBounds || activeSharedElementKey == sharedElementKey) {
                    { bounds -> onMediaBoundsChanged(mediaItem, bounds) }
                } else {
                    null
                },
                onLongClick = { onMediaLongClick(mediaItem) },
                onClickWithBounds = { bounds ->
                    onMediaBoundsChanged(mediaItem, bounds)
                    if (selectionMode) {
                        onMediaSelectionToggle(mediaItem)
                    } else {
                        onMediaClick(mediaItem, bounds, sharedElementKey, sharedElementPrefix)
                    }
                }
            )
        }
        repeat(columns - mediaItems.size) {
            Spacer(Modifier.weight(1f).aspectRatio(1f))
        }
    }
}

@Composable
private fun PhotoSkeletonRow(
    columns: Int,
    spacing: androidx.compose.ui.unit.Dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        repeat(columns) {
            SkeletonBlock(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f),
                cornerRadius = 0.dp
            )
        }
    }
}

internal fun shouldTrackPhotoTileBounds(selectionMode: Boolean, revealInProgress: Boolean): Boolean {
    return selectionMode || revealInProgress
}


private fun interpolate(start: Float, end: Float, fraction: Float): Float {
    val boundedFraction = fraction.coerceIn(0f, 1f)
    return start + (end - start) * boundedFraction
}
