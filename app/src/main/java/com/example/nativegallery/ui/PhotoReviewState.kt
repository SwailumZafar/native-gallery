package com.example.nativegallery.ui

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import kotlin.math.abs

internal fun reviewSwipeDecision(distance: Float, width: Float, velocity: Float, minimumTravel: Float): Boolean? = when {
    abs(distance) >= width * .22f -> distance > 0f
    abs(velocity) >= 1100f && abs(distance) >= minimumTravel -> velocity > 0f
    else -> null
}

internal fun hasReviewablePhoto(items: List<MediaItem>, available: Set<String>): Boolean {
    fun eligible(item: MediaItem) = item.type == MediaType.Photo && !item.isVideo && item.id in available
    return items.any { if (it.burstItems.isEmpty()) eligible(it) else it.burstItems.any(::eligible) }
}

internal fun reviewablePhotos(items: List<MediaItem>): List<MediaItem> = items.flatMap {
    it.burstItems.ifEmpty { listOf(it) }
}.filter { it.type == MediaType.Photo && !it.isVideo }.map {
    // Review every burst frame independently; a swipe must never discard unseen frames.
    if (it.isBurst || it.burstItems.isNotEmpty()) it.copy(isBurst = false, burstItems = emptyList(), burstCount = 1) else it
}.distinctBy { it.id }

internal data class PhotoReviewChoice(val id: String, val keep: Boolean)

internal class PhotoReviewState : ViewModel() {
    private data class Session(val queue: List<MediaItem>, val choices: List<PhotoReviewChoice>, val selected: Set<String>)
    private val sessions = mutableMapOf<String?, Session>()
    var albumId by mutableStateOf<String?>(null)
        private set

    fun selectAlbum(id: String?) {
        if (id == albumId) return
        if (queue.isNotEmpty() || selectedIds.isNotEmpty()) sessions[albumId] = Session(queue, choices, selectedIds)
        val session = sessions.remove(id)
        albumId = id
        queue = session?.queue.orEmpty()
        choices = session?.choices.orEmpty()
        selectedIds = session?.selected.orEmpty()
        pauseReview()
    }

    fun progressIn(id: String?): Pair<Int, Int>? {
        val session = sessions[id]
        val total = if (id == albumId) queue.size else session?.queue?.size ?: 0
        val count = if (id == albumId) choices.size else session?.choices?.size ?: 0
        return if (total > 0) count to total else null
    }
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
    var reviewing by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
    var exitingCount by mutableIntStateOf(0)
    var queue by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var choices by mutableStateOf<List<PhotoReviewChoice>>(emptyList())
        private set
    val current get() = queue.getOrNull(choices.size)
    val kept get() = choices.count { it.keep }
    val trashIds get() = choices.filterNot { it.keep }.mapTo(linkedSetOf()) { it.id }
    fun toggle(id: String) { selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id }
    fun begin(items: List<MediaItem>) {
        queue = items.distinctBy { it.id }; choices = emptyList(); busy = false; exitingCount = 0; reviewing = queue.isNotEmpty()
    }
    fun decide(keep: Boolean, expectedId: String? = current?.id) {
        current?.takeIf { it.id == expectedId }?.let { choices = choices + PhotoReviewChoice(it.id, keep) }
    }
    fun undo() { if (!busy && choices.isNotEmpty()) choices = choices.dropLast(1) }
    fun revise(id: String, keep: Boolean) {
        choices = choices.map { if (it.id == id) it.copy(keep = keep) else it }
    }
    fun restore(id: String) = revise(id, keep = true)
    fun chooseAgain() { reviewing = false; queue = emptyList(); choices = emptyList(); exitingCount = 0 }
    fun pauseReview() { busy = false; exitingCount = 0; reviewing = false }
    fun resumeReview() { if (queue.isNotEmpty()) reviewing = true }
    fun prune(availableIds: Set<String>) {
        sessions.replaceAll { _, saved ->
            Session(saved.queue.filter { it.id in availableIds }, saved.choices.filter { it.id in availableIds },
                saved.selected.intersect(availableIds))
        }
        queue = queue.filter { it.id in availableIds }
        choices = choices.filter { it.id in availableIds }
        selectedIds = selectedIds.intersect(availableIds)
    }
}
