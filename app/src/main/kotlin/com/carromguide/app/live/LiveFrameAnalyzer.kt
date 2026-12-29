package com.carromguide.app.live

import android.graphics.Bitmap
import android.graphics.Color
import com.carromguide.app.detection.BoardDetector
import com.carromguide.app.detection.PieceDetector
import com.carromguide.engine.AimSettings
import com.carromguide.engine.AutoCoach
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.CarromPiece
import com.carromguide.engine.PieceKind
import com.carromguide.engine.Pocket
import com.carromguide.engine.ShotRecommendation
import com.carromguide.engine.ShotRequest
import com.carromguide.engine.ShotSolution
import com.carromguide.engine.TrajectoryEngine
import com.carromguide.engine.Vec2
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class LiveAnalysisResult(
    val quadNormalized: BoardQuad? = null,
    val pieces: List<CarromPiece> = emptyList(),
    val pockets: List<Pocket> = emptyList(),
    val striker: CarromPiece? = null,
    val coins: List<CarromPiece> = emptyList(),
    val recommendations: List<ShotRecommendation> = emptyList(),
    val primary: ShotRecommendation? = null,
    val activeAimAngle: Double? = null,
    val activeSolution: ShotSolution? = null,
    val isLiveArrowDetected: Boolean = false,
    val boardDetected: Boolean = false,
    val summary: String = "Waiting for frames…"
)

/**
 * Analyses live MediaProjection frames in real time:
 * 1. Detects the carrom board quad (reusing previous quad to avoid flicker).
 * 2. Detects all coins and identifies the largest circular disc as the Striker.
 * 3. Detects the user's live aiming arrow direction around the striker when aiming.
 *    If an aim arrow is found, computes live TrajectoryEngine predictions along it;
 *    otherwise falls back to AutoCoach best-shot guidance with hysteresis.
 */
object LiveFrameAnalyzer {

    fun analyze(
        frame: Bitmap,
        settings: AimSettings,
        previous: LiveAnalysisResult?,
        targetFilter: PieceKind? = null,
        lockedQuadNorm: BoardQuad? = null
    ): LiveAnalysisResult {
        val imageSize = Vec2(frame.width.toDouble(), frame.height.toDouble())
        val quad: BoardQuad
        val boardDetected: Boolean

        if (lockedQuadNorm != null) {
            // Manual user-locked pockets: ZERO jumping, ZERO auto-board wobble!
            quad = lockedQuadNorm.scaled(imageSize)
            boardDetected = true
        } else {
            val detection = BoardDetector.detect(frame)
            val rawQuad = detection.quad ?: previous?.quadNormalized?.scaled(imageSize)
                ?: return LiveAnalysisResult(summary = "Board not found — tap SET to lock 4 pockets.")
            val prevQuad = previous?.quadNormalized?.scaled(imageSize)
            quad = if (detection.quad != null && prevQuad != null && rawQuad.meanCornerDistance(prevQuad) < imageSize.x * 0.08) {
                fun lerp(a: Vec2, b: Vec2) = Vec2(a.x * 0.65 + b.x * 0.35, a.y * 0.65 + b.y * 0.35)
                BoardQuad(
                    topLeft = lerp(prevQuad.topLeft, rawQuad.topLeft),
                    topRight = lerp(prevQuad.topRight, rawQuad.topRight),
                    bottomRight = lerp(prevQuad.bottomRight, rawQuad.bottomRight),
                    bottomLeft = lerp(prevQuad.bottomLeft, rawQuad.bottomLeft)
                )
            } else {
                rawQuad
            }
            boardDetected = detection.quad != null
        }

        val geometry = BoardGeometry.create(quad)
            ?: return LiveAnalysisResult(summary = "Invalid board geometry — tap SET to adjust.")

        // When manually locked, pockets sit at exact inset relative to locked corners (100% FIXED).
        val pockets = if (lockedQuadNorm != null) {
            settings.pockets
        } else if (previous != null && previous.pockets.size == 4 && previous.boardDetected) {
            previous.pockets
        } else {
            refinePocketCenters(frame, geometry, settings.pockets)
        }
        val pieces = PieceDetector.detect(frame, geometry, pockets)
        val coins = pieces.filter { it.kind != PieceKind.STRIKER }
        val striker = pieces.firstOrNull { it.kind == PieceKind.STRIKER }

        // Detect live aiming arrow direction around the striker if present.
        val rawArrowAngle = if (striker != null) detectAimArrowAngle(frame, geometry, striker) else null
        // Smooth angle transition with previous live arrow to prevent micro-jitter.
        val liveArrowAngle = when {
            rawArrowAngle != null && previous?.isLiveArrowDetected == true && previous.activeAimAngle != null -> {
                val delta = com.carromguide.engine.GeometryMath.shortestAngleDelta(previous.activeAimAngle, rawArrowAngle)
                if (kotlin.math.abs(delta) < 0.6) {
                    com.carromguide.engine.GeometryMath.normalizeAngle(previous.activeAimAngle + delta * 0.55)
                } else rawArrowAngle
            }
            else -> rawArrowAngle
        }

        val targetableCoins = if (targetFilter != null) {
            coins.filter { it.kind == targetFilter }
        } else {
            coins
        }

        val recommendations = if (striker != null && targetableCoins.isNotEmpty()) {
            // Pass all coins for accurate blocker/chain physics, filter recommendations to targetFilter!
            AutoCoach.recommend(
                striker = striker,
                coins = coins,
                pockets = pockets,
                limit = 12,
                previousCoinId = previous?.primary?.coinId,
                previousPocketIndex = previous?.primary?.pocketIndex
            ).filter { rec -> targetFilter == null || rec.targetKind == targetFilter }.take(3)
        } else emptyList()

        val primary = recommendations.firstOrNull()

        val activeAimAngle: Double?
        val activeSolution: ShotSolution?
        val usingLiveArrow: Boolean

        if (striker != null && liveArrowAngle != null) {
            usingLiveArrow = true
            activeAimAngle = liveArrowAngle
            activeSolution = TrajectoryEngine.compute(
                ShotRequest(
                    striker = striker,
                    coins = coins,
                    pockets = pockets,
                    targetCoinId = primary?.coinId,
                    aimAngle = liveArrowAngle,
                    guideLength = settings.guideLength,
                    maxRebounds = settings.effectiveReboundCount,
                    predictsCollisions = settings.showCollisionPrediction
                )
            )
        } else {
            // Do NOT show random trajectory lines when the user isn't dragging/aiming the striker!
            usingLiveArrow = false
            activeAimAngle = null
            activeSolution = null
        }

        val summary = when {
            lockedQuadNorm == null && !boardDetected -> "Tap SET to lock 4 pockets"
            striker == null -> "Pockets locked · Waiting for striker"
            usingLiveArrow -> "AIM LIVE · ${coins.size} coins"
            else -> "Striker locked · Drag striker to aim"
        }

        return LiveAnalysisResult(
            quadNormalized = quad.normalized(imageSize),
            pieces = pieces,
            pockets = pockets,
            striker = striker,
            coins = coins,
            recommendations = recommendations,
            primary = primary,
            activeAimAngle = activeAimAngle,
            activeSolution = activeSolution,
            isLiveArrowDetected = usingLiveArrow,
            boardDetected = boardDetected,
            summary = summary
        )
    }

    /**
     * Refines each corner pocket center by finding the dark circular centroid in a small
     * neighborhood around the geometric corner pocket position.
     */
    private fun refinePocketCenters(
        frame: Bitmap,
        geometry: BoardGeometry,
        basePockets: List<Pocket>
    ): List<Pocket> {
        val w = frame.width
        val h = frame.height
        return basePockets.map { pocket ->
            val window = 52.0
            var sumX = 0.0
            var sumY = 0.0
            var count = 0
            val step = 10.0
            var dy = -window
            while (dy <= window) {
                var dx = -window
                while (dx <= window) {
                    val bp = Vec2(
                        (pocket.center.x + dx).coerceIn(4.0, geometry.size - 4.0),
                        (pocket.center.y + dy).coerceIn(4.0, geometry.size - 4.0)
                    )
                    val px = geometry.imagePoint(bp)
                    val ix = px.x.toInt()
                    val iy = px.y.toInt()
                    if (ix in 0 until w && iy in 0 until h) {
                        val c = frame.getPixel(ix, iy)
                        val lum = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                        if (lum < 68.0) {
                            sumX += bp.x
                            sumY += bp.y
                            count++
                        }
                    }
                    dx += step
                }
                dy += step
            }
            if (count >= 4) {
                pocket.copy(center = Vec2(sumX / count, sumY / count))
            } else {
                pocket
            }
        }
    }

    /**
     * Scans radially around the striker looking for a bright, high-contrast aiming arrow /
     * dotted line protruding outward (common in Carrom Pool / Carrom Disc Pool).
     */
    private fun detectAimArrowAngle(
        frame: Bitmap,
        geometry: BoardGeometry,
        striker: CarromPiece
    ): Double? {
        val w = frame.width
        val h = frame.height
        val bins = 180 // 2-degree angular resolution for crisp live striker line tracking
        val scores = DoubleArray(bins)

        // Radii in board units outside the striker disc covering both short drag lines and long arrows.
        val radii = listOf(1.45, 1.80, 2.15, 2.50, 2.85, 3.20, 3.60, 4.00)

        for (bin in 0 until bins) {
            val angle = -PI + (2.0 * PI * bin) / bins
            val dirX = cos(angle)
            val dirY = sin(angle)
            var binScore = 0.0
            var samples = 0

            for (mult in radii) {
                val r = striker.radius * mult
                val bp = Vec2(striker.position.x + dirX * r, striker.position.y + dirY * r)
                if (bp.x < 10 || bp.x > geometry.size - 10 || bp.y < 10 || bp.y > geometry.size - 10) continue
                val px = geometry.imagePoint(bp)
                val ix = px.x.toInt()
                val iy = px.y.toInt()
                if (ix < 0 || ix >= w || iy < 0 || iy >= h) continue

                val c = frame.getPixel(ix, iy)
                val red = Color.red(c)
                val green = Color.green(c)
                val blue = Color.blue(c)
                val lum = 0.299 * red + 0.587 * green + 0.114 * blue

                val perpX = (-dirY * 6.0).toInt()
                val perpY = (dirX * 6.0).toInt()
                val sideLum = if (ix + perpX in 0 until w && iy + perpY in 0 until h &&
                    ix - perpX in 0 until w && iy - perpY in 0 until h
                ) {
                    val c1 = frame.getPixel(ix + perpX, iy + perpY)
                    val c2 = frame.getPixel(ix - perpX, iy - perpY)
                    val l1 = 0.299 * Color.red(c1) + 0.587 * Color.green(c1) + 0.114 * Color.blue(c1)
                    val l2 = 0.299 * Color.red(c2) + 0.587 * Color.green(c2) + 0.114 * Color.blue(c2)
                    (l1 + l2) / 2.0
                } else lum

                val contrast = lum - sideLum
                // Detect bright white, cyan, yellow, or lime aiming lines/arrows over wood surface.
                val isBrightLine = lum > 170.0 && contrast > 20.0
                val isColoredArrow = (green > 165 || blue > 180 || (red > 190 && green > 180)) && kotlin.math.abs(contrast) > 18.0
                if (isBrightLine || isColoredArrow) {
                    binScore += kotlin.math.abs(contrast)
                }
                samples++
            }
            if (samples > 0) scores[bin] = binScore / samples
        }

        val maxIdx = scores.indices.maxByOrNull { scores[it] } ?: return null
        val peak = scores[maxIdx]
        val mean = scores.average()

        if (peak < 18.0 || peak < mean * 3.0) return null
        return -PI + (2.0 * PI * maxIdx) / bins
    }
}
