package com.example.nativegallery.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.Build
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.example.nativegallery.R
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicBoolean

/** Owns its vsync loop, so Gallery composition and media reconciliation cannot stall the letters. */
internal class PhotoLaneIntroSurfaceView(
    context: Context,
    private val reducedMotion: Boolean,
    private val onFirstFrame: () -> Unit,
    private val onFinished: () -> Unit,
    private val darkTheme: Boolean = true,
    private val onApertureStart: () -> Unit = {},
    private val targetFrameRate: Float = 0f
) : SurfaceView(context), SurfaceHolder.Callback {
    @Volatile var galleryReady = false
    @Volatile private var running = false
    @Volatile private var generation = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private var renderThread: HandlerThread? = null
    private var firstFrameSent = false
    private val firstFrameDelivered = AtomicBoolean(false)
    private val apertureStartDelivered = AtomicBoolean(false)
    private var finished = false
    private var assemblyNanos = 0L
    private var apertureNanos = 0L
    private var opening = false
    // Boot-library types let the SDK-only device helper inspect pacing in an optimized APK.
    // [0] posted frame count, [1] completion flag, [2..513] successive post intervals in ns.
    private val timings = AtomicLongArray(514)

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
        contentDescription = "Photo Lane"
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rootView.setTag(R.id.photo_lane_intro_timing, timings)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (running || finished) return
        // This is a vsync-driven animation. Avoid forcing a non-seamless display
        // mode change for a short-lived surface or treating it as fixed-rate video.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && targetFrameRate > 0f && holder.surface.isValid) {
            runCatching {
                holder.surface.setFrameRate(targetFrameRate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            }
        }
        val token = ++generation
        running = true
        val thread = object : HandlerThread("PhotoLaneIntro", Process.THREAD_PRIORITY_DISPLAY) {
            override fun onLooperPrepared() {
                val choreographer = Choreographer.getInstance()
                val painter = IntroPainter(darkTheme = darkTheme)
                var previousFrame = 0L
                var previousPost = 0L
                val callback = object : Choreographer.FrameCallback {
                    override fun doFrame(frameTimeNanos: Long) {
                        if (!running || token != generation) return
                        val delta = if (previousFrame == 0L) 0L
                            else PhotoLaneIntroMotion.frameStepNanos(frameTimeNanos - previousFrame)
                        previousFrame = frameTimeNanos
                        if (reducedMotion) assemblyNanos = PhotoLaneIntroMotion.AssemblyMillis * 1_000_000
                        else assemblyNanos = (assemblyNanos + delta).coerceAtMost(PhotoLaneIntroMotion.AssemblyMillis * 1_000_000)
                        if (assemblyNanos >= PhotoLaneIntroMotion.AssemblyMillis * 1_000_000 && galleryReady) {
                            if (!opening && apertureStartDelivered.compareAndSet(false, true)) {
                                mainHandler.post(onApertureStart)
                            }
                            if (reducedMotion) apertureNanos = PhotoLaneIntroMotion.ApertureMillis * 1_000_000
                            else if (opening) apertureNanos += delta
                            opening = true
                        }
                        val aperture = (apertureNanos.toFloat() / (PhotoLaneIntroMotion.ApertureMillis * 1_000_000)).coerceIn(0f, 1f)
                        val surface = holder.surface
                        try {
                            if (surface.isValid) {
                                val canvas = surface.lockHardwareCanvas()
                                try {
                                    // The assembly fills the entire surface with an opaque color.
                                    if (aperture > 0f) canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                                    painter.draw(canvas, canvas.width.toFloat(), canvas.height.toFloat(), assemblyNanos / 1_000_000, aperture)
                                } finally { surface.unlockCanvasAndPost(canvas) }
                                val posted = System.nanoTime()
                                val count = timings.get(0)
                                if (previousPost != 0L) timings.set(2 + ((count - 1) % 512).toInt(), posted - previousPost)
                                previousPost = posted
                                timings.incrementAndGet(0)
                                if (!firstFrameSent) {
                                    firstFrameSent = true
                                    mainHandler.post {
                                        val deliver = Runnable {
                                            if (firstFrameDelivered.compareAndSet(false, true)) onFirstFrame()
                                        }
                                        val root = rootView
                                        // Show the intro window before allowing Gallery's first
                                        // composition to occupy the main thread.
                                        if (Build.VERSION.SDK_INT >= 29 && root.isHardwareAccelerated && root.viewTreeObserver.isAlive) {
                                            root.viewTreeObserver.registerFrameCommitCallback { mainHandler.post(deliver) }
                                            root.postInvalidateOnAnimation()
                                        }
                                        // Also covers a window detach between registration and commit.
                                        mainHandler.postDelayed(deliver, 150)
                                    }
                                }
                            }
                        } catch (_: IllegalStateException) {
                            // Surface destruction can race a queued frame when leaving the app.
                        } catch (_: IllegalArgumentException) {
                            // A resized/destroyed buffer is retried on the next valid surface frame.
                        }
                        if (aperture >= 1f && token == generation) {
                            timings.set(1, 1)
                            finished = true
                            running = false
                            mainHandler.post(onFinished)
                            quitSafely()
                        } else if (running && token == generation) choreographer.postFrameCallback(this)
                    }
                }
                choreographer.postFrameCallback(callback)
            }
        }
        renderThread = thread
        thread.start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) = stopRendering()
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    fun stopRendering() {
        running = false
        generation++
        val thread = renderThread
        thread?.quitSafely()
        if (thread != null && Thread.currentThread() !== thread) thread.join(150)
        renderThread = null
    }
}
