package com.example.nativegallery.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.nativegallery.model.MediaItem
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size as CvSize
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.FaceDetectorYN
import org.opencv.objdetect.FaceRecognizerSF
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@Immutable
data class UnifiedScanProgress(
    val scanning: Boolean = false,
    val runningInBackground: Boolean = false,
    val indexedCount: Int = 0,
    val totalCount: Int = 0,
    val baselineCount: Int = 0,
    val pendingCount: Int = 0,
    val momentsIndexedCount: Int = 0,
    val momentsTotalCount: Int = 0,
    val includePeople: Boolean = false,
    val paused: Boolean = false,
    val lastCompletedEpochMillis: Long = 0L,
    val error: String? = null,
    val failedCount: Int = 0
)

internal data class UnifiedItemPlan(
    val docNonCandidateNegative: Boolean = false,
    val needDocumentOcr: Boolean = false,
    val needScreenshotOcr: Boolean = false,
    val needPrivateRegions: Boolean = false,
    val needMomentEvidence: Boolean = false,
    val needPeopleFaces: Boolean = false,
    val needPlacesExif: Boolean = false
) {
    val needsBitmapDecode: Boolean
        get() = needDocumentOcr || needScreenshotOcr || needPrivateRegions || needMomentEvidence || needPeopleFaces

    val isAnyWorkPending: Boolean
        get() = docNonCandidateNegative || needsBitmapDecode || needPlacesExif
}

internal data class UnifiedItemOutput(
    val item: MediaItem,
    val plan: UnifiedItemPlan,
    val textResult: LocalTextResult? = null,
    val ocrAttempted: Boolean = false,
    val memoryEvidence: MemoryEvidence? = null,
    val privateRegions: List<PrivacyRegion>? = null,
    val peoplePhoto: IndexedPhoto? = null,
    val location: PhotoLocationRead? = null,
    val bitmapFailed: Boolean = false
) {
    val failed: Boolean
        get() = bitmapFailed || ((plan.needDocumentOcr || plan.needScreenshotOcr) && textResult == null) ||
            (plan.needPlacesExif && location == null)
}

internal data class UnifiedScanRunSummary(
    val indexedCount: Int,
    val totalCount: Int,
    val pendingRemaining: Int,
    val failedCount: Int,
    val momentsIndexedCount: Int,
    val momentsTotalCount: Int
)

internal data class PreparedItemInput(
    val item: MediaItem,
    val plan: UnifiedItemPlan,
    val location: PhotoLocationRead? = null,
    val initialBitmap: Bitmap? = null,
    val bitmapFailed: Boolean = false
)

internal class DeferredOcrItem(
    val item: MediaItem,
    val plan: UnifiedItemPlan,
    val location: PhotoLocationRead?,
    val metrics: MemoryImageMetrics?,
    val labels: Map<String, Float>?,
    val detectedFaces: DetectedFacesForIndexing?,
    val ocrBitmap: Bitmap
)

internal interface UnifiedPhotoIndexStore {
    suspend fun loadIndexedSnapshot(
        photos: List<MediaItem>,
        includePeople: Boolean,
        allowNegativePlacesCache: Boolean
    ): UnifiedIndexedState

    suspend fun prepareForAnalysis(
        item: MediaItem,
        plan: UnifiedItemPlan
    ): PreparedItemInput = PreparedItemInput(item = item, plan = plan)

    suspend fun analyzeSinglePass(
        item: MediaItem,
        plan: UnifiedItemPlan,
        slot: Int,
        backgroundMode: Boolean
    ): UnifiedItemOutput

    suspend fun analyzeBatch(
        requests: List<Pair<MediaItem, UnifiedItemPlan>>,
        slot: Int,
        backgroundMode: Boolean
    ): List<UnifiedItemOutput> = requests.map { (item, plan) ->
        analyzeSinglePass(item, plan, slot, backgroundMode)
    }

    suspend fun analyzePreparedBatch(
        requests: List<PreparedItemInput>,
        slot: Int,
        backgroundMode: Boolean
    ): List<UnifiedItemOutput> = analyzeBatch(
        requests = requests.map { it.item to it.plan },
        slot = slot,
        backgroundMode = backgroundMode
    )

    suspend fun analyzePreparedDecoupled(
        requests: List<PreparedItemInput>,
        slot: Int,
        backgroundMode: Boolean,
        onImmediateOutput: suspend (UnifiedItemOutput) -> Unit,
        onDeferredOcr: suspend (DeferredOcrItem) -> Unit
    ) {
        val outputs = analyzePreparedBatch(requests, slot, backgroundMode)
        for (output in outputs) {
            onImmediateOutput(output)
        }
    }

    suspend fun finishOcrBatch(
        items: List<DeferredOcrItem>,
        ocrSlotIndex: Int,
        backgroundMode: Boolean
    ): List<UnifiedItemOutput> = emptyList()

    suspend fun flushBatch(
        outputs: List<UnifiedItemOutput>,
        allPhotos: List<MediaItem>,
        includePeople: Boolean,
        allowNegativePlacesCache: Boolean,
        rebuildPeopleGroups: Boolean,
        pruneOrphans: Boolean
    )

    fun discardPrepared(prepared: PreparedItemInput) {
        prepared.initialBitmap?.recycle()
    }

    fun discardDeferredOcr(item: DeferredOcrItem) {
        if (!item.ocrBitmap.isRecycled) {
            item.ocrBitmap.recycle()
        }
    }

    fun discardOutput(output: UnifiedItemOutput) = Unit
    fun close() = Unit
}

internal data class UnifiedIndexedState(
    val indexedDocIds: Set<String> = emptySet(),
    val indexedShotIds: Set<String> = emptySet(),
    val indexedMomentIds: Set<String> = emptySet(),
    val indexedPrivateIds: Set<String> = emptySet(),
    val indexedPeopleIds: Set<String> = emptySet(),
    val cachedLocationIds: Set<String> = emptySet()
)

internal fun buildUnifiedItemPlan(
    item: MediaItem,
    favorites: Set<String>,
    includePeople: Boolean,
    indexedState: UnifiedIndexedState,
    includePrivateRegions: Boolean = false,
    hasMediaLocationPermission: Boolean = true
): UnifiedItemPlan {
    if (item.isVideo || item.contentUri == null) return UnifiedItemPlan()
    val isShot = isScreenshotMedia(item)
    val isDocCand = isDocumentPhotoAnalysisCandidate(item)
    val isMemCand = isMemoryCandidate(item, item.id in favorites)
    val docAlready = item.id in indexedState.indexedDocIds
    return UnifiedItemPlan(
        docNonCandidateNegative = !isShot && !isDocCand && !docAlready,
        needDocumentOcr = isDocCand && !docAlready,
        needScreenshotOcr = isShot && item.id !in indexedState.indexedShotIds,
        // PrivateSharing computes boxes lazily on demand when the user selects photos to share,
        // eliminating full-library 1024px OCR and FaceDetectorYN overhead unless explicitly enabled.
        needPrivateRegions = includePrivateRegions && item.id !in indexedState.indexedPrivateIds,
        needMomentEvidence = isMemCand && item.id !in indexedState.indexedMomentIds,
        needPeopleFaces = includePeople && item.id !in indexedState.indexedPeopleIds,
        needPlacesExif = item.id !in indexedState.cachedLocationIds &&
            canReadPhotoLocation(item.contentUri, hasMediaLocationPermission)
    )
}

/**
 * Coordinates a single decode per photo to populate Moments, People, Document photos,
 * Useful screenshots, and Places GPS caches together with decoupled async SQLite commits.
 */
internal object UnifiedScanEngine {
    private data class CommittedCounts(val indexed: Int, val moments: Int)

    private data class FlushTask(
        val outputs: List<UnifiedItemOutput>,
        val rebuildPeopleGroups: Boolean,
        val pruneOrphans: Boolean
    )

    suspend fun runSinglePass(
        mediaItems: List<MediaItem>,
        favorites: Set<String>,
        includePeople: Boolean,
        allowNegativePlacesCache: Boolean,
        backgroundMode: Boolean,
        parallelism: Int,
        store: UnifiedPhotoIndexStore,
        timeBudgetMillis: Long = Long.MAX_VALUE,
        clockMillis: () -> Long = { safeElapsedRealtimeMs() },
        workerDispatcher: CoroutineDispatcher? = null,
        awaitPermit: suspend () -> Unit = { PhotoAnalysisWork.awaitIdle() },
        onProgress: suspend (UnifiedScanProgress) -> Unit = {},
        onBatchCommitted: suspend () -> Unit = {}
    ): UnifiedScanRunSummary {
        val photos = mediaItems
            .asSequence()
            .filter { !it.isVideo && it.contentUri != null }
            .distinctBy { it.id }
            .sortedByDescending { it.sortTimestampMillis }
            .toList()

        val state = store.loadIndexedSnapshot(photos, includePeople, allowNegativePlacesCache)
        val plans = photos.map { item ->
            item to buildUnifiedItemPlan(item, favorites, includePeople, state,
                hasMediaLocationPermission = allowNegativePlacesCache)
        }
        val pending = plans.filter { (_, plan) -> plan.isAnyWorkPending }
        val total = photos.size
        val baseline = total - pending.size
        val momentsTotal = photos.count { isMemoryCandidate(it, it.id in favorites) }
        val initialMoments = state.indexedMomentIds.size.coerceAtMost(momentsTotal)

        onProgress(
            UnifiedScanProgress(
                scanning = pending.isNotEmpty(),
                runningInBackground = backgroundMode && pending.isNotEmpty(),
                indexedCount = baseline,
                totalCount = total,
                baselineCount = baseline,
                pendingCount = pending.size,
                momentsIndexedCount = initialMoments,
                momentsTotalCount = momentsTotal,
                includePeople = includePeople
            )
        )

        if (pending.isEmpty()) {
            return UnifiedScanRunSummary(
                indexedCount = baseline,
                totalCount = total,
                pendingRemaining = 0,
                failedCount = 0,
                momentsIndexedCount = initialMoments,
                momentsTotalCount = momentsTotal
            )
        }

        val startTime = clockMillis()
        val pendingCountAtStart = pending.size
        var processedThisRun = 0
        var failedCount = 0
        val committed = AtomicReference(CommittedCounts(baseline, initialMoments))
        val writeBuffer = mutableListOf<UnifiedItemOutput>()
        var lastBufferFlushAt = clockMillis()
        var lastPeopleRebuildAt = clockMillis()
        var pendingPeopleGroupRebuild = false

        val workerCount = parallelism.coerceIn(1, minOf(4, pending.size))
        val microBatchSize = if (pending.size >= 32) 4 else 1
        val useStagedPrefetch = workerDispatcher == null && pending.size > 1 && timeBudgetMillis >= 1_500L
        val decodeDispatcher = workerDispatcher ?: PhotoAnalysisWork.decodeDispatcher
        val stage2Dispatcher = workerDispatcher ?: PhotoAnalysisWork.dispatcher
        val writerDispatcher = workerDispatcher ?: PhotoAnalysisWork.writerDispatcher

        suspend fun flush(task: FlushTask) {
            store.flushBatch(
                outputs = task.outputs,
                allPhotos = photos,
                includePeople = includePeople,
                allowNegativePlacesCache = allowNegativePlacesCache,
                rebuildPeopleGroups = task.rebuildPeopleGroups,
                pruneOrphans = task.pruneOrphans
            )
            val previous = committed.get()
            committed.set(
                CommittedCounts(
                    indexed = previous.indexed + task.outputs.count { !it.failed },
                    moments = (previous.moments + task.outputs.count { it.memoryEvidence != null }).coerceAtMost(momentsTotal)
                )
            )
            onBatchCommitted()
        }

        try {
            coroutineScope {
                val results = Channel<UnifiedItemOutput>(
                    capacity = (workerCount * 8).coerceAtLeast(16),
                    onUndeliveredElement = { store.discardOutput(it) }
                )
                val writerQueue = Channel<FlushTask>(
                    capacity = 8,
                    onUndeliveredElement = { task ->
                        task.outputs.forEach { store.discardOutput(it) }
                    }
                )

                val writerJob = launch(writerDispatcher) {
                    for (task in writerQueue) {
                        withContext(NonCancellable) { flush(task) }
                    }
                }

                suspend fun enqueueFlush(finalFlush: Boolean) {
                    if (writeBuffer.isEmpty() && !(finalFlush && pendingPeopleGroupRebuild)) return
                    val now = clockMillis()
                    val shouldRebuildPeople = includePeople && pendingPeopleGroupRebuild &&
                        (finalFlush || now - lastPeopleRebuildAt >= 12_000L)
                    val outputs = writeBuffer.toList()
                    writeBuffer.clear()
                    lastBufferFlushAt = now
                    if (shouldRebuildPeople) {
                        pendingPeopleGroupRebuild = false
                        lastPeopleRebuildAt = now
                    }
                    writerQueue.send(
                        FlushTask(
                            outputs = outputs,
                            rebuildPeopleGroups = shouldRebuildPeople,
                            pruneOrphans = finalFlush && (pendingCountAtStart - processedThisRun <= 0)
                        )
                    )
                }

                val cancelTargets = ArrayList<Job>()
                var rawInputsToCancel: Channel<Pair<MediaItem, UnifiedItemPlan>>? = null
                var preparedToCancel: Channel<PreparedItemInput>? = null
                var deferredOcrToCancel: Channel<DeferredOcrItem>? = null
                var packedOcrToCancel: Channel<List<DeferredOcrItem>>? = null
                var inputsToCancel: Channel<List<Pair<MediaItem, UnifiedItemPlan>>>? = null

                if (useStagedPrefetch) {
                    val decodeParallelism = minOf(4, pending.size)
                    val rawInputs = Channel<Pair<MediaItem, UnifiedItemPlan>>(decodeParallelism * 2)
                    val preparedChannel = Channel<PreparedItemInput>(
                        capacity = (workerCount * 4).coerceAtLeast(8),
                        onUndeliveredElement = { store.discardPrepared(it) }
                    )
                    rawInputsToCancel = rawInputs
                    preparedToCancel = preparedChannel

                    val producer = launch {
                        try {
                            for (entry in pending) {
                                if (timeBudgetMillis != Long.MAX_VALUE &&
                                    clockMillis() - startTime >= timeBudgetMillis
                                ) {
                                    break
                                }
                                rawInputs.send(entry)
                            }
                        } finally {
                            rawInputs.close()
                        }
                    }
                    val decoders = List(decodeParallelism) {
                        launch(decodeDispatcher) {
                            for ((item, plan) in rawInputs) {
                                if (timeBudgetMillis != Long.MAX_VALUE &&
                                    clockMillis() - startTime >= timeBudgetMillis
                                ) {
                                    break
                                }
                                currentCoroutineContext().ensureActive()
                                awaitPermit()
                                val prepared = try {
                                    store.prepareForAnalysis(item, plan)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    PreparedItemInput(item = item, plan = plan, bitmapFailed = true)
                                }
                                try {
                                    preparedChannel.send(prepared)
                                } catch (cancelled: CancellationException) {
                                    store.discardPrepared(prepared)
                                    throw cancelled
                                }
                            }
                        }
                    }
                    val closePrepared = launch {
                        decoders.joinAll()
                        preparedChannel.close()
                    }
                    val deferredOcrChannel = Channel<DeferredOcrItem>(
                        capacity = 24,
                        onUndeliveredElement = { store.discardDeferredOcr(it) }
                    )
                    val packedOcrChannel = Channel<List<DeferredOcrItem>>(
                        capacity = 4,
                        onUndeliveredElement = { batch -> batch.forEach { store.discardDeferredOcr(it) } }
                    )
                    deferredOcrToCancel = deferredOcrChannel
                    packedOcrToCancel = packedOcrChannel

                    val workers = List(workerCount) { slot ->
                        launch(stage2Dispatcher) {
                            while (true) {
                                awaitPermit()
                                currentCoroutineContext().ensureActive()
                                val first = preparedChannel.receiveCatching().getOrNull() ?: break
                                var emitted = false
                                try {
                                    store.analyzePreparedDecoupled(
                                        requests = listOf(first),
                                        slot = slot,
                                        backgroundMode = backgroundMode,
                                        onImmediateOutput = {
                                            emitted = true
                                            results.send(it)
                                        },
                                        onDeferredOcr = {
                                            emitted = true
                                            deferredOcrChannel.send(it)
                                        }
                                    )
                                } catch (cancelled: CancellationException) {
                                    if (!emitted) store.discardPrepared(first)
                                    throw cancelled
                                } catch (_: Exception) {
                                    if (!emitted) {
                                        store.discardPrepared(first)
                                        results.send(
                                            UnifiedItemOutput(item = first.item, plan = first.plan, bitmapFailed = true)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    val closeDeferredOcr = launch {
                        workers.joinAll()
                        deferredOcrChannel.close()
                    }
                    val ocrPacker = launch(stage2Dispatcher) {
                        val pendingGroup = ArrayList<DeferredOcrItem>(4)
                        try {
                            for (first in deferredOcrChannel) {
                                if (maxOf(first.ocrBitmap.width, first.ocrBitmap.height) > 736) {
                                    if (pendingGroup.isNotEmpty()) {
                                        packedOcrChannel.send(pendingGroup.toList())
                                        pendingGroup.clear()
                                    }
                                    packedOcrChannel.send(listOf(first))
                                    continue
                                }
                                pendingGroup.add(first)
                                var lastAddedNs = System.nanoTime()
                                while (pendingGroup.size < 4) {
                                    val next = deferredOcrChannel.tryReceive().getOrNull()
                                    if (next != null) {
                                        if (maxOf(next.ocrBitmap.width, next.ocrBitmap.height) <= 736) {
                                            pendingGroup.add(next)
                                            lastAddedNs = System.nanoTime()
                                        } else {
                                            packedOcrChannel.send(listOf(next))
                                        }
                                        continue
                                    }
                                    if (deferredOcrChannel.isClosedForReceive) break
                                    val idleMs = (System.nanoTime() - lastAddedNs) / 1_000_000L
                                    // Flush 3-up immediately after brief settle; wait longer for 1-2 items so
                                    // sparse camera segments still coalesce into full 4-up 1536px batches.
                                    if (pendingGroup.size >= 3 && idleMs >= 30L) break
                                    if (idleMs >= 240L) break
                                    delay(10L)
                                }
                                if (pendingGroup.isNotEmpty()) {
                                    packedOcrChannel.send(pendingGroup.toList())
                                    pendingGroup.clear()
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            pendingGroup.forEach { store.discardDeferredOcr(it) }
                            pendingGroup.clear()
                            throw cancelled
                        } finally {
                            packedOcrChannel.close()
                        }
                    }
                    val ocrWorkers = List(2) { ocrSlot ->
                        launch(stage2Dispatcher) {
                            for (ocrBatch in packedOcrChannel) {
                                val outputs = try {
                                    store.finishOcrBatch(ocrBatch, ocrSlot, backgroundMode)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    ocrBatch.map { entry ->
                                        UnifiedItemOutput(
                                            item = entry.item,
                                            plan = entry.plan,
                                            location = entry.location,
                                            bitmapFailed = true
                                        )
                                    }
                                }
                                for (output in outputs) {
                                    results.send(output)
                                }
                            }
                        }
                    }
                    val closeResults = launch {
                        closeDeferredOcr.join()
                        ocrPacker.join()
                        ocrWorkers.joinAll()
                        results.close()
                    }
                    cancelTargets += producer
                    cancelTargets += decoders
                    cancelTargets += closePrepared
                    cancelTargets += workers
                    cancelTargets += closeDeferredOcr
                    cancelTargets += ocrPacker
                    cancelTargets += ocrWorkers
                    cancelTargets += closeResults
                } else {
                    val inputs = Channel<List<Pair<MediaItem, UnifiedItemPlan>>>(workerCount)
                    inputsToCancel = inputs
                    val producer = launch {
                        try {
                            var index = 0
                            while (index < pending.size) {
                                if (timeBudgetMillis != Long.MAX_VALUE &&
                                    clockMillis() - startTime >= timeBudgetMillis
                                ) {
                                    break
                                }
                                val end = (index + microBatchSize).coerceAtMost(pending.size)
                                val chunk = if (end - index == 1) {
                                    listOf(pending[index])
                                } else {
                                    pending.subList(index, end)
                                }
                                inputs.send(chunk)
                                index = end
                            }
                        } finally {
                            inputs.close()
                        }
                    }
                    val workers = List(workerCount) { slot ->
                        launch(stage2Dispatcher) {
                            for (batch in inputs) {
                                awaitPermit()
                                currentCoroutineContext().ensureActive()
                                val batchOutputs = try {
                                    store.analyzeBatch(batch, slot, backgroundMode)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    batch.map { (item, plan) ->
                                        try {
                                            store.analyzeSinglePass(item, plan, slot, backgroundMode)
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            UnifiedItemOutput(item = item, plan = plan, bitmapFailed = true)
                                        }
                                    }
                                }
                                for (output in batchOutputs) {
                                    results.send(output)
                                }
                            }
                        }
                    }
                    val closeResults = launch {
                        workers.joinAll()
                        results.close()
                    }
                    cancelTargets += producer
                    cancelTargets += workers
                    cancelTargets += closeResults
                }
                var lastProgressAt = clockMillis()
                try {
                    for (output in results) {
                        currentCoroutineContext().ensureActive()
                        processedThisRun++
                        if (output.failed) {
                            failedCount++
                        }
                        // Keep successful face, location, and moment results when OCR fails.
                        if (!output.bitmapFailed || output.location != null) {
                            if (output.peoplePhoto?.faces?.isNotEmpty() == true) {
                                pendingPeopleGroupRebuild = true
                            }
                            writeBuffer += output
                            val now = clockMillis()
                            if (writeBuffer.size >= WRITE_BATCH_SIZE ||
                                (writeBuffer.size >= 8 && now - lastBufferFlushAt >= WRITE_MAX_AGE_MS)
                            ) {
                                enqueueFlush(finalFlush = false)
                            }
                        }
                        val now = clockMillis()
                        if (now - lastProgressAt >= 120L) {
                            lastProgressAt = now
                            val counts = committed.get()
                            val remaining = total - counts.indexed - failedCount
                            // The final batch or People group rebuild may still be in flight.
                            if (remaining <= 0) continue
                            onProgress(
                                UnifiedScanProgress(
                                    scanning = true,
                                    runningInBackground = backgroundMode,
                                    indexedCount = counts.indexed,
                                    totalCount = total,
                                    baselineCount = baseline,
                                    pendingCount = remaining,
                                    momentsIndexedCount = counts.moments,
                                    momentsTotalCount = momentsTotal,
                                    includePeople = includePeople,
                                    failedCount = failedCount
                                )
                            )
                        }
                    }
                } finally {
                    cancelTargets.forEach { it.cancel() }
                    rawInputsToCancel?.cancel()
                    preparedToCancel?.cancel()
                    deferredOcrToCancel?.cancel()
                    packedOcrToCancel?.cancel()
                    inputsToCancel?.cancel()
                    results.cancel()
                    withContext(NonCancellable) {
                        writerQueue.close()
                        writerJob.join()
                        while (true) {
                            val leftover = writerQueue.tryReceive().getOrNull() ?: break
                            flush(leftover)
                        }
                        if (writeBuffer.isNotEmpty() || pendingPeopleGroupRebuild) {
                            val shouldRebuildPeople = includePeople && pendingPeopleGroupRebuild
                            val outputs = writeBuffer.toList()
                            writeBuffer.clear()
                            pendingPeopleGroupRebuild = false
                            flush(
                                FlushTask(
                                    outputs = outputs,
                                    rebuildPeopleGroups = shouldRebuildPeople,
                                    pruneOrphans = processedThisRun == pendingCountAtStart
                                )
                            )
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        }

        val counts = committed.get()
        return UnifiedScanRunSummary(
            indexedCount = counts.indexed,
            totalCount = total,
            pendingRemaining = total - counts.indexed - failedCount,
            failedCount = failedCount,
            momentsIndexedCount = counts.moments,
            momentsTotalCount = momentsTotal
        )
    }

    private const val WRITE_BATCH_SIZE = 64
    private const val WRITE_MAX_AGE_MS = 3_000L
}

internal fun safeElapsedRealtimeMs(): Long {
    val elapsed = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
    return if (elapsed > 0L) elapsed else System.nanoTime() / 1_000_000L
}

internal fun loadGalleryForScan(mediaRepo: GalleryMediaSource, access: MediaAccessState): GallerySnapshot {
    val imageKinds = setOf(MediaKind.Images)
    // A selected-photo grant can change without a new provider generation.
    if (access.isLimited) return mediaRepo.loadGalleryUncached(imageKinds)

    fun currentSnapshot(kinds: Set<MediaKind>): GallerySnapshot? {
        val cached = mediaRepo.cachedGallery(kinds) ?: mediaRepo.loadSavedGallery(access.copy(mediaKinds = kinds))
        return cached?.takeIf { mediaRepo.isCachedGalleryCurrent(kinds) }
    }

    val combinedKinds = setOf(MediaKind.Images, MediaKind.Videos)
    if (access.mediaKinds.containsAll(combinedKinds)) {
        currentSnapshot(combinedKinds)?.let { return it }
    }
    return currentSnapshot(imageKinds) ?: mediaRepo.loadGallery(imageKinds)
}

internal object UnifiedMediaIndexCoordinator {
    private enum class ScanOwner { Foreground, Worker }

    private class CompletedScanRequest(
        val media: List<MediaItem>,
        val favorites: Set<String>,
        val includePeople: Boolean,
        val hasLocationPermission: Boolean
    )

    private val scope = CoroutineScope(SupervisorJob() + PhotoAnalysisWork.dispatcher)
    private val runMutex = Mutex()
    private val mutableProgress = MutableStateFlow(UnifiedScanProgress())
    val progress: StateFlow<UnifiedScanProgress> = mutableProgress.asStateFlow()

    private val mutableIndexRevision = MutableStateFlow(0L)
    val indexRevision: StateFlow<Long> = mutableIndexRevision.asStateFlow()

    private var activeForegroundJob: Job? = null
    @Volatile private var scanOwner: ScanOwner? = null
    @Volatile private var completedForegroundRequest: CompletedScanRequest? = null
    @Volatile private var userPaused = false
    @Volatile private var uiVisible = false
    @Volatile private var latestMediaSignature: String = ""
    @Volatile private var lastScanHeartbeatElapsedMs: Long = 0L

    fun isUiVisible(): Boolean = uiVisible
    fun isActivelyScanning(): Boolean = mutableProgress.value.scanning
    fun hasActiveScan(): Boolean = runMutex.isLocked || activeForegroundJob?.isActive == true
    fun isWorkerScanActive(): Boolean = scanOwner == ScanOwner.Worker

    fun hasFreshScanHeartbeat(
        nowElapsedMs: Long = currentElapsedMs(),
        staleThresholdMillis: Long = STALE_HEARTBEAT_MILLIS
    ): Boolean {
        if (!hasActiveScan()) return false
        val heartbeat = lastScanHeartbeatElapsedMs
        return heartbeat > 0L && (nowElapsedMs - heartbeat) <= staleThresholdMillis
    }

    fun isServiceActivelyScanning(
        nowElapsedMs: Long = currentElapsedMs(),
        staleThresholdMillis: Long = STALE_HEARTBEAT_MILLIS
    ): Boolean = !isWorkerScanActive() && BackgroundMediaScanService.isRunning &&
        hasFreshScanHeartbeat(nowElapsedMs, staleThresholdMillis)

    internal suspend fun cancelStalledForegroundScanForWorker(context: Context? = null) {
        if (!uiVisible && !isWorkerScanActive() && !isServiceActivelyScanning()) {
            val job = activeForegroundJob
            if (job?.isActive == true) {
                Log.i(TAG, "Foreground service scan stalled/frozen in background; handing over to BackgroundMediaScanWorker")
                activeForegroundJob = null
                job.cancelAndJoin()
            }
            if (context != null && (BackgroundMediaScanService.isRunning || BackgroundMediaScanService.isPendingStart())) {
                BackgroundMediaScanService.stop(context.applicationContext)
            }
        }
    }

    internal fun isUserPaused(context: Context): Boolean {
        val persisted = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USER_PAUSED, false)
        userPaused = persisted
        return persisted
    }

    private fun setUserPaused(context: Context, paused: Boolean) {
        userPaused = paused
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USER_PAUSED, paused)
            .apply()
    }

    private fun hasPendingWork(): Boolean {
        val state = mutableProgress.value
        if (state.totalCount == 0) {
            return state.lastCompletedEpochMillis == 0L
        }
        val accounted = (state.indexedCount + state.failedCount).coerceAtMost(state.totalCount)
        return state.pendingCount > 0 || accounted < state.totalCount
    }

    fun shouldKeepServiceRunning(context: Context): Boolean {
        loadPersistedSummary(context)
        val settings = GallerySettingsRepository(context.applicationContext).initialSettings()
        return settings.backgroundUnifiedScan &&
            !isUserPaused(context) &&
            (hasActiveScan() || mutableProgress.value.scanning || hasPendingWork())
    }

    fun shouldContinueInBackground(context: Context): Boolean {
        loadPersistedSummary(context)
        val settings = GallerySettingsRepository(context.applicationContext).initialSettings()
        return settings.backgroundUnifiedScan && !isUserPaused(context) && hasPendingWork()
    }

    fun ensureBackgroundScanActive(context: Context): Boolean {
        val appContext = context.applicationContext
        loadPersistedSummary(appContext)
        val settings = GallerySettingsRepository(appContext).initialSettings()
        if (!settings.backgroundUnifiedScan || isUserPaused(appContext) || !hasPendingWork() || isWorkerScanActive()) {
            return false
        }
        val access = MediaPermissions.currentAccess(appContext)
        if (!access.hasAccess || MediaKind.Images !in access.mediaKinds) {
            return false
        }
        if (hasFreshScanHeartbeat()) {
            if (!uiVisible) {
                scheduleWatchdog(
                    context = appContext,
                    delaySeconds = WATCHDOG_STEADY_DELAY_SECONDS,
                    replaceExisting = false
                )
            }
            return true
        }
        val previous = activeForegroundJob
        lastScanHeartbeatElapsedMs = currentElapsedMs()
        if (!uiVisible) {
            scheduleWatchdog(
                context = appContext,
                delaySeconds = WATCHDOG_STEADY_DELAY_SECONDS,
                replaceExisting = false
            )
        }
        activeForegroundJob = scope.launch {
            if (previous?.isActive == true) {
                previous.cancelAndJoin()
            }
            val loaded = loadVisibleMediaAndFavorites(appContext) ?: run {
                BackgroundMediaScanService.stop(appContext)
                return@launch
            }
            val (photos, favorites) = loaded
            if (photos.isEmpty()) {
                persistSummary(appContext, 0, 0, 0, System.currentTimeMillis())
                cancelWatchdogOnly(appContext)
                BackgroundMediaScanService.stop(appContext)
                return@launch
            }
            val includePeople = PeopleRepository(appContext).enabled
            latestMediaSignature = "${photos.size}:${photos.firstOrNull()?.id}:${photos.lastOrNull()?.id}:${favorites.size}:$includePeople"
            Log.i(TAG, "Service resuming unified scan over ${photos.size} photos (uiVisible=$uiVisible)")
            val summary = executePass(
                context = appContext,
                mediaItems = photos,
                favorites = favorites,
                includePeople = includePeople,
                backgroundMode = !uiVisible,
                timeBudgetMillis = Long.MAX_VALUE
            )
            if (summary.pendingRemaining == 0) {
                BackgroundMediaScanService.stop(appContext)
            } else if (!isUserPaused(appContext) && GallerySettingsRepository(appContext).initialSettings().backgroundUnifiedScan) {
                enqueueBackgroundContinuation(appContext)
            }
        }
        return true
    }

    internal suspend fun loadVisibleMediaAndFavorites(context: Context): Pair<List<MediaItem>, Set<String>>? {
        val appContext = context.applicationContext
        val access = MediaPermissions.currentAccess(appContext)
        if (!access.hasAccess || MediaKind.Images !in access.mediaKinds) {
            return null
        }
        val snapshot = loadGalleryForScan(MediaStoreGalleryRepository(appContext), access)

        val deletedRepo = RecentlyDeletedRepository(appContext)
        val removedIds = deletedRepo.initialDeletedMedia().keys +
            deletedRepo.initialPermanentlyDeletedMediaIds()
        val available = GalleryPrivacyFilter.availableMedia(snapshot.mediaItems, removedIds)
        val visible = GalleryPrivacyFilter.visibleMedia(
            mediaItems = available,
            hiddenAlbumIds = HiddenAlbumsRepository(appContext).initialHiddenAlbumIds(),
            lockedMediaIds = HiddenMediaRepository(appContext).initialHiddenMediaIds()
        )
        val photos = visible.filter { !it.isVideo && it.contentUri != null }
        val favorites = FavoritesRepository(appContext).initialFavoriteIds()
        return photos to favorites
    }

    fun loadPersistedSummary(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val indexed = prefs.getInt(KEY_INDEXED, 0)
        val total = prefs.getInt(KEY_TOTAL, 0)
        val failed = prefs.getInt(KEY_FAILED, 0).coerceAtLeast(0)
        val completedAt = prefs.getLong(KEY_COMPLETED_AT, 0L)
        val paused = isUserPaused(appContext)
        val includePeople = PeopleRepository(appContext).enabled
        if (total > 0 && !mutableProgress.value.scanning && mutableProgress.value.totalCount == 0) {
            val pending = (total - indexed - failed).coerceAtLeast(0)
            mutableProgress.value = UnifiedScanProgress(
                scanning = false,
                indexedCount = indexed.coerceAtMost(total),
                totalCount = total,
                baselineCount = indexed.coerceAtMost(total),
                pendingCount = pending,
                includePeople = includePeople,
                paused = paused,
                lastCompletedEpochMillis = completedAt,
                failedCount = failed
            )
        } else if (paused && !mutableProgress.value.paused) {
            mutableProgress.value = mutableProgress.value.copy(paused = true)
        }
    }

    fun startForegroundIfNeeded(
        context: Context,
        mediaItems: List<MediaItem>,
        favorites: Set<String>,
        force: Boolean = false
    ) {
        val appContext = context.applicationContext
        val settings = GallerySettingsRepository(appContext).initialSettings()
        if (force) setUserPaused(appContext, false)
        if (!force && (!settings.backgroundUnifiedScan || isUserPaused(appContext))) return

        ensurePeriodicScheduled(appContext, settings.backgroundUnifiedScan)
        val includePeople = PeopleRepository(appContext).enabled
        val hasLocationPermission = hasMediaLocationAccess(appContext)
        val completed = completedForegroundRequest
        // The UI holds immutable library snapshots. A retained page needs no cache/model reload
        // until its media, favorites, People preference, or location permission changes.
        if (!force && !hasActiveScan() && completed != null && completed.media === mediaItems && completed.favorites == favorites &&
            completed.includePeople == includePeople && completed.hasLocationPermission == hasLocationPermission
        ) return
        val photos = mediaItems.filter { !it.isVideo && it.contentUri != null }
        val sig = "${photos.size}:${photos.firstOrNull()?.id}:${photos.lastOrNull()?.id}:${favorites.size}:$includePeople"
        if (!force && hasActiveScan() && sig == latestMediaSignature) return

        latestMediaSignature = sig
        val previous = activeForegroundJob
        lastScanHeartbeatElapsedMs = currentElapsedMs()
        activeForegroundJob = scope.launch {
            if (previous?.isActive == true) {
                previous.cancelAndJoin()
            }
            Log.i(TAG, "Starting unified scan for ${photos.size} photos (force=$force)")
            val summary = executePass(
                context = appContext,
                mediaItems = photos,
                favorites = favorites,
                includePeople = includePeople,
                backgroundMode = false,
                timeBudgetMillis = Long.MAX_VALUE
            )
            if (summary.pendingRemaining == 0) {
                if (summary.failedCount == 0) {
                    completedForegroundRequest = CompletedScanRequest(mediaItems, favorites, includePeople, hasLocationPermission)
                }
                BackgroundMediaScanService.stop(appContext)
            }
        }
    }

    fun onUiForegroundChanged(context: Context, visible: Boolean) {
        val appContext = context.applicationContext
        uiVisible = visible
        PhotoAnalysisWork.setUiVisible(visible)
        loadPersistedSummary(appContext)
        val settings = GallerySettingsRepository(appContext).initialSettings()
        if (visible) {
            if (!hasPendingWork() && !hasActiveScan()) BackgroundMediaScanService.clearNotifications(appContext)
            cancelWatchdogOnly(appContext)
            ensurePeriodicScheduled(appContext, settings.backgroundUnifiedScan)
            if (!isWorkerScanActive() && activeForegroundJob?.isActive == true && mutableProgress.value.scanning &&
                !BackgroundMediaScanService.isRunning
            ) {
                BackgroundMediaScanService.startIfAllowed(appContext)
            }
            return
        }

        // Clear UI touch/scroll gates so background scanning never waits on stale UI flags.
        PhotoAnalysisWork.setTouching(false)
        PhotoAnalysisWork.setDocumentsScrolling(false)
        PhotoAnalysisWork.setInteractionBusy(false)

        if (!settings.backgroundUnifiedScan || isUserPaused(appContext) || !hasPendingWork()) return
        scheduleWatchdog(
            context = appContext,
            delaySeconds = WATCHDOG_INITIAL_DELAY_SECONDS,
            replaceExisting = true
        )
        if (isWorkerScanActive()) return
        if (BackgroundMediaScanService.isRunning && hasActiveScan()) {
            Log.i(TAG, "UI backgrounded; ForegroundService continues unified scan (${mutableProgress.value.indexedCount}/${mutableProgress.value.totalCount})")
        } else {
            val startedService = BackgroundMediaScanService.startIfAllowed(appContext)
            Log.i(TAG, "UI backgrounded without active service (startedService=$startedService); enqueuing expedited background worker")
            enqueueBackgroundContinuation(appContext)
        }
    }

    fun handleWatchdogTrigger(context: Context) {
        val appContext = context.applicationContext
        loadPersistedSummary(appContext)
        val settings = GallerySettingsRepository(appContext).initialSettings()
        if (!settings.backgroundUnifiedScan || isUserPaused(appContext) || !hasPendingWork()) {
            cancelWatchdogOnly(appContext)
            return
        }
        val access = MediaPermissions.currentAccess(appContext)
        if (!access.hasAccess || MediaKind.Images !in access.mediaKinds) {
            cancelWatchdogOnly(appContext)
            return
        }
        // WorkManager owns the running slice and its execution deadline. A watchdog tick only
        // rearms monitoring while the worker owns the scan, including during a slow final write.
        if (isWorkerScanActive() || isServiceActivelyScanning() || (uiVisible && hasFreshScanHeartbeat())) {
            if (!uiVisible) {
                scheduleWatchdog(
                    context = appContext,
                    delaySeconds = WATCHDOG_STEADY_DELAY_SECONDS,
                    replaceExisting = true
                )
            }
            return
        }

        if (hasActiveScan() || BackgroundMediaScanService.isRunning) {
            val wakeLock = acquireWatchdogWakeLock(appContext)
            scope.launch {
                try {
                    // Wait sequentially for stalled job teardown before promoting FGS or Worker.
                    cancelStalledForegroundScanForWorker(appContext)
                    resumeBackgroundFromWatchdogLocked(appContext)
                } finally {
                    releaseWakeLock(wakeLock)
                }
            }
        } else {
            resumeBackgroundFromWatchdogLocked(appContext)
        }
    }

    private fun resumeBackgroundFromWatchdogLocked(appContext: Context) {
        if (isWorkerScanActive()) return
        val startedService = BackgroundMediaScanService.startIfAllowed(appContext)
        Log.i(
            TAG,
            "Watchdog resuming background scan (startedService=$startedService, progress=${mutableProgress.value.indexedCount}/${mutableProgress.value.totalCount})"
        )
        enqueueBackgroundContinuation(appContext)
        scheduleWatchdog(
            context = appContext,
            delaySeconds = WATCHDOG_STEADY_DELAY_SECONDS,
            replaceExisting = true
        )
    }

    fun onServiceTimeout(context: Context) {
        val appContext = context.applicationContext
        activeForegroundJob?.cancel()
        activeForegroundJob = null
        scheduleWatchdog(
            context = appContext,
            delaySeconds = WATCHDOG_INITIAL_DELAY_SECONDS,
            replaceExisting = true
        )
        enqueueBackgroundContinuation(
            context = appContext,
            expedited = true,
            synchronousCommit = true
        )
    }

    fun pauseScan(context: Context) {
        val appContext = context.applicationContext
        setUserPaused(appContext, true)
        activeForegroundJob?.cancel()
        activeForegroundJob = null
        cancelBackgroundWorks(appContext, includePeriodic = false)
        BackgroundMediaScanService.stop(appContext)
        mutableProgress.value = mutableProgress.value.copy(
            scanning = false,
            runningInBackground = false,
            paused = true
        )
    }

    fun onPeoplePreferenceChanged(context: Context, mediaItems: List<MediaItem>, favorites: Set<String>, enabled: Boolean) {
        if (enabled && !isUserPaused(context)) {
            startForegroundIfNeeded(context, mediaItems, favorites, force = true)
        } else if (!enabled && hasActiveScan() && mediaItems.isNotEmpty()) {
            // Restart active scan immediately without People face extraction when user turns People OFF.
            startForegroundIfNeeded(context, mediaItems, favorites, force = false)
        }
    }

    fun onUnifiedBackgroundSettingChanged(
        context: Context,
        enabled: Boolean,
        mediaItems: List<MediaItem>,
        favorites: Set<String>
    ) {
        val appContext = context.applicationContext
        if (!enabled) {
            activeForegroundJob?.cancel()
            activeForegroundJob = null
            cancelBackgroundWorks(appContext, includePeriodic = true)
            BackgroundMediaScanService.stop(appContext)
            mutableProgress.value = mutableProgress.value.copy(scanning = false, runningInBackground = false)
        } else {
            setUserPaused(appContext, false)
            ensurePeriodicScheduled(appContext, enabled = true)
            if (mediaItems.isNotEmpty()) {
                startForegroundIfNeeded(appContext, mediaItems, favorites, force = true)
            }
        }
    }

    fun enqueueBackgroundContinuation(
        context: Context,
        expedited: Boolean = true,
        synchronousCommit: Boolean = false,
        appendIfSelfRunning: Boolean = false
    ) {
        val appContext = context.applicationContext
        val settings = GallerySettingsRepository(appContext).initialSettings()
        if (!settings.backgroundUnifiedScan || isUserPaused(appContext)) return
        if (!hasPendingWork()) return

        val builder = OneTimeWorkRequestBuilder<BackgroundMediaScanWorker>()
            .addTag(WORK_TAG)
        if (expedited) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }
        val policy = if (appendIfSelfRunning) {
            ExistingWorkPolicy.APPEND_OR_REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        val operation = WorkManager.getInstance(appContext).enqueueUniqueWork(
            WORK_NAME_IMMEDIATE,
            policy,
            builder.build()
        )
        if (synchronousCommit) {
            runCatching { operation.result.get(400L, TimeUnit.MILLISECONDS) }
        }
    }

    fun scheduleWatchdog(
        context: Context,
        delaySeconds: Long = WATCHDOG_STEADY_DELAY_SECONDS,
        replaceExisting: Boolean = false
    ) {
        val appContext = context.applicationContext
        loadPersistedSummary(appContext)
        val settings = GallerySettingsRepository(appContext).initialSettings()
        if (!settings.backgroundUnifiedScan || isUserPaused(appContext) || !hasPendingWork()) return
        val clampedDelaySeconds = delaySeconds.coerceAtLeast(5L)
        val delayMs = clampedDelaySeconds * 1_000L

        val alarmManager = appContext.getSystemService(AlarmManager::class.java)
        val alarmIntent = watchdogPendingIntent(appContext, PendingIntent.FLAG_UPDATE_CURRENT)
        if (alarmManager != null && alarmIntent != null) {
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    currentElapsedMs() + delayMs,
                    alarmIntent
                )
            }
        }

        val jobScheduler = appContext.getSystemService(JobScheduler::class.java)
        if (jobScheduler != null) {
            val existing = jobScheduler.getPendingJob(ScanWatchdogJobService.JOB_ID_WATCHDOG)
            if (replaceExisting || existing == null) {
                val jobInfo = JobInfo.Builder(
                    ScanWatchdogJobService.JOB_ID_WATCHDOG,
                    ComponentName(appContext, ScanWatchdogJobService::class.java)
                )
                    .setMinimumLatency(delayMs)
                    .setOverrideDeadline(delayMs + WATCHDOG_DEADLINE_WINDOW_MILLIS)
                    .setPersisted(true)
                    .build()
                runCatching { jobScheduler.schedule(jobInfo) }
            }
        }
    }

    private fun watchdogPendingIntent(context: Context, extraFlags: Int): PendingIntent? {
        val intent = Intent(context.applicationContext, ScanWatchdogReceiver::class.java).apply {
            action = ScanWatchdogReceiver.ACTION_WATCHDOG_CHECK
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            WATCHDOG_REQUEST_CODE,
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelWatchdogOnly(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java)
        val existingAlarm = watchdogPendingIntent(appContext, PendingIntent.FLAG_NO_CREATE)
        if (alarmManager != null && existingAlarm != null) {
            alarmManager.cancel(existingAlarm)
            existingAlarm.cancel()
        }
        appContext.getSystemService(JobScheduler::class.java)?.cancel(ScanWatchdogJobService.JOB_ID_WATCHDOG)
    }

    private fun cancelBackgroundWorks(context: Context, includePeriodic: Boolean) {
        val appContext = context.applicationContext
        cancelWatchdogOnly(appContext)
        val manager = WorkManager.getInstance(appContext)
        manager.cancelUniqueWork(WORK_NAME_IMMEDIATE)
        manager.cancelUniqueWork(WORK_NAME_WATCHDOG)
        if (includePeriodic) {
            manager.cancelUniqueWork(WORK_NAME_PERIODIC)
        }
    }

    fun ensurePeriodicScheduled(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            manager.cancelUniqueWork(WORK_NAME_PERIODIC)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackgroundMediaScanWorker>(12, TimeUnit.HOURS)
            .addTag(WORK_TAG)
            .build()
        manager.enqueueUniquePeriodicWork(
            WORK_NAME_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    internal suspend fun runWorkerSlice(
        context: Context,
        mediaItems: List<MediaItem>,
        favorites: Set<String>,
        timeBudgetMillis: Long
    ): UnifiedScanRunSummary {
        val appContext = context.applicationContext
        val includePeople = PeopleRepository(appContext).enabled
        return executePass(
            context = appContext,
            mediaItems = mediaItems,
            favorites = favorites,
            includePeople = includePeople,
            backgroundMode = true,
            timeBudgetMillis = timeBudgetMillis,
            owner = ScanOwner.Worker
        )
    }

    private suspend fun executePass(
        context: Context,
        mediaItems: List<MediaItem>,
        favorites: Set<String>,
        includePeople: Boolean,
        backgroundMode: Boolean,
        timeBudgetMillis: Long,
        owner: ScanOwner = ScanOwner.Foreground
    ): UnifiedScanRunSummary = runMutex.withLock {
        val hasLocationPermission = hasMediaLocationAccess(context)
        lastScanHeartbeatElapsedMs = currentElapsedMs()
        val workerWakeLock = if (backgroundMode) acquireWorkerWakeLock(context) else null
        val env = AndroidUnifiedPhotoStore(context, favorites, includePeople)
        scanOwner = owner
        var lastPersistedIndexedCount = -1
        try {
            val summary = UnifiedScanEngine.runSinglePass(
                mediaItems = mediaItems,
                favorites = favorites,
                includePeople = includePeople,
                allowNegativePlacesCache = hasLocationPermission,
                backgroundMode = backgroundMode,
                parallelism = 4,
                store = env,
                timeBudgetMillis = timeBudgetMillis,
                awaitPermit = { PhotoAnalysisWork.awaitUiIdle() },
                onProgress = { state ->
                    lastScanHeartbeatElapsedMs = currentElapsedMs()
                    if (state.scanning && !backgroundMode && uiVisible && !BackgroundMediaScanService.isRunning) {
                        BackgroundMediaScanService.startIfAllowed(context)
                    }
                    val completedAt = mutableProgress.value.lastCompletedEpochMillis
                    mutableProgress.value = state.copy(
                        runningInBackground = backgroundMode || !uiVisible,
                        lastCompletedEpochMillis = completedAt
                    )
                    if (
                        state.totalCount > 0 && (
                            lastPersistedIndexedCount < 0 ||
                                !state.scanning ||
                                state.pendingCount == 0 ||
                                kotlin.math.abs(state.indexedCount - lastPersistedIndexedCount) >= PERSIST_PROGRESS_STEP
                            )
                    ) {
                        lastPersistedIndexedCount = state.indexedCount
                        persistSummary(context, state.indexedCount, state.totalCount, state.failedCount, completedAt)
                    }
                },
                onBatchCommitted = {
                    lastScanHeartbeatElapsedMs = currentElapsedMs()
                    mutableIndexRevision.value += 1
                }
            )
            Log.i(
                TAG,
                "Unified pass finished: indexed=${summary.indexedCount}/${summary.totalCount}, failed=${summary.failedCount}, remaining=${summary.pendingRemaining}, bg=$backgroundMode"
            )
            val completedAt = if (summary.pendingRemaining == 0 && summary.totalCount > 0) {
                System.currentTimeMillis()
            } else {
                mutableProgress.value.lastCompletedEpochMillis
            }
            persistSummary(context, summary.indexedCount, summary.totalCount, summary.failedCount, completedAt)
            mutableProgress.value = UnifiedScanProgress(
                scanning = false,
                runningInBackground = false,
                indexedCount = summary.indexedCount,
                totalCount = summary.totalCount,
                baselineCount = summary.indexedCount,
                pendingCount = summary.pendingRemaining,
                momentsIndexedCount = summary.momentsIndexedCount,
                momentsTotalCount = summary.momentsTotalCount,
                includePeople = includePeople,
                paused = isUserPaused(context),
                lastCompletedEpochMillis = completedAt,
                failedCount = summary.failedCount
            )
            if (summary.pendingRemaining == 0) {
                cancelWatchdogOnly(context)
                BackgroundMediaScanService.clearNotifications(context)
            }
            mutableIndexRevision.value += 1
            summary
        } finally {
            try {
                env.close()
            } finally {
                releaseWakeLock(workerWakeLock)
                scanOwner = null
                val current = mutableProgress.value
                if (current.scanning) {
                    mutableProgress.value = current.copy(scanning = false, runningInBackground = false)
                }
            }
        }
    }

    private fun acquireWorkerWakeLock(context: Context): PowerManager.WakeLock? {
        val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return null
        return runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WORKER_WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WORKER_WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()
    }

    private fun acquireWatchdogWakeLock(context: Context): PowerManager.WakeLock? {
        val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return null
        return runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WATCHDOG_WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WATCHDOG_WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()
    }

    private fun releaseWakeLock(wakeLock: PowerManager.WakeLock?) {
        if (wakeLock == null) return
        runCatching {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun currentElapsedMs(): Long = safeElapsedRealtimeMs()

    private fun persistSummary(context: Context, indexed: Int, total: Int, failed: Int, completedAt: Long) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_INDEXED, indexed)
            .putInt(KEY_TOTAL, total)
            .putInt(KEY_FAILED, failed)
            .putLong(KEY_COMPLETED_AT, completedAt)
            .apply()
    }

    private const val TAG = "UnifiedMediaIndex"
    private const val PREFS_NAME = "unified_media_index_state"
    private const val KEY_INDEXED = "last_indexed_count"
    private const val KEY_TOTAL = "last_total_count"
    private const val KEY_FAILED = "last_failed_count"
    private const val KEY_COMPLETED_AT = "last_completed_at"
    private const val KEY_USER_PAUSED = "user_paused"
    internal const val WORK_NAME_IMMEDIATE = "unified_media_background_scan"
    private const val WORK_NAME_WATCHDOG = "unified_media_background_watchdog"
    private const val WORK_NAME_PERIODIC = "unified_media_periodic_scan"
    private const val WORK_TAG = "unified_media_scan"
    private const val STALE_HEARTBEAT_MILLIS = 10_000L
    private const val WATCHDOG_INITIAL_DELAY_SECONDS = 12L
    private const val WATCHDOG_STEADY_DELAY_SECONDS = 45L
    private const val WATCHDOG_DEADLINE_WINDOW_MILLIS = 12_000L
    private const val WATCHDOG_REQUEST_CODE = 410902
    private const val PERSIST_PROGRESS_STEP = 64
    private const val WORKER_WAKE_LOCK_TAG = "com.example.nativegallery:UnifiedMediaWorker"
    private const val WATCHDOG_WAKE_LOCK_TAG = "com.example.nativegallery:UnifiedMediaWatchdog"
    private const val WORKER_WAKE_LOCK_TIMEOUT_MS = 9 * 60 * 1_000L
    private const val WATCHDOG_WAKE_LOCK_TIMEOUT_MS = 15_000L
}

internal class AndroidUnifiedPhotoStore(
    context: Context,
    private val favoriteIds: Set<String>,
    includePeople: Boolean
) : UnifiedPhotoIndexStore {
    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val docs = DocumentPhotoRepository(appContext)
    private val shots = ScreenshotRepository(appContext)
    private val moments = MomentAnalysisRepository(appContext, MomentAnalysisRepository.MOMENTS_DATABASE_NAME)
    private val privates = PrivateSharingRepository(appContext)
    private val people = PeopleRepository(appContext)
    private val places = PlacesRepository.createPersistent(appContext)

    @Volatile
    private var lastThermalCheckMs = 0L

    @Volatile
    private var cachedThermalSevere = false

    private val openCvReady: Boolean by lazy {
        runCatching { PhotoAnalysisWork.ensureOpenCvSingleThread() }.getOrDefault(false)
    }

    private val faceModelPaths: Pair<String, String> by lazy {
        people.ensureFaceModels()
    }

    private class OcrPoolSlot(slot: Int) {
        val mutex = Mutex()
        private val executor = PhotoAnalysisWork.inferenceExecutor(slot)
        private var client: TextRecognizer? = null
        private var scratch1024: Bitmap? = null
        private var scratch1280: Bitmap? = null

        fun recognizer(): TextRecognizer = client ?: TextRecognition.getClient(
            TextRecognizerOptions.Builder().setExecutor(executor).build()
        ).also { client = it }

        fun scratchFor(bitmap: Bitmap): Bitmap? {
            val edge = maxOf(bitmap.width, bitmap.height)
            return when {
                edge <= 1024 -> scratch1024?.takeIf { !it.isRecycled }
                    ?: Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).also { scratch1024 = it }
                edge <= 1280 -> scratch1280?.takeIf { !it.isRecycled }
                    ?: Bitmap.createBitmap(1280, 1280, Bitmap.Config.ARGB_8888).also { scratch1280 = it }
                else -> null
            }
        }

        fun close() {
            runCatching { client?.close() }
            client = null
            scratch1024?.recycle()
            scratch1024 = null
            scratch1280?.recycle()
            scratch1280 = null
        }
    }

    // Benchmark-verified sweet spot on Snapdragon/RMX3852: 2 shared TextRecognizer clients keep native
    // thread contention minimal while coalescing 4-up <=1536px batches at ~28 items/s.
    private val sharedOcrPool = Array(2) { slot -> OcrPoolSlot(slot) }

    private suspend fun runOcrGroup(
        ocrSlot: OcrPoolSlot,
        bitmaps: List<Bitmap>
    ): List<LocalTextResult?> {
        if (bitmaps.isEmpty()) return emptyList()
        return ocrSlot.mutex.withLock {
            val recognizer = ocrSlot.recognizer()

            suspend fun recognizeSingle(bitmap: Bitmap, attempts: Int): LocalTextResult? {
                repeat(attempts) {
                    PhotoAnalysisWork.awaitUiIdle()
                    currentCoroutineContext().ensureActive()
                    try {
                        return recognizeUsefulPhotoFixed(bitmap, recognizer, ocrSlot.scratchFor(bitmap))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Retry on the existing bitmap. A failed attempt leaves no OCR cache record.
                    }
                }
                return null
            }

            if (bitmaps.size >= 3) {
                try {
                    recognizePhotoTextBatch(
                        bitmaps = bitmaps,
                        recognizer = recognizer,
                        awaitYield = {
                            PhotoAnalysisWork.awaitUiIdle()
                        }
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    bitmaps.map { recognizeSingle(it, attempts = 1) }
                }
            } else {
                bitmaps.map { recognizeSingle(it, attempts = 2) }
            }
        }
    }

    private val sharedLabelers = arrayOfNulls<ImageLabeler>(2)
    private val labelerInitLock = Any()

    private fun sharedLabelerFor(slot: Int): ImageLabeler {
        val idx = (slot and Int.MAX_VALUE) % sharedLabelers.size
        sharedLabelers[idx]?.let { return it }
        return synchronized(labelerInitLock) {
            sharedLabelers[idx] ?: ImageLabeling.getClient(
                ImageLabelerOptions.Builder()
                    .setConfidenceThreshold(0.42f)
                    .setExecutor(PhotoAnalysisWork.inferenceExecutor(idx))
                    .build()
            ).also { sharedLabelers[idx] = it }
        }
    }

    private class WorkerResources(
        private val openCvReady: Boolean,
        private val modelPaths: () -> Pair<String, String>
    ) {
        private var detector: FaceDetectorYN? = null
        private var recognizer: FaceRecognizerSF? = null
        val rgbaMat = Mat()
        val bgrMat = Mat()
        val memoryScratch = MemoryAnalysisScratch()

        fun faceDetector(): FaceDetectorYN? {
            if (!openCvReady) return null
            return detector ?: FaceDetectorYN.create(
                modelPaths().first,
                "",
                CvSize(640.0, 640.0),
                0.8f
            ).also { detector = it }
        }

        fun faceRecognizer(): FaceRecognizerSF? {
            if (!openCvReady) return null
            return recognizer ?: FaceRecognizerSF.create(modelPaths().second, "").also { recognizer = it }
        }

        fun close() {
            memoryScratch.recycle()
            rgbaMat.release()
            bgrMat.release()
        }
    }

    private val workerResources = Array(4) {
        lazy { WorkerResources(openCvReady) { faceModelPaths } }
    }

    override suspend fun loadIndexedSnapshot(
        photos: List<MediaItem>,
        includePeople: Boolean,
        allowNegativePlacesCache: Boolean
    ): UnifiedIndexedState {
        val docIds = docs.indexedIds(photos, pruneOrphans = false)
        val shotIds = shots.indexedIds(photos)
        val momentIds = moments.cachedIds(photos.filter(::isMemoryCandidateSafe))
        val privateIds = privates.indexedIds(photos)
        val peopleIds = if (includePeople) people.indexedIds(photos) else emptySet()
        val placeIds = places.cachedIds(photos, allowNegativePlacesCache)
        return UnifiedIndexedState(
            indexedDocIds = docIds,
            indexedShotIds = shotIds,
            indexedMomentIds = momentIds,
            indexedPrivateIds = privateIds,
            indexedPeopleIds = peopleIds,
            cachedLocationIds = placeIds
        )
    }

    private fun isMemoryCandidateSafe(item: MediaItem): Boolean =
        isMemoryCandidate(item, favorite = item.id in favoriteIds)

    private fun initialDecodeEdge(plan: UnifiedItemPlan): Int =
        if (plan.needScreenshotOcr || plan.needDocumentOcr || plan.needPrivateRegions) 736 else 640

    override suspend fun prepareForAnalysis(item: MediaItem, plan: UnifiedItemPlan): PreparedItemInput {
        val uri = item.contentUri
        if (!plan.needsBitmapDecode) {
            val location = if (plan.needPlacesExif) places.extractLocation(uri) else null
            return PreparedItemInput(item = item, plan = plan, location = location)
        }
        if (uri == null) {
            return PreparedItemInput(item = item, plan = plan, bitmapFailed = true)
        }
        val initialEdge = initialDecodeEdge(plan)
        val preferredUri = if (plan.needPlacesExif) places.preferredLocationUri(uri) else uri
        val canReadMissingLocation = plan.needPlacesExif && places.isOriginalLocationUri(uri, preferredUri)
        val decoded = decodeSinglePassWithExifLocation(
            context = appContext,
            sourceUri = uri,
            preferredUri = preferredUri,
            maxEdge = initialEdge,
            needLocation = plan.needPlacesExif,
            locationFromExif = { places.extractLocationFromExif(it, canReadMissingLocation) },
            fallbackLocation = { places.extractLocation(uri) }
        )
        return PreparedItemInput(
            item = item,
            plan = plan,
            location = decoded.location,
            initialBitmap = decoded.bitmap,
            bitmapFailed = decoded.bitmap == null
        )
    }

    override suspend fun analyzeSinglePass(
        item: MediaItem,
        plan: UnifiedItemPlan,
        slot: Int,
        backgroundMode: Boolean
    ): UnifiedItemOutput = analyzeBatch(listOf(item to plan), slot, backgroundMode).single()

    override suspend fun analyzeBatch(
        requests: List<Pair<MediaItem, UnifiedItemPlan>>,
        slot: Int,
        backgroundMode: Boolean
    ): List<UnifiedItemOutput> {
        val prepared = ArrayList<PreparedItemInput>(requests.size)
        try {
            for ((item, plan) in requests) {
                prepared.add(prepareForAnalysis(item, plan))
            }
            return analyzePreparedBatch(prepared, slot, backgroundMode)
        } catch (cancelled: CancellationException) {
            prepared.forEach { discardPrepared(it) }
            throw cancelled
        }
    }

    private suspend fun evaluatePreparedItems(
        requests: List<PreparedItemInput>,
        slot: Int,
        backgroundMode: Boolean,
        onImmediate: suspend (index: Int, output: UnifiedItemOutput) -> Unit,
        onDeferred: suspend (index: Int, deferred: DeferredOcrItem) -> Unit
    ) {
        if (backgroundMode && isThermallySevere()) {
            delay(BACKGROUND_THERMAL_PACE_MS)
        }
        var currentIndex = 0
        try {
            while (currentIndex < requests.size) {
                val index = currentIndex
                val prepared = requests[index]
                currentIndex++
                val item = prepared.item
                val plan = prepared.plan
                val location = prepared.location
                if (!plan.needsBitmapDecode) {
                    onImmediate(index, UnifiedItemOutput(item = item, plan = plan, location = location))
                    continue
                }

                val initialBitmap = prepared.initialBitmap
                if (prepared.bitmapFailed || initialBitmap == null || initialBitmap.isRecycled) {
                    onImmediate(index, UnifiedItemOutput(item = item, plan = plan, location = location, bitmapFailed = true))
                    continue
                }

                PhotoAnalysisWork.awaitUiIdle()
                currentCoroutineContext().ensureActive()
                val resources = workerResources[slot.coerceIn(0, workerResources.lastIndex)].value

                var ownedInitial: Bitmap? = initialBitmap
                var ownedSmall: Bitmap? = null
                var unownedFaces: List<IndexedFace>? = null
                var sendingOutput = false
                try {
                    val smallBitmap = scaleDownIfLarger(initialBitmap, 640).also {
                        if (it !== initialBitmap) ownedSmall = it
                    }

                    val metrics: MemoryImageMetrics? = if (plan.needMomentEvidence) {
                        memoryImageMetrics(smallBitmap)
                    } else {
                        null
                    }

                    val runLabeler = metrics != null && metrics.quality > 0f
                    // Start ImageLabeler async on its inference executor FIRST so it overlaps
                    // cleanly with OpenCV YuNet/SFace and DocumentTextPrefilter on this worker.
                    val labelTask = if (runLabeler) {
                        val labelInput = resources.memoryScratch.prepareLabelerInput(smallBitmap)
                        sharedLabelerFor(slot).process(InputImage.fromBitmap(labelInput, 0))
                    } else {
                        null
                    }

                    var detectedFaces: DetectedFacesForIndexing? = null
                    var precomputedPrefilter: Boolean? = null
                    var labels: Map<String, Float>? = null

                    try {
                        if (plan.needPrivateRegions || plan.needPeopleFaces) {
                            val detector = resources.faceDetector()
                            if (detector != null) {
                                Utils.bitmapToMat(smallBitmap, resources.rgbaMat)
                                Imgproc.cvtColor(resources.rgbaMat, resources.bgrMat, Imgproc.COLOR_RGBA2BGR)
                                val sf = if (plan.needPeopleFaces) resources.faceRecognizer() else null
                                detectedFaces = people.detectFacesForIndexing(
                                    bgrImage = resources.bgrMat,
                                    width = smallBitmap.width,
                                    height = smallBitmap.height,
                                    detector = detector,
                                    recognizer = sf,
                                    extractPeopleFaces = plan.needPeopleFaces
                                )
                                if (detectedFaces.peopleFaces.isNotEmpty()) {
                                    unownedFaces = detectedFaces.peopleFaces
                                }
                            }
                        }

                        if (plan.needDocumentOcr && !hasDocumentFilenameHint(item)) {
                            precomputedPrefilter = DocumentTextPrefilter.mightContainDocumentText(smallBitmap)
                        }

                        if (labelTask != null) {
                            val labelList = labelTask.awaitPhotoTask()
                            val labelMap = HashMap<String, Float>(labelList.size * 2)
                            for (label in labelList) labelMap[label.text] = label.confidence
                            labels = labelMap
                        }
                    } finally {
                        // Keep labelerCanvasBitmap untouched until ML Kit finishes reading it.
                        if (labelTask != null && !labelTask.isComplete) {
                            withContext(NonCancellable) { runCatching { labelTask.awaitPhotoTask() } }
                        }
                    }

                    val preSubject = if (plan.needMomentEvidence && metrics != null && labels != null && metrics.quality > 0f) {
                        memoryTheme(labels, 0f, 0)
                    } else {
                        null
                    }

                    fun prefilterHasText(): Boolean {
                        return precomputedPrefilter ?: DocumentTextPrefilter.mightContainDocumentText(smallBitmap).also {
                            precomputedPrefilter = it
                        }
                    }

                    val docHint = hasDocumentFilenameHint(item)
                    val docLabelCue = labels != null && MomentAnalysisRepository.hasDocumentLabelCue(labels)
                    val wantsDocOcr = plan.needDocumentOcr && (
                        docHint ||
                            docLabelCue ||
                            prefilterHasText()
                        )
                    val wantsMomentTextVerify = plan.needMomentEvidence && preSubject != null &&
                        (wantsDocOcr || prefilterHasText())
                    val needsOcrNow = plan.needScreenshotOcr || plan.needPrivateRegions || wantsDocOcr || wantsMomentTextVerify

                    if (!needsOcrNow) {
                        val momentEvidence = if (plan.needMomentEvidence && metrics != null) {
                            if (metrics.quality <= 0f) {
                                MemoryEvidence(null, 0f, metrics.fingerprint)
                            } else {
                                MomentAnalysisRepository.evaluateLabels(
                                    bitmap = smallBitmap,
                                    metrics = metrics,
                                    labels = labels.orEmpty(),
                                    precomputedText = null,
                                    textRecognizer = null
                                )
                            }
                        } else {
                            null
                        }

                        val peoplePhoto = if (plan.needPeopleFaces && (detectedFaces != null || !openCvReady)) {
                            IndexedPhoto(people.photoFingerprint(item), detectedFaces?.peopleFaces.orEmpty())
                        } else {
                            null
                        }

                        val output = UnifiedItemOutput(
                            item = item,
                            plan = plan,
                            textResult = if (plan.needDocumentOcr) EMPTY_LOCAL_TEXT_RESULT else null,
                            ocrAttempted = plan.needDocumentOcr,
                            memoryEvidence = momentEvidence,
                            privateRegions = null,
                            peoplePhoto = peoplePhoto,
                            location = location
                        )
                        sendingOutput = true
                        onImmediate(index, output)
                        unownedFaces = null
                    } else {
                        // Recycle 640px small copy immediately before queuing 736px bitmap for Stage 3 OCR.
                        ownedSmall?.recycle()
                        ownedSmall = null

                        val ocrBitmap = ownedInitial ?: throw IllegalStateException("Missing OCR bitmap")
                        val deferred = DeferredOcrItem(
                            item = item,
                            plan = plan,
                            location = location,
                            metrics = metrics,
                            labels = labels,
                            detectedFaces = detectedFaces,
                            ocrBitmap = ocrBitmap
                        )
                        sendingOutput = true
                        onDeferred(index, deferred)
                        ownedInitial = null
                        unownedFaces = null
                    }
                } catch (cancelled: CancellationException) {
                    unownedFaces?.let { people.discardFaceCrops(it) }
                    throw cancelled
                } catch (e: Exception) {
                    unownedFaces?.let { people.discardFaceCrops(it) }
                    if (sendingOutput) throw e
                    onImmediate(
                        index,
                        UnifiedItemOutput(
                            item = item,
                            plan = plan,
                            location = location,
                            bitmapFailed = true
                        )
                    )
                } finally {
                    ownedSmall?.recycle()
                    ownedInitial?.recycle()
                }
            }
        } catch (t: Throwable) {
            for (rem in currentIndex until requests.size) {
                discardPrepared(requests[rem])
            }
            throw t
        }
    }

    private suspend fun buildOcrOutput(
        entry: DeferredOcrItem,
        initialTextResult: LocalTextResult?,
        ocrSlot: OcrPoolSlot
    ): UnifiedItemOutput {
        var textResult = initialTextResult
        if (textResult != null && !entry.plan.needPrivateRegions) {
            val origMax = maxOf(entry.item.width ?: 1025, entry.item.height ?: 1025)
            val bmpMax = maxOf(entry.ocrBitmap.width, entry.ocrBitmap.height)
            if (origMax >= 896 && bmpMax < 896) {
                val needsDocConfirm = entry.plan.needDocumentOcr &&
                    classifyDocumentPhoto(textResult.text, textResult.lines.size, textResult.blockCount) == null &&
                    (textResult.text.length in 55..259 ||
                        textResult.lines.size in 3..5 ||
                        (hasDocumentFilenameHint(entry.item) && textResult.text.isNotEmpty()))
                val needsShotConfirm = entry.plan.needScreenshotOcr && textResult.text.length in 10..39
                if (needsDocConfirm || needsShotConfirm) {
                    val highRes = decodeSinglePassBitmap(appContext, entry.item, 1024)
                    if (highRes != null) {
                        try {
                            val upgraded = runOcrGroup(ocrSlot, listOf(highRes)).firstOrNull()
                            if (upgraded != null && upgraded.text.length > textResult.text.length) {
                                textResult = upgraded
                            }
                        } finally {
                            highRes.recycle()
                        }
                    }
                }
            }
        }
        val ocrAttempted = textResult != null

        val momentEvidence = if (entry.plan.needMomentEvidence && entry.metrics != null) {
            if (entry.metrics.quality <= 0f) {
                MemoryEvidence(null, 0f, entry.metrics.fingerprint)
            } else {
                MomentAnalysisRepository.evaluateLabels(
                    bitmap = entry.ocrBitmap,
                    metrics = entry.metrics,
                    labels = entry.labels.orEmpty(),
                    precomputedText = textResult,
                    textRecognizer = null
                )
            }
        } else {
            null
        }

        val privateRegions = if (entry.plan.needPrivateRegions && (ocrAttempted || entry.detectedFaces != null)) {
            buildPrivacyRegions(textResult, entry.detectedFaces?.privateBoxes.orEmpty())
        } else {
            null
        }

        val peoplePhoto = if (entry.plan.needPeopleFaces && (entry.detectedFaces != null || !openCvReady)) {
            IndexedPhoto(people.photoFingerprint(entry.item), entry.detectedFaces?.peopleFaces.orEmpty())
        } else {
            null
        }

        return UnifiedItemOutput(
            item = entry.item,
            plan = entry.plan,
            textResult = textResult,
            ocrAttempted = ocrAttempted,
            memoryEvidence = momentEvidence,
            privateRegions = privateRegions,
            peoplePhoto = peoplePhoto,
            location = entry.location
        )
    }

    override suspend fun analyzePreparedDecoupled(
        requests: List<PreparedItemInput>,
        slot: Int,
        backgroundMode: Boolean,
        onImmediateOutput: suspend (UnifiedItemOutput) -> Unit,
        onDeferredOcr: suspend (DeferredOcrItem) -> Unit
    ) {
        evaluatePreparedItems(
            requests = requests,
            slot = slot,
            backgroundMode = backgroundMode,
            onImmediate = { _, output -> onImmediateOutput(output) },
            onDeferred = { _, deferred -> onDeferredOcr(deferred) }
        )
    }

    override suspend fun finishOcrBatch(
        items: List<DeferredOcrItem>,
        ocrSlotIndex: Int,
        backgroundMode: Boolean
    ): List<UnifiedItemOutput> {
        if (items.isEmpty()) return emptyList()
        val ocrPoolSlot = sharedOcrPool[(ocrSlotIndex and Int.MAX_VALUE) % sharedOcrPool.size]
        val outputs = ArrayList<UnifiedItemOutput>(items.size)
        var ownershipTransferred = false
        try {
            val ocrResults = runOcrGroup(ocrPoolSlot, items.map { it.ocrBitmap })
            for (i in items.indices) {
                outputs.add(buildOcrOutput(items[i], ocrResults.getOrNull(i), ocrPoolSlot))
            }
            ownershipTransferred = true
            return outputs
        } catch (cancelled: CancellationException) {
            if (!ownershipTransferred) {
                items.forEach { entry ->
                    entry.detectedFaces?.peopleFaces?.let { people.discardFaceCrops(it) }
                }
            }
            throw cancelled
        } catch (_: Exception) {
            items.forEach { entry ->
                entry.detectedFaces?.peopleFaces?.let { people.discardFaceCrops(it) }
            }
            return items.map { entry ->
                UnifiedItemOutput(
                    item = entry.item,
                    plan = entry.plan,
                    location = entry.location,
                    bitmapFailed = true
                )
            }
        } finally {
            withContext(NonCancellable) {
                items.forEach { entry ->
                    if (!entry.ocrBitmap.isRecycled) {
                        entry.ocrBitmap.recycle()
                    }
                }
            }
        }
    }

    override suspend fun analyzePreparedBatch(
        requests: List<PreparedItemInput>,
        slot: Int,
        backgroundMode: Boolean
    ): List<UnifiedItemOutput> {
        val outputs = arrayOfNulls<UnifiedItemOutput>(requests.size)
        val pendingIndices = ArrayList<Int>(requests.size)
        val pendingOcr = ArrayList<DeferredOcrItem>(requests.size)
        try {
            evaluatePreparedItems(
                requests = requests,
                slot = slot,
                backgroundMode = backgroundMode,
                onImmediate = { index, output -> outputs[index] = output },
                onDeferred = { index, deferred ->
                    pendingIndices.add(index)
                    pendingOcr.add(deferred)
                }
            )
            if (pendingOcr.isNotEmpty()) {
                val finished = finishOcrBatch(pendingOcr, slot, backgroundMode)
                for (i in pendingIndices.indices) {
                    outputs[pendingIndices[i]] = finished[i]
                }
                pendingOcr.clear()
            }
        } catch (cancelled: CancellationException) {
            outputs.forEach { it?.let(::discardOutput) }
            pendingOcr.forEach { discardDeferredOcr(it) }
            throw cancelled
        }

        return List(requests.size) { i ->
            outputs[i] ?: UnifiedItemOutput(
                item = requests[i].item,
                plan = requests[i].plan,
                bitmapFailed = true
            )
        }
    }

    override fun discardDeferredOcr(item: DeferredOcrItem) {
        if (!item.ocrBitmap.isRecycled) {
            item.ocrBitmap.recycle()
        }
        item.detectedFaces?.peopleFaces?.let { people.discardFaceCrops(it) }
    }

    private fun isThermallySevere(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val pm = powerManager ?: return false
        val now = safeElapsedRealtimeMs()
        if (now - lastThermalCheckMs >= THERMAL_POLL_INTERVAL_MS) {
            lastThermalCheckMs = now
            cachedThermalSevere = pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        }
        return cachedThermalSevere
    }

    override suspend fun flushBatch(
        outputs: List<UnifiedItemOutput>,
        allPhotos: List<MediaItem>,
        includePeople: Boolean,
        allowNegativePlacesCache: Boolean,
        rebuildPeopleGroups: Boolean,
        pruneOrphans: Boolean
    ) {
        val docRecords = mutableListOf<Pair<MediaItem, LocalTextResult?>>()
        val shotRecords = mutableListOf<Pair<MediaItem, LocalTextResult>>()
        val momentRecords = mutableListOf<Pair<MediaItem, MemoryEvidence>>()
        val privateRecords = mutableListOf<Pair<MediaItem, List<PrivacyRegion>>>()
        val peopleRecords = linkedMapOf<String, IndexedPhoto>()
        val placeRecords = mutableListOf<Pair<MediaItem, PhotoLocation?>>()

        outputs.forEach { output ->
            val item = output.item
            if (output.plan.docNonCandidateNegative) {
                docRecords += item to null
            } else if (output.plan.needDocumentOcr && output.ocrAttempted) {
                docRecords += item to output.textResult
            }
            if (output.plan.needScreenshotOcr && output.textResult != null) {
                shotRecords += item to output.textResult
            }
            if (output.plan.needMomentEvidence && output.memoryEvidence != null) {
                momentRecords += item to output.memoryEvidence
            }
            if (output.plan.needPrivateRegions && output.privateRegions != null) {
                privateRecords += item to output.privateRegions
            }
            if (output.plan.needPeopleFaces && output.peoplePhoto != null) {
                peopleRecords[item.id] = output.peoplePhoto
            }
            if (output.plan.needPlacesExif && output.location != null) {
                placeRecords += item to output.location.location
            }
        }

        docs.recordSinglePassBatch(docRecords)
        shots.recordSinglePassBatch(shotRecords)
        moments.saveBatch(momentRecords)
        privates.saveRegionsBatch(privateRecords)
        places.saveLocationBatch(placeRecords, allowNegativePlacesCache)

        if (includePeople && (peopleRecords.isNotEmpty() || rebuildPeopleGroups || pruneOrphans)) {
            if (rebuildPeopleGroups || pruneOrphans) {
                people.saveBatchAndRebuildGroups(allPhotos, peopleRecords, pruneOrphans = pruneOrphans)
            } else if (peopleRecords.isNotEmpty()) {
                people.saveRecordsOnly(peopleRecords)
            }
        } else if (peopleRecords.isNotEmpty()) {
            peopleRecords.values.forEach { people.discardFaceCrops(it.faces) }
        }
    }

    override fun discardOutput(output: UnifiedItemOutput) {
        output.peoplePhoto?.let { people.discardFaceCrops(it.faces) }
    }

    override fun close() {
        sharedOcrPool.forEach { it.close() }
        synchronized(labelerInitLock) {
            for (i in sharedLabelers.indices) {
                runCatching { sharedLabelers[i]?.close() }
                sharedLabelers[i] = null
            }
        }
        workerResources.filter { it.isInitialized() }.forEach { it.value.close() }
        docs.close()
        shots.close()
        privates.close()
        places.close()
    }

    private companion object {
        const val THERMAL_POLL_INTERVAL_MS = 1_500L
        const val BACKGROUND_THERMAL_PACE_MS = 180L
    }
}

private fun scaleDownIfLarger(source: Bitmap, maxEdge: Int): Bitmap {
    val currentMax = maxOf(source.width, source.height)
    if (currentMax <= maxEdge) return source
    val scale = maxEdge.toFloat() / currentMax.toFloat()
    return Bitmap.createScaledBitmap(
        source,
        (source.width * scale).roundToInt().coerceAtLeast(1),
        (source.height * scale).roundToInt().coerceAtLeast(1),
        true
    )
}

private suspend fun decodeSinglePassBitmap(context: Context, item: MediaItem, maxEdge: Int): Bitmap? {
    val uri: Uri = item.contentUri ?: return null
    return runCatching { decodeSinglePassBitmapDirect(context, uri, maxEdge) }.getOrNull()
}
