package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import com.example.nativegallery.ui.components.GalleryValueSlider

// Give small photo counts enough room even in a library containing thousands of photos.
internal fun peopleMinimumAt(position: Float, maximum: Int): Int =
    exp(position.coerceIn(0f, 1f) * ln(maximum.coerceAtLeast(2).toDouble())).roundToInt().coerceIn(1, maximum.coerceAtLeast(2))

internal fun peopleMinimumPosition(minimum: Int, maximum: Int): Float =
    (ln(minimum.coerceIn(1, maximum.coerceAtLeast(2)).toDouble()) / ln(maximum.coerceAtLeast(2).toDouble())).toFloat()

@Composable
internal fun PeopleMinimumPhotosCard(state: PeopleState, modifier: Modifier = Modifier) {
    val maximum = maxOf(2, state.minimumPhotos, state.groups.maxOfOrNull { it.photos.size } ?: 1)
    var position by remember(state.minimumPhotos, maximum) { mutableFloatStateOf(peopleMinimumPosition(state.minimumPhotos, maximum)) }
    val minimum = peopleMinimumAt(position, maximum)
    val count = remember(state.groups, minimum) { state.groups.count { it.photos.size >= minimum } }
    fun step(delta: Int) {
        val next = (minimum + delta).coerceIn(1, maximum)
        position = peopleMinimumPosition(next, maximum)
        state.setMinimum(next)
    }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Minimum photos", style = MaterialTheme.typography.titleSmall)
                    Text("$count ${if (count == 1) "person" else "people"} shown", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AnimatedContent(minimum, transitionSpec = {
                    (slideInVertically(spring(stiffness = 600f)) { if (targetState > initialState) it / 2 else -it / 2 } + fadeIn(tween(100))) togetherWith
                        (slideOutVertically(tween(100)) { if (targetState > initialState) -it / 2 else it / 2 } + fadeOut(tween(100)))
                }, label = "minimum-photos-number") { value ->
                    Text("$value", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { step(-1) }, enabled = minimum > 1) { Icon(Icons.Default.Remove, "Fewer photos") }
                GalleryValueSlider(position, { position = it }, Modifier.weight(1f).semantics { contentDescription = "Minimum photos per person" },
                    onValueChangeFinished = { state.setMinimum(peopleMinimumAt(position, maximum)) },hapticValue={peopleMinimumAt(it,maximum)})
                IconButton(onClick = { step(1) }, enabled = minimum < maximum) { Icon(Icons.Default.Add, "More photos") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("1 photo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("$maximum photos", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
