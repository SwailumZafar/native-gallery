package com.example.nativegallery.ui

import com.example.nativegallery.data.NormalizedCropRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Resize from a corner while the opposite corner and portrait proportions stay fixed. */
internal fun resizePortraitCrop(crop: NormalizedCropRect, movingRight: Boolean, movingBottom: Boolean,
    deltaX: Float, deltaY: Float, normalizedAspect: Float): NormalizedCropRect {
    val ratio = normalizedAspect.coerceIn(.02f, 50f)
    val width = crop.right - crop.left
    val dx = if (movingRight) deltaX else -deltaX
    val dy = (if (movingBottom) deltaY else -deltaY) * ratio
    val desired = width + if (abs(dx) >= abs(dy)) dx else dy
    val anchorX = if (movingRight) crop.left else crop.right
    val anchorY = if (movingBottom) crop.top else crop.bottom
    val maxWidth = min(if (movingRight) 1f-anchorX else anchorX, (if (movingBottom) 1f-anchorY else anchorY) * ratio)
    val nextWidth = desired.coerceIn(max(.08f, .08f * ratio).coerceAtMost(maxWidth), maxWidth)
    val nextHeight = nextWidth / ratio
    val left = if (movingRight) anchorX else anchorX-nextWidth
    val top = if (movingBottom) anchorY else anchorY-nextHeight
    return NormalizedCropRect(left, top, left+nextWidth, top+nextHeight)
}
