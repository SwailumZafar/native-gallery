@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.DocumentPhotoCategory
import com.example.nativegallery.data.DocumentPhotoMatch
import com.example.nativegallery.data.PhotoAnalysisWork
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.SearchPill
import com.example.nativegallery.ui.components.PremiumOverflowButton
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import com.example.nativegallery.ui.components.GallerySortChoice
import com.example.nativegallery.ui.components.GallerySortSheet

internal data class DocumentSection(val category: DocumentPhotoCategory, val matches: List<DocumentPhotoMatch>)
internal fun documentSections(matches: List<DocumentPhotoMatch>): List<DocumentSection> =
    DocumentPhotoCategory.entries.mapNotNull { category ->
        matches.filter { it.category == category }.takeIf { it.isNotEmpty() }?.let { DocumentSection(category, it) }
    }
internal fun documentSectionAnchors(sections: List<DocumentSection>): Map<DocumentPhotoCategory, Int> {
    var index = 0
    return sections.associate { section -> (section.category to index).also { index += 1 + section.matches.size } }
}

@Composable
fun DocumentPhotosScreen(matches: List<DocumentPhotoMatch>, scanning: Boolean, scannedCount: Int, totalCount: Int,
    errorMessage: String?, onBack: () -> Unit, onRescan: () -> Unit,
    onOpenMedia: (MediaItem, List<MediaItem>, Rect) -> Unit, gridColumns: Int, baselineCount: Int = 0,
    maxContentWidth: Dp = Dp.Unspecified, contentPadding: PaddingValues = PaddingValues(),
    onChangeCategory: (DocumentPhotoMatch, DocumentPhotoCategory) -> Unit = { _, _ -> }) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = remember(matches, query) {
        matches.filter { query.isBlank() || it.recognizedText.contains(query, true) || it.mediaItem.title.contains(query, true) || it.category.label.contains(query, true) }
    }
    val sections = remember(visible) { documentSections(visible) }
    val categoryTransition = updateTransition(selectedCategory, label = "document category")
    val scrollingGrids = remember { mutableStateMapOf<String, Boolean>() }
    var editingCategory by remember { mutableStateOf<DocumentPhotoMatch?>(null) }
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(categoryTransition) {
        snapshotFlow { categoryTransition.isRunning || scrollingGrids.values.any { it } }
            .collect { PhotoAnalysisWork.setDocumentsScrolling(it) }
    }
    DisposableEffect(Unit) { onDispose { PhotoAnalysisWork.setDocumentsScrolling(false) } }
    val refreshRotation = if (scanning) rememberInfiniteTransition(label = "doc-refresh-spin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "doc-refresh-angle"
    ) else remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = if (maxContentWidth == Dp.Unspecified) 840.dp else maxContentWidth)
            .fillMaxSize().statusBarsPadding().padding(bottom = contentPadding.calculateBottomPadding()).navigationBarsPadding()) {
            GalleryScreenHeader("Document photos", onBack, subtitle = "Paper documents, receipts, menus and notes",
                trailingContent = {
                    IconButton(onRescan, enabled = !scanning) {
                        Icon(
                            Icons.Filled.Refresh,
                            "Scan document photos again",
                            modifier = Modifier.graphicsLayer {
                                if (scanning) rotationZ = refreshRotation.value
                            }
                        )
                    }
                })
            Text("App screenshots have their own shelf in Useful screenshots.", Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SearchPill(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Search your document photos", query, onQueryChange = { query = it })
            val chipScrollState = rememberScrollState()
            Row(Modifier.horizontalScroll(chipScrollState).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = {
                        selectedCategory = null
                    },
                    label = { Text("All (${visible.size})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
                for (category in DocumentPhotoCategory.entries) {
                    val count = sections.firstOrNull { it.category == category }?.matches?.size ?: 0
                    FilterChip(
                        selected = selectedCategory == category.name,
                        onClick = {
                            selectedCategory = category.name
                        },
                        label = { Text("${category.label} ($count)") },
                        enabled = count > 0 || selectedCategory == category.name,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }
            AnimatedVisibility(
                visible = scanning || scannedCount > 0,
                enter = fadeIn(tween(200)) + expandVertically(tween(220, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
            ) {
                ScanProgressCard(
                    title = if (scanning) "Finding documents & receipts" else "All photos checked",
                    active = scanning,
                    count = scannedCount,
                    total = totalCount,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    baseline = baselineCount,
                    subtitle = if (scanning) "Analyzing receipts, menus, forms & notes" else "${matches.size} ${if (matches.size == 1) "document" else "documents"} found",
                    actionLabel = if (!scanning) "Rescan" else null,
                    onAction = if (!scanning) onRescan else null
                )
            }
            errorMessage?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            categoryTransition.AnimatedContent(
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    (fadeIn(tween(220, 35)) + slideInHorizontally(tween(270, easing = FastOutSlowInEasing)) { it / 24 }) togetherWith
                        (fadeOut(tween(110)) + slideOutHorizontally(tween(170)) { -it / 32 })
                }
            ) { activeCategory ->
            val gridState = rememberLazyGridState()
            val gridKey = activeCategory ?: "all"
            LaunchedEffect(gridState) { snapshotFlow { gridState.isScrollInProgress }.collect { scrollingGrids[gridKey] = it } }
            DisposableEffect(gridKey) { onDispose { scrollingGrids.remove(gridKey) } }
            val activeSections = if (activeCategory == null) sections else sections.filter { it.category.name == activeCategory }
            LazyVerticalGrid(GridCells.Fixed(gridColumns.coerceAtLeast(2)), Modifier.fillMaxSize().testTag("document-sections"), state = gridState,
                contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (activeSections.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    FeatureEmptyState(if (scanning) "Finding your documents…" else "No document photos here yet",
                        if (query.isNotBlank()) "Try another word or choose All."
                        else "Photographed bills, receipts, menus, forms and notes appear in their own sections as scanning finds them.")
                }
                for (section in activeSections) {
                    item(key = "section-${section.category.name}", span = { GridItemSpan(maxLineSpan) }) {
                        Text("${section.category.label} · ${section.matches.size}", Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp)
                            .testTag("document-section-${section.category.name}"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                    items(section.matches, key = { it.mediaItem.id }, contentType = { "document-photo" }) { match ->
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).testTag("document-card-${match.mediaItem.id}")
                            .animateItem(fadeInSpec = tween(180), placementSpec = spring(dampingRatio = 0.94f, stiffness = 420f), fadeOutSpec = tween(120))) {
                        MediaThumbnail(match.mediaItem, Modifier.fillMaxSize(), cornerRadius = 8.dp,
                            onClickWithBounds = { onOpenMedia(match.mediaItem, section.matches.map { it.mediaItem }, it) })
                        var options by remember { mutableStateOf(false) }
                        Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                            PremiumOverflowButton(options, { options = !options }, "Document options", overMedia = true,
                                buttonSize = 36.dp, modifier = Modifier.testTag("document-options-${match.mediaItem.id}"))
                            PremiumDropdownMenu(options, { options = false }) {
                                PremiumDropdownMenuItem(text = { Text("Change category") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = { options = false; editingCategory = match })
                                PremiumDropdownMenuItem(text = { Text("Copy text") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                    enabled = match.recognizedText.isNotBlank(),
                                    onClick = { options = false; clipboard.setText(AnnotatedString(match.recognizedText)) })
                            }
                        }
                        }
                    }
                }
            }
            }
        }
    }
    editingCategory?.let { match ->
        GallerySortSheet(
            title = "Document category", selectedKey = match.category.name,
            subtitle = "Your choice is kept after future scans", closeDescription = "Close categories", icon = Icons.Default.Folder,
            choices = DocumentPhotoCategory.entries.map { GallerySortChoice(it.name, it.label, documentCategoryDescription(it)) },
            onSelect = { name -> onChangeCategory(match, DocumentPhotoCategory.valueOf(name)) },
            onDismiss = { editingCategory = null }
        )
    }
}

internal fun documentCategoryDescription(category: DocumentPhotoCategory): String = when (category) {
    DocumentPhotoCategory.BillsReceipts -> "Purchases, invoices, payments and utility bills"
    DocumentPhotoCategory.Menus -> "Restaurant menus, food and drink lists"
    DocumentPhotoCategory.FormsLetters -> "Applications, correspondence and agreements"
    DocumentPhotoCategory.NotesTranscripts -> "Study pages, notes and academic records"
    DocumentPhotoCategory.Identity -> "Identity cards, passports, licences and certificates"
    DocumentPhotoCategory.Medical -> "Prescriptions, laboratory results and medical papers"
    DocumentPhotoCategory.Tickets -> "Boarding passes, bookings and admission tickets"
    DocumentPhotoCategory.Other -> "Other photographed documents"
}
