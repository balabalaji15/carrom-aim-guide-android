package com.carromguide.app.detection

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.carromguide.engine.BoardMetrics
import com.carromguide.engine.CarromPiece
import com.carromguide.engine.PieceKind
import com.carromguide.engine.Pocket

/** Draws a crisp synthetic carrom board for Demo / Play mode & home previews. */
object DemoBoardRenderer {

    fun renderBoard(sizePx: Int = 1000, pockets: List<Pocket> = Pocket.all()): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = sizePx / BoardMetrics.SIZE.toFloat()

        // Outer wooden frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3E2723") }
        canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), 48f * s, 48f * s, framePaint)

        // Playing surface
        val pad = 28f * s
        val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0D9B5") }
        canvas.drawRoundRect(RectF(pad, pad, sizePx - pad, sizePx - pad), 22f * s, 22f * s, boardPaint)

        // Inner thin border lines
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#2B1F16")
            strokeWidth = 2.5f * s
        }
        canvas.drawRect(110f * s, 110f * s, 890f * s, 890f * s, linePaint)

        // Baselines
        drawBaseline(canvas, 150f * s, s)
        drawBaseline(canvas, 850f * s, s)

        // Center rosette
        val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#8D2B24")
            strokeWidth = 3f * s
        }
        canvas.drawCircle(500f * s, 500f * s, 95f * s, centerPaint)
        canvas.drawCircle(500f * s, 500f * s, 28f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C63D2F")
        })

        // Pockets
        val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111111") }
        for (p in pockets) {
            canvas.drawCircle((p.center.x * s).toFloat(), (p.center.y * s).toFloat(), (p.radius * s).toFloat(), pocketPaint)
        }

        return bitmap
    }

    private fun drawBaseline(canvas: Canvas, y: Float, s: Float) {
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2B1F16")
            strokeWidth = 3f * s
        }
        val redFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C63D2F") }
        canvas.drawLine(170f * s, y - 16f * s, 830f * s, y - 16f * s, linePaint)
        canvas.drawLine(170f * s, y + 16f * s, 830f * s, y + 16f * s, linePaint)
        canvas.drawCircle(170f * s, y, 16f * s, redFill)
        canvas.drawCircle(830f * s, y, 16f * s, redFill)
    }

    fun drawPieceOnCanvas(canvas: Canvas, piece: CarromPiece, scale: Float, selected: Boolean = false) {
        val cx = (piece.position.x * scale).toFloat()
        val cy = (piece.position.y * scale).toFloat()
        val r = (piece.radius * scale).toFloat()

        // Soft drop shadow
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
        canvas.drawCircle(cx + 2f, cy + 3f, r, shadow)

        val fillColor = when (piece.kind) {
            PieceKind.WHITE -> Color.parseColor("#F5F0E1")
            PieceKind.BLACK -> Color.parseColor("#22252A")
            PieceKind.QUEEN -> Color.parseColor("#E03152")
            PieceKind.STRIKER -> Color.parseColor("#6EE7FF")
        }
        val rimColor = when (piece.kind) {
            PieceKind.WHITE -> Color.parseColor("#B5A78A")
            PieceKind.BLACK -> Color.parseColor("#59606B")
            PieceKind.QUEEN -> Color.parseColor("#FF8DA1")
            PieceKind.STRIKER -> Color.parseColor("#FFFFFF")
        }

        canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor })
        canvas.drawCircle(cx, cy, r * 0.88f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = rimColor
            strokeWidth = maxOf(1.5f, r * 0.14f)
        })
        if (piece.kind == PieceKind.STRIKER) {
            canvas.drawCircle(cx, cy, r * 0.42f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = 0xAA0A2A33.toInt()
                strokeWidth = maxOf(1.2f, r * 0.1f)
            })
        }
        if (selected) {
            canvas.drawCircle(cx, cy, r + 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.parseColor("#FFC857")
                strokeWidth = 3f
            })
        }
    }
}
