package com.example.nativegallery.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FloatAnimationSpec
import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import com.example.nativegallery.ui.components.GalleryMotion
import com.example.nativegallery.ui.components.MotionSpecs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// Preserve Enhanced's previous endpoint timing, but spread its visible journey
// across that clock instead of combining a launch kick with front-loaded springs.
private fun enhancedSettleMillis(spec: SpringSpec<Float>, launchVelocity: Float): Int = ceil(
    spec.vectorize(Float.VectorConverter).getDurationNanos(
        AnimationVector1D(0f), AnimationVector1D(1f), AnimationVector1D(launchVelocity)
    ) / 1_000_000.0
).toInt()

internal val EnhancedAlbumOpenMillis = enhancedSettleMillis(MotionSpecs.AppleSpringFolderFast, 6f)
internal val EnhancedAlbumCloseMillis = enhancedSettleMillis(MotionSpecs.AppleSpringFolderCloseFast, 7f)

// Move a little of the return journey earlier, leaving less distance to
// cover as the page settles. Endpoint time and the opening curve stay fixed.
internal val AlbumReturnEasing = Easing { t -> t + .12f * t * t * (1f - t) }

/** A low cover travels almost a screen's height at peak spring velocity.
 * Spread the peak into the slower part of the same spring. The correction
 * and its derivative vanish at both ends, including a partial reversal. */
internal class BottomAlbumReturnSpring(fast: Boolean) : FloatAnimationSpec {
    private val spring = if (fast) FloatSpringSpec(.86f, 680f) else FloatSpringSpec(.84f, 320f)

    override fun getDurationNanos(initialValue: Float, targetValue: Float, initialVelocity: Float) =
        spring.getDurationNanos(initialValue, targetValue, initialVelocity)

    override fun getValueFromNanos(playTimeNanos: Long, initialValue: Float, targetValue: Float, initialVelocity: Float): Float {
        val value = spring.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
        val distance = initialValue - targetValue
        if (distance <= 0f) return value
        val p = ((value - targetValue) / distance).coerceIn(0f, 1f)
        val arc = p * (1f - p)
        return value + distance * .64f * arc * arc
    }

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: Float, targetValue: Float, initialVelocity: Float): Float {
        val velocity = spring.getVelocityFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
        val distance = initialValue - targetValue
        if (distance <= 0f) return velocity
        val value = spring.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
        val p = ((value - targetValue) / distance).coerceIn(0f, 1f)
        return velocity * (1f + 1.28f * p * (1f - p) * (1f - 2f * p))
    }
}

/** Shared across direction changes; new albums get independent motion. */
internal class AlbumTransitionMotion(opening: Boolean, val classic: Boolean = false) {
    val progress = Animatable(if (opening) 0f else 1f)
    private val expanded = androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
        progress.value >= 1f
    }
    val fullyExpanded: Boolean get() = expanded.value

    // A new, captured tile can subscribe to the frame clock in the input
    // callback. Its origin then coincides with the overlay's first layout,
    // instead of spending the following vsync drawing that same endpoint.
    private var initialRun: Deferred<Unit>? = null
    private val initialOpening = opening

    fun startWithInput(scope: CoroutineScope, fast: Boolean) {
        if (classic || initialRun != null) return
        initialRun = scope.async(start = CoroutineStart.UNDISPATCHED) {
            animateTo(initialOpening, fast)
        }
    }

    suspend fun play(opening: Boolean, fast: Boolean, bottomCover: Boolean) {
        val run = initialRun
        initialRun = null
        if (run == null || opening != initialOpening || run.isCancelled) {
            // Back may arrive even before the first layout. A reversal always
            // animates from the live position using the usual velocity.
            run?.cancel()
            animateTo(opening, fast, bottomCover)
        } else {
            try {
                run.await()
            } finally {
                run.cancel()
            }
        }
    }

    suspend fun animateTo(opening: Boolean, fast: Boolean, bottomCover: Boolean = false) {
        val target = if (opening) 1f else 0f
        val animation: AnimationSpec<Float> = if (classic) {
            // Historical folder springs, restored independently of the newer motion presets.
            when {
                bottomCover && !opening -> BottomAlbumReturnSpring(fast)
                fast && opening -> spring(dampingRatio = 0.84f, stiffness = 620f)
                fast -> spring(dampingRatio = 0.86f, stiffness = 680f)
                opening -> spring(dampingRatio = 0.82f, stiffness = 300f)
                else -> spring(dampingRatio = 0.84f, stiffness = 320f)
            }
        } else {
            val duration = when {
                fast && opening -> EnhancedAlbumOpenMillis
                fast -> EnhancedAlbumCloseMillis
                opening -> GalleryMotion.AlbumOpenMillis
                else -> GalleryMotion.AlbumCloseMillis
            }
            tween(
                durationMillis = (duration * abs(target - progress.value)).roundToInt().coerceAtLeast(80),
                easing = if (opening) LinearEasing else AlbumReturnEasing
            )
        }
        progress.animateTo(target, animation, initialVelocity = progress.velocity)
    }
}
