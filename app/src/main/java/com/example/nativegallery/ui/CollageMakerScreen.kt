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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.decodeUsefulPhoto
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.DisplayedBitmapCache
import com.example.nativegallery.ui.components.GalleryImage
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.ImageLoadQuality
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.mediaThumbnailCacheRevision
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
    Square("1:1", 1f), Portrait("4:5", 0.8f), Story("9:16", 9f / 16f), Landscape("4:3", 4f / 3f)
}

@Composable
fun CollageMakerScreen(availableMedia: List<MediaItem>, initialSelection: List<MediaItem> = emptyList(),
    onDismiss: () -> Unit, onSaved: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectable = remember(availableMedia) { availableMedia.filterNot { it.isVideo } }
    var selectedIds by rememberSaveable { mutableStateOf(initialSelection.filterNot { it.isVideo }.distinctBy { it.id }.take(9).map { it.id }) }
    val byId = remember(selectable, initialSelection) { (initialSelection + selectable).associateBy { it.id } }
    val photos = remember(selectedIds, byId) { selectedIds.mapNotNull(byId::get) }
    var choosing by rememberSaveable { mutableStateOf(selectedIds.size < 2) }
    var replacementIndex by rememberSaveable { mutableIntStateOf(-1) }
    var focusedIndex by rememberSaveable { mutableIntStateOf(-1) }
    var template by rememberSaveable { mutableStateOf(CollageTemplate.Bento) }
    var aspect by rememberSaveable { mutableStateOf(CollageAspect.Portrait) }
    var backdrop by rememberSaveable { mutableStateOf(CollageBackdrop.Obsidian) }
    var spacing by rememberSaveable { mutableFloatStateOf(8f) }
    var radius by rememberSaveable { mutableFloatStateOf(12f) }
    var fillPhotos by rememberSaveable { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf("Layouts") }
    var exportEdge by rememberSaveable { mutableIntStateOf(2400) }
    var saving by remember { mutableStateOf(false) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val pickerPositions = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    AnimatedFeatureDialog(onDismiss = { savedUri?.let(onSaved); onDismiss() }) { close ->
        fun back() {
            if (choosing && photos.size >= 2) { choosing = false; replacementIndex = -1 }
            else close()
        }
        BackHandler(onBack = ::back)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().testTag("collage-maker-screen")) {
            GalleryScreenHeader("Collage Studio", ::back,
                subtitle = if (choosing) {
                    if (replacementIndex >= 0) "Choose a replacement for frame ${replacementIndex + 1}" else "Choose 2 to 9 photos · ${photos.size} selected"
                } else "${photos.size} photos · Tap two frames to swap",
                trailingContent = {
                    if (!choosing) TextButton({ replacementIndex = -1; choosing = true }, enabled = !saving) { Text("Edit photos") }
                })
            if (choosing) {
                pickerPositions.SaveableStateProvider("collage-picker") {
                    FeaturePhotoPicker(selectable, selectedIds.toSet(), { item ->
                        if (replacementIndex in selectedIds.indices) {
                            val updated = selectedIds.toMutableList()
                            val other = updated.indexOf(item.id)
                            if (other >= 0) updated[other] = updated[replacementIndex]
                            updated[replacementIndex] = item.id
                            selectedIds = updated
                            replacementIndex = -1; focusedIndex = -1; choosing = false
                        } else {
                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else
                                if (selectedIds.size < 9) selectedIds + item.id else selectedIds
                        }
                    }, Modifier.weight(1f).testTag("collage-picker"))
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${photos.size} / 9 selected", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    if (selectedIds.isNotEmpty()) TextButton({ selectedIds = emptyList() }) { Text("Clear") }
                    Button({ choosing = false; focusedIndex = -1 }, enabled = photos.size >= 2) { Text("Create collage") }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center) {
                    val targetWidth = minOf(maxWidth, maxHeight * aspect.ratio)
                    val canvasWidth by animateDpAsState(targetWidth, spring(dampingRatio = 0.95f, stiffness = 500f), label = "collage-width")
                    val canvasHeight by animateDpAsState(targetWidth / aspect.ratio, spring(dampingRatio = 0.95f, stiffness = 500f), label = "collage-height")
                    Surface(Modifier.size(canvasWidth, canvasHeight).testTag("collage-canvas"), color = backdrop.color,
                        shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp) {
                        CollagePreview(photos, template, backdrop, spacing, radius, fillPhotos, focusedIndex) { index ->
                            if (focusedIndex >= 0 && focusedIndex != index) {
                                val updated = selectedIds.toMutableList()
                                val old = updated[focusedIndex]; updated[focusedIndex] = updated[index]; updated[index] = old
                                selectedIds = updated; focusedIndex = -1
                            } else focusedIndex = if (focusedIndex == index) -1 else index
                        }
                    }
                }
                Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (tab in listOf("Layouts", "Style", "Photos")) FilterChip(panel == tab, { panel = tab },
                                { Text(tab) }, modifier = Modifier.weight(1f))
                        }
                        when (panel) {
                            "Layouts" -> {
                                LazyRow(Modifier.testTag("collage-layouts"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    itemsIndexed(CollageTemplate.entries, key = { _, it -> it.name }) { _, layout ->
                                        LayoutChoice(layout, photos.size, template == layout) { template = layout }
                                    }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (option in CollageAspect.entries) FilterChip(aspect == option, { aspect = option }, { Text(option.label) })
                                }
                            }
                            "Style" -> {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    for (color in CollageBackdrop.entries) Surface(
                                        Modifier.size(36.dp).semantics { contentDescription = "Backdrop ${color.label}" }.clickable { backdrop = color },
                                        shape = CircleShape, color = color.color,
                                        border = BorderStroke(if (backdrop == color) 3.dp else 1.dp,
                                            if (backdrop == color) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {}
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Gap", style = MaterialTheme.typography.labelSmall)
                                    Slider(spacing, { spacing = it }, valueRange = 0f..18f, modifier = Modifier.weight(1f))
                                    Text("Corners", style = MaterialTheme.typography.labelSmall)
                                    Slider(radius, { radius = it }, valueRange = 0f..24f, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(fillPhotos, { fillPhotos = true }, { Text("Fill frames") })
                                    FilterChip(!fillPhotos, { fillPhotos = false }, { Text("Fit full photos") })
                                }
                            }
                            else -> {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemsIndexed(photos, key = { _, it -> it.id }) { index, photo ->
                                        MediaThumbnail(photo, Modifier.size(50.dp), selected = focusedIndex == index,
                                            onClick = { focusedIndex = if (focusedIndex == index) -1 else index })
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton({ replacementIndex = focusedIndex; choosing = true }, enabled = focusedIndex in photos.indices) { Text("Replace") }
                                    TextButton({ selectedIds = selectedIds.filterIndexed { index, _ -> index != focusedIndex }; focusedIndex = -1 },
                                        enabled = focusedIndex in photos.indices && photos.size > 2) { Text("Remove") }
                                    TextButton({ selectedIds = selectedIds.shuffled(); focusedIndex = -1 }) { Text("Shuffle") }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (edge in listOf(1600, 2400, 3200)) FilterChip(exportEdge == edge, { exportEdge = edge }, { Text("$edge px") })
                                }
                            }
                        }
                    }
                }
                message?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall) }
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
                }, enabled = !saving && photos.size >= 2, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(14.dp)) {
                    if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Icon(Icons.Filled.SaveAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (saving) "Saving collage…" else "Save collage · $exportEdge px")
                }
            }
        }
    }
}

@Composable
private fun LayoutChoice(template: CollageTemplate, count: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.width(76.dp).clickable(onClick = onClick).semantics { contentDescription = "Layout ${template.label}" },
        shape = RoundedCornerShape(12.dp), color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        border = if (selected) BorderStroke(1.5.dp, colors.primary) else null) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ComposeCanvas(Modifier.fillMaxWidth().height(42.dp)) {
                collageSlots(count, template, size.width, size.height, 1f, 2f).forEach { slot ->
                    drawRoundRect(if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.5f),
                        androidx.compose.ui.geometry.Offset(slot.left, slot.top),
                        androidx.compose.ui.geometry.Size(slot.width, slot.height),
                        androidx.compose.ui.geometry.CornerRadius(2f))
                }
            }
            Text(template.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun CollagePreview(photos: List<MediaItem>, template: CollageTemplate, backdrop: CollageBackdrop,
    spacing: Float, radius: Float, fillPhotos: Boolean, focusedIndex: Int, onTap: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val slots = remember(photos.size, template, maxWidth, maxHeight, spacing) {
            val gap = maxWidth.value * spacing / 320f
            collageSlots(photos.size, template, maxWidth.value, maxHeight.value, gap + maxWidth.value * 0.015f, gap)
        }
        photos.forEachIndexed { index, photo -> key(photo.id) {
            val slot = slots[index]
            val left = animateDpAsState(slot.left.dp, spring(dampingRatio = 0.9f, stiffness = 500f), label = "frame-left")
            val top = animateDpAsState(slot.top.dp, spring(dampingRatio = 0.9f, stiffness = 500f), label = "frame-top")
            val width by animateDpAsState(slot.width.dp, spring(dampingRatio = 0.9f, stiffness = 500f), label = "frame-width")
            val height by animateDpAsState(slot.height.dp, spring(dampingRatio = 0.9f, stiffness = 500f), label = "frame-height")
            val frameColor = if (backdrop.isDark) Color(0xFF1F2128) else Color.White
            val corner = (maxWidth.value * radius / 320f).dp
            Surface(Modifier.offset { IntOffset(left.value.roundToPx(), top.value.roundToPx()) }.size(width, height)
                .testTag("collage-frame-${index + 1}").clickable { onTap(index) },
                shape = RoundedCornerShape(corner), color = if (template == CollageTemplate.Polaroid) frameColor else backdrop.color,
                border = if (focusedIndex == index) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
                val polaroid = template == CollageTemplate.Polaroid
                val inset = if (polaroid) (maxWidth.value * (spacing / 640f + 0.006f)).dp else 0.dp
                Column(Modifier.fillMaxSize().padding(inset)) {
                    GalleryImage(photo.imageRes, photo.contentUri, "Collage photo ${index + 1}", Modifier.fillMaxWidth().weight(1f),
                        cornerRadius = if (polaroid) corner / 2 else corner,
                        contentScale = if (fillPhotos) ContentScale.Crop else ContentScale.Fit,
                        thumbnailSize = 1024, loadQuality = ImageLoadQuality.HighQuality,
                        backgroundColor = if (polaroid) frameColor else backdrop.color, fallbackImageUri = photo.previewUri,
                        cacheRevision = mediaThumbnailCacheRevision(photo), initialBitmap = DisplayedBitmapCache.get(photo.contentUri))
                    if (polaroid) Box(Modifier.fillMaxWidth().height(height * 0.14f), contentAlignment = Alignment.CenterStart) {
                        Text(photo.dateLabel.ifBlank { "Memory" }, style = MaterialTheme.typography.labelSmall,
                            color = if (backdrop.isDark) Color.White.copy(alpha = 0.7f) else Color.Black.copy(alpha = 0.65f), maxLines = 1)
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
