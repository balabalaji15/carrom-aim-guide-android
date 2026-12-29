package com.carromguide.app.rendering

import androidx.compose.ui.graphics.Color
import com.carromguide.app.theme.CarromTheme
import com.carromguide.app.theme.parseHexColor
import com.carromguide.app.theme.parseHexColorInt
import com.carromguide.engine.AimSettings
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.CarromPiece
import com.carromguide.engine.ShotSolution
import com.carromguide.engine.Vec2
import java.util.UUID

enum class GuideRole {
    AIM,
    STALK,
    HANDLE,
    GHOST,
    TARGET,
    COIN_OUTLINE,
    STRIKER_OUTLINE,
    POCKET,
    POCKET_SELECTED,
    COIN_PATH,
    COIN_PATH_ALT,
    CHAIN_PATH_1,
    CHAIN_PATH_2,
    DEFLECTION,
    REBOUND,
    SUCCESS,
    LABEL,
    WARNING
}

object GuidePalette {
    fun composeColor(role: GuideRole, settings: AimSettings): Color {
        val accent = parseHexColor(settings.lineColorHex)
        return when (role) {
            GuideRole.AIM, GuideRole.HANDLE -> accent
            GuideRole.STALK, GuideRole.GHOST, GuideRole.COIN_OUTLINE,
            GuideRole.STRIKER_OUTLINE, GuideRole.POCKET, GuideRole.LABEL -> Color.White
            GuideRole.TARGET, GuideRole.POCKET_SELECTED -> CarromTheme.Amber
            GuideRole.COIN_PATH -> CarromTheme.Cyan
            GuideRole.COIN_PATH_ALT -> Color(0xFFFF9F6B)
            GuideRole.CHAIN_PATH_1 -> CarromTheme.Pink
            GuideRole.CHAIN_PATH_2 -> CarromTheme.Violet
            GuideRole.DEFLECTION, GuideRole.REBOUND -> Color(0xFF9DB9FF)
            GuideRole.SUCCESS -> CarromTheme.Mint
            GuideRole.WARNING -> CarromTheme.Coral
        }
    }

    fun androidColor(role: GuideRole, settings: AimSettings): Int {
        val accent = parseHexColorInt(settings.lineColorHex)
        return when (role) {
            GuideRole.AIM, GuideRole.HANDLE -> accent
            GuideRole.STALK, GuideRole.GHOST, GuideRole.COIN_OUTLINE,
            GuideRole.STRIKER_OUTLINE, GuideRole.POCKET, GuideRole.LABEL -> 0xFFFFFFFF.toInt()
            GuideRole.TARGET, GuideRole.POCKET_SELECTED -> 0xFFFFC857.toInt()
            GuideRole.COIN_PATH -> 0xFF5CE1E6.toInt()
            GuideRole.COIN_PATH_ALT -> 0xFFFF9F6B.toInt()
            GuideRole.CHAIN_PATH_1 -> 0xFFFF6BCE.toInt()
            GuideRole.CHAIN_PATH_2 -> 0xFFB388FF.toInt()
            GuideRole.DEFLECTION, GuideRole.REBOUND -> 0xFF9DB9FF.toInt()
            GuideRole.SUCCESS -> 0xFF7CFFB2.toInt()
            GuideRole.WARNING -> 0xFFFF7A6B.toInt()
        }
    }
}

data class GuideStroke(
    val points: List<Vec2>,
    val role: GuideRole,
    val width: Float,
    val dash: FloatArray = floatArrayOf(),
    val opacity: Float = 1f
)

data class GuideRing(
    val center: Vec2,
    val radius: Float,
    val role: GuideRole,
    val width: Float,
    val dash: FloatArray = floatArrayOf(),
    val opacity: Float = 1f,
    val fillOpacity: Float = 0f
)

data class GuideLabel(
    val text: String,
    val anchor: Vec2,
    val role: GuideRole,
    val fontSize: Float
)

data class GuidePlan(
    val strokes: List<GuideStroke> = emptyList(),
    val rings: List<GuideRing> = emptyList(),
    val labels: List<GuideLabel> = emptyList()
) {
    val isEmpty: Boolean get() = strokes.isEmpty() && rings.isEmpty() && labels.isEmpty()
}

data class GuideInput(
    val geometry: BoardGeometry,
    val striker: CarromPiece?,
    val coins: List<CarromPiece>,
    val targetCoinId: UUID?,
    val selectedPocketIndex: Int?,
    val aimAngle: Double,
    val solution: ShotSolution?,
    val settings: AimSettings,
    val showHandle: Boolean = true,
    val pocketsOverride: List<com.carromguide.engine.Pocket>? = null
)
