package com.carromguide.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Ready-made piece arrangements used for fallbacks, demo board, and tests. */
object BoardLayouts {

    /**
     * Standard carrom "flower": 1 queen, 9 white, 9 black, and 1 striker.
     */
    fun standard(
        coinRadius: Double = BoardMetrics.DEFAULT_COIN_RADIUS,
        strikerRadius: Double = BoardMetrics.DEFAULT_STRIKER_RADIUS,
        strikerPosition: Vec2? = null,
        size: Double = BoardMetrics.SIZE
    ): List<CarromPiece> {
        val center = Vec2(size / 2.0, size / 2.0)
        val spacing = coinRadius * 2.0 + max(0.4, coinRadius * 0.025)
        val pieces = mutableListOf<CarromPiece>()

        pieces.add(CarromPiece(kind = PieceKind.QUEEN, position = center, radius = coinRadius))

        val innerKinds = listOf(
            PieceKind.BLACK, PieceKind.WHITE, PieceKind.BLACK,
            PieceKind.WHITE, PieceKind.BLACK, PieceKind.WHITE
        )
        for (index in 0 until 6) {
            val angle = index * (PI / 3.0)
            val pos = center + Vec2(cos(angle), sin(angle)) * spacing
            pieces.add(CarromPiece(kind = innerKinds[index], position = pos, radius = coinRadius))
        }

        val outerKinds = listOf(
            PieceKind.BLACK, PieceKind.WHITE, PieceKind.BLACK, PieceKind.WHITE,
            PieceKind.BLACK, PieceKind.WHITE, PieceKind.BLACK, PieceKind.WHITE,
            PieceKind.BLACK, PieceKind.WHITE, PieceKind.BLACK, PieceKind.WHITE
        )
        for (index in 0 until 12) {
            val angle = (index + 0.5) * (PI / 6.0)
            val pos = center + Vec2(cos(angle), sin(angle)) * spacing * 2.0
            pieces.add(CarromPiece(kind = outerKinds[index], position = pos, radius = coinRadius))
        }

        val strikerStart = strikerPosition ?: Vec2(center.x, (size / BoardMetrics.SIZE) * BoardMetrics.BASELINE_Y)
        pieces.add(CarromPiece(kind = PieceKind.STRIKER, position = strikerStart, radius = strikerRadius))
        return pieces
    }

    fun makeCoin(
        kind: PieceKind,
        near: Vec2 = Vec2(500.0, 500.0),
        existing: List<CarromPiece> = emptyList(),
        radius: Double = BoardMetrics.DEFAULT_COIN_RADIUS,
        size: Double = BoardMetrics.SIZE
    ): CarromPiece {
        var candidate = near.clamped(radius, size - radius)
        var attempt = 0
        val step = radius * 1.4
        while (existing.any { it.position.distance(candidate) < it.radius + radius + 0.5 } && attempt < 36) {
            attempt += 1
            val ring = ((attempt + 5) / 6).toDouble()
            val angle = attempt * (PI / 3.0)
            candidate = (near + Vec2(cos(angle), sin(angle)) * step * ring).clamped(radius, size - radius)
        }
        return CarromPiece(kind = kind, position = candidate, radius = radius)
    }
}
