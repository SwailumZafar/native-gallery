package com.example.nativegallery.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.nativegallery.data.ScreenshotEntry
import com.example.nativegallery.data.ScreenshotRepository
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ScreenshotsUiState(val entries: List<ScreenshotEntry> = emptyList(), val scanning: Boolean = false,
    val checked: Int = 0, val total: Int = 0, val error: String? = null, val baseline: Int = 0)

class ScreenshotsViewModel private constructor(application: Application, private val repository: ScreenshotRepository) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, ScreenshotRepository(application))
    internal constructor(application: Application, databaseName: String) : this(application, ScreenshotRepository(application, databaseName))
    private val mutable = MutableStateFlow(ScreenshotsUiState())
    val uiState = mutable.asStateFlow()
    private val edits = MutableStateFlow<Map<String, ScreenshotEntry>>(emptyMap())
    private val writes = Mutex()
    private var media: List<MediaItem> = emptyList()
    private var job: Job? = null
    @Volatile private var generation = 0L
    private var scanRequested = false

    fun updateLibrary(items: List<MediaItem>) {
        media = items
        val previous = job
        previous?.cancel()
        val current = ++generation
        job = viewModelScope.launch {
            previous?.join()
            try {
                val entries = repository.cached(items)
                if (current != generation) return@launch
                mutable.value = ScreenshotsUiState(entries = mergeEdits(entries), checked = entries.count { it.indexed }, total = entries.size, baseline = entries.count { it.indexed })
                if (scanRequested) {
                    scan(current, items)
                } else if (UnifiedMediaIndexCoordinator.isActivelyScanning()) {
                    combine(
                        UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged(),
                        UnifiedMediaIndexCoordinator.indexRevision
                    ) { scanning, revision -> scanning to revision }
                        .distinctUntilChanged()
                        .takeWhile { (scanning, _) -> scanning && current == generation }
                        .collect {
                            val updated = repository.cached(items)
                            if (current == generation) {
                                val done = updated.count { it.indexed }
                                mutable.update {
                                    it.copy(entries = mergeEdits(updated), checked = done, total = updated.size, scanning = done < updated.size)
                                }
                            }
                        }
                    val finalEntries = repository.cached(items)
                    if (current == generation) {
                        val done = finalEntries.count { it.indexed }
                        mutable.update {
                            it.copy(entries = mergeEdits(finalEntries), checked = done, total = finalEntries.size, scanning = false)
                        }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current == generation) mutable.update { it.copy(error = "Screenshots could not be loaded. Try opening this shelf again.") } }
        }
    }
    fun startScan() {
        scanRequested = true
        val previous = job
        previous?.cancel()
        val current = ++generation
        val snapshot = media.toList()
        mutable.update { it.copy(scanning = true, error = null) }
        job = viewModelScope.launch {
            previous?.join()
            scan(current, snapshot)
        }
    }
    private suspend fun scan(current: Long, snapshot: List<MediaItem>) {
        if (current != generation) return
        mutable.update { it.copy(scanning = true, error = null) }
        try {
            if (UnifiedMediaIndexCoordinator.isActivelyScanning()) {
                combine(
                    UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged(),
                    UnifiedMediaIndexCoordinator.indexRevision
                ) { scanning, revision -> scanning to revision }
                    .distinctUntilChanged()
                    .takeWhile { (scanning, _) -> scanning && current == generation }
                    .collect {
                        val updated = repository.cached(snapshot)
                        if (current == generation) {
                            mutable.update {
                                it.copy(
                                    entries = mergeEdits(updated),
                                    checked = updated.count { entry -> entry.indexed },
                                    total = updated.size
                                )
                            }
                        }
                    }
            }
            var initial = true
            var previousEntries: List<ScreenshotEntry>? = null
            var previousEdits: Map<String, ScreenshotEntry>? = null
            var merged = emptyList<ScreenshotEntry>()
            repository.scan(snapshot) { entries, checked, total, failed ->
                if (current == generation) {
                    mutable.update {
                        val latest = edits.value
                        if (entries !== previousEntries || latest !== previousEdits) {
                            merged = mergeEdits(entries, latest); previousEntries = entries; previousEdits = latest
                        }
                        it.copy(entries = merged, checked = checked, total = total,
                        baseline = if (initial) checked else it.baseline,
                        error = if (failed > 0) "$failed screenshots could not be read. You can retry after scanning." else null)
                    }
                    initial = false
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (current == generation) mutable.update { it.copy(error = "Some screenshots could not be read. You can try scanning again.") } }
        finally { if (current == generation) mutable.update { it.copy(scanning = false) } }
    }
    fun suspendWork() { generation++; job?.cancel(); mutable.update { it.copy(scanning = false) } }
    fun stopScan() { scanRequested = false; suspendWork() }
    fun change(id: String, transform: (ScreenshotEntry) -> ScreenshotEntry) {
        val current = mutable.value.entries.firstOrNull { it.media.id == id } ?: return
        val entry = transform(current)
        edits.update { it + (entry.media.id to entry) }
        mutable.update { state -> state.copy(entries = mergeEdits(state.entries)) }
        viewModelScope.launch {
            try { writes.withLock { repository.annotate(entry) } }
            catch (_: Exception) { mutable.update { it.copy(error = "That change could not be saved. Try again.") } }
        }
    }
    fun clearText() {
        stopScan()
        val previous = job
        val current = ++generation
        job = viewModelScope.launch {
            previous?.join()
            try {
                repository.clearIndex()
                val entries = repository.cached(media)
                if (current == generation) mutable.value = ScreenshotsUiState(entries = mergeEdits(entries), total = entries.size)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.update { it.copy(error = "The text index could not be cleared.") } }
        }
    }
    private fun mergeEdits(entries: List<ScreenshotEntry>, latest: Map<String, ScreenshotEntry> = edits.value): List<ScreenshotEntry> {
        return entries.map { entry -> latest[entry.media.id]?.let { entry.copy(pinned = it.pinned, done = it.done, followUp = it.followUp,
            manualCategory = it.manualCategory) } ?: entry }
    }
    override fun onCleared() { repository.close(); super.onCleared() }
}
