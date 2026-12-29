package com.carromguide.app.rendering

import com.carromguide.engine.BoardMetrics
import com.carromguide.engine.GeometryMath
import com.carromguide.engine.Vec2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Turns a [GuideInput] into a platform-neutral [GuidePlan] rendered by BOTH the
 * interactive Compose canvas and the live floating transparent Android overlay.
 */
object AimGuideBuilder {

    const val HANDLE_BOARD_DISTANCE = 165.0

    fun handleBoardPoint(striker: Vec2, aimAngle: Double, boardSize: Double): Vec2 {
        val dir = Vec2(cos(aimAngle), sin(aimAngle))
        val bounds = 16.0
        var distance = HANDLE_BOARD_DISTANCE
        if (dir.x > 1e-6) distance = min(distance, (boardSize - bounds - striker.x) / dir.x)
        else if (dir.x < -1e-6) distance = min(distance, (bounds - striker.x) / dir.x)
        if (dir.y > 1e-6) distance = min(distance, (boardSize - bounds - striker.y) / dir.y)
        else if (dir.y < -1e-6) distance = min(distance, (bounds - striker.y) / dir.y)
        distance = max(52.0, min(HANDLE_BOARD_DISTANCE, distance))
        return striker + dir * distance
    }

    fun build(input: GuideInput, unit: Float = 1f): GuidePlan {
        val strokes = mutableListOf<GuideStroke>()
        val rings = mutableListOf<GuideRing>()
        val labels = mutableListOf<GuideLabel>()

        val geometry = input.geometry
        val settings = input.settings
        val safeUnit = max(0.01f, unit)
        val lineWidth = max(1.0, settings.lineWidth).toFloat() * safeUnit
        val lineOpacity = GeometryMath.clamp(settings.lineOpacity, 0.05, 1.0).toFloat()

        fun imgPt(p: Vec2): Vec2 = geometry.imagePoint(p)
        fun imgRad(center: Vec2, rad: Double): Float {
            val c = geometry.imagePoint(center)
            val rx = geometry.imagePoint(center + Vec2(rad, 0.0))
            val ry = geometry.imagePoint(center + Vec2(0.0, rad))
            return max(1f, ((c.distance(rx) + c.distance(ry)) / 2.0).toFloat())
        }

        // 1. Pockets (dashed cyan rings matching reference image)
        val pockets = input.pocketsOverride?.takeIf { it.isNotEmpty() } ?: settings.pockets
        for (pocket in pockets) {
            val center = imgPt(pocket.center)
            val radius = imgRad(pocket.center, pocket.radius)
            val isSelected = pocket.index == input.selectedPocketIndex
            rings.add(
                GuideRing(
                    center = center,
                    radius = radius,
                    role = if (isSelected) GuideRole.COIN_PATH else GuideRole.COIN_PATH,
                    width = (if (isSelected) 2.6f else 1.5f) * safeUnit,
                    dash = floatArrayOf(5f * safeUnit, 4f * safeUnit),
                    opacity = if (isSelected) 0.95f else 0.62f,
                    fillOpacity = if (isSelected) 0.14f else 0.04f
                )
            )
            if (settings.showLabels) {
                labels.add(
                    GuideLabel(
                        text = if (isSelected) "${pocket.shortName} (Target)" else "P${pocket.index + 1}",
                        anchor = Vec2(center.x, center.y + radius + 12.0 * safeUnit),
                        role = if (isSelected) GuideRole.COIN_PATH else GuideRole.LABEL,
                        fontSize = 9.5f * safeUnit
                    )
                )
            }
        }

        // 2. Coins
        val targetId = input.targetCoinId
        for (coin in input.coins) {
            val center = imgPt(coin.position)
            val radius = imgRad(coin.position, coin.radius)
            if (coin.id == targetId) {
                rings.add(
                    GuideRing(
                        center = center,
                        radius = radius + 5f * safeUnit,
                        role = GuideRole.TARGET,
                        width = 2.6f * safeUnit,
                        opacity = 0.95f
                    )
                )
                if (settings.showLabels) {
                    labels.add(
                        GuideLabel(
                            text = if (coin.kind.shortLabel == "Q") "QUEEN" else "TARGET",
                            anchor = Vec2(center.x, center.y - radius - 14.0 * safeUnit),
                            role = GuideRole.TARGET,
                            fontSize = 10.5f * safeUnit
                        )
                    )
                }
            } else {
                val coinRole = when (coin.kind) {
                    com.carromguide.engine.PieceKind.QUEEN -> GuideRole.CHAIN_PATH_1
                    com.carromguide.engine.PieceKind.WHITE -> GuideRole.COIN_OUTLINE
                    com.carromguide.engine.PieceKind.BLACK -> GuideRole.DEFLECTION
                    com.carromguide.engine.PieceKind.STRIKER -> GuideRole.STRIKER_OUTLINE
                }
                val coinOpacity = when (coin.kind) {
                    com.carromguide.engine.PieceKind.QUEEN -> 0.90f
                    com.carromguide.engine.PieceKind.WHITE -> 0.72f
                    else -> 0.50f
                }
                rings.add(
                    GuideRing(
                        center = center,
                        radius = radius,
                        role = coinRole,
                        width = if (coin.kind == com.carromguide.engine.PieceKind.QUEEN) 2.2f * safeUnit else 1.5f * safeUnit,
                        opacity = coinOpacity
                    )
                )
            }
        }

        val striker = input.striker ?: return GuidePlan(strokes, rings, labels)
        val strikerCenter = imgPt(striker.position)
        val strikerRadius = imgRad(striker.position, striker.radius)
        rings.add(
            GuideRing(
                center = strikerCenter,
                radius = strikerRadius,
                role = GuideRole.STRIKER_OUTLINE,
                width = 1.8f * safeUnit,
                opacity = 0.9f
            )
        )

        // 3. Interactive drag handle
        if (input.showHandle) {
            val handleBoard = handleBoardPoint(striker.position, input.aimAngle, geometry.size)
            val handleImg = imgPt(handleBoard)
            strokes.add(
                GuideStroke(
                    points = listOf(strikerCenter, handleImg),
                    role = GuideRole.STALK,
                    width = 1.4f * safeUnit,
                    dash = floatArrayOf(3f * safeUnit, 6f * safeUnit),
                    opacity = 0.55f
                )
            )
            rings.add(
                GuideRing(
                    center = handleImg,
                    radius = 11f * safeUnit,
                    role = GuideRole.HANDLE,
                    width = 2.6f * safeUnit,
                    opacity = 1f,
                    fillOpacity = 0.24f
                )
            )
            rings.add(
                GuideRing(
                    center = handleImg,
                    radius = 3.4f * safeUnit,
                    role = GuideRole.HANDLE,
                    width = 0f,
                    opacity = 1f,
                    fillOpacity = 0.95f
                )
            )
        }

        val solution = input.solution
        val strikerPath = solution?.strikerPath
        if (solution == null || strikerPath == null || strikerPath.points.size < 2) {
            return GuidePlan(strokes, rings, labels)
        }

        // 4. Primary striker segment
        val approachStart = imgPt(strikerPath.points[0])
        val approachEnd = imgPt(strikerPath.points[1])
        strokes.add(
            GuideStroke(
                points = listOf(approachStart, approachEnd),
                role = GuideRole.AIM,
                width = lineWidth,
                opacity = lineOpacity
            )
        )
        if (settings.showArrow) {
            addArrowhead(strokes, approachStart, approachEnd, GuideRole.AIM, 15f * safeUnit, lineWidth, lineOpacity)
        }

        // 5. Striker deflection / rebound
        if (settings.showTrajectories && strikerPath.points.size >= 3) {
            val pivot = strikerPath.hitIndex ?: 1
            if (pivot + 1 < strikerPath.points.size) {
                val from = imgPt(strikerPath.points[pivot])
                val to = imgPt(strikerPath.points[pivot + 1])
                val role = if (strikerPath.hitIndex != null) GuideRole.DEFLECTION else GuideRole.REBOUND
                strokes.add(
                    GuideStroke(
                        points = listOf(from, to),
                        role = role,
                        width = lineWidth * 0.8f,
                        dash = floatArrayOf(9f * safeUnit, 7f * safeUnit),
                        opacity = lineOpacity * 0.82f
                    )
                )
                addArrowhead(strokes, from, to, role, 11f * safeUnit, lineWidth * 0.8f, lineOpacity * 0.82f)
            }
            var idx = pivot + 1
            while (idx + 1 < strikerPath.points.size) {
                strokes.add(
                    GuideStroke(
                        points = listOf(imgPt(strikerPath.points[idx]), imgPt(strikerPath.points[idx + 1])),
                        role = GuideRole.REBOUND,
                        width = lineWidth * 0.7f,
                        dash = floatArrayOf(7f * safeUnit, 7f * safeUnit),
                        opacity = lineOpacity * 0.6f
                    )
                )
                idx++
            }
        }

        // 6. Ghost ball
        if (settings.showCollisionPrediction) {
            solution.ghostBallCenter?.let { ghost ->
                rings.add(
                    GuideRing(
                        center = imgPt(ghost),
                        radius = imgRad(ghost, striker.radius),
                        role = GuideRole.GHOST,
                        width = 2.0f * safeUnit,
                        dash = floatArrayOf(6f * safeUnit, 5f * safeUnit),
                        opacity = 0.9f,
                        fillOpacity = 0.08f
                    )
                )
            }
        }

        // 7. Primary contacted coin path
        val coinPath = solution.coinPath
        if (settings.showTrajectories && coinPath != null && coinPath.points.size >= 2) {
            val isTarget = targetId != null && solution.firstHitCoinId == targetId
            val role = if (isTarget) GuideRole.COIN_PATH else GuideRole.COIN_PATH_ALT
            val from = imgPt(coinPath.points[0])
            val to = imgPt(coinPath.points[1])
            strokes.add(
                GuideStroke(
                    points = listOf(from, to),
                    role = role,
                    width = lineWidth * 0.92f,
                    opacity = lineOpacity * 0.95f
                )
            )
            addArrowhead(strokes, from, to, role, 12f * safeUnit, lineWidth * 0.92f, lineOpacity * 0.95f)
            // Triple chevron midpoint marker matching reference image.
            val midPt = (from + to) * 0.5
            addArrowhead(strokes, from, midPt, role, 9f * safeUnit, lineWidth * 0.78f, lineOpacity * 0.90f)

            for (i in 1 until coinPath.points.size - 1) {
                val bFrom = imgPt(coinPath.points[i])
                val bTo = imgPt(coinPath.points[i + 1])
                strokes.add(
                    GuideStroke(
                        points = listOf(bFrom, bTo),
                        role = GuideRole.TARGET,
                        width = lineWidth * 0.72f,
                        dash = floatArrayOf(8f * safeUnit, 7f * safeUnit),
                        opacity = lineOpacity * 0.78f
                    )
                )
                // Bounce dot marker at cushion contact
                rings.add(
                    GuideRing(bFrom, 4.2f * safeUnit, GuideRole.TARGET, 1.8f * safeUnit, opacity = 0.9f, fillOpacity = 0.25f)
                )
                if (settings.showLabels) {
                    labels.add(
                        GuideLabel("Bounce", Vec2(bFrom.x, bFrom.y + 13.0 * safeUnit), GuideRole.TARGET, 8.8f * safeUnit)
                    )
                }
            }

            coinPath.pocketIndex?.let { pIndex ->
                pockets.firstOrNull { it.index == pIndex }?.let { pocket ->
                    val pc = imgPt(pocket.center)
                    val pr = imgRad(pocket.center, pocket.radius)
                    rings.add(
                        GuideRing(
                            center = pc,
                            radius = pr * 0.6f,
                            role = GuideRole.SUCCESS,
                            width = 0f,
                            opacity = 0f,
                            fillOpacity = 0.58f
                        )
                    )
                    if (settings.showLabels) {
                        labels.add(
                            GuideLabel(
                                text = "POT",
                                anchor = Vec2(pc.x, pc.y - pr - 12.0 * safeUnit),
                                role = GuideRole.SUCCESS,
                                fontSize = 11f * safeUnit
                            )
                        )
                    }
                }
            }
        }

        // 8. Secondary / chain coin collision paths (2nd, 3rd, ... connected coins!)
        if (settings.showTrajectories && settings.showCollisionPrediction && solution.secondaryCoinPaths.isNotEmpty()) {
            for ((offset, secondary) in solution.secondaryCoinPaths.withIndex()) {
                if (secondary.path.points.size < 2) continue
                val role = if (secondary.chainDepth == 1) GuideRole.CHAIN_PATH_1 else GuideRole.CHAIN_PATH_2
                val widthScale = max(0.55f, 0.85f - (secondary.chainDepth - 1) * 0.12f)
                val segWidth = lineWidth * widthScale
                val baseOpacity = lineOpacity * max(0.55f, 0.92f - (secondary.chainDepth - 1) * 0.12f)

                secondary.contactPoint?.let { contact ->
                    val rad = input.coins.firstOrNull { it.id == secondary.coinId }?.radius ?: BoardMetrics.DEFAULT_COIN_RADIUS
                    rings.add(
                        GuideRing(
                            center = imgPt(contact),
                            radius = imgRad(contact, rad),
                            role = role,
                            width = 1.8f * safeUnit,
                            dash = floatArrayOf(4f * safeUnit, 4f * safeUnit),
                            opacity = baseOpacity * 0.85f,
                            fillOpacity = 0.08f
                        )
                    )
                }

                input.coins.firstOrNull { it.id == secondary.coinId }?.let { coin ->
                    val cc = imgPt(coin.position)
                    val cr = imgRad(coin.position, coin.radius)
                    rings.add(
                        GuideRing(
                            center = cc,
                            radius = cr + 3f * safeUnit,
                            role = role,
                            width = 2.0f * safeUnit,
                            opacity = baseOpacity,
                            fillOpacity = 0.05f
                        )
                    )
                    if (settings.showLabels) {
                        labels.add(
                            GuideLabel(
                                text = "${offset + 2}",
                                anchor = Vec2(cc.x, cc.y - cr - 11.0 * safeUnit),
                                role = role,
                                fontSize = 10f * safeUnit
                            )
                        )
                    }
                }

                val from = imgPt(secondary.path.points[0])
                val to = imgPt(secondary.path.points[1])
                strokes.add(GuideStroke(listOf(from, to), role, segWidth, opacity = baseOpacity))
                addArrowhead(strokes, from, to, role, 10.5f * safeUnit, segWidth, baseOpacity)

                for (i in 1 until secondary.path.points.size - 1) {
                    strokes.add(
                        GuideStroke(
                            points = listOf(imgPt(secondary.path.points[i]), imgPt(secondary.path.points[i + 1])),
                            role = role,
                            width = segWidth * 0.8f,
                            dash = floatArrayOf(7f * safeUnit, 6f * safeUnit),
                            opacity = baseOpacity * 0.65f
                        )
                    )
                }

                secondary.path.pocketIndex?.let { pIndex ->
                    pockets.firstOrNull { it.index == pIndex }?.let { pocket ->
                        val pc = imgPt(pocket.center)
                        val pr = imgRad(pocket.center, pocket.radius)
                        rings.add(
                            GuideRing(pc, pr * 0.6f, GuideRole.SUCCESS, 0f, opacity = 0f, fillOpacity = 0.58f)
                        )
                        if (settings.showLabels) {
                            labels.add(
                                GuideLabel(
                                    text = "POT",
                                    anchor = Vec2(pc.x, pc.y - pr - 12.0 * safeUnit),
                                    role = GuideRole.SUCCESS,
                                    fontSize = 10.5f * safeUnit
                                )
                            )
                        }
                    }
                }
            }
        }

        // 9. Cut angle badge
        if (settings.showLabels && solution.firstHitCoinId != null) {
            val ghost = solution.ghostBallCenter
            val cut = solution.cutAngleDegrees
            if (ghost != null && cut != null) {
                val gi = imgPt(ghost)
                val gr = imgRad(ghost, striker.radius)
                labels.add(
                    GuideLabel(
                        text = "${cut.toInt()}° cut",
                        anchor = Vec2(gi.x - gr - 6.0 * safeUnit, gi.y - 16.0 * safeUnit),
                        role = GuideRole.LABEL,
                        fontSize = 11f * safeUnit
                    )
                )
            }
        }

        return GuidePlan(strokes, rings, labels)
    }

    private fun addArrowhead(
        strokes: MutableList<GuideStroke>,
        from: Vec2,
        to: Vec2,
        role: GuideRole,
        size: Float,
        width: Float,
        opacity: Float
    ) {
        val delta = to - from
        val len = delta.length
        if (len <= size * 0.9 || len <= 1e-6) return
        val dir = delta / len
        val perp = Vec2(-dir.y, dir.x)
        val back = to - dir * size.toDouble()
        val halfW = size * 0.52
        strokes.add(
            GuideStroke(
                points = listOf(back + perp * halfW, to, back - perp * halfW),
                role = role,
                width = width,
                opacity = opacity
            )
        )
    }
}
