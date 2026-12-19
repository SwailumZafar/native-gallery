package com.example.nativegallery.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import com.example.nativegallery.data.GalleryRefreshStyle
import kotlin.math.*

/** Draw-only clock: pulling follows the finger; release and completion ease into that pose. */
@Composable
internal fun RefreshArtwork(
    style: GalleryRefreshStyle,
    pull: () -> Float,
    phase: RefreshPhase,
    modifier: Modifier = Modifier
) {
    val motion = remember(style) { RefreshArtworkMotion() }
    val turn = if (phase == RefreshPhase.Refreshing) {
        rememberInfiniteTransition(label = "refresh cycle").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "refresh rotation")
    } else remember { mutableFloatStateOf(0f) }
    val release by animateFloatAsState(if (phase != RefreshPhase.Idle) 1f else 0f,
        if (phase == RefreshPhase.Idle) snap() else tween(560, easing = LinearEasing), label = "refresh release")
    val finish by animateFloatAsState(if (phase == RefreshPhase.Success || phase == RefreshPhase.Failed) 1f else 0f,
        if (phase == RefreshPhase.Idle) snap() else tween(360, easing = FastOutSlowInEasing), label = "refresh completion")
    val flip by animateFloatAsState(if (phase != RefreshPhase.Idle || pull() >= 1f) 180f else 0f,
        spring(.78f, 260f), label = "refresh arrow flip")
    // Settling the fill avoids a discontinuity when Material returns an over-pull to its threshold.
    val settledPull by animateFloatAsState(if (phase == RefreshPhase.Idle) pull().coerceIn(0f, 1.35f) else 1f,
        spring(.84f, 1000f), label = "refresh fill")
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val error = MaterialTheme.colorScheme.error
    Canvas(modifier.testTag("refresh-art-${style.name}")) {
        val unit = size.minDimension / 64f
        scale(unit, pivot = Offset.Zero) {
            val p = settledPull.coerceIn(0f, 1.35f)
            motion.update(phase, p, turn.value)
            val center = Offset(32f, 32f)
            val tau = 2f * PI.toFloat()
            val angle = motion.cycle * tau
            fun ease(value: Float): Float {
                val x = value.coerceIn(0f, 1f)
                return x * x * (3f - 2f * x)
            }
            val blend = ease(release * 2.2f)
            val opacity = 1f - ease(finish * 1.45f)
            val line = Stroke(4.3f, cap = StrokeCap.Round)
            fun segment(from: Offset, to: Offset, color: Color, width: Float = 4.3f) =
                drawLine(color, from, to, width, StrokeCap.Round)
            scale(1f - finish * .24f, pivot = center) {
                when (style) {
                    GalleryRefreshStyle.SyncSpin -> rotate(motion.rotation, center) {
                        // End both arcs exactly on their tangent-aligned chevrons.
                        repeat(2) { i ->
                            rotate(180f * i, center) {
                                val ink = (if (i == 0) primary else secondary).copy(alpha = opacity)
                                val span = 85f + 45f * p.coerceAtMost(1f) + 9f * blend * sin(angle)
                                drawArc(ink, -span, span, false, Offset(13f, 13f), Size(38f, 38f), style = line)
                                segment(Offset(44f, 26f), Offset(51f, 33f), ink)
                                segment(Offset(58f, 26f), Offset(51f, 33f), ink)
                            }
                        }
                    }
                    GalleryRefreshStyle.BalloonPop -> {
                        val burst = ease((release - .19f) / .42f)
                        val inflate = .42f + .58f * p.coerceAtMost(1f) + .14f * ease(release * 5f)
                        val body = primary.copy(alpha = opacity * (1f - ease(burst * 2.6f)))
                        scale(inflate, Offset(32f, 46f)) {
                            val string = Path().apply {
                                moveTo(32f, 44f)
                                cubicTo(21f, 50f, 43f, 52f, 30f, 60f)
                            }
                            drawPath(string, body, style = Stroke(2.3f, cap = StrokeCap.Round))
                            drawOval(body, Offset(17f, 8f), Size(30f, 36f))
                            segment(Offset(30f, 45f), Offset(34f, 45f), body, 3f)
                            drawArc(Color.White.copy(alpha = body.alpha * .73f), 195f, 53f, false,
                                Offset(22f, 14f), Size(20f, 24f), style = Stroke(3.2f, cap = StrokeCap.Round))
                        }
                        // A single burst settles into orbit, even on a long library scan.
                        repeat(10) { i ->
                            val a = tau * i / 10f + motion.rotation * PI.toFloat() / 180f
                            val radius = burst * (16f + 5f * sin(i * 2f + angle)) + 8f * sin(PI.toFloat() * burst)
                            val delta = Offset(cos(a), sin(a))
                            val pos = center + delta * radius
                            val ink = when (i % 3) { 0 -> secondary; 1 -> Color(0xFFE59028); else -> primary }
                            val half = delta * (1.6f + 1.1f * cos(a + angle))
                            segment(pos - half, pos + half, ink.copy(alpha = opacity * ease(burst * 3f)), 3.8f)
                        }
                    }
                    GalleryRefreshStyle.BouncingDots -> repeat(3) { i ->
                        val wave = sin(angle * 2f - i * 1.18f)
                        val lift = blend * wave
                        val x = 32f + (i - 1) * (24f - p.coerceAtMost(1f) * 9f)
                        val y = 32f - lift * 10f
                        val dot = androidx.compose.ui.graphics.lerp(primary, secondary, (lift + 1f) * .5f)
                        scale(1f - lift * .11f, 1f + lift * .13f, Offset(x, y)) {
                            drawCircle(dot.copy(alpha = opacity), 5.3f + lift * .65f, Offset(x, y))
                        }
                    }
                    GalleryRefreshStyle.ArrowFlip -> {
                        rotate(flip + blend * 45f, center) {
                            val ink = primary.copy(alpha = opacity * (1f - blend))
                            segment(Offset(32f, 13f), Offset(32f, 50f), ink)
                            segment(Offset(19f, 37f), Offset(32f, 50f), ink)
                            segment(Offset(45f, 37f), Offset(32f, 50f), ink)
                        }
                        drawArc(primary.copy(alpha = opacity * blend), motion.rotation * 2f,
                            175f + 93f * sin(angle), false, Offset(14f, 14f), Size(36f, 36f), style = line)
                    }
                }
            }
            val reveal = ease((finish - .12f) / .88f)
            if (reveal > 0f) {
                val failed = phase == RefreshPhase.Failed
                val ink = (if (failed) error else primary).copy(alpha = ease(reveal * 3f))
                fun trace(from: Offset, to: Offset, progress: Float) {
                    if (progress > 0f) segment(from, from + (to - from) * progress.coerceAtMost(1f), ink, 5f)
                }
                scale(.9f + .1f * reveal + .14f * sin(reveal * PI.toFloat()), center) {
                    if (failed) {
                        trace(Offset(20f, 20f), Offset(44f, 44f), reveal * 2)
                        trace(Offset(44f, 20f), Offset(20f, 44f), reveal * 2 - 1)
                    } else {
                        trace(Offset(14f, 32f), Offset(26f, 44f), reveal / .34f)
                        trace(Offset(26f, 44f), Offset(51f, 19f), (reveal - .34f) / .66f)
                    }
                }
            }
        }
    }
}
