package com.carromguide.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carromguide.app.data.SettingsStore
import com.carromguide.app.detection.BoardDetector
import com.carromguide.app.model.AimSession
import com.carromguide.app.theme.CarromTheme
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.Vec2

@Composable
fun CalibrationScreen(
    session: AimSession,
    settingsStore: SettingsStore,
    onApplied: () -> Unit
) {
    val state by session.state.collectAsState()
    val settings by settingsStore.settings.collectAsState()
    val bmp = state.sourceBitmap
    val imgSize = remember(bmp) {
        if (bmp != null) Vec2(bmp.width.toDouble(), bmp.height.toDouble()) else Vec2(1000.0, 1000.0)
    }
    var cornersNorm by remember(state.boardQuad) {
        mutableStateOf(state.boardQuad.normalized(imgSize))
    }
    var activeCorner by remember { mutableIntStateOf(-1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarromTheme.Background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Board Calibration", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Drag the 4 lime corners to align with the inner playing surface of the board.", color = CarromTheme.TextSecondary, fontSize = 13.sp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(CarromTheme.Surface)
                .border(1.dp, CarromTheme.StrokeStrong, RoundedCornerShape(18.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val nx = (start.x / size.width).toDouble()
                                val ny = (start.y / size.height).toDouble()
                                val pt = Vec2(nx, ny)
                                val pts = cornersNorm.points
                                activeCorner = pts.indices.minByOrNull { pts[it].distance(pt) } ?: -1
                            },
                            onDragEnd = { activeCorner = -1 },
                            onDragCancel = { activeCorner = -1 },
                            onDrag = { change, _ ->
                                change.consume()
                                val nx = (change.position.x / size.width).coerceIn(0f, 1f).toDouble()
                                val ny = (change.position.y / size.height).coerceIn(0f, 1f).toDouble()
                                val p = Vec2(nx, ny)
                                cornersNorm = when (activeCorner) {
                                    0 -> cornersNorm.copy(topLeft = p)
                                    1 -> cornersNorm.copy(topRight = p)
                                    2 -> cornersNorm.copy(bottomRight = p)
                                    3 -> cornersNorm.copy(bottomLeft = p)
                                    else -> cornersNorm
                                }
                            }
                        )
                    }
            ) {
                if (bmp != null) {
                    drawImage(
                        image = bmp.asImageBitmap(),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt())
                    )
                }
                val pts = cornersNorm.points.map {
                    Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat())
                }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    lineTo(pts[3].x, pts[3].y)
                    close()
                }
                drawPath(path, CarromTheme.Lime, style = Stroke(width = 4f))

                // Grid & pocket previews
                val geom = BoardGeometry.create(cornersNorm.scaled(Vec2(size.width.toDouble(), size.height.toDouble())))
                if (geom != null) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                    for (t in listOf(250.0, 500.0, 750.0)) {
                        val h0 = geom.imagePoint(Vec2(0.0, t))
                        val h1 = geom.imagePoint(Vec2(1000.0, t))
                        drawLine(Color.White.copy(alpha = 0.35f), Offset(h0.x.toFloat(), h0.y.toFloat()), Offset(h1.x.toFloat(), h1.y.toFloat()), 2f, pathEffect = dash)
                        val v0 = geom.imagePoint(Vec2(t, 0.0))
                        val v1 = geom.imagePoint(Vec2(t, 1000.0))
                        drawLine(Color.White.copy(alpha = 0.35f), Offset(v0.x.toFloat(), v0.y.toFloat()), Offset(v1.x.toFloat(), v1.y.toFloat()), 2f, pathEffect = dash)
                    }
                    for (pocket in settings.pockets) {
                        val pc = geom.imagePoint(pocket.center)
                        drawCircle(CarromTheme.Amber.copy(alpha = 0.7f), radius = 16f, center = Offset(pc.x.toFloat(), pc.y.toFloat()), style = Stroke(3f))
                    }
                }

                // Draggable handles
                for (p in pts) {
                    drawCircle(CarromTheme.Ink.copy(alpha = 0.65f), radius = 22f, center = p)
                    drawCircle(CarromTheme.Lime, radius = 15f, center = p, style = Stroke(5f))
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = {
                    if (bmp != null) {
                        val det = BoardDetector.detect(bmp)
                        det.quad?.let { cornersNorm = it.normalized(imgSize) }
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Auto-Detect")
            }
            Button(
                onClick = {
                    session.applyCalibration(cornersNorm.scaled(imgSize))
                    onApplied()
                },
                colors = ButtonDefaults.buttonColors(containerColor = CarromTheme.Lime, contentColor = CarromTheme.Ink),
                modifier = Modifier.weight(1f)
            ) {
                Text("Apply & Detect", fontWeight = FontWeight.Bold)
            }
        }
    }
}
