@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal data class AlbumLayoutSharedMotion(
    val scope: SharedTransitionScope,
    val visibility: AnimatedVisibilityScope
)

internal val LocalAlbumLayoutSharedMotion = staticCompositionLocalOf<AlbumLayoutSharedMotion?> { null }

/** The same cover changes position and size; the photo is remeasured, never stretched. */
@Composable
internal fun Modifier.albumLayoutSharedBounds(albumId: String, cornerRadiusDp: Float?): Modifier {
    val motion = LocalAlbumLayoutSharedMotion.current ?: return this
    return with(motion.scope) {
        this@albumLayoutSharedBounds.sharedBounds(
            sharedContentState = rememberSharedContentState("album-layout:$albumId"),
            animatedVisibilityScope = motion.visibility,
            boundsTransform = { _, _ -> spring(dampingRatio = 0.82f, stiffness = 380f) },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            enter = fadeIn(tween(150)), exit = fadeOut(tween(150)),
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape((cornerRadiusDp ?: 22f).dp))
        )
    }
}
