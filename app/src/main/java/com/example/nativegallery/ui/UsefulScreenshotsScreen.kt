@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.nativegallery.data.PhotoAnalysisWork
import com.example.nativegallery.data.ScreenshotCategory
import com.example.nativegallery.data.ScreenshotEntry
import com.example.nativegallery.data.screenshotDate
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.SearchPill
import com.example.nativegallery.ui.components.PremiumOverflowButton
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun UsefulScreenshotsScreen(media: List<MediaItem>, onBack: () -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect) -> Unit, model: ScreenshotsViewModel = viewModel(),
    viewerOpen: Boolean = false) {
    val state by model.uiState.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(media, lifecycle, viewerOpen) {
        if (!viewerOpen && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) model.updateLibrary(media) else model.suspendWork()
    }
    DisposableEffect(Unit) { onDispose { model.suspendWork(); PhotoAnalysisWork.setDocumentsScrolling(false) } }
    val positions = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("Browse") }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var optionsExpanded by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<ScreenshotEntry>>(emptyList()) }
    LaunchedEffect(state.entries, query, filter) {
        if (query.isNotBlank()) delay(100)
        entries = withContext(Dispatchers.Default) { screenshotShelfEntries(state.entries, filter, query) }
    }
    val viewerItems = remember(entries) { entries.map { it.media } }
    val sections = remember(entries, filter) {
        entries.groupBy { if (filter == "Browse") it.media.dateLabel.ifBlank { "Saved screenshots" }
            else if (it.pinned && filter != "Done") "Pinned" else it.displayCategory.label }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 840.dp).fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GalleryScreenHeader("Useful screenshots", onBack,
                subtitle = "${state.total} screenshots · ${state.checked} searchable",
                trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(if (state.scanning) model::stopScan else model::startScan,
                        Modifier.semantics { contentDescription = if (state.scanning) "Pause screenshot scan" else "Scan screenshots" }) {
                        Text(if (state.scanning) "Pause" else "Scan")
                    }
                    Box {
                        PremiumOverflowButton(optionsExpanded, { optionsExpanded = !optionsExpanded }, "Screenshot options", buttonSize = 36.dp)
                        PremiumDropdownMenu(optionsExpanded, { optionsExpanded = false }) {
                            PremiumDropdownMenuItem({ Text("Clear scanned text") }, { optionsExpanded = false; model.clearText() },
                                enabled = state.entries.any { it.indexed })
                        }
                    }
                } })
            SearchPill(Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                "Search screenshots and scanned text", query, onQueryChange = { query = it })
            if (state.scanning) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(progress = { if (state.total > 0) state.checked.toFloat() / state.total else 0f },
                        modifier = Modifier.weight(1f))
                    Text("${state.checked} / ${state.total}", style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (option in listOf("Browse", "All", "Pinned", "Upcoming") + ScreenshotCategory.entries.map { it.label } + "Done") {
                    FilterChip(filter == option, { filter = option }, {
                        Text(when (option) { "Browse" -> "All screenshots"; "All" -> "Useful"; else -> option })
                    })
                }
            }
            state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
            positions.SaveableStateProvider(filter) {
                val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    androidx.compose.foundation.lazy.grid.GridCells.Adaptive(150.dp),
                    Modifier.weight(1f).testTag("screenshot-grid"), state = grid,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (entries.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        FeatureEmptyState(if (query.isNotBlank()) "No matching screenshots" else "Nothing here yet",
                            if (query.isNotBlank()) "Try a name, a phrase from the image, or a category."
                            else if (filter == "Upcoming") "Set a follow-up date in Details to keep tickets and plans here."
                            else if (filter == "All") "Scan to find tickets, receipts and plans, or pin a screenshot from its details."
                            else "Your screenshots stay in All screenshots. Scan them to make their text searchable.")
                    }
                    for ((name, members) in sections) {
                        item(key = "heading-$name", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Text("$name · ${members.size}", Modifier.padding(top = 8.dp),
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        items(members, key = { it.media.id }) { entry ->
                            Surface(Modifier.testTag("screenshot-card-${entry.media.id}").animateItem(fadeInSpec = androidx.compose.animation.core.tween(160),
                                placementSpec = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 400f)),
                                shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column {
                                    Box {
                                        MediaThumbnail(entry.media, Modifier.fillMaxWidth().aspectRatio(1f), cornerRadius = 12.dp,
                                            onClickWithBounds = { bounds -> onOpenMedia(entry.media, viewerItems, bounds) })
                                        if (entry.pinned) Surface(Modifier.padding(6.dp).align(Alignment.TopEnd),
                                            shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                            Icon(Icons.Filled.PushPin, "Pinned", Modifier.padding(5.dp).size(14.dp),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        }
                                    }
                                    Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(entry.text.lineSequence().firstOrNull { it.isNotBlank() } ?: entry.media.title,
                                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(entry.followUp?.let { date ->
                                            if (date.isBefore(LocalDate.now())) "Overdue · ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
                                            else "Follow-up ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
                                        } ?: if (entry.indexed || entry.manualCategory != null) entry.displayCategory.label else "Ready to scan",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (entry.followUp != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        TextButton({ detailId = entry.media.id }, Modifier.heightIn(min = 36.dp),
                                            contentPadding = PaddingValues(0.dp)) { Text("Details") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    state.entries.firstOrNull { it.media.id == detailId }?.let { entry ->
        ScreenshotDetails(entry, { detailId = null }, { transform -> model.change(entry.media.id, transform) },
            { item, bounds -> detailId = null; onOpenMedia(item, viewerItems, bounds) })
    }
}

@Composable
private fun ScreenshotDetails(entry: ScreenshotEntry, onDismiss: () -> Unit, onChange: ((ScreenshotEntry) -> ScreenshotEntry) -> Unit,
    onOpen: (MediaItem, Rect) -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val suggested = remember(entry.text) { screenshotDate(entry.text) }
    fun chooseDate() {
        val initial = entry.followUp ?: suggested ?: LocalDate.now().plusDays(1)
        DatePickerDialog(context, { _, year, month, day -> onChange { it.copy(followUp = LocalDate.of(year, month + 1, day)) } },
            initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }
    AnimatedFeatureDialog(onDismiss) { close ->
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GalleryScreenHeader(entry.displayCategory.label, close, subtitle = entry.media.title,
                trailingContent = { TextButton({ onChange { it.copy(pinned = !it.pinned) } }) { Text(if (entry.pinned) "Unpin" else "Pin") } })
            MediaThumbnail(entry.media, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 300.dp).padding(horizontal = 16.dp), cornerRadius = 18.dp,
                onClickWithBounds = { onOpen(entry.media, it) })
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(entry.manualCategory == null, { onChange { it.copy(manualCategory = null) } }, { Text("Auto") })
                    for (category in ScreenshotCategory.entries) FilterChip(entry.manualCategory == category,
                        { onChange { it.copy(manualCategory = category) } }, { Text(category.label) })
                }
                Text(entry.followUp?.let { "Follow-up: ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}" }
                    ?: suggested?.let { "Date found: ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}" } ?: "Set a date to find this again when you need it.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(::chooseDate) { Text(if (entry.followUp == null) "Set follow-up" else "Change date") }
                    if (entry.followUp != null) TextButton({ onChange { it.copy(followUp = null) } }) { Text("Clear date") }
                }
                if (entry.followUp != null) TextButton({
                    val begin = entry.followUp.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                        putExtra(CalendarContract.Events.TITLE, "${entry.displayCategory.label} follow-up")
                        putExtra(CalendarContract.Events.DESCRIPTION, "Saved in Photo Lane: ${entry.media.title}")
                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 30 * 60 * 1000L)
                    }
                    if (runCatching { context.startActivity(intent) }.isFailure) message = "No calendar app could be opened. The follow-up is still saved here."
                }) { Text("Add to calendar") }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text(entry.text.ifBlank { "Scan this screenshot to read and search its text." }, style = MaterialTheme.typography.bodyLarge)
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(enabled = entry.text.isNotBlank(), onClick = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Screenshot text", entry.text))
                    message = "Text copied"
                }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy text")
                }
                Button({ onChange { it.copy(done = !it.done) }; close() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                    Icon(if (entry.done) Icons.Filled.Refresh else Icons.Filled.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (entry.done) "Restore to shelf" else "Mark done")
                }
            }
        }
    }
}
