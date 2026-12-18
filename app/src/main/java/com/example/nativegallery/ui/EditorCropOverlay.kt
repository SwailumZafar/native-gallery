package com.example.nativegallery.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.NormalizedCropRect
import kotlin.math.hypot

private enum class CropDragHandle { Move, TopLeft, TopRight, BottomLeft, BottomRight }

@Composable
internal fun EditorCropOverlay(
    sourceAspect: Float,
    cropRect: NormalizedCropRect,
    interactive: Boolean,
    lockedAspect: Float? = null,
    onCropRectChange: (NormalizedCropRect) -> Unit
) {
    val latestCropRect by rememberUpdatedState(cropRect)
    val latestOnCropRectChange by rememberUpdatedState(onCropRectChange)
    val handleRadiusPx = with(LocalDensity.current) { 30.dp.toPx() }
    val borderWidthPx = with(LocalDensity.current) { 3.dp.toPx() }
    val gridWidthPx = with(LocalDensity.current) { 1.25.dp.toPx() }
    val handleLengthPx = with(LocalDensity.current) { 24.dp.toPx() }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .testTag("editor-crop-overlay")
            .pointerInput(interactive, sourceAspect, lockedAspect) {
                if (!interactive) return@pointerInput
                var dragHandle: CropDragHandle? = null
                detectDragGestures(
                    onDragStart = { point ->
                        val imageFrame = editorFittedImageRect(
                            containerWidth = size.width.toFloat(),
                            containerHeight = size.height.toFloat(),
                            sourceAspect = sourceAspect
                        )
                        val cropFrame = cropRectToFrame(latestCropRect, imageFrame)
                        dragHandle = findCropHandle(point, cropFrame, handleRadiusPx)
                    },
                    onDrag = { change, dragAmount ->
                        val handle = dragHandle ?: return@detectDragGestures
                        val imageFrame = editorFittedImageRect(
                            containerWidth = size.width.toFloat(),
                            containerHeight = size.height.toFloat(),
                            sourceAspect = sourceAspect
                        )
                        val next = if (lockedAspect != null && handle != CropDragHandle.Move) resizePortraitCrop(
                            latestCropRect,
                            handle == CropDragHandle.TopRight || handle == CropDragHandle.BottomRight,
                            handle == CropDragHandle.BottomLeft || handle == CropDragHandle.BottomRight,
                            dragAmount.x / imageFrame.width.coerceAtLeast(1f),
                            dragAmount.y / imageFrame.height.coerceAtLeast(1f), lockedAspect / sourceAspect
                        ) else adjustCropRect(
                            cropRect = latestCropRect,
                            handle = handle,
                            deltaX = dragAmount.x / imageFrame.width.coerceAtLeast(1f),
                            deltaY = dragAmount.y / imageFrame.height.coerceAtLeast(1f)
                        )
                        latestOnCropRectChange(next)
                        change.consume()
                    },
                    onDragEnd = { dragHandle = null },
                    onDragCancel = { dragHandle = null }
                )
            }
    ) {
        val imageFrame = editorFittedImageRect(size.width, size.height, sourceAspect)
        val cropFrame = cropRectToFrame(cropRect, imageFrame)
        val outlineInset = (borderWidthPx + gridWidthPx * 2f) / 2f
        val outlineFrame = insetCropOutlineFrame(cropFrame, imageFrame, outlineInset)
        val scrim = Color.Black.copy(alpha = if (interactive) 0.58f else 0.72f)

        drawRect(scrim, topLeft = imageFrame.topLeft, size = androidx.compose.ui.geometry.Size(imageFrame.width, cropFrame.top - imageFrame.top))
        drawRect(scrim, topLeft = Offset(imageFrame.left, cropFrame.bottom), size = androidx.compose.ui.geometry.Size(imageFrame.width, imageFrame.bottom - cropFrame.bottom))
        drawRect(scrim, topLeft = Offset(imageFrame.left, cropFrame.top), size = androidx.compose.ui.geometry.Size(cropFrame.left - imageFrame.left, cropFrame.height))
        drawRect(scrim, topLeft = Offset(cropFrame.right, cropFrame.top), size = androidx.compose.ui.geometry.Size(imageFrame.right - cropFrame.right, cropFrame.height))
        drawRect(
            color = Color.Black.copy(alpha = 0.72f),
            topLeft = outlineFrame.topLeft,
            size = androidx.compose.ui.geometry.Size(outlineFrame.width, outlineFrame.height),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = borderWidthPx + gridWidthPx * 2f)
        )
        drawRect(
            color = Color.White.copy(alpha = 0.94f),
            topLeft = outlineFrame.topLeft,
            size = androidx.compose.ui.geometry.Size(outlineFrame.width, outlineFrame.height),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = borderWidthPx)
        )

        if (interactive) {
            for (division in 1..2) {
                val fraction = division / 3f
                drawLine(
                    color = Color.White.copy(alpha = 0.72f),
                    start = Offset(outlineFrame.left + outlineFrame.width * fraction, outlineFrame.top),
                    end = Offset(outlineFrame.left + outlineFrame.width * fraction, outlineFrame.bottom),
                    strokeWidth = gridWidthPx
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.72f),
                    start = Offset(outlineFrame.left, outlineFrame.top + outlineFrame.height * fraction),
                    end = Offset(outlineFrame.right, outlineFrame.top + outlineFrame.height * fraction),
                    strokeWidth = gridWidthPx
                )
            }
            drawCropCorners(outlineFrame, handleLengthPx, borderWidthPx * 1.65f)
        }
    }
}

internal fun editorFittedImageRect(
    containerWidth: Float,
    containerHeight: Float,
    sourceAspect: Float
): Rect {
    val safeWidth = containerWidth.coerceAtLeast(1f)
    val safeHeight = containerHeight.coerceAtLeast(1f)
    val safeAspect = sourceAspect.coerceAtLeast(0.001f)
    val containerAspect = safeWidth / safeHeight
    return if (containerAspect > safeAspect) {
        val width = safeHeight * safeAspect
        val left = (safeWidth - width) / 2f
        Rect(left, 0f, left + width, safeHeight)
    } else {
        val height = safeWidth / safeAspect
        val top = (safeHeight - height) / 2f
        Rect(0f, top, safeWidth, top + height)
    }
}

private fun cropRectToFrame(cropRect: NormalizedCropRect, imageFrame: Rect): Rect {
    val safe = cropRect.sanitized()
    return Rect(
        left = imageFrame.left + safe.left * imageFrame.width,
        top = imageFrame.top + safe.top * imageFrame.height,
        right = imageFrame.left + safe.right * imageFrame.width,
        bottom = imageFrame.top + safe.bottom * imageFrame.height
    )
}

private fun insetCropOutlineFrame(frame: Rect, imageFrame: Rect, inset: Float): Rect {
    val safeInset = inset.coerceAtLeast(0f)
    return Rect(
        left = frame.left.coerceAtLeast(imageFrame.left + safeInset),
        top = frame.top.coerceAtLeast(imageFrame.top + safeInset),
        right = frame.right.coerceAtMost(imageFrame.right - safeInset),
        bottom = frame.bottom.coerceAtMost(imageFrame.bottom - safeInset)
    )
}

private fun editorFrameRect(
    containerWidth: Float,
    containerHeight: Float,
    sourceAspect: Float,
    cropRect: NormalizedCropRect?
): Rect {
    val imageFrame = editorFittedImageRect(containerWidth, containerHeight, sourceAspect)
    return cropRectToFrame(cropRect ?: NormalizedCropRect.Full, imageFrame)
}

private fun findCropHandle(point: Offset, cropFrame: Rect, radius: Float): CropDragHandle? {
    val corners = listOf(
        CropDragHandle.TopLeft to cropFrame.topLeft,
        CropDragHandle.TopRight to Offset(cropFrame.right, cropFrame.top),
        CropDragHandle.BottomLeft to Offset(cropFrame.left, cropFrame.bottom),
        CropDragHandle.BottomRight to cropFrame.bottomRight
    )
    val nearest = corners.minByOrNull { (_, corner) ->
        hypot(point.x - corner.x, point.y - corner.y)
    }
    if (nearest != null && hypot(point.x - nearest.second.x, point.y - nearest.second.y) <= radius) {
        return nearest.first
    }
    return CropDragHandle.Move.takeIf { cropFrame.contains(point) }
}

private fun adjustCropRect(
    cropRect: NormalizedCropRect,
    handle: CropDragHandle,
    deltaX: Float,
    deltaY: Float
): NormalizedCropRect {
    val safe = cropRect.sanitized()
    val minimumSize = 0.08f
    return when (handle) {
        CropDragHandle.Move -> {
            val width = safe.right - safe.left
            val height = safe.bottom - safe.top
            val left = (safe.left + deltaX).coerceIn(0f, 1f - width)
            val top = (safe.top + deltaY).coerceIn(0f, 1f - height)
            NormalizedCropRect(left, top, left + width, top + height)
        }
        CropDragHandle.TopLeft -> safe.copy(
            left = (safe.left + deltaX).coerceIn(0f, safe.right - minimumSize),
            top = (safe.top + deltaY).coerceIn(0f, safe.bottom - minimumSize)
        )
        CropDragHandle.TopRight -> safe.copy(
            right = (safe.right + deltaX).coerceIn(safe.left + minimumSize, 1f),
            top = (safe.top + deltaY).coerceIn(0f, safe.bottom - minimumSize)
        )
        CropDragHandle.BottomLeft -> safe.copy(
            left = (safe.left + deltaX).coerceIn(0f, safe.right - minimumSize),
            bottom = (safe.bottom + deltaY).coerceIn(safe.top + minimumSize, 1f)
        )
        CropDragHandle.BottomRight -> safe.copy(
            right = (safe.right + deltaX).coerceIn(safe.left + minimumSize, 1f),
            bottom = (safe.bottom + deltaY).coerceIn(safe.top + minimumSize, 1f)
        )
    }.sanitized(minimumSize)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCropCorners(
    frame: Rect,
    length: Float,
    strokeWidth: Float
) {
    val color = Color.White
    drawLine(color, frame.topLeft, Offset(frame.left + length, frame.top), strokeWidth)
    drawLine(color, frame.topLeft, Offset(frame.left, frame.top + length), strokeWidth)
    drawLine(color, Offset(frame.right, frame.top), Offset(frame.right - length, frame.top), strokeWidth)
    drawLine(color, Offset(frame.right, frame.top), Offset(frame.right, frame.top + length), strokeWidth)
    drawLine(color, Offset(frame.left, frame.bottom), Offset(frame.left + length, frame.bottom), strokeWidth)
    drawLine(color, Offset(frame.left, frame.bottom), Offset(frame.left, frame.bottom - length), strokeWidth)
    drawLine(color, frame.bottomRight, Offset(frame.right - length, frame.bottom), strokeWidth)
    drawLine(color, frame.bottomRight, Offset(frame.right, frame.bottom - length), strokeWidth)
}
