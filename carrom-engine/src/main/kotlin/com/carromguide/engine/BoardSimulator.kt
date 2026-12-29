package com.carromguide.engine

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A moving piece in the interactive 2D carrom simulation. */
data class SimulatedPiece(
    val piece: CarromPiece,
    val velocity: Vec2 = Vec2.ZERO
) {
    val mass: Double get() = if (piece.kind == PieceKind.STRIKER) 1.55 else 1.0
}

/** Result of advancing a simulation frame. */
data class SimulationStepResult(
    val pieces: List<SimulatedPiece>,
    val pottedCoins: List<CarromPiece>,
    val strikerPotted: Boolean,
    val isMoving: Boolean
)

/** Pure, deterministic 2D rigid-disc physics engine for the playable Demo Board. */
object BoardSimulator {
    const val MAX_LAUNCH_SPEED = 1480.0
    const val MIN_LAUNCH_SPEED = 360.0
    const val FRICTION_PER_SECOND = 1.65
    const val LINEAR_DRAG = 62.0
    const val CUSHION_RESTITUTION = 0.78
    const val PIECE_RESTITUTION = 0.90
    const val STOP_SPEED_THRESHOLD = 12.0

    fun initialState(pieces: List<CarromPiece>, aimAngle: Double, power: Double): List<SimulatedPiece> {
        val clampedPower = GeometryMath.clamp(if (power.isFinite()) power else 0.7, 0.1, 1.0)
        val speed = MIN_LAUNCH_SPEED + (MAX_LAUNCH_SPEED - MIN_LAUNCH_SPEED) * clampedPower
        val launchVelocity = Vec2(cos(aimAngle), sin(aimAngle)) * speed
        return pieces.map { piece ->
            SimulatedPiece(
                piece = piece,
                velocity = if (piece.kind == PieceKind.STRIKER) launchVelocity else Vec2.ZERO
            )
        }
    }

    fun step(
        state: List<SimulatedPiece>,
        dt: Double,
        pockets: List<Pocket>,
        boardSize: Double = BoardMetrics.SIZE
    ): SimulationStepResult {
        val clampedDt = max(0.0, min(0.05, dt))
        val subSteps = 6
        val h = clampedDt / subSteps.toDouble()

        var bodies = state.toMutableList()
        val pottedCoins = mutableListOf<CarromPiece>()
        var strikerPotted = false

        repeat(subSteps) {
            // 1. Integrate positions.
            for (i in bodies.indices) {
                val b = bodies[i]
                bodies[i] = b.copy(piece = b.piece.copy(position = b.piece.position + b.velocity * h))
            }

            // 2. Pocket captures.
            val remaining = ArrayList<SimulatedPiece>(bodies.size)
            for (body in bodies) {
                val captured = pockets.any { pocket ->
                    pocket.radius > 0.0 && body.piece.position.distance(pocket.center) <= pocket.radius * 0.98
                }
                if (captured) {
                    if (body.piece.kind == PieceKind.STRIKER) strikerPotted = true
                    else pottedCoins.add(body.piece)
                } else {
                    remaining.add(body)
                }
            }
            bodies = remaining

            // 3. Cushion collisions.
            for (i in bodies.indices) {
                val b = bodies[i]
                val r = b.piece.radius
                var pos = b.piece.position
                var vel = b.velocity
                val lower = r
                val upper = boardSize - r

                if (pos.x < lower) {
                    pos = pos.copy(x = lower)
                    if (vel.x < 0.0) vel = vel.copy(x = -vel.x * CUSHION_RESTITUTION)
                } else if (pos.x > upper) {
                    pos = pos.copy(x = upper)
                    if (vel.x > 0.0) vel = vel.copy(x = -vel.x * CUSHION_RESTITUTION)
                }

                if (pos.y < lower) {
                    pos = pos.copy(y = lower)
                    if (vel.y < 0.0) vel = vel.copy(y = -vel.y * CUSHION_RESTITUTION)
                } else if (pos.y > upper) {
                    pos = pos.copy(y = upper)
                    if (vel.y > 0.0) vel = vel.copy(y = -vel.y * CUSHION_RESTITUTION)
                }

                bodies[i] = b.copy(piece = b.piece.copy(position = pos), velocity = vel)
            }

            // 4. Pairwise elastic disc collisions.
            val count = bodies.size
            if (count >= 2) {
                for (i in 0 until count - 1) {
                    for (j in i + 1 until count) {
                        val bi = bodies[i]
                        val bj = bodies[j]
                        val delta = bj.piece.position - bi.piece.position
                        val minDist = bi.piece.radius + bj.piece.radius
                        val distSq = delta.lengthSquared
                        if (distSq >= minDist * minDist || distSq <= 1e-10) continue

                        val dist = sqrt(distSq)
                        val normal = delta / dist
                        val overlap = minDist - dist

                        val invMassI = 1.0 / bi.mass
                        val invMassJ = 1.0 / bj.mass
                        val invMassSum = invMassI + invMassJ

                        val correction = normal * (overlap / invMassSum)
                        var posI = bi.piece.position - correction * invMassI
                        var posJ = bj.piece.position + correction * invMassJ
                        var velI = bi.velocity
                        var velJ = bj.velocity

                        val relVel = velJ - velI
                        val velAlongNormal = relVel.dot(normal)
                        if (velAlongNormal < 0.0) {
                            val impulseMag = -(1.0 + PIECE_RESTITUTION) * velAlongNormal / invMassSum
                            val impulse = normal * impulseMag
                            velI -= impulse * invMassI
                            velJ += impulse * invMassJ
                        }

                        bodies[i] = bi.copy(piece = bi.piece.copy(position = posI), velocity = velI)
                        bodies[j] = bj.copy(piece = bj.piece.copy(position = posJ), velocity = velJ)
                    }
                }
            }

            // 5. Friction damping.
            val expFactor = exp(-FRICTION_PER_SECOND * h)
            for (i in bodies.indices) {
                val b = bodies[i]
                val speed = b.velocity.length
                val nextVel = if (speed <= STOP_SPEED_THRESHOLD) {
                    Vec2.ZERO
                } else {
                    val nextSpeed = max(0.0, speed * expFactor - LINEAR_DRAG * h)
                    if (nextSpeed <= STOP_SPEED_THRESHOLD) Vec2.ZERO else b.velocity * (nextSpeed / speed)
                }
                bodies[i] = b.copy(velocity = nextVel)
            }
        }

        val isMoving = bodies.any { it.velocity.length > STOP_SPEED_THRESHOLD }
        return SimulationStepResult(bodies, pottedCoins, strikerPotted, isMoving)
    }
}
