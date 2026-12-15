package com.yoga.bookkeeping.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

/**
 * Uses the bundled Chinese OCR model. The bitmap and recognized text stay in memory;
 * neither the original image nor OCR output is written to app storage.
 */
object OnDeviceScreenshotRecognizer {
    fun recognize(context: Context, uri: Uri): String {
        val bitmap = decode(context, uri)
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val result = AtomicReference<Result<String>?>()
        val finished = CountDownLatch(1)
        try {
            recognizer.process(image)
                .addOnSuccessListener { recognized ->
                    result.set(Result.success(recognized.text))
                }
                .addOnFailureListener { error ->
                    result.set(Result.failure(error))
                }
                .addOnCompleteListener {
                    finished.countDown()
                }
            if (!finished.await(25, TimeUnit.SECONDS)) {
                error("本机文字识别超时，请确认截图清晰后重试")
            }
            return result.get()?.getOrThrow()?.trim().orEmpty().ifBlank {
                error("没有从截图里识别出文字，请只选择清晰的一笔付款详情")
            }
        } finally {
            recognizer.close()
            bitmap.recycle()
        }
    }

    private fun decode(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val longest = max(info.size.width, info.size.height)
            if (longest > 2400) decoder.setTargetSampleSize((longest + 1599) / 1600)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
}
