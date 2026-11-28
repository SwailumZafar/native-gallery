package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import com.example.nativegallery.data.PeopleRepository
import com.example.nativegallery.data.PersonGroup
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.data.PhotoAnalysisWork
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MotionSpecs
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
    var minimumPhotos by mutableIntStateOf(repository.minimumPhotos)
        private set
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
    fun setMinimum(value: Int) { repository.minimumPhotos = value; minimumPhotos = repository.minimumPhotos }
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
                state.groups = repository.cachedGroups(media, minimumPhotos = 1)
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
        state.groups = repository.cachedGroups(media, minimumPhotos = 1)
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
        catch (_: Exception) { state.loaded = true; state.error = "Some photos couldn’t be scanned." }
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
    onOpenAll: (() -> Unit)? = null,
    captureTransitions: Boolean = true,
    onBoundsChanged: (Album, Rect) -> Unit = { _, _ -> }
) {
    var namingPerson by remember { mutableStateOf<PersonGroup?>(null) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("People", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { showFilter = !showFilter }) {
                Icon(Icons.Default.Tune, "People display settings", Modifier.size(20.dp))
            }
            if (state.scanning) {
                Text("Scanning…", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.total > 0) LiveScanCounter(state.scanned, state.total, state.baseline)
            } else {
                TextButton(onClick = state::scan) {
                    Text(when {
                        state.error != null -> "Retry"
                        !state.enabled -> "Find people"
                        else -> "Scan"
                    })
                }
            }
            if (onOpenAll != null && groups.isNotEmpty()) {
                FilledTonalIconButton(onClick = onOpenAll) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Show all people", Modifier.size(19.dp))
                }
            }
        }
        AnimatedVisibility(showFilter, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            PeopleMinimumPhotosCard(state)
        }
        AnimatedVisibility(state.scanning) {
            val track = Modifier.fillMaxWidth().height(4.dp)
            if (state.total > 0) {
                LinearProgressIndicator(progress = { (state.scanned.toFloat() / state.total.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = track)
            } else {
                LinearProgressIndicator(modifier = track)
            }
        }
        val status = when {
            state.scanning -> null
            state.error != null -> state.error
            groups.isNotEmpty() || !state.loaded -> null
            state.groups.isNotEmpty() -> "No people with at least ${state.minimumPhotos} photos"
            state.total == 0 -> "No photos to scan"
            state.scanned == 0 -> "Find people in your photos"
            state.scanned < state.total -> "No people found yet"
            else -> "No people found"
        }
        if (status != null) {
            Text(status, style = MaterialTheme.typography.bodySmall,
                color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (groups.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(groups, key = { _, person -> person.id }) { index, person ->
                PersonAlbumTile(
                    person, index, state.names[person.id], Modifier.width(84.dp).animateItem(), Modifier.size(76.dp),
                    activeTransitionAlbumId, captureTransitions, onBoundsChanged, onOpen, { namingPerson = person }
                )
            }
        }
    }
    namingPerson?.let { NamePersonDialog(it, state) { namingPerson = null } }
}

@Composable
internal fun PeopleGridOverlay(
    visible: Boolean,
    foreground: Boolean,
    state: PeopleState,
    groups: List<PersonGroup>,
    onBack: () -> Unit,
    onOpen: (Album, Rect) -> Unit,
    activeTransitionAlbumId: State<String?>? = null,
    onBoundsChanged: (Album, Rect) -> Unit = { _, _ -> }
) {
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(MotionSpecs.AppleSpringSheetOffset) { it * side },
        exit = slideOutHorizontally(MotionSpecs.AppleSpringSheetOffset) { it * side }
    ) {
        var namingPerson by remember { mutableStateOf<PersonGroup?>(null) }
        var showFilter by rememberSaveable { mutableStateOf(false) }
        Surface(
            Modifier.fillMaxSize().graphicsLayer { alpha = if (foreground) 1f else 0f }
                .then(if (foreground) Modifier else Modifier.clearAndSetSemantics { }),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                GalleryScreenHeader(title = "People", onBack = onBack, trailingContent = {
                    IconButton(onClick = { showFilter = !showFilter }) {
                        Icon(Icons.Default.Tune, "People display settings")
                    }
                })
                AnimatedVisibility(showFilter, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    PeopleMinimumPhotosCard(state, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val columns = if (maxWidth >= 400.dp) 4 else 3
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        itemsIndexed(groups, key = { _, person -> person.id }) { index, person ->
                            PersonAlbumTile(
                                person, index, state.names[person.id],
                                Modifier.fillMaxWidth().animateItem(), Modifier.widthIn(max = 112.dp).fillMaxWidth().aspectRatio(1f),
                                activeTransitionAlbumId, true, onBoundsChanged, onOpen, { namingPerson = person }
                            )
                        }
                    }
                    if (groups.isEmpty()) {
                        Text(if (state.groups.isEmpty()) "No people found" else "No people with at least ${state.minimumPhotos} photos", Modifier.align(Alignment.Center),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        namingPerson?.let { NamePersonDialog(it, state) { namingPerson = null } }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PersonAlbumTile(
    person: PersonGroup,
    index: Int,
    name: String?,
    modifier: Modifier,
    coverModifier: Modifier,
    activeTransitionAlbumId: State<String?>?,
    captureTransitions: Boolean,
    onBoundsChanged: (Album, Rect) -> Unit,
    onOpen: (Album, Rect) -> Unit,
    onName: () -> Unit
) {
    val album = remember(person, index, name) { person.album(index, name) }
    var bounds by remember(person.id) { mutableStateOf(Rect.Zero) }
    val interaction = remember(person.id) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val avatarScale by animateFloatAsState(if (pressed) 0.95f else 1f,
        spring(dampingRatio = 0.85f, stiffness = 550f), label = "person-press")
    // Face crops stay out of the shared gallery thumbnail cache.
    var thumbnail by remember(person.thumbnail) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(person.thumbnail) {
        thumbnail = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(person.thumbnail.path)?.asImageBitmap() }
    }
    Column(
        modifier.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onClick = { onOpen(album, bounds) },
            onLongClickLabel = "Name this person",
            onLongClick = onName
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val transitionSource = if (captureTransitions) {
            Modifier.albumTransitionSource(person.id, activeTransitionAlbumId)
        } else Modifier
        Box(
            coverModifier.onGloballyPositioned {
                bounds = it.albumBoundsInWindow()
                if (captureTransitions) onBoundsChanged(album, bounds)
            }.then(transitionSource).graphicsLayer { scaleX = avatarScale; scaleY = avatarScale }
                .clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            thumbnail?.let { Image(it, album.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Text(album.name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${album.itemCount} ${if (album.itemCount == 1) "photo" else "photos"}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NamePersonDialog(person: PersonGroup, state: PeopleState, onDismiss: () -> Unit) {
    var name by remember(person.id) { mutableStateOf(state.names[person.id].orEmpty()) }
    var savingName by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val reveal = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 480f)) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch { reveal.animateTo(0f, tween(140)); onDismiss() }
        }
    }
    AlertDialog(onDismissRequest = { if (!savingName) close() },
        modifier = Modifier.graphicsLayer {
            alpha = reveal.value.coerceIn(0f, 1f)
            scaleX = 0.94f + reveal.value * 0.06f; scaleY = scaleX
            translationY = 14.dp.toPx() * (1f - reveal.value)
        },
        title = { Text("Name this person") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true, enabled = !savingName)
            Text("Use this name to find their photos in search. Leave it blank to remove the name.", style = MaterialTheme.typography.bodySmall)
            nameError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !savingName && !closing, onClick = {
            savingName = true
            scope.launch {
                try {
                    state.repository.namePerson(person.id, name)
                    state.names = withContext(Dispatchers.IO) { state.repository.personNames() }
                    close()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { nameError = failure.message ?: "Could not save this name." }
                finally { savingName = false }
            }
        }) { Text("Save") } }, dismissButton = { TextButton(close, enabled = !savingName && !closing) { Text("Cancel") } })
}
