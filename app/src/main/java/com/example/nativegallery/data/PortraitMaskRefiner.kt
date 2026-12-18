package com.example.nativegallery.data

import android.graphics.Bitmap
import android.graphics.Color
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/** Refine the low-resolution model matte against the photo's edges, once per portrait. */
internal object PortraitMaskRefiner {
    fun create(source: Bitmap, width: Int, height: Int, confidence: FloatArray): Bitmap {
        check(OpenCVLoader.initLocal()) { "Portrait edge refinement could not start." }
        val factor = (768f / max(source.width, source.height)).coerceAtMost(1f)
        val guideBitmap = Bitmap.createScaledBitmap(source, (source.width * factor).toInt().coerceAtLeast(1),
            (source.height * factor).toInt().coerceAtLeast(1), true)
        val allocated = mutableListOf<Mat>()
        fun mat() = Mat().also { allocated += it }
        val raw = Mat(height, width, CvType.CV_32FC1).also { allocated += it }
        val kernel = Mat().also { allocated += it }
        try {
            raw.put(0, 0, confidence)
            val clean = mat(); val eroded = mat()
            Imgproc.erode(raw, eroded, kernel)
            Core.addWeighted(raw, .4, eroded, .6, 0.0, clean)
            val p = mat(); Imgproc.resize(clean, p, Size(guideBitmap.width.toDouble(), guideBitmap.height.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            val rgba = mat(); val gray = mat(); val guide = mat()
            Utils.bitmapToMat(guideBitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            gray.convertTo(guide, CvType.CV_32FC1, 1.0 / 255.0)
            val window = Size(11.0, 11.0)
            fun mean(input: Mat): Mat = mat().also { Imgproc.boxFilter(input, it, -1, window) }
            val meanI = mean(guide); val meanP = mean(p)
            val product = mat(); Core.multiply(guide, p, product)
            val covariance = mean(product)
            Core.multiply(meanI, meanP, product); Core.subtract(covariance, product, covariance)
            Core.multiply(guide, guide, product)
            val variance = mean(product)
            Core.multiply(meanI, meanI, product); Core.subtract(variance, product, variance)
            Core.add(variance, Scalar(.001), variance)
            val a = mat(); Core.divide(covariance, variance, a)
            val b = mat(); Core.multiply(a, meanI, product); Core.subtract(meanP, product, b)
            val meanA = mean(a); val meanB = mean(b)
            val result = mat(); Core.multiply(meanA, guide, result); Core.add(result, meanB, result)
            val alpha = FloatArray(guideBitmap.width * guideBitmap.height)
            result.get(0, 0, alpha)
            val pixels = IntArray(alpha.size) { index ->
                val t = ((alpha[index] - .12f) / .76f).coerceIn(0f, 1f)
                Color.argb((t * t * (3f - 2f * t) * 255f).toInt(), 255, 255, 255)
            }
            return Bitmap.createBitmap(pixels, guideBitmap.width, guideBitmap.height, Bitmap.Config.ARGB_8888)
        } finally {
            allocated.asReversed().forEach { it.release() }
            if (guideBitmap !== source) guideBitmap.recycle()
        }
    }
}
