@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.example.nativegallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.ManualPlace
import com.example.nativegallery.data.ManualPlacesRepository
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.Album
import com.example.nativegallery.ui.components.GalleryMotion
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MotionSpecs
import com.example.nativegallery.ui.components.SearchPill
import com.example.nativegallery.ui.components.MediaThumbnail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualPlaceEditor(
    place: ManualPlace?, media: List<MediaItem>, repository: ManualPlacesRepository, onDismiss: () -> Unit,
    albums: List<Album> = emptyList()
) {
    var name by remember(place?.id) { mutableStateOf(place?.name.orEmpty()) }
    var selected by remember(place?.id) { mutableStateOf(place?.media?.mapTo(hashSetOf()) { it.id }.orEmpty()) }
    var query by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<MediaItem?>(null) }
    val scope = rememberCoroutineScope()
    val photos = remember(media) { media.filterNot { it.isVideo } }
    val photoAlbums = remember(photos, albums) {
        val names = albums.filterNot { it.isHidden || it.isAllPhotos || it.isSmart }.associate { it.id to it.name }
        photos.groupBy { it.albumId }.map { (id, items) ->
            PlacePhotoAlbum(id, names[id] ?: items.first().relativePath?.trimEnd('/')?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() } ?: "Other photos", items)
        }.sortedBy { it.name.lowercase(Locale.ROOT) }
    }
    var albumId by rememberSaveable(place?.id) { mutableStateOf<String?>(null) }
    var showSelectedOnly by rememberSaveable(place?.id) { mutableStateOf(false) }
    var choosingAlbum by remember { mutableStateOf(false) }
    var albumQuery by remember { mutableStateOf("") }
    val albumSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    fun chooseAlbum(id: String?) {
        albumId = id
        scope.launch { albumSheetState.hide(); choosingAlbum = false }
    }
    val currentAlbum = photoAlbums.firstOrNull { it.id == albumId }
    val albumPhotos = currentAlbum?.photos ?: photos
    val allowed = remember(photos) { photos.mapTo(hashSetOf()) { it.id } }
    val selectedCount = selected.count { it in allowed }
    val filtered = remember(albumPhotos, query, showSelectedOnly, selected) {
        albumPhotos.filter {
            (!showSelectedOnly || it.id in selected) &&
                (query.isBlank() || it.title.contains(query, true) || it.dateLabel.contains(query, true))
        }
    }
    AnimatedFeatureDialog(onDismiss) { close ->
        BackHandler(enabled = saving) { }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().testTag("manual-place-editor")
            .then(if (preview != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            GalleryScreenHeader(if (place == null) "New place" else "Edit place", { if (!saving) close() },
                trailingContent = { TextButton(enabled = !saving && name.isNotBlank() && selectedCount > 0, onClick = {
                    saving = true; error = null
                    scope.launch {
                        try { repository.save(place?.id, name, photos.filter { it.id in selected }, photos); close() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = if (failure is IllegalArgumentException) failure.message else "Could not save this place. Try again."; saving = false }
                    }
                }) { Text(if (saving) "Saving…" else "Save") } })
            OutlinedTextField(name, { name = it.take(80) }, label = { Text("Place name") }, singleLine = true,
                enabled = !saving, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            Text("Add a name to photos, even without GPS. Original photos stay unchanged.",
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(onClick = { focusManager.clearFocus(); albumQuery = ""; choosingAlbum = true }, enabled = !saving,
                shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("place-album-chooser")) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    albumPhotos.firstOrNull()?.let { MediaThumbnail(it, Modifier.size(44.dp).clearAndSetSemantics { }, cornerRadius = 12.dp) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(currentAlbum?.name ?: "All photos", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall)
                        Text("${albumPhotos.size} ${if (albumPhotos.size == 1) "photo" else "photos"}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Choose album")
                }
            }
            SearchPill(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), "Find photos by name or date", query, onQueryChange = { query = it })
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("$selectedCount selected", style = MaterialTheme.typography.labelLarge)
                    if (selectedCount > 0 || showSelectedOnly) {
                        FilterChip(
                            selected = showSelectedOnly,
                            onClick = { showSelectedOnly = !showSelectedOnly },
                            label = { Text("In this place") }
                        )
                    }
                }
                if (place != null) TextButton({ removing = true }, enabled = !saving) { Text("Remove place", color = MaterialTheme.colorScheme.error) }
            }
            error?.let { Text(it, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
            if (filtered.isEmpty()) FeatureEmptyState("No photos found", "Try another album or search.")
            else key(currentAlbum?.id) {
                PlacePhotoGrid(filtered, Modifier.weight(1f).testTag("place-picker-photos"), selected = selected,
                    onToggle = { if (!saving) selected = if (it.id in selected) selected - it.id else selected + it.id },
                    onOpen = { item, _, _ -> focusManager.clearFocus(); preview = item })
            }
        }
        if (choosingAlbum) ModalBottomSheet(onDismissRequest = { choosingAlbum = false },
            sheetState = albumSheetState) {
            Column(Modifier.fillMaxWidth().testTag("place-album-list")) {
                Text("Choose album", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
                SearchPill(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Find an album", albumQuery, onQueryChange = { albumQuery = it })
                LazyVerticalGrid(GridCells.Adaptive(144.dp), Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(key = "all") {
                        PlaceAlbumOption("All photos", photos, currentAlbum == null, Modifier.testTag("place-album-all")) {
                            chooseAlbum(null)
                        }
                    }
                    items(photoAlbums.filter { it.name.contains(albumQuery, ignoreCase = true) }, key = { it.id }) { album ->
                        PlaceAlbumOption(album.name, album.photos, currentAlbum?.id == album.id,
                            Modifier.testTag("place-album-${album.id}")) {
                            chooseAlbum(album.id)
                        }
                    }
                }
            }
        }
        preview?.let { photo ->
            val entrance = remember(photo.id) { MutableTransitionState(false).apply { targetState = true } }
            val dismissProgress = remember(photo.id) { Animatable(0f) }
            var closingFromOffset by remember(photo.id) { mutableStateOf(Offset.Zero) }
            var closingFromScale by remember(photo.id) { mutableFloatStateOf(1f) }
            var closingFromAlpha by remember(photo.id) { mutableFloatStateOf(1f) }
            var closingWithMotion by remember(photo.id) { mutableStateOf(false) }

            fun startSmoothClose(offset: Offset = Offset.Zero, scale: Float = 1f, alpha: Float = 1f) {
                if (closingWithMotion || !entrance.targetState) return
                if (offset != Offset.Zero || scale < 0.99f) {
                    closingFromOffset = offset
                    closingFromScale = scale
                    closingFromAlpha = alpha
                    closingWithMotion = true
                } else {
                    entrance.targetState = false
                }
            }

            BackHandler { startSmoothClose() }
            LaunchedEffect(closingWithMotion) {
                if (closingWithMotion) {
                    dismissProgress.animateTo(1f, tween(GalleryMotion.ViewerHeroCloseMillis))
                    preview = null
                }
            }
            LaunchedEffect(entrance.isIdle, entrance.targetState) {
                if (entrance.isIdle && !entrance.targetState) preview = null
            }
            AnimatedVisibility(
                visibleState = entrance,
                enter = fadeIn(tween(190)) + scaleIn(MotionSpecs.AppleSpringSnappy, initialScale = .94f),
                exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = .94f)
            ) {
                val p = dismissProgress.value
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (closingWithMotion) {
                                val lerpOut = 1f - p
                                translationX = closingFromOffset.x + closingFromOffset.x * 0.25f * p
                                translationY = closingFromOffset.y + 180f * p
                                val s = closingFromScale * (1f - 0.14f * p)
                                scaleX = s
                                scaleY = s
                                alpha = (closingFromAlpha * lerpOut).coerceIn(0f, 1f)
                            }
                        }
                ) {
                    PhotoViewerOverlay(
                        mediaItems = filtered,
                        mediaItem = photo,
                        visible = true,
                        onClose = { off, sc, alp -> startSmoothClose(off, sc, alp) },
                        onCloseWithMotion = { off, sc, alp, _, _, _ -> startSmoothClose(off, sc, alp) },
                        onDelete = { _, _ -> },
                        readOnly = true
                    )
                }
            }
        }
        if (removing) AlertDialog(onDismissRequest = { if (!saving) removing = false },
            title = { Text("Remove this place tag?") },
            text = { Text("Your photos and their saved GPS tags will stay unchanged.") },
            confirmButton = { TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    try { repository.remove(requireNotNull(place).id); removing = false; close() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { removing = false; saving = false; error = "Could not remove this place. Try again." }
                }
            }) { Text("Remove place") } },
            dismissButton = { TextButton({ removing = false }, enabled = !saving) { Text("Cancel") } })
    }
}

private data class PlacePhotoAlbum(val id: String, val name: String, val photos: List<MediaItem>)

@Composable
private fun PlaceAlbumOption(name: String, photos: List<MediaItem>, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1.65f)) {
                photos.firstOrNull()?.let { MediaThumbnail(it, Modifier.fillMaxSize().clearAndSetSemantics { }, cornerRadius = 0.dp) }
                if (selected) Surface(Modifier.align(Alignment.TopEnd).padding(8.dp), shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Icon(Icons.Default.Check, contentDescription = "Selected album", Modifier.padding(4.dp).size(18.dp))
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text("${photos.size} ${if (photos.size == 1) "photo" else "photos"}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
