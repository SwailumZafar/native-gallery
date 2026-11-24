package com.example.nativegallery.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp


@Composable
fun PremiumDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        shape = RoundedCornerShape(22.dp),
        containerColor = colors.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(
            1.dp,
            colors.outlineVariant
        ),
        modifier = modifier.widthIn(min = 216.dp, max = 304.dp),
        content = {
            val reveal = remember { Animatable(0f) }
            LaunchedEffect(Unit) { reveal.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 560f)) }
            Column(Modifier.graphicsLayer {
                alpha = reveal.value.coerceIn(0f, 1f)
                scaleX = 0.975f + 0.025f * reveal.value
                scaleY = scaleX
                translationY = -6.dp.toPx() * (1f - reveal.value)
            }, content = content)
        }
    )
}

@Composable
fun PremiumDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hapticFeedback = LocalHapticFeedback.current
    DropdownMenuItem(
        text = text,
        onClick = {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier.solarScale(
            interactionSource = interactionSource,
            scaleDown = 0.965f,
            enabled = enabled
        ),
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 16.dp),
        colors = MenuDefaults.itemColors(
            textColor = MaterialTheme.colorScheme.onSurface,
            leadingIconColor = MaterialTheme.colorScheme.primary,
            trailingIconColor = MaterialTheme.colorScheme.primary,
            disabledTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.34f),
            disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.34f)
        )
    )
}

@Composable
fun PremiumOverflowButton(
    expanded: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    overMedia: Boolean = false,
    buttonSize: Dp = 48.dp,
    containerColor: Color? = null,
    contentColor: Color? = null
) {
    val colors = MaterialTheme.colorScheme
    val rotationState = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 540f),
        label = "overflow rotation"
    )
    val iconScaleState = animateFloatAsState(
        targetValue = if (expanded) 0.9f else 1f,
        animationSpec = MotionSpecs.AppleSpringSnappy,
        label = "overflow scale"
    )
    Surface(
        modifier = modifier
            .size(buttonSize)
            .solarTactile(scaleDown = 0.88f, onClick = onClick),
        shape = CircleShape,
        color = containerColor ?: when {
            expanded && overMedia -> colors.primaryContainer
            overMedia -> colors.surfaceContainerHigh
            else -> Color.Transparent
        }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = contentDescription,
                tint = contentColor ?: when {
                    expanded && overMedia -> colors.onPrimaryContainer
                    expanded -> colors.primary
                    else -> colors.onSurface
                },
                modifier = Modifier.size(if (overMedia) 20.dp else 24.dp).graphicsLayer {
                    rotationZ = rotationState.value
                    scaleX = iconScaleState.value
                    scaleY = iconScaleState.value
                }
            )
        }
    }
}
