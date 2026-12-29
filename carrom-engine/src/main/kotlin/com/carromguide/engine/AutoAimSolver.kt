package com.carromguide.engine

import java.util.UUID
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.max

/** Why an automatic pot plan could not be produced (or null when feasible). */
sealed class AutoAimIssue(val message: String) {
    data object NoStriker : AutoAimIssue("Select a striker first.")
    data object NoTarget : AutoAimIssue("Select a target coin to plan a pot.")
    data object GhostBallOutOfBounds : AutoAimIssue("Too close to the cushion — the striker cannot reach that angle.")
    data object CutAngleTooSteep : AutoAimIssue("Cut angle is over 90° — impossible from this side of the coin.")
    data class StrikerPathBlocked(val by: UUID) : AutoAimIssue("Another coin blocks the striker's path.")
    data class CoinPathBlocked(val by: UUID) : AutoAimIssue("Another coin blocks the target coin's path to the pocket.")
    data object SolverMismatch : AutoAimIssue("No direct pot is available from this position.")
}

data class AutoAimResult(
    val aimAngle: Double? = null,
    val ghostBall: Vec2? = null,
    val cutAngleDegrees: Double? = null,
    val issue: AutoAimIssue? = null,
    val solution: ShotSolution? = null
) {
    val isFeasible: Boolean get() = issue == null && solution?.isTargetPotted == true
}

/**
 * Computes the striker direction required to pot a chosen coin into a chosen pocket.
 */
object AutoAimSolver {

    fun plan(
        striker: CarromPiece,
        coins: List<CarromPiece>,
        targetCoinId: UUID,
        pocket: Pocket,
        pockets: List<Pocket>,
        boardSize: Double = BoardMetrics.SIZE
    ): AutoAimResult {
        if (striker.kind != PieceKind.STRIKER || striker.radius <= 0.0 || !striker.position.isFinite) {
            return AutoAimResult(issue = AutoAimIssue.NoStriker)
        }
        val target = coins.firstOrNull {
            it.id == targetCoinId && it.kind != PieceKind.STRIKER && it.radius > 0.0
        } ?: return AutoAimResult(issue = AutoAimIssue.NoTarget)
        if (boardSize <= 100.0) return AutoAimResult(issue = AutoAimIssue.SolverMismatch)

        val start = striker.clampedToBoard(boardSize).position
        val strikerRadius = striker.radius
        val coinRadius = target.radius

        val toPocket = pocket.center - target.position
        val coinToPocketDistance = toPocket.length
        if (coinToPocketDistance <= 1e-9) return AutoAimResult(issue = AutoAimIssue.NoTarget)
        val directionToPocket = toPocket / coinToPocketDistance

        val gap = strikerRadius + coinRadius
        val ghost = target.position - directionToPocket * gap
        val toGhost = ghost - start
        val strikerToGhostDistance = toGhost.length
        if (strikerToGhostDistance <= 1e-9) {
            return AutoAimResult(issue = AutoAimIssue.CutAngleTooSteep)
        }

        val aimDirection = toGhost / strikerToGhostDistance
        val aimAngle = atan2(aimDirection.y, aimDirection.x)
        val cutCosine = GeometryMath.clamp(aimDirection.dot(directionToPocket), -1.0, 1.0)
        val cutDegrees = GeometryMath.degrees(acos(cutCosine))

        val pocketList = pockets.ifEmpty { listOf(pocket) }
        val reference = TrajectoryEngine.compute(
            ShotRequest(
                striker = striker,
                coins = coins,
                pockets = pocketList,
                targetCoinId = target.id,
                aimAngle = aimAngle,
                guideLength = max(strikerToGhostDistance + gap + 100.0, boardSize * 1.5),
                maxRebounds = 1,
                predictsCollisions = true,
                boardSize = boardSize
            )
        )

        val inset = strikerRadius - 1e-6
        val ghostInBounds = ghost.x in inset..(boardSize - inset) && ghost.y in inset..(boardSize - inset)
        if (!ghostInBounds) {
            return AutoAimResult(aimAngle, ghost, cutDegrees, AutoAimIssue.GhostBallOutOfBounds, reference)
        }
        if (cutCosine <= 1e-6) {
            return AutoAimResult(aimAngle, ghost, cutDegrees, AutoAimIssue.CutAngleTooSteep, reference)
        }

        for (other in coins) {
            if (other.id == target.id || other.kind == PieceKind.STRIKER || other.radius <= 0.0) continue
            val hitDistance = TrajectoryEngine.firstContactDistance(
                origin = start,
                direction = aimDirection,
                movingRadius = strikerRadius,
                targetCenter = other.position,
                targetRadius = other.radius
            )
            if (hitDistance != null && hitDistance < strikerToGhostDistance - 0.5) {
                return AutoAimResult(aimAngle, ghost, cutDegrees, AutoAimIssue.StrikerPathBlocked(other.id), reference)
            }
        }

        coinPathBlocker(target, pocket, coins)?.let { blocker ->
            return AutoAimResult(aimAngle, ghost, cutDegrees, AutoAimIssue.CoinPathBlocked(blocker), reference)
        }

        if (reference == null) {
            return AutoAimResult(aimAngle, ghost, cutDegrees, AutoAimIssue.SolverMismatch, null)
        }
        if (reference.firstHitCoinId != target.id) {
            val blocker = reference.firstHitCoinId
            val issue = if (blocker != null) AutoAimIssue.StrikerPathBlocked(blocker) else AutoAimIssue.SolverMismatch
            return AutoAimResult(aimAngle, ghost, cutDegrees, issue, reference)
        }
        if (reference.pottedCoinId != target.id) {
            return AutoAimResult(aimAngle, ghost, cutDegrees, AutoAimIssue.SolverMismatch, reference)
        }

        return AutoAimResult(aimAngle, ghost, cutDegrees, null, reference)
    }

    internal fun coinPathBlocker(target: CarromPiece, pocket: Pocket, coins: List<CarromPiece>): UUID? {
        val start = target.position
        val segment = pocket.center - start
        val length = segment.length
        if (length <= 1e-9) return null
        val direction = segment / length

        var best: Pair<UUID, Double>? = null
        for (other in coins) {
            if (other.id == target.id || other.kind == PieceKind.STRIKER || other.radius <= 0.0) continue
            val relative = other.position - start
            val projection = relative.dot(direction)
            if (projection <= 0.5 || projection >= length + pocket.radius) continue
            val perpendicular = abs(relative.cross(direction))
            val clearance = target.radius + other.radius
            if (perpendicular < clearance - 0.25) {
                if (best == null || projection < best.second) {
                    best = other.id to projection
                }
            }
        }
        return best?.first
    }
}
