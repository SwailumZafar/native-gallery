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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.GalleryTileShape
import kotlin.math.*

private class TileShapeAnimation(val weights: List<State<Float>>, val useOriginal: State<Boolean>)

private val LocalAlbumShape = compositionLocalOf<TileShapeAnimation?> { null }
private val LocalMediaShape = compositionLocalOf<TileShapeAnimation?> { null }

@Composable
internal fun GalleryTileShapes(album: GalleryTileShape, media: GalleryTileShape, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAlbumShape provides rememberTileShapeAnimation(album),
        LocalMediaShape provides rememberTileShapeAnimation(media),
        content = content
    )
}

@Composable
private fun rememberTileShapeAnimation(shape: GalleryTileShape): TileShapeAnimation {
    val transition = updateTransition(shape, label = "gallery tile shape")
    val weights = GalleryTileShape.entries.map { option ->
        transition.animateFloat(transitionSpec = { tween(300, easing = FastOutSlowInEasing) }, label = option.label) {
            if (it == option) 1f else 0f
        }
    }
    return remember(transition, weights) {
        val original = weights[GalleryTileShape.Original.ordinal]
        TileShapeAnimation(weights, derivedStateOf {
            transition.targetState == GalleryTileShape.Original && original.value == 1f
        })
    }
}

@Composable
internal fun Modifier.clipGalleryTile(radius: Dp, album: Boolean = false): Modifier {
    val animation = if (album) LocalAlbumShape.current else LocalMediaShape.current
    // The default media grid is rectangular. A separate layer per tile
    // adds work to the first layout and every fling on that path.
    if (animation == null || animation.useOriginal.value) {
        return if (radius > 0.dp) clip(RoundedCornerShape(radius)) else this
    }
    return graphicsLayer {
        shape = TileOutline(animation.weights.map { it.value }, radius)
        clip = true
    }
}

@Composable
internal fun Modifier.albumShapeLabelBackground(): Modifier {
    val weights = LocalAlbumShape.current?.weights ?: return this
    return drawBehind {
        val styled = 1f - weights[GalleryTileShape.Original.ordinal].value - weights[GalleryTileShape.Square.ordinal].value
        if (styled > 0f) {
            val radius = 10.dp.toPx()
            drawRoundRect(Color.Black.copy(alpha = 0.60f * styled.coerceIn(0f, 1f)), cornerRadius = CornerRadius(radius))
        }
    }
}

internal fun galleryTilePreview(option: GalleryTileShape, radius: Dp): Shape =
    TileOutline(GalleryTileShape.entries.map { if (it == option) 1f else 0f }, radius)

@Composable
internal fun mediaTileOutline(): () -> Shape? {
    val weights = LocalMediaShape.current?.weights
    return {
        weights?.takeUnless { it[GalleryTileShape.Original.ordinal].value == 1f }
            ?.let { TileOutline(it.map { weight -> weight.value }, 0.dp) }
    }
}

@Composable
internal fun galleryTransitionTileShape(album: Boolean): (Rect, Dp, Float) -> Shape? {
    val states = (if (album) LocalAlbumShape.current else LocalMediaShape.current)?.weights
    return { bounds, radius, fraction ->
        val amount = fraction.coerceIn(0f, 1f)
        if (states == null || amount <= 0f || states[GalleryTileShape.Original.ordinal].value == 1f) null else {
            val weights = states.mapIndexed { index, state ->
                state.value * amount + if (index == GalleryTileShape.Original.ordinal) (1f - amount) else 0f
            }
            TileOutline(weights, radius, bounds)
        }
    }
}

private data class TileOutline(val weights: List<Float>, val originalRadius: Dp, val bounds: Rect? = null) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val frame = bounds ?: Rect(Offset.Zero, size)
        val half = Offset(frame.width / 2f, frame.height / 2f)
        val minHalf = min(half.x, half.y)
        if (minHalf <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        val original = with(density) { originalRadius.toPx() }.coerceIn(0f, minHalf)
        // Use the renderer's simple clips at rest. Only morphing needs a
        // sampled path, including the intermediate cover during navigation.
        val settled = weights.indexOf(1f)
        if (settled >= 0) {
            return when (GalleryTileShape.entries[settled]) {
                GalleryTileShape.Original -> roundedTileOutline(frame, original)
                GalleryTileShape.Square -> Outline.Rectangle(frame)
                GalleryTileShape.Rounded -> roundedTileOutline(frame, minHalf * .38f)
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
                    GalleryTileShape.Original -> direction * roundedDistance(x, y, half, square, original)
                    GalleryTileShape.Square -> direction * square
                    GalleryTileShape.Rounded -> direction * roundedDistance(x, y, half, square, minHalf * 0.38f)
                    GalleryTileShape.Circle -> direction * minHalf
                    GalleryTileShape.Octagon -> octagonPoints[index].let { vertex ->
                        Offset(vertex.x * half.x, vertex.y * half.y)
                    }
                }
                point += edge * weights[option.ordinal]
            }
            val position = frame.center + point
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
