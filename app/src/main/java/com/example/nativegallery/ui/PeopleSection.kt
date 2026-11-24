package com.example.nativegallery.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import com.example.nativegallery.data.PeopleRepository
import com.example.nativegallery.data.PersonGroup
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.data.PhotoAnalysisWork
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal class PeopleState(val repository: PeopleRepository) {
    var enabled by mutableStateOf(repository.enabled)
    var groups by mutableStateOf<List<PersonGroup>>(emptyList())
    var scanning by mutableStateOf(false)
    var scanned by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var baseline by mutableIntStateOf(0)
    var revision by mutableIntStateOf(0)
    var completedRevision = 0
    var error by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false)
    var names by mutableStateOf<Map<String, String>>(emptyMap())
    fun scan() { repository.enabled = true; enabled = true; revision++ }
    fun disable() { repository.enabled = false; enabled = false; groups = emptyList(); names = emptyMap(); error = null; loaded = false }
    fun changeEnabled(value: Boolean) { if (value) scan() else disable() }
    fun publish(results: List<PersonGroup>, checked: Int, count: Int) {
        if (!enabled) return
        groups = results; scanned = checked; total = count
        scanning = checked < count; loaded = true
    }
}

@Composable
internal fun rememberPeopleState(repository: PeopleRepository, media: List<MediaItem>, libraryReady: Boolean): PeopleState {
    val state = remember(repository) { PeopleState(repository) }
    LaunchedEffect(repository, state.enabled) {
        state.names = if (state.enabled) withContext(Dispatchers.IO) { repository.personNames() } else emptyMap()
    }
    LaunchedEffect(media, libraryReady, state.enabled) {
        if (!state.enabled || !libraryReady) return@LaunchedEffect
        combine(
            UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged(),
            UnifiedMediaIndexCoordinator.indexRevision
        ) { scanning, _ -> scanning }
            .drop(1) // The library effect below supplies the initial cached groups.
            .collect { scanning ->
                if (state.scanning) return@collect
                if (scanning) delay(1_000L)
                val unifiedProgress = UnifiedMediaIndexCoordinator.progress.value
                state.groups = repository.cachedGroups(media)
                state.loaded = true
                if (unifiedProgress.includePeople && unifiedProgress.scanning && unifiedProgress.totalCount > 0) {
                    state.total = unifiedProgress.totalCount
                    state.scanned = unifiedProgress.indexedCount
                }
            }
    }
    LaunchedEffect(media, libraryReady, state.enabled, state.revision) {
        // Immediately remove revoked, hidden and locked photos from the presented groups.
        val allowed = media.associateBy { it.id }
        state.groups = state.groups.mapNotNull { group ->
            val photos = group.photos.mapNotNull { allowed[it.id] }
            if (photos.size == group.photos.size) group.copy(photos = photos) else null
        }
        if (!state.enabled) { repository.clear(); return@LaunchedEffect }
        if (!libraryReady) return@LaunchedEffect
        state.groups = repository.cachedGroups(media)
        state.loaded = true
        state.total = media.count { !it.isVideo && it.contentUri != null }
        state.scanned = repository.indexedIds(media).size.coerceAtMost(state.total)
        state.baseline = state.scanned
        if (state.revision <= state.completedRevision) return@LaunchedEffect
        if (state.scanned == state.total) {
            state.groups = repository.refreshCoverPhotos(media)
            state.completedRevision = state.revision
            state.scanning = false; state.error = null
            return@LaunchedEffect
        }
        state.scanning = true; state.error = null
        var initial = true
        try {
            repository.scan(media, awaitPermit = { PhotoAnalysisWork.awaitUiIdle() }) { groups, scanned, total ->
                androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                    if (initial) { state.baseline = scanned; initial = false }
                    state.publish(groups, scanned, total)
                }
            }
            state.completedRevision = state.revision
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { state.loaded = true; state.error = "Some photos could not be scanned. Tap Scan to retry." }
        finally { state.scanning = false }
    }
    return state
}

internal fun PersonGroup.album(index: Int, name: String? = null): Album = Album(id, name?.takeIf { it.isNotBlank() } ?: "Person ${index + 1}", photos.size,
    photos.take(4).map { it.id }, coverUri = thumbnail, isSmart = true)

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun PeopleSection(
    state: PeopleState,
    groups: List<PersonGroup>,
    onOpen: (Album, Rect) -> Unit,
    activeTransitionAlbumId: State<String?>? = null,
    onBoundsChanged: (Album, Rect) -> Unit = { _, _ -> }
) {
    var namingPerson by remember { mutableStateOf<PersonGroup?>(null) }
    var name by remember { mutableStateOf("") }
    var savingName by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("People", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = state::scan, enabled = !state.scanning) { Text(if (state.enabled) "Scan" else "Find people") }
        }
        Text(when {
            state.scanning -> "Finding faces on this device. You can browse results as they arrive."
            state.error != null -> state.error!!
            !state.enabled -> "Group photos by face, privately on this device. Tap Find people to start."
            groups.isEmpty() -> "Tap Scan to find people in your photos, privately on this device."
            else -> "Tap a face to see their photos. Hold a face to add a name."
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.scanning || state.total > 0) ScanProgressCard(if (state.scanning) "Finding people" else "Face scan complete",
            state.scanning, state.scanned, state.total, Modifier.fillMaxWidth(), state.baseline)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(groups, key = { _, person -> person.id }) { index, person ->
                val displayName = state.names[person.id] ?: "Person ${index + 1}"
                val album = remember(person, index, displayName) { person.album(index, displayName) }
                var bounds by remember(person.id) { mutableStateOf(Rect.Zero) }
                // Face crops deliberately bypass the shared gallery memory/disk thumbnail cache.
                var thumbnail by remember(person.thumbnail) { mutableStateOf<ImageBitmap?>(null) }
                LaunchedEffect(person.thumbnail) {
                    thumbnail = withContext(Dispatchers.IO) {
                        BitmapFactory.decodeFile(person.thumbnail.path)?.asImageBitmap()
                    }
                }
                Column(Modifier.width(84.dp)
                    .combinedClickable(onClick = { onOpen(album, bounds) }, onLongClick = {
                        namingPerson = person; name = state.names[person.id].orEmpty(); nameError = null
                    }), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(76.dp)
                        .onGloballyPositioned {
                            bounds = it.boundsInWindow()
                            onBoundsChanged(album, bounds)
                        }
                        .albumTransitionSource(person.id, activeTransitionAlbumId)
                        .clip(CircleShape)) {
                        thumbnail?.let { Image(it, displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Text(displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${person.photos.size} photos", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    namingPerson?.let { person -> AlertDialog(onDismissRequest = { if (!savingName) namingPerson = null },
        title = { Text("Name this person") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true, enabled = !savingName)
            Text("Use this name to find their photos in search. Leave it blank to remove the name.", style = MaterialTheme.typography.bodySmall)
            nameError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !savingName, onClick = {
            savingName = true
            scope.launch {
                try {
                    state.repository.namePerson(person.id, name)
                    state.names = withContext(Dispatchers.IO) { state.repository.personNames() }
                    namingPerson = null
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { nameError = failure.message ?: "Could not save this name." }
                finally { savingName = false }
            }
        }) { Text("Save") } }, dismissButton = { TextButton({ namingPerson = null }, enabled = !savingName) { Text("Cancel") } }) }
}
