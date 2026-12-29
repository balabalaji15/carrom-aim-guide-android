package com.carromguide.engine

import java.util.UUID

/** A polyline in board coordinates produced by the trajectory engine. */
data class TrajectoryPath(
    val points: List<Vec2>,
    val bounceIndices: List<Int> = emptyList(),
    val hitIndex: Int? = null,
    val pocketIndex: Int? = null,
    val endReason: PathEndReason = PathEndReason.GUIDE_END
) {
    val start: Vec2? get() = points.firstOrNull()
    val end: Vec2? get() = points.lastOrNull()

    val totalLength: Double
        get() {
            if (points.size <= 1) return 0.0
            var total = 0.0
            for (i in 0 until points.size - 1) {
                total += points[i].distance(points[i + 1])
            }
            return total
        }

    fun isReboundSegment(startingAt: Int): Boolean = bounceIndices.contains(startingAt)
}

enum class PathEndReason {
    GUIDE_END,
    TARGET_CONTACT,
    CUSHION,
    POCKET,
    TRAVEL_LIMIT
}

/** Everything the trajectory engine needs to predict one shot. */
data class ShotRequest(
    val striker: CarromPiece,
    val coins: List<CarromPiece>,
    val pockets: List<Pocket>,
    val targetCoinId: UUID?,
    val aimAngle: Double,
    val guideLength: Double,
    val maxRebounds: Int,
    val predictsCollisions: Boolean = true,
    val boardSize: Double = BoardMetrics.SIZE
)

sealed class ShotVerdict {
    data class TargetPotted(val pocketIndex: Int) : ShotVerdict()
    data object TargetHitNotPotted : ShotVerdict()
    data object HitOtherCoin : ShotVerdict()
    data object NoCoinHit : ShotVerdict()
    data object NoTarget : ShotVerdict()
}

/** Path predicted for a secondary coin struck by another moving coin in a chain collision. */
data class SecondaryCoinPath(
    val coinId: UUID,
    val chainDepth: Int,
    val path: TrajectoryPath,
    val contactPoint: Vec2? = null,
    val sourceCoinId: UUID? = null
)

/** The complete prediction for one shot, expressed in board coordinates. */
data class ShotSolution(
    val strikerStart: Vec2,
    val strikerRadius: Double,
    val aimDirection: Vec2,
    val strikerPath: TrajectoryPath?,
    val firstHitCoinId: UUID? = null,
    val ghostBallCenter: Vec2? = null,
    val coinPath: TrajectoryPath? = null,
    val secondaryCoinPaths: List<SecondaryCoinPath> = emptyList(),
    val pottedCoinId: UUID? = null,
    val pottedPocketIndex: Int? = null,
    val cutAngleDegrees: Double? = null,
    val verdict: ShotVerdict,
    val isTargetHit: Boolean = false,
    val isTargetPotted: Boolean = false
)
