package com.example.nativegallery.data

import kotlin.math.abs
import kotlin.math.sqrt

internal data class BurstPhotoQuality(val sharpness: Float, val exposure: Float, val score: Float) {
    val reason: String get() = when {
        sharpness >= 0.35f && exposure >= 0.65f -> "Clear details and balanced light"
        sharpness >= 0.35f -> "Clearer details"
        exposure >= 0.65f -> "More balanced light"
        else -> "Best available balance of detail and light"
    }
}

/** Comparable small previews, with no face inference or full-resolution analysis. */
internal fun burstPhotoQuality(pixels: IntArray, width: Int, height: Int): BurstPhotoQuality {
    if (width < 3 || height < 3 || pixels.size.toLong() < width.toLong() * height) return BurstPhotoQuality(0f, 0f, 0f)
    fun luma(index: Int): Int {
        val c = pixels[index]
        return (((c shr 16) and 255) * 54 + ((c shr 8) and 255) * 183 + (c and 255) * 19) / 256
    }
    var edges = 0.0; var sum = 0.0; var clipped = 0; var count = 0
    for (y in 1 until height) for (x in 1 until width) {
        val at = y * width + x
        val light = luma(at)
        val dx = light - luma(at - 1); val dy = light - luma(at - width)
        edges += dx * dx + dy * dy; sum += light; count++
        if (light < 16 || light > 244) clipped++
    }
    val sharpness = (sqrt(edges / (count * 2)) / 40.0).coerceIn(0.0, 1.0)
    val exposure = (1.0 - abs(sum / count - 128.0) / 128.0).coerceIn(0.0, 1.0)
    val score = (sharpness * 0.8 + exposure * 0.2) * (0.4 + exposure * 0.6) * (1.0 - clipped.toDouble() / count * 0.5)
    return BurstPhotoQuality(sharpness.toFloat(), exposure.toFloat(), score.toFloat())
}
