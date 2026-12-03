@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.nativegallery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.Size
import androidx.media3.effect.*
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.*

/** The exact same composition is used for preview and export. Originals are opened read-only. */
internal class VideoEditorRepository(context: Context) {
    private val context = context.applicationContext

    suspend fun readClip(uri: Uri, title: String? = null): VideoEditClip = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            require(duration >= 100) { "This video is too short or could not be read." }
            var width = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var height = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            require(width > 0 && height > 0) { "This file does not contain a readable video." }
            if ((reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0) {
                val swap = width; width = height; height = swap
            }
            VideoEditClip(uri.toString(), title ?: displayName(uri), duration, width, height)
        } finally { reader.release() }
    }

    suspend fun readAudio(uri: Uri, title: String? = null): VideoAudioTrack = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            require(duration >= 100 && reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") { "This file does not contain readable audio." }
            VideoAudioTrack(uri.toString(), title ?: displayName(uri), duration)
        } finally { reader.release() }
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "Clip"

    private fun audioVolume(volume: Float): ChannelMixingAudioProcessor = ChannelMixingAudioProcessor().apply {
        for (channels in 1..8) putChannelMixingMatrix(ChannelMixingMatrix(channels, channels,
            FloatArray(channels * channels) { index -> if (index / channels == index % channels) volume else 0f }))
    }

    fun composition(project: VideoEditProject, preview: Boolean = false, cropPreview: Boolean = false,live:VideoPreviewState?=null): Composition {
        require(project.clips.isNotEmpty())
        val items = project.clips.map { clip ->
            val media = MediaItem.Builder().setUri(clip.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.startMs).setEndPositionMs(clip.endMs).build()
            ).build()
            val first = project.clips.first()
            EditedMediaItem.Builder(media).setDurationUs(clip.durationMs * 1000)
                .setSpeed(object : SpeedProvider {
                    override fun getSpeed(timeUs: Long) = project.speed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
                })
                .setRemoveAudio(project.muted)
                .setEffects(Effects(listOf(if(live==null)audioVolume(project.volume)else VideoPreviewGain{live.project.volume}), listOf(
                    Presentation.createForWidthAndHeight(first.width, first.height, Presentation.LAYOUT_SCALE_TO_FIT)
                ))).build()
        }
        val trackTypes = if (project.muted) setOf(C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(trackTypes).addItems(items).build())
        for ((trackIndex,track) in listOf(project.music, project.voiceover).withIndex()) {
            if(track==null)continue
            if (track.startMs >= project.durationMs) continue
            val trackBuilder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            if (track.startMs > 0) trackBuilder.addGap(track.startMs * 1000)
            // Repeat explicit items so a start delay is never repeated as part of a loop.
            var remaining = project.durationMs - track.startMs
            do {
                val length = min(remaining, track.durationMs)
                val audio = MediaItem.Builder().setUri(track.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setEndPositionMs(length).build()).build()
                trackBuilder.addItem(EditedMediaItem.Builder(audio).setDurationUs(track.durationMs * 1000).setRemoveVideo(true)
                    .setEffects(Effects(listOf(if(live==null)audioVolume(track.volume)else VideoPreviewGain{if(trackIndex==0)live.project.music?.volume?:0f else live.project.voiceover?.volume?:0f}), emptyList())).build())
                remaining -= length
            } while (track.loop && remaining > 0)
            sequences.add(trackBuilder.build())
        }
        val videoEffects = mutableListOf<Effect>()
        videoEffects.add(ScaleAndRotateTransformation.Builder()
            .setRotationDegrees(-project.rotation.toFloat())
            .setScale(if (project.flipHorizontal) -1f else 1f, if (project.flipVertical) -1f else 1f).build())
        val crop = if (cropPreview) NormalizedCropRect.Full else project.crop
        videoEffects.add(Crop(crop.left * 2 - 1, crop.right * 2 - 1, 1 - crop.bottom * 2, 1 - crop.top * 2))
        videoEffects.add(VideoColorPrivacyEffect(project,live,cropPreview))
        if ((project.texts.isNotEmpty() || live!=null) && !cropPreview) videoEffects.add(OverlayEffect(listOf(VideoTextBitmapOverlay(project,live))))
        val height = if (preview) 480 else project.exportHeight.takeIf { it > 0 }
            ?: min(2160f, (if (project.rotation % 180 == 0) project.clips.first().height else project.clips.first().width) * (crop.bottom - crop.top)).toInt().coerceAtLeast(2)
        videoEffects.add(Presentation.createForHeight((height / 2 * 2).coerceAtLeast(2)))
        return Composition.Builder(sequences).setEffects(Effects(emptyList(), videoEffects))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
    }

    suspend fun thumbnails(clip: VideoEditClip): List<Bitmap> = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, Uri.parse(clip.uri))
            (0..9).mapNotNull { index ->
                ensureActive()
                scaledFrame(reader,clip.durationMs * index / 10 * 1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,160)
            }
        } finally { reader.release() }
    }

    suspend fun export(project: VideoEditProject, onProgress: (Int) -> Unit): Uri = withContext(Dispatchers.Main.immediate) {
        val file = File.createTempFile("video-edit-", ".mp4", context.cacheDir)
        // Transformer creates its own output file.
        file.delete()
        val finished = CompletableDeferred<Unit>()
        var publishedUri: Uri? = null
        val bitrate = when (project.quality) { 0 -> 3_000_000; 2 -> 16_000_000; else -> 8_000_000 }
        val transformer = Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).setPortraitEncodingEnabled(true)
            .setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { finished.complete(Unit) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { finished.completeExceptionally(exportException) }
            }).build()
        try {
            transformer.start(composition(project), file.absolutePath)
            val holder = ProgressHolder()
            while (!finished.isCompleted) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress.coerceIn(0, 99))
                delay(120)
            }
            finished.await(); ensureActive()
            withContext(Dispatchers.IO) { publishedUri = publish(file, false) }
            ensureActive()
            onProgress(100)
            requireNotNull(publishedUri)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) {
                publishedUri?.let { context.contentResolver.delete(it, null, null) }
            }
            throw cancelled
        } finally { transformer.cancel(); file.delete() }
    }

    suspend fun saveFrame(bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val file = File.createTempFile("video-frame-", ".jpg", context.cacheDir)
        try {
            file.outputStream().use { require(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
            publish(file, true)
        } finally { file.delete() }
    }

    private fun publish(file: File, image: Boolean): Uri {
        val collection = if (image) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val name = "PhotoLane_${if (image) "Frame" else "Edit"}_${System.currentTimeMillis()}.${if (image) "jpg" else "mp4"}"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (image) "image/jpeg" else "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (image) "Pictures/Photo Lane Edits" else "Movies/Photo Lane Edits")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "Could not create the edited copy." }
        try {
            context.contentResolver.openOutputStream(uri).use { output -> file.inputStream().use { it.copyTo(requireNotNull(output)) } }
            if (Build.VERSION.SDK_INT >= 29) context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (error: Exception) { context.contentResolver.delete(uri, null, null); throw error }
    }

    /** Track a selected region in the final crop coordinates using local template matching. */
    suspend fun track(project: VideoEditProject, region: VideoPrivacyRegion, onProgress: (Int) -> Unit): List<VideoTrackPoint> = withContext(Dispatchers.Default) {
        require(OpenCVLoader.initLocal()) { "Object tracking could not start." }
        val start = region.startMs.coerceIn(0, project.durationMs - 1)
        val end = min(region.endMs, project.durationMs)
        val readers = mutableMapOf<String, MediaMetadataRetriever>()
        var template: Mat? = null
        var templateOffsetX=0
        var templateOffsetY=0
        var previous = region.rect.sanitized()
        val points = mutableListOf<VideoTrackPoint>()
        try {
            val step = max(200L, (end - start) / 1500)
            var time = start
            while (time < end) {
                ensureActive()
                val (index, sourceTime) = project.clipAt(time)
                val clip = project.clips[index]
                val reader = readers.getOrPut(clip.uri) { MediaMetadataRetriever().apply { setDataSource(context, Uri.parse(clip.uri)) } }
                val raw = scaledFrame(reader,sourceTime * 1000,MediaMetadataRetriever.OPTION_CLOSEST,480)
                    ?: error("Could not read a frame for tracking.")
                val frame = trackingFrame(raw, project); raw.recycle()
                if(context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE!=0 && time<=400){
                    File(context.cacheDir,"video-track-frame-$time.png").outputStream().use{frame.compress(Bitmap.CompressFormat.PNG,100,it)}
                }
                val color = Mat(); val gray = Mat()
                try {
                    Utils.bitmapToMat(frame, color); Imgproc.cvtColor(color, gray, Imgproc.COLOR_RGBA2GRAY)
                    val w = gray.cols(); val h = gray.rows()
                    val regionW = ((previous.right - previous.left) * w).roundToInt().coerceIn(4, w)
                    val regionH = ((previous.bottom - previous.top) * h).roundToInt().coerceIn(4, h)
                    if (template == null) {
                        // Include surrounding context so repeating textures inside an object do not drift.
                        val objectX=(previous.left*w).toInt().coerceIn(0,w-regionW)
                        val objectY=(previous.top*h).toInt().coerceIn(0,h-regionH)
                        val margin=max(5,min(regionW,regionH)/5)
                        val area = Rect(max(0,objectX-margin),max(0,objectY-margin),0,0)
                        area.width=min(w-area.x,regionW+objectX-area.x+margin)
                        area.height=min(h-area.y,regionH+objectY-area.y+margin)
                        templateOffsetX=objectX-area.x;templateOffsetY=objectY-area.y
                        val sub = gray.submat(area)
                        template = sub.clone(); sub.release()
                    } else {
                        val search = Rect(max(0, (previous.left*w-templateOffsetX-w*.2f).toInt()), max(0, (previous.top*h-templateOffsetY-h*.2f).toInt()), 0, 0)
                        search.width = min(w-search.x, template.cols()+(w*.4f).toInt())
                        search.height = min(h-search.y, template.rows()+(h*.4f).toInt())
                        val sub = gray.submat(search); val match = Mat()
                        try {
                            Imgproc.matchTemplate(sub, template, match, Imgproc.TM_SQDIFF_NORMED)
                            val result = Core.minMaxLoc(match)
                            android.util.Log.d("VideoObjectTracking","time=$time score=${result.minVal} match=${result.minLoc} previous=$previous search=$search")
                            if(context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE!=0)File(context.cacheDir,"video-track-debug.txt").appendText("time=$time score=${result.minVal} match=${result.minLoc} previous=$previous search=$search template=${template.cols()}x${template.rows()}\n")
                            require(result.minVal < .45) { "Tracking lost the object at ${time/1000} seconds. Shorten the range or select a clearer region." }
                            val left = (search.x+result.minLoc.x+templateOffsetX).toFloat()/w; val top = (search.y+result.minLoc.y+templateOffsetY).toFloat()/h
                            previous = NormalizedCropRect(left,top,left+regionW.toFloat()/w,top+regionH.toFloat()/h).sanitized()
                        } finally { sub.release(); match.release() }
                    }
                    points.add(VideoTrackPoint(time, previous))
                } finally { color.release(); gray.release(); frame.recycle() }
                onProgress(((time-start)*100/(end-start).coerceAtLeast(1)).toInt())
                time += step
            }
            require(points.isNotEmpty()) { "Choose a longer tracking range." }
            points + points.last().copy(timeMs = end)
        } finally { template?.release(); readers.values.forEach { it.release() } }
    }

    private fun scaledFrame(reader:MediaMetadataRetriever,timeUs:Long,option:Int,maxSide:Int):Bitmap? {
        // Several OEM retrievers treat zero as a request for a representative poster.
        val preciseTime=timeUs.coerceAtLeast(1)
        if(Build.VERSION.SDK_INT>=27)return reader.getScaledFrameAtTime(preciseTime,option,maxSide,maxSide)
        val full=reader.getFrameAtTime(preciseTime,option)?:return null
        val scale=min(1f,maxSide.toFloat()/max(full.width,full.height))
        val result=Bitmap.createScaledBitmap(full,(full.width*scale).toInt().coerceAtLeast(1),(full.height*scale).toInt().coerceAtLeast(1),true)
        if(result!==full)full.recycle()
        return result
    }

    private fun trackingFrame(source: Bitmap, project: VideoEditProject): Bitmap {
        val first = project.clips.first()
        val base = Bitmap.createBitmap(320, max(2, (320f * first.height / first.width).toInt()), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(base); canvas.drawColor(Color.BLACK)
        val scale = min(base.width.toFloat()/source.width,base.height.toFloat()/source.height)
        val dx=(base.width-source.width*scale)/2; val dy=(base.height-source.height*scale)/2
        canvas.drawBitmap(source,null,RectF(dx,dy,dx+source.width*scale,dy+source.height*scale),Paint(Paint.FILTER_BITMAP_FLAG))
        val matrix=Matrix().apply { postScale(if(project.flipHorizontal) -1f else 1f,if(project.flipVertical) -1f else 1f);postRotate(project.rotation.toFloat()) }
        val rotated=Bitmap.createBitmap(base,0,0,base.width,base.height,matrix,true)
        val crop=project.crop
        val x=(crop.left*rotated.width).toInt().coerceIn(0,rotated.width-1)
        val y=(crop.top*rotated.height).toInt().coerceIn(0,rotated.height-1)
        val result=Bitmap.createBitmap(rotated,x,y,((crop.right-crop.left)*rotated.width).toInt().coerceIn(1,rotated.width-x),((crop.bottom-crop.top)*rotated.height).toInt().coerceIn(1,rotated.height-y))
        if(base!==result && base!==rotated) base.recycle()
        if(rotated!==result) rotated.recycle()
        return result
    }
}

internal class VideoTextBitmapOverlay(private val initial: VideoEditProject,private val live:VideoPreviewState?=null) : BitmapOverlay() {
    private val bitmap = Bitmap.createBitmap(960, (960 / initial.outputAspect()).toInt().coerceIn(2, 3840), Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val project=live?.project?:initial
        bitmap.eraseColor(Color.TRANSPARENT)
        val time = presentationTimeUs / 1000
        project.texts.forEach { text ->
            if (time >= text.startMs && time < text.endMs) {
                paint.color = text.color
                paint.textSize = text.size * bitmap.height
                paint.alpha = (255 * min(1f, min((time-text.startMs)/140f,(text.endMs-time)/140f))).toInt().coerceIn(0,255)
                paint.setShadowLayer(3f, 0f, 2f, Color.BLACK)
                text.text.lines().take(8).forEachIndexed { index, line ->
                    canvas.drawText(line, text.x*bitmap.width, text.y*bitmap.height+index*paint.textSize*1.15f, paint)
                }
            }
        }
        return bitmap
    }
    override fun release() { super.release(); bitmap.recycle() }
}

/** Read the latest gain per buffer without stopping or rebuilding the preview. */
internal class VideoPreviewGain(private val gain:()->Float):BaseAudioProcessor(){
    override fun onConfigure(inputAudioFormat:AudioProcessor.AudioFormat):AudioProcessor.AudioFormat {
        if(inputAudioFormat.encoding!=C.ENCODING_PCM_16BIT && inputAudioFormat.encoding!=C.ENCODING_PCM_FLOAT)throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }
    override fun queueInput(inputBuffer:java.nio.ByteBuffer){
        val output=replaceOutputBuffer(inputBuffer.remaining())
        val volume=gain().coerceIn(0f,1f)
        if(inputAudioFormat.encoding==C.ENCODING_PCM_FLOAT)while(inputBuffer.remaining()>=4)output.putFloat(inputBuffer.float*volume)
        else while(inputBuffer.remaining()>=2)output.putShort((inputBuffer.short*volume).toInt().coerceIn(-32768,32767).toShort())
        output.flip()
    }
}
