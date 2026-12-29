package com.carromguide.engine

import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * The four pockets of a carrom board, always ordered clockwise from the top-left.
 */
data class Pocket(
    val index: Int,
    val center: Vec2,
    val radius: Double,
    val name: String,
    val shortName: String
) {
    companion object {
        fun all(
            inset: Double = BoardMetrics.DEFAULT_POCKET_INSET,
            radius: Double = BoardMetrics.DEFAULT_POCKET_RADIUS,
            size: Double = BoardMetrics.SIZE
        ): List<Pocket> {
            val far = size - inset
            return listOf(
                Pocket(0, Vec2(inset, inset), radius, "Top Left", "TL"),
                Pocket(1, Vec2(far, inset), radius, "Top Right", "TR"),
                Pocket(2, Vec2(far, far), radius, "Bottom Right", "BR"),
                Pocket(3, Vec2(inset, far), radius, "Bottom Left", "BL")
            )
        }

        fun forIndex(
            index: Int,
            inset: Double = BoardMetrics.DEFAULT_POCKET_INSET,
            radius: Double = BoardMetrics.DEFAULT_POCKET_RADIUS
        ): Pocket? = all(inset, radius).firstOrNull { it.index == index }
    }
}

/** The kind of piece on the board. */
enum class PieceKind(val displayName: String, val shortLabel: String) {
    WHITE("White coin", "W"),
    BLACK("Black coin", "B"),
    QUEEN("Queen", "Q"),
    STRIKER("Striker", "S");

    val isCoin: Boolean get() = this != STRIKER
}

/** A striker or coin positioned in canonical board units. */
data class CarromPiece(
    val id: UUID = UUID.randomUUID(),
    val kind: PieceKind,
    val position: Vec2,
    val radius: Double
) {
    val isStriker: Boolean get() = kind == PieceKind.STRIKER

    fun clampedToBoard(size: Double = BoardMetrics.SIZE): CarromPiece {
        val limit = max(0.0, size / 2.0 - 0.001)
        val r = min(max(0.0, radius), limit)
        return copy(
            position = Vec2(
                GeometryMath.clamp(position.x, r, size - r),
                GeometryMath.clamp(position.y, r, size - r)
            )
        )
    }

    fun distance(to: CarromPiece): Double = position.distance(to.position)

    fun overlaps(other: CarromPiece, tolerance: Double = 0.5): Boolean =
        position.distance(other.position) < radius + other.radius - tolerance
}
