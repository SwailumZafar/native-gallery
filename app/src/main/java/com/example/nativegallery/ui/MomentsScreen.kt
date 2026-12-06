@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.data.PhotoAnalysisWork
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.PremiumDropdownDivider
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownDivider
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import com.example.nativegallery.ui.components.PremiumOverflowButton

@Composable
internal fun MomentsScreen(media: List<MediaItem>, favorites: Set<String>, onBack: () -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect) -> Unit, model: MomentsViewModel = viewModel(), viewerOpen: Boolean = false,
    onCreateCollage: ((List<MediaItem>) -> Unit)? = null) {
    val state by model.uiState.collectAsStateWithLifecycle()
    var storyVisible by rememberSaveable { mutableStateOf(false) }
    var storyId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(media, favorites) { model.updateLibrary(media, favorites) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(lifecycle, viewerOpen, storyVisible) { model.setActive(!viewerOpen && !storyVisible && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(Unit) { onDispose { model.setActive(false); PhotoAnalysisWork.setDocumentsScrolling(false) } }
    val positions = rememberSaveableStateHolder()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorVisible by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MomentCard?>(null) }
    var removal by remember { mutableStateOf<MomentCard?>(null) }
    var filter by rememberSaveable { mutableStateOf("All") }
    var highlights by rememberSaveable { mutableStateOf(true) }
    val card = state.cards.firstOrNull { it.id == selectedId }
        ?: state.flashbacks.firstOrNull { it.card.id == selectedId }?.card
        ?: state.dailyStory?.takeIf { it.id == selectedId }
        ?: state.spotlights.firstOrNull { it.id == selectedId }
    BackHandler(enabled = selectedId != null && !viewerOpen && !storyVisible) { selectedId = null }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(if (editorVisible) Modifier.clearAndSetSemantics { } else Modifier)
        ) {
            GalleryScreenHeader(card?.name ?: "Moments", { if (selectedId != null) selectedId = null else onBack() },
                subtitle = if (card == null) {
                    if (state.cards.isNotEmpty()) "${state.cards.size} moments · ${state.cards.count { it.saved }} saved"
                    else "Curated trips & celebrations"
                } else "${card.media.size} photos and videos",
                trailingContent = { TextButton(onClick = { editing = card; editorVisible = true }) { Text(if (card == null) "Create" else "Edit") } })
            state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            AnimatedContent(card, Modifier.weight(1f), contentKey = { it?.id }, label = "moment-navigation",
                transitionSpec = {
                    if (storyVisible) EnterTransition.None togetherWith ExitTransition.None
                    else (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 24 }) togetherWith fadeOut(tween(110))
                }) { shown ->
            positions.SaveableStateProvider(shown?.id ?: "moment-list") {
            Column(Modifier.fillMaxSize()) {
            if (shown != null) {
                val photos = if (highlights && shown.highlights.isNotEmpty()) shown.highlights else shown.media
                val gridState = rememberLazyGridState()
                LaunchedEffect(gridState) { snapshotFlow { gridState.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(highlights, { highlights = true }, { Text("Highlights") })
                    FilterChip(!highlights, { highlights = false }, { Text("All photos") })
                    Spacer(Modifier.weight(1f))
                    val collagePhotos = remember(shown.id, shown.highlights, shown.media) {
                        (shown.highlights.ifEmpty { shown.media }).filterNot { it.isVideo }.take(9)
                    }
                    if (onCreateCollage != null && collagePhotos.size >= 2) {
                        FilledTonalIconButton(
                            onClick = { onCreateCollage(collagePhotos) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Filled.GridView, contentDescription = "Make collage", modifier = Modifier.size(18.dp))
                        }
                    }
                    FilledTonalButton(
                        onClick = { storyId = shown.id; storyVisible = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play story")
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.weight(1f).testTag("moment-photos"), state = gridState, contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (shown.note.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Text(shown.note, Modifier.padding(16.dp)) }
                    items(photos, key = { it.id }) { photo -> MediaThumbnail(photo, Modifier.fillMaxWidth().aspectRatio(1f)
                        .animateItem(fadeInSpec = spring(dampingRatio = 0.9f, stiffness = 380f), placementSpec = spring(dampingRatio = 0.9f, stiffness = 380f)), cornerRadius = 8.dp,
                        animateImageOnLoad = true, onClickWithBounds = { bounds -> onOpenMedia(photo, photos, bounds) }) }
                }
            } else {
                val cards = state.cards.filter { filter == "All" || (filter == "Saved") == it.saved }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (option in listOf("All", "Saved", "Suggested")) {
                            FilterChip(filter == option, { filter = option }, { Text(option) })
                        }
                    }
                    Spacer(Modifier.width(8.dp))

                }
                if (cards.isEmpty() || filter == "Suggested") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "Curates outings & celebrations · skips screenshots and documents",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                }
                val listState = rememberLazyListState()
                LaunchedEffect(listState) { snapshotFlow { listState.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                LazyColumn(Modifier.weight(1f).testTag("moment-list"), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    state.dailyStory?.takeIf { filter != "Saved" }?.let { daily ->
                        item(key = "story-of-the-day") {
                            DailyStoryBanner(
                                story = daily,
                                onPlay = { storyId = daily.id; storyVisible = true },
                                onOpenPhotos = { selectedId = daily.id; highlights = false },
                                onSave = { editing = daily; editorVisible = true }
                            )
                        }
                    }
                    if (state.flashbacks.isNotEmpty() && filter != "Saved") {
                        item(key = "on-this-day-header") {
                            Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                                    Text(
                                        "On This Day",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    ) {
                                        Text(
                                            "${state.flashbacks.size} ${if (state.flashbacks.size == 1) "year" else "years"}",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp)
                                ) {
                                    items(state.flashbacks, key = { it.year }) { flashback ->
                                        FlashbackCard(
                                            flashback = flashback,
                                            onClick = {
                                                storyId = flashback.card.id
                                                storyVisible = true
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (state.spotlights.isNotEmpty() && filter != "Saved") {
                        item(key = "curated-spotlights") {
                            Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                    Text(
                                        "Curated Reels",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp)
                                ) {
                                    items(state.spotlights, key = { it.id }) { reel ->
                                        SpotlightReelCard(
                                            reel = reel,
                                            onClick = { storyId = reel.id; storyVisible = true },
                                            onOpenPhotos = { selectedId = reel.id; highlights = true }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!state.loading && cards.isEmpty() && state.flashbacks.isEmpty() && state.dailyStory == null && state.spotlights.isEmpty()) item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.AutoFixHigh,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Text(
                                "No moments yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Create a moment from your favorite photos, or let on-device checks auto-group trips and celebrations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { editing = null; editorVisible = true },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Create moment")
                                }
                                FilledTonalButton(
                                    onClick = model::toggleAnalysis,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.AutoFixHigh, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Find memories")
                                }
                            }
                        }
                    }
                    itemsIndexed(cards, key = { _, moment -> moment.id }) { index, moment ->
                        if (index == 0) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("moment-card-${moment.id}")
                                    .animateItem(fadeInSpec = spring(dampingRatio = 0.9f, stiffness = 380f), placementSpec = spring(dampingRatio = 0.9f, stiffness = 380f), fadeOutSpec = tween(120)),
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                tonalElevation = 3.dp,
                                shadowElevation = 8.dp,
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1.35f)
                                        .clickable { storyId = moment.id; storyVisible = true }
                                ) {
                                    MediaThumbnail(
                                        moment.cover,
                                        Modifier.fillMaxSize(),
                                        cornerRadius = 0.dp,
                                        animateImageOnLoad = true
                                    )
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.Black.copy(alpha = 0.45f),
                                                        Color.Transparent,
                                                        Color.Black.copy(alpha = 0.35f),
                                                        Color.Black.copy(alpha = 0.90f)
                                                    )
                                                )
                                            )
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, top = 4.dp, end = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.5f),
                                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    if (moment.saved) Icons.Filled.Bookmark else Icons.Filled.AutoFixHigh,
                                                    contentDescription = null,
                                                    tint = if (moment.saved) MaterialTheme.colorScheme.primary else Color.White,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    if (moment.saved) "Saved Moment" else "Featured Story",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }

                                        MomentOptionsMenu(
                                            saved = moment.saved,
                                            onEdit = { editing = moment; editorVisible = true },
                                            onRemove = { if (moment.saved) removal = moment else model.remove(moment) }
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                moment.name,
                                                style = MaterialTheme.typography.titleLarge,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                            Text(
                                                "${moment.media.size} memories · Tap to open",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color.White.copy(alpha = 0.85f)
                                            )
                                            val previewPhotos = remember(moment.media) {
                                                moment.highlights.ifEmpty { moment.media }.take(3)
                                            }
                                            if (previewPhotos.size > 1) {
                                                Spacer(Modifier.height(4.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    for (preview in previewPhotos) {
                                                        MediaThumbnail(
                                                            preview,
                                                            modifier = Modifier
                                                                .size(32.dp)
                                                                .clip(RoundedCornerShape(8.dp)),
                                                            cornerRadius = 8.dp,
                                                            animateImageOnLoad = true
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            shadowElevation = 6.dp,
                                            modifier = Modifier.size(46.dp),
                                            onClick = { storyId = moment.id; storyVisible = true }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    Icons.Filled.PlayArrow,
                                                    contentDescription = "Play story",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("moment-card-${moment.id}")
                                    .animateItem(fadeInSpec = spring(dampingRatio = 0.9f, stiffness = 380f), placementSpec = spring(dampingRatio = 0.9f, stiffness = 380f), fadeOutSpec = tween(120)),
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                tonalElevation = 2.dp,
                                shadowElevation = 4.dp,
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1.75f)
                                        .clickable { storyId = moment.id; storyVisible = true }
                                ) {
                                    MediaThumbnail(
                                        moment.cover,
                                        Modifier.fillMaxSize(),
                                        cornerRadius = 0.dp,
                                        animateImageOnLoad = true
                                    )
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.Black.copy(alpha = 0.35f),
                                                        Color.Transparent,
                                                        Color.Black.copy(alpha = 0.88f)
                                                    )
                                                )
                                            )
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, top = 4.dp, end = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.5f),
                                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    if (moment.saved) Icons.Filled.Bookmark else Icons.Filled.AutoFixHigh,
                                                    null,
                                                    tint = if (moment.saved) MaterialTheme.colorScheme.primary else Color.White,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Text(
                                                    if (moment.saved) "Saved" else "Suggested",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White
                                                )
                                            }
                                        }

                                        MomentOptionsMenu(
                                            saved = moment.saved,
                                            onEdit = { editing = moment; editorVisible = true },
                                            onRemove = { if (moment.saved) removal = moment else model.remove(moment) }
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                moment.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                            Text(
                                                "${moment.media.size} photos & videos",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color.White.copy(alpha = 0.8f)
                                            )
                                        }

                                        Surface(
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.22f),
                                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.4f)),
                                            modifier = Modifier.size(36.dp),
                                            onClick = { storyId = moment.id; storyVisible = true }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    Icons.Filled.PlayArrow,
                                                    contentDescription = "Play story",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { TextButton(model::restoreSuggestions) { Text("Restore hidden suggestions") } }
                    item(key = "memory-scan-controls") {
                    val preparing = state.loading && !state.scanning && state.total <= 0
                    val cardActive = state.scanning || state.loading
                    ScanProgressCard(
                        title = when {
                            preparing -> "Loading memories"
                            state.scanning -> "Finding memories"
                            else -> "Memory scan complete"
                        },
                        active = cardActive,
                        count = state.scanned,
                        total = state.total,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        baseline = state.baseline,
                        actionLabel = if (state.scanning) "Pause" else "Find memories",
                        onAction = model::toggleAnalysis,
                        subtitle = when {
                            preparing -> "Preparing timeline…"
                            state.scanning && state.total <= 0 -> "Discovering memory candidates…"
                            state.scanning -> "Curating outings & celebrations"
                            else -> "Memories up to date"
                        }
                    )
                }
                }
            }
            }
            }
            }
        }
    }
    if (editorVisible) MomentEditorDialog(editing, media, { editorVisible = false }, { name, ids, cover, note ->
        model.saveMoment(editing?.id, name, ids, cover, note)
    })
    val storyCard = state.cards.firstOrNull { it.id == storyId }
        ?: state.flashbacks.firstOrNull { it.card.id == storyId }?.card
        ?: state.dailyStory?.takeIf { it.id == storyId }
        ?: state.spotlights.firstOrNull { it.id == storyId }
    if (storyVisible && storyCard != null && !viewerOpen) {
        val allowed = remember(media) { media.associateBy { it.id } }
        MomentStory(storyCard.copy(media = storyCard.media.mapNotNull { allowed[it.id] }, highlights = storyCard.highlights.mapNotNull { allowed[it.id] }),
            onShowAllPhotos = { selectedId = storyId; highlights = false }) {
            storyVisible = false; storyId = null
        }
    }
    removal?.let { moment -> AlertDialog(onDismissRequest = { removal = null }, title = { Text("Remove this moment?") },
        text = { Text("Your original photos and videos will stay in the gallery.") },
        confirmButton = { TextButton({ model.remove(moment); removal = null; selectedId = null }) { Text("Remove moment") } },
        dismissButton = { TextButton({ removal = null }) { Text("Cancel") } }) }
}

@Composable
private fun MomentOptionsMenu(saved: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        PremiumOverflowButton(
            expanded = expanded,
            contentDescription = "Options",
            overMedia = true,
            buttonSize = 36.dp,
            onClick = { expanded = !expanded }
        )
        PremiumDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PremiumDropdownMenuItem(
                text = { Text(if (saved) "Edit moment" else "Save moment") },
                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                onClick = { expanded = false; onEdit() }
            )
            PremiumDropdownDivider()
            PremiumDropdownMenuItem(
                text = { Text(if (saved) "Remove from moments" else "Hide suggestion") },
                leadingIcon = { Icon(if (saved) Icons.Filled.Delete else Icons.Filled.VisibilityOff, null) },
                destructive = true,
                onClick = { expanded = false; onRemove() }
            )
        }
    }
}

@Composable
private fun FlashbackCard(
    flashback: FlashbackGroup,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(136.dp)
            .aspectRatio(0.76f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        shadowElevation = 4.dp
    ) {
        Box(Modifier.fillMaxSize()) {
            MediaThumbnail(
                flashback.cover,
                Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
                animateImageOnLoad = true
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.35f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
            ) {
                Text(
                    if (flashback.yearsAgo == 1) "1 YR AGO" else "${flashback.yearsAgo} YRS AGO",
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${flashback.year}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1
                    )
                    Text(
                        "${flashback.media.size} ${if (flashback.media.size == 1) "photo" else "photos"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play flashback",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyStoryBanner(
    story: MomentCard,
    onPlay: () -> Unit,
    onOpenPhotos: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("story-of-the-day"),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.42f)
                .clickable(onClick = onPlay)
        ) {
            MediaThumbnail(
                story.cover,
                Modifier.fillMaxSize().clearAndSetSemantics { },
                cornerRadius = 0.dp,
                animateImageOnLoad = true
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.50f),
                                Color.Black.copy(alpha = 0.08f),
                                Color.Black.copy(alpha = 0.40f),
                                Color.Black.copy(alpha = 0.92f)
                            )
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Filled.WbSunny,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            "Story of the Day",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f)),
                    onClick = onSave
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.Bookmark,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            "Save",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        story.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    if (story.note.isNotBlank()) {
                        Text(
                            story.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.28f)),
                            onClick = onOpenPhotos
                        ) {
                            Text(
                                "${story.media.size} photos · Browse",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(48.dp),
                    onClick = onPlay
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play Story of the Day",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightReelCard(
    reel: MomentCard,
    onClick: () -> Unit,
    onOpenPhotos: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(156.dp)
            .aspectRatio(0.84f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        shadowElevation = 3.dp
    ) {
        Box(Modifier.fillMaxSize()) {
            MediaThumbnail(
                reel.cover,
                Modifier.fillMaxSize().clearAndSetSemantics { },
                cornerRadius = 0.dp,
                animateImageOnLoad = true
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.25f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                onClick = onOpenPhotos
            ) {
                Text(
                    "Browse",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    reel.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1
                )
                Text(
                    reel.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1
                )
            }
        }
    }
}
