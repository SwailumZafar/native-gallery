package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nativegallery.ui.components.GalleryValueSlider
import com.example.nativegallery.ui.components.solarScale
import kotlin.math.roundToInt

internal enum class CollagePanel(val label: String) { Layouts("Layouts"), Style("Style"), Photos("Photos") }

@Composable
internal fun CollagePanelTabs(panel: CollagePanel, enabled: Boolean, onChange: (CollagePanel) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position = animateFloatAsState(panel.ordinal.toFloat(), spring(.95f, 520f), label = "collage-tab-position")
    BoxWithConstraints(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainerHighest)) {
        val tabWidth = maxWidth / CollagePanel.entries.size
        Box(Modifier.width(tabWidth).fillMaxHeight().padding(3.dp).graphicsLayer {
            translationX = position.value * tabWidth.toPx()
        }.background(colors.primaryContainer, RoundedCornerShape(11.dp)))
        Row(Modifier.fillMaxSize()) {
            CollagePanel.entries.forEach { item ->
                val interaction = remember { MutableInteractionSource() }
                val tint by animateColorAsState(if (panel == item) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    tween(160), label = "collage-tab-tint")
                Box(Modifier.weight(1f).fillMaxHeight().solarScale(interaction, .96f, enabled)
                    .selectable(panel == item, enabled = enabled, role = Role.Tab, interactionSource = interaction,
                        indication = LocalIndication.current, onClick = { onChange(item) }), contentAlignment = Alignment.Center) {
                    Text(item.label, color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun CollageChoice(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        tween(180), label = "collage-choice-background")
    val tint by animateColorAsState(if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        tween(180), label = "collage-choice-tint")
    Surface(modifier.solarScale(interaction, .96f, enabled), shape = RoundedCornerShape(10.dp), color = background) {
        Box(Modifier.heightIn(min = 36.dp).selectable(selected, enabled = enabled, role = Role.RadioButton,
            interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint.copy(alpha = if (enabled) 1f else .4f))
        }
    }
}

@Composable
internal fun CollageSwatch(label: String, color: Color, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ring = animateFloatAsState(if (selected) 1f else 0f, spring(.9f, 600f), label = "collage-swatch-selection")
    val press = animateFloatAsState(if (pressed) .90f else 1f, spring(.9f, 600f), label = "collage-swatch-press")
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.size(44.dp).clip(CircleShape).selectable(selected, enabled = enabled, role = Role.RadioButton,
        interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
        .semantics { contentDescription = "Backdrop $label" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).graphicsLayer { scaleX = press.value; scaleY = press.value }
            .border(2.dp, accent.copy(alpha = ring.value), CircleShape).padding(4.dp)
            .background(color, CircleShape).border(.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, Modifier.size(15.dp).graphicsLayer { alpha = ring.value; scaleX = ring.value; scaleY = ring.value },
                tint = if (color.luminance() > .5f) Color.Black else Color.White)
        }
    }
}

@Composable
internal fun CollageStyleSlider(label: String, icon: ImageVector, value: Float, range: ClosedFloatingPointRange<Float>,
    interaction: MutableInteractionSource, enabled: Boolean, onChange: (Float) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        Text(label, Modifier.width(54.dp), style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
        GalleryValueSlider(value, onChange, Modifier.weight(1f).semantics { contentDescription = "$label slider" },
            valueRange = range, enabled = enabled, hapticValue = { it.roundToInt() }, interactionSource = interaction)
        Surface(shape = RoundedCornerShape(8.dp), color = colors.surfaceContainerHighest) {
            Text(value.roundToInt().toString(), Modifier.width(34.dp).padding(vertical = 5.dp),
                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CollageAction(label: String, enabled: Boolean = true, modifier: Modifier = Modifier,
    icon: ImageVector? = null, primary: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val content: @Composable RowScope.() -> Unit = {
        icon?.let { Icon(it, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
    if (primary) Button(onClick, modifier.solarScale(interaction, .97f, enabled), enabled = enabled,
        interactionSource = interaction, shape = RoundedCornerShape(12.dp), content = content)
    else FilledTonalButton(onClick, modifier.solarScale(interaction, .97f, enabled), enabled = enabled,
        interactionSource = interaction, shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp), content = content)
}
