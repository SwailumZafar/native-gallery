@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.nativegallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import com.example.nativegallery.data.ViewerTransitionStyle
import com.example.nativegallery.ui.components.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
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
import androidx.compose.ui.draw.clipToBounds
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

@Composable
internal fun ReviewChoices(
    state: PhotoReviewState,
    available: Map<String, MediaItem>,
    viewerStyle: ViewerTransitionStyle,
    videoOptions: ReviewVideoOptions,
    onBack: () -> Unit,
    onOpenTrash: () -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    active: Boolean,
    trashInFlight: Boolean = false,
    receipt: String? = null
) {
    val (kept, marked) = remember(state.choices, available) {
        val (yes, no) = state.choices.partition { it.keep }
        yes.mapNotNull { available[it.id] } to no.mapNotNull { available[it.id] }
    }
    var showKept by rememberSaveable { mutableStateOf(marked.isEmpty() && kept.isNotEmpty()) }
    var previewId by rememberSaveable { mutableStateOf<String?>(null) }
    val items = if (showKept) kept else marked
    var heroReady by remember { mutableStateOf(false) }
    val preview = previewId
    val keptScroll = rememberLazyGridState()
    val markedScroll = rememberLazyGridState()
    var mode by rememberSaveable { mutableStateOf(AlbumDetailGridMode.Spacious) }
    val tileBounds = remember { mutableMapOf<String, Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)
        .onGloballyPositioned { origin = it.boundsInWindow().topLeft }) {
        Column(Modifier.fillMaxSize().then(if (preview != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            GalleryScreenHeader("Review choices", onBack,
                subtitle = if (state.choices.isEmpty()) "No items to review" else "Tap to preview or reassign",
                trailingContent = {
                    ChoiceLayoutMenu(mode) { mode = it }
                    IconButton(onOpenTrash) { Icon(Icons.Default.DeleteOutline, "Open Recently deleted") }
                })
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)
                .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)) {
                val slot = maxWidth / 2
                val offset by animateDpAsState(if (showKept) 0.dp else slot,
                    spring(.86f, 480f), label = "review tab")
                Box(Modifier.offset { IntOffset(offset.roundToPx(), 0) }.width(slot).height(46.dp)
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
                        Text(if (keep) "No kept items" else "Nothing marked for trash",
                            style = MaterialTheme.typography.titleMedium)
                    }
                } else BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                    val scroll = if (keep) keptScroll else markedScroll
                    val spacing = if (mode.columns <= 2) 10.dp else 4.dp
                    val radius = if (mode.columns <= 2) 16.dp else 8.dp
                    val ratio = if (mode.columns <= 2) .84f else 1f
                    val width = (maxWidth - spacing * (mode.columns - 1)) / mode.columns
                    val animatedWidth by animateDpAsState(width, spring(.86f, 420f), label = "choice width")
                    val animatedHeight by animateDpAsState(width / ratio, spring(.86f, 420f), label = "choice height")
                    // One grid owns each thumbnail during the reflow. Placement and size
                    // follow the same spring, with no second set of image requests.
                    LazyVerticalGrid(GridCells.Fixed(mode.columns), Modifier.fillMaxSize().testTag("choices-grid"),
                        state = scroll, verticalArrangement = Arrangement.spacedBy(spacing),
                        horizontalArrangement = Arrangement.spacedBy(spacing), contentPadding = PaddingValues(bottom = 12.dp)) {
                        items(group, key = { it.id }) { item ->
                            MediaThumbnail(item, Modifier.animateItem(placementSpec = spring(.86f, 420f))
                                .aspectRatio(ratio).graphicsLayer {
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                                    scaleX = animatedWidth / width
                                    scaleY = animatedHeight / (width / ratio)
                                }.testTag("choice-${item.id}"), cornerRadius = radius,
                                isSharedElementSourceHidden = heroReady && preview == item.id,
                                onBoundsChanged = { if (keep == showKept) tileBounds[item.id] = it },
                                onClick = { if (active && showKept == keep) previewId = item.id })
                        }
                    }
                }
            }
            if (receipt != null) {
                TextButton(onOpenTrash, Modifier.fillMaxWidth()) {
                    Text(receipt)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.ChevronRight, null)
                }
            }
            AnimatedVisibility(!showKept && marked.isNotEmpty()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val details = remember(marked, context) {
                        val clips = marked.filter { it.isVideo }
                        val durations = clips.mapNotNull { com.example.nativegallery.ui.components.knownVideoDurationMillis(it) }
                        listOfNotNull(
                            if (marked.isNotEmpty() && marked.all { (it.fileSizeBytes ?: 0) > 0 })
                                android.text.format.Formatter.formatShortFileSize(context, marked.sumOf { it.fileSizeBytes ?: 0L })
                            else null,
                            if (clips.isNotEmpty() && clips.size == durations.size && durations.all { it > 0 })
                                android.text.format.DateUtils.formatElapsedTime(durations.sum() / 1000) + " of video"
                            else null
                        ).joinToString(" · ")
                    }
                    if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.labelMedium)
                    Text("Marked items stay in your library until you confirm.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Button({ onTrash(marked) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        enabled = !trashInFlight && active && marked.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError)) {
                        Icon(Icons.Default.DeleteOutline, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Move ${marked.size} to trash")
                    }
                }
            }
            TextButton(onBack, Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Text(if (!state.reviewing || state.current == null) "Back to selection" else "Continue reviewing")
            }
        }
        if (preview != null && items.isNotEmpty()) {
            val grid = if (showKept) keptScroll else markedScroll
            ChoiceViewer(items, preview, showKept, active, viewerStyle, videoOptions, mode.columns, grid,
                tile = { id -> tileBounds[id]?.translate(-origin) },
                onReady = { heroReady = true },
                onPage = { previewId = it },
                onClosed = { revision ->
                    heroReady = false
                    previewId = null
                    if (revision != null) state.revise(revision, keep = !showKept)
                })
        } else if (preview != null) LaunchedEffect(Unit) { previewId = null }
    }
}

@Composable
private fun ChoiceLayoutMenu(mode: AlbumDetailGridMode, select: (AlbumDetailGridMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton({ expanded = true }) { Icon(Icons.Default.GridView, "Review layout") }
        PremiumDropdownMenu(expanded, { expanded = false }) {
            AlbumDetailGridMode.entries.forEach { option ->
                PremiumDropdownMenuItem(
                    text = { Text("${option.label()} · ${option.columns} ${if (option.columns == 1) "column" else "columns"}") },
                    leadingIcon = { Icon(if (option == mode) Icons.Default.Check else Icons.Default.GridView, null) },
                    onClick = { expanded = false; select(option) })
            }
        }
    }
}

@Composable
private fun ChoiceViewer(
    group: List<MediaItem>, selected: String, kept: Boolean, active: Boolean,
    style: ViewerTransitionStyle, videoOptions: ReviewVideoOptions, columns: Int, grid: LazyGridState,
    tile: (String) -> Rect?, onReady: () -> Unit, onPage: (String) -> Unit, onClosed: (String?) -> Unit
) {
    val pager = rememberPagerState(initialPage = group.indexOfFirst { it.id == selected }.coerceAtLeast(0)) { group.size }
    val current = group[pager.currentPage.coerceIn(group.indices)]
    val progress = remember { Animatable(0f) }
    val fast = style == ViewerTransitionStyle.Fast
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var root by remember { mutableStateOf(Offset.Zero) }
    var closing by remember { mutableStateOf(false) }
    var revise by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val springBack = remember { Animatable(0f) }
    var returning by remember { mutableStateOf(false) }
    val dy = { if (returning) springBack.value else drag }
    val pull = { (dy() / viewport.height.coerceAtLeast(1f)).coerceIn(0f, .5f) }
    val full = fittedMediaRect(viewport.width, viewport.height, current).translate(viewport.topLeft)
    val target = tile(current.id)?.takeIf { it.width > 0 && it.height > 0 } ?: full
    fun close(change: Boolean = false) {
        if (!closing) { revise = change; closing = true }
    }
    BackHandler(active) { close() }
    LaunchedEffect(current.id) {
        onPage(current.id)
        zoomed = false
        val index = pager.currentPage
        val info = grid.layoutInfo
        val cell = info.visibleItemsInfo.firstOrNull { it.key == current.id }
        if (cell == null || cell.offset.y < 0 || cell.offset.y + cell.size.height > info.viewportEndOffset) {
            grid.scrollToItem(index.coerceIn(group.indices))
        }
    }
    LaunchedEffect(closing, viewport != Rect.Zero) {
        if (viewport == Rect.Zero) return@LaunchedEffect
        onReady()
        if (closing) {
            progress.animateTo(0f, if (fast) GalleryMotion.ViewerHeroCloseSpringFast else GalleryMotion.ViewerHeroCloseSpring)
            onClosed(if (revise) current.id else null)
        } else progress.animateTo(1f, spring(
            dampingRatio = if (fast) GalleryMotion.MediaOpenDampingFast else GalleryMotion.MediaOpenDamping,
            stiffness = if (fast) GalleryMotion.MediaOpenStiffnessFast else GalleryMotion.MediaOpenStiffness))
    }
    val animating by remember { derivedStateOf { progress.isRunning || progress.value < 1f } }
    val moving = closing || animating
    val video = rememberReviewVideo(current, videoOptions, active && !moving && !pager.isScrollInProgress)
    val backdrop = { GalleryMotion.smoothstep(.05f, .72f, progress.value) * (1f - pull() * 1.8f) }
    val chromeAlpha = { GalleryMotion.smoothstep(.65f, 1f, progress.value) * (1f - pull() * 2f) }
    Box(Modifier.fillMaxSize().testTag("choice-preview")
        .onGloballyPositioned { root = it.boundsInWindow().topLeft }
        .draggable(rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) },
            Orientation.Vertical, enabled = !current.isVideo && !zoomed && !moving && !returning,
            onDragStopped = { velocity ->
                if (pull() > .15f || (velocity > 1200f && pull() > .025f)) close()
                else scope.launch {
                    springBack.snapTo(drag)
                    returning = true
                    springBack.animateTo(0f, spring(.82f, 460f))
                    drag = 0f
                    returning = false
                }
            })) {
        Surface(Modifier.fillMaxSize().graphicsLayer { this.alpha = backdrop() }, color = MaterialTheme.colorScheme.background) {}
        Column(Modifier.fillMaxSize()) {
            GalleryScreenHeader(if (kept) "Kept" else "Marked for trash", { close() },
                modifier = Modifier.graphicsLayer { this.alpha = chromeAlpha() },
                subtitle = "${pager.currentPage + 1} of ${group.size}")
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()
                .onGloballyPositioned { viewport = it.boundsInWindow().translate(-root) }
                .graphicsLayer {
                    this.alpha = GalleryMotion.smoothstep(.88f, 1f, progress.value)
                    translationY = dy()
                    scaleX = 1f - pull() * .5f
                    scaleY = scaleX
                },
                pageSpacing = 12.dp, userScrollEnabled = !moving && !zoomed,
                key = { group[it].id }) { index ->
                when {
                    video != null && group[index].id == video.item.id -> ReviewVideoSurface(video)
                    group[index].isVideo -> ReviewImage(group[index], Modifier.fillMaxSize())
                    else -> ChoicePhoto(group[index]) { if (pager.currentPage == index) zoomed = it }
                }
            }
            if (video != null) Box(Modifier.graphicsLayer { alpha = chromeAlpha() }) {
                ReviewVideoControls(video)
            }
            FilledTonalButton({ close(true) },
                Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp)
                    .graphicsLayer { this.alpha = chromeAlpha() },
                enabled = active && !closing && !pager.isScrollInProgress) {
                Icon(if (kept) Icons.Default.DeleteOutline else Icons.Default.Check, null)
                Spacer(Modifier.width(8.dp))
                Text(if (kept) "Mark for trash" else if (current.isVideo) "Keep video" else "Keep photo")
            }
        }
        if (moving && viewport != Rect.Zero) {
            val scale = 1f - pull() * .5f
            val end = Rect(full.center + Offset(0f, dy()) - Offset(full.width, full.height) * (scale / 2f), full.size * scale)
            val bitmap = remember(current.id, closing) { DisplayedBitmapCache.get(current.contentUri) ?: DisplayedBitmapCache.get(current.previewUri) }
            ReferenceMediaHeroFrame(current, target, end, progress = { progress.value }, backdropAlpha = { 0f },
                cornerRadius = { ((if (columns <= 2) 16f else 8f) * (1f - progress.value)).dp },
                initialBitmap = bitmap, thumbnailSize = if (current.isVideo) 384 else 1600,
                loadQuality = if (current.isVideo) ImageLoadQuality.Thumbnail else ImageLoadQuality.HighQuality,
                cachedOnly = false, modifier = Modifier.testTag("choice-transition").graphicsLayer {
                    alpha = 1f - GalleryMotion.smoothstep(.96f, 1f, progress.value)
                })
        }
    }
}

@Composable
private fun ChoicePhoto(item: MediaItem, onZoom: (Boolean) -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun transform(scale: Float, offset: Offset) {
        zoom = scale.coerceIn(1f, 5f)
        onZoom(zoom > 1f)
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
