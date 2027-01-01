@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.example.nativegallery.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nativegallery.data.PlaceCluster
import com.example.nativegallery.data.ManualPlace
import com.example.nativegallery.data.ManualPlacesRepository
import com.example.nativegallery.data.PhotoAnalysisWork
import com.example.nativegallery.data.PlacesRepository
import com.example.nativegallery.data.PlacesScanProgress
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.data.hasMediaLocationAccess
import com.example.nativegallery.data.wrapLongitude
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.Album
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.GallerySortChoice
import com.example.nativegallery.ui.components.GallerySortSheet
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.MotionSpecs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.hypot

private enum class PlaceSort(val label: String, val description: String) {
    Default("Default order", "Show places you added first"),
    Name("Name: A–Z", "Sort by place name"),
    Newest("Newest photos", "Places with the most recent photos first"),
    MostPhotos("Most photos", "Largest collections first"),
    FewestPhotos("Fewest photos", "Smallest collections first")
}

@Composable
internal fun PlacesScreen(
    mediaItems: List<MediaItem>,
    onBack: () -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect, Int) -> Unit,
    viewerOpen: Boolean = false,
    albums: List<Album> = emptyList(),
    activeMediaId: String? = null,
    onMediaBoundsChanged: (MediaItem, Rect) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val repository = remember(context) { PlacesRepository(context.applicationContext) }
    val manualRepository = remember(context) { ManualPlacesRepository(context) }
    val manualRevision by ManualPlacesRepository.revision.collectAsStateWithLifecycle()
    var manualPlaces by remember { mutableStateOf<List<ManualPlace>>(emptyList()) }
    var manualEditorVisible by rememberSaveable { mutableStateOf(false) }
    var editingPlaceId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(mediaItems, manualRevision) { manualPlaces = manualRepository.load(mediaItems) }
    val visibleManualPlaces = remember(manualPlaces, mediaItems) {
        val allowed = mediaItems.filterNot { it.isVideo }.associateBy { it.id }
        manualPlaces.mapNotNull { place ->
            val photos = place.media.mapNotNull { saved -> allowed[saved.id]?.takeIf { it.contentUri == saved.contentUri } }
            place.copy(media = photos).takeIf { photos.isNotEmpty() }
        }
    }
    var hasMediaLocationPermission by remember(context) { mutableStateOf(hasMediaLocationAccess(context)) }
    var requestedLocationPermission by rememberSaveable { mutableStateOf(false) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMediaLocationPermission = granted || hasMediaLocationAccess(context)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) hasMediaLocationPermission = hasMediaLocationAccess(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val unifiedScanning by remember {
        UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = UnifiedMediaIndexCoordinator.isActivelyScanning())
    var progress by remember(hasMediaLocationPermission) { mutableStateOf(PlacesScanProgress(emptyList(), 0, 0, 0)) }
    var scanning by remember { mutableStateOf(!unifiedScanning && hasMediaLocationPermission) }
    var scanError by remember { mutableStateOf(false) }
    var scanRequest by remember { mutableIntStateOf(0) }
    var lastScanSignature by remember { mutableStateOf<String?>(null) }
    var selectedClusterId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectionMode by rememberSaveable(selectedClusterId) { mutableStateOf(false) }
    var selectedForRemoval by rememberSaveable(selectedClusterId) { mutableStateOf<Set<String>>(emptySet()) }
    val placesListState = rememberLazyListState()
    val positions = rememberSaveableStateHolder()
    var coverageVisible by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { PhotoAnalysisWork.setDocumentsScrolling(false) } }

    LaunchedEffect(mediaItems, hasMediaLocationPermission, unifiedScanning, scanRequest, viewerOpen) {
        if (viewerOpen) return@LaunchedEffect
        val scanSignature = "${mediaItems.size}:${mediaItems.firstOrNull()?.id}:${mediaItems.lastOrNull()?.id}:$hasMediaLocationPermission:$unifiedScanning:$scanRequest"
        if (lastScanSignature == scanSignature && progress.total > 0 && progress.scanned >= progress.total && !scanError) {
            scanning = false
            return@LaunchedEffect
        }
        scanning = !unifiedScanning && hasMediaLocationPermission
        scanError = false
        suspend fun refreshPlaces(readUncached: Boolean = !unifiedScanning, names: Boolean = true) {
            repository.scanPlaces(
                mediaItems,
                allowCacheNegatives = hasMediaLocationPermission,
                readUncachedPhotos = readUncached,
                resolveNames = names
            ) { update ->
                withContext(Dispatchers.Main.immediate) {
                    progress = update
                    if (update.scanned >= update.total) scanning = false
                }
            }
        }
        try {
            if (!unifiedScanning) {
                refreshPlaces(readUncached = false, names = false)
                scanning = hasMediaLocationPermission
            }
            refreshPlaces()
            lastScanSignature = scanSignature
            if (unifiedScanning && hasMediaLocationPermission) {
                UnifiedMediaIndexCoordinator.indexRevision.collect {
                    delay(4_000L)
                    refreshPlaces()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            scanError = true
        } finally {
            if (currentCoroutineContext().isActive) scanning = false
        }
    }

    var placeSort by rememberSaveable { mutableStateOf(PlaceSort.Default) }
    var showPlaceSort by rememberSaveable { mutableStateOf(false) }
    val allClusters = remember(progress.clusters, visibleManualPlaces, placeSort) {
        val clusters = visibleManualPlaces.map { it.cluster() } + progress.clusters
        val byName = compareBy<PlaceCluster, String>(String.CASE_INSENSITIVE_ORDER) { it.displayName }.thenBy { it.id }
        when (placeSort) {
            PlaceSort.Default -> clusters
            PlaceSort.Name -> clusters.sortedWith(byName)
            PlaceSort.Newest -> clusters.sortedWith(compareByDescending<PlaceCluster> { cluster ->
                cluster.media.maxOfOrNull { it.sortTimestampMillis } ?: 0L
            }.then(byName))
            PlaceSort.MostPhotos -> clusters.sortedWith(compareByDescending<PlaceCluster> { it.media.size }.then(byName))
            PlaceSort.FewestPhotos -> clusters.sortedWith(compareBy<PlaceCluster> { it.media.size }.then(byName))
        }
    }
    val selectedCluster = remember(allClusters, selectedClusterId) {
        allClusters.firstOrNull { it.id == selectedClusterId }
    }

    LaunchedEffect(selectedCluster?.id, selectedCluster?.media?.size) {
        if (selectedCluster == null && selectedClusterId != null) {
            selectedClusterId = null
        } else if (selectedCluster != null) {
            val ids = selectedCluster.media.mapTo(hashSetOf()) { it.id }
            selectedForRemoval = selectedForRemoval.intersect(ids)
        }
    }

    BackHandler(enabled = (selectedCluster != null || selectionMode) && !viewerOpen) {
        if (selectionMode) {
            selectionMode = false
            selectedForRemoval = emptySet()
        } else {
            selectedClusterId = null
        }
    }

    fun removeSelectedFromManualPlace(cluster: PlaceCluster) {
        val manualId = cluster.id.removePrefix("manual:")
        val existingPlace = visibleManualPlaces.firstOrNull { it.id == manualId } ?: return
        val remaining = existingPlace.media.filterNot { it.id in selectedForRemoval }
        val removedCount = existingPlace.media.size - remaining.size
        scope.launch {
            try {
                if (remaining.isEmpty()) {
                    manualRepository.remove(existingPlace.id)
                    selectedClusterId = null
                    snackbar.showSnackbar("Removed ${existingPlace.name} (no photos left)")
                } else {
                    manualRepository.save(existingPlace.id, existingPlace.name, remaining, mediaItems)
                    snackbar.showSnackbar(
                        if (removedCount == 1) "Removed 1 photo from ${existingPlace.name}"
                        else "Removed $removedCount photos from ${existingPlace.name}"
                    )
                }
                selectionMode = false
                selectedForRemoval = emptySet()
            } catch (_: Exception) {
                snackbar.showSnackbar("Could not update place tag")
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (manualEditorVisible) Modifier.clearAndSetSemantics { } else Modifier)
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("places-screen")
        ) {
            GalleryScreenHeader(
                title = if (selectionMode && selectedCluster != null) {
                    "${selectedForRemoval.size} selected"
                } else {
                    selectedCluster?.displayName ?: "Places"
                },
                animateText = true,
                onBack = {
                    if (selectionMode) {
                        selectionMode = false
                        selectedForRemoval = emptySet()
                    } else if (selectedCluster != null) {
                        selectedClusterId = null
                    } else {
                        onBack()
                    }
                },
                subtitle = if (selectedCluster != null) {
                    val count = selectedCluster.media.size
                    val photos = if (count == 1) "1 photo" else "$count photos"
                    if (selectedCluster.isManual) "$photos · Added by you"
                    else "$photos · ${selectedCluster.media.firstOrNull()?.dateLabel.orEmpty()}"
                } else {
                    val count = allClusters.size
                    val places = if (count == 1) "1 place" else "$count places"
                    val geotagged = if (progress.geotaggedCount == 1) "1 geotagged photo"
                        else "${progress.geotaggedCount} geotagged photos"
                    "$places · $geotagged"
                },
                trailingContent = selectedCluster?.let { cluster ->
                    {
                        if (cluster.isManual) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = {
                                    if (selectionMode) {
                                        selectionMode = false
                                        selectedForRemoval = emptySet()
                                    } else {
                                        selectionMode = true
                                    }
                                }) {
                                    Text(if (selectionMode) "Cancel" else "Remove")
                                }
                                if (!selectionMode) {
                                    TextButton({
                                        editingPlaceId = cluster.id.removePrefix("manual:")
                                        manualEditorVisible = true
                                    }) { Text("Edit place") }
                                }
                            }
                        } else {
                            TextButton(onClick = {
                                val point = Uri.parse("geo:${cluster.latitude},${cluster.longitude}?z=13")
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, point))
                                } catch (_: ActivityNotFoundException) {
                                    scope.launch { snackbar.showSnackbar("No map app is installed") }
                                }
                            }) { Text("Open in Maps") }
                        }
                    }
                } ?: {
                    TextButton({ coverageVisible = true }) { Text("Photo coverage") }
                    IconButton(onClick = { showPlaceSort = true }, enabled = allClusters.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.Sort, "Sort places")
                    }
                }
            )

            AnimatedContent(
                targetState = selectedCluster,
                modifier = Modifier.weight(1f),
                contentKey = { it?.id ?: "map-hub" },
                transitionSpec = {
                    val openingCluster = targetState != null && initialState == null
                    (fadeIn(tween(200)) + slideInHorizontally(MotionSpecs.AppleSpringSheetOffset) {
                        if (openingCluster) it / 8 else -it / 10
                    }) togetherWith (fadeOut(tween(140)) + slideOutHorizontally(tween(180)) {
                        if (openingCluster) -it / 10 else it / 8
                    })
                },
                label = "places-navigation"
            ) { cluster ->
                positions.SaveableStateProvider(cluster?.id ?: "places-overview") {
                if (cluster != null) {
                    val grid = rememberLazyGridState()
                    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                    Box(Modifier.fillMaxSize()) {
                        PlacePhotoGrid(
                            media = cluster.media,
                            modifier = Modifier.fillMaxSize(),
                            state = grid,
                            selected = if (selectionMode) selectedForRemoval else null,
                            selectionMode = selectionMode,
                            gridTestTag = "place-photos",
                            activeMediaId = activeMediaId,
                            sharedElementPrefix = "place",
                            onMediaBoundsChanged = onMediaBoundsChanged,
                            onLongClick = if (cluster.isManual) { item ->
                                selectionMode = true
                                selectedForRemoval = selectedForRemoval + item.id
                            } else null,
                            onToggle = { item ->
                                selectedForRemoval = if (item.id in selectedForRemoval) {
                                    selectedForRemoval - item.id
                                } else {
                                    selectedForRemoval + item.id
                                }
                            },
                            onOpen = { item, bounds, columns ->
                                onOpenMedia(item, cluster.media, bounds, columns)
                            }
                        )
                        androidx.compose.animation.AnimatedVisibility(
                            visible = selectionMode && cluster.isManual,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            enter = slideInVertically(MotionSpecs.AppleSpringSheetOffset) { it } + fadeIn(tween(160)),
                            exit = slideOutVertically(tween(160)) { it } + fadeOut(tween(120))
                        ) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shadowElevation = 8.dp,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TextButton(onClick = {
                                        val allIds = cluster.media.mapTo(hashSetOf()) { it.id }
                                        selectedForRemoval = if (selectedForRemoval.size == allIds.size) emptySet() else allIds
                                    }) {
                                        Text(if (selectedForRemoval.size == cluster.media.size) "Clear all" else "Select all")
                                    }
                                    Button(
                                        onClick = { removeSelectedFromManualPlace(cluster) },
                                        enabled = selectedForRemoval.isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError
                                        ),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Filled.DeleteOutline, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Remove (${selectedForRemoval.size})")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LaunchedEffect(placesListState) { snapshotFlow { placesListState.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().testTag("places-list"),
                        state = placesListState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item(key = "places-add-manual") {
                            OutlinedButton(onClick = { editingPlaceId = null; manualEditorVisible = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add place tag")
                            }
                        }
                        if (!hasMediaLocationPermission) {
                            item(key = "places-permission") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Allow photo locations", style = MaterialTheme.typography.titleMedium)
                                    Text("Photo Lane uses the GPS tags already saved in your photos.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FilledTonalButton(onClick = {
                                        requestedLocationPermission = true
                                        locationPermissionLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                                    }) { Text("Allow access") }
                                    if (requestedLocationPermission) {
                                        TextButton(onClick = {
                                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null)))
                                        }) { Text("App settings") }
                                    }
                                }
                            }
                        } else if (scanError) {
                            item(key = "places-error") {
                                Column {
                                    Text("Photo locations could not be loaded.")
                                    TextButton(onClick = { scanRequest++ }) { Text("Try again") }
                                }
                            }
                        } else if (unifiedScanning) {
                            item(key = "places-unified-scan") {
                                Text("The library scan is updating Places.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (scanning) {
                            item(key = "places-progress") {
                                ScanProgressCard(
                                    title = if (progress.total <= 0) "Preparing location scan" else "Scanning photo locations",
                                    active = true,
                                    count = progress.scanned,
                                    total = progress.total,
                                    subtitle = if (progress.geotaggedCount > 0) {
                                        "${progress.clusters.size} places · ${progress.geotaggedCount} geotagged"
                                    } else {
                                        "Reading GPS tags from your photos"
                                    }
                                )
                            }
                        }

                        if (progress.clusters.isNotEmpty()) {
                            item(key = "places-radar-map") {
                                PlaceMapOverview(
                                    clusters = progress.clusters,
                                    onClusterSelected = { selectedClusterId = it.id }
                                )
                            }
                        }

                        if (hasMediaLocationPermission && !scanning && !unifiedScanning && !scanError && allClusters.isEmpty()) {
                            item(key = "places-empty") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp, horizontal = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Filled.Public,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        "No geotagged photos found",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Photos with GPS tags will appear here. You can enable location tags in your camera settings for future photos.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        items(allClusters, key = { it.id }) { place ->
                            PlaceClusterCard(
                                cluster = place,
                                modifier = Modifier.animateItem(fadeInSpec = tween(160), placementSpec = spring(dampingRatio = 0.9f, stiffness = 400f)),
                                onClick = { selectedClusterId = place.id }
                            )
                        }
                    }
                }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    if (manualEditorVisible) ManualPlaceEditor(visibleManualPlaces.firstOrNull { it.id == editingPlaceId }, mediaItems,
        manualRepository, onDismiss = { manualEditorVisible = false }, albums = albums)
    if (showPlaceSort) GallerySortSheet(
        title = "Sort places",
        choices = PlaceSort.entries.map { GallerySortChoice(it.name, it.label, it.description) },
        selectedKey = placeSort.name,
        onSelect = { placeSort = PlaceSort.valueOf(it) },
        onDismiss = { showPlaceSort = false }
    )
    if (coverageVisible) AlertDialog(onDismissRequest = { coverageVisible = false },
        title = { Text("Photo locations") },
        text = { Text(buildString {
            append("${progress.geotaggedCount} of ${progress.total} photos have saved GPS tags.")
            val manuallyTagged = visibleManualPlaces.sumOf { it.media.size }
            if (manuallyTagged > 0) append("\n\n$manuallyTagged photos also have place tags added by you. These tags do not change the original GPS metadata.")
            if (progress.pendingCount > 0) append("\n\n${progress.pendingCount} photos are still being checked.")
            if (progress.unavailableCount > 0) append("\n\nThe original metadata of ${progress.unavailableCount} photos could not be read.")
            val withoutGps = (progress.total - progress.geotaggedCount - progress.pendingCount - progress.unavailableCount).coerceAtLeast(0)
            if (withoutGps > 0) append("\n\n$withoutGps photos have no saved GPS tag. Shared images and screenshots often have no location metadata.")
            append("\n\nEnable location tags in your camera for future photos. Photo Lane uses the location saved in each original photo.")
            append("\n\nNearby-city labels are approximate. Offline names: GeoNames.org (CC BY 4.0).")
        }) }, confirmButton = { TextButton({ coverageVisible = false }) { Text("Done") } })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaceMapOverview(
    clusters: List<PlaceCluster>,
    onClusterSelected: (PlaceCluster) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val latestSelection by rememberUpdatedState(onClusterSelected)
    val points = remember(clusters) {
        val origin = clusters.first().longitude
        val longitudeScale = cos(Math.toRadians(clusters.map { it.latitude }.average())).coerceAtLeast(0.15)
        clusters.map {
            Offset((wrapLongitude(it.longitude - origin) * longitudeScale).toFloat(), -it.latitude.toFloat())
        }
    }
    val minX = points.minOf { it.x }
    val maxX = points.maxOf { it.x }
    val minY = points.minOf { it.y }
    val maxY = points.maxOf { it.y }
    val center = Offset((minX + maxX) / 2f, (minY + maxY) / 2f)
    val spanX = (maxX - minX).coerceAtLeast(0.05f)
    val spanY = (maxY - minY).coerceAtLeast(0.05f)
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var focusedIndex by rememberSaveable(clusters.size) { mutableIntStateOf(0) }
    val safeFocusIndex = focusedIndex.coerceIn(clusters.indices)
    val focusedCluster = clusters[safeFocusIndex]
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val maxCount = remember(clusters) { clusters.maxOfOrNull { it.media.size }?.coerceAtLeast(1) ?: 1 }

    fun updateViewport(factor: Float, pan: Offset = Offset.Zero) {
        zoom = (zoom * factor).coerceIn(1f, 8f)
        val limit = (zoom - 1f) / 2f
        panX = (panX + pan.x / canvasSize.width.coerceAtLeast(1)).coerceIn(-limit, limit)
        panY = (panY + pan.y / canvasSize.height.coerceAtLeast(1)).coerceIn(-limit, limit)
    }

    fun pinPosition(point: Offset, width: Float, height: Float): Offset {
        val pixelsPerDegree = minOf(width * 0.74f / spanX, height * 0.68f / spanY) * zoom
        return Offset(
            width * (0.5f + panX) + (point.x - center.x) * pixelsPerDegree,
            height * (0.5f + panY) + (point.y - center.y) * pixelsPerDegree
        )
    }

    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        updateViewport(zoomChange, panChange)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Map, null, tint = colors.primary, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 6.dp)) {
                    Text(
                        "Photo locations",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${clusters.size} regions · ${clusters.sumOf { it.media.size }} photos",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
                IconButton(onClick = { updateViewport(0.67f) }, enabled = zoom > 1f) {
                    Icon(Icons.Filled.Remove, "Zoom out")
                }
                IconButton(onClick = { updateViewport(1.5f) }, enabled = zoom < 8f) {
                    Icon(Icons.Filled.Add, "Zoom in")
                }
                IconButton(onClick = { zoom = 1f; panX = 0f; panY = 0f }, enabled = zoom > 1f) {
                    Icon(Icons.Filled.CenterFocusStrong, "Fit all places")
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceContainerLow)
                    .testTag("places-map")
                    .onSizeChanged { canvasSize = it }
                    .transformable(transform, canPan = { zoom > 1f }, lockRotationOnZoomPan = true)
                    .pointerInput(points, clusters) {
                        detectTapGestures { tap ->
                            val width = size.width.toFloat()
                            val height = size.height.toFloat()
                            val nearest = points.indices.minByOrNull { index ->
                                val point = pinPosition(points[index], width, height)
                                hypot(point.x - tap.x, point.y - tap.y)
                            } ?: return@detectTapGestures
                            val point = pinPosition(points[nearest], width, height)
                            if (hypot(point.x - tap.x, point.y - tap.y) <= 28.dp.toPx()) {
                                focusedIndex = nearest
                                latestSelection(clusters[nearest])
                            }
                        }
                    }
            ) {
                val grid = colors.outlineVariant.copy(alpha = 0.42f)
                for (line in 1..4) {
                    val x = size.width * line / 5f
                    val y = size.height * line / 5f
                    drawLine(grid, Offset(x, 0f), Offset(x, size.height))
                    drawLine(grid, Offset(0f, y), Offset(size.width, y))
                }
                // Subtle compass / distance rings centered on the focused pin
                val focusedPos = pinPosition(points[safeFocusIndex], size.width, size.height)
                drawCircle(
                    color = colors.primary.copy(alpha = 0.14f),
                    radius = 44.dp.toPx(),
                    center = focusedPos,
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawCircle(
                    color = colors.primary.copy(alpha = 0.08f),
                    radius = 84.dp.toPx(),
                    center = focusedPos,
                    style = Stroke(width = 1.dp.toPx())
                )

                val placedLabelRects = mutableListOf<Rect>()
                val pillPaddingH = with(density) { 6.dp.toPx() }
                val pillPaddingV = with(density) { 2.5.dp.toPx() }
                val labelStyle = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer
                )

                // Draw pins first so labels sit cleanly on top
                for (index in points.indices.reversed()) {
                    val cluster = clusters[index]
                    val position = pinPosition(points[index], size.width, size.height)
                    val ratio = (cluster.media.size.toFloat() / maxCount.toFloat()).coerceIn(0.25f, 1f)
                    val isFocused = index == safeFocusIndex
                    val outerRadius = (9f + 7f * ratio).dp.toPx()
                    val innerRadius = (5f + 3f * ratio).dp.toPx()
                    if (isFocused) {
                        drawCircle(colors.primary.copy(alpha = 0.24f), outerRadius + 5.dp.toPx(), position)
                    }
                    drawCircle(
                        if (isFocused) colors.primaryContainer else colors.secondaryContainer,
                        outerRadius,
                        position
                    )
                    drawCircle(
                        if (isFocused) colors.primary else colors.secondary,
                        innerRadius,
                        position
                    )
                }

                // Draw non-overlapping callout labels for focused + top clusters
                val labelOrder = (listOf(safeFocusIndex) + points.indices.sortedByDescending { clusters[it].media.size }).distinct().take(6)
                for (index in labelOrder) {
                    val cluster = clusters[index]
                    val position = pinPosition(points[index], size.width, size.height)
                    if (position.x < 0f || position.x > size.width || position.y < 0f || position.y > size.height) continue
                    val shortName = cluster.displayName.substringBefore(',').take(14)
                    val labelText = "$shortName · ${cluster.media.size}"
                    val measured = textMeasurer.measure(labelText, labelStyle)
                    val boxW = measured.size.width + pillPaddingH * 2f
                    val boxH = measured.size.height + pillPaddingV * 2f
                    val left = (position.x - boxW / 2f).coerceIn(6f, (size.width - boxW - 6f).coerceAtLeast(6f))
                    val aboveTop = position.y - 16.dp.toPx() - boxH
                    val top = if (aboveTop >= 6f) aboveTop else (position.y + 14.dp.toPx()).coerceAtMost((size.height - boxH - 6f).coerceAtLeast(6f))
                    val rect = Rect(left, top, left + boxW, top + boxH)
                    val overlaps = placedLabelRects.any { other ->
                        other.left < rect.right + 4f && other.right + 4f > rect.left &&
                            other.top < rect.bottom + 4f && other.bottom + 4f > rect.top
                    }
                    if (!overlaps || index == safeFocusIndex) {
                        placedLabelRects += rect
                        val isFocused = index == safeFocusIndex
                        drawRoundRect(
                            color = if (isFocused) colors.primary else colors.surface.copy(alpha = 0.94f),
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(boxH / 2f, boxH / 2f)
                        )
                        drawRoundRect(
                            color = if (isFocused) colors.primary else colors.outlineVariant,
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(boxH / 2f, boxH / 2f),
                            style = Stroke(1.dp.toPx())
                        )
                        drawText(
                            textMeasurer = textMeasurer,
                            text = labelText,
                            topLeft = Offset(rect.left + pillPaddingH, rect.top + pillPaddingV),
                            style = labelStyle.copy(
                                color = if (isFocused) colors.onPrimary else colors.onSurface
                            )
                        )
                    }
                }
            }
            // Interactive Place Explorer card below the canvas
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { latestSelection(focusedCluster) },
                color = colors.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    focusedCluster.media.firstOrNull()?.let { cover ->
                        MediaThumbnail(
                            cover,
                            Modifier.size(44.dp),
                            cornerRadius = 10.dp
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            focusedCluster.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${focusedCluster.media.size} ${if (focusedCluster.media.size == 1) "photo" else "photos"} · ${focusedCluster.media.firstOrNull()?.dateLabel.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (clusters.size > 1) {
                        IconButton(
                            onClick = { focusedIndex = (safeFocusIndex - 1 + clusters.size) % clusters.size },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous location", Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { focusedIndex = (safeFocusIndex + 1) % clusters.size },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next location", Modifier.size(18.dp))
                        }
                    }
                    FilledTonalButton(
                        onClick = { latestSelection(focusedCluster) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("View", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceClusterCard(
    cluster: PlaceCluster,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("place-card-${cluster.id}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                val preview = cluster.media.take(4)
                if (preview.size < 4) {
                    MediaThumbnail(preview.first(), Modifier.fillMaxSize(), cornerRadius = 0.dp)
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                            MediaThumbnail(preview[0], Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp)
                            MediaThumbnail(preview[1], Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp)
                        }
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                            MediaThumbnail(preview[2], Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp)
                            MediaThumbnail(preview[3], Modifier.weight(1f).fillMaxHeight(), cornerRadius = 0.dp)
                        }
                    }
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = cluster.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (cluster.isManual) "Added by you" else cluster.media.firstOrNull()?.dateLabel.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.Photo, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "${cluster.media.size}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}
