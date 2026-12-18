package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.example.nativegallery.model.Album
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.ResourceImage
import com.example.nativegallery.ui.components.bouncyClickable

@Composable
fun HiddenItemsScreen(
    albums: List<Album>,
    hiddenStates: SnapshotStateMap<String, Boolean>,
    hiddenAlbumCount: Int,
    hiddenItemCount: Int,
    onBack: () -> Unit,
    onHiddenChange: (Album, Boolean) -> Unit,
    contentPadding: PaddingValues
) {
    // Keep each row stationary while the user toggles switches in this session; hidden albums
    // sort to the top when reopening Hidden albums.
    val initialHiddenAlbumIds = remember {
        albums.mapNotNull { album ->
            album.id.takeIf { hiddenStates[album.id] == true }
        }.toSet()
    }
    val orderedAlbums = remember(albums, initialHiddenAlbumIds) {
        orderAlbumsForHiddenItems(albums, initialHiddenAlbumIds)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = 18.dp,
            top = 48.dp,
            end = 18.dp,
            bottom = contentPadding.calculateBottomPadding() + 34.dp
        )
    ) {
        item(key = "hidden-header", contentType = "hidden-header") {
            HiddenAlbumsHeader(
                hiddenAlbumCount = hiddenAlbumCount,
                onBack = onBack
            )
            Spacer(Modifier.height(26.dp))
            HiddenAlbumsSummary(
                hiddenAlbumCount = hiddenAlbumCount,
                hiddenItemCount = hiddenItemCount
            )
            Spacer(Modifier.height(22.dp))
            Text(
                text = "Albums",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(12.dp))
        }

        if (orderedAlbums.isEmpty()) {
            item(key = "hidden-empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 1.dp
                ) {
                    Text(
                        text = "No albums are available to hide.",
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            itemsIndexed(orderedAlbums, key = { _, album -> album.id }, contentType = { _, _ -> "hidden-album" }) { index, album ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(
                        topStart = if (index == 0) 26.dp else 0.dp, topEnd = if (index == 0) 26.dp else 0.dp,
                        bottomStart = if (index == orderedAlbums.lastIndex) 26.dp else 0.dp,
                        bottomEnd = if (index == orderedAlbums.lastIndex) 26.dp else 0.dp
                    )
                ) {
                    HiddenAlbumRow(album, hiddenStates[album.id] == true, { checked -> onHiddenChange(album, checked) })
                }
            }
        }
        item(key = "hidden-footer") {
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Your albums stay on this device. Use Locked media to protect photos and videos with a PIN.",
                modifier = Modifier.padding(horizontal = 14.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HiddenAlbumsHeader(
    hiddenAlbumCount: Int,
    onBack: () -> Unit
) {
    GalleryScreenHeader(
        title = "Hidden albums",
        onBack = onBack,
        trailingContent = {
            Surface(
                modifier = Modifier.width(104.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Crossfade(hiddenAlbumCount, animationSpec = tween(200), label = "hidden count") { count -> Text(
                    text = hiddenAlbumsBadgeLabel(count),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                ) }
            }
        }
    )
}

@Composable
private fun HiddenAlbumsSummary(
    hiddenAlbumCount: Int,
    hiddenItemCount: Int
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        shape = RoundedCornerShape(26.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Crossfade(hiddenAlbumCount to hiddenItemCount, animationSpec = tween(220), label = "hidden summary") { (albums, items) -> Text(
                    text = hiddenAlbumsSummary(albums, items),
                    minLines = 2,
                    maxLines = 2,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                ) }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Turn on a switch to hide an album from Photos and Albums.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HiddenAlbumRow(
    album: Album,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val toggle: (Boolean) -> Unit = { next ->
        if (next != checked) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCheckedChange(next)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .bouncyClickable(pressedScale = 1f) { toggle(!checked) }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResourceImage(
            imageRes = album.coverRes,
            imageUri = album.coverUri,
            contentDescription = album.name,
            modifier = Modifier.size(64.dp),
            cornerRadius = 12.dp
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 20.dp)
        ) {
            Text(
                text = album.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Crossfade(checked, modifier = Modifier.fillMaxWidth().height(24.dp), animationSpec = tween(200), label = "hidden row status") { hidden -> Text(
                    text = hiddenAlbumRowLabel(album.itemCount, hidden),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ) }
        }
        Switch(
            checked = checked,
            onCheckedChange = toggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.surface,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.surface,
                uncheckedTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            )
        )
    }
}

internal fun hiddenAlbumsSummary(hiddenAlbumCount: Int, hiddenItemCount: Int): String {
    if (hiddenAlbumCount <= 0) return "Hidden: None"
    val albumNoun = if (hiddenAlbumCount == 1) "album" else "albums"
    val itemNoun = if (hiddenItemCount == 1) "item" else "items"
    return "Hidden: %1$,d $albumNoun · %2$,d $itemNoun".format(
        hiddenAlbumCount,
        hiddenItemCount
    )
}

internal fun hiddenAlbumsBadgeLabel(hiddenAlbumCount: Int): String {
    return "Hidden: %1$,d".format(hiddenAlbumCount.coerceAtLeast(0))
}

internal fun hiddenAlbumRowLabel(itemCount: Int, checked: Boolean): String {
    val itemLabel = if (itemCount == 1) "1 item" else "%1$,d items".format(itemCount)
    return if (checked) "Hidden · $itemLabel" else itemLabel
}

internal fun orderAlbumsForHiddenItems(
    albums: List<Album>,
    hiddenAlbumIds: Set<String>
): List<Album> {
    val hiddenAlbums = albums.filter { it.id in hiddenAlbumIds }
    val visibleAlbums = albums.filterNot { it.id in hiddenAlbumIds }
    return hiddenAlbums + visibleAlbums
}
