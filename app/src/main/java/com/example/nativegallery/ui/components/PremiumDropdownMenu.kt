package com.example.nativegallery.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private class MenuRows { var next = 0 }
private val LocalMenuRows = staticCompositionLocalOf<MenuRows?> { null }

private class MatureMenuPositionProvider(
    private val contentOffset: DpOffset,
    private val density: Density,
    private val onTransformOriginCalculated: (TransformOrigin) -> Unit
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val marginPx = with(density) { 12.dp.roundToPx() }
        val gapPx = with(density) { 6.dp.roundToPx() }
        val offsetXPx = with(density) { contentOffset.x.roundToPx() }
        val offsetYPx = with(density) { contentOffset.y.roundToPx() }

        val rtl = layoutDirection == LayoutDirection.Rtl
        val anchorCenterX = anchorBounds.left + anchorBounds.width / 2
        val preferAlignEnd = anchorCenterX >= windowSize.width / 2

        val rawX = if (preferAlignEnd xor rtl) {
            anchorBounds.right - popupContentSize.width - offsetXPx
        } else {
            anchorBounds.left + offsetXPx
        }
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = rawX.coerceIn(marginPx, maxX)

        val spaceBelow = windowSize.height - anchorBounds.bottom - gapPx - marginPx
        val spaceAbove = anchorBounds.top - gapPx - marginPx
        val openBelow = spaceBelow >= popupContentSize.height || spaceBelow >= spaceAbove

        val rawY = if (openBelow) {
            anchorBounds.bottom + gapPx + offsetYPx
        } else {
            anchorBounds.top - gapPx - popupContentSize.height - offsetYPx
        }
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = rawY.coerceIn(marginPx, maxY)

        val width = popupContentSize.width.coerceAtLeast(1)
        val pivotX = (anchorCenterX - x).toFloat() / width
        onTransformOriginCalculated(TransformOrigin(pivotX.coerceIn(0f, 1f), if (openBelow) 0f else 1f))

        return IntOffset(x, y)
    }
}

@Composable
fun PremiumDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit
) {
    // Start hidden even when a caller first mounts an already-expanded menu.
    val visibleState = remember { MutableTransitionState(false) }
    if (!expanded) visibleState.targetState = false

    if (expanded || !visibleState.isIdle || visibleState.currentState) {
        val density = LocalDensity.current
        var transformOrigin by remember { mutableStateOf(TransformOrigin(0.92f, 0.05f)) }
        var positioned by remember { mutableStateOf(false) }
        val positionProvider = remember(offset, density) {
            MatureMenuPositionProvider(offset, density) { pivot ->
                transformOrigin = pivot
                positioned = true
            }
        }
        val colors = MaterialTheme.colorScheme
        val isDark = colors.surface.luminance() < 0.5f
        // The lowest surface is pure white in every light palette. Use the
        // palette's tinted surface and the same border tone as the row rules.
        val containerColor = if (isDark) colors.surfaceContainer else colors.surfaceContainerLow
        val borderColor = colors.outlineVariant.copy(alpha = if (isDark) .65f else .5f)

        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true)
        ) {
            LaunchedEffect(expanded, positioned) {
                if (expanded && positioned) visibleState.targetState = true
            }
            val transition = rememberTransition(visibleState, label = "overflow-menu")
            val reveal = transition.animateFloat(
                transitionSpec = { tween(if (targetState) 185 else 145, easing = FastOutSlowInEasing) },
                label = "menu opacity"
            ) { if (it) 1f else 0f }
            val scale = transition.animateFloat(
                transitionSpec = {
                    if (targetState) spring(dampingRatio = .82f, stiffness = 520f)
                    else tween(165, easing = FastOutSlowInEasing)
                }, label = "menu scale"
            ) { if (it) 1f else .93f }
            // One layer keeps every glyph attached to its label, even during reversal.
            val pivot = transformOrigin
            val rows = remember { MenuRows() }
            Surface(
                modifier = modifier.widthIn(min = 208.dp, max = 296.dp).width(IntrinsicSize.Max)
                    .graphicsLayer {
                        alpha = reveal.value
                        scaleX = scale.value
                        scaleY = scale.value
                        this.transformOrigin = pivot
                    },
                shape = RoundedCornerShape(20.dp),
                color = containerColor,
                contentColor = colors.onSurface,
                shadowElevation = if (isDark) 12.dp else 8.dp,
                border = BorderStroke(.5.dp, borderColor)
            ) {
                CompositionLocalProvider(LocalMenuRows provides rows) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(6.dp), content = content)
                }
            }
        }
    }
}

@Composable
fun PremiumDropdownDivider(modifier: Modifier = Modifier) {
    // Items now own one consistent separator; legacy group markers must not double it.
}

@Composable
fun PremiumDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    destructive: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val hapticFeedback = LocalHapticFeedback.current
    val rows = LocalMenuRows.current
    val ordinal = remember(rows) { rows?.let { it.next++ } ?: 0 }
    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.36f)
        destructive -> colors.error
        else -> colors.onSurface
    }
    val iconColor = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.34f)
        destructive -> colors.error
        else -> colors.primary
    }
    Column(Modifier.fillMaxWidth()) {
    if (ordinal > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), thickness = .5.dp,
        color = colors.outlineVariant.copy(alpha = .4f))
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .solarScale(
                interactionSource = interactionSource,
                scaleDown = 0.975f,
                enabled = enabled
            )
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = labelColor.copy(alpha = 0.14f)),
                role = Role.Button,
                onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides iconColor) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                if (leadingIcon != null) leadingIcon() else Icon(Icons.Filled.ChevronRight, null)
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(modifier = Modifier.weight(1f)) {
            ProvideTextStyle(
                value = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    color = labelColor
                ),
                content = text
            )
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(12.dp))
            CompositionLocalProvider(LocalContentColor provides (if (enabled && !destructive) colors.primary else iconColor)) {
                Box(
                    modifier = Modifier.size(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    trailingIcon()
                }
            }
        }
    }
    }
}

@Composable
fun PremiumOverflowButton(
    expanded: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    overMedia: Boolean = false,
    buttonSize: Dp = 44.dp,
    containerColor: Color? = null,
    contentColor: Color? = null
) {
    val colors = MaterialTheme.colorScheme
    val iconFlight = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = spring(.76f, 440f),
        label = "overflow dots flight"
    )
    val resolvedContainer by animateColorAsState(
        targetValue = when {
            containerColor != null && expanded && overMedia -> colors.primaryContainer
            containerColor != null -> containerColor
            expanded && overMedia -> colors.primaryContainer
            expanded -> colors.surfaceContainerHighest
            overMedia -> Color.Black.copy(alpha = 0.44f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "overflow container"
    )
    val resolvedTint by animateColorAsState(
        targetValue = contentColor ?: when {
            expanded && overMedia -> colors.onPrimaryContainer
            overMedia -> Color.White
            expanded -> colors.onSurface
            else -> colors.onSurfaceVariant.copy(alpha = 0.92f)
        },
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "overflow tint"
    )

    Surface(
        modifier = modifier
            .size(buttonSize)
            .solarTactile(scaleDown = 0.90f, onClick = onClick),
        shape = CircleShape,
        color = resolvedContainer,
        border = if (overMedia && !expanded) {
            BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f))
        } else {
            null
        }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(if (overMedia) 20.dp else 22.dp).semantics { this.contentDescription = contentDescription }) {
                val p = iconFlight.value
                repeat(3) { i -> drawCircle(resolvedTint.copy(alpha = resolvedTint.alpha * (1f - p).coerceIn(0f, 1f)), 1.8.dp.toPx(),
                    Offset(center.x + p * (i - 1) * 4.dp.toPx(), center.y + (i - 1) * 5.5.dp.toPx() + p * 5.dp.toPx())) }
                val closeColor = resolvedTint.copy(alpha = resolvedTint.alpha * ((p - .45f) / .55f).coerceIn(0f, 1f))
                val radius = 4.5.dp.toPx() * p.coerceIn(0f, 1f)
                drawLine(closeColor, center - Offset(radius, radius), center + Offset(radius, radius), 1.7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(closeColor, center + Offset(-radius, radius), center + Offset(radius, -radius), 1.7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}
