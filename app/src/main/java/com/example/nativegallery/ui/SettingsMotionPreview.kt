package com.example.nativegallery.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.FolderTransitionStyle
import com.example.nativegallery.data.GallerySettings
import com.example.nativegallery.data.ViewerTransitionStyle
import com.example.nativegallery.ui.components.GalleryMotion
import kotlinx.coroutines.delay

/** Uses the viewer springs and album geometry without opening a personal photo or a codec. */
@Composable
internal fun SettingsMotionPreview(settings: GallerySettings) {
    val classic = settings.useClassicAlbumAnimation
    val fastAlbum = settings.folderTransitionStyle == FolderTransitionStyle.Fast
    val fastViewer = settings.viewerTransitionStyle == ViewerTransitionStyle.Fast
    val album = remember(classic) { AlbumTransitionMotion(opening = true, classic = classic) }
    val viewer = remember { Animatable(0f) }
    var albumRun by remember { mutableIntStateOf(0) }
    var viewerRun by remember { mutableIntStateOf(0) }
    LaunchedEffect(album, fastAlbum, albumRun) {
        album.progress.snapTo(0f)
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        delay(240)
        album.animateTo(true, fastAlbum)
        delay(450)
        album.animateTo(false, fastAlbum)
    }
    LaunchedEffect(fastViewer, viewerRun) {
        viewer.snapTo(0f)
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        delay(240)
        viewer.animateTo(1f, spring(
            dampingRatio = if (fastViewer) GalleryMotion.MediaOpenDampingFast else GalleryMotion.MediaOpenDamping,
            stiffness = if (fastViewer) GalleryMotion.MediaOpenStiffnessFast else GalleryMotion.MediaOpenStiffness
        ))
        delay(450)
        viewer.animateTo(0f, if (fastViewer) GalleryMotion.ViewerHeroCloseSpringFast else GalleryMotion.ViewerHeroCloseSpring)
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MotionCard("Album", { albumRun++ }, Modifier.weight(1f)) {
            val source = previewTile(1)
            val progress = album.progress.value
            val bounds = if (classic) classicAlbumBounds(source, size.width, size.height, progress)
                else albumContainerFrame(source, size.width, size.height, progress, smoothPacing = true).bounds
            val cover = albumCoverAlpha(source, progress, size.width, smoothPacing = !classic)
            drawRect(Color(0xFF17243A), bounds.topLeft, bounds.size)
            for (index in 0..5) drawScene(previewTile(index, bounds), index + 1)
            if (cover > 0f) drawScene(bounds, 1, cover)
        }
        MotionCard("Viewer", { viewerRun++ }, Modifier.weight(1f)) {
            drawScene(classicAlbumBounds(previewTile(4), size.width, size.height, viewer.value), 4)
        }
    }
}

@Composable
private fun MotionCard(label: String, replay: () -> Unit, modifier: Modifier, overlay: DrawScope.() -> Unit) {
    val compact = LocalConfiguration.current.screenHeightDp < 500
    Surface(onClick = replay, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.semantics { onClick(label = "Replay animation", action = null) }) {
        Column {
            Canvas(Modifier.fillMaxWidth().height(if (compact) 38.dp else 78.dp)) {
                for (index in 0..5) drawScene(previewTile(index), index)
                overlay()
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Replay, null, Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private fun DrawScope.previewTile(index: Int, area: Rect = Rect(Offset.Zero, size)): Rect {
    val w = area.width / 3f
    val h = area.height / 2f
    val x = area.left + index % 3 * w
    val y = area.top + index / 3 * h
    val inset = minOf(1.dp.toPx(), w / 8f, h / 8f)
    return Rect(x + inset, y + inset, x + w - inset, y + h - inset)
}

private val skies = listOf(Color(0xFF96C7DD), Color(0xFFF7A770), Color(0xFF749CA9),
    Color(0xFFC6B7DF), Color(0xFFF08B86), Color(0xFFA3CBB1))

private fun DrawScope.drawScene(area: Rect, index: Int, alpha: Float = 1f) {
    clipRect(area.left, area.top, area.right, area.bottom) {
        drawRect(skies[index % skies.size], area.topLeft, area.size, alpha)
        val sun = area.left + area.width * (if (index % 2 == 0) .72f else .26f)
        drawCircle(Color(0xFFFFF1CC), area.height * .16f, Offset(sun, area.top + area.height * .34f), alpha)
        val horizon = area.top + area.height * (.35f + (index % 3) * .09f)
        val ridge = Path().apply {
            moveTo(area.left, area.bottom)
            lineTo(area.left, area.center.y)
            lineTo(area.left + area.width * .34f, horizon)
            lineTo(area.center.x, area.top + area.height * .74f)
            lineTo(area.right, horizon)
            lineTo(area.right, area.bottom)
            close()
        }
        drawPath(ridge, Color(0xFF253A56), alpha)
    }
}
