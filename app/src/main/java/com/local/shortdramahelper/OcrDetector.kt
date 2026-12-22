package com.local.shortdramahelper

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlin.math.roundToInt

/**
 * Lightweight offline ML Kit Chinese OCR wrapper.
 * Crops only the bottom bar (86%..99.5%) and upper header band (12%..34%)
 * so recognition is fast, memory-safe, and ignores moving video subtitles.
 */
class OcrDetector {
    private val recognizer = TextRecognition.getClient(
        ChineseTextRecognizerOptions.Builder().build()
    )

    fun detectFromScreenshot(
        source: Bitmap,
        onResult: (state: ScreenState, detail: String, hasAdMarker: Boolean) -> Unit
    ) {
        // Extend bottom strip slightly upward (0.81..0.995) so the small "广告" tag
        // above the bottom swipe hint bar is also captured reliably.
        val bottomCrop = cropSafe(source, 0.04f, 0.81f, 0.96f, 0.995f)
        val headerCrop = cropSafe(source, 0.02f, 0.12f, 0.98f, 0.34f)
        // Caller can recycle source immediately after this returns since crops are independent copies.

        if (bottomCrop == null && headerCrop == null) {
            onResult(ScreenState.NONE, "", false)
            return
        }

        if (bottomCrop != null) {
            recognizeStrip(bottomCrop) { bottomText ->
                bottomCrop.recycle()
                val bottomState = ScreenMatcher.classifyBottom(bottomText)
                val adMarker = ScreenMatcher.hasAdMarker(bottomText)
                if (bottomState != ScreenState.NONE || headerCrop == null) {
                    headerCrop?.recycle()
                    onResult(bottomState, bottomText, adMarker)
                } else {
                    recognizeStrip(headerCrop) { headerText ->
                        headerCrop.recycle()
                        val headerState = ScreenMatcher.classifyHeader(headerText)
                        val detail = if (headerState != ScreenState.NONE) headerText else "$bottomText | $headerText"
                        onResult(headerState, detail, adMarker || ScreenMatcher.hasAdMarker(headerText))
                    }
                }
            }
        } else if (headerCrop != null) {
            recognizeStrip(headerCrop) { headerText ->
                headerCrop.recycle()
                val headerState = ScreenMatcher.classifyHeader(headerText)
                onResult(headerState, headerText, ScreenMatcher.hasAdMarker(headerText))
            }
        }
    }

    private fun recognizeStrip(bitmap: Bitmap, onDone: (String) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                onDone(result.text.orEmpty())
            }
            .addOnFailureListener { err ->
                Log.w(TAG, "OCR failed: ${err.message}")
                onDone("")
            }
    }

    private fun cropSafe(
        src: Bitmap,
        leftRatio: Float,
        topRatio: Float,
        rightRatio: Float,
        bottomRatio: Float
    ): Bitmap? {
        return try {
            val w = src.width
            val h = src.height
            if (w < 100 || h < 200) return null
            val left = (w * leftRatio).roundToInt().coerceIn(0, w - 1)
            val top = (h * topRatio).roundToInt().coerceIn(0, h - 1)
            val right = (w * rightRatio).roundToInt().coerceIn(left + 1, w)
            val bottom = (h * bottomRatio).roundToInt().coerceIn(top + 1, h)
            val cropW = right - left
            val cropH = bottom - top
            val cropped = Bitmap.createBitmap(src, left, top, cropW, cropH)
            // Keep width <= 1080px for crisp Chinese glyphs with bounded latency
            if (cropW > MAX_STRIP_WIDTH) {
                val targetH = (cropH * (MAX_STRIP_WIDTH.toFloat() / cropW)).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(cropped, MAX_STRIP_WIDTH, targetH, true)
                cropped.recycle()
                scaled
            } else {
                cropped
            }
        } catch (t: Throwable) {
            Log.w(TAG, "cropSafe failed: ${t.message}")
            null
        }
    }

    fun close() {
        try {
            recognizer.close()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "OcrDetector"
        private const val MAX_STRIP_WIDTH = 1080
    }
}
