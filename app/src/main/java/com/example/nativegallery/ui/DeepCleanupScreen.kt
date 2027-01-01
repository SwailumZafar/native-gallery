package com.example.nativegallery.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.CleanupDocument
import com.example.nativegallery.data.CleanupScan
import com.example.nativegallery.data.DeepCleanupFiles
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.ThumbnailDiskCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CleanupSource(val tree: Uri? = null, val files: List<Uri> = emptyList())

internal enum class DeepCleanupFilter(val label: String) {
    All("All files"), Large("Large files"), Installers("Installers"), Archives("Archives"),
    Documents("Documents"), Audio("Audio"), Media("Photos & videos"), Empty("Empty files");

    fun matches(file: CleanupDocument): Boolean {
        val extension = file.name.substringAfterLast('.', "").lowercase()
        return when (this) {
            All -> true
            Large -> (file.bytes ?: 0L) >= 50L * 1024 * 1024
            Installers -> file.mimeType == "application/vnd.android.package-archive" || extension in installerExtensions
            Archives -> extension in archiveExtensions || file.mimeType == "application/zip"
            Documents -> extension in documentExtensions || file.mimeType.startsWith("text/") || file.mimeType == "application/pdf"
            Audio -> file.mimeType.startsWith("audio/")
            Media -> file.mimeType.startsWith("image/") || file.mimeType.startsWith("video/")
            Empty -> file.bytes == 0L
        }
    }

    private companion object {
        val installerExtensions = setOf("apk", "apks", "xapk", "aab")
        val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
        val documentExtensions = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "rtf", "txt", "csv", "epub")
    }
}

@Composable
internal fun DeepCleanupScreen(maxContentWidth: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { DeepCleanupFiles(context.contentResolver) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var source by remember { mutableStateOf<CleanupSource?>(null) }
    var scan by remember { mutableStateOf<CleanupScan?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(DeepCleanupFilter.All) }
    var selected by remember { mutableStateOf(setOf<Uri>()) }
    var confirming by remember { mutableStateOf<List<CleanupDocument>?>(null) }
    var confirmCache by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableStateOf(0L) }

    val openFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) source = CleanupSource(tree = uri)
    }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) source = CleanupSource(files = uris)
    }
    LaunchedEffect(source) {
        val chosen = source ?: return@LaunchedEffect
        scanning = true
        selected = emptySet()
        scan = null
        filter = DeepCleanupFilter.All
        try {
            scan = repository.scan(chosen.tree, chosen.files)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            scan = CleanupScan(emptyList(), inaccessible = 1)
        } finally {
            scanning = false
        }
    }
    LaunchedEffect(context) { cacheBytes = withContext(Dispatchers.IO) { ThumbnailDiskCache.totalCacheBytes(context) } }
    BackHandler(enabled = deleting) { /* Let the confirmed file operation finish before leaving. */ }

    fun openStorageManager() {
        try {
            context.startActivity(Intent(StorageManager.ACTION_MANAGE_STORAGE))
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                scope.launch { snackbar.showSnackbar("Storage settings are unavailable on this device.") }
            }
        }
    }

    val files = scan?.files.orEmpty()
    val filtered = remember(files, filter) { files.filter(filter::matches) }
    val selectedFiles = remember(files, selected) { files.filter { it.uri in selected } }
    val selectedBytes = remember(selectedFiles) { selectedFiles.sumOf { it.bytes ?: 0L } }
    val busy = scanning || deleting

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("deep-cleanup-screen"),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = maxContentWidth).fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GalleryScreenHeader("Deep cleanup", onBack = { if (!deleting) onBack() },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item("file-access") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Review files", style = MaterialTheme.typography.titleMedium)
                            Text("Pick a folder to scan or select individual files, including downloads and documents.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { openFolder.launch(null) }, enabled = !busy) {
                                    Icon(Icons.Filled.FolderOpen, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scan folder")
                                }
                                TextButton(onClick = { openFiles.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Pick files") }
                            }
                        }
                    }
                }
                item("device-storage") {
                    CleanupStorageAction(Icons.Filled.Storage, "Device storage", "Manage apps and storage in Android",
                        enabled = !busy, onClick = ::openStorageManager)
                }
                item("gallery-cache") {
                    CleanupStorageAction(Icons.Filled.InsertDriveFile, "Gallery thumbnail cache", cleanupFileSize(cacheBytes),
                        enabled = !busy && cacheBytes > 0L, onClick = { confirmCache = true })
                }
                if (scanning) item("scanning") {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text("Scanning files…", style = MaterialTheme.typography.bodySmall)
                }
                scan?.let { result ->
                    item("scan-result") {
                        Text("${result.files.size} files found", style = MaterialTheme.typography.titleMedium)
                        if (result.inaccessible > 0) {
                            Text("Some files or folders could not be read.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (files.isNotEmpty()) item("file-filters") {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DeepCleanupFilter.entries.forEach { option ->
                                FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option.label) })
                            }
                        }
                    }
                    if (filtered.isEmpty()) item("no-files") {
                        Text("No files in this view", Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(filtered, key = { it.uri.toString() }) { file ->
                        CleanupFileRow(file, file.uri in selected, enabled = !deleting,
                            modifier = Modifier.animateItem(fadeInSpec = tween(160), fadeOutSpec = tween(130))) {
                            selected = if (file.uri in selected) selected - file.uri else selected + file.uri
                        }
                    }
                }
            }
            AnimatedVisibility(selectedFiles.isNotEmpty(), enter = fadeIn(tween(160))) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${selectedFiles.size} selected", fontWeight = FontWeight.SemiBold)
                            if (selectedBytes > 0) Text(cleanupFileSize(selectedBytes), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { selected = emptySet() }, enabled = !deleting) { Text("Clear") }
                        Button(onClick = { confirming = selectedFiles }, enabled = !deleting) {
                            Text(if (deleting) "Deleting…" else "Review deletion")
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    confirming?.let { targets ->
        AlertDialog(onDismissRequest = { confirming = null }, title = { Text("Permanently delete selected files?") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Delete ${targets.size} selected ${if (targets.size == 1) "file" else "files"}. These files skip Recently deleted.")
                targets.take(4).forEach { Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (targets.size > 4) Text("And ${targets.size - 4} more")
            }
        }, confirmButton = {
            TextButton(onClick = {
                confirming = null
                deleting = true
                scope.launch {
                    try {
                        val outcome = repository.remove(targets)
                        scan = scan?.copy(files = files.filterNot { it.uri in outcome.removed })
                        selected = selected - outcome.removed
                        val message = if (outcome.failed == 0) "Deleted ${outcome.removed.size} files"
                            else "Deleted ${outcome.removed.size} files. ${outcome.failed} could not be removed."
                        scope.launch { snackbar.showSnackbar(message) }
                    } finally {
                        deleting = false
                    }
                }
            }) { Text("Delete permanently", color = MaterialTheme.colorScheme.error) }
        }, dismissButton = { TextButton({ confirming = null }) { Text("Cancel") } })
    }
    if (confirmCache) AlertDialog(onDismissRequest = { confirmCache = false }, title = { Text("Clear thumbnail cache?") },
        text = { Text("Gallery will regenerate previews as you browse.") }, confirmButton = {
            TextButton(onClick = {
                confirmCache = false
                scope.launch {
                    withContext(Dispatchers.IO) { ThumbnailDiskCache.clearAll(context) }
                    cacheBytes = withContext(Dispatchers.IO) { ThumbnailDiskCache.totalCacheBytes(context) }
                    snackbar.showSnackbar("Thumbnail cache cleared")
                }
            }) { Text("Clear cache") }
        }, dismissButton = { TextButton({ confirmCache = false }) { Text("Cancel") } })
}

@Composable
private fun CleanupStorageAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        ListItem(headlineContent = { Text(title) }, supportingContent = { Text(description) },
            leadingContent = { Icon(icon, null) }, colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent))
    }
}

@Composable
private fun CleanupFileRow(file: CleanupDocument, selected: Boolean, enabled: Boolean, modifier: Modifier, toggle: () -> Unit) {
    val selectionEnabled = enabled && file.canDelete
    val info = listOfNotNull(file.folder.takeIf(String::isNotBlank), file.bytes?.let(::cleanupFileSize),
        if (file.canDelete) null else "Read only").joinToString(" · ")
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        ListItem(
            modifier = Modifier.toggleable(selected, enabled = selectionEnabled, role = Role.Checkbox, onValueChange = { toggle() }),
            headlineContent = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = { if (info.isNotBlank()) Text(info, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            trailingContent = { Checkbox(selected, onCheckedChange = null, enabled = selectionEnabled) },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
        )
    }
}
