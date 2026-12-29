package com.carromguide.engine

import kotlin.math.abs

/**
 * A planar projective transform (3x3 homography).
 */
data class Homography(
    val a: Double,
    val b: Double,
    val c: Double,
    val d: Double,
    val e: Double,
    val f: Double,
    val g: Double,
    val h: Double
) {
    val isFinite: Boolean
        get() = listOf(a, b, c, d, e, f, g, h).all { it.isFinite() }

    fun apply(point: Vec2): Vec2 {
        val w = g * point.x + h * point.y + 1.0
        if (abs(w) <= 1e-12) return Vec2.ZERO
        return Vec2(
            (a * point.x + b * point.y + c) / w,
            (d * point.x + e * point.y + f) / w
        )
    }

    /** Inverts the homography, returning null if the matrix is singular. */
    fun inverted(): Homography? {
        val c11 = e - f * h
        val c12 = f * g - d
        val c13 = d * h - e * g
        val c21 = c * h - b
        val c22 = a - c * g
        val c23 = b * g - a * h
        val c31 = b * f - c * e
        val c32 = c * d - a * f
        val c33 = a * e - b * d

        val determinant = a * c11 + b * c12 + c * c13
        if (abs(determinant) <= 1e-15 || abs(c33) <= 1e-15) return null

        val inverse = Homography(
            a = c11 / c33,
            b = c21 / c33,
            c = c31 / c33,
            d = c12 / c33,
            e = c22 / c33,
            f = c32 / c33,
            g = c13 / c33,
            h = c23 / c33
        )
        return if (inverse.isFinite) inverse else null
    }

    companion object {
        val IDENTITY = Homography(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)

        /**
         * Builds the homography mapping unit square corners
         * `(0,0) -> p0`, `(1,0) -> p1`, `(1,1) -> p2`, `(0,1) -> p3`.
         */
        fun squareToQuad(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2): Homography? {
            if (!listOf(p0, p1, p2, p3).all { it.isFinite }) return null

            val dx1 = p1.x - p2.x
            val dx2 = p3.x - p2.x
            val dx3 = p0.x - p1.x + p2.x - p3.x
            val dy1 = p1.y - p2.y
            val dy2 = p3.y - p2.y
            val dy3 = p0.y - p1.y + p2.y - p3.y

            if (abs(dx3) < 1e-12 && abs(dy3) < 1e-12) {
                val affineDet = (p1.x - p0.x) * (p3.y - p0.y) - (p3.x - p0.x) * (p1.y - p0.y)
                if (abs(affineDet) <= 1e-9) return null
                val result = Homography(
                    a = p1.x - p0.x,
                    b = p3.x - p0.x,
                    c = p0.x,
                    d = p1.y - p0.y,
                    e = p3.y - p0.y,
                    f = p0.y,
                    g = 0.0,
                    h = 0.0
                )
                return if (result.isFinite) result else null
            }

            val denominator = dx1 * dy2 - dx2 * dy1
            if (abs(denominator) <= 1e-12) return null

            val g = (dx3 * dy2 - dx2 * dy3) / denominator
            val h = (dx1 * dy3 - dx3 * dy1) / denominator
            val result = Homography(
                a = p1.x - p0.x + g * p1.x,
                b = p3.x - p0.x + h * p3.x,
                c = p0.x,
                d = p1.y - p0.y + g * p1.y,
                e = p3.y - p0.y + h * p3.y,
                f = p0.y,
                g = g,
                h = h
            )
            return if (result.isFinite) result else null
        }
    }
}
