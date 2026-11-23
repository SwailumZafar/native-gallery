package com.example.nativegallery.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Stationary tabular glyphs never overlap or fade through each other during a fast count. */
@Composable
internal fun LiveScanCounter(count: Int, total: Int, baseline: Int = 0) {
    val target = count.coerceAtLeast(0).toFloat()
    var displayed by remember(total, baseline) {
        mutableFloatStateOf(baseline.coerceIn(0, count.coerceAtLeast(0)).toFloat())
    }

    LaunchedEffect(target, total, baseline) {
        if (target < displayed || target - displayed > 250f) {
            displayed = target
            return@LaunchedEffect
        }
        while (displayed < target) {
            withFrameNanos {
                val remaining = target - displayed
                if (remaining <= 0.05f) {
                    displayed = target
                } else {
                    val step = maxOf(0.62f, remaining * 0.038f)
                    displayed = (displayed + step).coerceAtMost(target)
                }
            }
        }
    }
    val displayedInt = displayed.toInt()
    Row(
        Modifier
            .testTag("live-scan-counter")
            .semantics { stateDescription = "$displayedInt/$total" },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val numberStyle = MaterialTheme.typography.labelLarge.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val cellSize = remember(measurer, numberStyle) {
            val sizes = (0..9).map { measurer.measure(it.toString(), numberStyle).size }
            IntSize(sizes.maxOf { it.width } + 2, sizes.maxOf { it.height })
        }
        val digits = displayedInt.toString().padStart(total.coerceAtLeast(displayedInt).toString().length, ' ')
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = displayedInt.toString() }) {
            digits.forEach { digit ->
                Box(
                    Modifier.size(
                        with(density) { cellSize.width.toDp() },
                        with(density) { cellSize.height.toDp() }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (digit == ' ') "" else digit.toString(),
                        modifier = Modifier.clearAndSetSemantics {},
                        style = numberStyle,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        Text(
            text = "/ $total",
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun ScanStatusIndicator(
    active: Boolean,
    paused: Boolean,
    complete: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    when {
        paused -> Icon(
            imageVector = Icons.Rounded.PauseCircle,
            contentDescription = null,
            modifier = modifier.size(16.dp),
            tint = colors.onSurfaceVariant
        )
        active -> {
            val transition = rememberInfiniteTransition(label = "scan-status-pulse")
            val pulseAlpha by transition.animateFloat(
                initialValue = 0.45f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "scan-dot-alpha"
            )
            Box(
                modifier = modifier.size(14.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.16f * pulseAlpha))
                )
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = pulseAlpha))
                )
            }
        }
        complete -> Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            modifier = modifier.size(16.dp),
            tint = colors.primary
        )
        else -> Box(
            modifier = modifier.size(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(colors.outline.copy(alpha = 0.7f))
            )
        }
    }
}

@Composable
internal fun ScanPercentagePill(
    count: Int,
    total: Int,
    active: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
    failedCount: Int = 0
) {
    val colors = MaterialTheme.colorScheme
    val hasTotal = total > 0
    val processed = if (hasTotal) {
        (count.coerceAtLeast(0) + failedCount.coerceAtLeast(0)).coerceIn(0, total)
    } else {
        0
    }
    val pct = if (hasTotal) ((processed.toFloat() / total.toFloat()).coerceIn(0f, 1f) * 100f).toInt() else -1
    val complete = !active && !paused && hasTotal && processed >= total
    val containerColor = when {
        paused -> colors.surfaceContainerHighest
        active -> colors.primaryContainer.copy(alpha = 0.75f)
        complete -> colors.primaryContainer.copy(alpha = 0.45f)
        else -> colors.surfaceContainerHighest
    }
    val contentColor = when {
        paused -> colors.onSurface
        active -> colors.onPrimaryContainer
        complete -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    Surface(
        modifier = modifier.widthIn(min = 44.dp),
        shape = RoundedCornerShape(50),
        color = containerColor
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (pct >= 0) "$pct%" else "···",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun ScanActionPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minWidth = 1.dp, minHeight = 32.dp),
        shape = RoundedCornerShape(50),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        colors = if (active) {
            ButtonDefaults.filledTonalButtonColors(
                containerColor = colors.surfaceContainerHighest,
                contentColor = colors.onSurface
            )
        } else {
            ButtonDefaults.filledTonalButtonColors(
                containerColor = colors.primaryContainer.copy(alpha = 0.85f),
                contentColor = colors.onPrimaryContainer
            )
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun ScanProgressTrack(
    active: Boolean,
    count: Int,
    total: Int,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    height: Dp = 8.dp,
    failedCount: Int = 0
) {
    val hasTotal = total > 0
    val processed = if (hasTotal) {
        (count.coerceAtLeast(0) + failedCount.coerceAtLeast(0)).coerceIn(0, total)
    } else {
        0
    }
    val target = if (hasTotal) (processed.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "scan-track-progress"
    )
    val sweepPhase = if (active && !paused) {
        val transition = rememberInfiniteTransition(label = "scan-track-motion")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "scan-track-shimmer"
        )
        phase
    } else {
        0f
    }

    val colors = MaterialTheme.colorScheme
    val trackColor = colors.surfaceContainerHighest
    val trackShape = RoundedCornerShape(50)
    val fillPath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(trackShape)
            .border(0.5.dp, colors.outlineVariant.copy(alpha = 0.25f), trackShape)
            .semantics {
                if (active) {
                    progressBarRangeInfo = if (hasTotal) {
                        ProgressBarRangeInfo(target, 0f..1f)
                    } else {
                        ProgressBarRangeInfo.Indeterminate
                    }
                    contentDescription = if (paused) "Scan paused" else "Scan progress"
                } else {
                    contentDescription = when {
                        paused -> "Scan paused"
                        hasTotal && processed >= total -> "Scan complete"
                        else -> "Scan ready"
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.height / 2f
            val corner = CornerRadius(radius, radius)
            drawRoundRect(color = trackColor, cornerRadius = corner)

            if (active && !paused && !hasTotal) {
                val barWidth = (size.width * 0.30f).coerceAtLeast(size.height)
                val startX = (-barWidth) + sweepPhase * (size.width + barWidth)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            colors.primary.copy(alpha = 0.72f),
                            colors.tertiary,
                            colors.primary
                        ),
                        startX = startX,
                        endX = startX + barWidth
                    ),
                    topLeft = Offset(startX, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = corner
                )
                return@Canvas
            }

            val fillWidth = (size.width * animatedProgress).coerceIn(0f, size.width)
            if (fillWidth <= 0.5f) return@Canvas

            val fillBrush = if (paused) {
                Brush.horizontalGradient(
                    colors = listOf(
                        colors.secondary,
                        colors.secondary.copy(alpha = 0.85f)
                    ),
                    startX = 0f,
                    endX = fillWidth.coerceAtLeast(1f)
                )
            } else {
                Brush.horizontalGradient(
                    colors = listOf(colors.primary, colors.tertiary),
                    startX = 0f,
                    endX = fillWidth.coerceAtLeast(1f)
                )
            }

            fillPath.reset()
            fillPath.addRoundRect(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = fillWidth,
                    bottom = size.height,
                    cornerRadius = corner
                )
            )

            clipPath(fillPath) {
                drawRect(brush = fillBrush, size = Size(fillWidth, size.height))
                if (active && !paused && target < 0.999f) {
                    val sheenWidth = (size.width * 0.22f).coerceAtLeast(24.dp.toPx())
                    val sheenCenter = -sheenWidth + sweepPhase * (fillWidth + sheenWidth * 2f)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.24f),
                                Color.Transparent
                            ),
                            start = Offset(sheenCenter - sheenWidth * 0.5f, 0f),
                            end = Offset(sheenCenter + sheenWidth * 0.5f, size.height)
                        ),
                        size = Size(fillWidth, size.height)
                    )
                    val tipWidth = 10.dp.toPx().coerceAtMost(fillWidth)
                    val tipLeft = (fillWidth - tipWidth).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.38f)
                            ),
                            startX = tipLeft,
                            endX = fillWidth
                        ),
                        topLeft = Offset(tipLeft, 0f),
                        size = Size(tipWidth, size.height)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ScanProgressCard(
    title: String,
    active: Boolean,
    count: Int,
    total: Int,
    modifier: Modifier = Modifier,
    baseline: Int = 0,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    paused: Boolean = false,
    subtitle: String? = null,
    failedCount: Int = 0
) {
    val colors = MaterialTheme.colorScheme
    val hasTotal = total > 0
    val processed = if (hasTotal) {
        (count.coerceAtLeast(0) + failedCount.coerceAtLeast(0)).coerceIn(0, total)
    } else {
        0
    }
    val isComplete = !active && !paused && hasTotal && processed >= total
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active, paused) { if (active || paused) expanded = false }
    val showDetails = active || paused || expanded
    val resolvedSubtitle = subtitle ?: when {
        paused -> "Paused · Ready to resume"
        active && !hasTotal -> "Preparing photo library…"
        active -> "Processing on device"
        isComplete -> "Up to date"
        else -> "Ready"
    }
    val borderColor = if (active && !paused) {
        colors.primary.copy(alpha = 0.28f)
    } else {
        colors.outlineVariant.copy(alpha = 0.35f)
    }

    Surface(
        modifier = modifier.testTag("scan-progress-card").animateContentSize(tween(180)),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = if (showDetails) 14.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScanStatusIndicator(
                    active = active,
                    paused = paused,
                    complete = isComplete
                )
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showDetails && (hasTotal || active || paused)) {
                    ScanPercentagePill(
                        count = count,
                        total = total,
                        active = active,
                        paused = paused,
                        failedCount = failedCount
                    )
                }
                if (showDetails && actionLabel != null && onAction != null) {
                    ScanActionPill(
                        label = actionLabel,
                        active = active && !paused,
                        onClick = onAction
                    )
                }
                if (!active && !paused) {
                    IconButton({ expanded = !expanded }) {
                        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            if (expanded) "Hide scan details" else "Show scan details")
                    }
                }
            }

            if (showDetails) {
            ScanProgressTrack(
                active = active,
                paused = paused,
                count = count,
                total = total,
                failedCount = failedCount
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = resolvedSubtitle,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (hasTotal) {
                    LiveScanCounter(count = count, total = total, baseline = baseline)
                }
            }
            }
        }
    }
}
