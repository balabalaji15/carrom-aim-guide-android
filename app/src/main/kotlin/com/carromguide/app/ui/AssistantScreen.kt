package com.carromguide.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carromguide.app.data.SettingsStore
import com.carromguide.app.detection.DemoBoardRenderer
import com.carromguide.app.model.AimSession
import com.carromguide.app.rendering.AimGuideBuilder
import com.carromguide.app.rendering.GuideCanvasPainter.drawOnCompose
import com.carromguide.app.rendering.GuideInput
import com.carromguide.app.theme.CarromTheme
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardMetrics
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.ShotVerdict
import com.carromguide.engine.Vec2
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2

@Composable
fun AssistantScreen(session: AimSession, settingsStore: SettingsStore) {
    val state by session.state.collectAsState()
    val settings by settingsStore.settings.collectAsState()
    var draggedPieceId by remember { mutableStateOf<UUID?>(null) }

    // 60 FPS physics loop when simulating a practice shot.
    LaunchedEffect(state.isSimulating) {
        if (!state.isSimulating) return@LaunchedEffect
        var lastNs = 0L
        while (state.isSimulating) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 1.0 / 60.0 else ((ns - lastNs) / 1_000_000_000.0).coerceIn(0.0, 0.05)
                lastNs = ns
                session.stepSimulation(dt)
            }
        }
    }

    val verdictText = when (val v = state.solution?.verdict) {
        is ShotVerdict.TargetPotted -> "POT → ${settings.pockets.firstOrNull { it.index == v.pocketIndex }?.shortName ?: "P${v.pocketIndex}"}"
        ShotVerdict.TargetHitNotPotted -> "Target hit · no pot"
        ShotVerdict.HitOtherCoin -> "Blocked by another coin"
        ShotVerdict.NoCoinHit -> "Clear lane (no coin hit)"
        ShotVerdict.NoTarget, null -> "Tap a coin to target"
    }
    val verdictColor = when (state.solution?.verdict) {
        is ShotVerdict.TargetPotted -> CarromTheme.Mint
        ShotVerdict.TargetHitNotPotted -> CarromTheme.Cyan
        ShotVerdict.HitOtherCoin -> CarromTheme.Coral
        else -> CarromTheme.TextSecondary
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarromTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Aim Assistant", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(verdictColor.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(verdictText, color = verdictColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Interactive board canvas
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
                        detectTapGestures { offset ->
                            val s = size.width.toDouble()
                            val bp = Vec2(offset.x / s * BoardMetrics.SIZE, offset.y / s * BoardMetrics.SIZE)
                            val hitCoin = state.coins.minByOrNull { it.position.distance(bp) }
                            if (hitCoin != null && hitCoin.position.distance(bp) <= hitCoin.radius * 2.1) {
                                session.selectTarget(hitCoin.id)
                                return@detectTapGestures
                            }
                            val hitPocket = settings.pockets.minByOrNull { it.center.distance(bp) }
                            if (hitPocket != null && hitPocket.center.distance(bp) <= hitPocket.radius * 2.2) {
                                session.selectPocket(hitPocket.index)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val s = size.width.toDouble()
                                val bp = Vec2(start.x / s * BoardMetrics.SIZE, start.y / s * BoardMetrics.SIZE)
                                val piece = state.pieces.minByOrNull { it.position.distance(bp) }
                                draggedPieceId = if (piece != null && piece.position.distance(bp) <= piece.radius * 1.9) {
                                    piece.id
                                } else null
                            },
                            onDragEnd = { draggedPieceId = null },
                            onDragCancel = { draggedPieceId = null },
                            onDrag = { change, _ ->
                                change.consume()
                                val s = size.width.toDouble()
                                val bp = Vec2(change.position.x / s * BoardMetrics.SIZE, change.position.y / s * BoardMetrics.SIZE)
                                val id = draggedPieceId
                                if (id != null) {
                                    session.movePiece(id, bp)
                                } else {
                                    state.striker?.let { striker ->
                                        val delta = bp - striker.position
                                        session.setAimAngle(atan2(delta.y, delta.x))
                                    }
                                }
                            }
                        )
                    }
            ) {
                val bmp = state.sourceBitmap
                if (bmp != null) {
                    drawImage(
                        image = bmp.asImageBitmap(),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt())
                    )
                }

                val scale = (size.width / BoardMetrics.SIZE).toFloat()
                val native = drawContext.canvas.nativeCanvas
                for (piece in state.pieces) {
                    DemoBoardRenderer.drawPieceOnCanvas(
                        canvas = native,
                        piece = piece,
                        scale = scale,
                        selected = piece.id == state.targetCoinId
                    )
                }

                val quad = BoardQuad(
                    Vec2(0.0, 0.0),
                    Vec2(size.width.toDouble(), 0.0),
                    Vec2(size.width.toDouble(), size.height.toDouble()),
                    Vec2(0.0, size.height.toDouble())
                )
                val geom = BoardGeometry.create(quad)
                if (geom != null) {
                    val plan = AimGuideBuilder.build(
                        GuideInput(
                            geometry = geom,
                            striker = state.striker,
                            coins = state.coins,
                            targetCoinId = state.targetCoinId,
                            selectedPocketIndex = state.selectedPocketIndex,
                            aimAngle = state.aimAngle,
                            solution = state.solution,
                            settings = settings,
                            showHandle = !state.isSimulating
                        ),
                        unit = density
                    )
                    drawOnCompose(plan, settings)
                }
            }
        }

        // Fine aim controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(CarromTheme.Surface)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Aim Angle", color = CarromTheme.TextSecondary, fontSize = 12.sp)
                Text("${((state.aimAngle * 180.0 / PI)).toInt()}°", color = CarromTheme.Lime, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Slider(
                value = state.aimAngle.toFloat(),
                onValueChange = { session.setAimAngle(it.toDouble()) },
                valueRange = (-PI).toFloat()..PI.toFloat(),
                colors = SliderDefaults.colors(thumbColor = CarromTheme.Lime, activeTrackColor = CarromTheme.Lime)
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { session.nudgeAim(-1.0) }, modifier = Modifier.weight(1f)) { Text("-1°") }
                OutlinedButton(onClick = { session.nudgeAim(-0.2) }, modifier = Modifier.weight(1f)) { Text("-0.2°") }
                OutlinedButton(onClick = { session.nudgeAim(0.2) }, modifier = Modifier.weight(1f)) { Text("+0.2°") }
                OutlinedButton(onClick = { session.nudgeAim(1.0) }, modifier = Modifier.weight(1f)) { Text("+1°") }
            }
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Power (${(state.shotPower * 100).toInt()}%)", color = CarromTheme.TextSecondary, fontSize = 12.sp)
                Text("Potted: ${state.pottedCount}", color = CarromTheme.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = state.shotPower.toFloat(),
                onValueChange = { session.setShotPower(it.toDouble()) },
                valueRange = 0.2f..1f,
                colors = SliderDefaults.colors(thumbColor = CarromTheme.Cyan, activeTrackColor = CarromTheme.Cyan)
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { session.launchShot() },
                    enabled = !state.isSimulating,
                    colors = ButtonDefaults.buttonColors(containerColor = CarromTheme.Lime, contentColor = CarromTheme.Ink),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.isSimulating) "Rolling…" else "Shoot!", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = { session.loadDemoBoard() }, modifier = Modifier.weight(1f)) {
                    Text("Reset Board")
                }
            }
        }

        // AutoCoach recommendations
        if (state.recommendations.isNotEmpty()) {
            Text("Best Shots (AutoCoach)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.recommendations) { rec ->
                    Column(
                        modifier = Modifier
                            .width(175.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CarromTheme.SurfaceHigh)
                            .border(1.dp, CarromTheme.Stroke, RoundedCornerShape(14.dp))
                            .clickable { session.applyRecommendation(rec) }
                            .padding(12.dp)
                    ) {
                        Text("${rec.targetKind.shortLabel} → ${rec.pocketShortName}", color = CarromTheme.Lime, fontWeight = FontWeight.Bold)
                        Text("${rec.cutAngleDegrees.toInt()}° cut", color = CarromTheme.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
        Text(state.statusNote, color = CarromTheme.TextTertiary, fontSize = 12.sp)
    }
}
