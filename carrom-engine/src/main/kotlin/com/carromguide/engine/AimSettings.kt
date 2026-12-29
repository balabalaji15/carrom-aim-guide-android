package com.carromguide.engine

/** All user-configurable aiming preferences. */
data class AimSettings(
    val lineColorHex: String = "#C6FF3D",
    val lineWidth: Double = 3.5,
    val lineOpacity: Double = 0.95,
    val guideLength: Double = 1000.0,
    val showArrow: Boolean = true,
    val showTrajectories: Boolean = true,
    val showCollisionPrediction: Boolean = true,
    val showReboundPrediction: Boolean = true,
    val reboundCount: Int = 1,
    val showLabels: Boolean = true,
    val sensitivity: Double = 1.0,
    val pocketRadius: Double = BoardMetrics.DEFAULT_POCKET_RADIUS,
    val pocketInset: Double = BoardMetrics.DEFAULT_POCKET_INSET
) {
    val pockets: List<Pocket>
        get() = Pocket.all(inset = pocketInset, radius = pocketRadius)

    val effectiveReboundCount: Int
        get() = if (showReboundPrediction) reboundCount else 0

    fun sanitized(): AimSettings = copy(
        lineColorHex = normalizedHex(lineColorHex) ?: DEFAULT.lineColorHex,
        lineWidth = GeometryMath.clamp(lineWidth, 1.0, 10.0),
        lineOpacity = GeometryMath.clamp(lineOpacity, 0.15, 1.0),
        guideLength = GeometryMath.clamp(guideLength, 150.0, 1500.0),
        reboundCount = reboundCount.coerceIn(0, 3),
        sensitivity = GeometryMath.clamp(sensitivity, 0.25, 2.5),
        pocketRadius = GeometryMath.clamp(pocketRadius, 20.0, 80.0),
        pocketInset = GeometryMath.clamp(pocketInset, 20.0, 110.0)
    )

    companion object {
        val DEFAULT = AimSettings()

        val LINE_COLOR_PRESETS = listOf(
            "#C6FF3D", "#5CE1E6", "#FFFFFF", "#FFC857", "#FF6B9A", "#FF8A3D"
        )

        fun normalizedHex(raw: String): String? {
            var hex = raw.trim().uppercase()
            if (hex.startsWith("#")) hex = hex.substring(1)
            if (hex.length != 6) return null
            if (!hex.all { it in '0'..'9' || it in 'A'..'F' }) return null
            return "#$hex"
        }
    }
}
