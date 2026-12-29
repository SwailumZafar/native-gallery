package com.example.nativegallery.ui

import androidx.compose.foundation.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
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
import com.example.nativegallery.ui.components.ImageLoadQuality
import com.example.nativegallery.ui.components.loadPersistedThumbnail
import com.example.nativegallery.ui.components.mediaThumbnailCacheRevision
import com.example.nativegallery.ui.components.mediaThumbnailIsVideo
import com.example.nativegallery.ui.components.mediaThumbnailCacheUri
import com.example.nativegallery.ui.components.knownVideoDurationMillis
import com.example.nativegallery.ui.components.videoDurationLabel
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/** Keep mounted rows alive; install their handlers/decoders one row per frame after motion. */
@Composable
internal fun rememberAlbumRowInteractive(deferred: Boolean, row: Int, firstVisibleRow: () -> Int): State<Boolean> {
    val interactive = remember { mutableStateOf(!deferred) }
    // Once mounted, a row stays interactive. Closing the album should not start a
    // no-op coroutine for every visible row at the same time the hero is captured.
    if (!deferred && !interactive.value) {
        LaunchedEffect(row) {
            // Sample only when activating. Reading the index during composition subscribes
            // every mounted row to every row crossed during a fast fling.
            repeat((row - firstVisibleRow()).coerceIn(0, 15) + 1) { withFrameNanos { } }
            interactive.value = true
        }
    }
    return interactive
}

/** Batched poster reads and the same badges as the live grid, without per-tile image loaders. */
@Composable
internal fun AlbumOpeningRow(mediaItems: List<MediaItem>, columns: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val cacheUris = remember(mediaItems) { mediaItems.map(::mediaThumbnailCacheUri) }
    val images = remember(cacheUris) {
        cacheUris.map { uri ->
            uri?.let { ThumbnailMemoryCache.getNearest(it, 384) }?.takeUnless { it.isRecycled }?.asImageBitmap()
        }.toMutableStateList()
    }
    val missing = remember(cacheUris) { images.indices.filter { images[it] == null && cacheUris[it] != null } }
    if (missing.isNotEmpty()) LaunchedEffect(cacheUris) {
        // Publish each tile as soon as it is ready. The shared disk reader bounds concurrency.
        for (index in missing) {
            val item = mediaItems[index]
            val uri = item.contentUri ?: continue
            launch {
                val bitmap = loadPersistedThumbnail(context, uri, 384, ImageLoadQuality.Thumbnail,
                    mediaThumbnailIsVideo(item), mediaThumbnailCacheRevision(item)) ?: return@launch
                images[index] = bitmap.asImageBitmap()
            }
        }
    }
    val placeholder = MaterialTheme.colorScheme.surfaceVariant
    // One canvas per opening row. Laying out two dozen separate text nodes on
    // the first moving frame stalls the spring, even when every poster is in RAM.
    val density = LocalDensity.current
    val badges = remember(mediaItems, density) {
        if (mediaItems.none { it.isVideo && it.contentUri != null }) emptyList() else with(density) {
            // Paint, font metrics and the play triangle are identical throughout a row.
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 9.sp.toPx()
            }
            val height = maxOf(17.dp.toPx(), 4.dp.toPx() + 11.sp.toPx())
            val baseline = (height - paint.ascent() - paint.descent()) / 2
            val arrow = Path().apply {
                moveTo(9.5.dp.toPx(), height / 2 - 4.dp.toPx())
                lineTo(15.5.dp.toPx(), height / 2)
                lineTo(9.5.dp.toPx(), height / 2 + 4.dp.toPx())
                close()
            }
            mediaItems.map { item ->
                if (!item.isVideo || item.contentUri == null) return@map null
                val label = videoDurationLabel(item, knownVideoDurationMillis(item))
                val width = if (label.isEmpty()) 23.dp.toPx() else 25.dp.toPx() + paint.measureText(label)
                val background = Path().apply {
                    addRoundRect(RoundRect(0f, 0f, width, height, topRightCornerRadius = CornerRadius(8.dp.toPx())))
                }
                OpeningBadge(label, paint, background, arrow, height, baseline)
            }
        }
    }
    val labels = remember(badges) { badges.mapNotNull { it?.label }.filter { it.isNotEmpty() } }
    Canvas(modifier.semantics {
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
        images.forEachIndexed { index, image ->
            val left = (base + spacing) * index + minOf(index, abs(remainder)) * remainder.sign
            val cell = base + if (index < abs(remainder)) remainder.sign else 0
            if (image == null) {
                drawRect(placeholder, Offset(left.toFloat(), 0f), Size(cell.toFloat(), cell.toFloat()))
            } else {
                val side = minOf(image.width, image.height)
                drawImage(
                    image = image,
                    srcOffset = IntOffset((image.width - side) / 2, (image.height - side) / 2),
                    srcSize = IntSize(side, side),
                    dstOffset = IntOffset(left, 0),
                    dstSize = IntSize(cell, cell),
                    filterQuality = FilterQuality.Low
                )
            }
            badges.getOrNull(index)?.let { badge ->
                translate(left.toFloat(), cell - badge.height) {
                    drawPath(badge.background, Color.Black.copy(alpha = .42f))
                    drawPath(badge.arrow, Color.White)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(badge.label, 20.dp.toPx(), badge.baseline, badge.paint)
                    }
                }
            }
        }
    }
}

private class OpeningBadge(
    val label: String, val paint: Paint, val background: Path, val arrow: Path,
    val height: Float, val baseline: Float
)
