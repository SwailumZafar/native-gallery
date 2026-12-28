package com.example.nativegallery.ui

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.player.GalleryVideoPlayerStore
import com.example.nativegallery.player.playbackSource
import com.example.nativegallery.ui.components.knownVideoDurationMillis
import kotlinx.coroutines.delay

internal data class ReviewVideoOptions(val autoplay: Boolean = true, val muted: Boolean = true, val loop: Boolean = true)

internal class ReviewVideo(val item: MediaItem, options: ReviewVideoOptions) : Player.Listener {
    var player by mutableStateOf<Player?>(null)
    var texture by mutableStateOf<TextureView?>(null)
    var firstFrame by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var muted by mutableStateOf(options.muted)
    var seekable by mutableStateOf(false)
    var duration by mutableLongStateOf(knownVideoDurationMillis(item) ?: 0L)
    var aspect by mutableFloatStateOf(1f)

    override fun onRenderedFirstFrame() { firstFrame = true }
    override fun onPlayerError(error: PlaybackException) { failed = true }
    @Suppress("DEPRECATION")
    override fun onVideoSizeChanged(videoSize: VideoSize) {
        val size = com.example.nativegallery.data.videoDisplayDimensions(videoSize.width, videoSize.height,
            videoSize.unappliedRotationDegrees, videoSize.pixelWidthHeightRatio) ?: return
        aspect = size.width.toFloat() / size.height
    }

    override fun onEvents(player: Player, events: Player.Events) {
        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        seekable = player.isCurrentMediaItemSeekable
        if (player.duration > 0) duration = player.duration
    }
}

// Keep exactly one lease for the active card. Preloaded cards and outgoing flights are stills.
@Composable
internal fun rememberReviewVideo(item: MediaItem?, options: ReviewVideoOptions, active: Boolean): ReviewVideo? {
    if (item == null || !item.isVideo || item.contentUri == null) return null
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val store: GalleryVideoPlayerStore = viewModel(key = "swipe-review-player")
    val video = remember(item.id, item.contentUri, options) { ReviewVideo(item, options) }
    val texture = video.texture
    if (active && texture != null) DisposableEffect(video, texture, lifecycle) {
        val lease = store.acquire(context)
        val player = lease.player
        video.player = player
        video.firstFrame = false
        video.failed = false
        player.addListener(video)
        player.setAudioAttributes(AudioAttributes.DEFAULT, !video.muted)
        player.setHandleAudioBecomingNoisy(true)
        player.volume = if (video.muted) 0f else 1f
        player.repeatMode = if (options.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.setMediaItem(playbackSource(item))
        player.setVideoTextureView(texture)
        player.playWhenReady = options.autoplay && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        player.prepare()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(video)
            player.clearVideoTextureView(texture)
            video.player = null
            video.firstFrame = false
            store.park(lease)
        }
    }
    return video
}

// A plain texture has no player gesture detector. The parent owns review swipes.
@Composable
internal fun ReviewVideoSurface(video: ReviewVideo) {
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Color.Black), Alignment.Center) {
        key(video) {
            AndroidView(factory = { TextureView(it).also { view -> video.texture = view } },
                modifier = Modifier.aspectRatio(video.aspect).testTag("review-video"),
                onRelease = { if (video.texture === it) video.texture = null })
        }
        if (!video.firstFrame || video.failed) ReviewImage(video.item, Modifier.fillMaxSize())
    }
}

@Composable
internal fun ReviewVideoControls(video: ReviewVideo) {
    key(video) { ReviewVideoControlRow(video) }
}

@Composable
private fun ReviewVideoControlRow(video: ReviewVideo) {
    val player = video.player
    var position by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player, video.playing) {
        if (player != null) do {
            position = player.currentPosition
            if (video.playing) delay(100)
        } while (video.playing)
    }
    if (video.failed) {
        Text("Couldn’t play this video", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error)
        return
    }
    val duration = video.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    val value = (scrub ?: position.toFloat()).coerceIn(0f, duration.toFloat())
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(26.dp), color = Color.Black,
        contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compactTime = maxWidth < 100.dp + (if (duration >= 3_600_000) 240.dp else 186.dp) *
                androidx.compose.ui.platform.LocalDensity.current.fontScale
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({
                    if (player != null) {
                        if (video.playing) player.pause() else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                            player.play()
                        }
                    }
                }, enabled = player != null) {
                    Icon(if (video.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (video.playing) "Pause video" else "Play video")
                }
                Text(formatPlaybackTime(value.toInt()), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                ViewerVideoSeekSlider(value, { scrub = it }, {
                    scrub?.let {
                        position = it.toLong()
                        player?.seekTo(position)
                    }
                    scrub = null
                }, 0f..duration.coerceAtLeast(1).toFloat(), video.seekable && duration > 0,
                    Modifier.weight(1f).testTag("review-video-seek"))
                if (!compactTime) Text(formatPlaybackTime(duration), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                IconButton({
                    video.muted = !video.muted
                    player?.setAudioAttributes(AudioAttributes.DEFAULT, !video.muted)
                    player?.volume = if (video.muted) 0f else 1f
                }, enabled = player != null) {
                    Icon(if (video.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        if (video.muted) "Unmute video" else "Mute video")
                }
            }
        }
    }
}
