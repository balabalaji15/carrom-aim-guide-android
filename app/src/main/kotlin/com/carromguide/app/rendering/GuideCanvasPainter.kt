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

/**
 * Draws a [GuidePlan] onto either:
 * - A hardware-accelerated Android [Canvas] (used by the floating touch-through overlay service)
 * - A Jetpack Compose [DrawScope] (used by the interactive Aim Assistant canvas)
 */
object GuideCanvasPainter {

    fun drawOnAndroidCanvas(canvas: Canvas, plan: GuidePlan, settings: AimSettings) {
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
            setShadowLayer(6f, 0f, 1f, 0xCC000000.toInt())
        }

        // Rings first
        for (ring in plan.rings) {
            val baseColor = GuidePalette.androidColor(ring.role, settings)
            if (ring.fillOpacity > 0f) {
                fillPaint.color = withAlpha(baseColor, ring.fillOpacity)
                canvas.drawCircle(ring.center.x.toFloat(), ring.center.y.toFloat(), ring.radius, fillPaint)
            }
            if (ring.width > 0f && ring.opacity > 0f) {
                strokePaint.color = withAlpha(baseColor, ring.opacity)
                strokePaint.strokeWidth = ring.width
                strokePaint.pathEffect = if (ring.dash.isNotEmpty()) DashPathEffect(ring.dash, 0f) else null
                canvas.drawCircle(ring.center.x.toFloat(), ring.center.y.toFloat(), ring.radius, strokePaint)
            }
        }

        // Strokes
        val path = Path()
        for (stroke in plan.strokes) {
            if (stroke.points.size < 2) continue
            path.reset()
            path.moveTo(stroke.points[0].x.toFloat(), stroke.points[0].y.toFloat())
            for (i in 1 until stroke.points.size) {
                path.lineTo(stroke.points[i].x.toFloat(), stroke.points[i].y.toFloat())
            }
            strokePaint.color = withAlpha(GuidePalette.androidColor(stroke.role, settings), stroke.opacity)
            strokePaint.strokeWidth = stroke.width
            strokePaint.pathEffect = if (stroke.dash.isNotEmpty()) DashPathEffect(stroke.dash, 0f) else null
            canvas.drawPath(path, strokePaint)
        }

        // Labels
        for (label in plan.labels) {
            labelPaint.color = GuidePalette.androidColor(label.role, settings)
            labelPaint.textSize = label.fontSize * 1.15f
            canvas.drawText(label.text, label.anchor.x.toFloat(), label.anchor.y.toFloat(), labelPaint)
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
