package com.example.nativegallery.data

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Only the pinned model is fetched. The inference API never receives a URL or a photo URI. */
internal object RepairModel {
    private const val URL_PATH = "https://huggingface.co/andraniksargsyan/migan/resolve/406830d0fa60666da0071c342ad2fbc8f30c5c64/migan_pipeline_v2.onnx"
    private const val SHA256 = "6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b"
    fun file(context: Context) = File(context.noBackupFilesDir, "migan-v2.onnx")

    suspend fun download(context: Context, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val destination = file(context)
        val temp = File.createTempFile("repair", ".part", destination.parentFile)
        val connection = URL(URL_PATH).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 25_000
            check(connection.responseCode == 200)
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        check(bytes <= 30_000_000L)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        progress((bytes / 28_100_000f).coerceAtMost(.99f))
                    }
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it) } == SHA256)
            ensureActive()
            check(temp.renameTo(destination))
        } finally {
            connection.disconnect()
            temp.delete()
        }
    }

    // MI-GAN pipeline v2 accepts planar byte RGB and a mask with 0 for the hole.
    fun fill(bitmap: Bitmap, mask: IntArray, model: File) {
        val width = bitmap.width
        val height = bitmap.height
        val count = width * height
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val rgb = ByteBuffer.allocateDirect(count * 3)
        val keep = ByteBuffer.allocateDirect(count)
        for (i in pixels.indices) {
            val c = pixels[i]
            rgb.put(i, (c ushr 16).toByte())
            rgb.put(i + count, (c ushr 8).toByte())
            rgb.put(i + 2 * count, c.toByte())
            keep.put(i, if ((mask[i] ushr 24) > 0) 0.toByte() else (-1).toByte())
        }
        val env = OrtEnvironment.getEnvironment()
        fun tensor(data: ByteBuffer, channels: Long) = OnnxTensor.createTensor(
            env, data, longArrayOf(1, channels, height.toLong(), width.toLong()), OnnxJavaType.UINT8
        )
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            options.setInterOpNumThreads(1)
            env.createSession(model.absolutePath, options).use { session ->
                tensor(rgb, 3).use { image ->
                    tensor(keep, 1).use { selection ->
                        session.run(mapOf("image" to image, "mask" to selection)).use { out ->
                            val result = (out[0] as OnnxTensor).byteBuffer
                            check(result.remaining() == count * 3)
                            for (i in pixels.indices) {
                                if ((mask[i] ushr 24) == 0) continue
                                pixels[i] = android.graphics.Color.rgb(result[i].toInt() and 255,
                                    result[i + count].toInt() and 255, result[i + 2 * count].toInt() and 255)
                            }
                        }
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }
}
