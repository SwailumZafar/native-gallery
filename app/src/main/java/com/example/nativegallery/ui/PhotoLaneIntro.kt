package com.example.nativegallery.ui

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.*

/** Shared timing keeps the assembly and the shutter continuous, including slow library starts. */
internal object PhotoLaneIntroMotion {
    const val AssemblyMillis = 1220L
    const val ApertureMillis = 880L
    const val TotalMillis = AssemblyMillis + ApertureMillis
    fun ease(value: Float): Float = 1f - (1f - value.coerceIn(0f, 1f)).pow(4)
    fun arrival(index: Int, millis: Long): Float {
        val t = ((millis - 80L - (index / 4) * 45L).toFloat() / 1050f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    fun offset(index: Int, distance: Float): Pair<Float, Float> = when (index % 4) {
        0 -> -distance to 0f
        1 -> 0f to -distance
        2 -> distance to 0f
        else -> 0f to distance
    }
}

/** Vector lettering and six iris blades; no video/bitmap decoding on the launch path. */
@Composable
internal fun PhotoLaneIntro(ready: Boolean, onFirstFrame: () -> Unit, onFinished: () -> Unit) {
    val context = LocalContext.current
    val latestFirstFrame = rememberUpdatedState(onFirstFrame)
    val latestFinished = rememberUpdatedState(onFinished)
    val reducedMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    var canReveal by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready) { canReveal = false; return@LaunchedEffect }
        // Submit the Gallery window behind the independent surface before opening the iris.
        repeat(2) { withFrameNanos { } }
        canReveal = true
    }
    AndroidView(
        factory = {
            PhotoLaneIntroSurfaceView(it, reducedMotion,
                onFirstFrame = { latestFirstFrame.value() },
                onFinished = { latestFinished.value() })
        },
        modifier = Modifier.fillMaxSize(),
        onReset = null,
        onRelease = { it.stopRendering() },
        update = { it.galleryReady = canReveal }
    )
}

internal class IntroPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-black", Typeface.BOLD) }
    private val blade = Path()
    private val cover = Path()
    private val palette = intArrayOf(0xFF53DCE9.toInt(), 0xFFFFD35C.toInt(), 0xFF6359EC.toInt(),
        0xFF263CC6.toInt(), 0xFFFF4F80.toInt())
    private val title = "Photo Lane"
    private val glyphs = Array(title.length) { Path() }
    private val advances = FloatArray(title.length)
    private val positions = FloatArray(title.length)
    private var preparedWidth = -1f
    private var baseline = 0f
    private var glyphHeight = 0f
    private var preparedHeight = -1f

    private fun prepare(width: Float, height: Float) {
        if (preparedWidth == width && preparedHeight == height) return
        preparedWidth = width; preparedHeight = height
        paint.textSize = 100f
        paint.textSize = 100f * width * .84f / paint.measureText(title)
        val metrics = paint.fontMetrics
        glyphHeight = metrics.descent - metrics.ascent
        baseline = height / 2f - (metrics.ascent + metrics.descent) / 2f
        var x = (width - paint.measureText(title)) / 2f
        for (index in title.indices) {
            positions[index] = x
            advances[index] = paint.measureText(title, index, index + 1)
            glyphs[index].reset()
            paint.getTextPath(title, index, index + 1, 0f, 0f, glyphs[index])
            x += advances[index]
        }
    }

    fun draw(canvas: android.graphics.Canvas, width: Float, height: Float, millis: Long, open: Float) {
        prepare(width, height)
        val p = PhotoLaneIntroMotion.ease(open)
        val cx = width / 2f
        val cy = height / 2f
        val outer = hypot(width, height) * 2f
        val inner = hypot(width, height) * .58f * p
        val rotation = (-30f + 32f * p) * PI.toFloat() / 180f
        // One continuous mask prevents subpixel gaps between adjacent blades.
        cover.reset()
        cover.fillType = Path.FillType.EVEN_ODD
        cover.addRect(0f, 0f, width, height, Path.Direction.CW)
        for (i in 0 until 6) {
            val angle = rotation + i * PI.toFloat() / 3f
            val x = cx + cos(angle) * inner
            val y = cy + sin(angle) * inner
            if (i == 0) cover.moveTo(x, y) else cover.lineTo(x, y)
        }
        cover.close()
        paint.style = Paint.Style.FILL
        paint.color = 0xFF0B0D16.toInt()
        paint.alpha = 255
        canvas.drawPath(cover, paint)
        for (i in 0 until 6) {
            val a = rotation + i * PI.toFloat() / 3f
            val b = a + PI.toFloat() / 3f
            blade.reset()
            blade.moveTo(cx + cos(a) * inner, cy + sin(a) * inner)
            blade.lineTo(cx + cos(a) * outer, cy + sin(a) * outer)
            blade.lineTo(cx + cos(b) * outer, cy + sin(b) * outer)
            blade.lineTo(cx + cos(b) * inner, cy + sin(b) * inner)
            blade.close()
            paint.style = Paint.Style.FILL
            paint.color = if (i % 2 == 0) 0xFF0B0D16.toInt() else 0xFF0D0F19.toInt()
            paint.alpha = 255
            canvas.drawPath(blade, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width / 1600f
            paint.color = 0xFF25283A.toInt()
            paint.alpha = (min(1f, open * 8f) * (1f - p) * 180).toInt()
            canvas.drawPath(blade, paint)
        }
        paint.style = Paint.Style.FILL
        for ((index, letter) in title.withIndex()) {
            if (letter != ' ') {
                val arrived = PhotoLaneIntroMotion.arrival(index, millis)
                val x = positions[index]
                val distance = when (index % 4) {
                    0 -> x + advances[index] + width * .06f
                    1 -> baseline + glyphHeight
                    2 -> width - x + width * .06f
                    else -> height - baseline + glyphHeight
                } * (1f - arrived)
                paint.color = palette[index % palette.size]
                paint.alpha = (255f * min(1f, arrived * 3f) * (1f - (open * 5f).coerceIn(0f, 1f))).toInt()
                canvas.save()
                when (index % 4) {
                    0 -> canvas.translate(x - distance, baseline)
                    1 -> canvas.translate(x, baseline - distance)
                    2 -> canvas.translate(x + distance, baseline)
                    else -> canvas.translate(x, baseline + distance)
                }
                canvas.drawPath(glyphs[index], paint)
                canvas.restore()
            }
        }
    }
}
