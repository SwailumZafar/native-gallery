package com.example.nativegallery.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.BaseColumns
import android.provider.MediaStore
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.RecentlyDeletedMedia
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import com.example.nativegallery.util.GalleryPerformanceMonitor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MediaStoreGalleryRepository(
    context: Context
) : GalleryMediaSource {
    private val appContext = context.applicationContext
    private val diskCache = GallerySnapshotDiskCache(java.io.File(appContext.filesDir, "gallery_catalogue_v1"))
    private val legacyDiskCache = GallerySnapshotDiskCache(java.io.File(appContext.cacheDir, "gallery_catalogue_v1"))
    private var savedSnapshot: GallerySnapshot? = null
    private var savedProviderRevision: String? = null

    override fun loadSavedGallery(access: MediaAccessState): GallerySnapshot? =
        (diskCache.loadCatalogue(access) ?: legacyDiskCache.loadCatalogue(access)?.also {
            diskCache.save(access, it.snapshot, it.providerRevision)
        })?.let { saved ->
        savedSnapshot = saved.snapshot
        savedProviderRevision = saved.providerRevision
        synchronized(SnapshotLock) {
            CachedSnapshots[access.mediaKinds.toSet()] = saved.snapshot
            if (saved.providerRevision != null) CachedProviderRevisions[access.mediaKinds.toSet()] = saved.providerRevision
            else CachedProviderRevisions.remove(access.mediaKinds.toSet())
            CompleteSnapshots.add(access.mediaKinds.toSet())
        }
        saved.snapshot
    }
    override fun saveGallery(access: MediaAccessState, snapshot: GallerySnapshot) {
        synchronized(SnapshotLock) {
            if (!access.isLimited && access.hasAccess) CompleteSnapshots.add(access.mediaKinds.toSet())
            else CompleteSnapshots.remove(access.mediaKinds.toSet())
        }
        val revision = synchronized(SnapshotLock) { CachedProviderRevisions[access.mediaKinds] }
        if (savedSnapshot != snapshot || savedProviderRevision != revision) {
            diskCache.save(access, snapshot, revision)
            if (!access.isLimited && access.hasAccess) {
                savedSnapshot = snapshot
                savedProviderRevision = revision
            }
        }
    }
    override fun hasCompleteCachedGallery(mediaKinds: Set<MediaKind>): Boolean = synchronized(SnapshotLock) {
        mediaKinds in CompleteSnapshots
    }

    override fun cachedGallery(mediaKinds: Set<MediaKind>): GallerySnapshot? {
        val cacheKey = mediaKinds.toSet()
        return synchronized(SnapshotLock) {
            CachedSnapshots[cacheKey]
        }
    }

    override fun isCachedGalleryCurrent(mediaKinds: Set<MediaKind>): Boolean {
        val previous = synchronized(SnapshotLock) {
            CachedProviderRevisions[mediaKinds].takeIf { mediaKinds in CompleteSnapshots }
        } ?: return false
        return providerRevision() == previous
    }

    private fun providerRevision(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            MediaStore.getExternalVolumeNames(appContext).sorted().also { require(it.isNotEmpty()) }
                .joinToString("|") { volume ->
                    "$volume:${MediaStore.getVersion(appContext, volume)}:${MediaStore.getGeneration(appContext, volume)}"
                }
        }.getOrNull()
    }

    override fun loadGallery(mediaKinds: Set<MediaKind>): GallerySnapshot = loadGallery(mediaKinds, updateCache = true)

    override fun loadGalleryUncached(mediaKinds: Set<MediaKind>): GallerySnapshot = loadGallery(mediaKinds, updateCache = false)

    private fun loadGallery(mediaKinds: Set<MediaKind>, updateCache: Boolean): GallerySnapshot {
        return GalleryPerformanceMonitor.trace("MediaStore full gallery load") {
            if (mediaKinds.isEmpty()) {
                return@trace GallerySnapshot(emptyList(), emptyList())
            }

            val revisionBefore = if (updateCache) providerRevision() else null
            val rawRows = queryMedia(mediaKinds)
            val rows = groupBurstRows(normalizeBurstAlbumRows(rawRows))
            val snapshot = GallerySnapshot(
                mediaItems = rows.map { it.mediaItem },
                albums = buildAlbums(rows)
            )
            if (!updateCache) return@trace snapshot
            val revisionAfter = providerRevision()
            synchronized(SnapshotLock) {
                val key = mediaKinds.toSet()
                if (revisionBefore != null && revisionBefore == revisionAfter) CachedProviderRevisions[key] = revisionAfter
                else CachedProviderRevisions.remove(key)
                val previous = CachedSnapshots[key]
                // Equality stays on the IO worker; an unchanged scan must not rebuild every grid.
                if (previous == snapshot) previous!! else snapshot.also { CachedSnapshots[key] = it }
            }
        }
    }

    override fun loadTrashedMedia(mediaKinds: Set<MediaKind>): List<RecentlyDeletedMedia> {
        return GalleryPerformanceMonitor.trace("MediaStore trashed media load") {
            if (mediaKinds.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                return@trace emptyList()
            }

            queryMedia(mediaKinds = mediaKinds, onlyTrashed = true).map { row ->
                RecentlyDeletedMedia(
                    mediaItem = row.mediaItem,
                    deletedAtMillis = row.deletedAtMillis()
                )
            }
        }
    }

    override fun loadGalleryPage(
        mediaKinds: Set<MediaKind>,
        limit: Int,
        offset: Int
    ): GallerySnapshot {
        return GalleryPerformanceMonitor.trace("MediaStore gallery page load") {
            if (mediaKinds.isEmpty() || limit <= 0) {
                return@trace GallerySnapshot(emptyList(), emptyList())
            }

            val candidateLimit = limit + offset.coerceAtLeast(0)
            val captureDatedRows = queryMedia(
                mediaKinds = mediaKinds,
                limit = candidateLimit,
                offset = 0,
                preferredSortColumns = arrayOf(
                    MediaStore.MediaColumns.DATE_TAKEN,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DATE_ADDED
                )
            )
            val modifiedDatedRows = queryMedia(
                mediaKinds = mediaKinds,
                limit = candidateLimit,
                offset = 0,
                preferredSortColumns = arrayOf(
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.DATE_TAKEN
                )
            )
            val addedDatedRows = queryMedia(
                mediaKinds = mediaKinds,
                limit = candidateLimit,
                offset = 0,
                preferredSortColumns = arrayOf(
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DATE_TAKEN
                )
            )
            val rawRows = (captureDatedRows + modifiedDatedRows + addedDatedRows)
                .distinctBy { it.mediaItem.id }
                .sortedWith(
                    compareByDescending<MediaStoreRow> { it.mediaItem.sortTimestampMillis }
                        .thenByDescending { it.mediaItem.id }
                )
            val groupedRows = groupBurstRows(normalizeBurstAlbumRows(rawRows))
            val rows = groupedRows
                .drop(offset.coerceAtLeast(0))
                .take(limit)
            GallerySnapshot(
                mediaItems = rows.map { it.mediaItem },
                albums = buildAlbums(groupedRows)
            )
        }
    }

    override fun loadArrivalPage(mediaKinds: Set<MediaKind>, limit: Int): GallerySnapshot {
        if (mediaKinds.isEmpty() || limit <= 0) return GallerySnapshot(emptyList(), emptyList())
        // A downloaded photo can have an old capture date. Retain the candidates by
        // addition/modification time instead of trimming them back to capture-date order.
        val added = queryMedia(mediaKinds, limit = limit, preferredSortColumns = arrayOf(
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DATE_MODIFIED))
        val modified = queryMedia(mediaKinds, limit = limit, preferredSortColumns = arrayOf(
            MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATE_ADDED))
        val rows = groupBurstRows(normalizeBurstAlbumRows((added + modified).distinctBy { it.mediaItem.id }))
        return GallerySnapshot(rows.map { it.mediaItem }, buildAlbums(rows))
    }

    override fun mergeLatestPage(mediaKinds: Set<MediaKind>, baseSnapshot: GallerySnapshot?, latestPage: GallerySnapshot): GallerySnapshot =
        mergePage(mediaKinds, baseSnapshot, latestPage, arrivalsOnly = false)

    override fun mergeArrivalPage(mediaKinds: Set<MediaKind>, baseSnapshot: GallerySnapshot?, arrivals: GallerySnapshot): GallerySnapshot =
        mergePage(mediaKinds, baseSnapshot, arrivals, arrivalsOnly = true)

    private fun mergePage(
        mediaKinds: Set<MediaKind>,
        baseSnapshot: GallerySnapshot?,
        latestPage: GallerySnapshot,
        arrivalsOnly: Boolean
    ): GallerySnapshot {
        if (
            baseSnapshot != null &&
            !(if (arrivalsOnly) GallerySnapshotRefreshPolicy.arrivalPageHasChanges(baseSnapshot, latestPage) else GallerySnapshotRefreshPolicy.latestPageHasChanges(
                baseSnapshot = baseSnapshot,
                latestPage = latestPage,
                pageLimit = InitialGalleryPageSize
            ))
        ) {
            return baseSnapshot
        }

        val mergedSnapshot = if (baseSnapshot == null) {
            latestPage
        } else {
            val latestIds = latestPage.mediaItems.asSequence().map { it.id }.toHashSet()
            val mergedMedia = MediaStoreDatePolicy.newestFirst(buildList {
                addAll(latestPage.mediaItems)
                addAll(baseSnapshot.mediaItems.filterNot { it.id in latestIds })
            })
            val albumNames = (baseSnapshot.albums + latestPage.albums)
                .asSequence()
                .filterNot { it.isAllPhotos }
                .associate { it.id to it.name }
            GallerySnapshot(
                mediaItems = mergedMedia,
                albums = buildAlbumsFromMedia(mergedMedia, albumNames)
            )
        }
        synchronized(SnapshotLock) {
            if (baseSnapshot == null) CompleteSnapshots.remove(mediaKinds.toSet())
            CachedProviderRevisions.remove(mediaKinds.toSet())
            CachedSnapshots[mediaKinds.toSet()] = mergedSnapshot
        }
        return mergedSnapshot
    }

    private fun queryMedia(
        mediaKinds: Set<MediaKind>,
        limit: Int? = null,
        offset: Int = 0,
        onlyTrashed: Boolean = false,
        preferredSortColumns: Array<String>? = null
    ): List<MediaStoreRow> {
        val resolver = appContext.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val formatSelection = MediaStoreMediaFormatPolicy.selectionFor(mediaKinds)
        if (formatSelection == null) {
            return emptyList()
        }
        val projection = buildList {
            add(BaseColumns._ID)
            add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.DATE_TAKEN)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.BUCKET_ID)
            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            add(MediaStore.Images.ImageColumns.ORIENTATION)
            add(MediaStore.Video.Media.DURATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.DATE_EXPIRES)
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.MediaColumns.DATA)
            }
        }.toTypedArray()
        val selection = (listOf(formatSelection.clause) +
            MediaStoreVisibilityPolicy.selectionClauses(onlyTrashed)).joinToString(separator = " AND ")
        val selectionArgs = formatSelection.args
        val sortColumns = preferredSortColumns ?: arrayOf(
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_ADDED
        )
        val sortOrder = sortColumns.joinToString(separator = ", ") { "$it DESC" }
        val rows = mutableListOf<MediaStoreRow>()
        val dateFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())

        val cursor = queryMediaCursor(
            resolver = resolver,
            collection = collection,
            projection = projection,
            selection = selection,
            selectionArgs = selectionArgs,
            sortOrder = sortOrder,
            onlyTrashed = onlyTrashed,
            limit = limit,
            offset = offset
        )

        // A provider which is temporarily unavailable is not an empty photo library.
        checkNotNull(cursor) { "MediaStore did not return a media cursor" }.use { mediaCursor ->
            val idColumn = mediaCursor.getColumnIndexOrThrow(BaseColumns._ID)
            val typeColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val titleColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dateTakenColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val dateModifiedColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val dateAddedColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val bucketIdColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
            val bucketNameColumn = mediaCursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val mimeTypeColumn = mediaCursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeColumn = mediaCursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val widthColumn = mediaCursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightColumn = mediaCursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val orientationColumn = mediaCursor.getColumnIndex(MediaStore.Images.ImageColumns.ORIENTATION)
            val durationColumn = mediaCursor.getColumnIndex(MediaStore.Video.Media.DURATION)
            val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mediaCursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                mediaCursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            }
            val dateExpiresColumn = mediaCursor.getColumnIndex(MediaStore.MediaColumns.DATE_EXPIRES)

            while (mediaCursor.moveToNext()) {
                val path = if (pathColumn >= 0 && !mediaCursor.isNull(pathColumn)) {
                    mediaCursor.getString(pathColumn)
                } else {
                    null
                }
                // The trash query already requires IS_TRASHED. Some providers move
                // those rows into hidden folders that the active gallery must skip.
                if (!MediaStoreVisibilityPolicy.shouldIncludePath(path, onlyTrashed = onlyTrashed)) {
                    continue
                }

                val id = mediaCursor.getLong(idColumn)
                val bucketId = mediaCursor.getString(bucketIdColumn)?.takeIf { it.isNotBlank() } ?: "unknown"
                val bucketName = mediaCursor.getString(bucketNameColumn)?.takeIf { it.isNotBlank() } ?: "Other"
                val title = mediaCursor.getString(titleColumn)?.takeIf { it.isNotBlank() } ?: bucketName
                val rawMimeType = if (mimeTypeColumn >= 0 && !mediaCursor.isNull(mimeTypeColumn)) {
                    mediaCursor.getString(mimeTypeColumn)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val mediaTypeValue = mediaCursor.getInt(typeColumn)
                val mediaType = MediaStoreMediaFormatPolicy.mediaTypeFor(
                    mediaStoreType = mediaTypeValue,
                    mimeType = rawMimeType,
                    displayName = title
                ) ?: continue
                val dateTakenMillis = mediaCursor.getLong(dateTakenColumn)
                val dateModifiedSeconds = mediaCursor.getLong(dateModifiedColumn)
                val dateAddedSeconds = mediaCursor.getLong(dateAddedColumn)
                val sortTimestampMillis = MediaStoreDatePolicy.canonicalTimestampMillis(
                    dateTakenMillis = dateTakenMillis,
                    dateModifiedSeconds = dateModifiedSeconds,
                    dateAddedSeconds = dateAddedSeconds
                )
                val rawDurationMillis = if (durationColumn >= 0 && !mediaCursor.isNull(durationColumn)) mediaCursor.getLong(durationColumn) else 0L
                val videoDurationMillis = rawDurationMillis.takeIf { mediaType == MediaType.Video && it > 0L }
                val mimeType = MediaStoreMediaFormatPolicy.normalizedMimeType(rawMimeType, title)
                val fileSizeBytes = if (sizeColumn >= 0 && !mediaCursor.isNull(sizeColumn)) {
                    mediaCursor.getLong(sizeColumn).takeIf { it > 0L }
                } else {
                    null
                }
                val rawWidth = if (widthColumn >= 0 && !mediaCursor.isNull(widthColumn)) {
                    mediaCursor.getInt(widthColumn).takeIf { it > 0 }
                } else {
                    null
                }
                val rawHeight = if (heightColumn >= 0 && !mediaCursor.isNull(heightColumn)) {
                    mediaCursor.getInt(heightColumn).takeIf { it > 0 }
                } else {
                    null
                }
                val orientationDegrees = if (
                    mediaType == MediaType.Photo &&
                    orientationColumn >= 0 &&
                    !mediaCursor.isNull(orientationColumn)
                ) {
                    mediaCursor.getInt(orientationColumn)
                } else {
                    0
                }
                val (width, height) = MediaStoreDimensionsPolicy.orientedDimensions(
                    width = rawWidth,
                    height = rawHeight,
                    orientationDegrees = orientationDegrees
                )
                val contentUri = contentUriFor(mediaType, mediaTypeValue, id)
                val dateExpiresSeconds = if (dateExpiresColumn >= 0 && !mediaCursor.isNull(dateExpiresColumn)) {
                    mediaCursor.getLong(dateExpiresColumn).takeIf { it > 0L }
                } else {
                    null
                }
                val isMotion = mediaType == MediaType.Photo && isMotionPhotoCandidate(title, mimeType, path)
                val mediaItem = MediaItem(
                    id = "${mediaType.name.lowercase(Locale.US)}-$id",
                    albumId = bucketId,
                    type = mediaType,
                    title = title,
                    dateLabel = dateLabel(sortTimestampMillis, dateFormatter),
                    contentUri = contentUri,
                    isVideo = mediaType == MediaType.Video,
                    durationLabel = videoDurationMillis?.let(::formatDuration),
                    durationMillis = videoDurationMillis,
                    mimeType = mimeType,
                    fileSizeBytes = fileSizeBytes,
                    dateModifiedMillis = dateModifiedSeconds.coerceAtLeast(0L) * 1_000L,
                    width = width,
                    height = height,
                    relativePath = path,
                    sortTimestampMillis = sortTimestampMillis,
                    isMotionPhoto = isMotion,
                    motionVideoUri = if (isMotion) contentUri else null
                )
                rows += MediaStoreRow(mediaItem, bucketName, dateExpiresSeconds)
            }
        }

        return rows.sortedWith(
            compareByDescending<MediaStoreRow> { it.mediaItem.sortTimestampMillis }
                .thenByDescending { it.mediaItem.id }
        )
    }

    private fun queryMediaCursor(
        resolver: ContentResolver,
        collection: Uri,
        projection: Array<String>,
        selection: String,
        selectionArgs: Array<String>,
        sortOrder: String,
        onlyTrashed: Boolean,
        limit: Int?,
        offset: Int
    ) = if (limit == null && !onlyTrashed) {
        resolver.query(collection, projection, selection, selectionArgs, sortOrder)
    } else {
        runCatching {
            val queryArgs = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    putInt(
                        MediaStore.QUERY_ARG_MATCH_TRASHED,
                        if (onlyTrashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE
                    )
                }
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortOrder)
                limit?.let { pageLimit ->
                    putInt(ContentResolver.QUERY_ARG_LIMIT, pageLimit)
                    putInt(ContentResolver.QUERY_ARG_OFFSET, offset.coerceAtLeast(0))
                }
            }
            resolver.query(collection, projection, queryArgs, null)
        }.getOrElse { failure ->
            // The legacy query silently excludes trashed rows. Propagate the failure
            // so the caller retains the last known list and offers a retry.
            if (onlyTrashed || limit == null) throw failure
            val limitedSortOrder = "$sortOrder LIMIT $limit OFFSET ${offset.coerceAtLeast(0)}"
            resolver.query(collection, projection, selection, selectionArgs, limitedSortOrder)
        }
    }

    private fun buildAlbums(rows: List<MediaStoreRow>): List<Album> {
        if (rows.isEmpty()) {
            return emptyList()
        }

        val allCover = rows.first().mediaItem
        val allPhotos = Album(
            id = "all",
            name = "All photos",
            itemCount = rows.size,
            coverMediaIds = rows.take(4).map { it.mediaItem.id },
            coverUri = allCover.contentUri,
            coverMediaItem = allCover,
            hasVideoBadge = allCover.isVideo,
            isAllPhotos = true
        )
        val regularAlbums = rows
            .groupBy { it.mediaItem.albumId }
            .map { (albumId, albumRows) ->
                val cover = albumRows.first().mediaItem
                Album(
                    id = albumId,
                    name = albumRows.first().albumName,
                    itemCount = albumRows.size,
                    coverMediaIds = albumRows.take(4).map { it.mediaItem.id },
                    coverUri = cover.contentUri,
                    coverMediaItem = cover,
                    hasVideoBadge = cover.isVideo
                )
            }
            .filterNot { album ->
                isBurstClutterAlbum(album.name)
            }
        return listOf(allPhotos) + regularAlbums
    }

    private fun buildAlbumsFromMedia(
        mediaItems: List<MediaItem>,
        albumNames: Map<String, String>
    ): List<Album> {
        if (mediaItems.isEmpty()) return emptyList()

        val allCover = mediaItems.first()
        val allPhotos = Album(
            id = "all",
            name = "All photos",
            itemCount = mediaItems.size,
            coverMediaIds = mediaItems.take(4).map { it.id },
            coverUri = allCover.contentUri,
            coverMediaItem = allCover,
            hasVideoBadge = allCover.isVideo,
            isAllPhotos = true
        )
        val regularAlbums = mediaItems
            .groupBy { it.albumId }
            .map { (albumId, albumMedia) ->
                val cover = albumMedia.first()
                Album(
                    id = albumId,
                    name = albumNames[albumId] ?: "Other",
                    itemCount = albumMedia.size,
                    coverMediaIds = albumMedia.take(4).map { it.id },
                    coverUri = cover.contentUri,
                    coverMediaItem = cover,
                    hasVideoBadge = cover.isVideo
                )
            }
            .filterNot { album ->
                isBurstClutterAlbum(album.name)
            }
        return listOf(allPhotos) + regularAlbums
    }

    private fun contentUriFor(mediaType: MediaType, mediaStoreType: Int, id: Long): Uri {
        if (!MediaStoreMediaFormatPolicy.isNativeMediaStoreType(mediaStoreType, mediaType)) {
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Files.getContentUri("external")
            }
            return ContentUris.withAppendedId(collection, id)
        }
        val collection = if (mediaType == MediaType.Video) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        return ContentUris.withAppendedId(collection, id)
    }

    private fun dateLabel(
        timestampMillis: Long,
        dateFormatter: DateTimeFormatter
    ): String {
        val resolvedTimestampMillis = timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        val date = Instant.ofEpochMilli(resolvedTimestampMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        return if (date == LocalDate.now()) {
            "Today"
        } else {
            date.format(dateFormatter)
        }
    }

    private fun formatDuration(durationMillis: Long): String? {
        if (durationMillis <= 0L) {
            return null
        }
        val totalSeconds = durationMillis / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    internal data class MediaStoreRow(
        val mediaItem: MediaItem,
        val albumName: String,
        val dateExpiresSeconds: Long? = null
    ) {
        fun deletedAtMillis(): Long {
            return dateExpiresSeconds?.let { (it * 1000L) - RecentlyDeletedRepository.RetentionMillis }
                ?: System.currentTimeMillis()
        }
    }

    companion object {
        // Keep cold-start work to roughly one to two fast swipes. The complete library is
        // loaded shortly afterwards, without holding up the first useful Photos frame.
        const val InitialGalleryPageSize = 72

        private val SnapshotLock = Any()
        private val CompleteSnapshots = mutableSetOf<Set<MediaKind>>()
        private val CachedProviderRevisions = mutableMapOf<Set<MediaKind>, String>()
        private val CachedSnapshots = mutableMapOf<Set<MediaKind>, GallerySnapshot>()

    }
}

internal fun extractBurstGroupKey(item: MediaItem, albumName: String): String? {
    if (item.isVideo) return null
    val title = item.title
    val path = item.relativePath.orEmpty().replace('\\', '/')
    val cshotFolderMatch = Regex("""[/\\]?Cshot/([^/]+)(?:/|$)""", RegexOption.IGNORE_CASE).find(path)
    if (cshotFolderMatch != null) {
        return "cshot-${cshotFolderMatch.groupValues[1]}"
    }
    val base = title
        .replace(Regex("""\.[a-zA-Z0-9]+$"""), "")
        .replace(Regex("""_COVER$""", RegexOption.IGNORE_CASE), "")
    val prefixBurstMatch = Regex("""^(.+?_burst)_?\d{1,5}$""", RegexOption.IGNORE_CASE).find(base)
    if (prefixBurstMatch != null) {
        return "burst-${prefixBurstMatch.groupValues[1].lowercase(Locale.US)}"
    }
    val indexedBurstMatch = Regex("""^(.*?burst[0-9]+)_\d+$""", RegexOption.IGNORE_CASE).find(base)
    if (indexedBurstMatch != null) {
        return "burst-${indexedBurstMatch.groupValues[1].lowercase(Locale.US)}"
    }
    val directBurstMatch = Regex("""^(.*?burst[0-9]+)$""", RegexOption.IGNORE_CASE).find(base)
    if (directBurstMatch != null) {
        return "burst-${directBurstMatch.groupValues[1].lowercase(Locale.US)}"
    }
    if (title.contains("BURST", ignoreCase = true)) {
        val idx = title.indexOf("BURST", ignoreCase = true)
        val prefix = title.substring(0, (idx + 5).coerceAtMost(title.length))
        return "burst-${prefix.lowercase(Locale.US)}"
    }
    if (title.contains("CSHOT", ignoreCase = true)) {
        val idx = title.indexOf("CSHOT", ignoreCase = true)
        val prefix = title.substring(0, (idx + 5).coerceAtMost(title.length))
        return "cshot-${prefix.lowercase(Locale.US)}"
    }
    if (isBurstClutterAlbum(albumName, path)) {
        val timeCluster = item.sortTimestampMillis / 4000L
        return "burst-folder-$timeCluster"
    }
    return null
}

internal fun isBurstClutterAlbum(albumName: String, relativePath: String? = null): Boolean {
    val normName = albumName.trim().lowercase(Locale.ROOT)
    if (normName.contains("burst") || normName.contains("cshot")) return true
    if (normName.matches(Regex("""^\d{10,}$"""))) return true
    val normPath = relativePath?.trimEnd('/', '\\')?.replace('\\', '/')?.lowercase(Locale.ROOT).orEmpty()
    if (normPath.isNotEmpty()) {
        if (normPath.contains("burst") || normPath.contains("cshot")) return true
    }
    return false
}

/** OEM burst subfolders belong to their camera album, rather than one album per sequence. */
internal fun normalizeBurstAlbumRows(rows: List<MediaStoreGalleryRepository.MediaStoreRow>): List<MediaStoreGalleryRepository.MediaStoreRow> {
    val folders = rows.associateBy { it.mediaItem.relativePath.orEmpty().trimEnd('/', '\\').replace('\\', '/').lowercase(Locale.ROOT) }
    val cameraParent = folders["dcim/camera"] ?: folders.values.firstOrNull {
        val p = it.mediaItem.relativePath.orEmpty().trimEnd('/', '\\').replace('\\', '/').lowercase(Locale.ROOT)
        p == "dcim/camera" || it.albumName.equals("Camera", ignoreCase = true)
    }

    return rows.map { row ->
        val path = row.mediaItem.relativePath ?: return@map row
        val normalizedPath = path.trimEnd('/', '\\').replace('\\', '/')
        val parts = normalizedPath.split('/')
        if (parts.isEmpty()) return@map row

        // Case 1: Any subfolder under DCIM/Camera/ (e.g. DCIM/Camera/Cshot/..., DCIM/Camera/BURST.../...)
        if (parts.size >= 3 && parts[0].equals("DCIM", ignoreCase = true) && parts[1].equals("Camera", ignoreCase = true)) {
            val cameraAlbumId = cameraParent?.mediaItem?.albumId ?: "camera-album"
            val cameraAlbumName = cameraParent?.albumName ?: "Camera"
            return@map row.copy(
                mediaItem = row.mediaItem.copy(albumId = cameraAlbumId),
                albumName = cameraAlbumName
            )
        }

        // Case 2: Explicit burst or continuous shot folder anywhere in path
        val burstIndex = parts.indexOfFirst { part ->
            part.startsWith("BURST", ignoreCase = true) ||
                part.startsWith(".BURST", ignoreCase = true) ||
                part.startsWith("Cshot", ignoreCase = true) ||
                part.contains("burst", ignoreCase = true) ||
                part.startsWith("continuous", ignoreCase = true)
        }
        if (burstIndex >= 1) {
            val parentPath = parts.take(burstIndex).joinToString("/", postfix = "/")
            val parent = folders[parentPath.trimEnd('/').lowercase(Locale.ROOT)]
            val targetAlbumId = parent?.mediaItem?.albumId ?: "parent:$parentPath"
            val targetAlbumName = parent?.albumName ?: parts[burstIndex - 1]
            return@map row.copy(
                mediaItem = row.mediaItem.copy(albumId = targetAlbumId),
                albumName = targetAlbumName
            )
        }

        // Case 3: Timestamp session folder under DCIM or Pictures (e.g. DCIM/.../1750051379994)
        if (parts.size >= 3 && parts.last().matches(Regex("""^\d{10,}$""")) &&
            (parts[0].equals("DCIM", ignoreCase = true) || parts[0].equals("Pictures", ignoreCase = true))) {
            val parentPath = parts.dropLast(1).joinToString("/", postfix = "/")
            val parent = folders[parentPath.trimEnd('/').lowercase(Locale.ROOT)]
            val targetAlbumId = parent?.mediaItem?.albumId ?: "parent:$parentPath"
            val targetAlbumName = parent?.albumName ?: parts[parts.size - 2]
            return@map row.copy(
                mediaItem = row.mediaItem.copy(albumId = targetAlbumId),
                albumName = targetAlbumName
            )
        }

        row
    }
}

internal fun isMotionPhotoCandidate(title: String, mimeType: String?, path: String?): Boolean {
    if (title.startsWith("MVIMG_", ignoreCase = true)) return true
    if (title.contains("_MP.", ignoreCase = true) || title.endsWith("_MP", ignoreCase = true)) return true
    if (title.contains("MOTION", ignoreCase = true) || path?.contains("Motion", ignoreCase = true) == true) return true
    return false
}

internal fun groupBurstRows(rows: List<MediaStoreGalleryRepository.MediaStoreRow>): List<MediaStoreGalleryRepository.MediaStoreRow> {
    if (rows.isEmpty()) return emptyList()
    val result = mutableListOf<MediaStoreGalleryRepository.MediaStoreRow>()
    val burstGroups = mutableMapOf<String, MutableList<MediaStoreGalleryRepository.MediaStoreRow>>()
    val rowBurstKey = mutableMapOf<String, String>()

    for (row in rows) {
        val key = extractBurstGroupKey(row.mediaItem, row.albumName)?.let { "${row.mediaItem.albumId}:$it" }
        if (key != null) {
            burstGroups.getOrPut(key) { mutableListOf() }.add(row)
            rowBurstKey[row.mediaItem.id] = key
        }
    }

    val handledBurstKeys = mutableSetOf<String>()
    for (row in rows) {
        val burstKey = rowBurstKey[row.mediaItem.id]
        if (burstKey != null) {
            val group = burstGroups[burstKey]
            if (group != null && group.size > 1) {
                if (burstKey !in handledBurstKeys) {
                    handledBurstKeys += burstKey
                    val sortedGroup = group.sortedBy { it.mediaItem.sortTimestampMillis }
                    val coverRow = sortedGroup.firstOrNull { it.mediaItem.title.contains("COVER", ignoreCase = true) }
                        ?: sortedGroup.first()
                    val burstItems = sortedGroup.map { it.mediaItem }
                    val coverMedia = coverRow.mediaItem.copy(
                        isBurst = true,
                        burstCount = sortedGroup.size,
                        burstGroupId = burstKey,
                        burstItems = burstItems
                    )
                    result += coverRow.copy(mediaItem = coverMedia)
                }
                continue
            }
        }
        result += row
    }
    return result
}

