package com.example.nativegallery.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import java.io.File
import kotlin.math.*
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo

/** Width is relative to the shorter source edge. Closed shapes come from tap selection. */
data class RepairStroke(val points: List<NormalizedEditPoint>, val width: Float, val closed: Boolean = false)
data class PhotoRepair(val strokes: List<RepairStroke>, val useAi: Boolean)

internal fun drawRepairMask(canvas: Canvas, width: Int, height: Int, strokes: List<RepairStroke>, ink: Int = Color.WHITE) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ink
    }
    for (stroke in strokes) {
        val start = stroke.points.firstOrNull() ?: continue
        paint.strokeWidth = max(1f, min(width, height) * stroke.width)
        if (stroke.points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(start.x * width, start.y * height, paint.strokeWidth / 2, paint)
        } else {
            val path = Path()
            path.moveTo(start.x * width, start.y * height)
            for (i in 1 until stroke.points.size) {
                val p = stroke.points[i]
                path.lineTo(p.x * width, p.y * height)
            }
            if (stroke.closed) path.close()
            paint.style = if (stroke.closed) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            canvas.drawPath(path, paint)
        }
    }
}

/** Segment on a small copy. The chosen contour, not the guess, is replayed on export. */
internal fun selectRepairObject(source: Bitmap, seed: NormalizedEditPoint): RepairStroke? {
    check(PhotoAnalysisWork.ensureOpenCvSingleThread())
    val scale = min(1f, 420f / max(source.width, source.height))
    val w = (source.width * scale).roundToInt().coerceAtLeast(1)
    val h = (source.height * scale).roundToInt().coerceAtLeast(1)
    if (min(w, h) < 16) return null
    val image = Bitmap.createScaledBitmap(source, w, h, true)
    val rgb = Mat()
    val labels = Mat(h, w, CvType.CV_8UC1, Scalar(Imgproc.GC_PR_BGD.toDouble()))
    val bg = Mat()
    val fg = Mat()
    val contours = mutableListOf<MatOfPoint>()
    val hierarchy = Mat()
    try {
        Utils.bitmapToMat(image, rgb)
        Imgproc.cvtColor(rgb, rgb, Imgproc.COLOR_RGBA2RGB)
        Imgproc.GaussianBlur(rgb, rgb, Size(3.0, 3.0), 0.0)
        val point = Point((seed.x * (w - 1)).toDouble(), (seed.y * (h - 1)).toDouble())
        val radius = min(w, h)
        Imgproc.rectangle(labels, Point(0.0, 0.0), Point(w - 1.0, h - 1.0), Scalar(0.0), 3)
        Imgproc.circle(labels, point, radius / 6, Scalar(Imgproc.GC_PR_FGD.toDouble()), -1)
        Imgproc.circle(labels, point, max(2, radius / 65), Scalar(Imgproc.GC_FGD.toDouble()), -1)
        Imgproc.grabCut(rgb, labels, org.opencv.core.Rect(), bg, fg, 3, Imgproc.GC_INIT_WITH_MASK)
        // The low bit distinguishes both foreground labels.
        val ones = Mat.ones(h, w, CvType.CV_8UC1)
        try { Core.bitwise_and(labels, ones, labels) } finally { ones.release() }
        Imgproc.findContours(labels, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        for (contour in contours) {
            val area = Imgproc.contourArea(contour)
            if (area < max(24.0, w * h * .001) || area > w * h * .64) continue
            val outline = MatOfPoint2f(*contour.toArray())
            try {
                if (Imgproc.pointPolygonTest(outline, point, false) >= 0) {
                    return RepairStroke(contour.toArray().map {
                        NormalizedEditPoint(it.x.toFloat() / w, it.y.toFloat() / h)
                    }, .024f, closed = true)
                }
            } finally { outline.release() }
        }
        return null
    } finally {
        contours.forEach { it.release() }
        listOf(rgb, labels, bg, fg, hierarchy).forEach { it.release() }
        if (image !== source) image.recycle()
    }
}

private fun quickFill(patch: Bitmap, mask: Bitmap) {
    check(PhotoAnalysisWork.ensureOpenCvSingleThread())
    val image = Mat()
    val hole = Mat()
    val result = Mat()
    try {
        Utils.bitmapToMat(patch, image)
        Utils.bitmapToMat(mask, hole)
        Core.extractChannel(hole, hole, 3)
        Imgproc.cvtColor(image, image, Imgproc.COLOR_RGBA2RGB)
        Photo.inpaint(image, hole, result, 4.0, Photo.INPAINT_TELEA)
        Utils.matToBitmap(result, patch)
    } finally {
        image.release()
        hole.release()
        result.release()
    }
}

/** Limit native allocations to the selected neighbourhood. Never rescale unselected pixels. */
internal fun applyRepair(target: Bitmap, repair: PhotoRepair, model: File?, checkpoint: () -> Unit) {
    val w = target.width
    val h = target.height
    val bounds = Rect(w, h, 0, 0)
    for (stroke in repair.strokes) {
        val radius = ceil(stroke.width * min(w, h) / 2f).toInt() + 1
        for (point in stroke.points) {
            val x = (point.x * w).roundToInt()
            val y = (point.y * h).roundToInt()
            bounds.union(x - radius, y - radius, x + radius, y + radius)
        }
    }
    if (bounds.isEmpty) return
    val margin = max(32, max(bounds.width(), bounds.height()) / 2)
    bounds.inset(-margin, -margin)
    if (!bounds.intersect(0, 0, w, h)) return
    val maxSide = if (repair.useAi) 1024 else 1536
    val ratio = min(1f, maxSide.toFloat() / max(bounds.width(), bounds.height()))
    val pw = (bounds.width() * ratio).roundToInt().coerceAtLeast(1)
    val ph = (bounds.height() * ratio).roundToInt().coerceAtLeast(1)
    val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
    val mask = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
    try {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        Canvas(patch).drawBitmap(target, bounds, Rect(0, 0, pw, ph), paint)
        Canvas(mask).apply {
            scale(pw.toFloat() / bounds.width(), ph.toFloat() / bounds.height())
            translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            drawRepairMask(this, w, h, repair.strokes)
        }
        val pixels = IntArray(pw * ph)
        mask.getPixels(pixels, 0, pw, 0, 0, pw, ph)
        require(pixels.any { it != 0 } && pixels.count { it == 0 } > pw * ph / 20) {
            "Leave a little more background around the selection."
        }
        checkpoint()
        if (repair.useAi) RepairModel.fill(patch, pixels, requireNotNull(model))
        else quickFill(patch, mask)
        checkpoint()
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        Canvas(patch).drawBitmap(mask, 0f, 0f, paint)
        paint.xfermode = null
        Canvas(target).drawBitmap(patch, null, bounds, paint)
    } finally {
        mask.recycle()
        patch.recycle()
    }
}
