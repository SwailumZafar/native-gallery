package com.example.nativegallery.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CompletableDeferred

/** A single tint over the live, tappable gallery for launches without the wordmark. */
@Composable
internal fun DirectGalleryReveal(background: Color) {
    var finished by remember { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    if (finished) return
    val firstDraw = remember { CompletableDeferred<Unit>() }
    val tint = remember { Animatable(.72f) }
    LaunchedEffect(Unit) {
        // The launch gate can postpone drawing while the first library loads.
        // Never use up the fade behind that gate or extend it to run the fade.
        firstDraw.await()
        tint.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
        finished = true
    }
    Spacer(Modifier.fillMaxSize().graphicsLayer {
        alpha = tint.value
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.drawBehind {
        drawRect(background)
        firstDraw.complete(Unit)
    })
}
