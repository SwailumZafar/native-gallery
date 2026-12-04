package com.example.nativegallery.data

import android.os.Process
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/** Analysis never shares the UI/thumbnail worker pool, and yields at photo boundaries. */
internal object PhotoAnalysisWork {
    private const val QUIET_WINDOW_MS = 350L
    private const val FOREGROUND_QUIET_WINDOW_MS = 1000L
    private val WORKER_POOL_SIZE = Runtime.getRuntime().availableProcessors().coerceIn(4, 6)

    private fun workerThreadFactory(namePrefix: String, priority: Int, numbered: Boolean = true): ThreadFactory {
        val counter = AtomicInteger(0)
        return ThreadFactory { task ->
            val threadName = if (numbered) "$namePrefix-${counter.incrementAndGet()}" else namePrefix
            Thread({
                runCatching { Process.setThreadPriority(priority) }
                task.run()
            }, threadName)
        }
    }

    private val decodeWorkers = Executors.newFixedThreadPool(
        WORKER_POOL_SIZE,
        workerThreadFactory("photo-decode", Process.THREAD_PRIORITY_DEFAULT + 3)
    )
    val decodeDispatcher = decodeWorkers.asCoroutineDispatcher()

    private val workers = Executors.newFixedThreadPool(
        WORKER_POOL_SIZE,
        workerThreadFactory("photo-analysis", Process.THREAD_PRIORITY_DEFAULT + 2)
    )
    val dispatcher = workers.asCoroutineDispatcher()

    private val inferenceWorkers = Executors.newFixedThreadPool(
        WORKER_POOL_SIZE,
        workerThreadFactory("photo-inference", Process.THREAD_PRIORITY_DEFAULT + 2)
    )
    val inferenceDispatcher = inferenceWorkers.asCoroutineDispatcher()

    private val writerWorker = Executors.newSingleThreadExecutor(
        workerThreadFactory("photo-writer", Process.THREAD_PRIORITY_DEFAULT + 3, numbered = false)
    )
    val writerDispatcher = writerWorker.asCoroutineDispatcher()

    // Image Labeler keys its native model queues by options, including executor identity. Distinct,
    // stable lanes allow actual parallel inference instead of multiple clients sharing one queue.
    private val inferenceLanes = List(WORKER_POOL_SIZE) {
        object : Executor {
            override fun execute(command: Runnable) = inferenceWorkers.execute(command)
        }
    }

    fun inferenceExecutor(slot: Int): Executor =
        inferenceLanes[(slot and Int.MAX_VALUE) % inferenceLanes.size]

    private val peopleAllowed = MutableStateFlow(false)
    private val idle = MutableStateFlow(true)
    private val touching = MutableStateFlow(false)
    private val documentsScrolling = MutableStateFlow(false)
    @Volatile private var uiVisible = false

    fun setUiVisible(visible: Boolean) {
        if (uiVisible == visible) return
        quietSince = safeElapsedRealtimeMs()
        uiVisible = visible
    }

    private fun quietWindowMillis(): Long = if (uiVisible) FOREGROUND_QUIET_WINDOW_MS else QUIET_WINDOW_MS

    @Volatile
    private var quietSince = safeElapsedRealtimeMs() - QUIET_WINDOW_MS

    fun setDocumentsScrolling(active: Boolean) {
        if (documentsScrolling.value == active) return
        quietSince = safeElapsedRealtimeMs()
        documentsScrolling.value = active
    }

    fun setTouching(active: Boolean) {
        if (touching.value == active) return
        quietSince = safeElapsedRealtimeMs()
        touching.value = active
    }

    fun setPeopleAllowed(allowed: Boolean) {
        peopleAllowed.value = allowed
    }

    fun setInteractionBusy(busy: Boolean) {
        val nextIdle = !busy
        if (idle.value == nextIdle) return
        quietSince = safeElapsedRealtimeMs()
        idle.value = nextIdle
    }

    private suspend fun awaitQuiet(needsPeople: Boolean) {
        while (true) {
            currentCoroutineContext().ensureActive()
            // Steady-state scans take a zero-allocation volatile fast path.
            if (idle.value && !touching.value && !documentsScrolling.value &&
                (!needsPeople || peopleAllowed.value) &&
                safeElapsedRealtimeMs() - quietSince >= quietWindowMillis()
            ) {
                return
            }
            combine(peopleAllowed, idle, touching, documentsScrolling) { allowed, settled, pressed, scrolling ->
                (!needsPeople || allowed) && settled && !pressed && !scrolling
            }.first { it }
            val remaining = quietWindowMillis() - (safeElapsedRealtimeMs() - quietSince)
            if (remaining > 0L) delay(remaining)
            if (idle.value && !touching.value && !documentsScrolling.value &&
                (!needsPeople || peopleAllowed.value) &&
                safeElapsedRealtimeMs() - quietSince >= quietWindowMillis()
            ) {
                return
            }
        }
    }

    @Volatile
    private var openCvSingleThreadReady = false

    @Synchronized
    fun ensureOpenCvSingleThread(): Boolean {
        if (openCvSingleThreadReady) return true
        val ready = OpenCVLoader.initLocal()
        if (ready) {
            Core.setNumThreads(1)
            openCvSingleThreadReady = true
        }
        return ready
    }

    suspend fun awaitPeopleAllowed() = awaitQuiet(true)
    suspend fun awaitIdle() = awaitQuiet(false)

    suspend fun awaitUiIdle() {
        if (uiVisible) awaitIdle()
    }
}
