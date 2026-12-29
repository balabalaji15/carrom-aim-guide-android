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
 * Pure Kotlin connected-component disc detector tuned for real Carrom Pool / Disc Pool screenshots:
 * - Adaptive 5x5 median wood/surface color sampling.
 * - Bevel-tolerant roundness filtering (keeps glossy white/black/red coins, drops text/UI blobs).
 * - Baseline-aware largest-disc Striker locking (supports red/gold/patterned strikers with no rigid pixel floor).
 */
object PieceDetector {

    private data class Candidate(
        val position: Vec2,
        val measuredRadius: Double,
        val avgR: Double,
        val avgG: Double,
        val avgB: Double,
        val score: Double
    )

    fun detect(bitmap: Bitmap, geometry: BoardGeometry, pockets: List<Pocket>): List<CarromPiece> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 64 || h < 64) return emptyList()

        val maxDim = 420
        val scale = min(1f, maxDim.toFloat() / max(w, h))
        val sw = max(32, (w * scale).toInt())
        val sh = max(32, (h * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, sw, sh, true)
        val pixels = IntArray(sw * sh)
        scaled.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (scaled !== bitmap) scaled.recycle()

        // 5x5 median background sample across interior of the board.
        val bgRList = ArrayList<Int>(25)
        val bgGList = ArrayList<Int>(25)
        val bgBList = ArrayList<Int>(25)
        val grid = listOf(190.0, 345.0, 500.0, 655.0, 810.0)
        for (bx in grid) {
            for (by in grid) {
                val p = geometry.imagePoint(Vec2(bx, by))
                val px = (p.x * scale).toInt().coerceIn(0, sw - 1)
                val py = (p.y * scale).toInt().coerceIn(0, sh - 1)
                val c = pixels[py * sw + px]
                bgRList.add(Color.red(c))
                bgGList.add(Color.green(c))
                bgBList.add(Color.blue(c))
            }
        }
        val bgR = bgRList.sorted()[bgRList.size / 2]
        val bgG = bgGList.sorted()[bgGList.size / 2]
        val bgB = bgBList.sorted()[bgBList.size / 2]
        val bgLum = 0.299 * bgR + 0.587 * bgG + 0.114 * bgB

        // Foreground mask inside the board quad.
        val fg = BooleanArray(sw * sh)
        for (y in 0 until sh) {
            val origY = y / scale.toDouble()
            val rowOff = y * sw
            for (x in 0 until sw) {
                val origX = x / scale.toDouble()
                val bp = geometry.boardPoint(Vec2(origX, origY))
                if (bp.x < 12 || bp.x > geometry.size - 12 || bp.y < 12 || bp.y > geometry.size - 12) continue
                val c = pixels[rowOff + x]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val colorDist = abs(r - bgR) + abs(g - bgG) + abs(b - bgB)
                val lumDiff = abs((0.299 * r + 0.587 * g + 0.114 * b) - bgLum)
                // Ignore subtle wood grain lines; capture white, black, red, and striker discs.
                if (colorDist > 58 || lumDiff > 36.0) {
                    fg[rowOff + x] = true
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

            if (count < 14) continue
            val bw = (maxX - minX + 1).toDouble()
            val bh = (maxY - minY + 1).toDouble()
            val aspect = bw / max(1.0, bh)
            // Keep round discs (allowing slight bevel/shadow distortion).
            if (aspect !in 0.72..1.38) continue

            val fillRatio = count / (bw * bh)
            if (fillRatio !in 0.54..0.95) continue

            val centerPx = Vec2((sumX.toDouble() / count) / scale, (sumY.toDouble() / count) / scale)
            val radPx = ((bw + bh) / 4.0) / scale
            val centerBoard = geometry.boardPoint(centerPx)
            if (!centerBoard.isFinite || centerBoard.x !in 0.0..geometry.size || centerBoard.y !in 0.0..geometry.size) continue

            val radBoard = geometry.boardRadius(centerPx, radPx)
            if (radBoard !in 12.0..58.0) continue

            // Ignore painted corner pockets.
            val nearPocket = pocketModels.any {
                it.center.distance(centerBoard) < it.radius + radBoard * 0.62
            }
            if (nearPocket) continue

            // Ignore the 4 painted baseline end-circles (static orange/red dots at corners of baselines).
            val isStaticBaselineDot =
                (abs(centerBoard.y - 150.0) < 35.0 || abs(centerBoard.y - 850.0) < 35.0) &&
                    (abs(centerBoard.x - 165.0) < 35.0 || abs(centerBoard.x - 835.0) < 35.0)
            if (isStaticBaselineDot) continue

            val circularity = max(0.0, 1.0 - abs(fillRatio - Math.PI / 4.0) / 0.28)
            if (circularity < 0.35) continue

            candidates.add(
                Candidate(
                    position = centerBoard,
                    measuredRadius = radBoard,
                    avgR = sumR.toDouble() / count,
                    avgG = sumG.toDouble() / count,
                    avgB = sumB.toDouble() / count,
                    score = circularity
                )
            )
        }

        return selectAndClassify(candidates, geometry.size)
    }

    private fun selectAndClassify(candidates: List<Candidate>, boardSize: Double): List<CarromPiece> {
        if (candidates.isEmpty()) return emptyList()

        // Deduplicate overlapping discs, preferring cleaner circular blobs.
        val deduped = mutableListOf<Candidate>()
        for (c in candidates.sortedWith(compareByDescending<Candidate> { it.score }.thenByDescending { it.measuredRadius })) {
            val overlaps = deduped.any {
                it.position.distance(c.position) < (it.measuredRadius + c.measuredRadius) * 0.56
            }
            if (!overlaps) deduped.add(c)
        }

        // Pick Striker accurately:
        // 1. Prefer the player's bottom baseline band (y 77%..92%) with realistic single-disc radius (20..46).
        // 2. Fall back to top baseline band (y 8%..23%) only if no bottom-baseline striker is found.
        // 3. Reject huge merged coin clusters (>46) and tiny specks (<20).
        val validStrikerPool = deduped.filter { c ->
            c.measuredRadius in 20.0..46.0 &&
                c.position.x in (boardSize * 0.14)..(boardSize * 0.86) &&
                c.score >= 0.42
        }
        val bottomBaselinePool = validStrikerPool.filter { it.position.y in (boardSize * 0.77)..(boardSize * 0.92) }
        val topBaselinePool = validStrikerPool.filter { it.position.y in (boardSize * 0.08)..(boardSize * 0.23) }

        val strikerCandidate = when {
            bottomBaselinePool.isNotEmpty() -> bottomBaselinePool.maxByOrNull { it.measuredRadius * 0.7 + it.score * 18.0 }
            topBaselinePool.isNotEmpty() -> topBaselinePool.maxByOrNull { it.measuredRadius * 0.7 + it.score * 18.0 }
            else -> {
                val sortedRadii = deduped.map { it.measuredRadius }.sorted()
                val medianRadius = sortedRadii[sortedRadii.size / 2]
                validStrikerPool.maxByOrNull { it.measuredRadius }
                    ?.takeIf { it.measuredRadius >= medianRadius * 1.18 }
            }
        }

        val accepted = mutableListOf<CarromPiece>()
        var coinCount = 0

        for (c in deduped) {
            val isStriker = c === strikerCandidate
            if (!isStriker && coinCount >= BoardMetrics.STANDARD_COIN_COUNT) continue

            val kind = if (isStriker) {
                PieceKind.STRIKER
            } else {
                classifyCoin(c.avgR, c.avgG, c.avgB)
            }
            val normalizedRadius = if (isStriker) {
                BoardMetrics.DEFAULT_STRIKER_RADIUS
            } else {
                BoardMetrics.DEFAULT_COIN_RADIUS
            }
            val clampedPos = c.position.clamped(normalizedRadius, boardSize - normalizedRadius)
            accepted.add(CarromPiece(kind = kind, position = clampedPos, radius = normalizedRadius))
            if (!isStriker) coinCount++
        }

        val coins = accepted.filter { it.kind != PieceKind.STRIKER }
            .sortedWith(compareBy({ it.position.y }, { it.position.x }))
        val strikers = accepted.filter { it.kind == PieceKind.STRIKER }
        return coins + strikers
    }

    private fun classifyCoin(r: Double, g: Double, b: Double): PieceKind {
        val brightness = 0.299 * r + 0.587 * g + 0.114 * b
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val saturation = if (maxC > 1.0) (maxC - minC) / maxC else 0.0

        // Queen / Red coin
        if (r > 72 && r > g * 1.25 && r > b * 1.20 && (r - max(g, b)) > 24 && saturation > 0.28) {
            return PieceKind.QUEEN
        }
        // Black coin (dark & low saturation)
        if (brightness < 112 && saturation < 0.45) {
            return PieceKind.BLACK
        }
        return PieceKind.WHITE
    }
}
