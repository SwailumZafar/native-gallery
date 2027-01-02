package com.example.nativegallery.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.GalleryTileShape
import kotlin.math.*

private class TileShapeAnimation(val weights: List<State<Float>>, val atDefault: State<Boolean>)

private val LocalAlbumShape = compositionLocalOf<TileShapeAnimation?> { null }
private val LocalMediaShape = compositionLocalOf<TileShapeAnimation?> { null }

@Composable
internal fun GalleryTileShapes(album: GalleryTileShape, media: GalleryTileShape, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAlbumShape provides rememberTileShapeAnimation(album, GalleryTileShape.Rounded),
        LocalMediaShape provides rememberTileShapeAnimation(media, GalleryTileShape.Square),
        content = content
    )
}

@Composable
private fun rememberTileShapeAnimation(shape: GalleryTileShape, default: GalleryTileShape): TileShapeAnimation {
    val transition = updateTransition(shape, label = "gallery tile shape")
    val weights = GalleryTileShape.entries.map { option ->
        transition.animateFloat(transitionSpec = { tween(300, easing = FastOutSlowInEasing) }, label = option.label) {
            if (it == option) 1f else 0f
        }
    }
    return remember(transition, weights, default) {
        TileShapeAnimation(weights, derivedStateOf {
            transition.targetState == default && weights[default.ordinal].value == 1f
        })
    }
}

@Composable
internal fun Modifier.clipGalleryTile(radius: Dp, album: Boolean = false): Modifier {
    val animation = if (album) LocalAlbumShape.current else LocalMediaShape.current
    // The default media grid is rectangular. A separate layer per tile
    // adds work to the first layout and every fling on that path.
    if (animation == null || (album && animation.atDefault.value)) {
        return if (radius > 0.dp) clip(RoundedCornerShape(radius)) else this
    }
    if (animation.atDefault.value) return this
    val outline = remember(animation, radius, album) {
        derivedStateOf { TileOutline(animation.weights.map { it.value }, radius, album) }
    }
    return graphicsLayer {
        shape = outline.value
        clip = true
    }
}

@Composable
internal fun Modifier.albumCoverCaptionInsets(): Modifier {
    val weights = LocalAlbumShape.current?.weights
    return layout { measurable, constraints ->
        val circle = weights?.get(GalleryTileShape.Circle.ordinal)?.value ?: 0f
        val octagon = weights?.get(GalleryTileShape.Octagon.ordinal)?.value ?: 0f
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val diameter = min(width, height)
        val side = (12.dp.toPx() + circle * ((width - diameter) / 2f + diameter * .15f) +
            octagon * width * .16f).roundToInt().coerceAtMost(width / 2)
        val bottom = (11.dp.toPx() + circle * ((height - diameter) / 2f + diameter * .18f) +
            octagon * height * .12f).roundToInt().coerceAtMost(height)
        val caption = measurable.measure(Constraints(maxWidth = width - side * 2, maxHeight = height - bottom))
        layout(width, height) { caption.placeRelative(side, height - bottom - caption.height) }
    }
}

internal fun galleryTilePreview(option: GalleryTileShape, radius: Dp, album: Boolean): Shape =
    TileOutline(GalleryTileShape.entries.map { if (it == option) 1f else 0f }, radius, album)

@Composable
internal fun mediaTileOutline(): () -> Shape? {
    val weights = LocalMediaShape.current?.weights
    return {
        weights?.takeUnless { it[GalleryTileShape.Square.ordinal].value == 1f }
            ?.let { TileOutline(it.map { weight -> weight.value }, 0.dp, album = false) }
    }
}

@Composable
internal fun galleryTransitionTileShape(album: Boolean): (Rect, Dp, Float) -> Shape? {
    val states = (if (album) LocalAlbumShape.current else LocalMediaShape.current)?.weights
    return { bounds, radius, fraction ->
        val amount = fraction.coerceIn(0f, 1f)
        val default = if (album) GalleryTileShape.Rounded else GalleryTileShape.Square
        if (states == null || amount <= 0f || states[default.ordinal].value == 1f) null else {
            TileOutline(states.map { it.value }, radius, album, bounds, amount)
        }
    }
}

private data class TileOutline(
    val weights: List<Float>,
    val originalRadius: Dp,
    val album: Boolean,
    val bounds: Rect? = null,
    val tileFraction: Float = 1f
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val frame = bounds ?: Rect(Offset.Zero, size)
        val half = Offset(frame.width / 2f, frame.height / 2f)
        val minHalf = min(half.x, half.y)
        if (minHalf <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        val original = with(density) { originalRadius.toPx() }.coerceIn(0f, minHalf)
        val rounded = if (album) original else minHalf * .38f
        // Use the renderer's simple clips at rest. Only morphing needs a
        // sampled path, including the intermediate cover during navigation.
        val settled = weights.indexOf(1f)
        if (settled >= 0 && tileFraction == 1f) {
            return when (GalleryTileShape.entries[settled]) {
                GalleryTileShape.Square -> Outline.Rectangle(frame)
                GalleryTileShape.Rounded -> roundedTileOutline(frame, rounded)
                GalleryTileShape.Circle -> {
                    val center = frame.center
                    val circle = Rect(center.x - minHalf, center.y - minHalf, center.x + minHalf, center.y + minHalf)
                    roundedTileOutline(circle, minHalf)
                }
                GalleryTileShape.Octagon -> Outline.Generic(Path().apply {
                    val x = half.x * .44f
                    val y = half.y * .44f
                    moveTo(frame.center.x - x, frame.top)
                    lineTo(frame.center.x + x, frame.top)
                    lineTo(frame.right, frame.center.y - y)
                    lineTo(frame.right, frame.center.y + y)
                    lineTo(frame.center.x + x, frame.bottom)
                    lineTo(frame.center.x - x, frame.bottom)
                    lineTo(frame.left, frame.center.y + y)
                    lineTo(frame.left, frame.center.y - y)
                    close()
                })
            }
        }
        val active = GalleryTileShape.entries.filter { weights[it.ordinal] > 0f }
        val path = Path()
        directions.forEachIndexed { index, direction ->
            val x = abs(direction.x)
            val y = abs(direction.y)
            val square = min(half.x / x, half.y / y)
            var point = Offset.Zero
            active.forEach { option ->
                val edge = when (option) {
                    GalleryTileShape.Square -> direction * square
                    GalleryTileShape.Rounded -> direction * roundedDistance(x, y, half, square, rounded)
                    GalleryTileShape.Circle -> direction * minHalf
                    GalleryTileShape.Octagon -> octagonPoints[index].let { vertex ->
                        Offset(vertex.x * half.x, vertex.y * half.y)
                    }
                }
                point += edge * weights[option.ordinal]
            }
            val base = direction * roundedDistance(x, y, half, square, original)
            val position = frame.center + base * (1f - tileFraction) + point * tileFraction
            if (index == 0) path.moveTo(position.x, position.y) else path.lineTo(position.x, position.y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

private fun roundedTileOutline(frame: Rect, radius: Float): Outline =
    if (radius == 0f) Outline.Rectangle(frame) else Outline.Rounded(RoundRect(frame, CornerRadius(radius)))

private fun roundedDistance(x: Float, y: Float, half: Offset, square: Float, radius: Float): Float {
    val corner = Offset(half.x - radius, half.y - radius)
    if (x * square <= corner.x || y * square <= corner.y) return square
    val along = corner.x * x + corner.y * y
    val across = corner.x * y - corner.y * x
    return along + sqrt((radius * radius - across * across).coerceAtLeast(0f))
}

private val directions = List(96) { index ->
    val angle = index * PI / 48 - PI / 2
    Offset(cos(angle).toFloat(), sin(angle).toFloat())
}

private val octagonPoints = directions.map { direction ->
    val x = abs(direction.x)
    val y = abs(direction.y)
    direction * min(1f / max(x, y), 1.44f / (x + y))
}
