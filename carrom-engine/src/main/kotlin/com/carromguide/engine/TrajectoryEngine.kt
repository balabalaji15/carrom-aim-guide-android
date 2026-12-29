package com.carromguide.engine

import java.util.UUID
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure, deterministic 2D trajectory prediction for a carrom striker,
 * including ghost-ball contact, cushion rebounds, and recursive coin-to-coin chains.
 */
object TrajectoryEngine {

    private data class CoinHit(val coin: CarromPiece, val distance: Double)
    private data class CushionHit(val distance: Double, val normal: Vec2)
    private data class PocketHit(val pocket: Pocket, val entryDistance: Double)
    private data class ChainResult(
        val primaryPath: TrajectoryPath,
        val secondaryPaths: List<SecondaryCoinPath>
    )

    fun compute(request: ShotRequest): ShotSolution? {
        val size = request.boardSize
        if (size <= 100.0 || !request.aimAngle.isFinite() || request.striker.radius <= 0.0) {
            return null
        }

        val striker = request.striker
        val start = striker.clampedToBoard(size).position
        val strikerRadius = striker.radius
        val direction = Vec2(cos(request.aimAngle), sin(request.aimAngle)).normalized
        if (direction.length <= 0.5) return null

        val guideLength = max(0.0, if (request.guideLength.isFinite()) request.guideLength else 0.0)
        val maxRebounds = request.maxRebounds.coerceIn(0, 3)
        val strikerBudget = size * (maxRebounds + 2).toDouble()

        val coins = request.coins.filter {
            it.kind != PieceKind.STRIKER &&
                it.id != striker.id &&
                it.radius > 0.0 &&
                it.position.isFinite
        }

        // 1. Find the first coin along the aim ray within guide length.
        var contact: Pair<Int, Double>? = null
        if (request.predictsCollisions) {
            for ((index, coin) in coins.withIndex()) {
                val distance = firstContactDistance(
                    origin = start,
                    direction = direction,
                    movingRadius = strikerRadius,
                    targetCenter = coin.position,
                    targetRadius = coin.radius
                ) ?: continue
                if (distance > guideLength + 1e-9) continue
                if (contact == null || distance < contact.second) {
                    contact = index to distance
                }
            }
        }

        val cushion = distanceToCushion(start, direction, strikerRadius, size)

        val strikerPoints = mutableListOf(start)
        val strikerBounces = mutableListOf<Int>()
        var hitIndex: Int? = null
        var ghostBall: Vec2? = null
        var firstHitCoinId: UUID? = null
        var coinPath: TrajectoryPath? = null
        var secondaryCoinPaths: List<SecondaryCoinPath> = emptyList()
        var pottedCoinId: UUID? = null
        var pottedPocketIndex: Int? = null
        var cutAngleDegrees: Double? = null
        var strikerEndReason = PathEndReason.GUIDE_END

        if (contact != null && contact.second <= guideLength + 1e-9) {
            val coin = coins[contact.first]
            val ghost = start + direction * contact.second
            strikerPoints.add(ghost)
            hitIndex = 1
            ghostBall = ghost
            firstHitCoinId = coin.id
            strikerEndReason = PathEndReason.TARGET_CONTACT

            val normal = (coin.position - ghost).normalized
            if (normal.length > 0.5) {
                val cutCosine = GeometryMath.clamp(direction.dot(normal), -1.0, 1.0)
                cutAngleDegrees = GeometryMath.degrees(acos(cutCosine))

                val budget = max(strikerBudget, size * 2.0)
                val visitedIds = mutableSetOf(coin.id)
                val traced = traceCoinChain(
                    initialCoin = coin,
                    direction = normal,
                    allCoins = coins,
                    pockets = request.pockets,
                    maxRebounds = maxRebounds,
                    budget = budget,
                    size = size,
                    chainDepth = 0,
                    maxChainDepth = 3,
                    maxSecondaryCoins = 6,
                    visitedIds = visitedIds,
                    predictsCollisions = request.predictsCollisions
                )
                coinPath = traced.primaryPath
                secondaryCoinPaths = traced.secondaryPaths
                traced.primaryPath.pocketIndex?.let { pocketIndex ->
                    pottedCoinId = coin.id
                    pottedPocketIndex = pocketIndex
                }

                // Striker retains tangential velocity component after equal-mass collision.
                val tangent = direction - normal * direction.dot(normal)
                if (tangent.length > 0.02) {
                    appendCushionRebounds(
                        points = strikerPoints,
                        bounceIndices = strikerBounces,
                        start = ghost,
                        direction = tangent.normalized,
                        radius = strikerRadius,
                        maxRebounds = maxRebounds,
                        size = size,
                        budget = strikerBudget
                    )
                }
            }
        } else if (cushion.distance <= guideLength + 1e-9) {
            strikerEndReason = PathEndReason.CUSHION
            appendCushionRebounds(
                points = strikerPoints,
                bounceIndices = strikerBounces,
                start = start,
                direction = direction,
                radius = strikerRadius,
                maxRebounds = maxRebounds,
                size = size,
                budget = strikerBudget
            )
        } else {
            strikerPoints.add(start + direction * guideLength)
            strikerEndReason = PathEndReason.GUIDE_END
        }

        val strikerPath = TrajectoryPath(
            points = strikerPoints,
            bounceIndices = strikerBounces,
            hitIndex = hitIndex,
            pocketIndex = null,
            endReason = strikerEndReason
        )

        val verdict = when (val targetId = request.targetCoinId) {
            null -> ShotVerdict.NoTarget
            else -> when (firstHitCoinId) {
                null -> ShotVerdict.NoCoinHit
                targetId -> if (pottedCoinId == targetId && pottedPocketIndex != null) {
                    ShotVerdict.TargetPotted(pottedPocketIndex)
                } else {
                    ShotVerdict.TargetHitNotPotted
                }
                else -> ShotVerdict.HitOtherCoin
            }
        }

        val isTargetHit = request.targetCoinId != null && firstHitCoinId == request.targetCoinId
        val isTargetPotted = verdict is ShotVerdict.TargetPotted

        return ShotSolution(
            strikerStart = start,
            strikerRadius = strikerRadius,
            aimDirection = direction,
            strikerPath = strikerPath,
            firstHitCoinId = firstHitCoinId,
            ghostBallCenter = ghostBall,
            coinPath = coinPath,
            secondaryCoinPaths = secondaryCoinPaths,
            pottedCoinId = pottedCoinId,
            pottedPocketIndex = pottedPocketIndex,
            cutAngleDegrees = cutAngleDegrees,
            verdict = verdict,
            isTargetHit = isTargetHit,
            isTargetPotted = isTargetPotted
        )
    }

    fun firstContactDistance(
        origin: Vec2,
        direction: Vec2,
        movingRadius: Double,
        targetCenter: Vec2,
        targetRadius: Double
    ): Double? {
        val combined = movingRadius + targetRadius
        if (combined <= 0.0) return null
        val offset = targetCenter - origin
        val projection = offset.dot(direction)
        if (projection <= 0.0) return null
        val perpendicularSq = offset.lengthSquared - projection * projection
        val combinedSq = combined * combined
        if (perpendicularSq > combinedSq) return null
        val halfChord = sqrt(max(0.0, combinedSq - max(0.0, perpendicularSq)))
        val distance = projection - halfChord
        if (distance < -1e-9) return null
        return max(0.0, distance)
    }

    private fun distanceToCushion(
        origin: Vec2,
        direction: Vec2,
        radius: Double,
        size: Double
    ): CushionHit {
        val lower = radius
        val upper = size - radius
        var best = Double.POSITIVE_INFINITY
        var normal = Vec2.ZERO

        if (direction.x > 1e-12) {
            val t = (upper - origin.x) / direction.x
            if (t >= -1e-9 && t < best) {
                best = max(0.0, t)
                normal = Vec2(-1.0, 0.0)
            }
        } else if (direction.x < -1e-12) {
            val t = (lower - origin.x) / direction.x
            if (t >= -1e-9 && t < best) {
                best = max(0.0, t)
                normal = Vec2(1.0, 0.0)
            }
        }

        if (direction.y > 1e-12) {
            val t = (upper - origin.y) / direction.y
            if (t >= -1e-9 && t < best) {
                best = max(0.0, t)
                normal = Vec2(0.0, -1.0)
            }
        } else if (direction.y < -1e-12) {
            val t = (lower - origin.y) / direction.y
            if (t >= -1e-9 && t < best) {
                best = max(0.0, t)
                normal = Vec2(0.0, 1.0)
            }
        }

        if (!best.isFinite()) {
            return CushionHit(0.0, Vec2(-direction.x, -direction.y))
        }
        return CushionHit(best, normal)
    }

    private fun reflect(direction: Vec2, normal: Vec2): Vec2 =
        direction - normal * (2.0 * direction.dot(normal))

    private fun nearestPocketEntry(
        origin: Vec2,
        direction: Vec2,
        pockets: List<Pocket>
    ): PocketHit? {
        var best: PocketHit? = null
        for (pocket in pockets) {
            if (pocket.radius <= 0.0) continue
            val offset = pocket.center - origin
            val projection = offset.dot(direction)
            if (projection <= -pocket.radius) continue
            val perpendicularSq = offset.lengthSquared - projection * projection
            val radiusSq = pocket.radius * pocket.radius
            if (perpendicularSq > radiusSq) continue
            val halfChord = sqrt(max(0.0, radiusSq - max(0.0, perpendicularSq)))
            val exit = projection + halfChord
            if (exit < 0.0) continue
            val entry = max(0.0, projection - halfChord)
            if (best == null || entry < best.entryDistance) {
                best = PocketHit(pocket, entry)
            }
        }
        return best
    }

    private fun appendCushionRebounds(
        points: MutableList<Vec2>,
        bounceIndices: MutableList<Int>,
        start: Vec2,
        direction: Vec2,
        radius: Double,
        maxRebounds: Int,
        size: Double,
        budget: Double
    ) {
        var current = start
        var heading = direction
        var remaining = max(0, maxRebounds)
        var spent = 0.0

        while (true) {
            val leg = distanceToCushion(current, heading, radius, size)
            var distance = max(0.0, leg.distance)
            if (spent + distance > budget) {
                distance = max(0.0, budget - spent)
                points.add(current + heading * distance)
                return
            }
            val next = current + heading * distance
            points.add(next)
            bounceIndices.add(points.size - 1)
            current = next
            spent += distance

            if (remaining <= 0) return
            remaining -= 1
            heading = reflect(heading, leg.normal)
        }
    }

    private fun traceCoinChain(
        initialCoin: CarromPiece,
        direction: Vec2,
        allCoins: List<CarromPiece>,
        pockets: List<Pocket>,
        maxRebounds: Int,
        budget: Double,
        size: Double,
        chainDepth: Int,
        maxChainDepth: Int,
        maxSecondaryCoins: Int,
        visitedIds: MutableSet<UUID>,
        predictsCollisions: Boolean
    ): ChainResult {
        val points = mutableListOf(initialCoin.position)
        val bounceIndices = mutableListOf<Int>()
        val secondaryPaths = mutableListOf<SecondaryCoinPath>()
        var current = initialCoin.position
        var heading = direction.normalized
        if (heading.length <= 0.5) {
            return ChainResult(
                TrajectoryPath(points, bounceIndices, endReason = PathEndReason.CUSHION),
                emptyList()
            )
        }

        var remaining = max(0, maxRebounds)
        var spent = 0.0
        val radius = initialCoin.radius
        val allowCoinHits = predictsCollisions && chainDepth < maxChainDepth && visitedIds.size <= maxSecondaryCoins

        while (true) {
            val cushion = distanceToCushion(current, heading, radius, size)
            val cushionDistance = max(0.0, cushion.distance)
            val pocketHit = nearestPocketEntry(current, heading, pockets)
            val pocketDistance = pocketHit?.entryDistance ?: Double.POSITIVE_INFINITY

            var nextCoinHit: CoinHit? = null
            if (allowCoinHits && visitedIds.size <= maxSecondaryCoins) {
                for (candidate in allCoins) {
                    if (visitedIds.contains(candidate.id)) continue
                    val distance = firstContactDistance(
                        origin = current,
                        direction = heading,
                        movingRadius = radius,
                        targetCenter = candidate.position,
                        targetRadius = candidate.radius
                    ) ?: continue
                    if (distance < pocketDistance - 1e-6 && distance < cushionDistance - 1e-6) {
                        if (nextCoinHit == null || distance < nextCoinHit.distance) {
                            nextCoinHit = CoinHit(candidate, distance)
                        }
                    }
                }
            }

            if (nextCoinHit != null) {
                if (spent + nextCoinHit.distance > budget) {
                    points.add(current + heading * max(0.0, budget - spent))
                    return ChainResult(
                        TrajectoryPath(points, bounceIndices, endReason = PathEndReason.TRAVEL_LIMIT),
                        secondaryPaths
                    )
                }

                val contactPoint = current + heading * nextCoinHit.distance
                points.add(contactPoint)
                val hitIndex = points.size - 1
                spent += nextCoinHit.distance

                val normal = (nextCoinHit.coin.position - contactPoint).normalized
                if (normal.length > 0.5) {
                    visitedIds.add(nextCoinHit.coin.id)
                    val childResult = traceCoinChain(
                        initialCoin = nextCoinHit.coin,
                        direction = normal,
                        allCoins = allCoins,
                        pockets = pockets,
                        maxRebounds = max(0, maxRebounds - 1),
                        budget = max(size, budget * 0.72),
                        size = size,
                        chainDepth = chainDepth + 1,
                        maxChainDepth = maxChainDepth,
                        maxSecondaryCoins = maxSecondaryCoins,
                        visitedIds = visitedIds,
                        predictsCollisions = predictsCollisions
                    )
                    secondaryPaths.add(
                        SecondaryCoinPath(
                            coinId = nextCoinHit.coin.id,
                            chainDepth = chainDepth + 1,
                            path = childResult.primaryPath,
                            contactPoint = contactPoint,
                            sourceCoinId = initialCoin.id
                        )
                    )
                    secondaryPaths.addAll(childResult.secondaryPaths)

                    val tangent = heading - normal * heading.dot(normal)
                    if (tangent.length > 0.12 && spent < budget) {
                        val deflectPoints = points.toMutableList()
                        val deflectBounces = bounceIndices.toMutableList()
                        appendCushionRebounds(
                            points = deflectPoints,
                            bounceIndices = deflectBounces,
                            start = contactPoint,
                            direction = tangent.normalized,
                            radius = radius,
                            maxRebounds = min(1, remaining),
                            size = size,
                            budget = min(size * 0.7, budget - spent)
                        )
                        return ChainResult(
                            TrajectoryPath(
                                points = deflectPoints,
                                bounceIndices = deflectBounces,
                                hitIndex = hitIndex,
                                endReason = PathEndReason.TARGET_CONTACT
                            ),
                            secondaryPaths
                        )
                    }
                }

                return ChainResult(
                    TrajectoryPath(
                        points = points,
                        bounceIndices = bounceIndices,
                        hitIndex = hitIndex,
                        endReason = PathEndReason.TARGET_CONTACT
                    ),
                    secondaryPaths
                )
            }

            if (pocketHit != null && pocketHit.entryDistance <= cushionDistance + 1e-9) {
                return if (spent + pocketHit.entryDistance <= budget) {
                    points.add(pocketHit.pocket.center)
                    ChainResult(
                        TrajectoryPath(
                            points = points,
                            bounceIndices = bounceIndices,
                            pocketIndex = pocketHit.pocket.index,
                            endReason = PathEndReason.POCKET
                        ),
                        secondaryPaths
                    )
                } else {
                    points.add(current + heading * max(0.0, budget - spent))
                    ChainResult(
                        TrajectoryPath(points, bounceIndices, endReason = PathEndReason.TRAVEL_LIMIT),
                        secondaryPaths
                    )
                }
            }

            if (spent + cushionDistance > budget) {
                points.add(current + heading * max(0.0, budget - spent))
                return ChainResult(
                    TrajectoryPath(points, bounceIndices, endReason = PathEndReason.TRAVEL_LIMIT),
                    secondaryPaths
                )
            }

            current += heading * cushionDistance
            points.add(current)
            bounceIndices.add(points.size - 1)
            spent += cushionDistance

            if (remaining <= 0) {
                return ChainResult(
                    TrajectoryPath(points, bounceIndices, endReason = PathEndReason.CUSHION),
                    secondaryPaths
                )
            }
            remaining -= 1
            heading = reflect(heading, cushion.normal)
        }
    }
}
