package com.carromguide.app.detection

import android.graphics.Bitmap
import android.graphics.Color
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.Vec2
import kotlin.math.abs

data class BoardDetectionResult(
    val quad: BoardQuad?,
    val source: String,
    val confidence: Double
) {
    companion object {
        val NONE = BoardDetectionResult(null, "None", 0.0)
    }
}

/**
 * Pure Kotlin carrom board outline detector for Android Bitmaps.
 *
 * Scans horizontal and vertical brightness/warmth profiles to find the large square
 * playing surface (typically lighter wood/cream interior bordered by darker frame).
 */
object BoardDetector {

    fun detect(bitmap: Bitmap): BoardDetectionResult {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 64 || h < 64) return BoardDetectionResult.NONE

        val sampleW = 160
        val sampleH = maxOf(64, (h.toFloat() * sampleW / w).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)

        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled !== bitmap) scaled.recycle()

        // Identify bright/board-like pixels (wood/cream playing surface).
        val isBoard = BooleanArray(sampleW * sampleH)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            val warm = (r >= b - 15)
            isBoard[i] = lum in 110.0..248.0 && warm
        }

        // Find bounding box where row/col density exceeds threshold.
        val rowThreshold = (sampleW * 0.42).toInt()
        val colThreshold = (sampleH * 0.28).toInt()

        var top = -1
        var bottom = -1
        for (y in 0 until sampleH) {
            var count = 0
            val rowOff = y * sampleW
            for (x in 0 until sampleW) if (isBoard[rowOff + x]) count++
            if (count >= rowThreshold) {
                if (top == -1) top = y
                bottom = y
            }
        }

        var left = -1
        var right = -1
        for (x in 0 until sampleW) {
            var count = 0
            for (y in 0 until sampleH) if (isBoard[y * sampleW + x]) count++
            if (count >= colThreshold) {
                if (left == -1) left = x
                right = x
            }
        }

        if (top == -1 || bottom == -1 || left == -1 || right == -1) {
            return fallbackSquare(w, h)
        }

        val bw = (right - left).toDouble()
        val bh = (bottom - top).toDouble()
        val aspect = bw / maxOf(1.0, bh)
        if (bw < sampleW * 0.35 || bh < sampleH * 0.25 || aspect !in 0.65..1.45) {
            return fallbackSquare(w, h)
        }

        // Force near-square playing surface centred on detected box.
        val scaleX = w.toDouble() / sampleW
        val scaleY = h.toDouble() / sampleH
        val cx = ((left + right) / 2.0) * scaleX
        val cy = ((top + bottom) / 2.0) * scaleY
        val side = minOf(bw * scaleX, bh * scaleY) * 0.96
        val half = side / 2.0

        val quad = BoardQuad(
            topLeft = Vec2((cx - half).coerceIn(0.0, w.toDouble()), (cy - half).coerceIn(0.0, h.toDouble())),
            topRight = Vec2((cx + half).coerceIn(0.0, w.toDouble()), (cy - half).coerceIn(0.0, h.toDouble())),
            bottomRight = Vec2((cx + half).coerceIn(0.0, w.toDouble()), (cy + half).coerceIn(0.0, h.toDouble())),
            bottomLeft = Vec2((cx - half).coerceIn(0.0, w.toDouble()), (cy + half).coerceIn(0.0, h.toDouble()))
        )

        val squareness = 1.0 - abs(1.0 - aspect).coerceIn(0.0, 0.5)
        val confidence = (0.55 + squareness * 0.4).coerceIn(0.0, 0.98)
        return BoardDetectionResult(quad, "Auto surface scan", confidence)
    }

    private fun fallbackSquare(w: Int, h: Int): BoardDetectionResult {
        val quad = BoardQuad.defaultQuad(Vec2(w.toDouble(), h.toDouble()), coverage = 0.88)
        return BoardDetectionResult(quad, "Centered default square", 0.35)
    }
}
