package com.example.nativegallery.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.nativegallery.data.MomentLibrary
import com.example.nativegallery.data.MomentRepository
import com.example.nativegallery.data.SavedMoment
import com.example.nativegallery.data.momentHighlights
import com.example.nativegallery.data.suggestMoments
import com.example.nativegallery.data.MemoryEvidence
import com.example.nativegallery.data.MomentAnalysisRepository
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.data.isMemoryCandidate
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class FlashbackGroup(
    val yearsAgo: Int,
    val year: Int,
    val title: String,
    val subtitle: String,
    val media: List<MediaItem>,
    val cover: MediaItem,
    val card: MomentCard
)

data class MomentCard(val id: String, val name: String, val media: List<MediaItem>, val highlights: List<MediaItem>,
    val cover: MediaItem, val saved: Boolean, val note: String = "")
data class MomentsUiState(
    val cards: List<MomentCard> = emptyList(),
    val flashbacks: List<FlashbackGroup> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val scanning: Boolean = false,
    val scanned: Int = 0,
    val total: Int = 0,
    val baseline: Int = 0
)

class MomentsViewModel private constructor(application: Application, private val repository: MomentRepository) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, MomentRepository(application))
    internal constructor(application: Application, preferenceName: String) : this(application, MomentRepository(application, preferenceName))
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(MomentsUiState())
    val uiState = mutable.asStateFlow()
    private var library = MomentLibrary()
    private var media: List<MediaItem> = emptyList()
    private var favorites: Set<String> = emptySet()
    private var refresh: Job? = null
    private var scan: Job? = null
    private var evidence: Map<String, MemoryEvidence> = emptyMap()
    private val analysis = MomentAnalysisRepository(application, "${repository.cacheNamespace}_content.db")
    private var scanEnabled = true
    private var resumed = false
    private var scanKey: List<String> = emptyList()
    private var analysisComplete = false
    private var scanGeneration = 0
    private val loaded = CompletableDeferred<Unit>()
    init {
        viewModelScope.launch {
            try { mutex.withLock { library = repository.load() } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.value = mutable.value.copy(error = "Saved moments could not be loaded.") }
            finally { loaded.complete(Unit) }
            rebuild()
        }
    }

    fun updateLibrary(items: List<MediaItem>, favoriteIds: Set<String>) {
        if (items !== media || favoriteIds != favorites) { analysisComplete = false; scanKey = emptyList() }
        media = items
        favorites = favoriteIds
        rebuild()
        resumeAnalysis()
    }
    fun setActive(active: Boolean) {
        resumed = active
        if (active) resumeAnalysis() else {
            scanGeneration++; scan?.cancel()
            if (!analysisComplete) scanKey = emptyList()
            mutable.value = mutable.value.copy(scanning = false)
        }
    }
    fun toggleAnalysis() {
        scanEnabled = !mutable.value.scanning
        if (scanEnabled) { analysisComplete = false; scanKey = emptyList(); resumeAnalysis() }
        else { scanGeneration++; scan?.cancel(); mutable.value = mutable.value.copy(scanning = false) }
    }
    private fun resumeAnalysis() {
        if (!resumed || !scanEnabled) return
        val photos = media.filter { isMemoryCandidate(it, it.id in favorites) }.sortedByDescending { it.sortTimestampMillis }
        val key = photos.map { "${it.id}:${it.contentUri}:${it.dateModifiedMillis}:${it.fileSizeBytes}:${it.width}:${it.height}" }
        if (key == scanKey && scanKey.isNotEmpty()) return
        val previous = scan
        previous?.cancel(); scanKey = key
        val generation = ++scanGeneration
        scan = viewModelScope.launch {
            previous?.join()
            try {
                val cached = withContext(Dispatchers.IO) { analysis.cachedEvidenceSync(photos) }
                if (generation != scanGeneration) return@launch
                val changed = cached != evidence
                evidence = cached
                mutable.value = mutable.value.copy(scanned = cached.size, total = photos.size, baseline = cached.size, error = null)
                if (cached.size == photos.size) {
                    analysisComplete = true
                    if (changed) rebuild()
                    return@launch
                }
                mutable.value = mutable.value.copy(scanning = true)
                var initial = true
                if (UnifiedMediaIndexCoordinator.isActivelyScanning()) {
                    val cached = withContext(Dispatchers.IO) { analysis.cachedEvidenceSync(photos) }
                    evidence = cached
                    mutable.value = mutable.value.copy(
                        scanned = cached.size,
                        total = photos.size,
                        baseline = cached.size
                    )
                    initial = false
                    rebuild()
                    combine(
                        UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged(),
                        UnifiedMediaIndexCoordinator.indexRevision
                    ) { scanning, revision -> scanning to revision }
                        .distinctUntilChanged()
                        .takeWhile { (scanning, _) -> scanning }
                        .collect {
                            if (generation != scanGeneration) return@collect
                            val updated = withContext(Dispatchers.IO) { analysis.cachedEvidenceSync(photos) }
                            val changed = updated.size != evidence.size
                            evidence = updated
                            mutable.value = mutable.value.copy(scanned = updated.size, total = photos.size)
                            if (changed) rebuild()
                        }
                }
                analysis.scan(photos) { progress ->
                    withContext(Dispatchers.Main.immediate) { if (generation == scanGeneration) {
                    val changed = evidence !== progress.evidence
                    evidence = progress.evidence
                    mutable.value = mutable.value.copy(scanned = progress.scanned, total = progress.total,
                        baseline = if (initial) progress.scanned else mutable.value.baseline)
                    initial = false
                    if (changed) rebuild()
                    } }
                }
                analysisComplete = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.value = mutable.value.copy(error = "Some photos could not be checked. Your saved moments are still available."); scanKey = emptyList() }
            finally { if (generation == scanGeneration) mutable.value = mutable.value.copy(scanning = false) }
        }
    }
    private fun rebuild() {
        refresh?.cancel()
        val photos = media.toList()
        val favoriteIds = favorites.toSet()
        val content = evidence
        refresh = viewModelScope.launch {
            loaded.await()
            val snapshot = mutex.withLock { library }
            val (cards, flashbacks) = withContext(Dispatchers.Default) {
                val byId = photos.associateBy { it.id }
                val saved = snapshot.moments.mapNotNull { moment ->
                    val members = moment.mediaIds.mapNotNull(byId::get).sortedBy { it.sortTimestampMillis }
                    val cover = members.firstOrNull { it.id == moment.coverId } ?: members.firstOrNull() ?: return@mapNotNull null
                    MomentCard(moment.id, moment.name, members, momentHighlights(members, favoriteIds), cover, true, moment.note)
                }
                val savedIds = saved.flatMap { it.media }.mapTo(hashSetOf()) { it.id }
                val formatter = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault())
                val suggested = suggestMoments(photos, evidence = content).filter { it.id !in snapshot.dismissedSuggestions && !it.mediaIds.all(savedIds::contains) }
                    .mapNotNull { suggestion ->
                        val members = suggestion.mediaIds.mapNotNull(byId::get)
                        val highlights = momentHighlights(members, favoriteIds)
                        val cover = highlights.firstOrNull() ?: members.firstOrNull() ?: return@mapNotNull null
                        val start = formatter.format(Instant.ofEpochMilli(suggestion.startMillis))
                        val end = formatter.format(Instant.ofEpochMilli(suggestion.endMillis))
                        val dates = if (start == end) start else "$start – $end"
                        MomentCard(suggestion.id, "${suggestion.title} · $dates", members, highlights, cover, false)
                    }
                val computedFlashbacks = computeFlashbacks(photos, favoriteIds)
                (saved + suggested) to computedFlashbacks
            }
            mutable.value = mutable.value.copy(cards = cards, flashbacks = flashbacks, loading = false)
        }
    }

    fun saveMoment(id: String?, name: String, ids: List<String>, coverId: String?, note: String) = mutate { current ->
        require(name.isNotBlank()) { "Give your moment a name" }
        val allowed = media.mapTo(hashSetOf()) { it.id }
        val existing = current.moments.firstOrNull { it.id == id }
        val selected = ids.filter(allowed::contains).distinct()
        require(selected.isNotEmpty()) { "Choose at least one available photo" }
        // Hiding an album or granting limited access must not silently erase saved membership.
        val safeIds = (selected + existing?.mediaIds.orEmpty().filterNot(allowed::contains)).distinct()
        val next = existing?.copy(name = name.trim(), mediaIds = safeIds, coverId = coverId, note = note)
            ?: SavedMoment(name = name.trim(), mediaIds = safeIds, coverId = coverId, note = note)
        current.copy(moments = listOf(next) + current.moments.filterNot { it.id == next.id },
            dismissedSuggestions = if (id?.startsWith("suggested:") == true) current.dismissedSuggestions + id else current.dismissedSuggestions)
    }
    fun remove(card: MomentCard) = mutate { current ->
        if (card.saved) current.copy(moments = current.moments.filterNot { it.id == card.id })
        else current.copy(dismissedSuggestions = current.dismissedSuggestions + card.id)
    }
    fun restoreSuggestions() = mutate { it.copy(dismissedSuggestions = emptySet()) }
    private fun mutate(change: (MomentLibrary) -> MomentLibrary) {
        viewModelScope.launch {
            loaded.await()
            try {
                mutex.withLock { val next = change(library); repository.save(next); library = next }
                mutable.value = mutable.value.copy(error = null)
                rebuild()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.value = mutable.value.copy(error = error.message ?: "Could not save this moment") }
        }
    }
}

internal fun computeFlashbacks(
    photos: List<MediaItem>,
    favoriteIds: Set<String>,
    today: LocalDate = LocalDate.now()
): List<FlashbackGroup> {
    if (photos.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val photosWithDate = photos.mapNotNull { item ->
        if (item.sortTimestampMillis <= 0L) return@mapNotNull null
        val date = Instant.ofEpochMilli(item.sortTimestampMillis).atZone(zone).toLocalDate()
        item to date
    }

    val pastPhotos = photosWithDate.filter { (_, date) -> date.year < today.year }
    if (pastPhotos.isEmpty()) return emptyList()

    val byYear = pastPhotos.groupBy { (_, date) -> date.year }
    val result = mutableListOf<FlashbackGroup>()

    for ((year, itemsWithDate) in byYear.entries.sortedByDescending { it.key }) {
        val yearsAgo = today.year - year
        val exactMatches = itemsWithDate.filter { (_, date) ->
            date.monthValue == today.monthValue && date.dayOfMonth == today.dayOfMonth
        }.map { it.first }

        val targetItems = if (exactMatches.isNotEmpty()) {
            exactMatches
        } else {
            itemsWithDate.filter { (_, date) ->
                val monthDiff = kotlin.math.abs(date.monthValue - today.monthValue)
                if (monthDiff == 0) {
                    kotlin.math.abs(date.dayOfMonth - today.dayOfMonth) <= 2
                } else false
            }.map { it.first }
        }

        if (targetItems.isNotEmpty()) {
            val title = if (exactMatches.isNotEmpty()) {
                if (yearsAgo == 1) "1 Year Ago Today" else "$yearsAgo Years Ago Today"
            } else {
                if (yearsAgo == 1) "Around This Day · 1 Year Ago" else "Around This Day · $yearsAgo Years Ago"
            }
            val subtitle = "$year · ${targetItems.size} ${if (targetItems.size == 1) "memory" else "memories"}"
            val highlights = momentHighlights(targetItems, favoriteIds)
            val cover = highlights.firstOrNull() ?: targetItems.first()
            val card = MomentCard(
                id = "flashback:$year",
                name = title,
                media = targetItems,
                highlights = highlights,
                cover = cover,
                saved = false,
                note = subtitle
            )
            result.add(
                FlashbackGroup(
                    yearsAgo = yearsAgo,
                    year = year,
                    title = title,
                    subtitle = subtitle,
                    media = targetItems,
                    cover = cover,
                    card = card
                )
            )
        }
    }
    return result
}
