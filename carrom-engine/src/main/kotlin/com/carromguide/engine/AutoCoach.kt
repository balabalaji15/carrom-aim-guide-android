package com.carromguide.engine

import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** A ranked pot suggestion produced by [AutoCoach]. */
data class ShotRecommendation(
    val coinId: UUID,
    val targetKind: PieceKind,
    val pocketIndex: Int,
    val pocketName: String,
    val pocketShortName: String,
    val aimAngle: Double,
    val cutAngleDegrees: Double,
    val score: Double,
    val autoAim: AutoAimResult
) {
    val title: String get() = "${targetKind.displayName} → $pocketName"
}

/** Scores every feasible coin × pocket combination and returns the best pot options. */
object AutoCoach {

    fun recommend(
        striker: CarromPiece,
        coins: List<CarromPiece>,
        pockets: List<Pocket>,
        limit: Int = 3,
        previousCoinId: UUID? = null,
        previousPocketIndex: Int? = null,
        boardSize: Double = BoardMetrics.SIZE
    ): List<ShotRecommendation> {
        if (limit <= 0 || striker.kind != PieceKind.STRIKER || pockets.isEmpty()) return emptyList()
        val strikerPosition = striker.clampedToBoard(boardSize).position

        val options = mutableListOf<ShotRecommendation>()
        for (coin in coins) {
            if (coin.kind == PieceKind.STRIKER || coin.radius <= 0.0 || !coin.position.isFinite) continue
            for (pocket in pockets) {
                val result = AutoAimSolver.plan(
                    striker = striker,
                    coins = coins,
                    targetCoinId = coin.id,
                    pocket = pocket,
                    pockets = pockets,
                    boardSize = boardSize
                )
                val ghost = result.ghostBall
                val cutDegrees = result.cutAngleDegrees
                if (!result.isFeasible || ghost == null || cutDegrees == null) continue

                val cutCosine = max(0.0, cos(GeometryMath.radians(cutDegrees)))
                val coinDistance = coin.position.distance(pocket.center)
                val strikerDistance = strikerPosition.distance(ghost)
                val coinScore = 1.0 - min(1.0, coinDistance / (boardSize * 0.7))
                val strikerScore = 1.0 - min(1.0, strikerDistance / (boardSize * 0.95))
                var score = 0.62 * cutCosine + 0.22 * coinScore + 0.16 * strikerScore

                if (coin.id == previousCoinId && pocket.index == previousPocketIndex) {
                    score += 0.06
                }

                options.add(
                    ShotRecommendation(
                        coinId = coin.id,
                        targetKind = coin.kind,
                        pocketIndex = pocket.index,
                        pocketName = pocket.name,
                        pocketShortName = pocket.shortName,
                        aimAngle = result.aimAngle ?: 0.0,
                        cutAngleDegrees = cutDegrees,
                        score = score,
                        autoAim = result
                    )
                )
            }
        }

        return options.sortedWith { lhs, rhs ->
            when {
                abs(lhs.score - rhs.score) > 1e-9 -> rhs.score.compareTo(lhs.score)
                abs(lhs.cutAngleDegrees - rhs.cutAngleDegrees) > 1e-9 -> lhs.cutAngleDegrees.compareTo(rhs.cutAngleDegrees)
                lhs.coinId != rhs.coinId -> lhs.coinId.toString().compareTo(rhs.coinId.toString())
                else -> lhs.pocketIndex.compareTo(rhs.pocketIndex)
            }
        }.take(limit)
    }
}
