package com.example.nativegallery.data

import android.content.Context
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal data class UnifiedSearchTerms(val textByMediaId: Map<String, String>, val partial: Boolean)

/** Only read caches for the supplied visible library. Searching never starts image analysis. */
internal class UnifiedGallerySearchRepository(context: Context) {
    private val context = context.applicationContext ?: context

    suspend fun loadTerms(media: List<MediaItem>, people: List<Album>, groups: List<PersonGroup>): UnifiedSearchTerms = withContext(Dispatchers.IO) {
        val owners = hashMapOf<String, String>()
        val sources = linkedMapOf<String, MediaItem>()
        media.forEach { item ->
            (listOf(item) + item.burstItems).forEach { source -> owners[source.id] = item.id; sources[source.id] = source }
        }
        val photos = sources.values.filterNot { it.isVideo }
        val terms = hashMapOf<String, StringBuilder>()
        fun add(id: String, text: String) {
            if (text.isBlank()) return
            val owner = owners[id] ?: return
            terms.getOrPut(owner) { StringBuilder() }.append('\u0000').append(text)
        }
        sources.values.forEach { add(it.id, it.title) }
        var partial = false
        suspend fun readSaved(block: suspend () -> Unit) {
            try { block() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { partial = true }
        }
        readSaved {
            val documents = DocumentPhotoRepository(context)
            try { documents.cachedSearchText(photos).forEach { (id, text) -> add(id, text) } }
            finally { documents.close() }
        }
        coroutineContext.ensureActive()
        readSaved {
            val screenshots = ScreenshotRepository(context)
            try { screenshots.cachedSync(photos).forEach { if (it.indexed) add(it.media.id, it.text) } }
            finally { screenshots.close() }
        }
        readSaved {
            val places = PlacesRepository(context)
            try {
                places.scanPlaces(photos, allowCacheNegatives = hasMediaLocationAccess(context), readUncachedPhotos = false,
                    resolveNames = false, onProgress = {}).forEach { place -> place.media.forEach { add(it.id, place.displayName) } }
            } finally { places.close() }
        }
        readSaved { ManualPlacesRepository(context).load(photos).forEach { place -> place.media.forEach { add(it.id, place.name) } } }
        val names = people.associate { it.id to it.name }
        groups.forEach { person -> names[person.id]?.let { name -> person.photos.forEach { add(it.id, name) } } }
        coroutineContext.ensureActive()
        UnifiedSearchTerms(terms.mapValues { it.value.toString() }, partial)
    }
}
