package com.example.nativegallery.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nativegallery.ui.components.DisplayedBitmapCache
import com.example.nativegallery.ui.components.GalleryImage
import com.example.nativegallery.ui.components.ImageLoadQuality
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.mediaThumbnailCacheRevision
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.components.prefetchMediaThumbnails
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.launch

private data class StoryPhoto(val index: Int, val media: MediaItem, val bitmap: Bitmap?)

private fun cachedStoryBitmap(photo: MediaItem): Bitmap? {
    val uri = mediaThumbnailCacheUri(photo) ?: return null
    return (ThumbnailMemoryCache.getNearest(uri, 1600, ImageLoadQuality.HighQuality)
        ?: DisplayedBitmapCache.get(photo.contentUri)
        ?: ThumbnailMemoryCache.getNearest(uri, 512))?.takeUnless { it.isRecycled }
}

@Composable
internal fun MomentStory(card: MomentCard, onShowAllPhotos: () -> Unit = {}, onDismiss: () -> Unit) {
    // Keep the running story's order stable while analysis refreshes the moment underneath.
    val frames = remember(card.id) {
        val photos = (card.highlights.ifEmpty { card.media }).filterNot { it.isVideo }
        val chosen = photos.ifEmpty { card.media.take(12) }
        val cover = card.media.firstOrNull { it.id == card.cover.id && !it.isVideo }
        (listOfNotNull(cover) + chosen).distinctBy { it.id }.take(12)
    }
    if (frames.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    var index by rememberSaveable(card.id) { mutableIntStateOf(0) }
    val requestedIndex = index.coerceIn(frames.indices)
    var paused by rememberSaveable(card.id) { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val visibility = remember(card.id) { MutableTransitionState(false).apply { targetState = true } }
    val close = {
        if (visibility.targetState) {
            onShowAllPhotos()
            visibility.targetState = false
        }
    }
    val closing = !visibility.targetState
    val elapsed = remember(card.id, requestedIndex) { mutableFloatStateOf(0f) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    val frame = frames[requestedIndex]
    var displayed by remember(card.id) { mutableStateOf(StoryPhoto(requestedIndex, frame, cachedStoryBitmap(frame))) }
    var previousPhoto by remember(card.id) { mutableStateOf<StoryPhoto?>(null) }
    val photoBlend = remember(card.id) { Animatable(1f) }
    var readyIndex by remember(card.id) { mutableIntStateOf(-1) }
    LaunchedEffect(card.id, requestedIndex, closing) {
        if (closing) return@LaunchedEffect
        if (previousPhoto != null) {
            photoBlend.animateTo(1f, tween(90))
            previousPhoto = null
        }
        // The outgoing photo stays opaque until the incoming photo has a decoded image.
        prefetchMediaThumbnails(context, listOf(frame), listOf(1600), maxItems = 1)
        val incoming = StoryPhoto(requestedIndex, frame, cachedStoryBitmap(frame))
        val changingPhoto = incoming.media.id != displayed.media.id
        if (changingPhoto) {
            previousPhoto = displayed
            photoBlend.snapTo(0f)
        }
        displayed = incoming
        readyIndex = requestedIndex // Failed reads can still be skipped or dismissed.
        launch {
            prefetchMediaThumbnails(context, listOfNotNull(frames.getOrNull(requestedIndex + 1), frames.getOrNull(requestedIndex - 1)),
                listOf(1600), maxItems = 2)
        }
        if (changingPhoto) {
            photoBlend.animateTo(1f, tween(220))
            previousPhoto = null
        }
    }
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(closing, visibility.isIdle) {
        if (closing && visibility.isIdle) dismiss()
    }
    LaunchedEffect(card.id, requestedIndex, paused, held, readyIndex, lifecycle, closing) {
        if (closing || paused || held || readyIndex != requestedIndex || !lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (elapsed.floatValue < 1f) {
            val now = withFrameNanos { it }
            elapsed.floatValue = (elapsed.floatValue + (now - last).coerceAtMost(80_000_000L) / 5_000_000_000f).coerceAtMost(1f)
            last = now
        }
        if (requestedIndex < frames.lastIndex) index = requestedIndex + 1 else close()
    }
    fun next() {
        if (closing) return
        if (requestedIndex < frames.lastIndex) index = requestedIndex + 1 else close()
    }
    fun previous() {
        if (closing) return
        if (requestedIndex > 0) index = requestedIndex - 1 else elapsed.floatValue = 0f
    }
    BackHandler(onBack = close)
    AnimatedVisibility(
        visibleState = visibility,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(220)),
        label = "moment-story-visibility"
    ) {
        Column(Modifier.fillMaxSize().background(Color.Black).testTag("moment-story")) {
            Column(Modifier.fillMaxWidth().statusBarsPadding().testTag("story-controls")
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                .padding(horizontal = 16.dp, vertical = 10.dp).padding(bottom = 28.dp)) {
                Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                    val gap = 4.dp.toPx()
                    val width = ((size.width - gap * (frames.size - 1)) / frames.size).coerceAtLeast(1f)
                    repeat(frames.size) { position ->
                        val left = position * (width + gap)
                        drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(left, 0f), Size(width, size.height), CornerRadius(size.height))
                        val amount = if (position < displayed.index) 1f else if (position == displayed.index) elapsed.floatValue else 0f
                        if (amount > 0f) drawRoundRect(Color.White, Offset(left, 0f), Size(width * amount, size.height), CornerRadius(size.height))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(card.name, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        Text("${displayed.index + 1} of ${frames.size} · Hold to pause", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ paused = !paused }, enabled = !closing) { Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        if (paused) "Resume story" else "Pause story", tint = Color.White) }
                    IconButton(close, enabled = !closing) { Icon(Icons.Filled.Close, "Close story", tint = Color.White) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().testTag("story-photo-stage")) {
            // Keep an opaque photo under the incoming layer for every frame of the blend.
            previousPhoto?.let { previous ->
                key(previous.media.id, "outgoing") {
                    StoryPhotoImage(
                        previous,
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = 1.055f
                            scaleY = 1.055f
                        }
                    )
                }
            }
            key(displayed.media.id, "incoming") {
                StoryPhotoImage(
                    displayed,
                    Modifier.fillMaxSize().graphicsLayer {
                        val zoom = 1f + 0.055f * elapsed.floatValue.coerceIn(0f, 1f)
                        scaleX = zoom
                        scaleY = zoom
                        alpha = photoBlend.value
                    }
                )
            }
            Box(Modifier.fillMaxSize().pointerInput(requestedIndex) {
                detectTapGestures(onPress = { held = true; try { tryAwaitRelease() } finally { held = false } },
                    onTap = { if (it.x < size.width * 0.33f) previous() else next() })
            })
            }
            Column(Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                .navigationBarsPadding().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::previous, enabled = requestedIndex > 0 && !closing) { Icon(Icons.Filled.ChevronLeft, "Previous story photo", tint = Color.White) }
                    Button(close, Modifier.weight(1f), enabled = !closing, shape = RoundedCornerShape(14.dp)) { Text("View all photos") }
                    IconButton(::next, enabled = !closing) { Icon(Icons.Filled.ChevronRight, "Next story photo", tint = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun StoryPhotoImage(slide: StoryPhoto, modifier: Modifier) {
    val photo = slide.media
    GalleryImage(photo.imageRes, photo.contentUri, "Moment story photo", modifier, cornerRadius = 0.dp,
        contentScale = ContentScale.Crop, thumbnailSize = 1600, loadQuality = ImageLoadQuality.HighQuality,
        backgroundColor = Color.Black, fallbackImageUri = photo.previewUri, isVideo = photo.isVideo,
        cacheRevision = mediaThumbnailCacheRevision(photo), initialBitmap = slide.bitmap, animatedPlaceholder = false)
}
