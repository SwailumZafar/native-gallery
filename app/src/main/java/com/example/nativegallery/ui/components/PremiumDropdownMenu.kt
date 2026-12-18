package com.example.nativegallery.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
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

private val MenuOpenEasing = CubicBezierEasing(0.20f, 0f, 0.20f, 1f)

private class KebabIcon(val ordinal: Int, val content: State<(@Composable () -> Unit)?>, val color: State<Color>) {
    var coordinates by mutableStateOf<LayoutCoordinates?>(null)
}
private class KebabMotion(val progress: State<Float>, val anchor: State<Offset>) {
    var root: LayoutCoordinates? = null
    var viewport: LayoutCoordinates? = null
    val icons = mutableStateMapOf<Int, KebabIcon>()
    var nextRow = 0
}
private val LocalKebabMotion = staticCompositionLocalOf<KebabMotion?> { null }

private class MatureMenuPositionProvider(
    private val contentOffset: DpOffset,
    private val density: Density,
    private val onTransformOriginCalculated: (TransformOrigin, Offset, Boolean) -> Unit
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val marginPx = with(density) { 12.dp.roundToPx() }
        val gapPx = with(density) { 6.dp.roundToPx() }
        val gutterPx = with(density) { 50.dp.roundToPx() }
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
        val openBelow = spaceBelow >= popupContentSize.height - gutterPx || spaceBelow >= spaceAbove

        val rawY = if (openBelow) {
            anchorBounds.bottom + gapPx + offsetYPx - gutterPx
        } else {
            anchorBounds.top - gapPx - popupContentSize.height - offsetYPx + gutterPx
        }
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = rawY.coerceIn(marginPx, maxY)

        val width = popupContentSize.width.coerceAtLeast(1)
        val height = popupContentSize.height.coerceAtLeast(1)
        val pivotX = (anchorCenterX - x).toFloat() / width
        val anchor = Offset((anchorCenterX - x).toFloat(), (anchorBounds.top + anchorBounds.height / 2 - y).toFloat())
        val pivotY = anchor.y / height
        onTransformOriginCalculated(TransformOrigin(pivotX, pivotY), anchor, openBelow)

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
        val anchor = remember { mutableStateOf(Offset.Zero) }
        var opensBelow by remember { mutableStateOf(true) }
        val positionProvider = remember(offset, density) {
            MatureMenuPositionProvider(
                contentOffset = offset,
                density = density,
                onTransformOriginCalculated = { pivot, origin, below ->
                    transformOrigin = pivot
                    anchor.value = origin
                    opensBelow = below
                    positioned = true
                }
            )
        }
        val colors = MaterialTheme.colorScheme
        val isDark = colors.surface.luminance() < 0.5f
        val containerColor = if (isDark) colors.surfaceContainerLow else colors.surfaceContainerLowest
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
            LaunchedEffect(expanded, positioned) {
                if (expanded && positioned) {
                    // Let the full-sized, transparent popup commit its anchor/pivot first.
                    // Window creation must not consume the visible opening animation.
                    withFrameNanos { }
                    visibleState.targetState = true
                }
            }
            val transition = rememberTransition(visibleState, label = "overflow-menu")
            val progress = transition.animateFloat(
                transitionSpec = { tween(if (targetState) 320 else 220, easing = MenuOpenEasing) },
                label = "overflow icon flight"
            ) { if (it) 1f else 0f }
            val panel = transition.animateFloat(
                transitionSpec = {
                    spring(dampingRatio = if (targetState) .86f else .94f, stiffness = if (targetState) 400f else 520f)
                },
                label = "overflow reveal"
            ) { if (it) 1f else 0f }
            val motion = remember(progress) { KebabMotion(progress, anchor) }
            // The transparent gutter includes the anchor, so the flying dots are not clipped
            // by the popup window. Layout and hit targets remain fixed throughout the spring.
            Box(Modifier.onGloballyPositioned { motion.root = it }) {
            Column(Modifier.width(IntrinsicSize.Max)) {
                if (opensBelow) Box(Modifier.fillMaxWidth().height(50.dp).clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismissRequest))
                Box(modifier.widthIn(min = 208.dp, max = 296.dp)
                    .onGloballyPositioned { motion.viewport = it }) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = containerColor,
                    tonalElevation = 0.dp,
                    shadowElevation = if (isDark) 14.dp else 10.dp,
                    border = BorderStroke(0.5.dp, borderColor),
                    modifier = Modifier.matchParentSize().graphicsLayer {
                        alpha = panel.value.coerceIn(0f, 1f)
                        scaleX = .96f + .04f * panel.value; scaleY = scaleX
                        val origin = anchor.value
                        val bodyTop = if (opensBelow) 50.dp.toPx() else 0f
                        this.transformOrigin = TransformOrigin(origin.x / size.width.coerceAtLeast(1f),
                            (origin.y - bodyTop) / size.height.coerceAtLeast(1f))
                    }
                ) { }
                    CompositionLocalProvider(LocalKebabMotion provides motion) { Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .verticalScroll(rememberScrollState())
                            .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                            .padding(6.dp),
                        content = content
                    ) }
                }
                if (!opensBelow) Box(Modifier.fillMaxWidth().height(50.dp).clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismissRequest))
            }
            FloatingKebabIcons(motion)
            }
        }
    }
}

/** One fixed coordinate space for the full flight: no shared-layer transfer or moving targets. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.FloatingKebabIcons(motion: KebabMotion) {
    Box(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
        val root = motion.root?.takeIf { it.isAttached }
        val viewport = motion.viewport?.takeIf { it.isAttached }
        if (motion.progress.value >= .99f && root != null && viewport != null) {
            val bounds = root.localBoundingBoxOf(viewport, clipBounds = false)
            clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) { this@drawWithContent.drawContent() }
        } else drawContent()
    }) {
        motion.icons.values.forEach { entry ->
            androidx.compose.runtime.key(entry.ordinal) {
                val amount = { ((motion.progress.value - entry.ordinal.coerceAtMost(6) * .025f) /
                    (1f - entry.ordinal.coerceAtMost(6) * .025f)).coerceIn(0f, 1f) }
                Box(Modifier.size(20.dp).graphicsLayer {
                    val root = motion.root?.takeIf { it.isAttached }
                    val target = entry.coordinates?.takeIf { it.isAttached }
                    val viewport = motion.viewport?.takeIf { it.isAttached }
                    if (root == null || target == null || viewport == null) {
                        alpha = 0f
                    } else {
                        val center = root.localPositionOf(target, Offset(target.size.width / 2f, target.size.height / 2f))
                        val bounds = root.localBoundingBoxOf(viewport, clipBounds = false)
                        val p = amount()
                        val origin = motion.anchor.value + Offset(0f, ((entry.ordinal % 3 - 1) * 5).dp.toPx())
                        translationX = origin.x + (center.x - origin.x) * p - size.width / 2f
                        translationY = origin.y + (center.y - origin.y) * p - size.height / 2f
                        alpha = if (center.y + size.height / 2f < bounds.top || center.y - size.height / 2f > bounds.bottom) 0f
                            else motion.progress.value.coerceIn(0f, 1f)
                    }
                }) {
                    Canvas(Modifier.fillMaxSize()) {
                        val dot = (1f - amount() * 2.3f).coerceIn(0f, 1f)
                        if (dot > 0f) drawCircle(entry.color.value.copy(alpha = dot), 2.dp.toPx(), center)
                    }
                    CompositionLocalProvider(LocalContentColor provides entry.color.value) {
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            val p = amount(); alpha = ((p - .08f) / .58f).coerceIn(0f, 1f)
                            scaleX = .85f + .15f * p; scaleY = scaleX
                        }, contentAlignment = Alignment.Center) {
                            entry.content.value?.invoke() ?: Icon(Icons.Filled.ChevronRight, null)
                        }
                    }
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
    val motion = LocalKebabMotion.current
    val ordinal = remember(motion) { motion?.let { it.nextRow++ } ?: 0 }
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
    val currentIcon = rememberUpdatedState(leadingIcon)
    val currentColor = rememberUpdatedState(iconColor)
    val entry = remember(motion, ordinal) { KebabIcon(ordinal, currentIcon, currentColor) }
    DisposableEffect(motion, entry) {
        motion?.icons?.set(ordinal, entry)
        onDispose { motion?.icons?.remove(ordinal) }
    }

    Column {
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
        Box(Modifier.size(20.dp).onGloballyPositioned { coordinates ->
            entry.coordinates = coordinates
        }) {
            if (motion == null) CompositionLocalProvider(LocalContentColor provides iconColor) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (leadingIcon != null) leadingIcon() else Icon(Icons.Filled.ChevronRight, null)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(modifier = Modifier.weight(1f).graphicsLayer {
            val p = motion?.progress?.value ?: 1f
            alpha = ((p - .05f) / .65f).coerceIn(0f, 1f)
            translationX = 4.dp.toPx() * (1f - p)
        }) {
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
                repeat(3) { i -> drawCircle(resolvedTint.copy(alpha = (1f - p).coerceIn(0f, 1f)), 1.8.dp.toPx(),
                    Offset(center.x + p * (i - 1) * 4.dp.toPx(), center.y + (i - 1) * 5.5.dp.toPx() + p * 5.dp.toPx())) }
                val closeColor = resolvedTint.copy(alpha = ((p - .45f) / .55f).coerceIn(0f, 1f))
                val radius = 4.5.dp.toPx() * p.coerceIn(0f, 1f)
                drawLine(closeColor, center - Offset(radius, radius), center + Offset(radius, radius), 1.7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(closeColor, center + Offset(-radius, radius), center + Offset(radius, -radius), 1.7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}
