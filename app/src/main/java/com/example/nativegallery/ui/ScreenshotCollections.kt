package com.example.nativegallery.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nativegallery.ui.components.bouncyClickable

@Composable
internal fun ScreenshotCollections(summary: ScreenshotShelfSummary, filter: String, onFilter: (String) -> Unit) {
    val keys = listOf("Pinned", "Actions", "Upcoming")
    val labels = listOf("Pinned", "Codes & links", "Follow-ups")
    val counts = listOf(summary.pinned, summary.actions, summary.followUps)
    val icons = listOf(Icons.Filled.PushPin, Icons.Filled.Link, Icons.Filled.Event)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        keys.forEachIndexed { index, key ->
            val selected = filter == key
            val color by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                spring(.9f, 360f), label = "screenshot collection")
            Surface(color = color, shape = RoundedCornerShape(19.dp),
                border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .2f)),
                modifier = Modifier.weight(1f).bouncyClickable(pressedScale = .975f) { onFilter(if (selected) "Browse" else key) }) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Icon(icons[index], null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("${counts[index]}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(labels[index], Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun ScreenshotBrowseTabs(filter: String, onFilter: (String) -> Unit) {
    val keys = listOf("Browse", "All", "Done")
    val selected = keys.indexOf(filter).let { if (it < 0) 1 else it }
    val position = animateFloatAsState(selected.toFloat(), spring(.82f, 380f), label = "screenshot browse indicator")
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(44.dp)
        .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(15.dp))) {
        val width = maxWidth / 3
        Box(Modifier.width(width).fillMaxHeight().padding(4.dp).graphicsLayer { translationX = width.toPx() * position.value }
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)))
        Row(Modifier.fillMaxSize()) {
            keys.forEachIndexed { index, key ->
                Box(Modifier.weight(1f).fillMaxHeight().selectable(selected == index, role = Role.Tab,
                    interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onFilter(key) }),
                    contentAlignment = Alignment.Center) {
                    Text(listOf("All", "Useful", "Completed")[index], style = MaterialTheme.typography.labelLarge,
                        color = if (selected == index) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
