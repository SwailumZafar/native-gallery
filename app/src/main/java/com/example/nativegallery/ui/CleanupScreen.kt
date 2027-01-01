@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail
import java.util.Locale

internal enum class CleanupSectionTab(val label: String) {
    Overview("Overview"),
    Duplicates("Duplicates"),
    LargeFiles("Large files"),
    Videos("Videos")
}

@Composable
internal fun GalleryCleanupScreen(
    mediaItems: List<MediaItem>,
    maxContentWidth: Dp = Dp.Unspecified,
    onBack: () -> Unit,
    onTrashMedia: (List<MediaItem>) -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect) -> Unit
) {
    var deepCleanup by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()
    BackHandler(enabled = deepCleanup) { deepCleanup = false }
    AnimatedContent(
        targetState = deepCleanup,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        transitionSpec = {
            val direction = if (targetState) 1 else -1
            (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { direction * it / 10 }) togetherWith
                (fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { -direction * it / 14 })
        },
        label = "deep cleanup navigation"
    ) { deep ->
        pages.SaveableStateProvider(deep) {
            if (deep) DeepCleanupScreen(maxContentWidth, onBack = { deepCleanup = false })
            else MediaCleanupScreen(mediaItems, maxContentWidth, onBack, onTrashMedia, onOpenMedia,
                onDeepCleanup = { deepCleanup = true })
        }
    }
}

@Composable
private fun MediaCleanupScreen(
    mediaItems: List<MediaItem>,
    maxContentWidth: Dp,
    onBack: () -> Unit,
    onTrashMedia: (List<MediaItem>) -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect) -> Unit,
    onDeepCleanup: () -> Unit
) {
    var activeTab by rememberSaveable { mutableStateOf(CleanupSectionTab.Overview) }
    var selectedIds by rememberSaveable { mutableStateOf(setOf<String>()) }

    val duplicateGroups = remember(mediaItems) { potentialDuplicateGroups(mediaItems) }
    val duplicateExtrasBytes = remember(duplicateGroups) {
        duplicateGroups.sumOf { group -> group.drop(1).sumOf { it.fileSizeBytes ?: 0L } }
    }
    val largeMedia = remember(mediaItems) {
        mediaItems
            .filter { (it.fileSizeBytes ?: 0L) >= LargeMediaThresholdBytes }
            .sortedByDescending { it.fileSizeBytes ?: 0L }
            .take(80)
    }
    val largeVideos = remember(mediaItems) {
        mediaItems
            .filter { it.isVideo && (it.fileSizeBytes ?: 0L) > 0L }
            .sortedByDescending { it.fileSizeBytes ?: 0L }
            .take(80)
    }
    val totalLibraryBytes = remember(mediaItems) {
        mediaItems.sumOf { it.fileSizeBytes ?: 0L }
    }
    val byId = remember(mediaItems) { mediaItems.associateBy { it.id } }
    val selectedItems = remember(selectedIds, byId) { selectedIds.mapNotNull(byId::get) }
    val selectedBytes = remember(selectedItems) { selectedItems.sumOf { it.fileSizeBytes ?: 0L } }

    fun toggleSelect(item: MediaItem) {
        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("cleanup-screen")
    ) {
        val horizontalPadding = if (
            maxContentWidth != Dp.Unspecified && maxWidth > maxContentWidth
        ) {
            (maxWidth - maxContentWidth) / 2 + 18.dp
        } else {
            18.dp
        }

        Column(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .padding(top = 48.dp)
            ) {
                GalleryScreenHeader(
                    title = "Cleanup",
                    subtitle = "Organized storage review before moving items to Trash",
                    onBack = onBack,
                    trailingContent = {
                        TextButton(onClick = onDeepCleanup) { Text("Deep cleanup") }
                        if (selectedIds.isNotEmpty()) {
                            TextButton(onClick = { selectedIds = emptySet() }) {
                                Text("Clear (${selectedIds.size})")
                            }
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CleanupSectionTab.entries.forEach { tab ->
                        val count = when (tab) {
                            CleanupSectionTab.Overview -> null
                            CleanupSectionTab.Duplicates -> duplicateGroups.size
                            CleanupSectionTab.LargeFiles -> largeMedia.size
                            CleanupSectionTab.Videos -> largeVideos.size
                        }
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = {
                                Text(if (count != null) "${tab.label} ($count)" else tab.label)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            AnimatedContent(
                targetState = activeTab,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds(),
                transitionSpec = {
                    val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                    (fadeIn(tween(180, 20)) + slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { direction * it / 16 }) togetherWith
                        (fadeOut(tween(120)) + slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -direction * it / 20 })
                },
                label = "cleanup-tab-content"
            ) { tab ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizontalPadding,
                        top = 6.dp,
                        end = horizontalPadding,
                        bottom = if (selectedItems.isNotEmpty()) 96.dp else 40.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (tab == CleanupSectionTab.Overview) {
                        item(key = "cleanup_overview_banner") {
                            CleanupOverviewBanner(
                                totalLibraryBytes = totalLibraryBytes,
                                duplicateGroupsCount = duplicateGroups.size,
                                duplicateExtrasBytes = duplicateExtrasBytes,
                                largeCount = largeMedia.size,
                                videoCount = largeVideos.size,
                                onSelectTab = { activeTab = it },
                                onTrashAllExtras = {
                                    val extras = duplicateGroups.flatMap { group -> group.drop(1) }
                                    if (extras.isNotEmpty()) onTrashMedia(extras)
                                }
                            )
                        }
                    }

                    if (tab == CleanupSectionTab.Overview || tab == CleanupSectionTab.Duplicates) {
                        item(key = "duplicates_title") {
                            CleanupSectionHeader(
                                title = "Potential duplicates",
                                detail = if (duplicateGroups.isEmpty()) "No exact metadata matches" else "${duplicateGroups.size} groups · Save ${cleanupFileSize(duplicateExtrasBytes)}"
                            )
                        }
                        if (duplicateGroups.isEmpty()) {
                            item(key = "duplicates_empty") {
                                CleanupEmptyCard("Your library does not have exact-size duplicate candidates.")
                            }
                        } else {
                            val shownGroups = if (tab == CleanupSectionTab.Overview) duplicateGroups.take(4) else duplicateGroups
                            items(items = shownGroups, key = { group -> "duplicate-${group.first().id}" }) { group ->
                                DuplicateCleanupCard(
                                    group = group,
                                    onOpenMedia = { mediaItem, bounds -> onOpenMedia(mediaItem, group, bounds) },
                                    onTrashMedia = onTrashMedia
                                )
                            }
                            if (tab == CleanupSectionTab.Overview && duplicateGroups.size > 4) {
                                item(key = "duplicates_more") {
                                    TextButton(onClick = { activeTab = CleanupSectionTab.Duplicates }) {
                                        Text("View all ${duplicateGroups.size} duplicate groups")
                                    }
                                }
                            }
                        }
                    }

                    if (tab == CleanupSectionTab.Overview || tab == CleanupSectionTab.LargeFiles) {
                        item(key = "large_title") {
                            CleanupSectionHeader(
                                title = "Large files",
                                detail = if (largeMedia.isEmpty()) "Nothing over 25 MB" else "${largeMedia.size} items · ${cleanupFileSize(largeMedia.sumOf { it.fileSizeBytes ?: 0L })}"
                            )
                        }
                        if (largeMedia.isEmpty()) {
                            item(key = "large_empty") {
                                CleanupEmptyCard("No photos or videos larger than 25 MB were found.")
                            }
                        } else {
                            val shownLarge = if (tab == CleanupSectionTab.Overview) largeMedia.take(6) else largeMedia
                            items(items = shownLarge, key = { mediaItem -> "large-${mediaItem.id}" }) { mediaItem ->
                                LargeCleanupCard(
                                    mediaItem = mediaItem,
                                    selected = mediaItem.id in selectedIds,
                                    onToggleSelect = { toggleSelect(mediaItem) },
                                    onOpenMedia = { bounds -> onOpenMedia(mediaItem, shownLarge, bounds) },
                                    onTrash = { onTrashMedia(listOf(mediaItem)) }
                                )
                            }
                            if (tab == CleanupSectionTab.Overview && largeMedia.size > 6) {
                                item(key = "large_more") {
                                    TextButton(onClick = { activeTab = CleanupSectionTab.LargeFiles }) {
                                        Text("View all ${largeMedia.size} large files")
                                    }
                                }
                            }
                        }
                    }

                    if (tab == CleanupSectionTab.Videos) {
                        item(key = "videos_title") {
                            CleanupSectionHeader(
                                title = "Largest videos",
                                detail = if (largeVideos.isEmpty()) "No videos found" else "${largeVideos.size} clips · ${cleanupFileSize(largeVideos.sumOf { it.fileSizeBytes ?: 0L })}"
                            )
                        }
                        if (largeVideos.isEmpty()) {
                            item(key = "videos_empty") {
                                CleanupEmptyCard("No video files were found in your visible gallery.")
                            }
                        } else {
                            items(items = largeVideos, key = { mediaItem -> "video-${mediaItem.id}" }) { mediaItem ->
                                LargeCleanupCard(
                                    mediaItem = mediaItem,
                                    selected = mediaItem.id in selectedIds,
                                    onToggleSelect = { toggleSelect(mediaItem) },
                                    onOpenMedia = { bounds -> onOpenMedia(mediaItem, largeVideos, bounds) },
                                    onTrash = { onTrashMedia(listOf(mediaItem)) }
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = selectedItems.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${selectedItems.size} selected",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Free ${cleanupFileSize(selectedBytes)} in Trash",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = {
                                val batch = selectedItems.toList()
                                selectedIds = emptySet()
                                onTrashMedia(batch)
                            }
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Trash selected")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanupOverviewBanner(
    totalLibraryBytes: Long,
    duplicateGroupsCount: Int,
    duplicateExtrasBytes: Long,
    largeCount: Int,
    videoCount: Int,
    onSelectTab: (CleanupSectionTab) -> Unit,
    onTrashAllExtras: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (duplicateExtrasBytes > 0L) "Save up to ${cleanupFileSize(duplicateExtrasBytes)}"
                        else "Library organized",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Visible gallery uses ${cleanupFileSize(totalLibraryBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CleanupStatTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.FileCopy,
                    label = "Duplicates",
                    value = "$duplicateGroupsCount",
                    onClick = { onSelectTab(CleanupSectionTab.Duplicates) }
                )
                CleanupStatTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.PhotoSizeSelectLarge,
                    label = ">25 MB",
                    value = "$largeCount",
                    onClick = { onSelectTab(CleanupSectionTab.LargeFiles) }
                )
                CleanupStatTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.Videocam,
                    label = "Videos",
                    value = "$videoCount",
                    onClick = { onSelectTab(CleanupSectionTab.Videos) }
                )
            }
            if (duplicateGroupsCount > 0 && duplicateExtrasBytes > 0L) {
                Button(
                    onClick = onTrashAllExtras,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Trash all extra duplicates (${cleanupFileSize(duplicateExtrasBytes)})")
                }
            }
        }
    }
}

@Composable
private fun CleanupStatTile(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun CleanupSectionHeader(title: String, detail: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(text = detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CleanupEmptyCard(message: String) {
    Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(20.dp)) {
        Text(
            text = message,
            modifier = Modifier.padding(18.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DuplicateCleanupCard(
    group: List<MediaItem>,
    onOpenMedia: (MediaItem, Rect) -> Unit,
    onTrashMedia: (List<MediaItem>) -> Unit
) {
    var keepMediaId by remember(group.map { it.id }) { mutableStateOf(group.first().id) }
    val extras = group.filterNot { it.id == keepMediaId }
    val savingsBytes = extras.sumOf { it.fileSizeBytes ?: 0L }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${group.size} matching items",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        "Save ${cleanupFileSize(savingsBytes)}",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Text(
                text = "Tap a preview to compare, or choose which copy to keep.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(group, key = { "cleanup-preview-${it.id}" }) { mediaItem ->
                    val kept = mediaItem.id == keepMediaId
                    Column(
                        modifier = Modifier.width(104.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        MediaThumbnail(
                            mediaItem = mediaItem,
                            modifier = Modifier.size(96.dp),
                            cornerRadius = 14.dp,
                            selected = kept,
                            onClickWithBounds = { bounds -> onOpenMedia(mediaItem, bounds) }
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { keepMediaId = mediaItem.id }
                                .padding(end = 6.dp)
                        ) {
                            RadioButton(
                                selected = kept,
                                onClick = { keepMediaId = mediaItem.id }
                            )
                            Text(if (kept) "Keep" else "Extra", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${cleanupFileSize(group.sumOf { it.fileSizeBytes ?: 0L })} total · ${group.firstOrNull()?.dateLabel.orEmpty()}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(
                    enabled = extras.isNotEmpty(),
                    onClick = { onTrashMedia(extras) }
                ) {
                    Text("Trash ${extras.size}")
                }
            }
        }
    }
}

@Composable
private fun LargeCleanupCard(
    mediaItem: MediaItem,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onOpenMedia: (Rect) -> Unit,
    onTrash: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelect() }
            )
            MediaThumbnail(
                mediaItem = mediaItem,
                modifier = Modifier.size(68.dp),
                cornerRadius = 14.dp,
                onClickWithBounds = onOpenMedia
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = mediaItem.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val kind = if (mediaItem.isVideo) "Video" else "Photo"
                val dims = if (mediaItem.width != null && mediaItem.height != null) {
                    " · ${mediaItem.width}×${mediaItem.height}"
                } else ""
                Text(
                    text = "${cleanupFileSize(mediaItem.fileSizeBytes ?: 0L)} · $kind$dims",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onTrash) { Text("Trash") }
        }
    }
}

private data class DuplicateMediaSignature(
    val size: Long,
    val width: Int?,
    val height: Int?,
    val durationMillis: Long?,
    val mimeType: String?,
    val isVideo: Boolean
)

internal fun potentialDuplicateGroups(mediaItems: List<MediaItem>): List<List<MediaItem>> {
    return mediaItems
        .filter { (it.fileSizeBytes ?: 0L) > 0L }
        .groupBy { mediaItem ->
            DuplicateMediaSignature(
                size = mediaItem.fileSizeBytes ?: 0L,
                width = mediaItem.width,
                height = mediaItem.height,
                durationMillis = mediaItem.durationMillis,
                mimeType = mediaItem.mimeType,
                isVideo = mediaItem.isVideo
            )
        }
        .values
        .filter { it.size > 1 }
        .sortedByDescending { group -> group.drop(1).sumOf { it.fileSizeBytes ?: 0L } }
}

internal fun cleanupFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kilobytes = bytes / 1024.0
    if (kilobytes < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kilobytes)
    val megabytes = kilobytes / 1024.0
    if (megabytes < 1024.0) return String.format(Locale.getDefault(), "%.1f MB", megabytes)
    return String.format(Locale.getDefault(), "%.1f GB", megabytes / 1024.0)
}

private const val LargeMediaThresholdBytes = 25L * 1024L * 1024L
