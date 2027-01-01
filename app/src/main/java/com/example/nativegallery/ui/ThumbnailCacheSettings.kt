package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.ThumbnailDiskCache
import com.example.nativegallery.ui.components.prefetchMediaThumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ThumbnailCacheSettings(media: List<MediaItem>) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<Long?>(null) }
    var cacheJob by remember { mutableStateOf<Job?>(null) }
    var processed by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val preloading = cacheJob != null

    suspend fun refreshSize() {
        bytes = withContext(Dispatchers.IO) { ThumbnailDiskCache.totalCacheBytes(context) }
    }

    LaunchedEffect(context) { refreshSize() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Thumbnail cache", fontWeight = FontWeight.SemiBold)
            Text(bytes?.let { "${cleanupFileSize(it)} stored on this device" } ?: "Measuring thumbnail cache…",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(enabled = !preloading && !clearing && (bytes ?: 0L) > 0L, onClick = {
            clearing = true
            status = null
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { ThumbnailDiskCache.clearAll(context) }
                    refreshSize()
                } finally {
                    clearing = false
                }
            }
        }) { Text("Clear") }
    }
    Text("Keep a private copy of gallery previews for faster reopening. Preloading uses up to 512 MB for regular thumbnails.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AnimatedVisibility(preloading || status != null) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (preloading) {
                LinearProgressIndicator(progress = { (processed.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                Text("$processed of $total items processed", style = MaterialTheme.typography.bodySmall)
            } else {
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
    TextButton(enabled = !clearing && (preloading || media.isNotEmpty()), onClick = {
        if (preloading) {
            cacheJob?.cancel()
            status = "Preloading stopped"
            scope.launch { refreshSize() }
        } else {
            processed = 0
            total = media.size
            status = null
            cacheJob = scope.launch {
                try {
                    val eligible = withContext(Dispatchers.Default) {
                        media.asReversed().filter {
                            val uri = it.contentUri
                            uri != null && uri.authority?.endsWith(".vault") != true
                        }
                    }
                    total = eligible.size
                    for (batch in eligible.chunked(24)) {
                        prefetchMediaThumbnails(context, batch, listOf(384), persistMemoryHits = true)
                        ThumbnailDiskCache.awaitPendingWrites()
                        processed += batch.size
                    }
                    refreshSize()
                    status = if (total > 0) "Thumbnail preloading finished" else "No eligible media to preload"
                } finally {
                    cacheJob = null
                }
            }
        }
    }) { Text(if (preloading) "Stop preloading" else "Preload thumbnails") }
}
