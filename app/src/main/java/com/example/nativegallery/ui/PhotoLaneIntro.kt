package com.example.nativegallery.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.*

/** Shared timing for the optical emblem reveal, wordmark lock, and 6-blade iris portal. */
internal object PhotoLaneIntroMotion {
    const val Title = "Photo Lane"
    const val AssemblyMillis = 680L
    const val ApertureMillis = 565L
    const val TotalMillis = AssemblyMillis + ApertureMillis
    private val revealEasing = androidx.compose.animation.core.CubicBezierEasing(0.20f, 0f, 0f, 1f)

    // The iris and the original 420 ms dimmer share a clock.
    fun revealColor(darkTheme: Boolean, aperture: Float): Int {
        val fraction = (aperture * ApertureMillis / 420f).coerceIn(0f, 1f)
        val alpha = (255f * .28f * (1f - revealEasing.transform(fraction))).roundToInt()
        return if (alpha == 0) 0 else (alpha shl 24) or (if (darkTheme) 0x07080D else 0xF5F7FC)
    }

    // A cold graphics pipeline can miss several vsyncs. Don't skip a whole
    // lettering cue on resume. Leave ordinary 30/60/120 Hz frame steps alone.
    fun frameStepNanos(delta: Long): Long = delta.coerceIn(0L, 34_000_000L)

    // Scale every cue together, including the final glint at 790 on the
    // original timeline. Shortening the surface lifetime alone clips that cue.
    private const val AssemblyTimelineMillis = 820L
    fun assemblyTime(elapsedMillis: Long): Long =
        elapsedMillis.coerceIn(0L, AssemblyMillis) * AssemblyTimelineMillis / AssemblyMillis

    fun easeOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val inv = 1f - c
        return 1f - inv * inv * inv
    }

    fun easeOutQuart(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val inv = 1f - c
        return 1f - inv * inv * inv * inv
    }

    fun easeInOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return if (c < 0.5f) 4f * c * c * c else 1f - (-2f * c + 2f).pow(3) / 2f
    }

    fun easeAperture(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun spanProgress(millis: Long, startMillis: Long, durationMillis: Long): Float =
        ((millis - startMillis).toFloat() / durationMillis.coerceAtLeast(1L)).coerceIn(0f, 1f)
}

/** Vector viewfinder emblem, typographic reveal, and six iris blades on an independent surface. */
@Composable
internal fun PhotoLaneIntro(
    ready: Boolean,
    darkTheme: Boolean = true,
    targetFrameRate: Float = 0f,
    onFirstFrame: () -> Unit,
    onFinished: () -> Unit
) {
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
            PhotoLaneIntroSurfaceView(
                context = it,
                reducedMotion = reducedMotion,
                darkTheme = darkTheme,
                onFirstFrame = { latestFirstFrame.value() },
                onFinished = { latestFinished.value() },
                targetFrameRate = targetFrameRate
            )
        },
        modifier = Modifier.fillMaxSize(),
        onReset = null,
        onRelease = { it.stopRendering() },
        update = { it.galleryReady = canReveal }
    )
}

internal class IntroPainter(private val darkTheme: Boolean = true) {
    private val bgColor = if (darkTheme) 0xFF07080D.toInt() else 0xFFF5F7FC.toInt()
    private val bladeStrokeColor = if (darkTheme) 0xFF8F9AB9.toInt() else 0xFF566681.toInt()
    private val rimStrokeColor = if (darkTheme) 0xFFBCC8E8.toInt() else 0xFF52617D.toInt()
    private val bladeShadowColor = if (darkTheme) 0xFF02040A.toInt() else 0xFF7C89A5.toInt()
    private val bladeHighlightColor = if (darkTheme) 0xFFDFE7FF.toInt() else 0xFFFFFFFF.toInt()
    private val bracketColor = if (darkTheme) 0xFF8C97B8.toInt() else 0xFF4F5B78.toInt()
    private val peakRimStrokeColor = if (darkTheme) 0x55C6C2FF else 0x55FFFFFF
    private val primaryWord = "Photo"
    private val secondaryWord = "Lane"

    private val primaryTypeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(Typeface.SANS_SERIF, 600, false)
    } else {
        Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val secondaryTypeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(Typeface.SANS_SERIF, 400, false)
    } else {
        Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val aperturePath = Path()
    private var aperturePrepared = false
    // Keep each stroked curve's raster bounds local to a single blade.
    private val apertureEdges = Array(6) { Path() }
    // The intro owns its translucent surface. Replace only the opening after
    // drawing the blades, so the GPU doesn't need an inverse clip on every draw.
    private val aperturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }
    private val bladePath = Path()
    private val badgePath = Path()
    private val clipPath = Path()
    private val backPeakPath = Path()
    private val frontPeakPath = Path()
    private val lanePath = Path()
    private val rimGlowPath = Path()
    private val textClipRect = RectF()
    private val badgeRect = RectF()
    private val accentRect = RectF()
    private val textBounds = Rect()

    private var preparedWidth = -1f
    private var preparedHeight = -1f
    private var unit = 0f
    private var cx = 0f
    private var centerY = 0f
    private var badgeSize = 0f
    private var badgeCorner = 0f
    private var badgeLeft = 0f
    private var badgeTop = 0f
    private var badgeCenterY = 0f
    private var wordBaseline = 0f
    private var wordVisualTop = 0f
    private var wordVisualBottom = 0f
    private var primaryWidth = 0f
    private var spaceWidth = 0f
    private var secondaryWidth = 0f
    private var totalWordWidth = 0f
    private var accentY = 0f
    private var accentHalfWidth = 0f
    private var accentHalfHeight = 0f

    private var backdropHaloShader: RadialGradient? = null
    private var skyShader: LinearGradient? = null
    private var sunShader: RadialGradient? = null
    private var backPeakShader: LinearGradient? = null
    private var frontPeakShader: LinearGradient? = null
    private var laneShader: LinearGradient? = null
    private var badgeBorderShader: LinearGradient? = null
    private var glintShader: LinearGradient? = null
    private var primaryWordShader: LinearGradient? = null
    private var secondaryWordShader: LinearGradient? = null
    private var accentShader: LinearGradient? = null
    private var bladeFillShaders = emptyArray<LinearGradient>()
    private var originalBladeShader: LinearGradient? = null
    private var apertureFeatherShader: RadialGradient? = null
    private val shaderMatrix = Matrix()

    private fun prepare(width: Float, height: Float) {
        if (preparedWidth == width && preparedHeight == height) return
        preparedWidth = width
        preparedHeight = height
        unit = min(width, height).coerceAtLeast(1f)
        cx = width * 0.5f
        centerY = height * 0.485f

        badgeSize = unit * 0.195f
        badgeCorner = badgeSize * 0.27f
        badgeLeft = cx - badgeSize * 0.5f
        badgeCenterY = centerY - unit * 0.105f
        badgeTop = badgeCenterY - badgeSize * 0.5f
        badgeRect.set(badgeLeft, badgeTop, badgeLeft + badgeSize, badgeTop + badgeSize)

        badgePath.reset()
        badgePath.addRoundRect(badgeRect, badgeCorner, badgeCorner, Path.Direction.CW)

        val s = badgeSize / 108f
        backPeakPath.reset()
        backPeakPath.moveTo(-18f * s, 114f * s)
        backPeakPath.lineTo(34f * s, 31f * s)
        backPeakPath.quadTo(38f * s, 25f * s, 42f * s, 31f * s)
        backPeakPath.lineTo(104f * s, 114f * s)
        backPeakPath.close()

        rimGlowPath.reset()
        rimGlowPath.moveTo(34f * s, 31f * s)
        rimGlowPath.quadTo(38f * s, 25f * s, 42f * s, 31f * s)
        rimGlowPath.lineTo(74f * s, 74f * s)

        frontPeakPath.reset()
        frontPeakPath.moveTo(36f * s, 114f * s)
        frontPeakPath.lineTo(75f * s, 50f * s)
        frontPeakPath.quadTo(79f * s, 44f * s, 84f * s, 50f * s)
        frontPeakPath.lineTo(126f * s, 114f * s)
        frontPeakPath.close()

        lanePath.reset()
        lanePath.moveTo(28f * s, 122f * s)
        lanePath.cubicTo(20f * s, 94f * s, 71f * s, 85f * s, 72f * s, 70f * s)
        lanePath.cubicTo(73f * s, 61f * s, 63f * s, 57f * s, 57f * s, 53f * s)
        lanePath.cubicTo(76f * s, 57f * s, 87f * s, 64f * s, 84f * s, 74f * s)
        lanePath.cubicTo(80f * s, 92f * s, 49f * s, 96f * s, 52f * s, 122f * s)
        lanePath.close()

        // Measure and fit editorial typography cleanly against unit dimension.
        val targetWordWidth = unit * 0.44f
        wordPaint.textSize = 100f
        wordPaint.typeface = primaryTypeface
        val p100 = wordPaint.measureText(primaryWord)
        val sp100 = wordPaint.measureText(" ") * 0.78f
        wordPaint.typeface = secondaryTypeface
        val s100 = wordPaint.measureText(secondaryWord)
        val raw100 = (p100 + sp100 + s100).coerceAtLeast(1f)
        val textSize = 100f * targetWordWidth / raw100
        wordPaint.textSize = textSize

        wordPaint.typeface = primaryTypeface
        primaryWidth = wordPaint.measureText(primaryWord)
        spaceWidth = wordPaint.measureText(" ") * 0.78f
        wordPaint.getTextBounds(primaryWord, 0, primaryWord.length, textBounds)
        wordVisualTop = textBounds.top.toFloat()
        wordVisualBottom = textBounds.bottom.toFloat()

        wordPaint.typeface = secondaryTypeface
        secondaryWidth = wordPaint.measureText(secondaryWord)
        totalWordWidth = primaryWidth + spaceWidth + secondaryWidth

        val titleCenterY = centerY + unit * 0.102f
        wordBaseline = titleCenterY - (wordVisualTop + wordVisualBottom) * 0.5f

        accentY = titleCenterY + unit * 0.052f
        accentHalfWidth = unit * 0.084f
        accentHalfHeight = (unit * 0.0020f).coerceAtLeast(1.5f)

        // Pre-build static shaders (zero per-frame shader allocations).
        backdropHaloShader = RadialGradient(
            cx, centerY,
            unit * 0.56f,
            if (darkTheme) intArrayOf(0x281B2344, 0x1011162B, 0x0007080D)
            else intArrayOf(0x246359EC, 0x1053DCE9, 0x00F5F7FC),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        skyShader = LinearGradient(
            badgeLeft, badgeTop,
            badgeLeft, badgeTop + badgeSize * 0.85f,
            if (darkTheme) intArrayOf(0xFF10223D.toInt(), 0xFF1B577E.toInt(), 0xFF39B4CC.toInt())
            else intArrayOf(0xFF35C7E0.toInt(), 0xFF53DCE9.toInt(), 0xFF7BE8F2.toInt()),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        sunShader = RadialGradient(
            0f, 0f,
            badgeSize * 0.24f,
            if (darkTheme) intArrayOf(0xFFFFF6D6.toInt(), 0xFFFAD06E.toInt(), 0x44F7B85B, 0x00F7B85B)
            else intArrayOf(0xFFFFF8DC.toInt(), 0xFFFFD35C.toInt(), 0x55FFD35C, 0x00FFD35C),
            floatArrayOf(0f, 0.42f, 0.64f, 1f),
            Shader.TileMode.CLAMP
        )
        backPeakShader = LinearGradient(
            0f, 24f * s,
            0f, 110f * s,
            if (darkTheme) intArrayOf(0xFF6860EE.toInt(), 0xFF362E98.toInt())
            else intArrayOf(0xFF746BF5.toInt(), 0xFF6359EC.toInt()),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        frontPeakShader = LinearGradient(
            0f, 44f * s,
            0f, 112f * s,
            if (darkTheme) intArrayOf(0xFF314CE0.toInt(), 0xFF17236E.toInt())
            else intArrayOf(0xFF354FE0.toInt(), 0xFF263CC6.toInt()),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        laneShader = LinearGradient(
            26f * s, 118f * s,
            82f * s, 54f * s,
            if (darkTheme) intArrayOf(0xFFEA4C84.toInt(), 0xFFF3758D.toInt(), 0xFFF6C270.toInt())
            else intArrayOf(0xFFFF4F80.toInt(), 0xFFFF6891.toInt(), 0xFFFF9671.toInt()),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        badgeBorderShader = LinearGradient(
            badgeLeft, badgeTop,
            badgeLeft + badgeSize, badgeTop + badgeSize,
            if (darkTheme) intArrayOf(0x88FFFFFF.toInt(), 0x2AB8C8F2, 0x16FFFFFF)
            else intArrayOf(0xCCFFFFFF.toInt(), 0x551756E8, 0x336359EC),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        glintShader = LinearGradient(
            0f, 0f,
            badgeSize * 0.42f, badgeSize * 0.42f,
            intArrayOf(0x00FFFFFF, 0x3CFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        primaryWordShader = LinearGradient(
            0f, wordVisualTop,
            0f, wordVisualBottom,
            if (darkTheme) intArrayOf(0xFFFFFFFF.toInt(), 0xFFD9DFEE.toInt())
            else intArrayOf(0xFF111524.toInt(), 0xFF252D42.toInt()),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        secondaryWordShader = LinearGradient(
            0f, wordVisualTop,
            0f, wordVisualBottom,
            if (darkTheme) intArrayOf(0xFFC5CEE2.toInt(), 0xFF9AA5BF.toInt())
            else intArrayOf(0xFF4B5673.toInt(), 0xFF6B7796.toInt()),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        accentShader = LinearGradient(
            cx - accentHalfWidth, accentY,
            cx + accentHalfWidth, accentY,
            intArrayOf(
                0x0056D8E8,
                if (darkTheme) 0xCC62D9EA.toInt() else 0xDD27B7CC.toInt(),
                if (darkTheme) 0xDD7B6CF2.toInt() else 0xEE6359EC.toInt(),
                if (darkTheme) 0xDDF06794.toInt() else 0xEEFF4F80.toInt(),
                if (darkTheme) 0xCCF5CB6E.toInt() else 0xEEF6AE2D.toInt(),
                0x00F5CB6E
            ),
            floatArrayOf(0f, 0.16f, 0.42f, 0.70f, 0.86f, 1f),
            Shader.TileMode.CLAMP
        )
        // Cache one directional finish per blade; no shaders/bitmaps are created per frame.
        bladeFillShaders = Array(6) { index ->
            val angle = (index + 0.5f) * PI.toFloat() / 3f
            val shade = if (index % 2 == 0) {
                if (darkTheme) 0xFF1B2234.toInt() else 0xFFCAD3E3.toInt()
            } else {
                if (darkTheme) 0xFF141B2A.toInt() else 0xFFDAE1ED.toInt()
            }
            LinearGradient(
                cx, height * 0.5f,
                cx + cos(angle) * unit * 3f, height * 0.5f + sin(angle) * unit * 3f,
                intArrayOf(
                    if (darkTheme) 0xFF3A4560.toInt() else 0xFFB4C0D5.toInt(),
                    shade,
                    bgColor
                ),
                floatArrayOf(0f, 0.40f, 1f), Shader.TileMode.CLAMP
            )
        }
        originalBladeShader = LinearGradient(0f, 0f, unit * 0.6f, unit * 0.6f,
            intArrayOf(0xFF0A0C14.toInt(), 0xFF07080D.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        apertureFeatherShader = RadialGradient(
            cx, height * 0.5f,
            1f,
            if (darkTheme) intArrayOf(0x0007080D, 0x0007080D, 0x3E07080D)
            else intArrayOf(0x00F5F7FC, 0x00F5F7FC, 0x34EAEEF7),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun drawLightAperture(canvas: Canvas, width: Float, height: Float, open: Float) {
        val p = PhotoLaneIntroMotion.easeAperture(open)
        val midY = height * 0.5f
        val diag = hypot(width, height)
        // Stop 40% along the old ray to the 2-diagonal endpoint. The outer
        // chord remains outside the screen while the visible seam stays put.
        val outer = diag * .8f
        val inner = diag * 0.58f * p
        val rotation = (-22f + 42f * p) * PI.toFloat() / 180f

        // Six gently curved edges match the actual blade lips, rather than a circular wipe.
        aperturePath.rewind()
        for (i in 0 until 6) {
            val a = rotation + i * PI.toFloat() / 3f
            val b = a + PI.toFloat() / 3f
            val x0 = cx + cos(a) * inner
            val y0 = midY + sin(a) * inner
            val controlX = cx + cos((a + b) * 0.5f) * inner * 1.02f
            val controlY = midY + sin((a + b) * 0.5f) * inner * 1.02f
            val x1 = cx + cos(b) * inner
            val y1 = midY + sin(b) * inner
            if (i == 0) aperturePath.moveTo(x0, y0)
            aperturePath.quadTo(controlX, controlY, x1, y1)
            val edge = apertureEdges[i]
            edge.rewind()
            edge.moveTo(x0, y0)
            edge.quadTo(controlX, controlY, x1, y1)
        }
        aperturePath.close()

        val bladeVis = (open * 8f).coerceIn(0f, 1f) * (1f - (open - 0.80f).coerceAtLeast(0f) / 0.16f).coerceIn(0f, 1f)
        if (bladeVis > 0f && inner > 1f) {
            shaderMatrix.setRotate(rotation * 180f / PI.toFloat(), cx, midY)
            for (i in 0 until 6) {
                val a = rotation + i * PI.toFloat() / 3f
                val tang = a + 0.55f
                bladePath.reset()
                val x0 = cx + cos(a) * inner
                val y0 = midY + sin(a) * inner
                val x1 = cx + cos(tang) * outer + (x0 - cx) * .6f
                val y1 = midY + sin(tang) * outer + (y0 - midY) * .6f
                bladePath.moveTo(x0, y0)
                bladePath.lineTo(x1, y1)
                val b = a + PI.toFloat() / 3f
                val tangB = b + 0.55f
                bladePath.lineTo(cx + cos(tangB) * outer + cos(b) * inner * .6f,
                    midY + sin(tangB) * outer + sin(b) * inner * .6f)
                bladePath.lineTo(cx + cos(b) * inner, midY + sin(b) * inner)
                // The curved opening cuts through this straight inside edge.
                bladePath.close()

                val finish = bladeFillShaders[i]
                finish.setLocalMatrix(shaderMatrix)
                fillPaint.shader = finish
                fillPaint.alpha = (255f * bladeVis).toInt().coerceIn(0, 255)
                canvas.drawPath(bladePath, fillPaint)

                // A broad contact shadow and a fine highlight give the overlapping leaves depth.
                strokePaint.shader = null
                strokePaint.color = bladeShadowColor
                strokePaint.strokeWidth = (unit * 0.007f).coerceAtLeast(2f)
                strokePaint.alpha = (95f * bladeVis).toInt().coerceIn(0, 255)
                canvas.drawLine(x0, y0, x1, y1, strokePaint)
                strokePaint.color = bladeStrokeColor
                strokePaint.strokeWidth = (unit * 0.0018f).coerceAtLeast(1f)
                strokePaint.alpha = (190f * bladeVis).toInt().coerceIn(0, 255)
                canvas.drawLine(x0, y0, x1, y1, strokePaint)
                val dx = -sin(a) * unit * 0.0028f
                val dy = cos(a) * unit * 0.0028f
                strokePaint.color = bladeHighlightColor
                strokePaint.strokeWidth = (unit * 0.001f).coerceAtLeast(0.8f)
                strokePaint.alpha = (85f * bladeVis).toInt().coerceIn(0, 255)
                canvas.drawLine(x0 + dx, y0 + dy, x1 + dx, y1 + dy, strokePaint)
            }
            // Beveled inner lip and an inset machining line stay outside the revealed Gallery.
            strokePaint.color = bladeShadowColor
            strokePaint.strokeWidth = (unit * 0.010f).coerceAtLeast(3f)
            strokePaint.alpha = (125f * bladeVis).toInt().coerceIn(0, 255)
            for (edge in apertureEdges) canvas.drawPath(edge, strokePaint)
            strokePaint.color = rimStrokeColor
            strokePaint.strokeWidth = (unit * 0.0024f).coerceAtLeast(1f)
            strokePaint.alpha = (225f * bladeVis).toInt().coerceIn(0, 255)
            for (edge in apertureEdges) canvas.drawPath(edge, strokePaint)
            canvas.save()
            val rimScale = 1f + unit * 0.013f / inner
            canvas.scale(rimScale, rimScale, cx, midY)
            strokePaint.color = bladeHighlightColor
            strokePaint.strokeWidth = (unit * 0.001f).coerceAtLeast(0.8f)
            strokePaint.alpha = (65f * bladeVis).toInt().coerceIn(0, 255)
            for (edge in apertureEdges) canvas.drawPath(edge, strokePaint)
            canvas.restore()
        }
        if (inner > .5f) canvas.drawPath(aperturePath, aperturePaint)
        if (bladeVis > 0f && inner > 1f) {
            // Seamless circular vignette feather matching the circular aperture edge.
            val featherAlpha = (255f * bladeVis * (1f - p * 0.82f)).toInt().coerceIn(0, 255)
            if (featherAlpha > 0) {
                shaderMatrix.setScale(inner, inner, cx, midY)
                apertureFeatherShader?.setLocalMatrix(shaderMatrix)
                fillPaint.shader = apertureFeatherShader
                fillPaint.alpha = featherAlpha
                canvas.drawCircle(cx, midY, inner, fillPaint)
            }
        }
    }

    private fun drawAperture(canvas: Canvas, width: Float, height: Float, open: Float) {
        aperturePaint.color = PhotoLaneIntroMotion.revealColor(darkTheme, open)
        if (darkTheme) drawOriginalDarkAperture(canvas, width, height, open)
        else drawLightAperture(canvas, width, height, open)
    }

    /** Fully defines one frame, including the alpha seen by the window underneath. */
    fun draw(canvas: Canvas, width: Float, height: Float, millis: Long, open: Float) {
        if (open >= 1f) {
            canvas.drawColor(0, PorterDuff.Mode.SRC)
            return
        }
        prepare(width, height)
        canvas.drawColor(bgColor)
        if (open > 0f) {
            drawAperture(canvas, width, height, open)
        } else if (!aperturePrepared && millis == 0L) {
            // The first hardware draw of the iris can compile several shader
            // variants. Prime them in a small patch of the initial solid frame
            // before the letters move. No extra buffer or timed wait is needed.
            aperturePrepared = true
            val x = width.toInt() / 2
            val y = height.toInt() / 2
            val checkpoint = canvas.save()
            canvas.clipRect(x - 64, y - 64, x + 64, y + 64)
            drawAperture(canvas, width, height, .07f)
            // The sun and first glyphs otherwise bring in new shaders and
            // fonts during the moving badge. Use the same hidden patch and
            // real paint sizes, then restore the integer clip before clearing.
            if (canvas.isHardwareAccelerated) {
                val patch = canvas.save()
                canvas.translate(0f, y - badgeCenterY)
                drawGlassBadge(canvas, 230L, .85f)
                canvas.translate(0f, badgeCenterY - wordBaseline)
                drawWordmarkAndAccent(canvas, 520L, .85f)
                canvas.restoreToCount(patch)
            }
            canvas.drawColor(bgColor, PorterDuff.Mode.SRC)
            canvas.restoreToCount(checkpoint)
        }

        val exitT = (open / 0.34f).coerceIn(0f, 1f)
        val contentExitAlpha = 1f - PhotoLaneIntroMotion.easeInOutCubic(exitT)
        if (contentExitAlpha <= 0f) return

        // Ambient studio backlight behind the optical badge and typography.
        val assembly = PhotoLaneIntroMotion.assemblyTime(millis)
        val haloPresence = PhotoLaneIntroMotion.easeOutCubic(PhotoLaneIntroMotion.spanProgress(assembly, 0L, 480L))
        val haloAlpha = (255f * haloPresence * contentExitAlpha).toInt().coerceIn(0, 255)
        if (haloAlpha > 0) {
            fillPaint.shader = backdropHaloShader
            fillPaint.alpha = haloAlpha
            canvas.drawRect(0f, 0f, width, height, fillPaint)
        }

        val contentScale = 1f - 0.04f * PhotoLaneIntroMotion.easeOutCubic(exitT)
        canvas.save()
        if (contentScale != 1f) canvas.scale(contentScale, contentScale, cx, centerY)

        drawViewfinderBrackets(canvas, assembly, exitT, contentExitAlpha)
        drawGlassBadge(canvas, assembly, contentExitAlpha)
        drawWordmarkAndAccent(canvas, assembly, contentExitAlpha)

        canvas.restore()
    }

    private fun drawOriginalDarkAperture(canvas: Canvas, width: Float, height: Float, open: Float) {
        val p = PhotoLaneIntroMotion.easeAperture(open)
        val midY = height * 0.5f
        val diag = hypot(width, height)
        val outer = diag * .8f
        val inner = diag * 0.58f * p
        val rotation = (-22f + 42f * p) * PI.toFloat() / 180f
        val presence = (open * 8f).coerceIn(0f, 1f) * (1f - (open - 0.80f).coerceAtLeast(0f) / 0.16f).coerceIn(0f, 1f)
        if (presence <= 0f || inner <= 1f) {
            if (inner > .5f) canvas.drawCircle(cx, midY, inner, aperturePaint)
            return
        }
        for (i in 0 until 6) {
            val a = rotation + i * PI.toFloat() / 3f
            val b = a + PI.toFloat() / 3f
            val x0 = cx + cos(a) * inner
            val y0 = midY + sin(a) * inner
            val x1 = cx + cos(a + 0.55f) * outer + (x0 - cx) * .6f
            val y1 = midY + sin(a + 0.55f) * outer + (y0 - midY) * .6f
            if (i % 2 == 1) {
                bladePath.rewind()
                bladePath.moveTo(x0, y0)
                bladePath.lineTo(x1, y1)
                bladePath.lineTo(cx + cos(b + 0.55f) * outer + cos(b) * inner * .6f,
                    midY + sin(b + 0.55f) * outer + sin(b) * inner * .6f)
                bladePath.lineTo(cx + cos(b) * inner, midY + sin(b) * inner)
                bladePath.close()
                fillPaint.shader = originalBladeShader
                fillPaint.alpha = (225f * presence).toInt()
                canvas.drawPath(bladePath, fillPaint)
            }
            strokePaint.shader = null
            strokePaint.color = 0xFF394260.toInt()
            strokePaint.strokeWidth = (unit * 0.0014f).coerceAtLeast(1f)
            strokePaint.alpha = (175f * presence * (1f - p * 0.55f)).toInt()
            canvas.drawLine(x0, y0, x1, y1, strokePaint)
        }
        strokePaint.color = 0xFF3B4566.toInt()
        strokePaint.strokeWidth = (unit * 0.0018f).coerceAtLeast(1f)
        strokePaint.alpha = (160f * presence * (1f - p * 0.65f)).toInt()
        canvas.drawCircle(cx, midY, inner, strokePaint)
        canvas.drawCircle(cx, midY, inner, aperturePaint)
        val featherAlpha = (255f * presence * (1f - p * 0.82f)).toInt().coerceIn(0, 255)
        if (featherAlpha > 0) {
            shaderMatrix.setScale(inner, inner, cx, midY)
            apertureFeatherShader?.setLocalMatrix(shaderMatrix)
            fillPaint.shader = apertureFeatherShader
            fillPaint.alpha = featherAlpha
            canvas.drawCircle(cx, midY, inner, fillPaint)
        }
    }

    private fun drawViewfinderBrackets(canvas: Canvas, millis: Long, exitT: Float, contentExitAlpha: Float) {
        val enterEase = PhotoLaneIntroMotion.easeOutQuart(PhotoLaneIntroMotion.spanProgress(millis, 0L, 420L))
        val enterFade = (PhotoLaneIntroMotion.spanProgress(millis, 0L, 180L) * 255f).coerceIn(0f, 255f)
        val bracketAlpha = (enterFade * contentExitAlpha).toInt().coerceIn(0, 255)
        if (bracketAlpha <= 0) return

        val baseHalf = badgeSize * 0.64f
        val expandIn = baseHalf * (1f + 0.34f * (1f - enterEase))
        val expandOut = baseHalf * (1f + 0.75f * PhotoLaneIntroMotion.easeOutCubic(exitT))
        val half = if (exitT > 0f) expandOut else expandIn
        val arm = badgeSize * 0.19f
        val cornerR = unit * 0.008f

        strokePaint.shader = null
        strokePaint.color = bracketColor
        strokePaint.strokeWidth = (unit * 0.0036f).coerceAtLeast(1.5f)
        strokePaint.alpha = (bracketAlpha * 0.85f).toInt().coerceIn(0, 255)

        val left = cx - half
        val right = cx + half
        val top = badgeCenterY - half
        val bottom = badgeCenterY + half

        // Top-left bracket
        canvas.drawLine(left + cornerR, top, left + arm, top, strokePaint)
        canvas.drawLine(left, top + cornerR, left, top + arm, strokePaint)
        canvas.drawArc(left, top, left + cornerR * 2f, top + cornerR * 2f, 180f, 90f, false, strokePaint)
        // Top-right bracket
        canvas.drawLine(right - arm, top, right - cornerR, top, strokePaint)
        canvas.drawLine(right, top + cornerR, right, top + arm, strokePaint)
        canvas.drawArc(right - cornerR * 2f, top, right, top + cornerR * 2f, 270f, 90f, false, strokePaint)
        // Bottom-left bracket
        canvas.drawLine(left + cornerR, bottom, left + arm, bottom, strokePaint)
        canvas.drawLine(left, bottom - arm, left, bottom - cornerR, strokePaint)
        canvas.drawArc(left, bottom - cornerR * 2f, left + cornerR * 2f, bottom, 90f, 90f, false, strokePaint)
        // Bottom-right bracket
        canvas.drawLine(right - arm, bottom, right - cornerR, bottom, strokePaint)
        canvas.drawLine(right, bottom - arm, right, bottom - cornerR, strokePaint)
        canvas.drawArc(right - cornerR * 2f, bottom - cornerR * 2f, right, bottom, 0f, 90f, false, strokePaint)
    }

    private fun drawGlassBadge(canvas: Canvas, millis: Long, contentExitAlpha: Float) {
        val badgeEase = PhotoLaneIntroMotion.easeOutQuart(PhotoLaneIntroMotion.spanProgress(millis, 40L, 380L))
        val badgeAlpha = (PhotoLaneIntroMotion.spanProgress(millis, 40L, 200L) * contentExitAlpha).coerceIn(0f, 1f)
        if (badgeAlpha <= 0f) return

        val badgeScale = 0.84f + 0.16f * badgeEase
        val s = badgeSize / 108f

        canvas.save()
        canvas.scale(badgeScale, badgeScale, cx, badgeCenterY)

        // Clip interior landscape layers cleanly inside the squircle badge.
        canvas.save()
        canvas.clipPath(badgePath)

        fillPaint.shader = skyShader
        fillPaint.alpha = (255f * badgeAlpha).toInt().coerceIn(0, 255)
        canvas.drawPath(badgePath, fillPaint)

        // Warm rising sun.
        val sunEase = PhotoLaneIntroMotion.easeOutCubic(PhotoLaneIntroMotion.spanProgress(millis, 120L, 420L))
        val sunX = badgeLeft + 71f * s
        val sunY = badgeTop + (58f - 23f * sunEase) * s
        val sunGlowAlpha = (255f * badgeAlpha * PhotoLaneIntroMotion.spanProgress(millis, 120L, 240L)).toInt().coerceIn(0, 255)
        if (sunGlowAlpha > 0) {
            shaderMatrix.setTranslate(sunX, sunY)
            sunShader?.setLocalMatrix(shaderMatrix)
            fillPaint.shader = sunShader
            fillPaint.alpha = sunGlowAlpha
            canvas.drawCircle(sunX, sunY, badgeSize * 0.24f, fillPaint)
        }

        // Back peak.
        val backEase = PhotoLaneIntroMotion.easeOutQuart(PhotoLaneIntroMotion.spanProgress(millis, 70L, 360L))
        val backDy = badgeSize * 0.12f * (1f - backEase)
        canvas.save()
        canvas.translate(badgeLeft, badgeTop + backDy)
        fillPaint.shader = backPeakShader
        fillPaint.alpha = (255f * badgeAlpha).toInt().coerceIn(0, 255)
        canvas.drawPath(backPeakPath, fillPaint)
        strokePaint.shader = null
        strokePaint.color = peakRimStrokeColor
        strokePaint.strokeWidth = (unit * 0.0018f).coerceAtLeast(1f)
        strokePaint.alpha = (110f * badgeAlpha).toInt().coerceIn(0, 255)
        canvas.drawPath(rimGlowPath, strokePaint)
        canvas.restore()

        // Front peak.
        val frontEase = PhotoLaneIntroMotion.easeOutQuart(PhotoLaneIntroMotion.spanProgress(millis, 110L, 360L))
        val frontDy = badgeSize * 0.16f * (1f - frontEase)
        canvas.save()
        canvas.translate(badgeLeft, badgeTop + frontDy)
        fillPaint.shader = frontPeakShader
        fillPaint.alpha = (255f * badgeAlpha).toInt().coerceIn(0, 255)
        canvas.drawPath(frontPeakPath, fillPaint)
        canvas.restore()

        // Sweeping luminous Photo Lane path from bottom curve toward horizon.
        val laneT = PhotoLaneIntroMotion.easeOutCubic(PhotoLaneIntroMotion.spanProgress(millis, 200L, 400L))
        if (laneT > 0f) {
            canvas.save()
            val clipBottom = badgeTop + badgeSize + 4f * s
            val clipTop = clipBottom - (badgeSize * 0.62f * laneT)
            canvas.clipRect(badgeLeft, clipTop, badgeLeft + badgeSize, clipBottom)
            canvas.translate(badgeLeft, badgeTop)
            fillPaint.shader = laneShader
            fillPaint.alpha = (255f * badgeAlpha * min(1f, laneT * 1.8f)).toInt().coerceIn(0, 255)
            canvas.drawPath(lanePath, fillPaint)
            canvas.restore()
        }

        // Subtle optical glass sheen sweep across the badge face.
        val glintT = PhotoLaneIntroMotion.spanProgress(millis, 430L, 360L)
        if (glintT > 0f && glintT < 1f) {
            val glintOffset = -badgeSize * 0.5f + badgeSize * 1.6f * glintT
            shaderMatrix.setTranslate(badgeLeft + glintOffset, badgeTop + glintOffset * 0.5f)
            glintShader?.setLocalMatrix(shaderMatrix)
            fillPaint.shader = glintShader
            fillPaint.alpha = (255f * sin(PI.toFloat() * glintT) * badgeAlpha).toInt().coerceIn(0, 255)
            canvas.drawRect(badgeRect, fillPaint)
        }

        canvas.restore() // end badge clip

        // Machined glass bezel stroke.
        strokePaint.shader = badgeBorderShader
        strokePaint.strokeWidth = (unit * 0.0024f).coerceAtLeast(1.2f)
        strokePaint.alpha = (255f * badgeAlpha).toInt().coerceIn(0, 255)
        canvas.drawPath(badgePath, strokePaint)

        canvas.restore()
    }

    private fun drawWordmarkAndAccent(canvas: Canvas, millis: Long, contentExitAlpha: Float) {
        val wordEase = PhotoLaneIntroMotion.easeOutQuart(PhotoLaneIntroMotion.spanProgress(millis, 260L, 420L))
        val wordAlpha = (PhotoLaneIntroMotion.easeOutCubic(PhotoLaneIntroMotion.spanProgress(millis, 260L, 260L)) * contentExitAlpha).coerceIn(0f, 1f)
        if (wordAlpha > 0f) {
            val glyphH = (wordVisualBottom - wordVisualTop).coerceAtLeast(1f)
            val riseOffset = glyphH * 0.62f * (1f - wordEase)
            val spreadPx = unit * 0.018f * (1f - wordEase)

            val pad = unit * 0.02f
            textClipRect.set(
                0f,
                wordBaseline + wordVisualTop - pad * 0.35f,
                preparedWidth,
                wordBaseline + wordVisualBottom + pad * 0.45f
            )

            canvas.save()
            canvas.clipRect(textClipRect)

            val leftStart = cx - totalWordWidth * 0.5f
            val primaryX = leftStart - spreadPx * 0.5f
            val secondaryX = leftStart + primaryWidth + spaceWidth + spreadPx * 0.5f
            val baselineY = wordBaseline + riseOffset
            shaderMatrix.setTranslate(0f, baselineY)
            primaryWordShader?.setLocalMatrix(shaderMatrix)
            secondaryWordShader?.setLocalMatrix(shaderMatrix)

            wordPaint.typeface = primaryTypeface
            wordPaint.shader = primaryWordShader
            wordPaint.alpha = (255f * wordAlpha).toInt().coerceIn(0, 255)
            canvas.drawText(primaryWord, primaryX, baselineY, wordPaint)

            wordPaint.typeface = secondaryTypeface
            wordPaint.shader = secondaryWordShader
            wordPaint.alpha = (255f * wordAlpha).toInt().coerceIn(0, 255)
            canvas.drawText(secondaryWord, secondaryX, baselineY, wordPaint)

            canvas.restore()
        }

        val accentEase = PhotoLaneIntroMotion.easeOutCubic(PhotoLaneIntroMotion.spanProgress(millis, 360L, 380L))
        val accentAlpha = (accentEase * contentExitAlpha).coerceIn(0f, 1f)
        if (accentAlpha > 0f) {
            val halfW = accentHalfWidth * accentEase
            accentRect.set(cx - halfW, accentY - accentHalfHeight, cx + halfW, accentY + accentHalfHeight)
            accentPaint.shader = accentShader
            accentPaint.alpha = (255f * accentAlpha).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(accentRect, accentHalfHeight, accentHalfHeight, accentPaint)
        }
    }
}
