@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui.components

import com.example.nativegallery.ui.animateMediaRefreshPlacement

import android.content.Context
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import android.util.Size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nativegallery.data.VideoFrameDecoder
import com.example.nativegallery.data.VideoDurationCache
import com.example.nativegallery.data.VideoDurationResolver
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.util.GalleryPerformanceMonitor
import kotlinx.coroutines.flow.collectLatest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt


enum class ImageLoadQuality {
    Thumbnail,
    HighQuality
}

private class LayoutCoordinatesRef(var value: LayoutCoordinates? = null)

internal object ThumbnailLoadCoordinator {
    // A grid must not start sixteen simultaneous bitmap decodes beside an animation.
    private val loadSemaphore = Semaphore(permits = 4)
    val videoDecodeSemaphore = Semaphore(permits = 2)
    private val keyLocks = ConcurrentHashMap<String, KeyLock>()
    private val decodeDispatcher = Executors.newFixedThreadPool(3) { task ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "GalleryThumbnailDecode")
    }.asCoroutineDispatcher()

    private class KeyLock {
        val mutex = Mutex()
        val users = AtomicInteger(0)
    }

    suspend fun load(
        cacheKey: String,
        validator: (Bitmap) -> Boolean = { true },
        loader: suspend () -> Bitmap?
    ): Bitmap? {
        validatedCachedBitmap(cacheKey, validator)?.let { return it }
        return withKeyLock(cacheKey) {
                validatedCachedBitmap(cacheKey, validator) ?: loadSemaphore.withPermit {
                    withContext(decodeDispatcher) {
                        currentCoroutineContext().ensureActive()
                        val decoded = try { loader() }
                        catch (_: java.io.IOException) { null }
                        catch (_: SecurityException) { null }
                        // A vault session or tile can disappear while a blocking decode runs.
                        currentCoroutineContext().ensureActive()
                        decoded?.takeIf(validator)?.also { bitmap ->
                            bitmap.prepareToDraw()
                            ThumbnailMemoryCache.put(cacheKey, bitmap)
                        }
                    }
                }
        }
    }

    // Cache-only work must never queue behind a native video decoder. Its own key
    // lets the opening canvas, viewport prefetch and interactive tile share a read.
    suspend fun readDisk(cacheKey: String, read: suspend () -> Bitmap?): Bitmap? =
        withKeyLock("disk:$cacheKey") {
            ThumbnailMemoryCache.get(cacheKey)?.takeUnless { it.isRecycled } ?: read()
        }

    private suspend fun withKeyLock(cacheKey: String, block: suspend () -> Bitmap?): Bitmap? {
        val keyLock = keyLocks.compute(cacheKey) { _, existing ->
            (existing ?: KeyLock()).also { it.users.incrementAndGet() }
        } ?: return null
        return try {
            keyLock.mutex.withLock { block() }
        } finally {
            keyLocks.computeIfPresent(cacheKey) { _, current ->
                if (current !== keyLock) {
                    current
                } else if (current.users.decrementAndGet() == 0) {
                    null
                } else {
                    current
                }
            }
        }
    }

    private fun validatedCachedBitmap(
        cacheKey: String,
        validator: (Bitmap) -> Boolean
    ): Bitmap? {
        val cached = ThumbnailMemoryCache.get(cacheKey) ?: return null
        if (validator(cached)) return cached
        ThumbnailMemoryCache.remove(cacheKey)
        return null
    }
}

private val thumbnailPrefetchSemaphore = Semaphore(permits = 2)
private val videoPrefetchSemaphore = Semaphore(permits = 1)
private val recoveryPrefetchSemaphore = Semaphore(permits = 1)
private val videoCachePrefetchSemaphore = Semaphore(permits = 3)
private val videoMetadataSemaphore = Semaphore(permits = 2)
private const val VideoPosterCacheVersion = "native-gallery-video-poster-v2"

private data class ThumbnailPrefetchRequest(
    val uri: Uri,
    val size: Int,
    val isVideo: Boolean,
    val cacheRevision: String,
    val preferMedia3: Boolean
) {
    val quality = if (size >= 1024 && !isVideo) ImageLoadQuality.HighQuality else ImageLoadQuality.Thumbnail
    val key = ThumbnailMemoryCache.key(thumbnailCacheIdentityUri(uri, isVideo, cacheRevision), size, quality)
}

internal fun mediaThumbnailCacheRevision(mediaItem: MediaItem): String {
    return "${mediaItem.fileSizeBytes ?: -1L}:${mediaItem.dateModifiedMillis}"
}

internal fun mediaThumbnailIsVideo(mediaItem: MediaItem): Boolean =
    mediaItem.isVideo && (mediaItem.previewUri == null || mediaItem.contentUri != mediaItem.previewUri)

internal fun shouldShowVideoThumbnailFallback(isVideo: Boolean, loadComplete: Boolean, cachedOnly: Boolean): Boolean {
    return isVideo && loadComplete && !cachedOnly
}

/** Safe during album entry. Never open a file or preferences for the moving grid. */
private val openingHeaderPermit = Semaphore(1)

/** Keep native metadata extraction off the animation path. */
internal suspend fun readOpeningVideoDurationMillis(context: Context, item: MediaItem): Long? {
    val uri = item.contentUri ?: return null
    if (!mediaThumbnailIsVideo(item) || uri.authority?.endsWith(".vault") == true) return null
    val key = VideoDurationCache.identity(uri, item.id, item.fileSizeBytes, item.dateModifiedMillis)
    VideoDurationCache.get(context, key).takeIf { it > 0L }?.let { return it }
    if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY || item.fileSizeBytes == 0L) return null
    return openingHeaderPermit.withPermit {
        VideoDurationCache.peek(key).takeIf { it > 0L }
            ?: VideoDurationResolver.readKnownHeader(context, uri, item.title, item.mimeType)
                .takeIf { it > 0L }?.also { VideoDurationCache.put(context, key, it) }
    }
}

internal fun knownVideoDurationMillis(mediaItem: MediaItem): Long? {
    val uri = mediaItem.contentUri ?: return mediaItem.durationMillis
    if (!mediaThumbnailIsVideo(mediaItem)) return mediaItem.durationMillis
    val key = VideoDurationCache.identity(uri, mediaItem.id, mediaItem.fileSizeBytes, mediaItem.dateModifiedMillis)
    return VideoDurationCache.peek(key).takeIf { it > 0L } ?: mediaItem.durationMillis
}

@Composable
internal fun rememberVideoDurationMillis(mediaItem: MediaItem): Long? {
    val known = knownVideoDurationMillis(mediaItem)
    if ((known ?: 0L) > 0L || !mediaThumbnailIsVideo(mediaItem) || mediaItem.contentUri == null) return known
    val context = LocalContext.current.applicationContext
    var duration by remember(mediaItem) { mutableStateOf(known) }
    val scrolling = LocalGridScrolling.current
    LaunchedEffect(mediaItem, scrolling) {
        snapshotFlow { scrolling.value }.collectLatest { moving ->
            if (moving || (duration ?: 0L) > 0L) return@collectLatest
            duration = loadVideoDurationMillis(context, mediaItem)
        }
    }
    return duration
}

internal suspend fun loadVideoDurationMillis(context: Context, mediaItem: MediaItem): Long? {
    val uri = mediaItem.contentUri ?: return mediaItem.durationMillis
    if (!mediaThumbnailIsVideo(mediaItem)) return mediaItem.durationMillis
    val identity = VideoDurationCache.identity(uri, mediaItem.id, mediaItem.fileSizeBytes, mediaItem.dateModifiedMillis)
    VideoDurationCache.peek(identity).takeIf { it > 0L }?.let { return it }
    return withContext(Dispatchers.IO) {
        videoMetadataSemaphore.withPermit {
            VideoDurationCache.get(context, identity).takeIf { it > 0L }
                ?: (mediaItem.durationMillis?.takeIf { it > 0L } ?: run {
                    GalleryImageWorkScheduler.awaitIdle()
                    VideoDurationResolver.resolve(context, uri, mediaItem.title, mediaItem.mimeType).takeIf { it > 0L }
                })?.also { VideoDurationCache.put(context, identity, it) }
        }
    }
}

internal fun videoDurationLabel(mediaItem: MediaItem, durationMillis: Long?): String {
    val duration = durationMillis?.takeIf { it > 0L } ?: return mediaItem.durationLabel.orEmpty()
    val seconds = duration / 1_000L
    return buildString(8) {
        if (seconds >= 3_600L) append(seconds / 3_600L).append(':')
        val minutes = seconds / 60L % 60L
        if (minutes < 10L) append('0')
        append(minutes).append(':')
        if (seconds % 60L < 10L) append('0')
        append(seconds % 60L)
    }
}

internal fun thumbnailCacheIdentityUri(
    uri: Uri,
    isVideo: Boolean,
    cacheRevision: String?
): Uri {
    // Photo providers may hand out cropped/embedded previews. Version the new original-
    // geometry posters too, and never reuse pixels from a pending file's older revision.
    if (!isVideo) return if (cacheRevision == null) uri else
        uri.buildUpon().fragment("photo-preview-v2:$cacheRevision").build()
    return uri.buildUpon()
        .fragment("$VideoPosterCacheVersion:${cacheRevision.orEmpty()}")
        .build()
}

internal fun mediaThumbnailCacheUri(mediaItem: MediaItem): Uri? = mediaItem.contentUri?.let {
    thumbnailCacheIdentityUri(it, mediaThumbnailIsVideo(mediaItem), mediaThumbnailCacheRevision(mediaItem))
}

internal fun gridPreviewSize(item: MediaItem, identity: Uri?): Int =
    if (identity != null && mediaThumbnailIsVideo(item) && !preferMedia3Poster(item))
        ThumbnailMemoryCache.gridPosterSize(identity, 384)
    else 384

@Composable
fun ScreenHeader(
    title: String,
    actions: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}

@Composable
fun HeaderActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier.solarScale(interactionSource, scaleDown = 0.88f)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
fun SearchPill(
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    query: String = "",
    focusRequester: FocusRequester? = null,
    loading: Boolean = false,
    releaseFocusOnDismiss: Boolean = false,
    onQueryChange: ((String) -> Unit)? = null
) {
    val editable = onQueryChange != null
    val searchFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val searchKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
    // In keyboard mode clearFocus can focus the first item in the retained
    // Photos page. The pager then scrolls that page into view.
    fun releaseSearchFocus() {
        if (!releaseFocusOnDismiss || inputMode.inputMode == androidx.compose.ui.input.InputMode.Touch) {
            searchFocus.clearFocus()
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    // Wait for an actual IME session so a hardware keyboard or an opening
    // animation cannot clear the field before the first character arrives.
    if (releaseFocusOnDismiss && isFocused) {
        val ime = WindowInsets.ime
        val density = androidx.compose.ui.platform.LocalDensity.current
        LaunchedEffect(ime, density) {
            snapshotFlow { ime.getBottom(density) }.first { it > 0 }
            snapshotFlow { ime.getBottom(density) }.first { it == 0 }
            releaseSearchFocus()
        }
    }
    val iconScale by animateFloatAsState(if (isFocused) 1.06f else 1f,
        spring(.86f, 360f), label = "search icon focus")
    val clearReveal by animateFloatAsState(if (query.isNotEmpty()) 1f else 0f,
        spring(.82f, 380f), label = "search clear reveal")
    val iconTint by animateColorAsState(
        targetValue = if (isFocused || query.isNotBlank()) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "searchIconTint"
    )
    val borderAlpha by animateFloatAsState(
        targetValue = if (isFocused) 0.38f else 0f,
        animationSpec = spring(.9f, 380f),
        label = "searchBorderAlpha"
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(36.dp),
        shadowElevation = 0.dp,
        // A constant border and clear-button slot keep the glyph/caret viewport fixed.
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = borderAlpha.coerceIn(0f, 1f)))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            var showProgress by remember { mutableStateOf(false) }
            LaunchedEffect(loading) {
                if (loading) kotlinx.coroutines.delay(350)
                showProgress = loading
            }
            if (showProgress && loading) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(28.dp).padding(3.dp).semantics { contentDescription = "Searching albums" },
                    strokeWidth = 2.dp
                )
            } else Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = "Search",
                tint = iconTint,
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
            Spacer(Modifier.width(16.dp))
            if (editable) {
                BasicTextField(
                    value = query,
                    onValueChange = { value -> onQueryChange?.invoke(value) },
                    singleLine = true,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                        releaseSearchFocus()
                        searchKeyboard?.hide()
                    }),
                    interactionSource = interactionSource,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .then(if (releaseFocusOnDismiss) Modifier.onPreviewKeyEvent { event ->
                            if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                            // Keep key-up in the field. Otherwise it can activate
                            // the first navigation tab after focus has moved.
                            if (event.type == KeyEventType.KeyUp) searchKeyboard?.hide()
                            true
                        } else Modifier)
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
                    decorationBox = { innerTextField ->
                        Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                            if (query.isBlank()) {
                                Text(
                                    text = placeholder,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 16.sp,
                                        lineHeight = 22.sp,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            innerTextField()
                        }
                    }
                )
                Box(Modifier.size(48.dp).graphicsLayer {
                    alpha = clearReveal.coerceIn(0f, 1f)
                    scaleX = .78f + .22f * clearReveal; scaleY = scaleX
                }.then(if (query.isEmpty()) Modifier.clearAndSetSemantics { } else Modifier)) {
                    IconButton(
                        onClick = { onQueryChange?.invoke("") },
                        enabled = query.isNotEmpty(),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium
        ),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.82f)
    )
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
fun MediaThumbnail(
    mediaItem: MediaItem,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedElementKey: Any? = null,
    sharedBoundsTransform: BoundsTransform? = null,
    isSharedElementSourceHidden: Boolean = false,
    selected: Boolean = false,
    onBoundsChanged: ((Rect) -> Unit)? = null,
    deferUncachedLoad: State<Boolean>? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onClickWithBounds: ((Rect) -> Unit)? = null,
    animateImageOnLoad: Boolean = false
) {
    val measuredModifier = if (onBoundsChanged == null) {
        modifier
    } else {
        modifier.onGloballyPositioned { coordinates ->
            onBoundsChanged(coordinates.boundsInWindow())
        }
    }
    val coordinatesRef = remember { LayoutCoordinatesRef() }
    val latestBoundsCallback = androidx.compose.runtime.rememberUpdatedState(onBoundsChanged)
    if (onBoundsChanged != null) {
        // A pager selection changes alpha without a layout pass. Republish the actual tile
        // coordinates so a newly selected, already visible photo still has a close target.
        LaunchedEffect(mediaItem.id, isSharedElementSourceHidden) {
            androidx.compose.runtime.withFrameNanos { }
            coordinatesRef.value?.takeIf { it.isAttached }?.boundsInWindow()?.let { bounds ->
                latestBoundsCallback.value?.invoke(bounds)
            }
        }
    }
    val positionedModifier = if (onClickWithBounds == null) {
        measuredModifier
    } else {
        measuredModifier.onPlaced { coordinates -> coordinatesRef.value = coordinates }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScaleState = animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = MotionSpecs.AppleSpringSnappy,
        label = "thumbnailPressScale"
    )
    val containerModifier = if (onClick != null || onClickWithBounds != null || onLongClick != null) {
        positionedModifier
            .graphicsLayer {
                val scale = pressScaleState.value
                scaleX = scale
                scaleY = scale
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onLongClick = onLongClick,
                onClick = {
                    val bounds = coordinatesRef.value
                        ?.takeIf { it.isAttached }
                        ?.boundsInWindow()
                        ?: Rect.Zero
                    onClickWithBounds?.invoke(bounds) ?: onClick?.invoke()
                }
            )
    } else {
        measuredModifier
    }
    val imageModifier = Modifier
        .fillMaxSize()
        .clipGalleryTile(cornerRadius)

    val visibleContainerModifier = if (isSharedElementSourceHidden) {
        containerModifier.graphicsLayer { alpha = 0f }
    } else {
        containerModifier
    }
    val departing = mediaItem.id in com.example.nativegallery.ui.LocalDepartingMediaIds.current
    val arriving = mediaItem.id in com.example.nativegallery.ui.LocalArrivingMediaIds.current
    val positionedContainer = visibleContainerModifier.animateMediaRefreshPlacement(sharedElementKey ?: mediaItem.id)
    // Ordinary rows already have their final opacity. Only allocate an animator
    // and start a coroutine for a tile actually added or removed by a refresh.
    val transitionModifier = if (departing || arriving) {
        val fraction = remember(mediaItem.id, departing) {
            androidx.compose.animation.core.Animatable(if (departing) 1f else 0f)
        }
        LaunchedEffect(fraction) {
            if (departing) fraction.animateTo(0f, tween(180)) else fraction.animateTo(1f, tween(220))
        }
        positionedContainer.graphicsLayer {
            alpha = fraction.value
            scaleX = if (departing) 0.82f + fraction.value * 0.18f else 0.96f + fraction.value * 0.04f
            scaleY = scaleX
        }
    } else positionedContainer
    Box(modifier = transitionModifier) {
        GalleryImage(
            imageRes = mediaItem.imageRes,
            imageUri = mediaItem.contentUri,
            contentDescription = mediaItem.title,
            modifier = imageModifier,
            cornerRadius = 0.dp,
            thumbnailSize = remember(mediaItem) {
                if (mediaItem.isVideo) gridPreviewSize(mediaItem, mediaThumbnailCacheUri(mediaItem)) else 384
            },
            sharpenThumbnail = true,
            displayedBitmapKey = sharedElementKey,
            animatedPlaceholder = false,
            deferUncachedLoad = deferUncachedLoad,
            isVideo = mediaThumbnailIsVideo(mediaItem),
            preferMedia3 = preferMedia3Poster(mediaItem),
            cacheRevision = mediaThumbnailCacheRevision(mediaItem),
            animateImageOnLoad = animateImageOnLoad || arriving
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipGalleryTile(cornerRadius)
                    .background(Color.Black.copy(alpha = 0.32f))
            )
        }
        AnimatedVisibility(
            visible = selected,
            enter = scaleIn(spring(dampingRatio = 0.72f, stiffness = 480f)) + fadeIn(tween(100)),
            exit = scaleOut(spring(dampingRatio = 0.84f, stiffness = 480f)) + fadeOut(tween(80)),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(7.dp)
                    .size(24.dp)
            )
        }
        if (mediaItem.isVideo && mediaItem.contentUri != null) {
            VideoBadge(
                duration = gridVideoDurationLabel(mediaItem),
                modifier = Modifier
                    .align(Alignment.BottomStart)
            )
        } else if (mediaItem.isBurst && mediaItem.burstCount > 1) {
            BurstBadge(
                count = mediaItem.burstCount,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            )
        } else if (mediaItem.isMotionPhoto) {
            MotionBadge(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.mediaSharedElement(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedElementKey: Any?,
    sharedBoundsTransform: BoundsTransform?,
    callerManagedVisibility: Boolean? = null
): Modifier {
    val transitionScope = sharedTransitionScope ?: return this
    val key = sharedElementKey ?: return this

    return with(transitionScope) {
        val sharedContentState = rememberSharedContentState(key = key)
        if (callerManagedVisibility != null) {
            if (sharedBoundsTransform != null) {
                this@mediaSharedElement.sharedElementWithCallerManagedVisibility(
                    sharedContentState = sharedContentState,
                    visible = callerManagedVisibility,
                    boundsTransform = sharedBoundsTransform
                )
            } else {
                this@mediaSharedElement.sharedElementWithCallerManagedVisibility(
                    sharedContentState = sharedContentState,
                    visible = callerManagedVisibility
                )
            }
        } else {
            val visibilityScope = animatedVisibilityScope ?: return@with this@mediaSharedElement
            if (sharedBoundsTransform != null) {
                this@mediaSharedElement.sharedElement(
                    state = sharedContentState,
                    animatedVisibilityScope = visibilityScope,
                    boundsTransform = sharedBoundsTransform
                )
            } else {
                this@mediaSharedElement.sharedElement(
                    state = sharedContentState,
                    animatedVisibilityScope = visibilityScope
                )
            }
        }
    }
}

@Composable
fun ResourceImage(
    imageRes: Int?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    imageUri: Uri? = null,
    thumbnailSize: Int = 512
) {
    GalleryImage(
        imageRes = imageRes,
        imageUri = imageUri,
        contentDescription = contentDescription,
        modifier = modifier,
        cornerRadius = cornerRadius,
        thumbnailSize = thumbnailSize
    )
}

@Composable
fun GalleryImage(
    imageRes: Int?,
    imageUri: Uri?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    contentScale: ContentScale = ContentScale.Crop,
    thumbnailSize: Int = 512,
    loadQuality: ImageLoadQuality = ImageLoadQuality.Thumbnail,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    colorFilter: ColorFilter? = null,
    cachedOnly: Boolean = false,
    allowApproximateCache: Boolean = true,
    fallbackImageUri: Uri? = null,
    isVideo: Boolean = false,
    cacheRevision: String? = null,
    animatedPlaceholder: Boolean = true,
    deferUncachedLoad: State<Boolean>? = null,
    drawBounds: (() -> Rect)? = null,
    initialBitmap: Bitmap? = null,
    previewContentScale: ContentScale? = null,
    sharpenThumbnail: Boolean = false,
    displayedBitmapKey: Any? = null,
    animateImageOnLoad: Boolean = false,
    animateImageChanges: Boolean = false,
    preferMedia3: Boolean = false
) {
    var renderedSize by remember(imageUri, cacheRevision) { mutableStateOf(IntSize.Zero) }
    // The compatibility decoder renders to a small shared surface. Restarting it for
    // a larger size after 180 ms cancels the very poster the tile is waiting for.
    val requestSize = if (sharpenThumbnail && isVideo && !preferMedia3) {
        rememberGridVideoThumbnailSize(imageUri, cacheRevision, renderedSize.width, renderedSize.height, thumbnailSize)
    } else thumbnailSize
    val imageState = rememberContentUriBitmap(
        imageUri = imageUri,
        thumbnailSize = requestSize,
        loadQuality = loadQuality,
        cachedOnly = cachedOnly,
        allowApproximateCache = allowApproximateCache,
        deferUncachedLoad = deferUncachedLoad,
        isVideo = isVideo,
        preferMedia3 = preferMedia3,
        cacheRevision = cacheRevision
    )
    val detailBitmap = rememberGridThumbnailDetail(imageUri, cacheRevision, renderedSize.width, renderedSize.height,
        enabled = sharpenThumbnail && !isVideo && !cachedOnly && contentScale == ContentScale.Crop)
    val resolvedBitmap = detailBitmap ?: imageState.bitmap ?: initialBitmap?.takeUnless { it.isRecycled }
    var retainedBitmap by remember(imageUri) { mutableStateOf<Bitmap?>(null) }
    if (resolvedBitmap != null && retainedBitmap !== resolvedBitmap) retainedBitmap = resolvedBitmap
    // A provider revision starts a fresh cache request, not a fresh visual tile. Keep the
    // last good pixels for this URI while its completed-file metadata is being reconciled.
    val bitmap = resolvedBitmap ?: retainedBitmap?.takeUnless { it.isRecycled }
    val fallbackBitmap = rememberContentUriBitmap(
        imageUri = fallbackImageUri?.takeUnless { it == imageUri },
        thumbnailSize = min(thumbnailSize, 512),
        loadQuality = ImageLoadQuality.Thumbnail,
        cachedOnly = cachedOnly,
        allowApproximateCache = true,
        deferUncachedLoad = deferUncachedLoad,
        isVideo = false,
        cacheRevision = null
    ).bitmap
    val displayedBitmap = bitmap ?: fallbackBitmap
    val replacement = if (animateImageChanges) rememberImageReplacement(imageUri, cacheRevision, displayedBitmap) else null
    var revealRequested by remember(imageUri) { mutableStateOf(animateImageOnLoad) }
    if (animateImageOnLoad && !revealRequested) revealRequested = true
    val animateReveal = revealRequested && replacement?.hadPrevious != true
    val revealModifier = if (animateReveal) {
        val available = displayedBitmap != null || imageRes != null
        val reveal = remember(imageUri) {
            androidx.compose.animation.core.Animatable(0f)
        }
        LaunchedEffect(reveal, available) {
            if (available) reveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 480f))
            else reveal.snapTo(0f)
        }
        Modifier.graphicsLayer {
            alpha = reveal.value.coerceIn(0f, 1f)
            scaleX = 0.96f + 0.04f * reveal.value
            scaleY = scaleX
        }
    } else Modifier
    androidx.compose.runtime.DisposableEffect(imageUri, displayedBitmap, displayedBitmapKey) {
        val owner = Any()
        if (imageUri != null && displayedBitmap != null) DisplayedBitmapCache.register(owner, imageUri, displayedBitmap, displayedBitmapKey)
        onDispose { DisplayedBitmapCache.unregister(owner) }
    }
    val shapedModifier = if (cornerRadius > 0.dp) {
        modifier.clip(RoundedCornerShape(cornerRadius))
    } else {
        modifier
    }
    Box(
        modifier = shapedModifier.background(backgroundColor).then(
            // Don't start the detail timer until the first poster finishes. Even
            // ordinary videos can go through a slow provider or decoder fallback.
            if (sharpenThumbnail && imageUri != null &&
                (!isVideo || (!preferMedia3 && (imageState.loadComplete || renderedSize != IntSize.Zero)))) {
                Modifier.onSizeChanged { renderedSize = it }
            } else Modifier)
    ) {
        replacement?.previous?.takeUnless { it.isRecycled }?.let { previous ->
            Image(previous.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = contentScale, colorFilter = colorFilter)
        }
        when {
            bitmap != null || fallbackBitmap != null -> {
                val image = remember(bitmap, fallbackBitmap) { (bitmap ?: fallbackBitmap!!).asImageBitmap() }
                if (drawBounds != null) {
                    // Keep the image's layout fixed. Only its crop is redrawn as the hero moves.
                    Canvas(Modifier.fillMaxSize()) {
                        val bounds = drawBounds()
                        val scale = max(bounds.width / image.width, bounds.height / image.height)
                        clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
                            withTransform({
                                translate(
                                    bounds.center.x - image.width * scale / 2f,
                                    bounds.center.y - image.height * scale / 2f
                                )
                                scale(scale, scale, pivot = Offset.Zero)
                            }) {
                                drawImage(image, colorFilter = colorFilter,
                                    filterQuality = if (sharpenThumbnail) androidx.compose.ui.graphics.FilterQuality.Medium
                                        else androidx.compose.ui.graphics.FilterQuality.Low)
                            }
                        }
                    }
                } else {
                    Image(
                        bitmap = image,
                        contentDescription = contentDescription,
                        contentScale = if (imageState.loadComplete) contentScale else previewContentScale ?: contentScale,
                        filterQuality = if (sharpenThumbnail) androidx.compose.ui.graphics.FilterQuality.Medium
                            else androidx.compose.ui.graphics.FilterQuality.Low,
                        modifier = Modifier.fillMaxSize().then(revealModifier).then(
                            if (replacement?.hadPrevious == true) Modifier.graphicsLayer { alpha = replacement.progress.value } else Modifier),
                        colorFilter = colorFilter
                    )
                }
            }
            replacement?.previous != null -> Unit
            imageRes != null -> {
                Image(
                    painter = painterResource(imageRes),
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize().then(revealModifier),
                    colorFilter = colorFilter
                )
            }
            shouldShowVideoThumbnailFallback(isVideo, imageState.loadComplete, cachedOnly) -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.surfaceContainerHighest,
                                    MaterialTheme.colorScheme.surfaceVariant
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
            animatedPlaceholder -> {
                SkeletonBlock(
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp
                )
            }
            else -> Unit
        }
    }
}

@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp
) {
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f)
    val highlight = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
    val shimmerColors = remember(base, highlight) { listOf(base, highlight, base) }
    val transition = rememberInfiniteTransition(label = "skeleton shimmer")
    val offset = transition.animateFloat(
        initialValue = -420f,
        targetValue = 840f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = GalleryMotion.SkeletonShimmerMillis, easing = LinearEasing)
        ),
        label = "skeleton shimmer offset"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .drawBehind {
                val currentOffset = offset.value
                drawRect(Brush.linearGradient(
                    colors = shimmerColors,
                    start = Offset(currentOffset, 0f),
                    end = Offset(currentOffset + 360f, 360f)
                ))
            }
    )
}

@Composable
fun MediaAccessNotice(
    message: String,
    actionLabel: String,
    onRequestAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = onRequestAccess) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}


@Composable
fun BurstBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.54f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.BurstMode,
                contentDescription = "Burst photo",
                tint = Color.White,
                modifier = Modifier.size(13.dp)
            )
            if (count > 1) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = count.toString(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }
    }
}

@Composable
fun MotionBadge(
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.54f),
        shape = CircleShape
    ) {
        Box(
            modifier = Modifier.padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.MotionPhotosOn,
                contentDescription = "Motion photo",
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

suspend fun prefetchMediaThumbnails(
    context: Context,
    mediaItems: List<MediaItem>,
    thumbnailSizes: List<Int> = listOf(384, 512),
    maxItems: Int = 96,
    pinInMemory: Boolean = false,
    videoCacheOnly: Boolean = false,
    persistMemoryHits: Boolean = false
): Unit = withContext(Dispatchers.Default) {
    // Request construction, RAM hits and pinning must also stay off the frame
    // thread. Switching only for disk reads left a warm viewport on Main.
    if (mediaItems.isEmpty()) return@withContext
    val prefetchContext = currentCoroutineContext()
    val appContext = context.applicationContext
    val sizes = thumbnailSizes
        .filter { it > 0 }
        .distinct()
        .ifEmpty { listOf(384) }
    val requests = mediaItems.asSequence()
        .mapNotNull { mediaItem ->
            mediaItem.contentUri?.let { uri ->
                uri to mediaItem
            }
        }
        .distinctBy { it.first }
        .take(maxItems.coerceAtLeast(0))
        .flatMap { (uri, item) ->
            sizes.asSequence().map { size ->
                ThumbnailPrefetchRequest(uri, size, mediaThumbnailIsVideo(item),
                    mediaThumbnailCacheRevision(item), preferMedia3Poster(item))
            }
        }
        // URIs and sizes are already unique. Resolve warm requests in this
        // background pass, before allocating jobs or waiting for decode permits.
        .filter { request ->
            prefetchContext.ensureActive()
            if (videoCacheOnly && request.isVideo &&
                (request.size > 1536 || request.uri.authority?.endsWith(".vault") == true)) return@filter false
            val cached = ThumbnailMemoryCache.get(request.key)
            if (cached == null || cached.isRecycled || cached.width <= 0 || cached.height <= 0) true
            else {
                if (pinInMemory) ThumbnailMemoryCache.pin(request.key, cached)
                if (persistMemoryHits && request.uri.authority?.endsWith(".vault") != true) {
                    ThumbnailDiskCache.put(appContext, request.key, cached)
                }
                false
            }
        }
        .toList()
    if (requests.isEmpty()) return@withContext

    GalleryPerformanceMonitor.traceSuspend("Thumbnail prefetch ${mediaItems.size} items") {
        coroutineScope {
            // Bound queued work as well as active decodes. Large batches otherwise leave
            // dozens of cancelled requests contending with the newly visible grid.
            // An unindexed clip can occupy the recovery player for seconds.
            // Keep ordinary posters moving while that player is busy.
            requests.groupBy { request ->
                when {
                    !request.isVideo -> thumbnailPrefetchSemaphore
                    videoCacheOnly -> videoCachePrefetchSemaphore
                    request.preferMedia3 -> recoveryPrefetchSemaphore
                    else -> videoPrefetchSemaphore
                }
            }.map { (semaphore, pipeline) -> async {
            val cacheOnly = pipeline.first().isVideo && videoCacheOnly
            pipeline.chunked(if (cacheOnly) 3 else if (pipeline.first().isVideo) 1 else 2).forEach { batch ->
            batch.map { request ->
                async {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val loadQuality = request.quality
                        val bitmap = if (request.isVideo && videoCacheOnly) {
                            loadPersistedThumbnail(
                                appContext, request.uri, request.size, loadQuality,
                                isVideo = true, cacheRevision = request.cacheRevision
                            )
                        } else loadCachedBitmap(
                            context = appContext,
                            imageUri = request.uri,
                            thumbnailSize = request.size,
                            loadQuality = loadQuality,
                            isVideo = request.isVideo,
                            preferMedia3 = request.preferMedia3,
                            cacheRevision = request.cacheRevision
                        )
                        if (pinInMemory && bitmap != null) {
                            ThumbnailMemoryCache.pin(request.key, bitmap)
                        }
                    }
                }
            }.awaitAll()
            }
            } }.awaitAll()
        }
    }
}
private val VideoFrameCacheScope = CoroutineScope(Dispatchers.IO)

fun cacheVideoFrameThumbnail(
    context: Context,
    uri: Uri,
    frame: Bitmap,
    cacheRevision: String? = null
) {
    if (frame.isRecycled || frame.width <= 0 || frame.height <= 0) return
    val appContext = context.applicationContext
    val cacheUri = thumbnailCacheIdentityUri(uri, isVideo = true, cacheRevision)
    // The caller may recycle its capture. Copy once, then scale and persist off the main thread.
    val snapshot = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return
    VideoFrameCacheScope.launch {
        val highQualityKey = ThumbnailMemoryCache.key(cacheUri, 1024, ImageLoadQuality.HighQuality)
        val highQualityBitmap = if (max(snapshot.width, snapshot.height) <= 1024) {
            snapshot
        } else {
            val scale = 1024f / max(snapshot.width, snapshot.height)
            Bitmap.createScaledBitmap(snapshot, (snapshot.width * scale).roundToInt(), (snapshot.height * scale).roundToInt(), true)
        }
        highQualityBitmap?.let {
            ThumbnailMemoryCache.replace(highQualityKey, it)
        }

        listOf(384, 512).forEach { size ->
            val cacheKey = ThumbnailMemoryCache.key(cacheUri, size)
            // Keep the displayed poster stable across playback sessions. Captures fill missing posters.
            if (ThumbnailMemoryCache.get(cacheKey) != null) return@forEach
            val scale = (size.toFloat() / max(snapshot.width, snapshot.height)).coerceAtMost(1f)
            val width = (snapshot.width * scale).roundToInt().coerceAtLeast(1)
            val height = (snapshot.height * scale).roundToInt().coerceAtLeast(1)
            val cachedFrame = if (width == snapshot.width && height == snapshot.height) {
                snapshot.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                Bitmap.createScaledBitmap(snapshot, width, height, true)
            }
            ThumbnailMemoryCache.put(cacheKey, cachedFrame)
            ThumbnailMemoryCache.pin(cacheKey, cachedFrame)
            ThumbnailDiskCache.put(appContext, cacheKey, cachedFrame)
        }
        if (highQualityBitmap !== snapshot) snapshot.recycle()
    }
}

@Composable
private fun rememberContentUriBitmap(
    imageUri: Uri?,
    thumbnailSize: Int,
    loadQuality: ImageLoadQuality,
    cachedOnly: Boolean,
    allowApproximateCache: Boolean,
    isVideo: Boolean,
    cacheRevision: String?,
    deferUncachedLoad: State<Boolean>?,
    preferMedia3: Boolean = false
): GalleryBitmapResult {
    if (imageUri == null) return EmptyGalleryBitmap
    val context = LocalContext.current.applicationContext
    val cacheUri = remember(imageUri, isVideo, cacheRevision) {
        thumbnailCacheIdentityUri(imageUri, isVideo, cacheRevision)
    }
    val cacheKey = remember(cacheUri, thumbnailSize, loadQuality) {
        ThumbnailMemoryCache.key(cacheUri, thumbnailSize, loadQuality)
    }
    // Exact RAM hits are already complete. A job and a second publication per
    // tile at the album handoff would redraw the grid with the same bitmap.
    val exact = remember(cacheKey, cachedOnly, allowApproximateCache, deferUncachedLoad) {
        ThumbnailMemoryCache.get(cacheKey)?.takeUnless { it.isRecycled }
    }
    if (exact != null && !exact.isRecycled) return GalleryBitmapResult(exact, true)
    var loadComplete by remember(imageUri, cacheKey, cachedOnly, allowApproximateCache) {
        mutableStateOf(false)
    }

    var bitmap by remember(
        imageUri,
        thumbnailSize,
        loadQuality,
        cachedOnly,
        allowApproximateCache,
        isVideo,
        cacheRevision
    ) {
        mutableStateOf(if (allowApproximateCache) {
            ThumbnailMemoryCache.getNearest(cacheUri, thumbnailSize, loadQuality)
                ?: if (loadQuality == ImageLoadQuality.HighQuality) {
                    ThumbnailMemoryCache.getNearest(imageUri, min(thumbnailSize, 512))
                } else null
        } else null)
    }

    LaunchedEffect(
        imageUri,
        thumbnailSize,
        loadQuality,
        cachedOnly,
        allowApproximateCache,
        isVideo,
        cacheRevision,
        preferMedia3,
        deferUncachedLoad
    ) {
        suspend fun loadAndPublish(allowUncached: Boolean) {
            ThumbnailMemoryCache.get(cacheKey)?.takeUnless { it.isRecycled }?.let { cachedBitmap ->
                bitmap = cachedBitmap
                loadComplete = true
                return
            }
            if (allowApproximateCache) {
                ThumbnailMemoryCache.getNearest(cacheUri, thumbnailSize, loadQuality)?.let { cachedBitmap ->
                    if (bitmap == null) bitmap = cachedBitmap
                }
            }
            // Disk posters must not queue behind native decoders, a drag, or a size upgrade.
            if (loadQuality == ImageLoadQuality.Thumbnail) {
                val diskCached = loadPersistedThumbnail(
                    context, imageUri, thumbnailSize, loadQuality, isVideo, cacheRevision,
                    // A sharp poster may remain after its 384 px preview has
                    // aged out. Reuse it on deep rows before queuing a decoder.
                    includeLargerPosters = isVideo && thumbnailSize == 384
                )
                if (diskCached != null) {
                    diskCached.prepareToDraw()
                    ThumbnailMemoryCache.put(cacheKey, diskCached)
                    bitmap = diskCached
                    loadComplete = true
                    return
                }
            }
            if (cachedOnly) {
                loadComplete = true
                return
            }
            if (!allowUncached) return

            var observedRevision = GalleryImageWorkScheduler.mediaRevision()
            var checkedDisk = loadQuality == ImageLoadQuality.Thumbnail
            while (true) {
                val loadedBitmap = loadCachedBitmap(context, imageUri, thumbnailSize, loadQuality, isVideo,
                    cacheRevision, preferMedia3, diskAlreadyChecked = checkedDisk)
                checkedDisk = false
                if (loadedBitmap != null) {
                    GalleryImageWorkScheduler.awaitIdle()
                    bitmap = loadedBitmap
                    loadComplete = true
                    return
                }
                loadComplete = true
                if (bitmap != null) return
                // Failed visible requests retry after a completed library mutation. Successful
                // cache hits never subscribe or restart, and no decoder permit is held here.
                GalleryImageWorkScheduler.awaitLibraryChange(observedRevision)
                observedRevision = GalleryImageWorkScheduler.mediaRevision()
            }
        }

        val loadGate = deferUncachedLoad
        if (loadGate == null) {
            loadAndPublish(allowUncached = true)
        } else {
            snapshotFlow { loadGate.value }.collectLatest { deferred ->
                loadAndPublish(allowUncached = !deferred)
            }
        }
    }
    return GalleryBitmapResult(bitmap, loadComplete)
}

private data class GalleryBitmapResult(val bitmap: Bitmap?, val loadComplete: Boolean)
private val EmptyGalleryBitmap = GalleryBitmapResult(null, true)

private val thumbnailDiskReadSemaphore = Semaphore(4)
private val openingPhotoPermit = Semaphore(1)
// Two of the three thumbnail workers may read video providers. Only one
// may be occupied by clips missing duration and dimensions on the device.
private val openingVideoPermits = Semaphore(2)
private val openingRecoveryPermit = Semaphore(1)
private val largerPhotoPosters = listOf(512)
private val largerVideoPosters = listOf(512, 640, 768, 896, 1152, 1024, 1536)

/** Only for visible opening rows. Keep photo and video requests independent,
 * and leave native fallback decoders and detail upgrades for the settled grid. */
internal suspend fun loadAlbumEntryThumbnail(context: Context, item: MediaItem): Bitmap? {
    val uri = item.contentUri ?: return null
    if (uri.authority?.endsWith(".vault") == true) return null
    val video = mediaThumbnailIsVideo(item)
    val revision = mediaThumbnailCacheRevision(item)
    val identity = thumbnailCacheIdentityUri(uri, video, revision)
    val size = 384
    ThumbnailMemoryCache.getNearest(identity, gridPreviewSize(item, identity))?.takeUnless { it.isRecycled }?.let { return it }
    loadPersistedThumbnail(context, uri, size, ImageLoadQuality.Thumbnail, video, revision,
        includeLargerPosters = true)?.let { return it }
    if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY || item.fileSizeBytes == 0L) return null
    val key = ThumbnailMemoryCache.key(identity, size)
    val recovery = preferMedia3Poster(item)
    suspend fun preview() = (if (video) openingVideoPermits else openingPhotoPermit).withPermit {
        ThumbnailLoadCoordinator.load(key) {
            // Preserve the oriented, uncropped photo and the existing recovery
            // path for videos whose provider returns an invalid poster.
            val bitmap = when {
                !video -> loadHighQualityBitmap(context, uri, size, allowHardware = false)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    try {
                        context.contentResolver.loadThumbnail(uri, Size(size, size), null).takeUnless {
                            recovery && VideoFrameDecoder.isFrameTooDark(it)
                        }
                    } catch (_: RuntimeException) { null }
                else -> null
            }
            bitmap?.also { ThumbnailDiskCache.put(context, key, it) }
        }
    }
    // Queue before taking a shared worker. Otherwise the second recovery
    // request would still block an ordinary video behind it.
    return if (recovery) openingRecoveryPermit.withPermit { preview() } else preview()
}

private suspend fun loadCachedBitmap(
    context: Context,
    imageUri: Uri,
    thumbnailSize: Int,
    loadQuality: ImageLoadQuality,
    isVideo: Boolean = false,
    cacheRevision: String? = null,
    preferMedia3: Boolean = false,
    diskAlreadyChecked: Boolean = false
): Bitmap? {
    val cacheUri = thumbnailCacheIdentityUri(imageUri, isVideo, cacheRevision)
    val cacheKey = ThumbnailMemoryCache.key(cacheUri, thumbnailSize, loadQuality)
    val isVaultSource = imageUri.authority?.endsWith(".vault") == true
    val diskCacheEligible = !isVaultSource && loadQuality == ImageLoadQuality.Thumbnail && thumbnailSize <= if (isVideo) 1536 else 512
    val validator: (Bitmap) -> Boolean = { bitmap ->
        !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0
    }
    // Prefetch uses this path too. Never decode a disk entry again for a live memory hit.
    ThumbnailMemoryCache.get(cacheKey)?.takeIf(validator)?.let { return it }
    if (diskCacheEligible && !diskAlreadyChecked) {
        loadPersistedThumbnail(context, imageUri, thumbnailSize, loadQuality, isVideo, cacheRevision)?.let { return it }
    }
    val recovered = if (isVideo && !diskCacheEligible && !isVaultSource) withContext(Dispatchers.IO) {
        RecoveredVideoPosters.load(context, cacheUri)
    } else null
    if (recovered != null && max(recovered.bitmap.width, recovered.bitmap.height) >= thumbnailSize) {
        val frame = withContext(Dispatchers.Default) {
            val source = recovered.bitmap
            val scale = thumbnailSize.toFloat() / max(source.width, source.height)
            if (scale < 1f) {
                Bitmap.createScaledBitmap(source, (source.width * scale).roundToInt().coerceAtLeast(1),
                    (source.height * scale).roundToInt().coerceAtLeast(1), true).also {
                    if (it !== source) source.recycle()
                }
            } else source
        }
        ThumbnailMemoryCache.put(cacheKey, frame)
        return frame
    }
    val recoveredBackend = recovered?.backend
    recovered?.bitmap?.recycle()
    GalleryImageWorkScheduler.awaitIdle()
    suspend fun decodePlatformThumbnail(): Bitmap? = ThumbnailLoadCoordinator.load(cacheKey, validator) {
        val loaded = when (loadQuality) {
            ImageLoadQuality.Thumbnail -> {
                if (recoveredBackend == VideoPosterBackend.Native) {
                    loadLegacyVideoThumbnail(context, imageUri, thumbnailSize)
                } else {
                    loadThumbnail(context, imageUri, thumbnailSize, isVideo = isVideo, videoCacheRevision = cacheRevision)
                }
            }
            ImageLoadQuality.HighQuality -> loadHighQualityBitmap(context, imageUri, thumbnailSize)
                ?: loadSampledBitmap(context, imageUri, thumbnailSize)
                ?: if (isVideo) loadThumbnail(context, imageUri, thumbnailSize, isVideo = true) else null
        }
        if (diskCacheEligible) {
            loaded?.let { ThumbnailDiskCache.put(context, cacheKey, it) }
        }
        loaded
    }
    // Disk hits are served above, independently of slow video codecs. Never occupy the
    // shared image-loader permits while queued behind another video's native decoder.
    val tryMedia3First = isVideo && (recoveredBackend == VideoPosterBackend.Media3 ||
        (preferMedia3 && recoveredBackend == null))
    val platformBitmap = if (tryMedia3First) {
        null
    } else if (isVideo) {
        ThumbnailLoadCoordinator.videoDecodeSemaphore.withPermit { decodePlatformThumbnail() }
    } else {
        decodePlatformThumbnail()
    }
    if (platformBitmap != null || !isVideo) {
        if (platformBitmap != null && recoveredBackend == VideoPosterBackend.Native) {
            withContext(Dispatchers.IO) { RecoveredVideoPosters.save(context, cacheUri, VideoPosterBackend.Native, platformBitmap) }
        }
        return platformBitmap
    }

    // A fallback may wait while the user views media. Do not hold the shared image-loader
    // permits or per-key lock during that wait: full-quality photos must still load immediately.
    ThumbnailMemoryCache.get(cacheKey)?.let { return it }
    val decodedFrame = VideoThumbnailDecoder.decode(context, imageUri, thumbnailSize, cacheKey)
        ?: return if (tryMedia3First) {
            ThumbnailLoadCoordinator.videoDecodeSemaphore.withPermit { decodePlatformThumbnail() }
        } else null
    currentCoroutineContext().ensureActive()
    decodedFrame.prepareToDraw()
    if (diskCacheEligible) ThumbnailDiskCache.replace(context, cacheKey, decodedFrame)
    if (!isVaultSource) withContext(Dispatchers.IO) {
        RecoveredVideoPosters.save(context, cacheUri, VideoPosterBackend.Media3, decodedFrame)
    }
    return decodedFrame
}

internal suspend fun loadPersistedThumbnail(
    context: Context,
    imageUri: Uri,
    thumbnailSize: Int,
    loadQuality: ImageLoadQuality,
    isVideo: Boolean,
    cacheRevision: String?,
    includeLargerPosters: Boolean = false
): Bitmap? {
    if (loadQuality != ImageLoadQuality.Thumbnail || thumbnailSize > if (isVideo) 1536 else 512) return null
    if (imageUri.authority?.endsWith(".vault") == true) return null
    val cacheUri = thumbnailCacheIdentityUri(imageUri, isVideo, cacheRevision)
    val cacheKey = ThumbnailMemoryCache.key(cacheUri, thumbnailSize)
    val validator: (Bitmap) -> Boolean = { bitmap ->
        !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0
    }
    ThumbnailMemoryCache.get(cacheKey)?.takeIf(validator)?.let { return it }
    return ThumbnailLoadCoordinator.readDisk(cacheKey) {
        thumbnailDiskReadSemaphore.withPermit { withContext(Dispatchers.IO) {
            val persisted = ThumbnailDiskCache.get(context, cacheKey)?.takeIf(validator)
                ?: (if (isVideo) RecoveredVideoPosters.load(context, cacheUri)?.bitmap else null)
                ?: (if (includeLargerPosters) {
                    // A visible cover or sharp video frame can outlive the 384 px
                    // preview in the disk LRU. Use only this file's current revision.
                    val sizes = if (isVideo) largerVideoPosters else largerPhotoPosters
                    sizes.firstNotNullOfOrNull { larger ->
                        if (larger <= thumbnailSize) null else
                            ThumbnailDiskCache.get(context, ThumbnailMemoryCache.key(cacheUri, larger))?.takeIf(validator)
                    }
                } else null)
                ?: return@withContext null
            val side = max(persisted.width, persisted.height)
            val fitted = if (side <= thumbnailSize) persisted else {
                val scale = thumbnailSize.toFloat() / side
                Bitmap.createScaledBitmap(persisted, (persisted.width * scale).roundToInt().coerceAtLeast(1),
                    (persisted.height * scale).roundToInt().coerceAtLeast(1), true).also {
                    if (it !== persisted) persisted.recycle()
                }
            }
            fitted.prepareToDraw()
            ThumbnailMemoryCache.put(cacheKey, fitted)
            fitted
        } }
    }
}

private fun loadHighQualityBitmap(
    context: Context,
    imageUri: Uri,
    maxSide: Int,
    allowHardware: Boolean = true
): Bitmap? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return loadSampledBitmap(context, imageUri, maxSide)
    val allocators = if (allowHardware) {
        intArrayOf(ImageDecoder.ALLOCATOR_HARDWARE, ImageDecoder.ALLOCATOR_SOFTWARE)
    } else {
        intArrayOf(ImageDecoder.ALLOCATOR_SOFTWARE, ImageDecoder.ALLOCATOR_HARDWARE)
    }
    for (allocator in allocators) {
        val decoded = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, imageUri)) { decoder, info, _ ->
                decoder.allocator = allocator
                val (width, height) = photoDecodeDimensions(info.size.width, info.size.height, maxSide, photoDecodePixelBudget())
                if (width != info.size.width || height != info.size.height) decoder.setTargetSize(width, height)
            }
        }.getOrNull()
        if (decoded != null) return decoded
    }
    return null
}

private fun loadSampledBitmap(context: Context, imageUri: Uri, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(imageUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        return null
    }

    val decodeOptions = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide)
        val pixelBudget = photoDecodePixelBudget()
        while ((bounds.outWidth.toLong() / inSampleSize) * (bounds.outHeight / inSampleSize) > pixelBudget) {
            inSampleSize *= 2
        }
    }
    return context.contentResolver.openInputStream(imageUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOptions)
    }
}


private fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
    var sampleSize = 1
    while (max(width / (sampleSize * 2), height / (sampleSize * 2)) >= maxSide) {
        sampleSize *= 2
    }
    return sampleSize
}

internal fun loadThumbnail(
    context: Context,
    imageUri: Uri,
    thumbnailSize: Int,
    isVideo: Boolean,
    videoCacheRevision: String? = null
): Bitmap? {
    val resolver = context.contentResolver
    val videoSource = isVideo
    if (!videoSource) {
        // Use the same oriented original as the detail pass, decoded in software so ThumbnailDiskCache
        // can persist it cleanly instead of dropping HARDWARE bitmaps during compress().
        loadHighQualityBitmap(context, imageUri, thumbnailSize, allowHardware = false)?.let { return it }
    }
    val platformThumbnail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            resolver.loadThumbnail(imageUri, Size(thumbnailSize, thumbnailSize), null)
        }.getOrNull()
    } else if (videoSource) {
        @Suppress("DEPRECATION")
        runCatching {
            MediaStore.Video.Thumbnails.getThumbnail(
                resolver,
                ContentUris.parseId(imageUri),
                MediaStore.Video.Thumbnails.MINI_KIND,
                null
            )
        }.getOrNull()
    } else {
        null
    }
    if (platformThumbnail != null) {
        return platformThumbnail
    }
    val fallback = runCatching {
        if (videoSource) {
            loadLegacyVideoThumbnail(context, imageUri, thumbnailSize)?.also {
                RecoveredVideoPosters.save(context, thumbnailCacheIdentityUri(imageUri, true, videoCacheRevision),
                    VideoPosterBackend.Native, it)
            }
        } else {
            loadSampledBitmap(context, imageUri, thumbnailSize)
        }
    }.getOrNull()
    return fallback
}

private fun loadLegacyVideoThumbnail(context: Context, uri: Uri, thumbnailSize: Int): Bitmap? {
    return VideoFrameDecoder.decode(context, uri, thumbnailSize)
}
