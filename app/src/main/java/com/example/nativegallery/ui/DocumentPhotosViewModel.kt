package com.example.nativegallery.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.nativegallery.data.DocumentPhotoMatch
import com.example.nativegallery.data.DocumentPhotoCategory
import com.example.nativegallery.data.DocumentPhotoRepository
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class DocumentPhotosUiState(
    val matches: List<DocumentPhotoMatch> = emptyList(),
    val scanning: Boolean = false,
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val errorMessage: String? = null,
    val baselineCount: Int = 0
)

class DocumentPhotosViewModel(
    private val repository: DocumentPhotoRepository
) : ViewModel() {
    private val mutableUiState = kotlinx.coroutines.flow.MutableStateFlow(DocumentPhotosUiState())
    val uiState = mutableUiState.asStateFlow()

    private var activeMedia: List<MediaItem> = emptyList()
    private var libraryKey: String = ""
    private var scanJob: Job? = null
    @Volatile private var scanGeneration: Long = 0L

    fun updateLibrary(mediaItems: List<MediaItem>) {
        val photos = mediaItems
            .filterNot { it.isVideo || com.example.nativegallery.data.isScreenshotMedia(it) }
            .distinctBy { it.id }
            .sortedByDescending { it.sortTimestampMillis }
        val nextKey = photos.joinToString(separator = "|") { item ->
            "${item.id}:${item.contentUri}:${item.dateModifiedMillis}:${item.sortTimestampMillis}:${item.fileSizeBytes}:${item.width}:${item.height}"
        }
        activeMedia = photos

        val scanIsActive = scanJob?.isActive == true
        val current = mutableUiState.value
        if (
            nextKey == libraryKey &&
            (scanIsActive || (current.errorMessage == null && current.scannedCount >= current.totalCount))
        ) {
            return
        }
        libraryKey = nextKey
        launchScan()
    }

    fun stopScanning() {
        scanGeneration += 1
        scanJob?.cancel()
        scanJob = null
        mutableUiState.value = mutableUiState.value.copy(scanning = false)
    }

    fun rescan() {
        launchScan(forceRescan = true)
    }

    fun changeCategory(match: DocumentPhotoMatch, category: DocumentPhotoCategory) {
        viewModelScope.launch {
            try {
                repository.setCategory(match.mediaItem.id, category)
                mutableUiState.value = mutableUiState.value.copy(matches = repository.applyCategoryCorrections(mutableUiState.value.matches))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                mutableUiState.value = mutableUiState.value.copy(errorMessage = "Could not save that category. Please try again.")
            }
        }
    }

    private fun launchScan(forceRescan: Boolean = false) {
        val previous = scanJob
        previous?.cancel()
        scanGeneration += 1
        val generation = scanGeneration
        val media = activeMedia.toList()
        mutableUiState.value = mutableUiState.value.copy(
            scanning = media.isNotEmpty(),
            scannedCount = if (forceRescan) mutableUiState.value.matches.size.coerceAtMost(media.size) else mutableUiState.value.scannedCount,
            totalCount = media.size,
            baselineCount = if (forceRescan) mutableUiState.value.matches.size.coerceAtMost(media.size) else mutableUiState.value.baselineCount,
            errorMessage = null
        )
        scanJob = viewModelScope.launch {
            try {
                previous?.join()
                if (!forceRescan && UnifiedMediaIndexCoordinator.isActivelyScanning()) {
                    val initialCached = withContext(Dispatchers.IO) { repository.cachedProgressSync(media) }
                    if (generation != scanGeneration) return@launch
                    mutableUiState.value = DocumentPhotosUiState(
                        matches = repository.applyCategoryCorrections(initialCached.matches),
                        scanning = true,
                        scannedCount = initialCached.scannedCount,
                        totalCount = initialCached.totalCount,
                        baselineCount = initialCached.scannedCount
                    )
                    combine(
                        UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged(),
                        UnifiedMediaIndexCoordinator.indexRevision
                    ) { scanning, revision -> scanning to revision }
                        .distinctUntilChanged()
                        .takeWhile { (scanning, _) -> scanning }
                        .collect {
                            if (generation != scanGeneration) return@collect
                            val updated = withContext(Dispatchers.IO) { repository.cachedProgressSync(media) }
                            if (generation == scanGeneration) {
                                mutableUiState.value = mutableUiState.value.copy(
                                    matches = repository.applyCategoryCorrections(updated.matches),
                                    scanning = true,
                                    scannedCount = updated.scannedCount,
                                    totalCount = updated.totalCount
                                )
                            }
                        }
                }
                repository.scan(media, forceRescan = forceRescan) { progress ->
                    if (generation != scanGeneration) return@scan
                    mutableUiState.value = DocumentPhotosUiState(
                        matches = repository.applyCategoryCorrections(progress.matches),
                        scanning = progress.scanning,
                        scannedCount = progress.scannedCount,
                        totalCount = progress.totalCount,
                        baselineCount = if (progress.initial) progress.scannedCount else mutableUiState.value.baselineCount
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                if (generation == scanGeneration) {
                    mutableUiState.value = mutableUiState.value.copy(
                        scanning = false,
                        errorMessage = "Some photos could not be checked. Try scanning again."
                    )
                }
            } finally {
                if (generation == scanGeneration) {
                    mutableUiState.value = mutableUiState.value.copy(scanning = false)
                    scanJob = null
                }
            }
        }
    }
}

class DocumentPhotosViewModelFactory(
    private val repository: DocumentPhotoRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(DocumentPhotosViewModel::class.java))
        return DocumentPhotosViewModel(repository) as T
    }
}
