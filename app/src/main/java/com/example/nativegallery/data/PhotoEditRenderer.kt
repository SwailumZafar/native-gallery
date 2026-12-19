package com.example.nativegallery.data

import android.graphics.*
import kotlin.math.*

internal data class PhotoEditGeometry(val matrix: Matrix, val width: Int, val height: Int) {
    fun sourcePoint(x: Float, y: Float, sourceWidth: Int, sourceHeight: Int): NormalizedEditPoint {
        val inverse = Matrix()
        if (!matrix.invert(inverse)) return NormalizedEditPoint(0f, 0f)
        val points = floatArrayOf(x * width, y * height)
        inverse.mapPoints(points)
        return NormalizedEditPoint((points[0] / sourceWidth).coerceIn(0f, 1f), (points[1] / sourceHeight).coerceIn(0f, 1f))
    }

    companion object {
        fun create(width: Int, height: Int, recipe: PhotoEditRecipe): PhotoEditGeometry {
            val rotation = ((recipe.rotationDegrees % 360) + 360) % 360
            val matrix = Matrix().apply { setRotate(rotation.toFloat()) }
            val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
            matrix.mapRect(bounds)
            matrix.postTranslate(-bounds.left, -bounds.top)
            val outWidth = bounds.width().roundToInt().coerceAtLeast(1)
            val outHeight = bounds.height().roundToInt().coerceAtLeast(1)
            matrix.postScale(if (recipe.flipHorizontal) -1f else 1f, if (recipe.flipVertical) -1f else 1f, outWidth / 2f, outHeight / 2f)
            val degrees = recipe.straightenDegrees.coerceIn(-30f, 30f)
            if (degrees != 0f) {
                val radians = Math.toRadians(abs(degrees).toDouble())
                val zoom = max(cos(radians) + outHeight.toDouble() / outWidth * sin(radians), cos(radians) + outWidth.toDouble() / outHeight * sin(radians)).toFloat()
                matrix.postRotate(degrees, outWidth / 2f, outHeight / 2f)
                matrix.postScale(zoom, zoom, outWidth / 2f, outHeight / 2f)
            }
            val horizontal = recipe.perspectiveHorizontal.coerceIn(-1f, 1f) * outWidth * .3f
            val vertical = recipe.perspectiveVertical.coerceIn(-1f, 1f) * outHeight * .3f
            if (horizontal != 0f || vertical != 0f) {
                val w = outWidth.toFloat(); val h = outHeight.toFloat()
                val source = floatArrayOf(max(horizontal, 0f), max(vertical, 0f),
                    w - max(horizontal, 0f), max(-vertical, 0f), w - max(-horizontal, 0f), h - max(-vertical, 0f),
                    max(-horizontal, 0f), h - max(vertical, 0f))
                val perspective = Matrix()
                if (perspective.setPolyToPoly(source, 0, floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, 4)) matrix.postConcat(perspective)
            }
            val crop = recipe.cropRect?.sanitized() ?: NormalizedCropRect.Full
            val left = floor(crop.left * outWidth).toInt().coerceIn(0, outWidth - 1)
            val top = floor(crop.top * outHeight).toInt().coerceIn(0, outHeight - 1)
            val right = ceil(crop.right * outWidth).toInt().coerceIn(left + 1, outWidth)
            val bottom = ceil(crop.bottom * outHeight).toInt().coerceIn(top + 1, outHeight)
            matrix.postTranslate(-left.toFloat(), -top.toFloat())
            return PhotoEditGeometry(matrix, right - left, bottom - top)
        }
    }
}

internal fun photoFilterMatrix(filter: PhotoEditFilter, strength: Float = 1f): ColorMatrix {
    val values = when (filter) {
        PhotoEditFilter.Original -> ColorMatrix().array
        PhotoEditFilter.Vivid -> ColorMatrix().apply { setSaturation(1.28f) }.array
        PhotoEditFilter.Mono -> ColorMatrix().apply { setSaturation(0f) }.array
        PhotoEditFilter.Noir -> floatArrayOf(.28f,.93f,.09f,0f,-18f, .28f,.93f,.09f,0f,-18f, .28f,.93f,.09f,0f,-18f, 0f,0f,0f,1f,0f)
        PhotoEditFilter.Warm -> floatArrayOf(1.08f,0f,0f,0f,8f, 0f,1.02f,0f,0f,2f, 0f,0f,.9f,0f,0f, 0f,0f,0f,1f,0f)
        PhotoEditFilter.Cool -> floatArrayOf(.92f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1.1f,0f,6f, 0f,0f,0f,1f,0f)
        PhotoEditFilter.Sepia -> floatArrayOf(.393f,.769f,.189f,0f,0f, .349f,.686f,.168f,0f,0f, .272f,.534f,.131f,0f,0f, 0f,0f,0f,1f,0f)
        PhotoEditFilter.Fade -> floatArrayOf(.88f,0f,0f,0f,16f, 0f,.88f,0f,0f,16f, 0f,0f,.88f,0f,16f, 0f,0f,0f,1f,0f)
    }
    val identity = ColorMatrix().array
    val amount = strength.coerceIn(0f, 1f)
    return ColorMatrix(FloatArray(20) { identity[it] + (values[it] - identity[it]) * amount })
}

/** The same renderer serves preview and export. Scratch storage is reused between preview frames. */
internal class PhotoEditRenderer(private val source: Bitmap, private val model: java.io.File? = null) {
    private var repaired: Bitmap? = null
    private var applied = emptyList<PhotoRepair>()

    private fun basePhoto(repairs: List<PhotoRepair>, checkpoint: () -> Unit): Bitmap {
        if (repairs.isEmpty()) return source
        val previous = repaired
        if (previous != null && applied == repairs) return previous
        val extend = previous != null && repairs.take(applied.size) == applied
        val next = (if (extend) previous!! else source).copy(Bitmap.Config.ARGB_8888, true)
        try {
            for (i in (if (extend) applied.size else 0) until repairs.size) {
                checkpoint()
                applyRepair(next, repairs[i], model, checkpoint)
            }
        } catch (failure: Throwable) {
            next.recycle()
            throw failure
        }
        previous?.recycle()
        applied = repairs
        repaired = next
        return next
    }

    var portraitMask: Bitmap? = null
    private val working = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    fun render(recipe: PhotoEditRecipe, target: Bitmap? = null, checkpoint: () -> Unit = {}): Bitmap {
        checkpoint()
        val adjustments = recipe.adjustments
        val gain = 2f.pow(adjustments.exposure.coerceIn(-2f, 2f))
        val contrast = 1f + adjustments.contrast.coerceIn(-1f, 1f) * .8f
        val offset = adjustments.brightness.coerceIn(-1f, 1f) * 100f + 127.5f * (1f - contrast)
        val warmth = adjustments.warmth.coerceIn(-1f, 1f) * .18f
        val matrix = photoFilterMatrix(recipe.filter, recipe.filterStrength)
        matrix.postConcat(ColorMatrix().apply { setSaturation(1f + adjustments.saturation.coerceIn(-1f, 1f)) })
        matrix.postConcat(ColorMatrix(floatArrayOf(
            gain*contrast*(1f+warmth),0f,0f,0f,offset, 0f,gain*contrast,0f,0f,offset,
            0f,0f,gain*contrast*(1f-warmth),0f,offset, 0f,0f,0f,1f,0f)))
        val canvas = Canvas(working)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.drawBitmap(basePhoto(recipe.repairs, checkpoint), 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) })
        if (adjustments.highlights != 0f || adjustments.shadows != 0f) {
            val lut = IntArray(256) { value ->
                val x = value / 255f
                ((x + adjustments.shadows.coerceIn(-1f,1f) * .3f * (1f-x).pow(2) +
                    adjustments.highlights.coerceIn(-1f,1f) * .3f * x*x) * 255f).roundToInt().coerceIn(0,255)
            }
            val row = IntArray(working.width)
            for (y in 0 until working.height) {
                if (y % 16 == 0) checkpoint()
                working.getPixels(row,0,working.width,0,y,working.width,1)
                row.indices.forEach { x -> val c=row[x]; row[x]=Color.argb(Color.alpha(c),lut[Color.red(c)],lut[Color.green(c)],lut[Color.blue(c)]) }
                working.setPixels(row,0,working.width,0,y,working.width,1)
            }
        }
        if (adjustments.sharpness > 0f) sharpen(working, adjustments.sharpness.coerceIn(0f,1f), checkpoint)
        recipe.backgroundColor?.let { background ->
            val mask = requireNotNull(portraitMask) { "The portrait mask is not ready." }
            canvas.drawBitmap(mask, null, Rect(0, 0, working.width, working.height),
                Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
            canvas.drawColor(background, PorterDuff.Mode.DST_OVER)
        }
        recipe.strokes.forEach { stroke -> checkpoint(); drawPhotoMarkup(canvas, working, stroke) }
        val geometry = PhotoEditGeometry.create(working.width, working.height, recipe)
        val output = target?.takeIf { !it.isRecycled && it.width == geometry.width && it.height == geometry.height }
            ?: Bitmap.createBitmap(geometry.width, geometry.height, Bitmap.Config.ARGB_8888)
        Canvas(output).apply {
            drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            drawBitmap(working, geometry.matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        return output
    }
    fun close() { repaired?.recycle(); working.recycle() }
}

private fun sharpen(bitmap: Bitmap, amount: Float, checkpoint: () -> Unit) {
    val width=bitmap.width; val height=bitmap.height
    if(width<3 || height<3) return
    var previous=IntArray(width); var current=IntArray(width); var next=IntArray(width)
    val output=IntArray(width)
    bitmap.getPixels(previous,0,width,0,0,width,1); bitmap.getPixels(current,0,width,0,1,width,1)
    for(y in 1 until height-1) {
        if(y%16==0) checkpoint()
        bitmap.getPixels(next,0,width,0,y+1,width,1)
        current.copyInto(output)
        for(x in 1 until width-1) {
            fun channel(shift: Int): Int {
                fun get(c:Int)=(c shr shift) and 255
                val center=get(current[x]); val neighbors=get(previous[x])+get(next[x])+get(current[x-1])+get(current[x+1])
                return (center + amount*(center-neighbors/4f)).roundToInt().coerceIn(0,255)
            }
            output[x]=Color.argb(Color.alpha(current[x]),channel(16),channel(8),channel(0))
        }
        bitmap.setPixels(output,0,width,0,y,width,1)
        val reusable=previous; previous=current; current=next; next=reusable
    }
}

internal fun drawPhotoMarkup(canvas: Canvas, bitmap: Bitmap, stroke: PhotoEditStroke) {
    if(stroke.points.isEmpty()) return
    val first=stroke.points.first(); val last=stroke.points.last()
    val x1=first.x*bitmap.width; val y1=first.y*bitmap.height; val x2=last.x*bitmap.width; val y2=last.y*bitmap.height
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=stroke.color; style=Paint.Style.STROKE; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
        strokeWidth=max(bitmap.width,bitmap.height)*stroke.widthFraction.coerceIn(.001f,.15f)
    }
    val box=RectF(min(x1,x2),min(y1,y2),max(x1,x2),max(y1,y2))
    when(stroke.kind) {
        PhotoMarkupKind.Text -> {
            paint.style=Paint.Style.FILL; paint.textSize=max(bitmap.width,bitmap.height)*stroke.widthFraction.coerceIn(.015f,.15f)
            paint.typeface=Typeface.create(Typeface.DEFAULT,Typeface.BOLD)
            canvas.drawText(stroke.text.take(120),x1,y1+paint.textSize,paint)
        }
        PhotoMarkupKind.Rectangle -> canvas.drawRect(box,paint)
        PhotoMarkupKind.Ellipse -> canvas.drawOval(box,paint)
        PhotoMarkupKind.Arrow -> {
            canvas.drawLine(x1,y1,x2,y2,paint)
            val angle=atan2(y2-y1,x2-x1); val length=max(paint.strokeWidth*4f,min(bitmap.width,bitmap.height)*.035f)
            for(side in listOf(-1,1)) canvas.drawLine(x2,y2,x2-length*cos(angle+side*.5f),y2-length*sin(angle+side*.5f),paint)
        }
        PhotoMarkupKind.Pen -> {
            if(stroke.points.size==1) canvas.drawPoint(x1,y1,paint) else {
                val path=Path().apply { moveTo(x1,y1); stroke.points.drop(1).forEach { lineTo(it.x*bitmap.width,it.y*bitmap.height) } }
                canvas.drawPath(path,paint)
            }
        }
        PhotoMarkupKind.Pixelate, PhotoMarkupKind.Blur -> {
            val region=Rect(floor(box.left).toInt().coerceIn(0,bitmap.width-1),floor(box.top).toInt().coerceIn(0,bitmap.height-1),
                ceil(box.right).toInt().coerceIn(1,bitmap.width),ceil(box.bottom).toInt().coerceIn(1,bitmap.height))
            if(region.width()<2 || region.height()<2) return
            if(stroke.kind==PhotoMarkupKind.Pixelate) drawPixelatedRegion(canvas,bitmap,region,(32-24*stroke.strength.coerceIn(0f,1f)).roundToInt())
            else drawBlurredRegion(canvas,bitmap,region,stroke.strength)
        }
    }
}

internal fun drawPixelatedRegion(canvas: Canvas, source: Bitmap, box: Rect, columns: Int = 8) {
    val small=Bitmap.createBitmap(columns.coerceAtLeast(2),columns.coerceAtLeast(2),Bitmap.Config.ARGB_8888)
    try {
        Canvas(small).drawBitmap(source,box,Rect(0,0,small.width,small.height),Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.drawBitmap(small,null,box,Paint().apply { isFilterBitmap=false })
    } finally { small.recycle() }
}

private fun drawBlurredRegion(canvas: Canvas, source: Bitmap, box: Rect, strength: Float) {
    val side=48
    val small=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
    try {
        Canvas(small).drawBitmap(source,box,Rect(0,0,side,side),Paint(Paint.FILTER_BITMAP_FLAG))
        var pixels=IntArray(side*side); small.getPixels(pixels,0,side,0,0,side,side)
        var output=IntArray(pixels.size); val radius=(2+strength.coerceIn(0f,1f)*5).roundToInt()
        repeat(3) {
            for(y in 0 until side) for(x in 0 until side) {
                var r=0;var g=0;var b=0;var a=0;var count=0
                for(yy in max(0,y-radius)..min(side-1,y+radius)) for(xx in max(0,x-radius)..min(side-1,x+radius)) {
                    val c=pixels[yy*side+xx];r+=Color.red(c);g+=Color.green(c);b+=Color.blue(c);a+=Color.alpha(c);count++
                }
                output[y*side+x]=Color.argb(a/count,r/count,g/count,b/count)
            }
            val old=pixels;pixels=output;output=old
        }
        small.setPixels(pixels,0,side,0,0,side,side)
        canvas.drawBitmap(small,null,box,Paint(Paint.FILTER_BITMAP_FLAG))
    } finally {small.recycle()}
}
