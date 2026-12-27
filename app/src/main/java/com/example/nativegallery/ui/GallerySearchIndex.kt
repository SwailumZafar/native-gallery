package com.example.nativegallery.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class GallerySearchResult(
    val normalizedQuery: String,
    val mediaItems: List<MediaItem>,
    val albums: List<Album>
)

/** Keep the last complete rows between keystrokes. Clear synchronously on an
 * empty query or a changed library, including permission and visibility changes. */
@Composable
internal fun rememberGallerySearchResult(index: GallerySearchIndex?, query: String): GallerySearchResult? {
    if (index == null || query.isBlank()) return null
    var result by remember(index) { mutableStateOf<GallerySearchResult?>(null) }
    LaunchedEffect(index, query) {
        delay(115L)
        result = withContext(Dispatchers.Default) { index.search(query) }
    }
    return result
}

internal class GallerySearchIndex private constructor(
    private val mediaDocuments: List<MediaSearchDocument>,
    private val albumDocuments: List<AlbumSearchDocument>
) {
    fun search(query: String): GallerySearchResult {
        val normalizedQuery = normalizeGallerySearchQuery(query)
        if (normalizedQuery.isBlank()) {
            return GallerySearchResult(
                normalizedQuery = normalizedQuery,
                mediaItems = mediaDocuments.map { it.mediaItem },
                albums = albumDocuments.map { it.album }
            )
        }

        val words = normalizedQuery.split(Regex("\\s+"))
        val matchingMedia = ArrayList<MediaItem>()
        val matchingAlbumIds = HashSet<String>()
        mediaDocuments.forEach { document ->
            if (words.all { document.searchableText.contains(it) || document.extraText.contains(it) }) {
                matchingMedia += document.mediaItem
                matchingAlbumIds += document.mediaItem.albumId
            }
        }
        val hasMatchingMedia = matchingMedia.isNotEmpty()
        val matchingAlbums = albumDocuments
            .asSequence()
            .filter { document ->
                words.all(document.normalizedName::contains) ||
                    (document.album.isAllPhotos && hasMatchingMedia) ||
                    document.album.id in matchingAlbumIds
            }
            .map { it.album }
            .toList()

        return GallerySearchResult(
            normalizedQuery = normalizedQuery,
            mediaItems = matchingMedia,
            albums = matchingAlbums
        )
    }

    companion object {
        fun build(mediaItems: List<MediaItem>, albums: List<Album>, extraTextByMediaId: Map<String, String> = emptyMap()): GallerySearchIndex {
            val albumNameById = albums.associate { album -> album.id to album.name }
            return GallerySearchIndex(
                mediaDocuments = mediaItems.map { mediaItem ->
                    MediaSearchDocument(
                        mediaItem = mediaItem,
                        searchableText = searchableText(
                            mediaItem.title,
                            mediaItem.dateLabel,
                            mediaItem.type.name,
                            mediaItem.mimeType,
                            albumNameById[mediaItem.albumId]
                        ),
                        extraText = extraTextByMediaId[mediaItem.id]?.lowercase(Locale.ROOT).orEmpty()
                    )
                },
                albumDocuments = albums.map { album ->
                    AlbumSearchDocument(
                        album = album,
                        normalizedName = normalizeGallerySearchQuery(album.name)
                    )
                }
            )
        }
    }
}

internal fun normalizeGallerySearchQuery(query: String): String = query.trim().lowercase(Locale.ROOT)

private data class MediaSearchDocument(
    val mediaItem: MediaItem,
    val searchableText: String,
    val extraText: String
)

private data class AlbumSearchDocument(
    val album: Album,
    val normalizedName: String
)

private fun searchableText(vararg values: String?): String {
    return values
        .asSequence()
        .filterNotNull()
        .joinToString(separator = "\u0000") { value -> value.lowercase(Locale.ROOT) }
}
