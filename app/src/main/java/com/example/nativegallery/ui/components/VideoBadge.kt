package com.example.nativegallery.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nativegallery.model.MediaItem
import kotlin.math.ceil
import kotlin.math.roundToInt

internal val LocalShowVideoDurations = compositionLocalOf { true }

@Composable
internal fun gridVideoDurationLabel(item: MediaItem): String {
    return if (LocalShowVideoDurations.current) videoDurationLabel(item, rememberVideoDurationMillis(item)) else ""
}

/** Share font metrics, path and integer placement between cached rows and live tiles. */
internal class VideoBadgeStyle(density: Density, val rtl: Boolean) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = with(density) { 9.sp.toPx() }
    }
    val height = with(density) { maxOf(17.dp.toPx(), 4.dp.toPx() + 11.sp.toPx()).roundToInt() }
    private val baseline = (height - paint.ascent() - paint.descent()) / 2f
    private val radius = with(density) { CornerRadius(8.dp.toPx()) }
    private val unit = density.density

    inner class Badge(val label: String) {
        val width = ceil(if (label.isBlank()) 23f * unit else 25f * unit + paint.measureText(label))
        private val background = Path().apply {
            addRoundRect(RoundRect(0f, 0f, width, height.toFloat(),
                topLeftCornerRadius = if (rtl) radius else CornerRadius.Zero,
                topRightCornerRadius = if (rtl) CornerRadius.Zero else radius))
        }
        private val arrow = Path().apply {
            val x = if (rtl) width - 11.5f * unit else 11.5f * unit
            moveTo(x - 2f * unit, height / 2f - 4f * unit)
            lineTo(x + 4f * unit, height / 2f)
            lineTo(x - 2f * unit, height / 2f + 4f * unit)
            close()
        }

        fun draw(scope: DrawScope) = with(scope) {
            drawPath(background, Color.Black.copy(alpha = .42f))
            drawPath(arrow, Color.White)
            drawContext.canvas.nativeCanvas.drawText(label, (if (rtl) 5f else 20f) * unit, baseline, paint)
        }
    }
}

@Composable
internal fun rememberVideoBadgeStyle(): VideoBadgeStyle {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(density, rtl) { VideoBadgeStyle(density, rtl) }
}

@Composable
fun VideoBadge(duration: String, modifier: Modifier = Modifier) {
    val style = rememberVideoBadgeStyle()
    val badge = remember(style, duration) { style.Badge(duration) }
    with(LocalDensity.current) {
        Canvas(modifier.size(badge.width.toDp(), style.height.toDp()).semantics {
            if (duration.isNotBlank()) text = AnnotatedString(duration)
        }) { badge.draw(this) }
    }
}
