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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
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
import com.example.nativegallery.ui.components.MediaThumbnail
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

@Composable
internal fun PlacesScreen(
    mediaItems: List<MediaItem>,
    onBack: () -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect, Int) -> Unit,
    viewerOpen: Boolean = false,
    albums: List<Album> = emptyList()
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
    var selectedClusterId by rememberSaveable { mutableStateOf<String?>(null) }
    val placesListState = rememberLazyListState()
    val positions = rememberSaveableStateHolder()
    var coverageVisible by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { PhotoAnalysisWork.setDocumentsScrolling(false) } }

    LaunchedEffect(mediaItems, hasMediaLocationPermission, unifiedScanning, scanRequest, viewerOpen) {
        if (viewerOpen) return@LaunchedEffect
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

    val allClusters = remember(progress.clusters, visibleManualPlaces) { visibleManualPlaces.map { it.cluster() } + progress.clusters }
    val selectedCluster = remember(allClusters, selectedClusterId) {
        allClusters.firstOrNull { it.id == selectedClusterId }
    }

    BackHandler(enabled = selectedCluster != null && !viewerOpen) {
        selectedClusterId = null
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
                title = selectedCluster?.displayName ?: "Places",
                animateText = true,
                onBack = {
                    if (selectedCluster != null) selectedClusterId = null else onBack()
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
                        if (cluster.isManual) TextButton({
                            editingPlaceId = cluster.id.removePrefix("manual:"); manualEditorVisible = true
                        }) { Text("Edit place") }
                        else TextButton(onClick = {
                            val point = Uri.parse("geo:${cluster.latitude},${cluster.longitude}?z=13")
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, point))
                            } catch (_: ActivityNotFoundException) {
                                scope.launch { snackbar.showSnackbar("No map app is installed") }
                            }
                        }) { Text("Open in Maps") }
                    }
                } ?: { TextButton({ coverageVisible = true }) { Text("Photo coverage") } }
            )

            AnimatedContent(
                targetState = selectedCluster,
                modifier = Modifier.weight(1f),
                contentKey = { it?.id ?: "map-hub" },
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInHorizontally(spring(dampingRatio = 0.95f, stiffness = 480f)) {
                        if (targetState == null) -it / 24 else it / 24
                    }) togetherWith fadeOut(tween(150))
                },
                label = "places-navigation"
            ) { cluster ->
                positions.SaveableStateProvider(cluster?.id ?: "places-overview") {
                if (cluster != null) {
                    val grid = rememberLazyGridState()
                    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                    PlacePhotoGrid(
                        media = cluster.media,
                        modifier = Modifier.fillMaxSize().testTag("place-photos"),
                        state = grid,
                        onOpen = { item, bounds, columns ->
                            onOpenMedia(item, cluster.media, bounds, columns)
                        }
                    )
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

    fun updateViewport(factor: Float, pan: Offset = Offset.Zero) {
        zoom = (zoom * factor).coerceIn(1f, 8f)
        val limit = (zoom - 1f) / 2f
        panX = (panX + pan.x / canvasSize.width.coerceAtLeast(1)).coerceIn(-limit, limit)
        panY = (panY + pan.y / canvasSize.height.coerceAtLeast(1)).coerceIn(-limit, limit)
    }

    fun pinPosition(point: Offset, width: Float, height: Float): Offset {
        val pixelsPerDegree = minOf(width * 0.78f / spanX, height * 0.74f / spanY) * zoom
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
                Text(
                    "Photo locations",
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.titleSmall
                )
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
                    .height(188.dp)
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
                            if (hypot(point.x - tap.x, point.y - tap.y) <= 24.dp.toPx()) {
                                latestSelection(clusters[nearest])
                            }
                        }
                    }
            ) {
                val grid = colors.outlineVariant.copy(alpha = 0.55f)
                for (line in 1..4) {
                    val x = size.width * line / 5f
                    val y = size.height * line / 5f
                    drawLine(grid, Offset(x, 0f), Offset(x, size.height))
                    drawLine(grid, Offset(0f, y), Offset(size.width, y))
                }
                for (point in points.asReversed()) {
                    val position = pinPosition(point, size.width, size.height)
                    drawCircle(colors.primaryContainer, 11.dp.toPx(), position)
                    drawCircle(colors.primary, 6.dp.toPx(), position)
                }
            }
            Text(
                "Tap a pin or choose a place below",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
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
            // 2x2 mosaic preview or single big cover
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
