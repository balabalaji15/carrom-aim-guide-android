package com.carromguide.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A two-dimensional vector used by every part of the aiming engine.
 *
 * Coordinate conventions:
 * - Board space is a square from `(0, 0)` (top-left cushion) to `(1000, 1000)`
 *   (bottom-right cushion). The Y axis grows downward, matching Android Canvas and Compose.
 * - Angles are in radians. `0` points right (`+X`), `+π/2` points down (`+Y`).
 */
data class Vec2(
    val x: Double,
    val y: Double
) {
    val lengthSquared: Double get() = x * x + y * y
    val length: Double get() = sqrt(x * x + y * y)
    val isFinite: Boolean get() = x.isFinite() && y.isFinite()

    /** Unit vector in the same direction, or [ZERO] for a degenerate vector. */
    val normalized: Vec2
        get() {
            val len = length
            return if (len > 1e-12 && len.isFinite()) Vec2(x / len, y / len) else ZERO
        }

    /** Rotated 90° clockwise in Y-down screen coordinates. */
    val perpendicular: Vec2 get() = Vec2(-y, x)

    /** Angle of the vector in radians, in `(-π, π]`. */
    val angle: Double get() = atan2(y, x)

    fun distance(to: Vec2): Double = (this - to).length
    fun dot(other: Vec2): Double = x * other.x + y * other.y
    fun cross(other: Vec2): Double = x * other.y - y * other.x

    fun rotated(radians: Double): Vec2 {
        val c = cos(radians)
        val s = sin(radians)
        return Vec2(x * c - y * s, x * s + y * c)
    }

    fun clamped(min: Double, max: Double): Vec2 =
        Vec2(GeometryMath.clamp(x, min, max), GeometryMath.clamp(y, min, max))

    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2): Vec2 = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Double): Vec2 = Vec2(x * scalar, y * scalar)
    operator fun div(scalar: Double): Vec2 =
        if (scalar != 0.0) Vec2(x / scalar, y / scalar) else ZERO
    operator fun unaryMinus(): Vec2 = Vec2(-x, -y)

    companion object {
        val ZERO = Vec2(0.0, 0.0)
    }
}

/** Small numeric helpers shared across the engine. */
object GeometryMath {
    fun clamp(value: Double, lower: Double, upper: Double): Double =
        value.coerceIn(lower, upper)

    /** Wraps an angle into `(-π, π]`. */
    fun normalizeAngle(angle: Double): Double {
        var a = angle % (2.0 * PI)
        if (a <= -PI) a += 2.0 * PI
        if (a > PI) a -= 2.0 * PI
        return a
    }

    /** Shortest signed rotation that takes [from] to [to], in `(-π, π]`. */
    fun shortestAngleDelta(from: Double, to: Double): Double = normalizeAngle(to - from)

    fun degrees(fromRadians: Double): Double = fromRadians * 180.0 / PI
    fun radians(fromDegrees: Double): Double = fromDegrees * PI / 180.0

    /** Shortest distance from a point to a finite line segment. */
    fun distanceFromPointToSegment(point: Vec2, start: Vec2, end: Vec2): Double {
        val segment = end - start
        val lenSq = segment.lengthSquared
        if (lenSq <= 1e-12) return point.distance(start)
        val t = clamp((point - start).dot(segment) / lenSq, 0.0, 1.0)
        return point.distance(start + segment * t)
    }
}
