package com.carromguide.app.live

import android.graphics.Bitmap
import com.carromguide.app.detection.BoardDetector
import com.carromguide.app.detection.PieceDetector
import com.carromguide.engine.AimSettings
import com.carromguide.engine.AutoCoach
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.CarromPiece
import com.carromguide.engine.PieceKind
import com.carromguide.engine.ShotRecommendation
import com.carromguide.engine.Vec2

data class LiveAnalysisResult(
    val quadNormalized: BoardQuad? = null,
    val pieces: List<CarromPiece> = emptyList(),
    val striker: CarromPiece? = null,
    val coins: List<CarromPiece> = emptyList(),
    val recommendations: List<ShotRecommendation> = emptyList(),
    val primary: ShotRecommendation? = null,
    val boardDetected: Boolean = false,
    val summary: String = "Waiting for frames…"
)

/**
 * Analyses live MediaProjection frames, reusing the last board quad to prevent flicker
 * and applying AutoCoach hysteresis so the best-shot overlay stays rock-steady.
 */
object LiveFrameAnalyzer {

    fun analyze(
        frame: Bitmap,
        settings: AimSettings,
        previous: LiveAnalysisResult?
    ): LiveAnalysisResult {
        val imageSize = Vec2(frame.width.toDouble(), frame.height.toDouble())
        val detection = BoardDetector.detect(frame)
        val quad = detection.quad ?: previous?.quadNormalized?.scaled(imageSize)
            ?: return LiveAnalysisResult(summary = "Board not found — keep full board visible.")

        val geometry = BoardGeometry.create(quad)
            ?: return LiveAnalysisResult(summary = "Invalid board geometry.")

        val pockets = settings.pockets
        val pieces = PieceDetector.detect(frame, geometry, pockets)
        val coins = pieces.filter { it.kind != PieceKind.STRIKER }
        val striker = pieces.firstOrNull { it.kind == PieceKind.STRIKER }

        val recommendations = if (striker != null && coins.isNotEmpty()) {
            AutoCoach.recommend(
                striker = striker,
                coins = coins,
                pockets = pockets,
                limit = 3,
                previousCoinId = previous?.primary?.coinId,
                previousPocketIndex = previous?.primary?.pocketIndex
            )
        } else emptyList()

        val primary = recommendations.firstOrNull()
        val summary = when {
            striker == null -> "Striker not detected"
            coins.isEmpty() -> "No coins detected"
            primary != null -> "${primary.targetKind.displayName} → ${primary.pocketShortName} · ${primary.cutAngleDegrees.toInt()}° cut"
            else -> "${coins.size} coins tracked · no direct pot"
        }

        return LiveAnalysisResult(
            quadNormalized = quad.normalized(imageSize),
            pieces = pieces,
            striker = striker,
            coins = coins,
            recommendations = recommendations,
            primary = primary,
            boardDetected = detection.quad != null,
            summary = summary
        )
    }
}
