package com.example.nativegallery.data

import kotlin.math.roundToLong

internal data class VideoEditClip(
    val uri: String, val title: String, val durationMs: Long,
    val width: Int, val height: Int,
    val startMs: Long = 0, val endMs: Long = durationMs
) {
    val lengthMs: Long get() = (endMs - startMs).coerceAtLeast(1)
    fun trimmed(start: Long, end: Long) = copy(
        startMs = start.coerceIn(0, (durationMs - 100).coerceAtLeast(0)),
        endMs = end.coerceIn((start.coerceIn(0, (durationMs - 100).coerceAtLeast(0)) + 100).coerceAtMost(durationMs), durationMs)
    )
}

internal enum class VideoFilter(val title: String) { Original("Original"), Vivid("Vivid"), Mono("Mono"), Warm("Warm"), Cool("Cool"), Sepia("Sepia"), Fade("Fade") }
internal enum class VideoPrivacyMode { Pixelate, Blur }
internal class VideoPreviewState(initial:VideoEditProject) {
    @Volatile var project:VideoEditProject=initial
}
internal data class VideoTrackPoint(val timeMs: Long, val rect: NormalizedCropRect)
internal data class VideoPrivacyRegion(
    val rect: NormalizedCropRect = NormalizedCropRect(.3f, .3f, .7f, .7f),
    val mode: VideoPrivacyMode = VideoPrivacyMode.Pixelate,
    val startMs: Long = 0, val endMs: Long = Long.MAX_VALUE,
    val tracking: List<VideoTrackPoint> = emptyList()
) {
    fun rectAt(timeMs: Long): NormalizedCropRect {
        if (tracking.isEmpty()) return rect
        val next = tracking.indexOfFirst { it.timeMs > timeMs }
        if (next == 0) return tracking.first().rect
        if (next < 0) return tracking.last().rect
        val a = tracking[next - 1]; val b = tracking[next]
        val f = ((timeMs - a.timeMs).toFloat() / (b.timeMs - a.timeMs).coerceAtLeast(1)).coerceIn(0f, 1f)
        return NormalizedCropRect(a.rect.left + (b.rect.left-a.rect.left)*f, a.rect.top + (b.rect.top-a.rect.top)*f,
            a.rect.right + (b.rect.right-a.rect.right)*f, a.rect.bottom + (b.rect.bottom-a.rect.bottom)*f)
    }
}
internal data class VideoTextOverlay(
    val text: String, val startMs: Long, val endMs: Long,
    val x: Float = .5f, val y: Float = .8f, val size: Float = .065f,
    val color: Int = -1
)
internal data class VideoAudioTrack(
    val uri: String, val title: String, val durationMs: Long,
    val startMs: Long = 0, val volume: Float = .5f, val loop: Boolean = false
)
internal data class VideoEditProject(
    val clips: List<VideoEditClip>,
    val crop: NormalizedCropRect = NormalizedCropRect.Full,
    val rotation: Int = 0, val flipHorizontal: Boolean = false, val flipVertical: Boolean = false,
    val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f, val warmth: Float = 0f,
    val filter: VideoFilter = VideoFilter.Original, val filterStrength: Float = 1f,
    val speed: Float = 1f, val volume: Float = 1f, val muted: Boolean = false,
    val texts: List<VideoTextOverlay> = emptyList(), val privacy: List<VideoPrivacyRegion> = emptyList(),
    val music: VideoAudioTrack? = null, val voiceover: VideoAudioTrack? = null,
    val exportHeight: Int = 0, val quality: Int = 1
) {
    val durationMs: Long get() = (clips.sumOf { it.lengthMs } / speed).roundToLong().coerceAtLeast(1)
    fun playbackStructure()=copy(brightness=0f,contrast=0f,saturation=0f,warmth=0f,filter=VideoFilter.Original,filterStrength=1f,
        texts=emptyList(),privacy=emptyList(),volume=1f,music=music?.copy(volume=1f),voiceover=voiceover?.copy(volume=1f),exportHeight=0,quality=1)
    fun clipOffsetMs(index: Int): Long = (clips.take(index).sumOf { it.lengthMs } / speed).roundToLong()
    fun clipAt(timeMs: Long): Pair<Int, Long> {
        var remaining = (timeMs.coerceIn(0, durationMs) * speed).roundToLong()
        clips.forEachIndexed { index, clip ->
            if (remaining < clip.lengthMs || index == clips.lastIndex) return index to (clip.startMs + remaining.coerceAtMost(clip.lengthMs - 1))
            remaining -= clip.lengthMs
        }
        return 0 to 0L
    }
    fun split(index: Int, sourceMs: Long): VideoEditProject {
        val clip = clips.getOrNull(index) ?: return this
        if (sourceMs - clip.startMs < 100 || clip.endMs - sourceMs < 100) return this
        return copy(clips = clips.take(index) + listOf(clip.copy(endMs = sourceMs), clip.copy(startMs = sourceMs)) + clips.drop(index + 1))
    }
    fun remove(index: Int): VideoEditProject = if (clips.size > 1) copy(clips = clips.filterIndexed { i, _ -> i != index }) else this
    fun move(index: Int, delta: Int): VideoEditProject {
        val target = index + delta
        if (index !in clips.indices || target !in clips.indices) return this
        return copy(clips = clips.toMutableList().apply { add(target, removeAt(index)) })
    }
    fun outputAspect(): Float {
        val clip = clips.first()
        val original = clip.width.toFloat() / clip.height.coerceAtLeast(1)
        val rotated = if ((rotation / 90) % 2 == 0) original else 1f / original
        return rotated * (crop.right - crop.left) / (crop.bottom - crop.top).coerceAtLeast(.01f)
    }

    /** Keep redactions attached to their source area when the framing changes. */
    fun reframe(nextCrop: NormalizedCropRect = crop, nextRotation: Int = rotation,
        nextFlipH: Boolean = flipHorizontal, nextFlipV: Boolean = flipVertical): VideoEditProject {
        fun orient(x: Float, y: Float, r: Int, h: Boolean, v: Boolean): Pair<Float, Float> {
            val a=if(h) 1-x else x;val b=if(v) 1-y else y
            return when((r%360+360)%360){90->1-b to a;180->1-a to 1-b;270->b to 1-a;else->a to b}
        }
        fun unorient(x: Float,y: Float): Pair<Float,Float> {
            val (a,b)=when(rotation){90->y to 1-x;180->1-x to 1-y;270->1-y to x;else->x to y}
            return (if(flipHorizontal) 1-a else a) to (if(flipVertical) 1-b else b)
        }
        val safe=nextCrop.sanitized()
        fun remap(rect:NormalizedCropRect):NormalizedCropRect? {
            val points=listOf(rect.left to rect.top,rect.right to rect.top,rect.left to rect.bottom,rect.right to rect.bottom).map{(x,y)->
                val (a,b)=unorient(crop.left+x*(crop.right-crop.left),crop.top+y*(crop.bottom-crop.top))
                val (c,d)=orient(a,b,nextRotation,nextFlipH,nextFlipV)
                (c-safe.left)/(safe.right-safe.left) to (d-safe.top)/(safe.bottom-safe.top)
            }
            val left=points.minOf{it.first};val right=points.maxOf{it.first};val top=points.minOf{it.second};val bottom=points.maxOf{it.second}
            if(right<=0 || left>=1 || bottom<=0 || top>=1)return null
            return NormalizedCropRect(left.coerceIn(0f,1f),top.coerceIn(0f,1f),right.coerceIn(0f,1f),bottom.coerceIn(0f,1f)).sanitized(.01f)
        }
        return copy(crop=safe,rotation=nextRotation,flipHorizontal=nextFlipH,flipVertical=nextFlipV,
            privacy=privacy.mapNotNull{region->remap(region.rect)?.let{mapped->region.copy(rect=mapped,tracking=region.tracking.mapNotNull{point->remap(point.rect)?.let{point.copy(rect=it)}})}})
    }
}
