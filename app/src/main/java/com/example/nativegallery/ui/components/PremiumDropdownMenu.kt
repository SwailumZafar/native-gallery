package com.example.nativegallery.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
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

private val MenuOpenScaleEasing = CubicBezierEasing(0.18f, 0.90f, 0.28f, 1.0f)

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
        val height = popupContentSize.height.coerceAtLeast(1)
        val pivotX = ((anchorCenterX - x).toFloat() / width).coerceIn(0.08f, 0.92f)
        val pivotY = if (openBelow) 0.05f else 0.95f
        onTransformOriginCalculated(TransformOrigin(pivotX, pivotY))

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
    val visibleState = remember { MutableTransitionState(expanded) }
    visibleState.targetState = expanded

    if (expanded || visibleState.currentState || visibleState.targetState) {
        val density = LocalDensity.current
        var transformOrigin by remember { mutableStateOf(TransformOrigin(0.92f, 0.05f)) }
        val positionProvider = remember(offset, density) {
            MatureMenuPositionProvider(
                contentOffset = offset,
                density = density,
                onTransformOriginCalculated = { transformOrigin = it }
            )
        }
        val colors = MaterialTheme.colorScheme
        val isDark = colors.surface.luminance() < 0.5f
        val containerColor = if (isDark) Color(0xFF1A1D24) else colors.surfaceContainerLowest
        val borderColor = if (isDark) {
            Color.White.copy(alpha = 0.09f)
        } else {
            colors.outlineVariant.copy(alpha = 0.34f)
        }

        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true)
        ) {
            AnimatedVisibility(
                visibleState = visibleState,
                enter = fadeIn(tween(durationMillis = 140, easing = FastOutSlowInEasing)) +
                    scaleIn(
                        animationSpec = tween(durationMillis = 200, easing = MenuOpenScaleEasing),
                        initialScale = 0.88f,
                        transformOrigin = transformOrigin
                    ),
                exit = fadeOut(tween(durationMillis = 110, easing = FastOutSlowInEasing)) +
                    scaleOut(
                        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                        targetScale = 0.93f,
                        transformOrigin = transformOrigin
                    ),
                label = "mature-overflow-menu"
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = containerColor,
                    tonalElevation = 0.dp,
                    shadowElevation = if (isDark) 20.dp else 14.dp,
                    border = BorderStroke(0.5.dp, borderColor),
                    modifier = modifier.widthIn(min = 208.dp, max = 296.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        content = content
                    )
                }
            }
        }
    }
}

@Composable
fun PremiumDropdownDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)
    )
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
    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.36f)
        destructive -> colors.error
        else -> colors.onSurface
    }
    val iconColor = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.34f)
        destructive -> colors.error
        else -> colors.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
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
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides iconColor) {
                Box(
                    modifier = Modifier.size(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    leadingIcon()
                }
            }
            Spacer(Modifier.width(12.dp))
        }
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
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = contentDescription,
                tint = resolvedTint,
                modifier = Modifier.size(if (overMedia) 20.dp else 22.dp)
            )
        }
    }
}
