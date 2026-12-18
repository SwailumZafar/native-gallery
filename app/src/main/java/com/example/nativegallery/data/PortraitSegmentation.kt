package com.example.nativegallery.data

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bundled model: portraits stay on the device, including the saved full-resolution copy. */
internal object PortraitSegmentation {
    suspend fun createMask(source: Bitmap): Bitmap = withContext(Dispatchers.IO) {
        val segmenter = Segmentation.getClient(SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build())
        try {
            val result = Tasks.await(segmenter.process(InputImage.fromBitmap(source, 0)))
            val values = result.buffer
            val confidence = FloatArray(result.width * result.height)
            var foreground = 0
            for (index in confidence.indices) {
                confidence[index] = values.float.coerceIn(0f, 1f)
                if (confidence[index] > .65f) foreground++
            }
            check(foreground > confidence.size / 200) { "No person found. Try a clear portrait with the person visible." }
            PortraitMaskRefiner.create(source, result.width, result.height, confidence)
        } finally { segmenter.close() }
    }
}
