package com.example.nativegallery.ui

import android.graphics.Matrix
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.*
import kotlinx.coroutines.*
import kotlin.math.*

internal class EraserState {
    var strokes by mutableStateOf(emptyList<RepairStroke>())
    var redo by mutableStateOf(emptyList<RepairStroke>())
    var brush by mutableFloatStateOf(.065f)
    var auto by mutableStateOf(false)
    var ai by mutableStateOf(false)
    var selecting by mutableStateOf(false)
    var pending by mutableStateOf<PhotoRepair?>(null)
    val busy get() = selecting || pending != null
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    fun resetView() { zoom = 1f; pan = Offset.Zero }
    fun clear() {
        strokes = emptyList()
        redo = emptyList()
        pending = null
    }
    fun add(stroke: RepairStroke) {
        strokes = strokes + stroke
        redo = emptyList()
    }
    fun undo() {
        redo = redo + strokes.last()
        strokes = strokes.dropLast(1)
    }
    fun restore() {
        strokes = strokes + redo.last()
        redo = redo.dropLast(1)
    }
}

@Composable
internal fun RepairOverlay(
    state: EraserState, frame: EditorPreviewFrame, sourceWidth: Int, sourceHeight: Int,
    enabled: Boolean, onError: (String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<RepairStroke?>(null) }
    var scanning by remember { mutableStateOf(false) }
    LaunchedEffect(state.busy) {
        if (state.busy) delay(120)
        scanning = state.busy
    }
    val scan = if (scanning) rememberInfiniteTransition(label = "repair scan")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1050, easing = LinearEasing), RepeatMode.Reverse),
            label = "scan progress") else null
    val alpha by animateFloatAsState(if (enabled || state.busy) .52f else 0f, tween(120), label = "selection opacity")
    Canvas(Modifier.fillMaxSize().testTag("repair-canvas")
        .pointerInput(frame.sequence, enabled, state.auto) {
            if (!enabled) return@pointerInput
            val bounds = editorFittedImageRect(size.width.toFloat(), size.height.toFloat(),
                frame.bitmap.width.toFloat() / frame.bitmap.height)
            val center = Offset(size.width / 2f, size.height / 2f)
            fun imagePoint(position: Offset) = (position - center - state.pan) / state.zoom + center
            fun point(position: Offset): NormalizedEditPoint {
                val p = imagePoint(position)
                return frame.geometry.sourcePoint((p.x - bounds.left) / bounds.width,
                    (p.y - bounds.top) / bounds.height, sourceWidth, sourceHeight)
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val inside = bounds.contains(imagePoint(down.position))
                var transforming = false
                var moved = false
                val width = state.brush / state.zoom
                if (inside && !state.auto) draft = RepairStroke(listOf(point(down.position)), width)
                down.consume()
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers == 0) break
                        if (fingers > 1) {
                            transforming = true
                            draft = null
                            val before = state.zoom
                            val after = (before * event.calculateZoom()).coerceIn(1f, 6f)
                            val pivot = event.calculateCentroid(useCurrent = false) - center
                            val pan = (state.pan - pivot) * (after / before) + pivot + event.calculatePan()
                            val limitX = bounds.width * (after - 1) / 2
                            val limitY = bounds.height * (after - 1) / 2
                            state.pan = Offset(pan.x.coerceIn(-limitX, limitX), pan.y.coerceIn(-limitY, limitY))
                            state.zoom = after
                        } else if (!transforming && inside) {
                            val p = event.changes.first().position
                            if ((p - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            if (bounds.contains(imagePoint(p))) draft = draft?.let {
                                val path = if (it.points.size < 3000) it.points else it.points.filterIndexed { i, _ -> i % 2 == 0 }
                                it.copy(points = path + point(p))
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    if (!transforming && inside) {
                        onError(null)
                        if (state.auto && !moved) {
                            val p = imagePoint(down.position)
                            val tap = NormalizedEditPoint((p.x - bounds.left) / bounds.width, (p.y - bounds.top) / bounds.height)
                            state.selecting = true
                            scope.launch {
                                try {
                                    val selection = withContext(Dispatchers.Default) {
                                        selectRepairObject(frame.bitmap, tap)?.let { shape ->
                                            shape.copy(points = shape.points.map {
                                                frame.geometry.sourcePoint(it.x, it.y, sourceWidth, sourceHeight)
                                            })
                                        }
                                    }
                                    if (selection != null) state.add(selection)
                                    else onError("No clear edge here. Try the brush.")
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { onError("Couldn’t select this object. Try the brush.") }
                                finally { state.selecting = false }
                            }
                        } else draft?.let(state::add)
                    }
                } finally { draft = null }
            }
        }.graphicsLayer {
            // Input stays in screen coordinates. Only the ink follows the photo transform.
            this.alpha = alpha
            scaleX = state.zoom
            scaleY = state.zoom
            translationX = state.pan.x
            translationY = state.pan.y
        }) {
        val bounds = editorFittedImageRect(size.width, size.height, frame.bitmap.width.toFloat() / frame.bitmap.height)
        val mask = draft?.let { state.strokes + it } ?: state.strokes
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            val save = canvas.save()
            canvas.clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
            canvas.concat(Matrix(frame.geometry.matrix).apply {
                postScale(bounds.width / frame.geometry.width, bounds.height / frame.geometry.height)
                postTranslate(bounds.left, bounds.top)
            })
            drawRepairMask(canvas, sourceWidth, sourceHeight, mask, 0xFF8D66FF.toInt())
            canvas.restoreToCount(save)
        }
        if (scan != null) {
            val y = bounds.top + bounds.height * scan.value
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White, Color.Transparent),
                y - 18.dp.toPx(), y + 18.dp.toPx()), bounds.topLeft, bounds.size)
            drawLine(Color.White, Offset(bounds.left, y), Offset(bounds.right, y), 1.dp.toPx())
        }
    }
}

@Composable
internal fun EraserControls(state: EraserState, ready: Boolean, onApply: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(RepairModel.file(context).isFile) }
    var ask by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var failed by remember { mutableStateOf(false) }
    val idle = !state.busy && ready
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(!state.auto, { state.auto = false }, enabled = idle, label = { Text("Brush") })
        FilterChip(state.auto, { state.auto = true }, enabled = idle, label = { Text("Tap object") })
        FilterChip(state.ai, { if (installed) state.ai = !state.ai else ask = true },
            enabled = idle && !downloading, label = {
                Text(when {
                    downloading -> "AI  ${(progress * 100).toInt()}%"
                    installed -> "AI repair"
                    else -> "Get AI · 28 MB"
                })
            })
    }
    Crossfade(
        state.auto,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        animationSpec = tween(150),
        label = "selection tool"
    ) { automatic ->
        if (!automatic) EditorSlider("Brush size", state.brush, .008f.. .25f, { state.brush = it }, {})
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Text("Tap an object. Use the brush to refine its edges.",
                style = MaterialTheme.typography.bodySmall, maxLines = 2)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(when {
            state.selecting -> "Finding edges…"
            state.pending != null -> "Repairing…"
            failed -> "Download failed. Tap Get AI to retry."
            state.strokes.isEmpty() -> "Pinch to zoom or pan"
            else -> "Check the highlight"
        }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        if (state.zoom > 1f) TextButton(state::resetView) { Text("Fit") }
        TextButton(state::clear, enabled = idle && state.strokes.isNotEmpty()) { Text("Clear") }
        Button(onApply, enabled = idle && state.strokes.isNotEmpty()) { Text("Erase") }
    }
    if (ask) AlertDialog(onDismissRequest = { ask = false }, title = { Text("Download AI repair?") },
        text = { Text("Download MI-GAN (28 MB) from Hugging Face for more complex backgrounds. Photos stay on this device. Brush repairs also work without the download.") },
        dismissButton = { TextButton({ ask = false }) { Text("Cancel") } },
        confirmButton = { TextButton({
            ask = false
            downloading = true
            failed = false
            progress = 0f
            scope.launch {
                try {
                    RepairModel.download(context) { progress = it }
                    installed = true
                    state.ai = true
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true }
                finally { downloading = false }
            }
        }) { Text("Download") } })
}
