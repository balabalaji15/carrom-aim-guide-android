package com.carromguide.engine

import kotlin.math.abs
import kotlin.math.min

/**
 * The four corners of the carrom playing surface, clockwise from top-left.
 */
data class BoardQuad(
    val topLeft: Vec2,
    val topRight: Vec2,
    val bottomRight: Vec2,
    val bottomLeft: Vec2
) {
    val points: List<Vec2> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    val center: Vec2
        get() {
            val pts = points
            return Vec2(pts.sumOf { it.x } / 4.0, pts.sumOf { it.y } / 4.0)
        }

    val signedArea: Double
        get() {
            val p = points
            var sum = 0.0
            for (i in 0 until 4) {
                val next = (i + 1) % 4
                sum += p[i].x * p[next].y - p[next].x * p[i].y
            }
            return sum / 2.0
        }

    val area: Double get() = abs(signedArea)

    val edgeLengths: List<Double>
        get() {
            val p = points
            return (0 until 4).map { p[it].distance(p[(it + 1) % 4]) }
        }

    val shortestEdge: Double get() = edgeLengths.minOrNull() ?: 0.0
    val longestEdge: Double get() = edgeLengths.maxOrNull() ?: 0.0
    val isFinite: Boolean get() = points.all { it.isFinite }

    val isConvex: Boolean
        get() {
            val p = points
            if (!p.all { it.isFinite }) return false
            var sign = 0.0
            for (i in 0 until 4) {
                val a = p[i]
                val b = p[(i + 1) % 4]
                val c = p[(i + 2) % 4]
                val cross = (b - a).cross(c - b)
                if (abs(cross) < 1e-9) return false
                if (sign == 0.0) {
                    sign = cross
                } else if (cross * sign < 0) {
                    return false
                }
            }
            return true
        }

    fun normalized(imageSize: Vec2): BoardQuad {
        if (imageSize.x <= 0 || imageSize.y <= 0) return this
        fun norm(p: Vec2) = Vec2(p.x / imageSize.x, p.y / imageSize.y)
        return BoardQuad(norm(topLeft), norm(topRight), norm(bottomRight), norm(bottomLeft))
    }

    fun scaled(to: Vec2): BoardQuad {
        fun scale(p: Vec2) = Vec2(p.x * to.x, p.y * to.y)
        return BoardQuad(scale(topLeft), scale(topRight), scale(bottomRight), scale(bottomLeft))
    }

    fun meanCornerDistance(to: BoardQuad): Double {
        val a = points
        val b = to.points
        return (0 until 4).sumOf { a[it].distance(b[it]) } / 4.0
    }

    companion object {
        fun ordered(points: List<Vec2>): BoardQuad? {
            if (points.size != 4 || !points.all { it.isFinite }) return null
            val bySum = points.sortedBy { it.x + it.y }
            val topLeft = bySum[0]
            val bottomRight = bySum[3]
            val middle = bySum.subList(1, 3)
            val topRight = middle.maxByOrNull { it.x - it.y } ?: middle[0]
            val bottomLeft = middle.minByOrNull { it.x - it.y } ?: middle[1]
            val quad = BoardQuad(topLeft, topRight, bottomRight, bottomLeft)
            return if (quad.isConvex && quad.shortestEdge > 1e-6) quad else null
        }

        fun defaultQuad(imageSize: Vec2, coverage: Double = 0.86): BoardQuad {
            if (imageSize.x <= 0 || imageSize.y <= 0) {
                return BoardQuad(Vec2.ZERO, Vec2.ZERO, Vec2.ZERO, Vec2.ZERO)
            }
            val side = min(imageSize.x, imageSize.y) * coverage
            val minX = (imageSize.x - side) / 2.0
            val minY = (imageSize.y - side) / 2.0
            return BoardQuad(
                topLeft = Vec2(minX, minY),
                topRight = Vec2(minX + side, minY),
                bottomRight = Vec2(minX + side, minY + side),
                bottomLeft = Vec2(minX, minY + side)
            )
        }
    }
}

/**
 * Maps between canonical board units `(0..1000)` and pixel coordinates of a source image/screen.
 */
class BoardGeometry private constructor(
    val quad: BoardQuad,
    val size: Double,
    private val unitToImage: Homography,
    private val imageToUnit: Homography
) {
    fun imagePoint(fromBoard: Vec2): Vec2 =
        unitToImage.apply(Vec2(fromBoard.x / size, fromBoard.y / size))

    fun boardPoint(fromImage: Vec2): Vec2 {
        val unit = imageToUnit.apply(fromImage)
        return Vec2(unit.x * size, unit.y * size)
    }

    fun boardRadius(atImage: Vec2, imageRadius: Double): Double {
        val center = boardPoint(atImage)
        val right = boardPoint(atImage + Vec2(imageRadius, 0.0))
        val down = boardPoint(atImage + Vec2(0.0, imageRadius))
        return (right.distance(center) + down.distance(center)) / 2.0
    }

    val pixelsPerBoardUnit: Double
        get() = quad.topLeft.distance(imagePoint(Vec2(size, 0.0))) / size

    val isFinite: Boolean
        get() = quad.isFinite && unitToImage.isFinite && imageToUnit.isFinite

    companion object {
        fun create(quad: BoardQuad, size: Double = BoardMetrics.SIZE): BoardGeometry? {
            if (size <= 0 || !quad.isConvex || quad.shortestEdge <= 1e-6) return null
            val p = quad.points
            val forward = Homography.squareToQuad(p[0], p[1], p[2], p[3]) ?: return null
            val inverse = forward.inverted() ?: return null
            return BoardGeometry(quad, size, forward, inverse)
        }
    }
}

/** Fixed proportions and defaults for the carrom board model. */
object BoardMetrics {
    const val SIZE = 1000.0
    val CENTER = Vec2(500.0, 500.0)

    const val DEFAULT_COIN_RADIUS = 24.0
    const val DEFAULT_STRIKER_RADIUS = 33.0
    const val DEFAULT_POCKET_RADIUS = 40.0
    const val DEFAULT_POCKET_INSET = 46.0

    const val MIN_COIN_RADIUS = 14.0
    const val MAX_COIN_RADIUS = 38.0
    const val MIN_STRIKER_RADIUS = 18.0
    const val MAX_STRIKER_RADIUS = 48.0

    const val BASELINE_Y = 850.0
    const val TOP_BASELINE_Y = 150.0
    const val BASELINE_OFFSET = 150.0
    const val STANDARD_COIN_COUNT = 19
}
