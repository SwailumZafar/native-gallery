package com.example.nativegallery.data

import kotlin.math.abs
import kotlin.math.sqrt

/** Rank small existing face crops; no original-photo decode or additional inference is needed. */
internal fun faceCoverQuality(pixels: IntArray, width: Int, height: Int): Float {
    if (width < 3 || height < 3 || pixels.size < width * height) return 0f
    fun light(index: Int): Int {
        val color = pixels[index]
        return (((color shr 16) and 255) * 54 + ((color shr 8) and 255) * 183 + (color and 255) * 19) / 256
    }
    var sum = 0.0; var edges = 0.0; var clipped = 0; var count = 0
    for (y in maxOf(1, height / 8) until height * 7 / 8) for (x in maxOf(1, width / 8) until width * 7 / 8) {
        val at = y * width + x
        val value = light(at)
        val dx = value - light(at - 1); val dy = value - light(at - width)
        edges += dx * dx + dy * dy
        sum += value; count++
        if (value < 16 || value > 244) clipped++
    }
    if (count == 0) return 0f
    val exposure = (1.0 - abs(sum / count - 128.0) / 128.0).coerceIn(0.0, 1.0)
    val sharpness = (sqrt(edges / (count * 2)) / 40.0).coerceAtMost(1.0)
    return ((sharpness * 0.7 + 0.3) * exposure * (1.0 - clipped.toDouble() / count)).toFloat()
}
