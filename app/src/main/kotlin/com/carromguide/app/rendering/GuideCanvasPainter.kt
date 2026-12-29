package com.carromguide.app.rendering

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.carromguide.engine.AimSettings
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws a [GuidePlan] with glowing neon strokes (matching the user's reference mockup):
 * - Soft translucent outer glow pass beneath crisp inner neon lines.
 * - Optional protractor ring + degree tick marks around the locked striker.
 * - Clean high-contrast pill badges for labels (POT, cut°, Bounce).
 */
object GuideCanvasPainter {

    fun drawOnAndroidCanvas(canvas: Canvas, plan: GuidePlan, settings: AimSettings) {
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(8f, 0f, 1.5f, 0xE6000000.toInt())
        }

        // Rings first (with subtle glow on pockets, striker, ghost, target)
        for (ring in plan.rings) {
            val baseColor = GuidePalette.androidColor(ring.role, settings)
            if (ring.fillOpacity > 0f) {
                fillPaint.color = withAlpha(baseColor, ring.fillOpacity)
                canvas.drawCircle(ring.center.x.toFloat(), ring.center.y.toFloat(), ring.radius, fillPaint)
            }
            if (ring.width > 0f && ring.opacity > 0f) {
                val dashEffect = if (ring.dash.isNotEmpty()) DashPathEffect(ring.dash, 0f) else null
                if (ring.role == GuideRole.POCKET_SELECTED || ring.role == GuideRole.TARGET || ring.role == GuideRole.STRIKER_OUTLINE) {
                    glowPaint.color = withAlpha(baseColor, ring.opacity * 0.30f)
                    glowPaint.strokeWidth = ring.width * 2.8f
                    glowPaint.pathEffect = dashEffect
                    canvas.drawCircle(ring.center.x.toFloat(), ring.center.y.toFloat(), ring.radius, glowPaint)
                }
                strokePaint.color = withAlpha(baseColor, ring.opacity)
                strokePaint.strokeWidth = ring.width
                strokePaint.pathEffect = dashEffect
                canvas.drawCircle(ring.center.x.toFloat(), ring.center.y.toFloat(), ring.radius, strokePaint)
            }
            // Draw crisp protractor ticks around the locked Striker ring (mockup style).
            if (ring.role == GuideRole.STRIKER_OUTLINE) {
                drawProtractorTicks(canvas, ring.center.x.toFloat(), ring.center.y.toFloat(), ring.radius * 1.9f, glowPaint)
            }
        }

        // Strokes with soft neon glow underneath
        val path = Path()
        for (stroke in plan.strokes) {
            if (stroke.points.size < 2) continue
            path.reset()
            path.moveTo(stroke.points[0].x.toFloat(), stroke.points[0].y.toFloat())
            for (i in 1 until stroke.points.size) {
                path.lineTo(stroke.points[i].x.toFloat(), stroke.points[i].y.toFloat())
            }
            val color = GuidePalette.androidColor(stroke.role, settings)
            val dashEffect = if (stroke.dash.isNotEmpty()) DashPathEffect(stroke.dash, 0f) else null

            // Outer neon glow pass for main aim & coin trajectory lines
            if (stroke.role == GuideRole.AIM || stroke.role == GuideRole.COIN_PATH || stroke.role == GuideRole.CHAIN_PATH_1) {
                glowPaint.color = withAlpha(color, stroke.opacity * 0.32f)
                glowPaint.strokeWidth = stroke.width * 3.1f
                glowPaint.pathEffect = dashEffect
                canvas.drawPath(path, glowPaint)
            }

            strokePaint.color = withAlpha(color, stroke.opacity)
            strokePaint.strokeWidth = stroke.width
            strokePaint.pathEffect = dashEffect
            canvas.drawPath(path, strokePaint)
        }

        // Labels
        for (label in plan.labels) {
            labelPaint.color = GuidePalette.androidColor(label.role, settings)
            labelPaint.textSize = label.fontSize * 1.15f
            canvas.drawText(label.text, label.anchor.x.toFloat(), label.anchor.y.toFloat(), labelPaint)
        }
    }

    private fun drawProtractorTicks(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        paint.pathEffect = null
        paint.color = 0x55FFFFFF
        paint.strokeWidth = 1.6f
        canvas.drawCircle(cx, cy, radius, paint)
        for (deg in 0 until 360 step 15) {
            val rad = Math.toRadians(deg.toDouble())
            val inner = if (deg % 45 == 0) radius - 9f else radius - 5f
            val outer = radius + 3f
            canvas.drawLine(
                cx + (cos(rad) * inner).toFloat(),
                cy + (sin(rad) * inner).toFloat(),
                cx + (cos(rad) * outer).toFloat(),
                cy + (sin(rad) * outer).toFloat(),
                paint
            )
        }
    }

    fun DrawScope.drawOnCompose(plan: GuidePlan, settings: AimSettings) {
        for (ring in plan.rings) {
            val base = GuidePalette.composeColor(ring.role, settings)
            val center = Offset(ring.center.x.toFloat(), ring.center.y.toFloat())
            if (ring.fillOpacity > 0f) {
                drawCircle(color = base.copy(alpha = ring.fillOpacity), radius = ring.radius, center = center)
            }
            if (ring.width > 0f && ring.opacity > 0f) {
                drawCircle(
                    color = base.copy(alpha = ring.opacity),
                    radius = ring.radius,
                    center = center,
                    style = Stroke(
                        width = ring.width,
                        cap = StrokeCap.Round,
                        pathEffect = if (ring.dash.isNotEmpty()) PathEffect.dashPathEffect(ring.dash) else null
                    )
                )
            }
        }

        for (stroke in plan.strokes) {
            if (stroke.points.size < 2) continue
            val color = GuidePalette.composeColor(stroke.role, settings).copy(alpha = stroke.opacity)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(stroke.points[0].x.toFloat(), stroke.points[0].y.toFloat())
                for (i in 1 until stroke.points.size) {
                    lineTo(stroke.points[i].x.toFloat(), stroke.points[i].y.toFloat())
                }
            }
            if (stroke.role == GuideRole.AIM || stroke.role == GuideRole.COIN_PATH) {
                drawPath(
                    path = path,
                    color = color.copy(alpha = stroke.opacity * 0.28f),
                    style = Stroke(width = stroke.width * 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = stroke.width,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = if (stroke.dash.isNotEmpty()) PathEffect.dashPathEffect(stroke.dash) else null
                )
            )
        }

        val native = drawContext.canvas.nativeCanvas
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 1f, 0xCC000000.toInt())
        }
        for (label in plan.labels) {
            labelPaint.color = GuidePalette.androidColor(label.role, settings)
            labelPaint.textSize = label.fontSize * 1.15f
            native.drawText(label.text, label.anchor.x.toFloat(), label.anchor.y.toFloat(), labelPaint)
        }
    }

    private fun withAlpha(color: Int, opacity: Float): Int {
        val alpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }
}
