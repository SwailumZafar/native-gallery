package com.example.nativegallery.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
        tween(460, easing = FastOutSlowInEasing), label = "refresh release")
    val finish by animateFloatAsState(if (phase == RefreshPhase.Success || phase == RefreshPhase.Failed) 1f else 0f,
        tween(300, easing = FastOutSlowInEasing), label = "refresh completion")
    val flip by animateFloatAsState(if (phase != RefreshPhase.Idle || pull() >= 1f) 180f else 0f,
        spring(.78f, 260f), label = "refresh arrow flip")
    // Settling the fill avoids a discontinuity when Material returns an over-pull to its threshold.
    val settledPull by animateFloatAsState(if (phase == RefreshPhase.Idle) pull().coerceIn(0f, 1.35f) else 1f,
        spring(.9f, 480f), label = "refresh fill")
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val error = MaterialTheme.colorScheme.error
    Canvas(modifier.testTag("refresh-art-${style.name}")) {
        val unit = size.minDimension / 64f
        scale(unit, pivot = Offset.Zero) {
            val p = settledPull.coerceIn(0f, 1.35f)
            motion.update(phase, p, turn.value)
            val busy = phase != RefreshPhase.Idle
            val t = motion.cycle
            val r = release.coerceIn(0f, 1f)
            val done = finish.coerceIn(0f, 1f)
            val alpha = 1f - done
            val color = primary.copy(alpha = alpha)
            val accent = secondary.copy(alpha = alpha)
            val subtle = ink.copy(alpha = alpha * .55f)
            val warm = Color(0xFFF5B94B).copy(alpha = alpha)
            val tau = 2f * PI.toFloat()
            fun spinner(opacity: Float = 1f) = rotate(motion.rotation, Offset(32f, 32f)) {
                val c = color.copy(alpha = color.alpha * opacity)
                val angle = 330f * PI.toFloat() / 180f
                val tip = Offset(32f + cos(angle) * 17f, 32f + sin(angle) * 17f)
                val tangent = Offset(-sin(angle), cos(angle))
                val normal = Offset(cos(angle), sin(angle))
                drawArc(c, 50f, 280f, false, Offset(15f, 15f), Size(34f, 34f),
                    style = Stroke(2.7f, cap = StrokeCap.Round))
                drawLine(c, tip - tangent * 5f + normal * 3.5f, tip, 2.7f, StrokeCap.Round)
                drawLine(c, tip, tip - tangent * 5f - normal * 3.5f, 2.7f, StrokeCap.Round)
            }
            when (style) {
                GalleryRefreshStyle.SyncSpin -> spinner()
                GalleryRefreshStyle.RocketLaunch -> {
                    val bob = if (busy) sin(t * tau) * 1.5f * r else 0f
                    // The rocket lifts and recedes, remaining readable inside the safe strip.
                    translate(top = (1f - p.coerceAtMost(1f)) * 5f - r * 7f + bob) {
                        scale(1f - r * .18f, pivot = Offset(32f, 28f)) {
                            val flame = 3f + p.coerceAtMost(1f) * 8f + r * (4f + 3f * sin(t * tau * 3f))
                            drawPath(Path().apply {
                                moveTo(27f, 42f); quadraticTo(25f, 48f, 32f, 43f + flame)
                                quadraticTo(39f, 48f, 37f, 42f); close()
                            }, warm)
                            drawPath(Path().apply {
                                moveTo(25f, 32f); lineTo(18f, 43f); lineTo(27f, 40f)
                                lineTo(37f, 40f); lineTo(46f, 43f); lineTo(39f, 32f); close()
                            }, accent)
                            drawPath(Path().apply {
                                moveTo(32f, 12f); cubicTo(22f, 21f, 23f, 32f, 26f, 42f)
                                lineTo(38f, 42f); cubicTo(41f, 32f, 42f, 21f, 32f, 12f); close()
                            }, color)
                            drawCircle(Color.White.copy(alpha = alpha * .92f), 3.7f, Offset(32f, 27f))
                        }
                    }
                    if (busy) repeat(3) { i ->
                        val travel = (t * 2f + i / 3f) % 1f
                        val y = 44f + travel * 14f
                        drawLine(accent.copy(alpha = alpha * r * (1f - travel) * .65f),
                            Offset(24f + i * 8f, y), Offset(24f + i * 8f, y + 3f), 1.6f, StrokeCap.Round)
                    }
                }
                GalleryRefreshStyle.WaveFill -> {
                    val circle = Path().apply { addOval(Rect(14f, 14f, 50f, 50f)) }
                    val level = 49f - p.coerceAtMost(1f) * (29f - 4f * r)
                    clipPath(circle) {
                        repeat(2) { layer ->
                            drawPath(Path().apply {
                                moveTo(12f, 53f); lineTo(12f, level)
                                for (x in 12..52) lineTo(x.toFloat(), level + sin(x * .19f + t * tau + layer * 2f) * (2.5f + r))
                                lineTo(52f, 53f); close()
                            }, if (layer == 0) accent.copy(alpha = alpha * .35f) else color.copy(alpha = alpha * .8f))
                        }
                        if (busy) repeat(2) { i ->
                            val rise = (t + i * .5f) % 1f
                            drawCircle(Color.White.copy(alpha = alpha * r * sin(rise * PI.toFloat()) * .65f),
                                1.4f, Offset(25f + i * 14f, 47f - rise * 19f))
                        }
                    }
                    drawCircle(color.copy(alpha = alpha * .75f), 19f, Offset(32f, 32f), style = Stroke(1.8f))
                }
                GalleryRefreshStyle.PendantLamp -> {
                    val swing = sin(p.coerceAtMost(1f) * PI.toFloat()) * 14f * (1f - r) +
                        if (busy) sin(t * tau) * 9f * r else 0f
                    rotate(swing, Offset(32f, 5f)) {
                        val y = 15f + p.coerceAtMost(1f) * 8f
                        drawLine(subtle, Offset(32f, 5f), Offset(32f, y), 1.8f, StrokeCap.Round)
                        val glow = r * (.8f + .2f * sin(t * tau))
                        drawPath(Path().apply {
                            moveTo(24f, y + 12f); lineTo(15f, 57f)
                            quadraticTo(32f, 62f, 49f, 57f); lineTo(40f, y + 12f); close()
                        }, warm.copy(alpha = alpha * glow * .16f))
                        drawPath(Path().apply {
                            moveTo(27f, y); quadraticTo(32f, y - 2f, 37f, y)
                            lineTo(45f, y + 13f); quadraticTo(32f, y + 18f, 19f, y + 13f); close()
                        }, color)
                        drawOval(warm.copy(alpha = alpha * (.25f + glow * .75f)),
                            Offset(26f, y + 12f), Size(12f, 4f))
                    }
                }
                GalleryRefreshStyle.Sunrise -> {
                    clipRect(bottom = 47f) {
                        val sun = Offset(32f, 54f - p.coerceAtMost(1f) * 23f - r * 3f)
                        // A quarter turn wraps by two ray spacings, preserving the loop pose.
                        rotate(motion.rotation * .25f, sun) {
                            repeat(8) { i -> rotate(i * 45f, sun) {
                                drawLine(warm, sun + Offset(0f, -15f), sun + Offset(0f, -19f), 2.1f, StrokeCap.Round)
                            } }
                        }
                        drawCircle(warm, 10f + r * .5f * sin(t * tau), sun)
                    }
                    drawLine(subtle, Offset(13f, 49f), Offset(51f, 49f), 1.8f, StrokeCap.Round)
                }
                GalleryRefreshStyle.BalloonPop -> {
                    val radius = 6f + p.coerceAtMost(1f) * 10f
                    // The skin expands briefly before the particles take over the same silhouette.
                    val burst = (r / .65f).coerceIn(0f, 1f)
                    val skin = (1f - burst).pow(2)
                    val balloon = color.copy(alpha = alpha * skin)
                    drawOval(balloon, Offset(32f - radius - r * 2f, 27f - radius - r * 2f),
                        Size(radius * 2f + r * 4f, radius * 2.25f + r * 4f))
                    drawPath(Path().apply {
                        moveTo(32f, 27f + radius * 1.25f); cubicTo(24f, 47f, 39f, 49f, 30f, 58f)
                    }, subtle.copy(alpha = alpha * skin), style = Stroke(1.4f))
                    if (busy) repeat(10) { i ->
                        val angle = i * tau / 10f
                        val distance = radius * .55f + r * (12f + i % 3 * 2f)
                        val drift = sin(t * tau + i) * 2f * r
                        val point = Offset(32f + cos(angle) * distance + drift,
                            28f + sin(angle) * distance + r * r * 6f)
                        val c = when (i % 3) { 0 -> color; 1 -> accent; else -> warm }
                        rotate(i * 31f + t * 180f, point) {
                            drawRoundRect(c.copy(alpha = alpha * burst * .85f), point - Offset(1.2f, 2f),
                                Size(2.4f, 4f), CornerRadius(.7f))
                        }
                    }
                }
                GalleryRefreshStyle.BouncingDots -> repeat(3) { i ->
                    val spread = 22f - p.coerceAtMost(1f) * 10f
                    val bounce = if (busy) sin(t * tau - i * .8f) * 6f * r else 0f
                    drawCircle(if (i == 1) accent else color, 3.7f,
                        Offset(32f + (i - 1) * spread, 32f - bounce))
                }
                GalleryRefreshStyle.ElasticHeader -> repeat(3) { i ->
                    val tension = p.coerceAtMost(1f) * 10f * (1f - r) +
                        if (busy) sin(t * tau - i * .45f) * 7f * r else 0f
                    drawPath(Path().apply {
                        moveTo(14f, 21f + i * 10f)
                        cubicTo(24f, 21f + i * 10f + tension, 40f, 21f + i * 10f + tension, 50f, 21f + i * 10f)
                    }, if (i == 1) accent else color, style = Stroke(2.3f, cap = StrokeCap.Round))
                }
                GalleryRefreshStyle.GooDrop -> {
                    // The drop contracts into the spinner, rather than disappearing at a cutoff.
                    scale(1f - r * .45f, 1f - r * .4f, Offset(32f, 33f)) {
                        drawPath(Path().apply {
                            moveTo(32f, 12f - p * 3f)
                            cubicTo(28f, 25f, 18f, 33f, 20f, 43f + p * 3f)
                            cubicTo(24f, 55f, 42f, 55f, 44f, 43f + p * 3f)
                            cubicTo(46f, 33f, 36f, 25f, 32f, 12f - p * 3f); close()
                        }, color.copy(alpha = alpha * (1f - r)))
                    }
                    if (busy) spinner(r)
                }
                GalleryRefreshStyle.ArrowFlip -> {
                    if (busy) spinner(r)
                    rotate(flip, Offset(32f, 32f)) {
                        val c = color.copy(alpha = alpha * (1f - r))
                        drawLine(c, Offset(32f, 18f), Offset(32f, 44f), 2.7f, StrokeCap.Round)
                        drawLine(c, Offset(23f, 35f), Offset(32f, 44f), 2.7f, StrokeCap.Round)
                        drawLine(c, Offset(32f, 44f), Offset(41f, 35f), 2.7f, StrokeCap.Round)
                    }
                }
            }
            if (phase == RefreshPhase.Success && done > 0f) {
                val start = Offset(21f, 33f); val elbow = Offset(29f, 41f); val end = Offset(45f, 24f)
                val c = primary.copy(alpha = done)
                drawLine(c, start, androidx.compose.ui.geometry.lerp(start, elbow, (done * 2f).coerceAtMost(1f)), 3f, StrokeCap.Round)
                if (done > .5f) drawLine(c, elbow, androidx.compose.ui.geometry.lerp(elbow, end, (done - .5f) * 2f), 3f, StrokeCap.Round)
            }
            if (phase == RefreshPhase.Failed && done > 0f) {
                val c = error.copy(alpha = done)
                drawCircle(c, 12f, Offset(32f, 32f), style = Stroke(2.5f))
                drawLine(c, Offset(32f, 25f), Offset(32f, 34f), 2.5f, StrokeCap.Round)
                drawCircle(c, 1.5f, Offset(32f, 39f))
            }
        }
    }
}
