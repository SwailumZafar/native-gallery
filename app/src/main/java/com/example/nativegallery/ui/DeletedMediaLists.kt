package com.example.nativegallery.ui

import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.RecentlyDeletedMedia

internal data class DeletedMediaLists(
    val publicItems: List<RecentlyDeletedMedia>,
    val lockedItems: List<RecentlyDeletedMedia>
)

/** Never resolve a deleted vault id through a stale public snapshot. Only the
 * authenticated vault receives the private list. The decoy gets neither list. */
internal fun deletedMediaLists(
    deleted: Map<String, Long>,
    system: List<RecentlyDeletedMedia>,
    active: Map<String, MediaItem>,
    encrypted: Map<String, MediaItem>,
    hidden: Set<String>,
    vaultReady: Boolean
): DeletedMediaLists {
    fun privateId(id: String) = id in encrypted || id in hidden
    val public = system.filterNot { entry ->
        val id = entry.mediaItem.id
        privateId(id) || (!vaultReady && id in deleted)
    }.toMutableList()
    val locked = mutableListOf<RecentlyDeletedMedia>()
    if (vaultReady) {
        for ((id, timestamp) in deleted) {
            val item = encrypted[id] ?: active[id] ?: continue
            val target = if (privateId(id)) locked else public
            target += RecentlyDeletedMedia(item, timestamp)
        }
    }
    return DeletedMediaLists(
        public.distinctBy { it.mediaItem.id }.sortedByDescending { it.deletedAtMillis },
        locked.sortedByDescending { it.deletedAtMillis }
    )
}
