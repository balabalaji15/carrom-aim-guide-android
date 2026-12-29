package com.carromguide.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class CarromEngineTest {

    @Test
    fun standardLayoutHasExpectedCounts() {
        val pieces = BoardLayouts.standard()
        assertEquals(20, pieces.size)
        assertEquals(1, pieces.count { it.kind == PieceKind.QUEEN })
        assertEquals(9, pieces.count { it.kind == PieceKind.WHITE })
        assertEquals(9, pieces.count { it.kind == PieceKind.BLACK })
        assertEquals(1, pieces.count { it.kind == PieceKind.STRIKER })
    }

    @Test
    fun homographyRoundTripIsAccurate() {
        val quad = BoardQuad(
            topLeft = Vec2(120.0, 90.0),
            topRight = Vec2(910.0, 110.0),
            bottomRight = Vec2(880.0, 920.0),
            bottomLeft = Vec2(80.0, 890.0)
        )
        val geometry = BoardGeometry.create(quad)
        assertNotNull(geometry)
        val boardPoint = Vec2(340.0, 620.0)
        val imagePoint = geometry!!.imagePoint(boardPoint)
        val recovered = geometry.boardPoint(imagePoint)
        assertTrue(boardPoint.distance(recovered) < 1e-6)
    }

    @Test
    fun autoAimPotsOpenCornerShot() {
        val pockets = Pocket.all()
        val striker = CarromPiece(kind = PieceKind.STRIKER, position = Vec2(500.0, 850.0), radius = BoardMetrics.DEFAULT_STRIKER_RADIUS)
        val target = CarromPiece(kind = PieceKind.WHITE, position = Vec2(240.0, 260.0), radius = BoardMetrics.DEFAULT_COIN_RADIUS)
        val result = AutoAimSolver.plan(
            striker = striker,
            coins = listOf(target),
            targetCoinId = target.id,
            pocket = pockets[0],
            pockets = pockets
        )
        assertTrue(result.isFeasible)
        assertNull(result.issue)
        assertEquals(0, result.solution?.pottedPocketIndex)
    }

    @Test
    fun trajectoryPredictsSecondaryChainCollision() {
        val pockets = Pocket.all()
        val striker = CarromPiece(kind = PieceKind.STRIKER, position = Vec2(500.0, 850.0), radius = BoardMetrics.DEFAULT_STRIKER_RADIUS)
        val coinA = CarromPiece(kind = PieceKind.WHITE, position = Vec2(500.0, 600.0), radius = BoardMetrics.DEFAULT_COIN_RADIUS)
        val coinB = CarromPiece(kind = PieceKind.BLACK, position = Vec2(500.0, 460.0), radius = BoardMetrics.DEFAULT_COIN_RADIUS)
        val solution = TrajectoryEngine.compute(
            ShotRequest(
                striker = striker,
                coins = listOf(coinA, coinB),
                pockets = pockets,
                targetCoinId = coinA.id,
                aimAngle = -PI / 2.0,
                guideLength = 1000.0,
                maxRebounds = 1
            )
        )
        assertNotNull(solution)
        assertEquals(coinA.id, solution!!.firstHitCoinId)
        assertTrue(solution.secondaryCoinPaths.isNotEmpty())
        assertEquals(coinB.id, solution.secondaryCoinPaths.first().coinId)
    }

    @Test
    fun autoCoachRecommendsFeasibleBestShot() {
        val pockets = Pocket.all()
        val striker = CarromPiece(kind = PieceKind.STRIKER, position = Vec2(500.0, 850.0), radius = BoardMetrics.DEFAULT_STRIKER_RADIUS)
        val easy = CarromPiece(kind = PieceKind.WHITE, position = Vec2(200.0, 220.0), radius = BoardMetrics.DEFAULT_COIN_RADIUS)
        val recs = AutoCoach.recommend(striker, listOf(easy), pockets)
        assertTrue(recs.isNotEmpty())
        assertEquals(easy.id, recs.first().coinId)
        assertEquals(0, recs.first().pocketIndex)
    }

    @Test
    fun simulatorMovesAndStopsWithFriction() {
        val pockets = Pocket.all()
        val pieces = listOf(
            CarromPiece(kind = PieceKind.STRIKER, position = Vec2(500.0, 800.0), radius = BoardMetrics.DEFAULT_STRIKER_RADIUS)
        )
        var state = BoardSimulator.initialState(pieces, -PI / 2.0, 0.5)
        var stillMoving = true
        repeat(180) {
            val res = BoardSimulator.step(state, 1.0 / 60.0, pockets)
            state = res.pieces
            stillMoving = res.isMoving
        }
        assertTrue(state.isNotEmpty())
        assertTrue(abs(state.first().piece.position.y - 800.0) > 20.0)
        assertTrue(!stillMoving)
    }

    @Test
    fun settingsSanitizationClampsOutOfRangeValues() {
        val s = AimSettings(
            lineColorHex = "bad",
            lineWidth = 50.0,
            lineOpacity = 0.0,
            guideLength = 10.0,
            reboundCount = 9,
            sensitivity = 10.0,
            pocketRadius = 5.0,
            pocketInset = 500.0
        ).sanitized()
        assertEquals("#C6FF3D", s.lineColorHex)
        assertEquals(10.0, s.lineWidth, 1e-9)
        assertEquals(0.15, s.lineOpacity, 1e-9)
        assertEquals(150.0, s.guideLength, 1e-9)
        assertEquals(3, s.reboundCount)
        assertEquals(2.5, s.sensitivity, 1e-9)
        assertEquals(20.0, s.pocketRadius, 1e-9)
        assertEquals(110.0, s.pocketInset, 1e-9)
    }
}
