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

internal fun reviewablePhotos(items: List<MediaItem>): List<MediaItem> = items.flatMap {
    it.burstItems.ifEmpty { listOf(it) }
}.filter { it.type == MediaType.Photo && !it.isVideo }.map {
    // Review every burst frame independently; a swipe must never discard unseen frames.
    if (it.isBurst || it.burstItems.isNotEmpty()) it.copy(isBurst = false, burstItems = emptyList(), burstCount = 1) else it
}.distinctBy { it.id }

internal data class PhotoReviewChoice(val id: String, val keep: Boolean)

internal class PhotoReviewState : ViewModel() {
    var albumId by mutableStateOf<String?>(null)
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
        queue = queue.filter { it.id in availableIds }
        choices = choices.filter { it.id in availableIds }
        selectedIds = selectedIds.intersect(availableIds)
    }
}
