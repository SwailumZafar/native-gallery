package com.example.nativegallery.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.nativegallery.data.*
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.ui.components.GalleryValueSlider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlin.math.*

private enum class EditorTool(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Adjust("Adjust",Icons.Default.Tune), Crop("Crop",Icons.Default.Crop), Filters("Filters",Icons.Default.Filter),
    Markup("Markup",Icons.Default.Draw), Privacy("Privacy",Icons.Default.BlurOn),
    Background("Portrait",Icons.Default.Portrait), Repair("Magic Eraser", Icons.Default.AutoFixHigh)
}
private enum class EditorCropPreset(val title: String,val ratio: Float?) {
    Free("Free",null), Original("Original",null), Square("1:1",1f), Portrait("4:5",4f/5), Story("9:16",9f/16),
    Standard("4:3",4f/3), Wide("16:9",16f/9), Passport("35 × 45 mm",35f/45), IdCard("33 × 48 mm",33f/48)
}
private enum class CropControls(val label: String) { Frame("Frame"), Geometry("Fine tune") }
private enum class PortraitControls(val label: String) { Background("Background"), Size("Photo size") }

@Composable
fun PhotoEditorScreen(mediaItem: MediaItem, repository: PhotoEditorRepository, useCompactLayout: Boolean = false,
    initialPreview: Bitmap? = null,
    onBack: ()->Unit, onSaved: (Uri)->Unit) {
    val state=remember(mediaItem.id) {PhotoEditorState()}
    val eraser = remember(mediaItem.id) { EraserState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val recipe=state.recipe
    var tool by remember {mutableStateOf(EditorTool.Adjust)}
    var adjustment by remember {mutableStateOf(PhotoAdjustment.Brightness)}
    var cropPreset by remember {mutableStateOf(EditorCropPreset.Original)}
    var draftCrop by remember {mutableStateOf(NormalizedCropRect.Full)}
    var geometryControl by remember {mutableIntStateOf(0)}
    var cropControls by remember { mutableStateOf(CropControls.Frame) }
    var portraitControls by remember { mutableStateOf(PortraitControls.Background) }
    var drawKind by remember {mutableStateOf<PhotoMarkupKind?>(PhotoMarkupKind.Pen)}
    var privacyKind by remember {mutableStateOf(PhotoMarkupKind.Pixelate)}
    var brushColor by remember {mutableIntStateOf(0xffff3b30.toInt())}
    var brushSize by remember {mutableFloatStateOf(.012f)}
    var textSize by remember {mutableFloatStateOf(.06f)}
    var privacyStrength by remember {mutableFloatStateOf(1f)}
    var text by remember {mutableStateOf("Text")}
    var textDialog by remember {mutableStateOf(false)}
    var resetDialog by remember {mutableStateOf(false)}
    var discardDialog by remember {mutableStateOf(false)}
    var saving by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var session by remember(mediaItem.id) {mutableStateOf<PhotoEditorPreviewSession?>(null)}
    var preview by remember(mediaItem.id) {mutableStateOf<EditorPreviewFrame?>(null)}
    var reference by remember(mediaItem.id) {mutableStateOf<EditorPreviewFrame?>(null)}
    var updating by remember {mutableStateOf(false)}
    var portraitReady by remember(mediaItem.id) {mutableStateOf(false)}
    var portraitBusy by remember {mutableStateOf(false)}
    var portraitAttempt by remember {mutableIntStateOf(0)}
    var split by remember {mutableStateOf(false)}
    var splitPosition by remember {mutableFloatStateOf(.5f)}
    var originalHeld by remember {mutableStateOf(false)}
    var draftMark by remember {mutableStateOf<PhotoEditStroke?>(null)}
    var pendingMark by remember {mutableStateOf<PhotoEditStroke?>(null)}
    val scope=rememberCoroutineScope()
    val cropMode=tool==EditorTool.Crop
    val repairing = tool == EditorTool.Repair
    val selection = repairing && eraser.strokes.isNotEmpty()
    val redoSelection = repairing && eraser.redo.isNotEmpty()
    val locked = saving || eraser.busy

    LaunchedEffect(tool,session,portraitAttempt) {
        val engine=session ?: return@LaunchedEffect
        if(tool!=EditorTool.Background || portraitReady) return@LaunchedEffect
        portraitBusy=true;error=null
        try {
            val mask=PortraitSegmentation.createMask(engine.source)
            engine.setPortraitMask(mask)
            portraitReady=true
        } catch(cancelled:CancellationException) {throw cancelled}
        catch(failure:Exception) {error=failure.message ?: "Could not separate the person. Try another portrait."}
        finally {portraitBusy=false}
    }

    LaunchedEffect(mediaItem.id) {
        val source=repository.loadPreview(mediaItem)
        if(source==null) error="Could not open this photo." else {
            source.prepareToDraw()
            session=PhotoEditorPreviewSession(source, RepairModel.file(context))
        }
    }
    val displayRecipe = eraser.pending?.let { recipe.copy(repairs = recipe.repairs + it) }
        ?: if(cropMode) recipe.copy(cropRect=null) else recipe
    val currentDisplayRecipe by rememberUpdatedState(displayRecipe)
    LaunchedEffect(session) {
        val engine=session ?: return@LaunchedEffect
        // Finish and display each render while dragging. Cancelling on every move
        // starves the preview until the finger stops; conflate keeps only the latest request.
        snapshotFlow {currentDisplayRecipe}.conflate().collect {next ->
            updating=true
            try {
                val context=currentCoroutineContext()
                val frame=withContext(Dispatchers.Default) {engine.render(next) {context.ensureActive()}}
                ensureActive()
                engine.publish(frame)
                preview=frame
                if (eraser.pending != null && next.repairs.lastOrNull() === eraser.pending) {
                    state.commit(next)
                    eraser.clear()
                }
            } catch(cancelled:CancellationException) {throw cancelled}
            catch(failure:Exception) {
                if (eraser.pending != null) {
                    error = if (failure is IllegalArgumentException) "Select a smaller area with more background."
                        else "Couldn’t repair this area. Try a smaller brush or switch off AI."
                    eraser.pending = null
                } else error="Could not update this preview."
            }
            finally {updating=false}
        }
    }
    val referenceRecipe=displayRecipe.copy(filter=PhotoEditFilter.Original,filterStrength=1f,adjustments=PhotoAdjustments(),strokes=emptyList(),backgroundColor=null,repairs=emptyList())
    LaunchedEffect(session,referenceRecipe,split) {
        val engine=session ?: return@LaunchedEffect
        if(!split) return@LaunchedEffect
        val context=currentCoroutineContext()
        // A separate renderer keeps comparison frames independent of the moving preview buffers.
        val renderer=withContext(Dispatchers.Default) {PhotoEditRenderer(engine.source)}
        try {
            val image=withContext(Dispatchers.Default) {renderer.render(referenceRecipe) {context.ensureActive()}}
            reference=EditorPreviewFrame(image,referenceRecipe,PhotoEditGeometry.create(engine.source.width,engine.source.height,referenceRecipe),0)
        } finally {renderer.close()}
    }
    fun applyCrop() {
        state.updateInteraction(state.recipe.copy(cropRect=draftCrop.sanitized().takeUnless {it.isFullFrame()}))
        state.finishInteraction()
    }
    fun selectTool(next: EditorTool) {
        if(next==tool || locked) return
        if (selection) { error = "Erase or clear your selection first."; return }
        eraser.clear()
        eraser.resetView()
        error = null
        if(cropMode) applyCrop() else state.finishInteraction()
        split=false;originalHeld=false;draftMark=null
        if(next==EditorTool.Crop) {
            cropControls = CropControls.Frame
            draftCrop=state.recipe.cropRect ?: NormalizedCropRect.Full
            val aspect=(session?.source?.width ?: 1).toFloat()/(session?.source?.height ?: 1)
            val rotated=if(((state.recipe.rotationDegrees/90) and 1)==1) 1f/aspect else aspect
            val ratio=(draftCrop.right-draftCrop.left)*rotated/(draftCrop.bottom-draftCrop.top)
            cropPreset=if(state.recipe.cropRect==null) EditorCropPreset.Original else EditorCropPreset.entries.firstOrNull {it.ratio?.let {r->abs(r-ratio)<.005f}==true} ?: EditorCropPreset.Free
            state.updateInteraction(state.recipe)
        }
        tool=next
    }
    fun closeEditor() {
        if(locked) return
        if (selection) { eraser.clear(); error = null; return }
        if(cropMode) {state.cancelInteraction();tool=EditorTool.Adjust}
        else if(state.recipe!=PhotoEditRecipe()) discardDialog=true else onBack()
    }
    BackHandler(onBack=::closeEditor)
    PredictiveBackHandler(enabled=cropMode) { events ->events.collect();state.cancelInteraction();tool=EditorTool.Adjust }

    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background,contentColor=MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=::closeEditor,enabled=!saving) {Icon(Icons.AutoMirrored.Filled.ArrowBack,"Close editor")}
            Text("Edit photo",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            IconButton(onClick={ if (selection) eraser.undo() else state.undo() },
                enabled=(selection || state.canUndo) && !locked && !cropMode) {Icon(Icons.AutoMirrored.Filled.Undo,"Undo")}
            IconButton(onClick={ if (redoSelection) eraser.restore() else state.redo() },
                enabled=(redoSelection || (!selection && state.canRedo)) && !locked && !cropMode) {Icon(Icons.AutoMirrored.Filled.Redo,"Redo")}
            IconButton(onClick={resetDialog=true},enabled=!locked) {Icon(Icons.Default.RestartAlt,"Reset edits")}
            TextButton(enabled=session!=null && !locked && !selection,onClick={
                if(cropMode) applyCrop() else state.finishInteraction()
                saving=true;error=null
                scope.launch {
                    try {
                        val saved=repository.saveEditedCopy(mediaItem,state.recipe)
                        if(saved!=null) onSaved(saved) else error="Could not save the edited copy."
                    } catch(cancelled:CancellationException) {throw cancelled}
                    catch(_:Exception) {error="Could not save the edited copy."}
                    finally {saving=false}
                }
            }) {Text(if(saving) "Saving…" else "Save copy")}
        }
        val holdAlpha by animateFloatAsState(if(originalHeld) 1f else 0f,tween(140),label="editor-original")
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal=10.dp).clip(RoundedCornerShape(20.dp))
            .background(Color.Black).testTag("editor-preview").semantics {stateDescription=if(preview==null || preview?.recipe!=displayRecipe) "Updating preview" else "Preview ready"},
            contentAlignment=Alignment.Center) {
            val frame=preview
            val source=session?.source
            val currentFrame by rememberUpdatedState(frame)
            val currentKind=if(tool==EditorTool.Privacy) privacyKind else drawKind
            val currentStrokeColor by rememberUpdatedState(brushColor)
            val currentStrokeSize by rememberUpdatedState(if(currentKind==PhotoMarkupKind.Text) textSize else brushSize)
            val currentText by rememberUpdatedState(text)
            val currentStrength by rememberUpdatedState(privacyStrength)
            val drawing=tool==EditorTool.Markup || tool==EditorTool.Privacy
            val touchModifier=Modifier.fillMaxSize().pointerInput(tool,currentKind,split,source) {
                if(split || !drawing) return@pointerInput
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    val shown = currentFrame ?: return@awaitEachGesture
                    val bitmapSource = source ?: return@awaitEachGesture
                    val bounds = editorFittedImageRect(
                        size.width.toFloat(), size.height.toFloat(), shown.bitmap.width.toFloat() / shown.bitmap.height
                    )
                    if (!bounds.contains(down.position)) {
                        return@awaitEachGesture
                    }
                    fun point(position:Offset): NormalizedEditPoint = shown.geometry.sourcePoint(
                        ((position.x-bounds.left)/bounds.width).coerceIn(0f,1f),((position.y-bounds.top)/bounds.height).coerceIn(0f,1f),bitmapSource.width,bitmapSource.height)
                    val kind=currentKind
                    val first=point(down.position)
                    if(kind==null) state.updateInteraction(state.recipe.copy(strokes=erasePhotoMarks(state.recipe.strokes,first)))
                    else if(kind==PhotoMarkupKind.Text) {
                        val mark=PhotoEditStroke(listOf(first),currentStrokeColor,currentStrokeSize,kind,currentText)
                        state.commit(state.recipe.copy(strokes=state.recipe.strokes+mark));pendingMark=mark
                    } else draftMark=PhotoEditStroke(listOf(first),currentStrokeColor,currentStrokeSize,kind,strength=currentStrength)
                    down.consume()
                    try {
                        while(true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                break
                            }
                            val next = point(change.position)
                            if(kind==null) state.updateInteraction(state.recipe.copy(strokes=erasePhotoMarks(state.recipe.strokes,next)))
                            else if(kind!=PhotoMarkupKind.Text) draftMark=draftMark?.let {it.copy(points=if(kind==PhotoMarkupKind.Pen) (if(it.points.size>=4000) it.points.filterIndexed {index,_->index%2==0} else it.points)+next else listOf(first,next))}
                            change.consume()
                        }
                        if(kind==null) state.finishInteraction()
                        else draftMark?.let { mark ->state.commit(state.recipe.copy(strokes=state.recipe.strokes+mark));pendingMark=mark}
                    } finally {draftMark=null}
                }
            }
            Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX = eraser.zoom
                scaleY = eraser.zoom
                translationX = eraser.pan.x
                translationY = eraser.pan.y
            }, contentAlignment = Alignment.Center) {
            if(frame!=null) {
                AnimatedContent(frame,Modifier.fillMaxSize(),
                    contentKey={listOf(it.recipe.rotationDegrees,it.recipe.flipHorizontal,it.recipe.flipVertical,it.recipe.cropRect,it.recipe.backgroundColor,it.recipe.repairs)},
                    transitionSpec={(fadeIn(tween(180))+scaleIn(tween(180),initialScale=.985f)) togetherWith fadeOut(tween(140, delayMillis=120))},label="editor-geometry") { shown ->
                    DisposableEffect(shown.bitmap) {session?.retain(shown.bitmap);onDispose {session?.release(shown.bitmap)}}
                    Image(shown.bitmap.asImageBitmap(),"Edited photo",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
                if(split && reference?.recipe==referenceRecipe) Canvas(Modifier.fillMaxSize()) {
                    val before=reference!!.bitmap
                    val bounds=editorFittedImageRect(size.width,size.height,frame.bitmap.width.toFloat()/frame.bitmap.height)
                    clipRect(right=bounds.left+bounds.width*splitPosition) {
                        drawIntoCanvas {it.nativeCanvas.drawBitmap(before,null,android.graphics.RectF(bounds.left,bounds.top,bounds.right,bounds.bottom),android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))}
                    }
                    val x=bounds.left+bounds.width*splitPosition
                    drawLine(Color.White,Offset(x,bounds.top),Offset(x,bounds.bottom),2.dp.toPx())
                }
                val mark=draftMark ?: pendingMark?.takeIf {it in recipe.strokes && it !in frame.recipe.strokes}
                if(mark!=null && source!=null) Canvas(Modifier.fillMaxSize()) {
                    val bounds=editorFittedImageRect(size.width,size.height,frame.bitmap.width.toFloat()/frame.bitmap.height)
                    drawIntoCanvas { canvas ->
                        val native=canvas.nativeCanvas;val save=native.save()
                        val transform=android.graphics.Matrix(frame.geometry.matrix).apply {
                            postScale(bounds.width/frame.geometry.width,bounds.height/frame.geometry.height);postTranslate(bounds.left,bounds.top)
                        }
                        native.concat(transform)
                        if(mark.kind==PhotoMarkupKind.Blur || mark.kind==PhotoMarkupKind.Pixelate) {
                            val first=mark.points.first();val last=mark.points.last()
                            native.drawRect(min(first.x,last.x)*source.width,min(first.y,last.y)*source.height,max(first.x,last.x)*source.width,max(first.y,last.y)*source.height,
                                android.graphics.Paint().apply {color=android.graphics.Color.WHITE;style=android.graphics.Paint.Style.STROKE;strokeWidth=source.width*.003f})
                        } else drawPhotoMarkup(native,source,mark)
                        native.restoreToCount(save)
                    }
                }
            } else {
                val openingPhoto=source ?: initialPreview?.takeUnless {it.isRecycled}
                if(openingPhoto!=null) Image(openingPhoto.asImageBitmap(),"Opening photo",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                else if(error==null) CircularProgressIndicator(Modifier.size(28.dp),color=Color.White)
            }
            // Keep the edited photo opaque underneath. Fading both layers causes a
            // dark dip halfway through a press/release, even when the photos match.
            if(source!=null) Image(source.asImageBitmap(),"Original photo",Modifier.fillMaxSize().graphicsLayer {alpha=holdAlpha}.background(Color.Black),contentScale=ContentScale.Fit)
            }
            if (drawing) Box(touchModifier)
            if (repairing && source != null && frame != null) {
                RepairOverlay(eraser, frame, source.width, source.height,
                    !locked && !split && !originalHeld && frame.recipe == displayRecipe) { error = it }
            }
            if(cropMode && frame!=null) {
                val locked = cropPreset == EditorCropPreset.Passport || cropPreset == EditorCropPreset.IdCard ||
                    (recipe.backgroundColor != null && cropPreset == EditorCropPreset.Square)
                EditorCropOverlay(frame.bitmap.width.toFloat()/frame.bitmap.height,draftCrop,true,
                    lockedAspect = if(locked) cropPreset.ratio else null) { draftCrop=it;if(!locked) cropPreset=EditorCropPreset.Free }
            }
            if(!cropMode && source!=null) Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Surface(Modifier.weight(1f,fill=false).heightIn(min=44.dp)
                    .semantics(mergeDescendants=true) {contentDescription="Hold original";role=Role.Button}
                    .pointerInput(mediaItem.id) {detectTapGestures(onPress={originalHeld=true;try{tryAwaitRelease()}finally{originalHeld=false}})},
                    shape=CircleShape,color=Color.Black.copy(alpha=.65f)) {
                    Box(Modifier.padding(horizontal=14.dp,vertical=10.dp),contentAlignment=Alignment.Center) {
                        Text("Hold original",color=Color.White,style=MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.width(24.dp))
                Surface(onClick={split=!split},modifier=Modifier.weight(1f,fill=false).heightIn(min=44.dp),shape=CircleShape,color=if(split) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha=.65f)) {
                    Box(Modifier.padding(horizontal=14.dp,vertical=10.dp),contentAlignment=Alignment.Center) {
                        Text("Compare",color=Color.White,style=MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if(split) Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp),shape=RoundedCornerShape(18.dp),color=Color.Black.copy(alpha=.65f)) {
                Row(Modifier.padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("Before",color=Color.White,style=MaterialTheme.typography.labelSmall)
                    GalleryValueSlider(splitPosition,{splitPosition=it},Modifier.weight(1f).semantics {contentDescription="Before after comparison";stateDescription=if(reference?.recipe==referenceRecipe) "Comparison ready" else "Updating comparison"})
                    Text("After",color=Color.White,style=MaterialTheme.typography.labelSmall)
                }
            }
            if(drawing && !split) Text(if(currentKind==null) "Drag across a mark to erase it" else if(currentKind==PhotoMarkupKind.Text) "Tap to place text" else "Draw on the photo",
                Modifier.align(Alignment.BottomCenter).padding(12.dp).background(Color.Black.copy(alpha=.65f),RoundedCornerShape(12.dp)).padding(8.dp),color=Color.White,style=MaterialTheme.typography.labelSmall)
        }
        AnimatedContent(
            targetState = tool,
            modifier = Modifier.fillMaxWidth().height(if (useCompactLayout) 150.dp else 156.dp)
                .testTag("editor-controls"),
            transitionSpec = {
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (fadeIn(tween(165)) + slideInHorizontally(tween(190)) { direction * it / 16 }) togetherWith
                    (fadeOut(tween(100)) + slideOutHorizontally(tween(160)) { -direction * it / 16 })
            },
            label = "editor tool controls"
        ) { active ->
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                when(active) {
                    EditorTool.Repair -> EraserControls(eraser, preview?.recipe == displayRecipe && !split && !saving) {
                        error = null
                        eraser.pending = PhotoRepair(eraser.strokes, eraser.ai)
                    }
                    EditorTool.Background -> {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            PortraitControls.entries.forEach { page ->
                                FilterChip(portraitControls == page, { portraitControls = page }, label = { Text(page.label) })
                            }
                        }
                        Crossfade(portraitControls, animationSpec = tween(165), label = "portrait controls") { page ->
                            Column {
                                if (page == PortraitControls.Background) {
                                    EditorChoices {
                                        FilterChip(recipe.backgroundColor == null,
                                            { state.commit(recipe.copy(backgroundColor = null)) },
                                            label = { Text("Original") })
                                        listOf(
                                            "White" to 0xffffffff.toInt(), "Blue" to 0xff4388c7.toInt(),
                                            "Red" to 0xffc74343.toInt(), "Light gray" to 0xffe5e7eb.toInt(),
                                            "Cream" to 0xfff3eadc.toInt()
                                        ).forEach { (name, color) ->
                                            FilterChip(
                                                selected = recipe.backgroundColor == color,
                                                onClick = { state.commit(recipe.copy(backgroundColor = color)) },
                                                enabled = portraitReady,
                                                label = { Text(name) },
                                                leadingIcon = { Box(Modifier.size(14.dp).background(Color(color), CircleShape)
                                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) }
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (portraitBusy) {
                                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Text("Separating the person…", style = MaterialTheme.typography.labelMedium)
                                        } else if (!portraitReady && error != null) {
                                            TextButton({ portraitAttempt++ }) { Text("Try again") }
                                        }
                                    }
                                } else {
                                    val aspect = (session?.source?.width ?: 1).toFloat() / (session?.source?.height ?: 1)
                                    val rotated = if ((recipe.rotationDegrees / 90) and 1 == 1) 1f / aspect else aspect
                                    EditorChoices {
                                        listOf("Original frame" to null, "35 × 45 mm" to 35f/45f,
                                            "2 × 2 in" to 1f, "33 × 48 mm" to 33f/48f).forEach { (name, ratio) ->
                                            val crop = ratio?.let { normalizedCropRectForAspect(rotated, it) }
                                            val current = recipe.cropRect
                                            val selected = if (ratio == null) current == null else current != null &&
                                                abs(rotated * (current.right - current.left) / (current.bottom - current.top) - ratio) < .005f
                                            FilterChip(selected, { state.commit(recipe.copy(cropRect = crop)) }, label = { Text(name) })
                                        }
                                    }
                                    TextButton({ selectTool(EditorTool.Crop) }) { Text("Adjust framing") }
                                }
                            }
                        }
                    }
                    EditorTool.Adjust -> {
                        EditorChoices {PhotoAdjustment.entries.forEach { choice ->FilterChip(adjustment==choice,{state.finishInteraction();adjustment=choice},modifier=Modifier.semantics {contentDescription="${choice.label} adjustment"},label={Text(choice.label)})} }
                        EditorSlider(adjustment.label,adjustment.value(recipe.adjustments),adjustment.range,
                            {state.updateInteraction(state.recipe.copy(adjustments=adjustment.apply(state.recipe.adjustments,it)))},state::finishInteraction)
                        TextButton({state.commit(recipe.copy(adjustments=PhotoAdjustments()))},enabled=recipe.adjustments!=PhotoAdjustments()) {Text("Reset adjustments")}
                    }
                    EditorTool.Crop -> {
                        val aspect=(session?.source?.width ?: 1).toFloat()/(session?.source?.height ?: 1)
                        val rotated=if(((recipe.rotationDegrees/90) and 1)==1) 1f/aspect else aspect
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CropControls.entries.forEach { page ->
                                FilterChip(cropControls == page, { cropControls = page }, label = { Text(page.label) })
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton({state.cancelInteraction();tool=EditorTool.Adjust}) {
                                Icon(Icons.Default.Close, "Cancel crop")
                            }
                            IconButton({applyCrop();tool=EditorTool.Adjust}) {
                                Icon(Icons.Default.Check, "Apply crop")
                            }
                        }
                        Crossfade(cropControls, animationSpec = tween(165), label = "crop controls") { page ->
                            Column {
                                if (page == CropControls.Frame) {
                                    EditorChoices {
                                        EditorCropPreset.entries.forEach { preset ->
                                            FilterChip(cropPreset == preset, {
                                                cropPreset = preset
                                                if (preset != EditorCropPreset.Free) {
                                                    draftCrop = preset.ratio?.let { normalizedCropRectForAspect(rotated, it) }
                                                        ?: NormalizedCropRect.Full
                                                }
                                            }, label = { Text(preset.title) })
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        TextButton({
                                            state.updateInteraction(recipe.copy(rotationDegrees = (recipe.rotationDegrees + 90) % 360))
                                            draftCrop = cropPreset.ratio?.let { normalizedCropRectForAspect(1f / rotated, it) }
                                                ?: if (cropPreset == EditorCropPreset.Free) {
                                                    NormalizedCropRect(1f - draftCrop.bottom, draftCrop.left,
                                                        1f - draftCrop.top, draftCrop.right)
                                                } else NormalizedCropRect.Full
                                        }) { Text("Rotate") }
                                        FilterChip(recipe.flipHorizontal, {
                                            state.updateInteraction(recipe.copy(flipHorizontal = !recipe.flipHorizontal))
                                        }, label = { Text("Flip H") })
                                        FilterChip(recipe.flipVertical, {
                                            state.updateInteraction(recipe.copy(flipVertical = !recipe.flipVertical))
                                        }, label = { Text("Flip V") })
                                    }
                                } else {
                                    val options = listOf("Straighten", "Perspective H", "Perspective V")
                                    EditorChoices {
                                        options.forEachIndexed { index, name ->
                                            FilterChip(geometryControl == index, { geometryControl = index }, label = { Text(name) })
                                        }
                                    }
                                    val value = when (geometryControl) {
                                        0 -> recipe.straightenDegrees
                                        1 -> recipe.perspectiveHorizontal
                                        else -> recipe.perspectiveVertical
                                    }
                                    EditorSlider(options[geometryControl], value,
                                        if (geometryControl == 0) -30f..30f else -1f..1f,
                                        onChange = { next ->
                                            state.updateInteraction(when (geometryControl) {
                                                0 -> recipe.copy(straightenDegrees = next)
                                                1 -> recipe.copy(perspectiveHorizontal = next)
                                                else -> recipe.copy(perspectiveVertical = next)
                                            })
                                        }, onFinished = {})
                                }
                            }
                        }
                    }
                    EditorTool.Filters -> {
                        EditorChoices {PhotoEditFilter.entries.forEach { filter ->FilterChip(recipe.filter==filter,{state.commit(recipe.copy(filter=filter))},label={Text(filter.displayName)})} }
                        EditorSlider("Filter strength",recipe.filterStrength,0f..1f,{state.updateInteraction(state.recipe.copy(filterStrength=it))},state::finishInteraction)
                    }
                    EditorTool.Markup,EditorTool.Privacy -> {
                        if(active==EditorTool.Markup) EditorChoices {
                            listOf(PhotoMarkupKind.Pen,PhotoMarkupKind.Arrow,PhotoMarkupKind.Rectangle,PhotoMarkupKind.Ellipse,PhotoMarkupKind.Text).forEach { kind ->
                                FilterChip(drawKind==kind,{drawKind=kind;if(kind==PhotoMarkupKind.Text) textDialog=true},label={Text(if(kind==PhotoMarkupKind.Ellipse) "Circle" else kind.name)})
                            }
                            FilterChip(drawKind==null,{drawKind=null},label={Text("Eraser")})
                        } else EditorChoices {
                            listOf(PhotoMarkupKind.Pixelate,PhotoMarkupKind.Blur).forEach { kind ->FilterChip(privacyKind==kind,{privacyKind=kind},label={Text(kind.name)})}
                        }
                        if(active==EditorTool.Privacy) EditorSlider("Mask strength",privacyStrength,.1f..1f,{privacyStrength=it},{})
                        else {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                listOf("Red" to 0xffff3b30.toInt(),"White" to android.graphics.Color.WHITE,"Black" to android.graphics.Color.BLACK,"Yellow" to 0xffffd60a.toInt(),"Blue" to 0xff0a84ff.toInt(),"Green" to 0xff30d158.toInt()).forEach { (name,color) ->
                                    val activeColor = brushColor == color
                                    Box(
                                        Modifier.weight(1f).height(48.dp)
                                            .selectable(activeColor, role = Role.RadioButton) { brushColor = color }
                                            .semantics { contentDescription = "$name brush" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(Modifier.size(28.dp).background(Color(color), CircleShape).border(
                                            if (activeColor) 3.dp else 1.dp,
                                            if (activeColor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            CircleShape
                                        ))
                                    }
                                }
                            }
                            if(drawKind==PhotoMarkupKind.Text) EditorSlider("Text size",textSize,0.02f..0.12f,{textSize=it},{})
                            else EditorSlider("Brush size",brushSize,0.003f..0.06f,{brushSize=it},{})
                        }
                    }
                }
            }
        }
        EditorToolBar(tool, enabled = !locked, onSelect = ::selectTool)
    }
    error?.let { message ->
        Surface(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top=56.dp, start=12.dp, end=12.dp),
            shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.errorContainer,
            contentColor=MaterialTheme.colorScheme.onErrorContainer) {
            Text(message,Modifier.padding(horizontal=12.dp,vertical=8.dp),style=MaterialTheme.typography.bodySmall)
        }
    }
    AnimatedVisibility(saving,enter=fadeIn(tween(120)),exit=fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.18f)).pointerInput(Unit) {
            awaitPointerEventScope {while(true) awaitPointerEvent().changes.forEach {it.consume()}}
        }.semantics {contentDescription="Saving edited copy"},contentAlignment=Alignment.Center) {
            Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp);Text("Saving copy…")
                }
            }
        }
    }
    }
    }
    if(textDialog) EditorTextDialog(text,onDismiss={textDialog=false}) {text=it;textDialog=false}
    if(resetDialog) EditorConfirmDialog("Reset edits?","You can bring them back with Undo.","Reset",{resetDialog=false}) {
        eraser.clear(); eraser.resetView(); error = null
        state.cancelInteraction();state.commit(PhotoEditRecipe());tool=EditorTool.Adjust
    }
    if(discardDialog) EditorConfirmDialog("Discard edits?",null,"Discard",{discardDialog=false},onBack)
}

@Composable
private fun EditorToolBar(
    activeTool: EditorTool,
    enabled: Boolean,
    onSelect: (EditorTool) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val buttonShape = RoundedCornerShape(14.dp)
    HorizontalDivider(color = colors.outlineVariant)
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(colors.surfaceContainerLow).padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        val rowWidth = maxOf(maxWidth, 48.dp * EditorTool.entries.size)
        val scroll = Modifier.horizontalScroll(rememberScrollState())
        Row(scroll.width(rowWidth).selectableGroup()) {
            EditorTool.entries.forEach { tool ->
                val selected = tool == activeTool
                val background by animateColorAsState(
                    if (selected) colors.secondaryContainer else Color.Transparent,
                    tween(160),
                    label = "editor tool selection"
                )
                EditorToolButton(
                    if (tool == EditorTool.Repair) "Repair" else tool.title,
                    tool.icon,
                    Modifier.weight(1f).clip(buttonShape).background(background)
                        .then(if (tool == EditorTool.Repair) Modifier.semantics { contentDescription = tool.title } else Modifier)
                        .selectable(selected, enabled = enabled, role = Role.Tab, onClick = { onSelect(tool) }),
                    when {
                        !enabled -> colors.onSurface.copy(alpha = 0.38f)
                        selected -> colors.onSecondaryContainer
                        else -> colors.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun EditorToolButton(
    title: String,
    icon: ImageVector,
    modifier: Modifier,
    color: Color
) {
    Column(
        modifier.heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = color)
        Text(title, style = MaterialTheme.typography.labelSmall, color = color, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EditorChoices(content: @Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
internal fun EditorSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange:(Float)->Unit,onFinished:()->Unit) {
    val display = when (label) {
        "Exposure" -> String.format(java.util.Locale.US, "%+.1f EV", value)
        "Straighten" -> "${value.roundToInt()}°"
        "Text size", "Brush size" -> String.format(java.util.Locale.US, "%.1f%%", value * 100)
        else -> "${if (range.start < 0f && value > 0f) "+" else ""}${(value * 100).roundToInt()}%"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(88.dp)) {
            Text(label, style=MaterialTheme.typography.labelMedium, maxLines=2)
            Text(display, style=MaterialTheme.typography.labelSmall.copy(fontFeatureSettings="tnum"),
                fontWeight=FontWeight.Medium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        GalleryValueSlider(value.coerceIn(range),onChange,Modifier.weight(1f).testTag("editor-slider-$label").semantics {contentDescription="$label slider"},
            valueRange=range,onValueChangeFinished=onFinished,hapticValue=if(label=="Exposure") ({(it*10).roundToInt()}) else null)
    }
}

@Composable
private fun EditorTextDialog(initial: String,onDismiss:()->Unit,onApply:(String)->Unit) {
    var text by remember {mutableStateOf(initial)}
    EditorModal(onDismiss) { close ->
        Text("Add text",style=MaterialTheme.typography.titleLarge)
        OutlinedTextField(text,{text=it.take(120)},label={Text("Text")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
            TextButton({close {}}) {Text("Cancel")}
            TextButton({close {onApply(text.trim())}},enabled=text.isNotBlank()) {Text("Place text")}
        }
    }
}

@Composable
private fun EditorConfirmDialog(title:String,message:String?,confirm:String,onDismiss:()->Unit,onConfirm:()->Unit) {
    EditorModal(onDismiss) {close ->
        Text(title,style=MaterialTheme.typography.titleLarge)
        message?.let {Text(it,style=MaterialTheme.typography.bodyMedium)}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
            TextButton({close {}}) {Text(if(confirm=="Discard") "Keep editing" else "Cancel")}
            TextButton({close(onConfirm)}) {Text(confirm)}
        }
    }
}

@Composable
private fun EditorModal(onDismiss:()->Unit,content:@Composable ColumnScope.((()->Unit)->Unit)->Unit) {
    val visible=remember {MutableTransitionState(false).apply {targetState=true}}
    var action by remember {mutableStateOf<(() ->Unit)?>(null)}
    val close: ((()->Unit)->Unit)={after ->action=after;visible.targetState=false}
    LaunchedEffect(visible.isIdle,visible.targetState) {
        if(visible.isIdle && !visible.targetState) {onDismiss();action?.invoke()}
    }
    Dialog(onDismissRequest={close {}}) {
        AnimatedVisibility(visible,enter=fadeIn(tween(140))+scaleIn(spring(dampingRatio=.92f,stiffness=500f),initialScale=.94f),
            exit=fadeOut(tween(140))+scaleOut(tween(140),targetScale=.97f)) {
            Surface(shape=RoundedCornerShape(28.dp),color=MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {content(close)}
            }
        }
    }
}
