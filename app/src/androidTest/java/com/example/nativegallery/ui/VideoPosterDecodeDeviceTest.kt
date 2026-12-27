package com.example.nativegallery.ui

import android.content.ContentUris
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import androidx.test.platform.app.InstrumentationRegistry
import com.example.nativegallery.data.VideoFrameDecoder
import com.example.nativegallery.ui.components.VideoThumbnailDecoder
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in, offscreen check of the compatibility decoder. No gallery cache or UI is involved. */
class VideoPosterDecodeDeviceTest {
    @Test fun missingMetadataFramesAcrossContainers() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("realLibraryVideoChecks") == "true")
        val album = args.getString("sampleAlbum")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val counts = mutableMapOf<String, Int>()
        val samples = mutableListOf<Pair<String, Long>>()
        context.contentResolver.query(collection,
            arrayOf("_id", "bucket_display_name", "mime_type", "duration", "width", "height"),
            "_size > 0", null, "date_modified DESC, _id DESC")?.use { cursor ->
            while (cursor.moveToNext()) {
                if (album != null && !album.equals(cursor.getString(1), true)) continue
                if (cursor.getLong(3) > 0 || (cursor.getInt(4) > 0 && cursor.getInt(5) > 0)) continue
                val mime = cursor.getString(2).orEmpty()
                val count = counts[mime] ?: 0
                if (count >= 3) continue
                counts[mime] = count + 1
                samples.add(mime to cursor.getLong(0))
            }
        }
        assumeTrue(samples.isNotEmpty())
        val worker = Handler(VideoThumbnailDecoder.applicationLooper).asCoroutineDispatcher()
        var success = 0
        runBlocking {
            for ((mime, id) in samples) {
                val uri = ContentUris.withAppendedId(collection, id)
                val texture = SurfaceTexture(false)
                try {
                    val start = SystemClock.elapsedRealtime()
                    val frame = withContext(worker) {
                        withTimeoutOrNull(2_500L) {
                            VideoThumbnailDecoder.renderPoster(context, uri, Surface(texture), 384)
                        }
                    }
                    val elapsed = SystemClock.elapsedRealtime() - start
                    val dark = frame?.let(VideoFrameDecoder::isFrameTooDark)
                    if (frame != null) {
                        success++
                        frame.recycle()
                    }
                    instrumentation.sendStatus(0, Bundle().apply {
                        putString("stream", "\nmime=$mime frameMs=$elapsed dark=$dark\n")
                    })
                } finally {
                    texture.release()
                }
            }
        }
        assertTrue("No decodable frames among the sampled videos", success > 0)
    }
}
