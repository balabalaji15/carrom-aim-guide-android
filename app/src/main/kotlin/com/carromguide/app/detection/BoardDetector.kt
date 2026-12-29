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
 * Adaptive carrom board playing-surface detector for Android Bitmaps.
 *
 * Works across standard wood boards as well as themed/colored game boards:
 * 1. Samples the dominant center interior color (median R/G/B).
 * 2. Finds the row/column span with high pixel similarity to that interior surface.
 * 3. Trims outer bezel/frame edges and enforces a tight convex square playing surface.
 */
object BoardDetector {

    fun detect(bitmap: Bitmap): BoardDetectionResult {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 64 || h < 64) return BoardDetectionResult.NONE

        val sampleW = 240
        val sampleH = maxOf(64, (h.toFloat() * sampleW / w).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)

        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled !== bitmap) scaled.recycle()

        // 1. Estimate dominant board surface color using median from center region (35%..65%).
        val rSamples = ArrayList<Int>(100)
        val gSamples = ArrayList<Int>(100)
        val bSamples = ArrayList<Int>(100)
        val xStart = (sampleW * 0.30).toInt()
        val xEnd = (sampleW * 0.70).toInt()
        val yStart = (sampleH * 0.35).toInt()
        val yEnd = (sampleH * 0.65).toInt()
        val step = maxOf(1, (xEnd - xStart) / 10)
        var sy = yStart
        while (sy < yEnd) {
            var sx = xStart
            while (sx < xEnd) {
                val c = pixels[sy * sampleW + sx]
                rSamples.add(Color.red(c))
                gSamples.add(Color.green(c))
                bSamples.add(Color.blue(c))
                sx += step
            }
            sy += step
        }
        val medR = rSamples.sorted()[rSamples.size / 2]
        val medG = gSamples.sorted()[gSamples.size / 2]
        val medB = bSamples.sorted()[bSamples.size / 2]

        // 2. Mark pixels matching the playing surface interior color (or warm bright wood fallback).
        val isSurface = BooleanArray(sampleW * sampleH)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val diff = abs(r - medR) + abs(g - medG) + abs(b - medB)
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            val warmWood = lum in 115.0..248.0 && r >= b - 18
            isSurface[i] = diff < 78 || warmWood
        }

        // 3. Scan outward from image center to reject distant UI bars / HUDs.
        val midX = sampleW / 2
        val midY = sampleH / 2
        val rowThreshold = (sampleW * 0.48).toInt()
        val colThreshold = (sampleH * 0.26).toInt()

        var top = midY
        while (top > 0) {
            var count = 0
            val off = (top - 1) * sampleW
            for (x in 0 until sampleW) if (isSurface[off + x]) count++
            if (count < rowThreshold) break
            top--
        }
        var bottom = midY
        while (bottom < sampleH - 1) {
            var count = 0
            val off = (bottom + 1) * sampleW
            for (x in 0 until sampleW) if (isSurface[off + x]) count++
            if (count < rowThreshold) break
            bottom++
        }

        val scanTop = top
        val scanBottom = bottom
        val effectiveColThreshold = maxOf(12, ((scanBottom - scanTop) * 0.55).toInt())

        var left = midX
        while (left > 0) {
            var count = 0
            for (y in scanTop..scanBottom) if (isSurface[y * sampleW + (left - 1)]) count++
            if (count < effectiveColThreshold) break
            left--
        }
        var right = midX
        while (right < sampleW - 1) {
            var count = 0
            for (y in scanTop..scanBottom) if (isSurface[y * sampleW + (right + 1)]) count++
            if (count < effectiveColThreshold) break
            right++
        }

        val bw = (right - left).toDouble()
        val bh = (bottom - top).toDouble()
        if (bw < sampleW * 0.40 || bh < sampleH * 0.22) {
            return fallbackSquare(w, h)
        }
        val aspect = bw / maxOf(1.0, bh)
        if (aspect !in 0.68..1.42 && colThreshold > 0) {
            return fallbackSquare(w, h)
        }

        val scaleX = w.toDouble() / sampleW
        val scaleY = h.toDouble() / sampleH
        val cx = ((left + right) / 2.0) * scaleX
        val cy = ((top + bottom) / 2.0) * scaleY
        // Slight 2% inset so edges align to inner cushions, not outer bezel.
        val side = minOf(bw * scaleX, bh * scaleY) * 0.96
        val half = side / 2.0

        val quad = BoardQuad(
            topLeft = Vec2((cx - half).coerceIn(0.0, w.toDouble()), (cy - half).coerceIn(0.0, h.toDouble())),
            topRight = Vec2((cx + half).coerceIn(0.0, w.toDouble()), (cy - half).coerceIn(0.0, h.toDouble())),
            bottomRight = Vec2((cx + half).coerceIn(0.0, w.toDouble()), (cy + half).coerceIn(0.0, h.toDouble())),
            bottomLeft = Vec2((cx - half).coerceIn(0.0, w.toDouble()), (cy + half).coerceIn(0.0, h.toDouble()))
        )

        val squareness = 1.0 - abs(1.0 - aspect).coerceIn(0.0, 0.5)
        val confidence = (0.62 + squareness * 0.36).coerceIn(0.0, 0.98)
        return BoardDetectionResult(quad, "Adaptive board surface scan", confidence)
    }

    private fun fallbackSquare(w: Int, h: Int): BoardDetectionResult {
        val quad = BoardQuad.defaultQuad(Vec2(w.toDouble(), h.toDouble()), coverage = 0.88)
        return BoardDetectionResult(quad, "Centered default square", 0.35)
    }
}
