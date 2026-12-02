package com.example.nativegallery.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*

internal data class ImageReplacement(val previous: Bitmap?, val hadPrevious: Boolean,
    val progress: Animatable<Float, AnimationVector1D>)

/** Keep the visible cover until its replacement has decoded, then blend the two. */
@Composable
internal fun rememberImageReplacement(uri: Uri?, revision: String?, current: Bitmap?): ImageReplacement {
    var lastAvailable by remember { mutableStateOf<Bitmap?>(null) }
    var previous by remember(uri, revision) { mutableStateOf(lastAvailable?.takeUnless { it.isRecycled }) }
    val hadPrevious = remember(uri, revision) { previous != null }
    val progress = remember(uri, revision) { Animatable(if (hadPrevious) 0f else 1f) }
    SideEffect { if (current != null && !current.isRecycled) lastAvailable = current }
    LaunchedEffect(current, uri, revision) {
        if (current != null && previous != null) {
            progress.animateTo(1f, tween(260))
            previous = null
        }
    }
    return ImageReplacement(previous, hadPrevious, progress)
}
