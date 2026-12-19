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
                    GalleryRefreshStyle.BalloonPop -> drawBalloonPop(
                        p, motion.elapsedCycles, primary, secondary, opacity
                    )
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

/** The knot anchors inflation. The skin splits at its widest point and the pieces tumble down. */
private fun DrawScope.drawBalloonPop(pull: Float, time: Float, primary: Color, secondary: Color, opacity: Float) {
    fun smooth(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
    val pi = PI.toFloat()
    val tension = smooth(time / .16f)
    val split = smooth((time - .155f) / .075f)
    val inflate = .44f + .56f * pull.coerceAtMost(1f) + .10f * tension
    val origin = Offset(32f, 27f - 1.7f * tension)
    val body = primary.copy(alpha = opacity * (1f - split))
    if (split < 1f) {
        scale(inflate * (1f + .12f * split), inflate * (1f - .035f * tension), Offset(32f, 44f)) {
            val skin = Path().apply {
                moveTo(32f, 44f)
                cubicTo(24f, 44f, 15f, 32f, 15f, 22f)
                cubicTo(15f, 1f, 49f, 1f, 49f, 22f)
                cubicTo(49f, 32f, 40f, 44f, 32f, 44f)
                close()
            }
            drawPath(skin, body)
            drawArc(Color.White.copy(alpha = body.alpha * .75f), 190f, 61f, false,
                Offset(21f, 13f), Size(22f, 23f), style = Stroke(3.3f, cap = StrokeCap.Round))
        }
    }
    val snap = smooth((time - .16f) / .24f)
    if (snap < 1f) {
        translate(0f, 11f * snap) {
            val ink = primary.copy(alpha = opacity * (1f - snap))
            val string = Path().apply {
                moveTo(32f, 45f)
                cubicTo(22f + tension * 7f, 49f, 43f - tension * 8f, 54f, 30f, 60f)
            }
            drawPath(string, ink, style = Stroke(2.1f, cap = StrokeCap.Round))
            drawLine(ink, Offset(30f, 45f), Offset(34f, 45f), 3.6f, StrokeCap.Round)
        }
    }
    if (time <= .155f) return

    // A short pressure flash traces the same outline as the balloon, then dissipates.
    val flash = smooth((time - .155f) / .18f)
    if (flash < 1f) drawCircle(primary.copy(alpha = .65f * opacity * sin(pi * flash)),
        17f + 11f * flash, origin, style = Stroke(2.5f * (1f - flash)))

    repeat(12) { i ->
        val a = i * pi / 6f + .12f
        val age = (time - .155f - (i % 3) * .011f).coerceAtLeast(0f)
        val spread = 1f - (1f - (age / .29f).coerceAtMost(1f)).pow(3)
        val radius = 13f + spread * (9f + 4f * sin(4f * i))
        val tumble = 12f * age + i * 2.4f
        val x = origin.x + cos(a) * radius + 3f * spread * sin(tumble)
        val y = origin.y + sin(a) * radius * .78f - 15f * age + (62f + 9f * (i % 4)) * age * age
        val tint = when (i % 4) {
            0, 3 -> primary
            1 -> secondary
            else -> Color(0xFFEA982C)
        }
        fun fleck(position: Offset, rotation: Float, alpha: Float) {
            if (alpha <= 0f) return
            val direction = Offset(cos(rotation), sin(rotation)) * (2.1f + .8f * sin(rotation))
            drawLine(tint.copy(alpha = opacity * alpha), position - direction, position + direction,
                2.1f + 1.4f * abs(cos(rotation)), StrokeCap.Round)
        }
        fleck(Offset(x, y), a + tumble, smooth(age / .065f) * smooth((62f - y) / 13f))

        // If scanning takes longer, lighter pieces keep drifting through the same space.
        val drift = time - .65f - (i * 7 % 12) * .064f
        if (drift > 0f) {
            val fall = (drift / .85f) % 1f
            val spin = i + fall * 4f * pi
            fleck(Offset(11f + i * 3.8f + 4f * sin(spin), 5f + 53f * fall), spin,
                .9f * smooth(fall / .22f) * smooth((1f - fall) / .24f))
        }
    }
}
