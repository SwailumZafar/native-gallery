package com.example.nativegallery.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.IntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import androidx.compose.runtime.toMutableStateList
import com.example.nativegallery.ui.components.loadAlbumEntryThumbnail
import com.example.nativegallery.ui.components.gridPreviewSize
import com.example.nativegallery.ui.components.readOpeningVideoDurationMillis
import com.example.nativegallery.ui.components.rememberVideoBadgeStyle
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.components.knownVideoDurationMillis
import com.example.nativegallery.ui.components.videoDurationLabel
import com.example.nativegallery.ui.components.LocalShowVideoDurations
import com.example.nativegallery.ui.components.mediaTileOutline
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One clock per page instead of one frame waiter per pending row. Only
 * sample the viewport after the cover lands so scrolling stays independent. */
@Composable
internal fun rememberAlbumRowActivation(deferred: Boolean, visibleRows: () -> IntRange): IntState {
    val through = remember { mutableIntStateOf(if (deferred) -1 else Int.MAX_VALUE) }
    if (!deferred) LaunchedEffect(Unit) {
        if (through.intValue == Int.MAX_VALUE) return@LaunchedEffect
        val rows = visibleRows()
        val last = minOf(rows.last, rows.first + 15)
        for (row in maxOf(rows.first, through.intValue + 1)..last) {
            withFrameNanos { }
            if (row < last) through.intValue = row
        }
        through.intValue = Int.MAX_VALUE
    }
    return through
}

@Composable
internal fun rememberAlbumRowInteractive(through: IntState, row: Int): State<Boolean> =
    remember(through, row) {
        derivedStateOf(structuralEqualityPolicy()) { row <= through.intValue }
    }

/** Batched poster reads and the same badges as the live grid, without per-tile image loaders. */
@Composable
internal fun AlbumOpeningRow(mediaItems: List<MediaItem>, columns: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val cacheUris = remember(mediaItems) { mediaItems.map(::mediaThumbnailCacheUri) }
    val images = remember(mediaItems, cacheUris) {
        cacheUris.mapIndexed { index, uri ->
            uri?.let { ThumbnailMemoryCache.getNearest(it, gridPreviewSize(mediaItems[index], it)) }
                ?.takeUnless { it.isRecycled }?.asImageBitmap()
        }.toMutableStateList()
    }
    val missing = remember(mediaItems, cacheUris) { images.indices.filter { images[it] == null && cacheUris[it] != null } }
    if (missing.isNotEmpty()) LaunchedEffect(mediaItems, cacheUris) {
        // Publish each tile as soon as it is ready. The shared disk reader bounds concurrency.
        for (index in missing) {
            val item = mediaItems[index]
            launch {
                val bitmap = loadAlbumEntryThumbnail(context, item) ?: return@launch
                images[index] = bitmap.asImageBitmap()
            }
        }
    }
    val placeholder = MaterialTheme.colorScheme.surfaceVariant
    // One canvas per opening row. Laying out two dozen separate text nodes on
    // the first moving frame stalls the spring, even when every poster is in RAM.
    val style = rememberVideoBadgeStyle()
    val showDurations = LocalShowVideoDurations.current
    val tileOutline = mediaTileOutline()
    val badges = remember(mediaItems, style, showDurations) {
        mediaItems.map { item ->
            if (!item.isVideo || item.contentUri == null) null
            else style.Badge(if (showDurations) videoDurationLabel(item, knownVideoDurationMillis(item)) else "")
        }.toMutableStateList()
    }
    val unknown = remember(badges) { badges.indices.filter { badges[it]?.label?.isEmpty() == true } }
    if (showDurations && unknown.isNotEmpty()) LaunchedEffect(mediaItems, style) {
        val saved = withContext(Dispatchers.IO) {
            unknown.mapNotNull { index ->
                val item = mediaItems[index]
                val millis = readOpeningVideoDurationMillis(context, item) ?: return@mapNotNull null
                index to videoDurationLabel(item, millis)
            }
        }
        for ((index, label) in saved) badges[index] = style.Badge(label)
    }
    Canvas(modifier.semantics {
        val labels = badges.mapNotNull { it?.label }.filter { it.isNotEmpty() }
        if (labels.isNotEmpty()) text = AnnotatedString(labels.joinToString(", "))
    }.layout { measurable, constraints ->
        val spacing = 1.dp.roundToPx()
        val available = constraints.maxWidth - spacing * (columns - 1)
        val cell = ((available + columns - 1) / columns).coerceAtLeast(1)
        val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, cell))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }) {
        // Match Row.weight's pixel distribution, including its tallest square.
        // Otherwise upgrading a cached row shifts every following row by a pixel.
        val spacing = 1.dp.roundToPx()
        val available = size.width.roundToInt() - spacing * (columns - 1)
        val base = (available.toFloat() / columns).roundToInt()
        val remainder = available - base * columns
        val shape = tileOutline()
        val paths = mutableMapOf<Int, Path?>()
        images.forEachIndexed { index, image ->
            val start = (base + spacing) * index + minOf(index, abs(remainder)) * remainder.sign
            val cell = base + if (index < abs(remainder)) remainder.sign else 0
            val left = if (style.rtl) size.width.roundToInt() - start - cell else start
            translate(left.toFloat(), 0f) {
                val edge = cell.toFloat()
                val clip = if (shape == null) null else paths.getOrPut(cell) {
                    when (val outline = shape.createOutline(Size(edge, edge), layoutDirection, this)) {
                        is Outline.Generic -> outline.path
                        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
                        is Outline.Rectangle -> null
                    }
                }
                fun drawTile() {
                    if (image == null) drawRect(placeholder, size = Size(edge, edge)) else {
                        val scale = edge / minOf(image.width, image.height)
                        val width = (image.width * scale).roundToInt()
                        val height = (image.height * scale).roundToInt()
                        drawImage(image, dstOffset = IntOffset((cell - width) / 2, (cell - height) / 2),
                            dstSize = IntSize(width, height), filterQuality = FilterQuality.Medium)
                    }
                }
                if (clip == null) clipRect(0f, 0f, edge, edge) { drawTile() }
                else clipPath(clip) { drawTile() }
            }
            badges.getOrNull(index)?.let { badge ->
                translate(if (style.rtl) left + cell - badge.width else left.toFloat(), (cell - style.height).toFloat()) {
                    badge.draw(this)
                }
            }
        }
    }
}
