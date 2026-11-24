package com.example.nativegallery.data

import kotlin.math.max

/** Reject tiny, clipped or implausible People candidates; privacy redaction keeps its own boxes. */
internal fun usablePeopleDetection(row: FloatArray, width: Int, height: Int): Boolean {
    if (row.size < 15 || width <= 0 || height <= 0) return false
    for (index in 0 until 15) if (!row[index].isFinite()) return false
    val x = row[0]; val y = row[1]; val w = row[2]; val h = row[3]
    if (row[14] < 0.95f || w < 24f || h < 24f || w / h !in 0.45f..1.9f) return false
    if (x < -w * 0.1f || y < -h * 0.1f || x + w > width + w * 0.1f || y + h > height + h * 0.1f) return false
    for (point in 4..12 step 2) {
        if (row[point] !in x - w * 0.1f..x + w * 1.1f || row[point + 1] !in y - h * 0.1f..y + h * 1.1f) return false
    }
    val eyeX = row[4] - row[6]; val eyeY = row[5] - row[7]
    val minimumEyes = max(6f, w * 0.1f)
    if (eyeX * eyeX + eyeY * eyeY < minimumEyes * minimumEyes) return false
    val eyeMidX = (row[4] + row[6]) / 2; val eyeMidY = (row[5] + row[7]) / 2
    val mouthX = (row[10] + row[12]) / 2 - eyeMidX; val mouthY = (row[11] + row[13]) / 2 - eyeMidY
    return mouthX * mouthX + mouthY * mouthY >= h * h * 0.0225f
}
