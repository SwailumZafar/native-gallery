@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.decodeUsefulPhoto
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

private enum class CollageBackdrop(val label: String, val color: Color, val isDark: Boolean) {
    Obsidian("Obsidian", Color(0xFF111217), true), White("Studio", Color.White, false),
    Cream("Cream", Color(0xFFF5EFE6), false), Crimson("Crimson", Color(0xFFB72C43), true),
    Mist("Mist", Color(0xFFDFE5EB), false), Sage("Sage", Color(0xFFCFD9CE), false),
    Lilac("Lilac", Color(0xFFE3D8F0), false)
}

private enum class CollageAspect(val label: String, val ratio: Float) {
    Square("1:1", 1f), Portrait("4:5", .8f), Story("9:16", 9f / 16f), Landscape("4:3", 4f / 3f)
}

@Composable
fun CollageMakerScreen(availableMedia: List<MediaItem>, initialSelection: List<MediaItem> = emptyList(),
    onDismiss: () -> Unit, onSaved: (Uri) -> Unit, albums: List<Album> = emptyList()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectable = remember(availableMedia) { availableMedia.filterNot { it.isVideo } }
    val originalIds = rememberSaveable { initialSelection.filterNot { it.isVideo }.distinctBy { it.id }.take(9).map { it.id } }
    var selectedIds by rememberSaveable { mutableStateOf(originalIds) }
    val byId = remember(selectable, initialSelection) { (initialSelection + selectable).associateBy { it.id } }
    val photos = remember(selectedIds, byId) { selectedIds.mapNotNull(byId::get) }
    var choosing by rememberSaveable { mutableStateOf(selectedIds.size < 2) }
    var selectedAlbumId by rememberSaveable { mutableStateOf<String?>(null) }
    var albumChooserOpen by rememberSaveable { mutableStateOf(false) }
    val selectableByAlbum = remember(selectable) { selectable.groupBy { it.albumId } }
    val photoAlbums = remember(albums, selectableByAlbum) {
        albums.filter { !it.isAllPhotos && !it.isSmart && !selectableByAlbum[it.id].isNullOrEmpty() }
    }
    val activeAlbum = remember(photoAlbums, selectedAlbumId) {
        photoAlbums.firstOrNull { it.id == selectedAlbumId }
    }
    val displayedSelectable = remember(selectable, selectableByAlbum, activeAlbum) {
        if (activeAlbum == null) selectable else selectableByAlbum[activeAlbum.id].orEmpty()
    }
    var replacementIndex by rememberSaveable { mutableIntStateOf(-1) }
    var focusedIndex by rememberSaveable { mutableIntStateOf(-1) }
    var template by rememberSaveable { mutableStateOf(CollageTemplate.Bento) }
    var aspect by rememberSaveable { mutableStateOf(CollageAspect.Portrait) }
    var backdrop by rememberSaveable { mutableStateOf(CollageBackdrop.Obsidian) }
    var spacing by rememberSaveable { mutableFloatStateOf(8f) }
    var radius by rememberSaveable { mutableFloatStateOf(12f) }
    var fillPhotos by rememberSaveable { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf(CollagePanel.Layouts) }
    var exportEdge by rememberSaveable { mutableIntStateOf(2400) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val pickerPositions = rememberSaveableStateHolder()
    val gapInteraction = remember { MutableInteractionSource() }
    val cornerInteraction = remember { MutableInteractionSource() }
    val gapDragged by gapInteraction.collectIsDraggedAsState()
    val gapPressed by gapInteraction.collectIsPressedAsState()
    val cornerDragged by cornerInteraction.collectIsDraggedAsState()
    val cornerPressed by cornerInteraction.collectIsPressedAsState()
    val manipulating = gapDragged || gapPressed || cornerDragged || cornerPressed
    val displayedBackdrop by animateColorAsState(backdrop.color, tween(220), label = "collage-backdrop")

    AnimatedFeatureDialog(onDismiss = { savedUri?.let(onSaved); onDismiss() }) { close ->
        fun back() {
            when {
                saving -> return
                choosing && albumChooserOpen -> albumChooserOpen = false
                choosing && photos.size >= 2 -> { choosing = false; replacementIndex = -1 }
                selectedIds != originalIds || template != CollageTemplate.Bento ||
                    aspect != CollageAspect.Portrait || backdrop != CollageBackdrop.Obsidian ||
                    spacing != 8f || radius != 12f || !fillPhotos || exportEdge != 2400 -> confirmDiscard = true
                else -> close()
            }
        }
        BackHandler(onBack = ::back)
        if (confirmDiscard) {
            AlertDialog(
                onDismissRequest = { confirmDiscard = false },
                title = { Text("Discard collage?") },
                text = { Text("Your changes will be lost. Your original photos will stay in the gallery.") },
                confirmButton = {
                    TextButton(onClick = { confirmDiscard = false; close() }) {
                        Text("Discard collage", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } }
            )
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().testTag("collage-maker-screen")) {
            GalleryScreenHeader("Collage Studio", ::back,
                subtitle = if (choosing) {
                    if (replacementIndex >= 0) "Choose a replacement for frame ${replacementIndex + 1}" else "Choose 2 to 9 photos · ${photos.size} selected"
                } else "${photos.size} photos · Tap two frames to swap",
                trailingContent = {
                    AnimatedVisibility(!choosing, enter = fadeIn(tween(160)) + expandHorizontally(tween(220)),
                        exit = fadeOut(tween(100)) + shrinkHorizontally(tween(180))) {
                        CollageAction("Edit photos", enabled = !saving, modifier = Modifier.padding(end = 12.dp), icon = Icons.Filled.AddPhotoAlternate) {
                            replacementIndex = -1; choosing = true
                        }
                    }
                })
            AnimatedContent(choosing, Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                transitionSpec = {
                    (fadeIn(tween(200, 30)) + slideInVertically(tween(250, easing = FastOutSlowInEasing)) { it / 30 }) togetherWith
                        (fadeOut(tween(130)) + slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 40 })
                }, label = "collage-picker-workspace") { picking ->
                if (picking) {
                    Column(Modifier.fillMaxSize()) {
                        if (photoAlbums.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    onClick = { albumChooserOpen = !albumChooserOpen },
                                    modifier = Modifier.testTag("collage-album-selector"),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (albumChooserOpen || activeAlbum != null) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (albumChooserOpen || activeAlbum != null) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.PhotoAlbum,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = if (albumChooserOpen || activeAlbum != null) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                        )
                                        Text(
                                            activeAlbum?.name ?: "All albums",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (albumChooserOpen || activeAlbum != null) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                        Text(
                                            "(${displayedSelectable.size})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (albumChooserOpen || activeAlbum != null) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                        Icon(
                                            if (albumChooserOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = if (albumChooserOpen) "Close album list" else "Choose album",
                                            modifier = Modifier.size(18.dp),
                                            tint = if (albumChooserOpen || activeAlbum != null) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                                if (activeAlbum != null) {
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            selectedAlbumId = null
                                            albumChooserOpen = false
                                        },
                                        label = { Text("All photos") }
                                    )
                                }
                            }
                        }
                        AnimatedContent(
                            targetState = albumChooserOpen,
                            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                            transitionSpec = {
                                if (targetState) {
                                    (fadeIn(tween(190)) + slideInVertically(spring(dampingRatio = 0.92f, stiffness = 420f)) { -it / 10 }) togetherWith
                                        fadeOut(tween(130))
                                } else {
                                    fadeIn(tween(180)) togetherWith
                                        (fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 12 })
                                }
                            },
                            label = "collage-album-browser"
                        ) { browsingAlbums ->
                            if (browsingAlbums) {
                                CollageAlbumChooserList(
                                    albums = photoAlbums,
                                    selectableByAlbum = selectableByAlbum,
                                    allSelectable = selectable,
                                    selectedIds = selectedIds.toSet(),
                                    activeAlbumId = selectedAlbumId,
                                    onSelectAlbum = { albumId ->
                                        selectedAlbumId = albumId
                                        albumChooserOpen = false
                                    }
                                )
                            } else {
                                pickerPositions.SaveableStateProvider("collage-picker-${selectedAlbumId ?: "all"}") {
                                    FeaturePhotoPicker(displayedSelectable, selectedIds.toSet(), { item ->
                                        if (replacementIndex in selectedIds.indices) {
                                            val updated = selectedIds.toMutableList()
                                            val other = updated.indexOf(item.id)
                                            if (other >= 0) updated[other] = updated[replacementIndex]
                                            updated[replacementIndex] = item.id
                                            selectedIds = updated; replacementIndex = -1; focusedIndex = -1; choosing = false
                                        } else selectedIds = if (item.id in selectedIds) selectedIds - item.id else
                                            if (selectedIds.size < 9) selectedIds + item.id else selectedIds
                                    }, Modifier.fillMaxSize().testTag("collage-picker"))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AnimatedContent(photos.size, Modifier.weight(1f), transitionSpec = {
                                fadeIn(tween(140)) togetherWith fadeOut(tween(100))
                            }, label = "collage-photo-count") { count ->
                                Text("$count / 9 selected", style = MaterialTheme.typography.labelLarge)
                            }
                            CollageAction("Clear", enabled = selectedIds.isNotEmpty()) { selectedIds = emptyList() }
                            CollageAction("Create collage", enabled = photos.size >= 2, primary = true) { choosing = false; focusedIndex = -1 }
                        }
                    }
                } else {
                    val controls: @Composable () -> Unit = {
                        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("collage-controls"), shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer) {
                            Column(Modifier.padding(8.dp)) {
                                CollagePanelTabs(panel, !saving) { panel = it }
                                Spacer(Modifier.height(6.dp))
                                // The viewport stays the same size between tabs, preserving the preview.
                                AnimatedContent(panel, Modifier.fillMaxWidth().height(if (LocalDensity.current.fontScale > 1.25f) 244.dp else 212.dp).clipToBounds(),
                                    transitionSpec = {
                                        val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                        (fadeIn(tween(180, 30)) + slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { direction * it / 18 }) togetherWith
                                            (fadeOut(tween(120)) + slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -direction * it / 24 })
                                    }, label = "collage-settings-panel") { active ->
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        when (active) {
                                            CollagePanel.Layouts -> {
                                                Text("Composition", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                LazyRow(Modifier.testTag("collage-layouts"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    itemsIndexed(CollageTemplate.entries, key = { _, it -> it.name }) { _, layout ->
                                                        LayoutChoice(layout, photos.size, template == layout, !saving) { template = layout }
                                                    }
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text("Canvas format", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    CollageAspect.entries.forEach { option ->
                                                        CollageChoice(option.label, aspect == option, { aspect = option }, enabled = !saving)
                                                    }
                                                }
                                            }
                                            CollagePanel.Style -> {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Background", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    AnimatedContent(backdrop.label, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
                                                        label = "collage-backdrop-name") { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                                                }
                                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("collage-backdrops"), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    CollageBackdrop.entries.forEach { color ->
                                                        CollageSwatch(color.label, color.color, backdrop == color, !saving) { backdrop = color }
                                                    }
                                                }
                                                CollageStyleSlider("Gap", Icons.Filled.SpaceBar, spacing, 0f..18f, gapInteraction, !saving) { spacing = it }
                                                CollageStyleSlider("Corners", Icons.Filled.RoundedCorner, radius, 0f..24f, cornerInteraction, !saving) { radius = it }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    CollageChoice("Fill frames", fillPhotos, { fillPhotos = true }, enabled = !saving)
                                                    CollageChoice("Fit full photos", !fillPhotos, { fillPhotos = false }, enabled = !saving)
                                                }
                                            }
                                            CollagePanel.Photos -> {
                                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    itemsIndexed(photos, key = { _, it -> it.id }) { index, photo ->
                                                        MediaThumbnail(photo, Modifier.size(54.dp).animateItem(), selected = focusedIndex == index,
                                                            onClick = { if (!saving) focusedIndex = if (focusedIndex == index) -1 else index })
                                                    }
                                                }
                                                AnimatedContent(focusedIndex, transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                                                    label = "collage-focused-photo") { index ->
                                                    Text(if (index >= 0) "Frame ${index + 1} selected" else "Choose a frame to replace or remove",
                                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    CollageAction("Replace", !saving && focusedIndex in photos.indices, Modifier.weight(1f), Icons.Filled.SwapHoriz) {
                                                        replacementIndex = focusedIndex; choosing = true
                                                    }
                                                    CollageAction("Remove", !saving && focusedIndex in photos.indices && photos.size > 2, Modifier.weight(1f)) {
                                                        selectedIds = selectedIds.filterIndexed { index, _ -> index != focusedIndex }; focusedIndex = -1
                                                    }
                                                    CollageAction("Shuffle", !saving, Modifier.weight(1f), Icons.Filled.Shuffle) {
                                                        selectedIds = selectedIds.shuffled(); focusedIndex = -1
                                                    }
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text("Output size", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    listOf(1600, 2400, 3200).forEach { edge -> CollageChoice("$edge px", exportEdge == edge, { exportEdge = edge }, enabled = !saving) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val save: @Composable () -> Unit = {
                        AnimatedVisibility(message != null, enter = fadeIn(tween(160)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(100)) + shrinkVertically(tween(180))) {
                            Text(message.orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        val interaction = remember { MutableInteractionSource() }
                        Button(onClick = {
                            if (!saving) {
                                saving = true; message = null
                                val snapshot = photos.toList()
                                scope.launch {
                                    try {
                                        savedUri = renderAndSaveCollage(context, snapshot, template, backdrop.color.toArgb(), backdrop.isDark,
                                            spacing / 320f, radius / 320f, aspect.ratio, fillPhotos, exportEdge)
                                        if (savedUri != null) close() else message = "Could not save this collage. Please try again."
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { message = "A photo could not be opened. Replace it and try again." }
                                    finally { saving = false }
                                }
                            }
                        }, enabled = !saving && photos.size >= 2, interactionSource = interaction,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 48.dp).solarScale(interaction, .98f, !saving),
                            shape = RoundedCornerShape(14.dp)) {
                            AnimatedContent(saving to exportEdge, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) }, label = "collage-save-state") { (busy, edge) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    else Icon(Icons.Filled.SaveAlt, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (busy) "Saving collage…" else "Save collage · $edge px")
                                }
                            }
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val controlsWidth = minOf(360.dp, maxWidth * .45f)
                        val canvas: @Composable (Modifier) -> Unit = { modifier ->
                            CollageCanvas(photos, template, aspect.ratio, backdrop, displayedBackdrop, spacing, radius, fillPhotos,
                                focusedIndex, manipulating, !saving, modifier) { index ->
                                if (focusedIndex >= 0 && focusedIndex != index) {
                                    val updated = selectedIds.toMutableList()
                                    val old = updated[focusedIndex]; updated[focusedIndex] = updated[index]; updated[index] = old
                                    selectedIds = updated; focusedIndex = -1
                                } else focusedIndex = if (focusedIndex == index) -1 else index
                            }
                        }
                        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
                            canvas(Modifier.weight(1f).fillMaxHeight())
                            Column(Modifier.width(controlsWidth).fillMaxHeight().verticalScroll(rememberScrollState())) { controls(); save() }
                        } else Column(Modifier.fillMaxSize()) {
                            canvas(Modifier.weight(1f).fillMaxWidth()); controls(); save()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutChoice(template: CollageTemplate, count: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceContainerHigh, tween(180), label = "collage-layout-background")
    val tint by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = .5f), tween(180), label = "collage-layout-ink")
    val outline by animateColorAsState(if (selected) colors.primary.copy(alpha = .7f) else colors.outlineVariant.copy(alpha = .35f), tween(180), label = "collage-layout-outline")
    Surface(Modifier.width(80.dp).solarScale(interaction, .95f, enabled), shape = RoundedCornerShape(12.dp), color = background,
        border = BorderStroke(1.dp, outline)) {
        Column(Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, interactionSource = interaction,
            indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .semantics { contentDescription = "Layout ${template.label}" }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ComposeCanvas(Modifier.fillMaxWidth().height(42.dp)) {
                collageSlots(count, template, size.width, size.height, 1f, 2f).forEach { slot ->
                    drawRoundRect(tint, androidx.compose.ui.geometry.Offset(slot.left, slot.top),
                        androidx.compose.ui.geometry.Size(slot.width, slot.height), androidx.compose.ui.geometry.CornerRadius(2f))
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(template.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun CollageCanvas(photos: List<MediaItem>, template: CollageTemplate, aspect: Float, backdrop: CollageBackdrop,
    background: Color, spacing: Float, radius: Float, fillPhotos: Boolean, focused: Int, manipulating: Boolean,
    enabled: Boolean, modifier: Modifier, onTap: (Int) -> Unit) {
    BoxWithConstraints(modifier.padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        val ratio by animateFloatAsState(aspect, spring(.95f, 480f), label = "collage-aspect")
        val width = minOf(maxWidth, maxHeight * ratio)
        Surface(Modifier.size(width, width / ratio).testTag("collage-canvas"), color = background,
            shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp) {
            CollagePreview(photos, template, aspect, backdrop, background, spacing, radius, fillPhotos, focused, manipulating, enabled, onTap)
        }
    }
}

@Composable
private fun CollagePreview(photos: List<MediaItem>, template: CollageTemplate, aspect: Float, backdrop: CollageBackdrop,
    background: Color, spacing: Float, radius: Float, fillPhotos: Boolean, focusedIndex: Int, manipulating: Boolean,
    enabled: Boolean, onTap: (Int) -> Unit) {
    // Animate normalized frames independently of the canvas size, avoiding cascaded size springs.
    val slots = remember(photos.size, template, aspect, spacing) {
        val height = 320f / aspect
        collageSlots(photos.size, template, 320f, height, spacing + 4.8f, spacing).map {
            Rect(it.left / 320f, it.top / height, it.right / 320f, it.bottom / height)
        }
    }
    val retained = rememberAnimatedMediaRemoval(photos)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        retained.items.forEach { photo -> key(photo.id) {
            val index = photos.indexOfFirst { it.id == photo.id }
            val lastSlot = remember { mutableStateOf(slots.getOrElse(index.coerceAtLeast(0)) { Rect.Zero }) }
            val target = slots.getOrNull(index) ?: lastSlot.value
            SideEffect { if (index >= 0) lastSlot.value = target }
            val slot by animateRectAsState(target, if (manipulating) snap() else spring(.95f, 480f), label = "collage-frame-position")
            val reveal = remember { Animatable(if (photo.id in retained.arriving) 0f else 1f) }
            val removed = photo.id in retained.departing
            LaunchedEffect(removed) { reveal.animateTo(if (removed) 0f else 1f, tween(200)) }
            val corner by animateFloatAsState(radius, if (manipulating) snap() else tween(180), label = "collage-corner")
            val polaroid by animateFloatAsState(if (template == CollageTemplate.Polaroid) 1f else 0f, tween(240), label = "collage-polaroid")
            val cardColor by animateColorAsState(if (backdrop.isDark) Color(0xFF1F2128) else Color.White, tween(220), label = "collage-card-color")
            val captionColor by animateColorAsState(if (backdrop.isDark) Color.White.copy(alpha = .7f) else Color.Black.copy(alpha = .65f),
                tween(200), label = "collage-caption-color")
            val focusColor by animateColorAsState(if (index == focusedIndex && index >= 0) MaterialTheme.colorScheme.primary else Color.Transparent,
                tween(150), label = "collage-frame-focus")
            val frameWidth = maxWidth * slot.width.coerceAtLeast(.001f)
            val frameHeight = maxHeight * slot.height.coerceAtLeast(.001f)
            val shape = RoundedCornerShape(maxWidth * (corner / 320f))
            Surface(Modifier.offset { IntOffset((maxWidth * slot.left).roundToPx(), (maxHeight * slot.top).roundToPx()) }
                .size(frameWidth, frameHeight).graphicsLayer { alpha = reveal.value; scaleX = .96f + .04f * reveal.value; scaleY = scaleX }
                .testTag("collage-frame-${index + 1}")
                .then(if (removed) Modifier.clearAndSetSemantics { } else Modifier)
                .bouncyClickable(enabled = enabled && index >= 0, pressedScale = .985f) { onTap(index) },
                shape = shape, color = androidx.compose.ui.graphics.lerp(background, cardColor, polaroid), border = BorderStroke(2.dp, focusColor)) {
                val inset = maxWidth * ((spacing / 640f + .006f) * polaroid)
                val imageCorner = maxWidth * (corner / 320f * (1f - .5f * polaroid))
                Column(Modifier.fillMaxSize().padding(inset)) {
                    Crossfade(fillPhotos, Modifier.fillMaxWidth().weight(1f), animationSpec = tween(220), label = "collage-photo-fit") { fill ->
                        GalleryImage(photo.imageRes, photo.contentUri, "Collage photo ${index + 1}", Modifier.fillMaxSize(),
                            cornerRadius = imageCorner, contentScale = if (fill) ContentScale.Crop else ContentScale.Fit,
                            thumbnailSize = 1024, loadQuality = ImageLoadQuality.HighQuality,
                            backgroundColor = androidx.compose.ui.graphics.lerp(background, cardColor, polaroid), fallbackImageUri = photo.previewUri,
                            cacheRevision = mediaThumbnailCacheRevision(photo), initialBitmap = DisplayedBitmapCache.get(photo.contentUri))
                    }
                    Box(Modifier.fillMaxWidth().height(frameHeight * (.14f * polaroid)).clipToBounds().graphicsLayer { alpha = polaroid },
                        contentAlignment = Alignment.CenterStart) {
                        Text(photo.dateLabel.ifBlank { "Memory" }, style = MaterialTheme.typography.labelSmall,
                            color = captionColor, maxLines = 1)
                    }
                }
            }
        } }
    }
}

internal suspend fun renderAndSaveCollage(context: Context, photos: List<MediaItem>, template: CollageTemplate,
    bgColor: Int, isDark: Boolean, spacingFraction: Float, radiusFraction: Float, aspect: Float = 0.8f,
    fillPhotos: Boolean = true, maxEdge: Int = 2400): Uri? = withContext(Dispatchers.IO) {
    require(photos.size in 2..9 && aspect > 0f)
    val width = if (aspect >= 1f) maxEdge else (maxEdge * aspect).toInt()
    val height = if (aspect >= 1f) (maxEdge / aspect).toInt() else maxEdge
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    var output: Uri? = null
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)
        val gap = width * spacingFraction.coerceIn(0f, 18f / 320f)
        val pad = gap + width * 0.015f
        val corner = width * radiusFraction.coerceIn(0f, 24f / 320f)
        val slots = collageSlots(photos.size, template, width.toFloat(), height.toFloat(), pad, gap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (isDark) 0xFF1F2128.toInt() else android.graphics.Color.WHITE }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xB4FFFFFF.toInt() else 0xAA000000.toInt()
            textSize = width * 0.022f
        }
        photos.forEachIndexed { index, photo ->
            coroutineContext.ensureActive()
            val slot = slots[index]
            val rect = RectF(slot.left, slot.top, slot.right, slot.bottom)
            val source = decodeUsefulPhoto(context, requireNotNull(photo.contentUri), 1600)
            try {
                if (template == CollageTemplate.Polaroid) {
                    canvas.drawRoundRect(rect, corner, corner, cardPaint)
                    val inset = width * (spacingFraction / 2f + 0.006f)
                    val chin = rect.height() * 0.14f
                    val imageRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset - chin)
                    drawCollagePhoto(canvas, source, imageRect, corner / 2, paint, fillPhotos)
                    canvas.save()
                    canvas.clipRect(rect)
                    canvas.drawText(photo.dateLabel.ifBlank { "Memory" }, imageRect.left, rect.bottom - inset - chin * 0.3f, textPaint)
                    canvas.restore()
                } else drawCollagePhoto(canvas, source, rect, corner, paint, fillPhotos)
            } finally { source.recycle() }
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Collage_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Collages")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: return@withContext null
        output = uri
        checkNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        output = null
        uri
    } finally {
        output?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        bitmap.recycle()
    }
}

private fun drawCollagePhoto(canvas: Canvas, source: Bitmap, dest: RectF, radius: Float, paint: Paint, fill: Boolean) {
    canvas.save()
    canvas.clipPath(Path().apply { addRoundRect(dest, radius, radius, Path.Direction.CW) })
    val scaleX = dest.width() / source.width
    val scaleY = dest.height() / source.height
    val scale = if (fill) maxOf(scaleX, scaleY) else minOf(scaleX, scaleY)
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postTranslate(dest.left + (dest.width() - source.width * scale) / 2f, dest.top + (dest.height() - source.height * scale) / 2f)
    }
    canvas.drawBitmap(source, matrix, paint)
    canvas.restore()
}

@Composable
private fun CollageAlbumChooserList(
    albums: List<Album>,
    selectableByAlbum: Map<String, List<MediaItem>>,
    allSelectable: List<MediaItem>,
    selectedIds: Set<String>,
    activeAlbumId: String?,
    onSelectAlbum: (String?) -> Unit
) {
    var albumQuery by remember { mutableStateOf("") }
    val filteredAlbums = remember(albums, albumQuery) {
        if (albumQuery.isBlank()) albums
        else albums.filter { it.name.contains(albumQuery.trim(), ignoreCase = true) }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("collage-album-chooser-list")
    ) {
        if (albums.size > 5) {
            SearchPill(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                placeholder = "Search albums",
                query = albumQuery,
                onQueryChange = { albumQuery = it }
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (albumQuery.isBlank()) {
                item(key = "all-albums") {
                    CollageAlbumRow(
                        name = "All photos",
                        cover = allSelectable.firstOrNull(),
                        totalPhotos = allSelectable.size,
                        selectedCount = selectedIds.size,
                        selected = activeAlbumId == null,
                        onClick = { onSelectAlbum(null) }
                    )
                }
            }
            items(filteredAlbums, key = { it.id }) { album ->
                val albumPhotos = selectableByAlbum[album.id].orEmpty()
                val pickedHere = albumPhotos.count { it.id in selectedIds }
                CollageAlbumRow(
                    name = album.name,
                    cover = album.coverMediaItem ?: albumPhotos.firstOrNull(),
                    totalPhotos = albumPhotos.size,
                    selectedCount = pickedHere,
                    selected = activeAlbumId == album.id,
                    onClick = { onSelectAlbum(album.id) }
                )
            }
        }
    }
}

@Composable
private fun CollageAlbumRow(
    name: String,
    cover: MediaItem?,
    totalPhotos: Int,
    selectedCount: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val containerColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        else MaterialTheme.colorScheme.surfaceContainer,
        tween(180),
        label = "collage-album-row-color"
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (cover != null) {
                    MediaThumbnail(cover, Modifier.fillMaxSize(), cornerRadius = 12.dp)
                } else {
                    Icon(
                        Icons.Filled.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val countLabel = if (totalPhotos == 1) "1 photo" else "$totalPhotos photos"
                Text(
                    if (selectedCount > 0) "$countLabel · $selectedCount chosen" else countLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selectedCount > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Selected album",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
