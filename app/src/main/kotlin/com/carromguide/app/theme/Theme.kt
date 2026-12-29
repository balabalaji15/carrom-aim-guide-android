package com.carromguide.app.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.carromguide.engine.AimSettings

object CarromTheme {
    val Background = Color(0xFF0A0C0B)
    val BackgroundSoft = Color(0xFF101312)
    val Surface = Color(0xFF151917)
    val SurfaceHigh = Color(0xFF1D2320)
    val SurfaceHigher = Color(0xFF252C28)
    val Stroke = Color(0x14FFFFFF)
    val StrokeStrong = Color(0x29FFFFFF)

    val TextPrimary = Color.White
    val TextSecondary = Color(0xA3FFFFFF)
    val TextTertiary = Color(0x66FFFFFF)

    val Lime = Color(0xFFC6FF3D)
    val LimeDeep = Color(0xFF8FD41A)
    val Amber = Color(0xFFFFC857)
    val Cyan = Color(0xFF5CE1E6)
    val Blue = Color(0xFF7FB8FF)
    val Coral = Color(0xFFFF7A6B)
    val Danger = Color(0xFFFF5D6C)
    val Mint = Color(0xFF7CFFB2)
    val Pink = Color(0xFFFF6BCE)
    val Violet = Color(0xFFB388FF)
    val Ink = Color(0xFF0A0C0B)
}

fun parseHexColor(hex: String, fallback: Color = CarromTheme.Lime): Color {
    val normalized = AimSettings.normalizedHex(hex) ?: return fallback
    val value = normalized.drop(1).toLongOrNull(16) ?: return fallback
    return Color((0xFF000000L or value).toInt())
}

fun parseHexColorInt(hex: String, fallback: Int = 0xFFC6FF3D.toInt()): Int {
    val normalized = AimSettings.normalizedHex(hex) ?: return fallback
    val value = normalized.drop(1).toLongOrNull(16) ?: return fallback
    return (0xFF000000L or value).toInt()
}

private val DarkColors = darkColorScheme(
    primary = CarromTheme.Lime,
    onPrimary = CarromTheme.Ink,
    secondary = CarromTheme.Cyan,
    onSecondary = CarromTheme.Ink,
    background = CarromTheme.Background,
    onBackground = CarromTheme.TextPrimary,
    surface = CarromTheme.Surface,
    onSurface = CarromTheme.TextPrimary,
    surfaceVariant = CarromTheme.SurfaceHigh,
    onSurfaceVariant = CarromTheme.TextSecondary,
    error = CarromTheme.Danger
)

@Composable
fun CarromAimGuideTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
