package com.example.nativegallery.ui

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.nativegallery.data.GallerySnapshot
import com.example.nativegallery.data.GallerySnapshotRefreshPolicy
import com.example.nativegallery.data.GalleryMediaSource
import com.example.nativegallery.data.GalleryMutationGate
import com.example.nativegallery.ui.components.GalleryImageWorkScheduler
import com.example.nativegallery.data.MediaAccessState
import com.example.nativegallery.data.MediaStoreGalleryRepository
import com.example.nativegallery.model.RecentlyDeletedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Immutable
internal data class GalleryMediaUiState(
    val mediaAccess: MediaAccessState,
    val snapshot: GallerySnapshot?,
    val trashedMedia: List<RecentlyDeletedMedia>,
    val initialSyncComplete: Boolean,
    val trashLoading: Boolean = false,
    val trashLoadFailed: Boolean = false,
    val hasTrashSnapshot: Boolean = false
)

internal class GalleryMediaViewModel(
    private val repository: GalleryMediaSource,
    initialAccess: MediaAccessState,
    launchIntroVisible: Boolean = false
) : ViewModel() {
    private val introFinished = if (launchIntroVisible) CompletableDeferred<Unit>() else null
    private val refreshMutex = Mutex()
    private var scheduledRefresh: Job? = null
    private var quickRefresh: Job? = null
    private var trashedRefresh: Job? = null
    private var lastFullRefreshElapsedMillis = -1L
    private val mutationGate = GalleryMutationGate()
    private var observerRefresh: Job? = null
    private var arrivalRefreshPending = false
    private var observerRefreshPending = false
    private var suppressObserverFullRefreshUntilMillis = -1L
    private var fastPublicationRevision = 0L
    private var forceReconciliation = false

    private val _uiState = MutableStateFlow(
        GalleryMediaUiState(
            mediaAccess = initialAccess,
            snapshot = initialAccess.takeIf { it.hasAccess && !it.isLimited }
                ?.let { repository.cachedGallery(it.mediaKinds) },
            trashedMedia = emptyList(),
            trashLoading = initialAccess.hasAccess,
            initialSyncComplete = !initialAccess.hasAccess || (!initialAccess.isLimited && repository.hasCompleteCachedGallery(initialAccess.mediaKinds))
        )
    )
    val uiState: StateFlow<GalleryMediaUiState> = _uiState.asStateFlow()

    init {
        requestFullRefresh()
        viewModelScope.launch {
            introFinished?.await()
            delay(ColdStartFullRefreshYieldMillis)
            if (!_uiState.value.hasTrashSnapshot && trashedRefresh?.isActive != true) {
                requestTrashedRefresh()
            }
        }
    }

    fun finishLaunchIntro() {
        introFinished?.complete(Unit)
    }

    private suspend fun awaitIntroWithCachedLibrary(access: MediaAccessState) {
        val current = _uiState.value
        // A complete snapshot can reveal immediately. A cold or limited
        // library can still need its first query to make the intro ready.
        if (!access.isLimited && current.snapshot != null && current.initialSyncComplete) {
            introFinished?.await()
        }
    }

    fun updateAccess(access: MediaAccessState) {
        if (access == _uiState.value.mediaAccess) return
        scheduledRefresh?.cancel()
        quickRefresh?.cancel()
        trashedRefresh?.cancel()
        observerRefresh?.cancel()
        lastFullRefreshElapsedMillis = -1L
        _uiState.value = GalleryMediaUiState(
            mediaAccess = access,
            snapshot = access.takeIf { it.hasAccess && !it.isLimited }
                ?.let { repository.cachedGallery(it.mediaKinds) },
            trashedMedia = emptyList(),
            trashLoading = access.hasAccess,
            initialSyncComplete = !access.hasAccess || (!access.isLimited && repository.hasCompleteCachedGallery(access.mediaKinds))
        )
        requestFullRefresh()
        requestTrashedRefresh()
    }

    fun requestQuickRefresh() {
        if (mutationGate.isWriting) { observerRefreshPending = true; return }
        val access = _uiState.value.mediaAccess
        if (!access.hasAccess || scheduledRefresh?.isActive == true) return
        quickRefresh?.cancel()
        quickRefresh = viewModelScope.launch {
            refreshSafely { refreshMutex.withLock { refreshLatestPage(access) } }
        }
    }

    /** Completion belongs to the actual query, so pull-to-refresh cannot show a premature tick. */
    suspend fun refreshFromPull(): Boolean {
        scheduledRefresh?.join()
        val access = _uiState.value.mediaAccess
        if (!access.hasAccess || mutationGate.isWriting) return false
        return try {
            // A newest-page merge cannot detect removals or edits further down the library.
            refreshMutex.withLock { refreshFullLibrary(access) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            Log.w("GalleryMedia", "Pull refresh failed", error)
            false
        }
    }

    fun requestFullRefresh() {
        if (mutationGate.isWriting) { observerRefreshPending = true; return }
        if (scheduledRefresh?.isActive == true) return
        quickRefresh?.cancel()
        val access = _uiState.value.mediaAccess
        if (!access.hasAccess) {
            _uiState.update {
                it.copy(snapshot = null, trashedMedia = emptyList(), initialSyncComplete = true)
            }
            return
        }
        scheduledRefresh = viewModelScope.launch {
            do {
                observerRefreshPending = false
                if (!_uiState.value.initialSyncComplete && !access.isLimited) {
                    val revision = mutationGate.revision
                    val saved = withContext(Dispatchers.IO) { repository.loadSavedGallery(access) }
                    if (saved != null && isCurrentAccess(access) && mutationGate.canPublish(revision)) {
                        _uiState.update { it.copy(snapshot = saved, initialSyncComplete = true) }
                    }
                }
                val presentingFromCache = _uiState.value.snapshot != null
                if (presentingFromCache) {
                    delay(80L)
                    awaitIntroWithCachedLibrary(access)
                }
                refreshSafely {
                    val force = forceReconciliation
                    forceReconciliation = false
                    if (!force && presentingFromCache && !access.isLimited && withContext(Dispatchers.IO) {
                        repository.isCachedGalleryCurrent(access.mediaKinds)
                    }) return@refreshSafely
                    if (!presentingFromCache) {
                        refreshMutex.withLock { refreshLatestPage(access) }
                        delay(ColdStartFullRefreshYieldMillis)
                    } else if (_uiState.value.initialSyncComplete && !access.isLimited &&
                        SystemClock.elapsedRealtime() >= suppressObserverFullRefreshUntilMillis) {
                        refreshLatestPage(access, arrivalsOnly = true)
                    }
                    // Warm-library writes need one complete reconciliation, not three newest-page
                    // queries followed by a full scan for each item in a batch.
                    refreshMutex.withLock { refreshFullLibrary(access) }
                }
            } while (observerRefreshPending && !mutationGate.isWriting && isCurrentAccess(access))
        }
    }

    fun onAppResumed() {
        if (mutationGate.isWriting) { observerRefreshPending = true; return }
        val access = _uiState.value.mediaAccess
        if (!access.hasAccess) return
        requestTrashedRefresh()
        if (scheduledRefresh?.isActive == true || quickRefresh?.isActive == true) return

        scheduledRefresh = viewModelScope.launch {
            // Resuming a retained page must not immediately compete with its first
            // touch for CPU, disk and bitmap uploads.
            delay(120L)
            GalleryImageWorkScheduler.awaitIdle()
            if (!access.isLimited && withContext(Dispatchers.IO) {
                repository.isCachedGalleryCurrent(access.mediaKinds)
            }) {
                return@launch
            }
            refreshSafely { refreshMutex.withLock {
                val latestPageChanged = refreshLatestPage(access, arrivalsOnly = true)
                if (
                    isCurrentAccess(access) &&
                    GallerySnapshotRefreshPolicy.shouldRunResumeFullRefresh(
                        latestPageChanged = latestPageChanged,
                        lastFullRefreshMillis = lastFullRefreshElapsedMillis,
                        nowMillis = SystemClock.elapsedRealtime()
                    )
                ) {
                    refreshFullLibrary(access)
                }
            } }
        }
    }

    fun onMediaStoreChanged() {
        if (!_uiState.value.mediaAccess.hasAccess) return
        if (mutationGate.isWriting) { observerRefreshPending = true; return }
        val suppressFullRefresh = GallerySnapshotRefreshPolicy.shouldSuppressObserverFullRefresh(
            appWriteInFlight = mutationGate.isWriting,
            suppressionUntilMillis = suppressObserverFullRefreshUntilMillis,
            nowMillis = SystemClock.elapsedRealtime()
        )
        if (suppressFullRefresh && scheduledRefresh?.isActive == true) return
        observerRefreshPending = true
        arrivalRefreshPending = true
        if (observerRefresh?.isActive == true) return
        observerRefresh = viewModelScope.launch {
            val access = _uiState.value.mediaAccess
            awaitIntroWithCachedLibrary(access)
            do {
                arrivalRefreshPending = false
                delay(if (suppressFullRefresh) 180L else 32L)
                // Provider metadata notifications often arrive throughout a camera save.
                // Finish each small page instead of restarting its query on every event.
                if (!suppressFullRefresh && !access.isLimited && _uiState.value.initialSyncComplete &&
                    _uiState.value.snapshot != null && isCurrentAccess(access)) {
                    refreshSafely { refreshLatestPage(access, arrivalsOnly = true) }
                }
            } while (arrivalRefreshPending && !mutationGate.isWriting && isCurrentAccess(access))
            if (isCurrentAccess(access)) {
                observerRefreshPending = true
                forceReconciliation = true
                requestTrashedRefresh()
                requestFullRefresh()
            }
        }
    }

    fun beginAppMediaStoreWrite() {
        mutationGate.begin()
        observerRefreshPending = true
        scheduledRefresh?.cancel()
        quickRefresh?.cancel()
        trashedRefresh?.cancel()
        observerRefresh?.cancel()
    }

    fun finishAppMediaStoreWrite() {
        if (!mutationGate.finish()) return
        suppressObserverFullRefreshUntilMillis = SystemClock.elapsedRealtime() +
            GallerySnapshotRefreshPolicy.AppWriteObserverGraceMillis
        forceReconciliation = true
        requestTrashedRefresh()
        requestFullRefresh()
    }

    suspend inline fun <T> withAppMediaStoreWrite(block: () -> T): T {
        beginAppMediaStoreWrite()
        return try { block() } finally { finishAppMediaStoreWrite() }
    }

    fun onRecentlyDeletedOpened() {
        if (trashedRefresh?.isActive != true) {
            requestTrashedRefresh()
        }
    }

    fun applyMovedItems(ids: Set<String>, albumId: String?, relativePath: String?) {
        if (ids.isEmpty() || albumId == null) return
        _uiState.update { current -> current.copy(snapshot = current.snapshot?.let { snapshot ->
            snapshot.copy(mediaItems = snapshot.mediaItems.map { if (it.id in ids) it.copy(albumId = albumId, relativePath = relativePath) else it })
        }) }
    }

    private suspend fun refreshLatestPage(access: MediaAccessState, arrivalsOnly: Boolean = false): Boolean {
        if (!isCurrentAccess(access)) return false
        val queryRevision = mutationGate.revision
        val latestPage = withContext(Dispatchers.IO) {
            if (arrivalsOnly) repository.loadArrivalPage(access.mediaKinds, MediaStoreGalleryRepository.InitialGalleryPageSize) else repository.loadGalleryPage(
                mediaKinds = access.mediaKinds,
                limit = MediaStoreGalleryRepository.InitialGalleryPageSize
            )
        }
        if (!isCurrentAccess(access) || !mutationGate.canPublish(queryRevision)) return false

        while (isCurrentAccess(access) && mutationGate.canPublish(queryRevision)) {
            val baseSnapshot = _uiState.value.snapshot
            val mergedSnapshot = withContext(Dispatchers.Default) {
                if (arrivalsOnly) repository.mergeArrivalPage(access.mediaKinds, baseSnapshot, latestPage)
                else repository.mergeLatestPage(access.mediaKinds, baseSnapshot, latestPage)
            }
            val changed = mergedSnapshot !== baseSnapshot
            GalleryImageWorkScheduler.awaitIdle()
            if (!isCurrentAccess(access) || !mutationGate.canPublish(queryRevision)) return false
            // A full refresh can finish while the page is merging. Rebase rather than
            // restoring old rows or dropping its newly reconciled metadata.
            if (_uiState.value.snapshot !== baseSnapshot) continue
            if (changed) fastPublicationRevision++
            _uiState.update { current ->
                if (!changed && current.initialSyncComplete) current else current.copy(snapshot = mergedSnapshot)
            }
            if (changed) GalleryImageWorkScheduler.notifyLibrarySettled()
            return changed
        }
        return false
    }

    private suspend fun refreshFullLibrary(access: MediaAccessState): Boolean {
        if (!isCurrentAccess(access) || mutationGate.isWriting) return false
        val queryRevision = mutationGate.revision
        val fastRevision = fastPublicationRevision
        val snapshot = withContext(Dispatchers.IO) {
            repository.loadGallery(access.mediaKinds)
        }
        // A refreshed catalogue must not rebuild the page midway through its hero.
        GalleryImageWorkScheduler.awaitIdle()
        if (!isCurrentAccess(access) || !mutationGate.canPublish(queryRevision)) return false
        if (fastRevision != fastPublicationRevision) {
            // An older in-flight catalogue must not blink a just-published arrival away.
            observerRefreshPending = true
            forceReconciliation = true
            return false
        }
        lastFullRefreshElapsedMillis = SystemClock.elapsedRealtime()
        _uiState.update { current ->
            val next = current.copy(
                snapshot = snapshot,
                initialSyncComplete = true
            )
            if (next == current) current else next
        }
        GalleryImageWorkScheduler.notifyLibrarySettled()
        withContext(Dispatchers.IO) { repository.saveGallery(access, snapshot) }
        return isCurrentAccess(access) && mutationGate.canPublish(queryRevision)
    }

    // Read Android's trash independently of the active library revision.
    fun requestTrashedRefresh() {
        val access = _uiState.value.mediaAccess
        if (!access.hasAccess) return
        _uiState.update { it.copy(trashLoading = true, trashLoadFailed = false) }
        // finishAppMediaStoreWrite restarts this lookup after the last write.
        if (mutationGate.isWriting) return
        trashedRefresh?.cancel()
        val revision = mutationGate.revision
        trashedRefresh = viewModelScope.launch {
            awaitIntroWithCachedLibrary(access)
            if (!isCurrentAccess(access) || !mutationGate.canPublish(revision)) return@launch
            var result: List<RecentlyDeletedMedia>? = null
            refreshSafely {
                result = withContext(Dispatchers.IO) { repository.loadTrashedMedia(access.mediaKinds) }
            }
            if (!isCurrentAccess(access) || !mutationGate.canPublish(revision)) return@launch
            _uiState.update { current ->
                current.copy(
                    trashedMedia = result ?: current.trashedMedia,
                    trashLoading = false,
                    trashLoadFailed = result == null,
                    hasTrashSnapshot = current.hasTrashSnapshot || result != null
                )
            }
        }
    }

    private fun isCurrentAccess(access: MediaAccessState): Boolean {
        return !mutationGate.isWriting && access.hasAccess && access == _uiState.value.mediaAccess
    }

    private suspend fun refreshSafely(block: suspend () -> Unit) {
        repeat(2) { attempt ->
            try { block(); return }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                Log.w("GalleryRefresh", "Keeping the current library while MediaStore settles", failure)
                if (attempt == 0) delay(350L)
            }
        }
    }

    private companion object {
        const val ColdStartFullRefreshYieldMillis = 220L
    }
}

internal class GalleryMediaViewModelFactory(
    private val repository: MediaStoreGalleryRepository,
    private val initialAccess: MediaAccessState,
    private val launchIntroVisible: Boolean
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(GalleryMediaViewModel::class.java))
        return GalleryMediaViewModel(repository, initialAccess, launchIntroVisible) as T
    }
}
