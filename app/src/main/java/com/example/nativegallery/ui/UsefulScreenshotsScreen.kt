@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.PushPin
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
import com.example.nativegallery.data.ScreenshotEntry
import com.example.nativegallery.data.ScreenshotQuickAction
import com.example.nativegallery.data.ScreenshotQuickActionKind
import com.example.nativegallery.data.extractScreenshotActions
import com.example.nativegallery.data.matchingTextSnippet
import com.example.nativegallery.data.screenshotDate
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.MotionSpecs
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import com.example.nativegallery.ui.components.PremiumOverflowButton
import com.example.nativegallery.ui.components.SearchPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun UsefulScreenshotsScreen(
    media: List<MediaItem>,
    onBack: () -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect) -> Unit,
    model: ScreenshotsViewModel = viewModel(),
    viewerOpen: Boolean = false
) {
    val context = LocalContext.current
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
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val filterOptions = remember {
        listOf("Browse", "All", "Actions", "Pinned", "Upcoming", "Done")
    }

    LaunchedEffect(state.entries, query, filter) {
        if (query.isNotBlank()) delay(100)
        entries = withContext(Dispatchers.Default) { screenshotShelfEntries(state.entries, filter, query) }
    }
    val viewerItems = remember(entries) { entries.map { it.media } }
    val sections = remember(entries, filter) {
        entries.groupBy {
            if (filter == "Browse") it.media.dateLabel.ifBlank { "Saved screenshots" }
            else if (it.pinned && filter != "Done") "Pinned" else it.displayCategory.label
        }
    }
    val unindexedCount = remember(state.entries) { state.entries.count { !it.indexed } }
    val actionableSummary = remember(state.entries) {
        val codesOrLinks = state.entries.count { extractScreenshotActions(it.text).isNotEmpty() }
        val pinned = state.entries.count { it.pinned && !it.done }
        val followUps = state.entries.count { it.followUp != null && !it.done }
        buildList {
            if (pinned > 0) add("$pinned pinned")
            if (codesOrLinks > 0) add("$codesOrLinks with codes/links")
            if (followUps > 0) add("$followUps follow-ups")
        }.joinToString(" · ")
    }

    fun performQuickAction(action: ScreenshotQuickAction) {
        when (action.kind) {
            ScreenshotQuickActionKind.Link -> {
                val opened = runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(action.value)))
                }.isSuccess
                if (!opened) {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Screenshot link", action.value))
                    scope.launch { snackbarHostState.showSnackbar("Copied link") }
                }
            }
            ScreenshotQuickActionKind.Phone -> {
                val opened = runCatching {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${action.value}")))
                }.isSuccess
                if (!opened) {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Phone number", action.value))
                    scope.launch { snackbarHostState.showSnackbar("Copied ${action.value}") }
                }
            }
            ScreenshotQuickActionKind.Code,
            ScreenshotQuickActionKind.Email -> {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText(action.label, action.value))
                scope.launch { snackbarHostState.showSnackbar("Copied ${action.value}") }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 840.dp).fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GalleryScreenHeader(
                title = "Useful screenshots",
                onBack = onBack,
                subtitle = actionableSummary.ifBlank { "${state.total} screenshots · ${state.checked} indexed" },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = if (state.scanning) model::stopScan else model::startScan,
                            modifier = Modifier.semantics {
                                contentDescription = if (state.scanning) "Pause screenshot scan" else "Scan screenshots"
                            }
                        ) {
                            Text(if (state.scanning) "Pause" else "Scan")
                        }
                        Box {
                            PremiumOverflowButton(optionsExpanded, { optionsExpanded = !optionsExpanded }, "Screenshot options", buttonSize = 36.dp)
                            PremiumDropdownMenu(optionsExpanded, { optionsExpanded = false }) {
                                PremiumDropdownMenuItem(
                                    text = { Text("Clear scanned text") },
                                    destructive = true,
                                    onClick = { optionsExpanded = false; model.clearText() },
                                    enabled = state.entries.any { it.indexed }
                                )
                            }
                        }
                    }
                }
            )
            SearchPill(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                "Search screenshots, codes, links or text",
                query,
                onQueryChange = { query = it }
            )
            if (state.scanning) {
                ScanProgressCard(
                    title = "Scanning screenshots",
                    active = true,
                    count = state.checked,
                    total = state.total,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    baseline = state.baseline,
                    subtitle = "Extracting codes, links, dates and text"
                )
            } else if (unindexedCount > 0 && filter == "All" && entries.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "$unindexedCount screenshots ready to index",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Extract OTP codes, confirmation numbers, links, phone numbers and dates on device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = model::startScan, shape = RoundedCornerShape(12.dp)) {
                            Text("Scan now")
                        }
                    }
                }
            }
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (option in filterOptions) {
                    FilterChip(
                        selected = filter == option,
                        onClick = { filter = option },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        label = {
                            Text(
                                when (option) {
                                    "Browse" -> "All screenshots"
                                    "All" -> "Useful"
                                    "Actions" -> "Codes & links"
                                    else -> option
                                }
                            )
                        }
                    )
                }
            }
            state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }

            AnimatedContent(
                targetState = filter,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    val fromIndex = filterOptions.indexOf(initialState).coerceAtLeast(0)
                    val toIndex = filterOptions.indexOf(targetState).coerceAtLeast(0)
                    val direction = if (toIndex >= fromIndex) 1 else -1
                    (fadeIn(tween(190, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(MotionSpecs.AppleSpringSheetOffset) { direction * it / 10 }) togetherWith
                        (fadeOut(tween(130)) +
                            slideOutHorizontally(tween(170, easing = FastOutSlowInEasing)) { -direction * it / 12 })
                },
                label = "screenshots-filter-transition"
            ) { activeFilter ->
                positions.SaveableStateProvider(activeFilter) {
                    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { PhotoAnalysisWork.setDocumentsScrolling(it) } }
                    val activeEntries = remember(state.entries, activeFilter, query) {
                        screenshotShelfEntries(state.entries, activeFilter, query)
                    }
                    val activeSections = remember(activeEntries, activeFilter) {
                        activeEntries.groupBy { entry ->
                            when {
                                activeFilter == "Browse" -> entry.media.dateLabel.ifBlank { "Saved screenshots" }
                                activeFilter == "Done" -> "Completed"
                                entry.pinned -> "Pinned"
                                entry.followUp != null -> "Follow-ups"
                                else -> {
                                    val actions = extractScreenshotActions(entry.text)
                                    when {
                                        actions.any { it.kind == ScreenshotQuickActionKind.Code } -> "Codes & OTPs"
                                        actions.isNotEmpty() -> "Links & contacts"
                                        else -> "Useful captures"
                                    }
                                }
                            }
                        }
                    }
                    val activeViewerItems = remember(activeEntries) { activeEntries.map { it.media } }

                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        androidx.compose.foundation.lazy.grid.GridCells.Adaptive(154.dp),
                        Modifier.fillMaxSize().testTag("screenshot-grid"),
                        state = grid,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (activeEntries.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            FeatureEmptyState(
                                if (query.isNotBlank()) "No matching screenshots" else "Nothing here yet",
                                if (query.isNotBlank()) "Try a code, phone number, website, or phrase from the image."
                                else if (activeFilter == "Actions") "Scan screenshots to extract one-tap OTP codes, links, emails and phone numbers."
                                else if (activeFilter == "Upcoming") "Set a follow-up date in Details to keep important reminders here."
                                else if (activeFilter == "Pinned") "Pin important screenshots like Wi-Fi info, IDs or passes for instant access."
                                else if (activeFilter == "All") "Scan screenshots to extract codes, links and reminder dates, or pin items anytime."
                                else "Your screenshots stay here. Scan them to unlock 1-tap code/link actions and full-text search."
                            )
                        }
                        for ((name, members) in activeSections) {
                            item(key = "heading-$name", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                Text(
                                    "$name · ${members.size}",
                                    Modifier.padding(top = 8.dp),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            items(members, key = { it.media.id }) { entry ->
                                val actions = remember(entry.text) { extractScreenshotActions(entry.text) }
                                val primaryAction = actions.firstOrNull()
                                val snippet = remember(entry.text, query) {
                                    matchingTextSnippet(entry.text, query)
                                        ?: entry.text.lineSequence().firstOrNull { it.isNotBlank() }
                                }
                                Surface(
                                    Modifier
                                        .testTag("screenshot-card-${entry.media.id}")
                                        .animateItem(
                                            fadeInSpec = tween(160),
                                            placementSpec = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 400f)
                                        ),
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = if (entry.pinned) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) else null
                                ) {
                                    Column {
                                        Box {
                                            MediaThumbnail(
                                                entry.media,
                                                Modifier.fillMaxWidth().aspectRatio(1f),
                                                cornerRadius = 12.dp,
                                                onClickWithBounds = { bounds -> onOpenMedia(entry.media, activeViewerItems, bounds) }
                                            )
                                            IconButton(
                                                onClick = { model.change(entry.media.id) { it.copy(pinned = !it.pinned) } },
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(32.dp)
                                                    .background(
                                                        if (entry.pinned) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                                        RoundedCornerShape(10.dp)
                                                    )
                                            ) {
                                                Icon(
                                                    if (entry.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                                    contentDescription = if (entry.pinned) "Unpin screenshot" else "Pin screenshot",
                                                    modifier = Modifier.size(16.dp),
                                                    tint = if (entry.pinned) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                        Column(
                                            Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                snippet ?: entry.media.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                entry.followUp?.let { date ->
                                                    if (date.isBefore(LocalDate.now())) "Overdue · ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
                                                    else "Follow-up ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
                                                } ?: if (primaryAction != null) {
                                                    primaryAction.label
                                                } else if (entry.pinned) {
                                                    "Pinned"
                                                } else if (entry.indexed) {
                                                    if (entry.text.isNotBlank()) "Text indexed" else "No text found"
                                                } else {
                                                    "Ready to scan"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (entry.followUp != null || primaryAction != null) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                TextButton(
                                                    onClick = { detailId = entry.media.id },
                                                    modifier = Modifier.heightIn(min = 34.dp),
                                                    contentPadding = PaddingValues(horizontal = 4.dp)
                                                ) { Text("Details") }
                                                if (primaryAction != null) {
                                                    IconButton(
                                                        onClick = { performQuickAction(primaryAction) },
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Icon(
                                                            when (primaryAction.kind) {
                                                                ScreenshotQuickActionKind.Link -> Icons.Filled.Link
                                                                ScreenshotQuickActionKind.Phone -> Icons.Filled.Call
                                                                ScreenshotQuickActionKind.Email -> Icons.Filled.Email
                                                                ScreenshotQuickActionKind.Code -> Icons.Filled.ContentCopy
                                                            },
                                                            contentDescription = primaryAction.label,
                                                            modifier = Modifier.size(16.dp),
                                                            tint = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    state.entries.firstOrNull { it.media.id == detailId }?.let { entry ->
        ScreenshotDetails(
            entry = entry,
            onDismiss = { detailId = null },
            onChange = { transform -> model.change(entry.media.id, transform) },
            onQuickAction = ::performQuickAction,
            onOpen = { item, bounds -> detailId = null; onOpenMedia(item, viewerItems, bounds) }
        )
    }
}

@Composable
private fun ScreenshotDetails(
    entry: ScreenshotEntry,
    onDismiss: () -> Unit,
    onChange: ((ScreenshotEntry) -> ScreenshotEntry) -> Unit,
    onQuickAction: (ScreenshotQuickAction) -> Unit,
    onOpen: (MediaItem, Rect) -> Unit
) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val suggested = remember(entry.text) { screenshotDate(entry.text) }
    val quickActions = remember(entry.text) { extractScreenshotActions(entry.text) }
    fun chooseDate() {
        val initial = entry.followUp ?: suggested ?: LocalDate.now().plusDays(1)
        DatePickerDialog(
            context,
            { _, year, month, day -> onChange { it.copy(followUp = LocalDate.of(year, month + 1, day)) } },
            initial.year, initial.monthValue - 1, initial.dayOfMonth
        ).show()
    }
    AnimatedFeatureDialog(onDismiss) { close ->
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GalleryScreenHeader(
                title = "Screenshot details",
                onBack = close,
                subtitle = entry.media.title,
                trailingContent = {
                    TextButton({ onChange { it.copy(pinned = !it.pinned) } }) {
                        Text(if (entry.pinned) "Unpin" else "Pin")
                    }
                }
            )
            MediaThumbnail(
                entry.media,
                Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 280.dp).padding(horizontal = 16.dp),
                cornerRadius = 18.dp,
                onClickWithBounds = { onOpen(entry.media, it) }
            )
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (quickActions.isNotEmpty() || entry.text.isNotBlank()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickActions.forEach { action ->
                            FilledTonalButton(
                                onClick = { onQuickAction(action) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    when (action.kind) {
                                        ScreenshotQuickActionKind.Code -> Icons.Filled.Key
                                        ScreenshotQuickActionKind.Link -> Icons.Filled.Link
                                        ScreenshotQuickActionKind.Email -> Icons.Filled.Email
                                        ScreenshotQuickActionKind.Phone -> Icons.Filled.Call
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(action.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                        if (entry.text.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, entry.text)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share screenshot text"))
                                    }.onFailure {
                                        message = "No share target available."
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share text", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    }
                }
                Text(
                    entry.followUp?.let { "Follow-up: ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}" }
                        ?: suggested?.let { "Date found: ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}" }
                        ?: "Set a reminder date or copy extracted details below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(::chooseDate) {
                        Icon(Icons.Filled.Event, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (entry.followUp == null) "Set follow-up" else "Change date")
                    }
                    if (entry.followUp != null) {
                        TextButton({ onChange { it.copy(followUp = null) } }) { Text("Clear date") }
                        TextButton({
                            val begin = entry.followUp.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                                putExtra(CalendarContract.Events.TITLE, "Follow-up: ${entry.media.title}")
                                putExtra(CalendarContract.Events.DESCRIPTION, "Saved in Photo Lane: ${entry.media.title}")
                                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 30 * 60 * 1000L)
                            }
                            if (runCatching { context.startActivity(intent) }.isFailure) {
                                message = "No calendar app could be opened. The follow-up is still saved here."
                            }
                        }) { Text("Add to calendar") }
                    }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
            SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(entry.text.ifBlank { "Scan this screenshot to read, search, and extract codes or links." }, style = MaterialTheme.typography.bodyLarge)
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    enabled = entry.text.isNotBlank(),
                    onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("Screenshot text", entry.text))
                        message = "Text copied"
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy text")
                }
                Button(
                    onClick = { onChange { it.copy(done = !it.done) }; close() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(if (entry.done) Icons.Filled.Refresh else Icons.Filled.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (entry.done) "Restore to shelf" else "Mark done")
                }
            }
        }
    }
}
