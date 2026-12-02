package com.example.nativegallery.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.SearchPill

internal fun shouldPromptOnLockedMediaEntry(unlocked: Boolean, hasPin: Boolean, biometricAvailable: Boolean,
    requiresRecovery: Boolean, lockoutMillis: Long): Boolean =
    !unlocked && hasPin && biometricAvailable && !requiresRecovery && lockoutMillis <= 0

internal fun buildLockableAlbums(albums: List<Album>, media: List<MediaItem>, lockedIds: Set<String>): List<Album> {
    val counts = media.asSequence().filter { it.id !in lockedIds }.groupingBy { it.albumId }.eachCount()
    return albums.filterNot { it.isAllPhotos || it.isSmart }.distinctBy { it.id }
        .map { it.copy(itemCount = counts[it.id] ?: 0) }.sortedBy { it.name.lowercase(java.util.Locale.getDefault()) }
}

@Composable
internal fun LockedAlbumPicker(albums: List<Album>, onDismiss: () -> Unit, onLock: (List<Album>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingAlbums by remember { mutableStateOf<List<Album>?>(null) }
    val available = remember(albums) { albums.filter { it.itemCount > 0 }.mapTo(hashSetOf()) { it.id } }
    LaunchedEffect(available) { selected = selected.intersect(available) }
    val filtered = remember(albums, query) { albums.filter { it.name.contains(query.trim(), ignoreCase = true) } }
    val chosen = remember(albums, selected) { albums.filter { it.id in selected && it.itemCount > 0 } }
    val count = chosen.sumOf { it.itemCount }
    AnimatedFeatureDialog(onDismiss = {
        onDismiss()
        pendingAlbums?.let(onLock)
    }) { close ->
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GalleryScreenHeader("Lock albums", close)
            Text("Choose albums by name. All current photos and videos in your selection will be locked.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SearchPill(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Find an album", query, onQueryChange = { query = it })
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { album ->
                    val checked = album.id in selected
                    val enabled = album.itemCount > 0
                    Surface(shape = RoundedCornerShape(22.dp),
                        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                            selected = if (it) selected + album.id else selected - album.id
                        }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(album.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (enabled) "${album.itemCount} ${if (album.itemCount == 1) "item" else "items"}" else "No unlocked items",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(checked, onCheckedChange = null, enabled = enabled)
                        }
                    }
                }
                if (filtered.isEmpty()) item { Text("No albums found", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Button(enabled = chosen.isNotEmpty(), onClick = { pendingAlbums = chosen; close() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Icon(Icons.Default.Lock, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (count > 0) "Lock $count ${if (count == 1) "item" else "items"}" else "Select albums")
            }
        }
    }
}
