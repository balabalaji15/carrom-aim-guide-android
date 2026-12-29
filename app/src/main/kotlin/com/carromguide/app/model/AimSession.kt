package com.carromguide.app.model

import android.graphics.Bitmap
import com.carromguide.app.data.SettingsStore
import com.carromguide.app.detection.BoardDetector
import com.carromguide.app.detection.DemoBoardRenderer
import com.carromguide.app.detection.PieceDetector
import com.carromguide.engine.AimSettings
import com.carromguide.engine.AutoAimSolver
import com.carromguide.engine.AutoCoach
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardLayouts
import com.carromguide.engine.BoardMetrics
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.BoardSimulator
import com.carromguide.engine.CarromPiece
import com.carromguide.engine.GeometryMath
import com.carromguide.engine.PieceKind
import com.carromguide.engine.ShotRecommendation
import com.carromguide.engine.ShotRequest
import com.carromguide.engine.ShotSolution
import com.carromguide.engine.SimulatedPiece
import com.carromguide.engine.TrajectoryEngine
import com.carromguide.engine.Vec2
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import kotlin.math.PI

data class AimSessionState(
    val sourceBitmap: Bitmap? = null,
    val boardQuad: BoardQuad = BoardQuad.defaultQuad(Vec2(1000.0, 1000.0), 1.0),
    val pieces: List<CarromPiece> = BoardLayouts.standard(),
    val targetCoinId: UUID? = null,
    val selectedPocketIndex: Int? = 0,
    val aimAngle: Double = -PI / 2.0,
    val shotPower: Double = 0.72,
    val isSimulating: Boolean = false,
    val pottedCount: Int = 0,
    val solution: ShotSolution? = null,
    val recommendations: List<ShotRecommendation> = emptyList(),
    val statusNote: String = "Demo board ready — drag the lime handle or tap a coin."
) {
    val striker: CarromPiece? get() = pieces.firstOrNull { it.kind == PieceKind.STRIKER }
    val coins: List<CarromPiece> get() = pieces.filter { it.kind != PieceKind.STRIKER }
    val geometry: BoardGeometry?
        get() = BoardGeometry.create(boardQuad)
}

/** Single source of truth for the interactive Aim Assistant & Calibration screens. */
class AimSession(private val settingsStore: SettingsStore) {

    private val _state = MutableStateFlow(createInitialState())
    val state: StateFlow<AimSessionState> = _state.asStateFlow()

    private var simBodies: List<SimulatedPiece> = emptyList()

    private fun createInitialState(): AimSessionState {
        val board = DemoBoardRenderer.renderBoard(1000, settingsStore.settings.value.pockets)
        val pieces = BoardLayouts.standard()
        val base = AimSessionState(
            sourceBitmap = board,
            boardQuad = BoardQuad(Vec2(0.0, 0.0), Vec2(1000.0, 0.0), Vec2(1000.0, 1000.0), Vec2(0.0, 1000.0)),
            pieces = pieces,
            targetCoinId = pieces.firstOrNull { it.kind == PieceKind.QUEEN }?.id,
            selectedPocketIndex = 0,
            aimAngle = -PI / 2.0
        )
        return recompute(base, settingsStore.settings.value)
    }

    fun loadDemoBoard() {
        _state.value = createInitialState()
    }

    fun importBitmap(bitmap: Bitmap) {
        val detection = BoardDetector.detect(bitmap)
        val quad = detection.quad ?: BoardQuad.defaultQuad(Vec2(bitmap.width.toDouble(), bitmap.height.toDouble()))
        val geom = BoardGeometry.create(quad)
        val settings = settingsStore.settings.value
        val detectedPieces = if (geom != null) PieceDetector.detect(bitmap, geom, settings.pockets) else emptyList()
        val finalPieces = detectedPieces.ifEmpty { BoardLayouts.standard() }
        val note = if (detectedPieces.isEmpty()) {
            "Board scanned (${detection.source}) — no coins matched, loaded starter layout."
        } else {
            "Detected ${detectedPieces.size} pieces via ${detection.source}."
        }
        _state.value = recompute(
            AimSessionState(
                sourceBitmap = bitmap,
                boardQuad = quad,
                pieces = finalPieces,
                targetCoinId = finalPieces.firstOrNull { it.kind == PieceKind.QUEEN }?.id
                    ?: finalPieces.firstOrNull { it.kind != PieceKind.STRIKER }?.id,
                selectedPocketIndex = 0,
                aimAngle = -PI / 2.0,
                statusNote = note
            ),
            settings
        )
    }

    fun applyCalibration(quad: BoardQuad) {
        val s = _state.value
        val bmp = s.sourceBitmap
        val settings = settingsStore.settings.value
        val geom = BoardGeometry.create(quad)
        val pieces = if (bmp != null && geom != null) {
            val found = PieceDetector.detect(bmp, geom, settings.pockets)
            found.ifEmpty { s.pieces }
        } else s.pieces
        _state.value = recompute(
            s.copy(
                boardQuad = quad,
                pieces = pieces,
                statusNote = "Calibration applied — ${pieces.size} pieces active."
            ),
            settings
        )
    }

    fun setAimAngle(angle: Double) {
        val normalized = GeometryMath.normalizeAngle(angle)
        _state.update { recompute(it.copy(aimAngle = normalized), settingsStore.settings.value) }
    }

    fun nudgeAim(deltaDegrees: Double) {
        setAimAngle(_state.value.aimAngle + GeometryMath.radians(deltaDegrees))
    }

    fun setShotPower(power: Double) {
        _state.update { it.copy(shotPower = power.coerceIn(0.15, 1.0)) }
    }

    fun selectTarget(coinId: UUID) {
        _state.update { recompute(it.copy(targetCoinId = coinId), settingsStore.settings.value) }
    }

    fun selectPocket(pocketIndex: Int) {
        val s = _state.value
        val striker = s.striker
        val targetId = s.targetCoinId
        val pocket = settingsStore.settings.value.pockets.firstOrNull { it.index == pocketIndex }
        var newAngle = s.aimAngle
        var note = s.statusNote
        if (striker != null && targetId != null && pocket != null) {
            val plan = AutoAimSolver.plan(
                striker = striker,
                coins = s.coins,
                targetCoinId = targetId,
                pocket = pocket,
                pockets = settingsStore.settings.value.pockets
            )
            plan.aimAngle?.let { newAngle = it }
            note = plan.issue?.message ?: "Snapped to ${pocket.name} (${plan.cutAngleDegrees?.toInt() ?: 0}° cut)"
        }
        _state.value = recompute(
            s.copy(selectedPocketIndex = pocketIndex, aimAngle = newAngle, statusNote = note),
            settingsStore.settings.value
        )
    }

    fun movePiece(pieceId: UUID, newBoardPosition: Vec2) {
        val s = _state.value
        val updated = s.pieces.map { piece ->
            if (piece.id == pieceId) {
                val clamped = newBoardPosition.clamped(piece.radius, BoardMetrics.SIZE - piece.radius)
                piece.copy(position = clamped)
            } else piece
        }
        _state.value = recompute(s.copy(pieces = updated), settingsStore.settings.value)
    }

    fun applyRecommendation(rec: ShotRecommendation) {
        _state.update {
            recompute(
                it.copy(
                    targetCoinId = rec.coinId,
                    selectedPocketIndex = rec.pocketIndex,
                    aimAngle = rec.aimAngle,
                    statusNote = "AutoCoach: ${rec.title} · ${rec.cutAngleDegrees.toInt()}° cut"
                ),
                settingsStore.settings.value
            )
        }
    }

    fun refreshForSettings() {
        _state.update { recompute(it, settingsStore.settings.value) }
    }

    fun launchShot(): Boolean {
        val s = _state.value
        if (s.isSimulating || s.striker == null) return false
        simBodies = BoardSimulator.initialState(s.pieces, s.aimAngle, s.shotPower)
        _state.value = s.copy(isSimulating = true, statusNote = "Simulating shot…")
        return true
    }

    fun stepSimulation(dt: Double): Boolean {
        val s = _state.value
        if (!s.isSimulating) return false
        val result = BoardSimulator.step(simBodies, dt, settingsStore.settings.value.pockets)
        simBodies = result.pieces
        var nextPieces = result.pieces.map { it.piece }
        if (result.strikerPotted || nextPieces.none { it.kind == PieceKind.STRIKER }) {
            nextPieces = nextPieces + CarromPiece(
                kind = PieceKind.STRIKER,
                position = Vec2(500.0, BoardMetrics.BASELINE_Y),
                radius = BoardMetrics.DEFAULT_STRIKER_RADIUS
            )
        }
        val nextPotted = s.pottedCount + result.pottedCoins.size
        val finished = !result.isMoving
        val updated = s.copy(
            pieces = nextPieces,
            isSimulating = !finished,
            pottedCount = nextPotted,
            statusNote = if (finished) {
                if (nextPotted > s.pottedCount) "Potted! Ready for next shot." else "Shot complete — aim next."
            } else s.statusNote
        )
        _state.value = if (finished) recompute(updated, settingsStore.settings.value) else updated
        return !finished
    }

    private fun recompute(state: AimSessionState, settings: AimSettings): AimSessionState {
        val striker = state.striker
        val coins = state.coins
        val pockets = settings.pockets
        val solution = if (striker != null) {
            TrajectoryEngine.compute(
                ShotRequest(
                    striker = striker,
                    coins = coins,
                    pockets = pockets,
                    targetCoinId = state.targetCoinId,
                    aimAngle = state.aimAngle,
                    guideLength = settings.guideLength,
                    maxRebounds = settings.effectiveReboundCount,
                    predictsCollisions = settings.showCollisionPrediction
                )
            )
        } else null
        val recs = if (striker != null && coins.isNotEmpty()) {
            AutoCoach.recommend(
                striker = striker,
                coins = coins,
                pockets = pockets,
                limit = 4,
                previousCoinId = state.targetCoinId,
                previousPocketIndex = state.selectedPocketIndex
            )
        } else emptyList()
        return state.copy(solution = solution, recommendations = recs)
    }
}
