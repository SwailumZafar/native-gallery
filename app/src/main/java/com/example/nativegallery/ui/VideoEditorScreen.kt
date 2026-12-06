@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)

package com.example.nativegallery.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.view.TextureView
import android.view.Surface
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.example.nativegallery.ui.components.GalleryValueSlider
import com.example.nativegallery.ui.components.PremiumDropdownMenu
import com.example.nativegallery.ui.components.PremiumDropdownMenuItem
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.transformer.CompositionPlayer
import com.example.nativegallery.data.*
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import java.io.File
import java.util.Locale
import kotlin.math.roundToLong

private enum class VideoTool(val title: String, val icon: ImageVector) {
    Trim("Trim", Icons.Default.ContentCut), Crop("Crop", Icons.Default.Crop),
    Adjust("Adjust", Icons.Default.Tune), Filters("Filters", Icons.Default.Filter),
    Audio("Audio", Icons.Default.MusicNote), Speed("Speed", Icons.Default.Speed),
    Text("Text", Icons.Default.TextFields), Privacy("Privacy", Icons.Default.BlurOn)
}

@Composable
internal fun VideoEditorScreen(mediaItem: MediaItem, initialPreview: Bitmap? = null, onBack: () -> Unit, onSaved: (Uri) -> Unit) {
    val context = LocalContext.current
    val repository = remember { VideoEditorRepository(context) }
    var clip by remember(mediaItem.id) { mutableStateOf<VideoEditClip?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(mediaItem.id) {
        try { clip = repository.readClip(requireNotNull(mediaItem.contentUri), mediaItem.title) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "Could not open this video." }
    }
    if (clip != null) VideoEditorWorkspace(requireNotNull(clip), repository, initialPreview, onBack, onSaved)
    else Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (error == null) CircularProgressIndicator() else Text(requireNotNull(error))
            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun VideoEditorWorkspace(initial: VideoEditClip, repository: VideoEditorRepository, initialPreview: Bitmap? = null,
    onBack: () -> Unit, onSaved: (Uri) -> Unit, onFrameSaved: (Uri) -> Unit = {}) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()
    val state = remember(initial) { VideoEditorState(VideoEditProject(listOf(initial))) }
    val project = state.project
    var tool by remember { mutableStateOf<VideoTool?>(null) }
    var adjustment by remember { mutableIntStateOf(0) }
    var audioTab by remember { mutableIntStateOf(0) }
    var textTab by remember { mutableIntStateOf(0) }
    var clipMenu by remember { mutableStateOf(false) }
    var toolPanelHeightPx by remember{mutableIntStateOf(0)}
    var previewBounds by remember{mutableStateOf(IntSize.Zero)}
    var selectedClip by remember { mutableIntStateOf(0) }
    val clipIndex = selectedClip.coerceIn(project.clips.indices)
    val clip = project.clips[clipIndex]
    var selectedText by remember { mutableIntStateOf(0) }
    var selectedRegion by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var preciseTrim by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableIntStateOf(0) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var trackingProgress by remember { mutableIntStateOf(0) }
    var trackingJob by remember { mutableStateOf<Job?>(null) }
    var importing by remember { mutableStateOf(false) }
    var savingFrame by remember { mutableStateOf(false) }
    var previewTexture by remember { mutableStateOf<TextureView?>(null) }
    val playerReleased = remember { booleanArrayOf(false) }
    var previewCover by remember { mutableStateOf<Bitmap?>(null) }
    val previewCoverAlpha = remember { Animatable(0f) }
    val retiredCovers = remember { mutableListOf<Bitmap>() }
    var thumbnailsByUri by remember { mutableStateOf<Map<String,List<Bitmap>>>(emptyMap()) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingStart by remember { mutableLongStateOf(0) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    val sessionFiles = remember { mutableListOf<File>() }
    val busy = exportJob != null || trackingJob != null || importing || savingFrame
    DisposableEffect(hostView) {
        var activityContext:Context?=hostView.context
        while(activityContext is ContextWrapper && activityContext !is Activity)activityContext=activityContext.baseContext
        val window=(activityContext as? Activity)?.window
        val mode=window?.attributes?.softInputMode
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose{if(mode!=null)window?.setSoftInputMode(mode)}
    }
    DisposableEffect(hostView,busy,playing,recorder!=null) {
        val keepAwake=hostView.keepScreenOn
        hostView.keepScreenOn=keepAwake || busy || playing || recorder!=null
        onDispose{hostView.keepScreenOn=keepAwake}
    }
    val player = remember { CompositionPlayer.Builder(context).experimentalSetEnableReplayableCache(true).build() }
    val livePreview = remember { VideoPreviewState(project) }
    val latestProject by rememberUpdatedState(project)
    val latestTool by rememberUpdatedState(tool)

    fun report(failure: Exception, fallback: String) { error = failure.message?.take(220) ?: fallback }
    fun stopRecording() {
        val active = recorder ?: return
        recorder = null; player.pause(); playing = false
        val file = recordingFile; recordingFile = null
        try {
            active.stop()
            if (file != null) scope.launch {
                try {
                    val audio = repository.readAudio(Uri.fromFile(file), "Voiceover")
                    state.commit(state.project.copy(voiceover = audio.copy(startMs = recordingStart, volume = 1f)))
                    notice = "Voiceover added"
                } catch (failure: Exception) { report(failure, "Could not add this recording.") }
            }
        } catch (_: RuntimeException) { error = "Record for at least a second before stopping."; file?.delete() }
        finally { active.release() }
    }
    fun startRecording() {
        if (recorder != null || busy) return
        player.pause(); playing = false
        val file = File.createTempFile("video-voice-", ".m4a", context.cacheDir)
        sessionFiles.add(file)
        @Suppress("DEPRECATION") val next = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioSamplingRate(44100); next.setAudioEncodingBitRate(128000)
            next.setOutputFile(file.absolutePath); next.prepare(); next.start()
            recordingFile = file; recordingStart = position; recorder = next
            player.play(); playing = true
        } catch (failure: Exception) { next.release(); file.delete(); report(failure, "Could not start recording.") }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else error = "Microphone permission is needed to record a voiceover."
    }
    fun retain(uri: Uri) { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    val importClips = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            importing = true
            scope.launch {
                try {
                    val added = uris.map { uri -> retain(uri); repository.readClip(uri) }
                    selectedClip = state.project.clips.size
                    state.commit(state.project.copy(clips = state.project.clips + added))
                    position = state.project.clipOffsetMs(selectedClip)
                    notice = "${added.size} clip${if (added.size == 1) "" else "s"} added"
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { report(failure, "Could not add these clips.") }
                finally { importing = false }
            }
        }
    }
    val importMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                try { retain(uri); state.commit(state.project.copy(music = repository.readAudio(uri).copy(loop = true))) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { report(failure, "Could not add this audio.") }
                finally { importing = false }
            }
        }
    }
    fun close() {
        if (busy) return
        if (recorder != null) { stopRecording(); return }
        state.finish(); player.pause(); playing = false
        if (state.changed) discard = true else onBack()
    }
    fun seek(time: Long) {
        if (busy || recorder != null) return
        position = time.coerceIn(0, (project.durationMs - 1).coerceAtLeast(0)); player.seekTo(position)
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                ready = true
                scope.launch { previewCoverAlpha.animateTo(0f,tween(200)) }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(failure: PlaybackException) { error = "Could not preview this edit: ${failure.errorCodeName}"; ready = false }
        }
        player.addListener(listener)
        onDispose {
            recorder?.let { runCatching { it.stop() }; it.release() }
            playerReleased[0]=true; player.release()
            sessionFiles.forEach { it.delete() }
            thumbnailsByUri.values.flatten().forEach { it.recycle() }
            previewCover?.recycle(); retiredCovers.forEach { if(!it.isRecycled) it.recycle() }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { player.pause(); playing = false; stopRecording() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(player) {
        var previous: Pair<VideoEditProject,Boolean>? = null
        snapshotFlow { latestProject to (latestTool == VideoTool.Crop) }.conflate().collectLatest { (next, cropping) ->
            try {
                livePreview.project=next
                val structure=next.playbackStructure() to cropping
                if(previous==structure){player.experimentalRedrawLastFrame();return@collectLatest}
                val wasPlaying = player.playWhenReady
                val old=previous
                if(old!=null && (old.second!=cropping || old.first.rotation!=next.rotation || old.first.flipHorizontal!=next.flipHorizontal || old.first.flipVertical!=next.flipVertical || old.first.crop!=next.crop)) {
                    val cover=previewTexture?.bitmap
                    if(cover!=null) {
                        val retired=previewCover
                        previewCover=cover;previewCoverAlpha.snapTo(1f)
                        if(retired!=null) {
                            retiredCovers.add(retired)
                            scope.launch { delay(450);retiredCovers.remove(retired);retired.recycle() }
                        }
                    }
                }
                previous=structure
                player.setComposition(repository.composition(next, preview = true, cropPreview = cropping,live=livePreview), position.coerceIn(0, next.durationMs - 1))
                player.prepare(); player.playWhenReady = wasPlaying
                delay(80)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { report(failure, "Could not update the preview.") }
        }
    }
    LaunchedEffect(player) {
        while (true) {
            if (player.isPlaying) position = player.currentPosition.coerceIn(0, latestProject.durationMs)
            if (recorder != null && position >= latestProject.durationMs - 80) stopRecording()
            delay(50)
        }
    }
    LaunchedEffect(project.clips.map{it.uri}.distinct()) {
        try {
            project.clips.distinctBy{it.uri}.forEach{item->
                if(item.uri !in thumbnailsByUri)thumbnailsByUri=thumbnailsByUri+(item.uri to repository.thumbnails(item))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Playback and precise trimming remain available. */ }
    }
    LaunchedEffect(notice) { if (notice != null) { delay(3500); notice = null } }
    BackHandler(onBack = ::close)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::close, enabled = !busy,modifier=Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close video editor",Modifier.size(20.dp)) }
                Text("Edit video", Modifier.weight(1f).padding(start=4.dp),fontSize=14.sp,fontWeight=FontWeight.Medium)
                IconButton(onClick = state::undo, enabled = state.canUndo && !busy && recorder == null,modifier=Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo video edit",Modifier.size(18.dp)) }
                IconButton(onClick = state::redo, enabled = state.canRedo && !busy && recorder == null,modifier=Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo video edit",Modifier.size(18.dp)) }
                Spacer(Modifier.width(8.dp))
                Button(enabled = ready && !busy && recorder == null,modifier=Modifier.height(32.dp),shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(horizontal=14.dp),onClick = { focus.clearFocus();keyboard?.hide();state.finish(); player.pause(); exportDialog = true }) { Text("Export",fontSize=12.sp) }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth > 680.dp && maxHeight < 600.dp
                val shortViewport = maxHeight < 460.dp
                @Composable fun Transport() {
                        Row(Modifier.fillMaxWidth().height(38.dp).padding(horizontal=10.dp), verticalAlignment=Alignment.CenterVertically) {
                            Text(videoTime(position),Modifier.widthIn(min=64.dp),fontSize=10.sp,fontFamily=FontFamily.Monospace,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            IconButton(enabled=ready && !busy,modifier=Modifier.size(36.dp),onClick={
                                state.finish()
                                if(recorder!=null) stopRecording()
                                else if(player.isPlaying) player.pause() else { if(position>=project.durationMs-100) {position=0;player.seekTo(0)}; player.play() }
                            }) {
                                AnimatedContent(playing, transitionSpec={fadeIn(tween(130))+scaleIn(tween(180)) togetherWith fadeOut(tween(90))+scaleOut(tween(120))}, label="video-play") { active ->
                                    Icon(if(active) Icons.Default.Pause else Icons.Default.PlayArrow,if(active) "Pause preview" else "Play preview",Modifier.size(24.dp))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(videoTime(project.durationMs),fontSize=10.sp,fontFamily=FontFamily.Monospace,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(enabled=ready && !busy && recorder==null,modifier=Modifier.size(36.dp),onClick={
                                player.pause(); savingFrame=true
                                scope.launch {
                                    var frame:Bitmap?=null
                                    try {
                                        delay(120)
                                        frame=previewTexture?.bitmap
                                        requireNotNull(frame) {"Wait for the preview to load before saving a frame."}
                                        val saved=repository.saveFrame(requireNotNull(frame)); onFrameSaved(saved); notice="Frame saved to Photo Lane Edits"
                                    } catch(cancelled:CancellationException){throw cancelled}
                                    catch(failure:Exception){report(failure,"Could not save this frame.")}
                                    finally{frame?.recycle();savingFrame=false}
                                }
                            }) { Icon(Icons.Default.AddPhotoAlternate,"Save video frame",Modifier.size(18.dp)) }
                        }
                }
                @Composable fun Preview(modifier: Modifier) {
                    Column(modifier) {
                        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).onSizeChanged{previewBounds=it}.graphicsLayer{
                            if(!wide && previewBounds.height>0){
                                val aspect=if(tool==VideoTool.Crop){if(project.rotation%180==0)initial.width.toFloat()/initial.height else initial.height.toFloat()/initial.width}else project.outputAspect()
                                val contentHeight=minOf(previewBounds.height.toFloat(),previewBounds.width/aspect)
                                val available=(previewBounds.height-toolPanelHeightPx).coerceAtLeast(80)
                                val fit=minOf(1f,available/contentHeight.coerceAtLeast(1f))
                                scaleX=fit;scaleY=fit;translationY=-toolPanelHeightPx/2f
                            }
                        }.clip(RoundedCornerShape(10.dp)).background(Color.Black)
                            .testTag("video-editor-preview").semantics { stateDescription = if (ready) "Preview ready" else "Loading preview" }, contentAlignment = Alignment.Center) {
                            val previewAspect=if(tool==VideoTool.Crop) {
                                if(project.rotation%180==0)initial.width.toFloat()/initial.height else initial.height.toFloat()/initial.width
                            }else project.outputAspect()
                            AndroidView(factory = { textureContext ->
                                TextureView(textureContext).apply {
                                    previewTexture=this
                                    val view=this
                                    var ownedSurface:Surface?=null
                                    surfaceTextureListener=object:TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(texture:SurfaceTexture,width:Int,height:Int) {
                                            ownedSurface?.release()
                                            val surface=Surface(texture);ownedSurface=surface
                                            if(!playerReleased[0])player.setVideoSurface(surface,androidx.media3.common.util.Size(width,height))
                                        }
                                        override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,width:Int,height:Int) {
                                            if(!playerReleased[0])ownedSurface?.let{player.setVideoSurface(it,androidx.media3.common.util.Size(width,height))}
                                        }
                                        override fun onSurfaceTextureUpdated(texture:SurfaceTexture) {}
                                        override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean {
                                            if(!playerReleased[0] && previewTexture===view)ownedSurface?.let{player.clearVideoSurface(it)}
                                            ownedSurface?.release();ownedSurface=null
                                            return true
                                        }
                                    }
                                }
                            }, modifier = Modifier.aspectRatio(previewAspect))
                            previewCover?.takeUnless{it.isRecycled}?.let { cover ->
                                Image(cover.asImageBitmap(),null,Modifier.fillMaxSize().graphicsLayer{alpha=previewCoverAlpha.value},contentScale=androidx.compose.ui.layout.ContentScale.Fit)
                            }
                            androidx.compose.animation.AnimatedVisibility(!ready && initialPreview != null, exit = fadeOut(tween(220))) {
                                initialPreview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
                            }
                            androidx.compose.animation.AnimatedVisibility(tool == VideoTool.Crop, enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
                                val sourceAspect = initial.width.toFloat() / initial.height
                                EditorCropOverlay(if (project.rotation % 180 == 0) sourceAspect else 1f/sourceAspect, project.crop, !busy) {
                                    state.update(state.project.reframe(nextCrop = it))
                                }
                            }
                            androidx.compose.animation.AnimatedVisibility(tool == VideoTool.Privacy && project.privacy.isNotEmpty(), enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
                                val regionIndex = selectedRegion.coerceIn(0, (project.privacy.size-1).coerceAtLeast(0))
                                project.privacy.getOrNull(regionIndex)?.let { region ->
                                    EditorCropOverlay(project.outputAspect(), region.rectAt(position), !busy) { rect ->
                                        state.update(state.project.copy(privacy = state.project.privacy.mapIndexed { i, value -> if (i == regionIndex) value.copy(rect=rect, tracking=emptyList()) else value }))
                                    }
                                }
                            }
                            androidx.compose.animation.AnimatedVisibility(recorder != null, Modifier.align(Alignment.TopStart), enter=fadeIn()+scaleIn(), exit=fadeOut()+scaleOut()) {
                                Surface(Modifier.padding(12.dp), color=MaterialTheme.colorScheme.errorContainer, shape=RoundedCornerShape(20.dp)) {
                                    Text("● Recording", Modifier.padding(horizontal=12.dp,vertical=6.dp), color=MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                        if(wide) Transport()
                    }
                }
                @Composable fun Controls(modifier:Modifier) {
                    Column(modifier.padding(horizontal=10.dp)) {
                        if(!wide) Transport()
                        Box(Modifier.heightIn(max=if(wide) 250.dp else if(shortViewport) 120.dp else 166.dp).fillMaxWidth().onSizeChanged{toolPanelHeightPx=it.height}.animateContentSize(spring(stiffness=500f))) {
                            AnimatedContent(tool,transitionSpec={
                                (fadeIn(tween(190,60))+slideInHorizontally(tween(240)){it/12}) togetherWith
                                    (fadeOut(tween(120))+slideOutHorizontally(tween(180)){-it/12})
                            }, label="video-tool-panel") { active ->
                                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                    if(active!=null)Row(Modifier.fillMaxWidth().height(32.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Text(active.title.uppercase(Locale.US),fontSize=10.sp,fontWeight=FontWeight.SemiBold,letterSpacing=1.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                        if(active==VideoTool.Trim)Box {
                                            VideoAction(onClick={clipMenu=true}){Text("Clip ${clipIndex+1}/${project.clips.size}");Icon(Icons.Default.KeyboardArrowDown,null,Modifier.size(14.dp))}
                                            PremiumDropdownMenu(expanded=clipMenu,onDismissRequest={clipMenu=false}) {
                                                project.clips.forEachIndexed{index,item->
                                                    PremiumDropdownMenuItem(
                                                        text={Text("${index+1}. ${item.title.take(30)}")},
                                                        trailingIcon=if(index==clipIndex) {{ Icon(Icons.Default.Check, null) }} else null,
                                                        onClick={clipMenu=false;state.finish();selectedClip=index;seek(project.clipOffsetMs(index))}
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        IconButton(onClick={focus.clearFocus();keyboard?.hide();state.finish();tool=null},modifier=Modifier.size(32.dp)){Icon(Icons.Default.Check,"Done with tool",Modifier.size(18.dp))}
                                    }
                                    when(active) {
                                        null -> Spacer(Modifier.height(0.dp))
                                        VideoTool.Trim -> {
                                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                                                Text("${videoTime(clip.startMs)} — ${videoTime(clip.endMs)}",fontSize=10.sp,fontFamily=FontFamily.Monospace,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                                VideoAction(onClick={preciseTrim=true}) {Text("Precise trim")}
                                            }
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                VideoAction(onClick={
                                                    val (index,time)=project.clipAt(position)
                                                    val split=project.split(index,time)
                                                    if(split==project) notice="Move the playhead at least 0.1 seconds from an edge."
                                                    else {state.commit(split);selectedClip=index+1}
                                                }){Text("Split")}
                                                VideoAction(onClick={importClips.launch(arrayOf("video/*"))}){Text("Add clips")}
                                                VideoAction(enabled=project.clips.size>1,onClick={state.commit(project.remove(clipIndex));selectedClip=(clipIndex-1).coerceAtLeast(0);seek(state.project.clipOffsetMs(selectedClip))}){Text("Remove clip")}
                                                IconButton(enabled=clipIndex>0,onClick={state.commit(project.move(clipIndex,-1));selectedClip=clipIndex-1;seek(state.project.clipOffsetMs(selectedClip))}){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Move clip earlier")}
                                                IconButton(enabled=clipIndex<project.clips.lastIndex,onClick={state.commit(project.move(clipIndex,1));selectedClip=clipIndex+1;seek(state.project.clipOffsetMs(selectedClip))}){Icon(Icons.AutoMirrored.Filled.ArrowForward,"Move clip later")}
                                            }
                                        }
                                        VideoTool.Crop -> {
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                listOf("Original" to null,"1:1" to 1f,"9:16" to 9f/16,"16:9" to 16f/9,"4:5" to 4f/5).forEach { (name,ratio) ->
                                                    VideoAction(onClick={
                                                        val sourceAspect=if(project.rotation%180==0) initial.width.toFloat()/initial.height else initial.height.toFloat()/initial.width
                                                        state.commit(project.reframe(nextCrop=ratio?.let{normalizedCropRectForAspect(sourceAspect,it)}?:NormalizedCropRect.Full))
                                                    }){Text(name)}
                                                }
                                            }
                                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                VideoAction(onClick={state.commit(project.reframe(nextRotation=(project.rotation+90)%360,nextCrop=NormalizedCropRect.Full))}){Text("Rotate")}
                                                VideoChoice(selected=project.flipHorizontal,onClick={state.commit(project.reframe(nextFlipH=!project.flipHorizontal))},label={Text("Flip H")})
                                                VideoChoice(selected=project.flipVertical,onClick={state.commit(project.reframe(nextFlipV=!project.flipVertical))},label={Text("Flip V")})
                                            }
                                        }
                                        VideoTool.Adjust -> {
                                            val names=listOf("Brightness","Contrast","Saturation","Warmth")
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                                                names.forEachIndexed{index,name->VideoChoice(adjustment==index,{state.finish();adjustment=index},label={Text(name)})}
                                            }
                                            val value=when(adjustment){0->project.brightness;1->project.contrast;2->project.saturation;else->project.warmth}
                                            VideoEditSlider(names[adjustment],value,-1f..1f,state::finish){v->state.update(when(adjustment){0->project.copy(brightness=v);1->project.copy(contrast=v);2->project.copy(saturation=v);else->project.copy(warmth=v)})}
                                        }
                                        VideoTool.Filters -> {
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                                VideoFilter.entries.forEach { filter -> VideoChoice(selected=project.filter==filter,onClick={state.commit(project.copy(filter=filter))},label={Text(filter.title)}) }
                                            }
                                            VideoEditSlider("Filter strength",project.filterStrength,0f..1f,state::finish){state.update(project.copy(filterStrength=it))}
                                        }
                                        VideoTool.Audio -> {
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                                                listOf("Original audio","Music","Voiceover").forEachIndexed{index,name->VideoChoice(audioTab==index,{state.finish();audioTab=index},label={Text(name)})}
                                            }
                                            when(audioTab) {
                                                0->{
                                                    VideoEditSlider("Original volume",project.volume,0f..1f,state::finish){state.update(project.copy(volume=it))}
                                                    VideoChoice(project.muted,{state.commit(project.copy(muted=!project.muted))},modifier=Modifier.semantics{contentDescription="Mute original audio"},label={Text(if(project.muted)"Original muted" else "Mute original")},leadingIcon={Icon(if(project.muted)Icons.Default.VolumeOff else Icons.Default.VolumeUp,null,Modifier.size(16.dp))})
                                                }
                                                1->{
                                                    project.music?.let { track -> VideoAudioControls("Music",track,project.durationMs,state::finish,
                                                        onChange={state.update(project.copy(music=it))},onRemove={state.commit(project.copy(music=null))}) }
                                                    VideoAction(onClick={importMusic.launch(arrayOf("audio/*"))}){Icon(Icons.Default.MusicNote,null,Modifier.size(15.dp));Spacer(Modifier.width(4.dp));Text(if(project.music==null) "Add music" else "Replace music")}
                                                }
                                                2->{
                                                    project.voiceover?.let { track -> VideoAudioControls("Voiceover",track,project.durationMs,state::finish,
                                                        onChange={state.update(project.copy(voiceover=it))},onRemove={state.commit(project.copy(voiceover=null))}) }
                                                    VideoAction(onClick={if(recorder!=null) stopRecording() else if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) startRecording() else microphone.launch(Manifest.permission.RECORD_AUDIO)}){Icon(Icons.Default.Mic,null,Modifier.size(15.dp));Spacer(Modifier.width(4.dp));Text(if(recorder!=null) "Stop recording" else "Record voiceover")}
                                                }
                                            }
                                            if(recorder!=null) Text("Recording from ${videoTime(recordingStart)} · Use headphones",fontSize=10.sp)
                                        }
                                        VideoTool.Speed -> {
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                                listOf(.25f,.5f,.75f,1f,1.5f,2f,4f).forEach { speed ->
                                                    VideoChoice(selected=project.speed==speed,onClick={
                                                        val ratio=project.speed/speed
                                                        state.commit(project.copy(speed=speed,texts=project.texts.map{it.copy(startMs=(it.startMs*ratio).toLong(),endMs=(it.endMs*ratio).toLong())},
                                                            privacy=project.privacy.map{it.copy(startMs=(it.startMs*ratio).toLong(),endMs=minOf(project.durationMs,(it.endMs)).times(ratio).toLong(),tracking=emptyList())}))
                                                        position=(position*ratio).toLong()
                                                    },label={Text("${speed}×")})
                                                }
                                            }
                                        }
                                        VideoTool.Text -> {
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                project.texts.forEachIndexed { index,_ -> VideoChoice(selected=index==selectedText,onClick={state.finish();selectedText=index},label={Text("Text ${index+1}")}) }
                                                VideoAction(enabled=project.texts.size<8,onClick={selectedText=project.texts.size;state.commit(project.copy(texts=project.texts+VideoTextOverlay("Your text",position.coerceAtMost(project.durationMs-100),project.durationMs)))}){Text("Add text")}
                                            }
                                            project.texts.getOrNull(selectedText.coerceAtMost(project.texts.lastIndex))?.let { text ->
                                                val index=selectedText.coerceAtMost(project.texts.lastIndex)
                                                fun change(next:VideoTextOverlay){state.update(state.project.copy(texts=state.project.texts.mapIndexed{i,value->if(i==index) next else value}))}
                                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                                    listOf("Content","Style","Position","Timing").forEachIndexed{tab,name->VideoChoice(textTab==tab,{focus.clearFocus();keyboard?.hide();state.finish();textTab=tab},label={Text(name)})}
                                                }
                                                when(textTab){
                                                    0->OutlinedTextField(value=text.text,onValueChange={change(text.copy(text=it.take(240)))},label={Text("Overlay text",fontSize=11.sp)},modifier=Modifier.fillMaxWidth(),textStyle=MaterialTheme.typography.bodySmall,maxLines=2,
                                                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={focus.clearFocus();keyboard?.hide();state.finish()}))
                                                    1->{
                                                        VideoEditSlider("Text size",text.size,0.025f..0.16f,state::finish){change(text.copy(size=it))}
                                                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                                            listOf("White" to -1,"Yellow" to 0xffffdc45.toInt(),"Red" to 0xffff5959.toInt()).forEach{(name,color)->VideoChoice(selected=text.color==color,onClick={change(text.copy(color=color));state.finish()},label={Text(name)})}
                                                        }
                                                    }
                                                    2->{
                                                        VideoEditSlider("Text horizontal position",text.x,0.05f..0.95f,state::finish){change(text.copy(x=it))}
                                                        VideoEditSlider("Text vertical position",text.y,0.08f..0.92f,state::finish){change(text.copy(y=it))}
                                                    }
                                                    3->VideoTimeRange("Text timing",text.startMs,text.endMs,project.durationMs,state::finish){a,b->change(text.copy(startMs=a,endMs=b))}
                                                }
                                                VideoAction(onClick={state.commit(project.copy(texts=project.texts.filterIndexed{i,_->i!=index}));selectedText=(index-1).coerceAtLeast(0)}){Text("Remove text")}
                                            }
                                        }
                                        VideoTool.Privacy -> {
                                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                project.privacy.forEachIndexed{index,_->VideoChoice(selected=index==selectedRegion,onClick={state.finish();selectedRegion=index},label={Text("Region ${index+1}")})}
                                                VideoAction(enabled=project.privacy.size<4,onClick={selectedRegion=project.privacy.size;state.commit(project.copy(privacy=project.privacy+VideoPrivacyRegion(endMs=project.durationMs)))}){Text("Add region")}
                                            }
                                            project.privacy.getOrNull(selectedRegion.coerceAtMost(project.privacy.lastIndex))?.let { region ->
                                                val index=selectedRegion.coerceAtMost(project.privacy.lastIndex)
                                                fun change(next:VideoPrivacyRegion){state.update(state.project.copy(privacy=state.project.privacy.mapIndexed{i,value->if(i==index) next else value}))}
                                                Text("Drag the box over the area to hide.",style=MaterialTheme.typography.bodySmall)
                                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                                    VideoPrivacyMode.entries.forEach{mode->VideoChoice(selected=region.mode==mode,onClick={change(region.copy(mode=mode));state.finish()},label={Text(mode.name)})}
                                                    VideoAction(onClick={state.commit(project.copy(privacy=project.privacy.filterIndexed{i,_->i!=index}));selectedRegion=(index-1).coerceAtLeast(0)}){Text("Remove")}
                                                }
                                                VideoTimeRange("Privacy timing",region.startMs,minOf(region.endMs,project.durationMs),project.durationMs,state::finish){a,b->change(region.copy(startMs=a,endMs=b,tracking=emptyList()))}
                                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                                    VideoAction(onClick={
                                                        state.finish();player.pause();trackingProgress=0
                                                        trackingJob=scope.launch {
                                                            try {
                                                                val points=repository.track(project,region){progress->scope.launch{trackingProgress=progress}}
                                                                state.commit(state.project.copy(privacy=state.project.privacy.mapIndexed{i,value->if(i==index) value.copy(tracking=points) else value}))
                                                                notice="Tracking applied. Play the full range to review it."
                                                            }catch(cancelled:CancellationException){throw cancelled}
                                                            catch(failure:Exception){report(failure,"Could not track this region.")}
                                                            finally{trackingJob=null}
                                                        }
                                                    }){Text(if(region.tracking.isEmpty()) "Track object" else "Track again")}
                                                    if(region.tracking.isNotEmpty()) VideoAction(onClick={change(region.copy(tracking=emptyList()));state.finish()}){Text("Clear tracking")}
                                                }
                                                Text("Play the range to review tracking.",fontSize=10.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        VideoEditorTimeline(project,clipIndex,position,thumbnailsByUri,tool==VideoTool.Trim,!busy && recorder==null,
                            onSeek=::seek,onSelect={selectedClip=it},onTrim={start,end->
                                val next=state.project.clips[clipIndex].trimmed(start,end)
                                state.update(state.project.copy(clips=state.project.clips.mapIndexed{i,value->if(i==clipIndex)next else value}))
                                position=state.project.clipOffsetMs(clipIndex)
                            },onFinish=state::finish)
                        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.35f),thickness=.5.dp)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                            VideoTool.entries.forEach{item->VideoToolButton(item.title,item.icon,tool==item,!busy && recorder==null){
                                focus.clearFocus();keyboard?.hide();state.finish();tool=if(tool==item)null else item
                            }}
                        }
                    }
                }
                if(wide) Row(Modifier.fillMaxSize()){Preview(Modifier.weight(1f));Controls(Modifier.weight(1f))}
                else Box(Modifier.fillMaxSize().clipToBounds()){
                    Preview(Modifier.fillMaxSize().padding(bottom=158.dp))
                    Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),color=MaterialTheme.colorScheme.background){Controls(Modifier.fillMaxWidth())}
                }
            }
            AnimatedVisibility(notice!=null,enter=fadeIn(tween(180))+expandVertically(tween(220)),exit=fadeOut(tween(140))+shrinkVertically(tween(180))) {
                Text(notice.orEmpty(),Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=8.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
            }
            AnimatedVisibility(importing || savingFrame,enter=fadeIn()+expandVertically(),exit=fadeOut()+shrinkVertically()) {LinearProgressIndicator(Modifier.fillMaxWidth())}
        }
    }
    if(discard) VideoAlertDialog(onDismissRequest={discard=false},title={Text("Discard video edits?")},text={Text("The original video is unchanged.")},
        confirmButton={TextButton(onClick={discard=false;onBack()}){Text("Discard")}},dismissButton={TextButton(onClick={discard=false}){Text("Keep editing")}})
    error?.let{ message->VideoAlertDialog(onDismissRequest={error=null},title={Text("Video editor")},text={Text(message)},confirmButton={TextButton(onClick={error=null}){Text("OK")}})}
    if(preciseTrim) VideoPreciseTrimDialog(clip,onDismiss={preciseTrim=false}){start,end->
        state.commit(project.copy(clips=project.clips.mapIndexed{i,value->if(i==clipIndex) value.trimmed(start,end) else value}));position=state.project.clipOffsetMs(clipIndex);preciseTrim=false
    }
    if(exportDialog) VideoAlertDialog(onDismissRequest={exportDialog=false},title={Text("Save edited video")},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("${videoTime(project.durationMs)} · Original stays unchanged")
            Text("Resolution",fontWeight=FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("Original" to 0,"720p" to 720,"1080p" to 1080,"2160p" to 2160).forEach{(name,height)->VideoChoice(selected=project.exportHeight==height,onClick={state.commit(project.copy(exportHeight=height))},label={Text(name)})}
            }
            Text("Quality",fontWeight=FontWeight.Medium)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("Small","Balanced","High").forEachIndexed{index,name->VideoChoice(selected=project.quality==index,onClick={state.commit(project.copy(quality=index))},label={Text(name)})}
            }
            Text("Saves to Movies / Photo Lane Edits",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(onClick={
        exportDialog=false;state.finish();exportProgress=0
        exportJob=scope.launch {
            yield()
            try {val uri=repository.export(state.project){exportProgress=it};exportJob=null;onSaved(uri)}
            catch(cancelled:CancellationException){notice="Export cancelled";throw cancelled}
            catch(failure:Exception){report(failure,"Could not save this video. Try a lower resolution.")}
            finally{exportJob=null}
        }
    }){Text("Save video")}},dismissButton={TextButton(onClick={exportDialog=false}){Text("Cancel")}})
    if(exportJob!=null || trackingJob!=null)VideoProgressDialog(trackingJob!=null,if(trackingJob!=null)trackingProgress else exportProgress){
        if(trackingJob!=null)trackingJob?.cancel()else exportJob?.cancel()
    }
}

@Composable
private fun VideoEditSlider(label:String,value:Float,range:ClosedFloatingPointRange<Float>,onFinish:()->Unit,onChange:(Float)->Unit) {
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    Column {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant);Text(String.format(Locale.US,"%.2f",value),fontSize=10.sp,fontFamily=FontFamily.Monospace)}
        GalleryValueSlider(value=value.coerceIn(range),onValueChange={focus.clearFocus();keyboard?.hide();onChange(it)},onValueChangeFinished=onFinish,valueRange=range,modifier=Modifier.semantics{contentDescription="$label slider"})
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoTimeRange(label:String,start:Long,end:Long,duration:Long,onFinish:()->Unit,onChange:(Long,Long)->Unit) {
    Text("$label · ${videoTime(start)} → ${videoTime(end)}",fontSize=10.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    VideoRangeControl(label,start.coerceIn(0,duration),end.coerceIn(0,duration),duration,onFinish,onChange)
}

@Composable
private fun VideoAudioControls(label:String,track:VideoAudioTrack,duration:Long,onFinish:()->Unit,onChange:(VideoAudioTrack)->Unit,onRemove:()->Unit) {
    var timing by remember(label){mutableStateOf(false)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(track.title.take(24),Modifier.weight(1f),fontSize=10.sp,maxLines=1)
        VideoAction(onClick={onFinish();timing=!timing}){Text(if(timing)"Volume" else "Start time")}
        if(label=="Music")VideoChoice(track.loop,{onChange(track.copy(loop=!track.loop));onFinish()},label={Text("Loop")})
        IconButton(onClick=onRemove,modifier=Modifier.size(28.dp)){Icon(Icons.Default.Close,"Remove $label",Modifier.size(15.dp))}
    }
    if(!timing)VideoEditSlider("$label volume",track.volume,0f..1f,onFinish){onChange(track.copy(volume=it))}
    else {
        Text("Starts at ${videoTime(track.startMs)}",fontSize=10.sp)
        GalleryValueSlider(value=track.startMs.toFloat().coerceIn(0f,(duration-100).toFloat()),onValueChange={onChange(track.copy(startMs=it.roundToLong()))},onValueChangeFinished=onFinish,
            valueRange=0f..(duration-100).toFloat().coerceAtLeast(1f),modifier=Modifier.semantics{contentDescription="$label start time"})
    }
}

@Composable
private fun VideoPreciseTrimDialog(clip:VideoEditClip,onDismiss:()->Unit,onApply:(Long,Long)->Unit) {
    var start by remember{mutableStateOf(String.format(Locale.US,"%.3f",clip.startMs/1000.0))}
    var end by remember{mutableStateOf(String.format(Locale.US,"%.3f",clip.endMs/1000.0))}
    val a=start.toDoubleOrNull()?.takeIf{it.isFinite()}?.times(1000)?.roundToLong()
    val b=end.toDoubleOrNull()?.takeIf{it.isFinite()}?.times(1000)?.roundToLong()
    val valid=a!=null && b!=null && a>=0 && b<=clip.durationMs && b-a>=100
    VideoAlertDialog(onDismissRequest=onDismiss,title={Text("Precise trim")},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
        OutlinedTextField(value=start,onValueChange={start=it},label={Text("Start (seconds)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        OutlinedTextField(value=end,onValueChange={end=it},label={Text("End (seconds)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        Text("Keep at least 0.1 seconds, up to ${videoTime(clip.durationMs)}.",style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(enabled=valid,onClick={onApply(requireNotNull(a),requireNotNull(b))}){Text("Apply")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

internal fun videoTime(ms:Long):String = String.format(Locale.US,"%d:%02d.%01d",ms.coerceAtLeast(0)/60000,(ms.coerceAtLeast(0)/1000)%60,(ms.coerceAtLeast(0)%1000)/100)
