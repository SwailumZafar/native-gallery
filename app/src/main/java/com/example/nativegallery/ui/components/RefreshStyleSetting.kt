@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.nativegallery.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.GalleryRefreshStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

@Composable
internal fun RefreshStyleSetting(selected: GalleryRefreshStyle, onSelect: (GalleryRefreshStyle) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().bouncyClickable(pressedScale = .98f) { open = true }.testTag("refresh-style-setting")) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RefreshArtwork(selected, { .8f }, RefreshPhase.Idle, Modifier.size(34.dp))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text("Refresh animation", style = MaterialTheme.typography.titleSmall)
                Text(selected.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.ChevronRight, "Choose refresh animation")
        }
    }
    if (open) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var replay by remember { mutableIntStateOf(0) }
        val pull = remember { Animatable(0f) }
        var phase by remember { mutableStateOf(RefreshPhase.Idle) }
        LaunchedEffect(selected, replay) {
            // Keep the selected example alive, including its entrance and exit.
            while (isActive) {
                phase = RefreshPhase.Idle
                pull.snapTo(0f)
                delay(350)
                pull.animateTo(1.05f, tween(800, easing = FastOutSlowInEasing))
                delay(160)
                phase = RefreshPhase.Refreshing
                delay(1500)
                phase = RefreshPhase.Success
                delay(700)
                pull.animateTo(0f, tween(300))
                // Let the invisible checkmark reset before the next pull appears.
                phase = RefreshPhase.Idle
                delay(450)
            }
        }
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) {
            Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).navigationBarsPadding()) {
                Row(Modifier.padding(start = 22.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Refresh animation", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text("Choose a style for Photos and Albums", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ replay++ }) { Icon(Icons.Filled.Replay, "Replay refresh preview") }
                    IconButton({ scope.launch { sheet.hide(); open = false } }) { Icon(Icons.Filled.Close, "Close refresh styles") }
                }
                LazyVerticalGrid(GridCells.Fixed(2), Modifier.padding(top = 16.dp).testTag("refresh-style-grid"),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(GalleryRefreshStyle.entries, key = { it.name }) { style ->
                        val chosen = style == selected
                        val color by animateColorAsState(if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            tween(180), label = "refresh style color")
                        Surface(color = color, shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = .5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .25f)),
                            modifier = Modifier.fillMaxWidth().bouncyClickable(pressedScale = .98f) { if (chosen) replay++ else onSelect(style) }
                                .semantics { contentDescription = "Refresh style ${style.label}" }.testTag("refresh-choice-${style.name}")) {
                            Column(Modifier.padding(14.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    val previewAlpha = if (chosen) pull.value.coerceIn(0f, 1f) else 1f
                                    Box(Modifier.size(38.dp).graphicsLayer {
                                        alpha = previewAlpha
                                        translationY = (1f - previewAlpha) * 5.dp.toPx()
                                    }) {
                                        RefreshArtwork(style, { if (chosen) pull.value else .75f }, if (chosen) phase else RefreshPhase.Idle, Modifier.fillMaxSize())
                                    }
                                    if (chosen) Icon(Icons.Filled.CheckCircle, "Selected refresh style", Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                                Text(style.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                Text(style.description, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall,
                                    minLines = 2, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
