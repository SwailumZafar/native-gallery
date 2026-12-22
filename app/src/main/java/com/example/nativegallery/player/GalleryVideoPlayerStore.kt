package com.example.nativegallery.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import com.example.nativegallery.ui.components.GalleryImageWorkScheduler
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One foreground player, with a short idle lease for rapid close/reopen gestures. */
@OptIn(UnstableApi::class)
internal class GalleryVideoPlayerStore : ViewModel() {
    data class Lease(val player: ExoPlayer, val generation: Long)
    private var player: ExoPlayer? = null
    private var generation = 0L
    private var cleanup: Job? = null

    fun acquire(context: Context): Lease {
        cleanup?.cancel()
        cleanup = null
        generation++
        val current = player ?: ExoPlayer.Builder(context.applicationContext,
            galleryVideoRenderersFactory(context.applicationContext))
            .setMediaSourceFactory(galleryVideoMediaSourceFactory(context.applicationContext))
            .setLoadControl(DefaultLoadControl.Builder()
                // Local files need no network cushion before playback can begin.
                .setBufferDurationsMs(5_000, 15_000, 250, 500)
                // Keep the recent keyframe so reopening a clip can seek back without refilling.
                .setBackBuffer(5_000, true).setPrioritizeTimeOverSizeThresholds(true).build())
            .build().also { player = it }
        return Lease(current, generation)
    }

    /** Start local I/O during the opening spring. No surface, audio focus or autoplay
     * until the viewer takes ownership. A cancelled gesture leaves a normal idle lease. */
    fun prime(context: Context, item: MediaItem) {
        if (!item.isVideo || item.contentUri == null) return
        val lease = acquire(context)
        park(lease)
        lease.player.apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            val source = playbackSource(item)
            if (!canReuse(source)) {
                setMediaItem(source)
                prepare()
            }
        }
    }

    fun park(lease: Lease) {
        if (lease.generation != generation || player !== lease.player) return
        lease.player.playWhenReady = false
        lease.player.pause()
        lease.player.volume = 0f
        cleanup?.cancel()
        cleanup = viewModelScope.launch {
            // Codec release can block. Never schedule it in the middle of the closing spring.
            GalleryImageWorkScheduler.awaitIdle()
            delay(15_000L)
            GalleryImageWorkScheduler.awaitIdle()
            if (lease.generation == generation && player === lease.player) {
                player = null
                lease.player.release()
            }
        }
    }

    override fun onCleared() {
        cleanup?.cancel()
        player?.release()
        player = null
    }
}

internal fun playbackSource(item: MediaItem): androidx.media3.common.MediaItem =
    androidx.media3.common.MediaItem.Builder()
        .setUri(requireNotNull(item.contentUri))
        .apply { item.mimeType?.takeIf { it.isNotBlank() }?.let(::setMimeType) }
        .build()

internal fun Player.canReuse(source: androidx.media3.common.MediaItem): Boolean =
    currentMediaItem == source && playbackState != Player.STATE_IDLE && playerError == null
