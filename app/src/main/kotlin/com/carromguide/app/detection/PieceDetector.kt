package com.carromguide.app.detection

import android.graphics.Bitmap
import android.graphics.Color
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardMetrics
import com.carromguide.engine.CarromPiece
import com.carromguide.engine.PieceKind
import com.carromguide.engine.Pocket
import com.carromguide.engine.Vec2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin connected-component disc detector for carrom coins & striker.
 *
 * Samples pixels inside the calibrated board quad, segments circular blobs distinct
 * from the playing surface background, filters out corner pockets, and classifies
 * each disc as Queen (red/pink), Black (dark neutral), White (bright), or Striker (larger).
 */
object PieceDetector {

    private const val STRIKER_RADIUS_THRESHOLD = 28.5

    private data class Candidate(val piece: CarromPiece, val score: Double)

    fun detect(bitmap: Bitmap, geometry: BoardGeometry, pockets: List<Pocket>): List<CarromPiece> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 64 || h < 64) return emptyList()

        // Downscale for real-time speed while preserving coin clarity.
        val maxDim = 320
        val scale = min(1f, maxDim.toFloat() / max(w, h))
        val sw = max(32, (w * scale).toInt())
        val sh = max(32, (h * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, sw, sh, true)
        val pixels = IntArray(sw * sh)
        scaled.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (scaled !== bitmap) scaled.recycle()

        // Estimate background wood color using median samples near board quarters.
        val bgSamplesR = mutableListOf<Int>()
        val bgSamplesG = mutableListOf<Int>()
        val bgSamplesB = mutableListOf<Int>()
        for (bx in listOf(220.0, 350.0, 650.0, 780.0)) {
            for (by in listOf(220.0, 350.0, 650.0, 780.0)) {
                val p = geometry.imagePoint(Vec2(bx, by))
                val px = (p.x * scale).toInt().coerceIn(0, sw - 1)
                val py = (p.y * scale).toInt().coerceIn(0, sh - 1)
                val c = pixels[py * sw + px]
                bgSamplesR.add(Color.red(c))
                bgSamplesG.add(Color.green(c))
                bgSamplesB.add(Color.blue(c))
            }
        }
        val bgR = bgSamplesR.sorted()[bgSamplesR.size / 2]
        val bgG = bgSamplesG.sorted()[bgSamplesG.size / 2]
        val bgB = bgSamplesB.sorted()[bgSamplesB.size / 2]

        // Mark foreground pixels inside the board quad.
        val fg = BooleanArray(sw * sh)
        for (y in 0 until sh) {
            val origY = y / scale.toDouble()
            for (x in 0 until sw) {
                val origX = x / scale.toDouble()
                val bp = geometry.boardPoint(Vec2(origX, origY))
                if (bp.x < 12 || bp.x > geometry.size - 12 || bp.y < 12 || bp.y > geometry.size - 12) continue
                val c = pixels[y * sw + x]
                val dr = abs(Color.red(c) - bgR)
                val dg = abs(Color.green(c) - bgG)
                val db = abs(Color.blue(c) - bgB)
                val dist = dr + dg + db
                if (dist > 62) {
                    fg[y * sw + x] = true
                }
            }
        }

        // Flood-fill connected components.
        val visited = BooleanArray(sw * sh)
        val queue = IntArray(sw * sh)
        val pocketModels = pockets.ifEmpty { Pocket.all() }
        val candidates = mutableListOf<Candidate>()

        for (startIdx in fg.indices) {
            if (!fg[startIdx] || visited[startIdx]) continue
            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            visited[startIdx] = true

            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            var sumX = 0L
            var sumY = 0L
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var count = 0

            while (head < tail) {
                val idx = queue[head++]
                val x = idx % sw
                val y = idx / sw
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                sumX += x
                sumY += y
                val c = pixels[idx]
                sumR += Color.red(c)
                sumG += Color.green(c)
                sumB += Color.blue(c)
                count++

                if (x > 0 && fg[idx - 1] && !visited[idx - 1]) { visited[idx - 1] = true; queue[tail++] = idx - 1 }
                if (x + 1 < sw && fg[idx + 1] && !visited[idx + 1]) { visited[idx + 1] = true; queue[tail++] = idx + 1 }
                if (y > 0 && fg[idx - sw] && !visited[idx - sw]) { visited[idx - sw] = true; queue[tail++] = idx - sw }
                if (y + 1 < sh && fg[idx + sw] && !visited[idx + sw]) { visited[idx + sw] = true; queue[tail++] = idx + sw }
            }

            if (count < 16) continue
            val bw = (maxX - minX + 1).toDouble()
            val bh = (maxY - minY + 1).toDouble()
            val aspect = bw / max(1.0, bh)
            if (aspect !in 0.62..1.6) continue

            val fillRatio = count / (bw * bh)
            if (fillRatio !in 0.45..0.96) continue

            val centerPx = Vec2((sumX.toDouble() / count) / scale, (sumY.toDouble() / count) / scale)
            val radPx = ((bw + bh) / 4.0) / scale
            val centerBoard = geometry.boardPoint(centerPx)
            if (!centerBoard.isFinite || centerBoard.x !in 0.0..geometry.size || centerBoard.y !in 0.0..geometry.size) continue

            val radBoard = geometry.boardRadius(centerPx, radPx)
            if (radBoard !in 14.0..46.0) continue

            val nearPocket = pocketModels.any {
                it.center.distance(centerBoard) < it.radius + radBoard * 0.7
            }
            if (nearPocket) continue

            val avgR = sumR.toDouble() / count
            val avgG = sumG.toDouble() / count
            val avgB = sumB.toDouble() / count
            val kind = classify(radBoard, avgR, avgG, avgB)
            val normalizedRadius = if (kind == PieceKind.STRIKER) BoardMetrics.DEFAULT_STRIKER_RADIUS else BoardMetrics.DEFAULT_COIN_RADIUS
            val circularity = max(0.0, 1.0 - abs(fillRatio - Math.PI / 4.0) / 0.30)
            val score = circularity + if (kind == PieceKind.STRIKER) 0.15 else 0.0

            candidates.add(Candidate(CarromPiece(kind = kind, position = centerBoard, radius = normalizedRadius), score))
        }

        return selectPieces(candidates, geometry.size)
    }

    private fun classify(radiusBoard: Double, r: Double, g: Double, b: Double): PieceKind {
        if (radiusBoard >= STRIKER_RADIUS_THRESHOLD) return PieceKind.STRIKER
        val brightness = 0.299 * r + 0.587 * g + 0.114 * b
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val saturation = if (maxC > 1.0) (maxC - minC) / maxC else 0.0

        if (r > 70 && r > g * 1.28 && r > b * 1.28 && (r - max(g, b)) > 26 && saturation > 0.32) {
            return PieceKind.QUEEN
        }
        if (brightness < 105 && saturation < 0.45) {
            return PieceKind.BLACK
        }
        return PieceKind.WHITE
    }

    private fun selectPieces(candidates: List<Candidate>, boardSize: Double): List<CarromPiece> {
        val sorted = candidates.sortedByDescending { it.score }
        val accepted = mutableListOf<CarromPiece>()
        var strikerAccepted = false
        var coinCount = 0

        for (c in sorted) {
            val p = c.piece
            if (p.kind == PieceKind.STRIKER) {
                if (strikerAccepted) continue
            } else if (coinCount >= BoardMetrics.STANDARD_COIN_COUNT) {
                continue
            }
            val overlaps = accepted.any { it.position.distance(p.position) < (it.radius + p.radius) * 0.62 }
            if (overlaps) continue

            val clamped = p.copy(position = p.position.clamped(p.radius, boardSize - p.radius))
            accepted.add(clamped)
            if (clamped.kind == PieceKind.STRIKER) strikerAccepted = true else coinCount++
        }

        val coins = accepted.filter { it.kind != PieceKind.STRIKER }.sortedWith(compareBy({ it.position.y }, { it.position.x }))
        val strikers = accepted.filter { it.kind == PieceKind.STRIKER }
        return coins + strikers
    }
}
