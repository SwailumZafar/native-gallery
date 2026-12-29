package com.example.nativegallery.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Holds the drawn card, including its gradient/labels, without copying a full-size bitmap. */
internal class AlbumTransitionSource<Layer : Any>(val layer: Layer) {
    var available by mutableStateOf(false)
    // Keep drawing the existing tile until the moving cover actually leaves it.
    // Read in the draw pass so only the endpoints invalidate the source.
    var atTile by mutableStateOf<State<Boolean>?>(null)
    var size = IntSize.Zero
    var coordinates: LayoutCoordinates? = null
    val boundsInWindow: Rect
        get() = coordinates?.takeIf { it.isAttached }?.albumBoundsInWindow() ?: Rect.Zero
    var cornerRadiusDp: Float? = null
}

internal class AlbumTransitionSources<Layer : Any> {
    private val sources = mutableMapOf<String, AlbumTransitionSource<Layer>>()

    fun get(albumId: String): AlbumTransitionSource<Layer>? = sources[albumId]?.takeIf { it.available }
    fun record(albumId: String, source: AlbumTransitionSource<Layer>) { sources[albumId] = source }
    fun remove(albumId: String, source: AlbumTransitionSource<Layer>) {
        source.available = false
        if (sources[albumId] === source) sources.remove(albumId)
    }
}

internal val LocalAlbumTransitionSources = staticCompositionLocalOf<AlbumTransitionSources<GraphicsLayer>?> { null }

@Composable
internal fun Modifier.albumTransitionSource(
    albumId: String,
    activeAlbumId: State<String?>?,
    contentKey: Any? = null,
    cornerRadiusDp: Float? = null
): Modifier {
    val movingBounds = albumLayoutSharedBounds(albumId, cornerRadiusDp)
    val sources = LocalAlbumTransitionSources.current ?: return movingBounds
    val layer = rememberGraphicsLayer()
    val source = remember(layer, contentKey) { AlbumTransitionSource(layer) }
    // The active ID changes twice per visit. A sibling that remains visible
    // should keep its display list instead of recording the entire grid again.
    val moving by remember(albumId, activeAlbumId) {
        derivedStateOf(structuralEqualityPolicy()) { activeAlbumId?.value == albumId }
    }
    source.cornerRadiusDp = cornerRadiusDp
    DisposableEffect(sources, albumId, source) {
        onDispose { sources.remove(albumId, source) }
    }
    return movingBounds.onGloballyPositioned { source.coordinates = it }.drawWithContent {
        val hidden = moving
        if (!hidden || !source.available) {
            layer.record { this@drawWithContent.drawContent() }
            source.size = IntSize(size.width.roundToInt(), size.height.roundToInt())
            source.available = true
            sources.record(albumId, source)
        }
        if (!hidden || source.atTile?.value == true) drawLayer(layer)
    }
}
